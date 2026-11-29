/*
 * Copyright 2005-2026 Du Law Office - jExpress, The Summer Boot Framework Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://apache.org
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package test.integration.httpclient;


import org.summerboot.jexpress.api.rpc.RpcResult;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;

public class RpcResultStreamCleanerTest {

    /**
     * 场景 A：流式成功返回，但调用方既未调用 close() 也未调用 deserialize()，直接丢弃 RpcResult 引用。
     * 验证：GC 回收对象后，Cleaner 后台线程自动关闭底层流（同时控制台会输出预期的 WARN 泄漏提醒日志）。
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testStreamingLeak_ClosedByGcCleaner_v1() throws Exception {
        AtomicInteger closeCount = new AtomicInteger(0);
        InputStream trackingStream = new ByteArrayInputStream("{\"status\":\"streaming\"}".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() throws IOException {
                closeCount.incrementAndGet();
                super.close();
            }
        };

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://example.com"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        HttpResponse<InputStream> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(trackingStream);
        when(mockResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json")), (k, v) -> true));

        // 1. 在局部作用域中创建 RpcResult，模拟业务方拿到结果后忘记关闭直接丢弃
        WeakReference<RpcResult<Map>> weakRef = createAndAbandonRpcResult(request, mockResponse);

        // 2. 初始状态：流尚未关闭
        assertEquals(closeCount.get(), 0, "刚创建时流不应被关闭");

        // 3. 兼容 -XX:+DisableExplicitGC 与 2GB 大堆 ZGC：通过分配临时大块内存迫使分代 ZGC 自动触发年轻代回收
        long deadline = System.currentTimeMillis() + 5000L;
        java.util.List<byte[]> memorySink = new java.util.ArrayList<>();
        while (System.currentTimeMillis() < deadline && closeCount.get() == 0) {
            try {
                // 每次分配 32MB，约 30~50 次即可触达 2GB 堆的 ZGC 自动回收阈值
                memorySink.add(new byte[32 * 1024 * 1024]);
            } catch (OutOfMemoryError oom) {
                // 一旦触顶说明 ZGC 已经全力运行过，立刻清空列表让 Cleaner 线程完成收尾
                memorySink.clear();
            }
            Thread.sleep(10);
        }
        memorySink.clear();

        // 4. 核心断言：对象已被 GC 回收，且底层流被 Cleaner 自动关闭了恰好 1 次
        assertNull(weakRef.get(), "RpcResult 应当已被 GC 回收（请检查静态内部类是否意外持有了外部引用）");
        assertEquals(closeCount.get(), 1, "GC Cleaner 必须在对象被回收后自动关闭泄漏的流");
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testStreamingLeak_ClosedByGcCleaner_v2() throws Exception {
        // 在测试方法开头加这两行，排查是不是 JVM 参数禁用了 System.gc()
        System.out.println("JVM Args: " + java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments());

        AtomicInteger closeCount = new AtomicInteger(0);
        InputStream trackingStream = new ByteArrayInputStream("{\"status\":\"streaming\"}".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() throws IOException {
                closeCount.incrementAndGet();
                super.close();
            }
        };

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://example.com"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        HttpResponse<InputStream> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(trackingStream);
        when(mockResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json")), (k, v) -> true));

        // 1. 使用独立短命线程创建并丢弃 RpcResult；线程退出后其栈帧物理销毁，彻底避免 JIT 内联栈帧残留
        AtomicReference<WeakReference<RpcResult<Map>>> refHolder = new AtomicReference<>();
        Thread creatorThread = new Thread(() -> {
            RpcResult<Map> result = new RpcResult<>(1L, request, null, mockResponse, true, null, null);
            refHolder.set(new WeakReference<>(result));
        });
        creatorThread.start();
        creatorThread.join(); // 确保线程彻底结束

        WeakReference<RpcResult<Map>> weakRef = refHolder.get();
        assertNotNull(weakRef);

        // 2. 初始状态：流尚未关闭
        assertEquals(closeCount.get(), 0, "刚创建时流不应被关闭");

        // 3. 兼容 -XX:+DisableExplicitGC 与 2GB 大堆 ZGC：通过分配临时大块内存迫使分代 ZGC 自动触发年轻代回收
        /*long deadline = System.currentTimeMillis() + 5000L;
        java.util.List<byte[]> memorySink = new java.util.ArrayList<>();
        while (System.currentTimeMillis() < deadline && closeCount.get() == 0) {
            try {
                // 每次分配 32MB，约 30~50 次即可触达 2GB 堆的 ZGC 自动回收阈值
                memorySink.add(new byte[32 * 1024 * 1024]);
            } catch (OutOfMemoryError oom) {
                // 一旦触顶说明 ZGC 已经全力运行过，立刻清空列表让 Cleaner 线程完成收尾
                memorySink.clear();
            }
            Thread.sleep(10);
        }
        memorySink.clear();*/
        long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline && closeCount.get() == 0) {
            // 分配无引用的瞬时小块内存（64KB），用完即弃：既能快速推动分代 ZGC 年轻代分配计数触发 GC，
            // 又不会在堆上产生任何强引用堆积，100% 杜绝 OutOfMemoryError
            for (int i = 0; i < 512; i++) {
                byte[] transientGarbage = new byte[64 * 1024];
                if (transientGarbage.length == 0) {
                    break; // 防止 JIT 死代码消除优化
                }
            }
            System.gc();
            Thread.sleep(20);
        }


        // 4. 核心断言：对象已被 GC 回收，且底层流被 Cleaner 自动关闭了恰好 1 次
        assertNull(weakRef.get(), "RpcResult 应当已被 GC 回收");
        assertEquals(closeCount.get(), 1, "GC Cleaner 必须在对象被回收后自动关闭泄漏的流");
    }

    /**
     * 辅助方法：确保 RpcResult 的强引用完全局限在子栈帧内，方法返回后栈上不残留任何局部变量引用
     */
    private WeakReference<RpcResult<Map>> createAndAbandonRpcResult(HttpRequest request, HttpResponse<InputStream> response) {
        RpcResult<Map> result = new RpcResult<>(null, request, null, response, true, null, null);
        return new WeakReference<>(result);
    }

    /**
     * 场景 B：流式成功返回，调用方正常通过 deserialize() 消费了流。
     * 验证：流在 deserialize() 结束时立即关闭，且后续触发 GC 时不会重复关流，也不会误打 WARN 日志。
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testStreamingNormalDeserialize_ClosesImmediatelyAndIdempotently() throws Exception {
        AtomicInteger closeCount = new AtomicInteger(0);
        InputStream trackingStream = new ByteArrayInputStream("{\"key\":\"value\"}".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() throws IOException {
                closeCount.incrementAndGet();
                super.close();
            }
        };

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://example.com"))
                .GET()
                .build();

        HttpResponse<InputStream> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(trackingStream);
        when(mockResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json")), (k, v) -> true));

        RpcResult<Map> result = new RpcResult<>(null, request, null, mockResponse, true, null, null);
        assertEquals(closeCount.get(), 0, "deserialize 前流应处于打开状态");

        // 1. 正常调用反序列化消费流
        Map<?, ?> data = result.deserialize(Map.class);
        assertNotNull(data);
        assertEquals(data.get("key"), "value");

        // 2. 核心断言：deserialize 完成后流已被关闭 1 次
        assertEquals(closeCount.get(), 1, "deserialize 完成后必须立即关闭流");

        // 3. 即使外部后续再次显式调用 close() 或触发 GC，close() 调用次数依然严格保持为 1（幂等）
        result.close();
        WeakReference<RpcResult<Map>> weakRef = new WeakReference<>(result);
        result = null;

        long deadline = System.currentTimeMillis() + 1000L;
        while (System.currentTimeMillis() < deadline && weakRef.get() != null) {
            System.gc();
            Thread.sleep(20);
        }

        assertEquals(closeCount.get(), 1, "正常消费并关闭后，后续 close() 或 GC 绝不应重复关流");
    }
}
