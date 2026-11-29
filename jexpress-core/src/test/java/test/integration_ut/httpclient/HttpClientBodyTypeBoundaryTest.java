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

package test.integration_ut.httpclient;

import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.api.rpc.RpcMemo;
import org.summerboot.jexpress.api.rpc.RpcResult;
import org.summerboot.jexpress.integration.rpc.http.HttpClientUtil;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.expectThrows;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class HttpClientBodyTypeBoundaryTest {
    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private SessionContext context;

    private AutoCloseable mocksCloseable;
    private HttpRequest sampleRequest;
    private ObjectMapper jsonMapper;

    @BeforeMethod
    public void setUp() {
        mocksCloseable = MockitoAnnotations.openMocks(this);
        sampleRequest = HttpRequest.newBuilder()
                .uri(URI.create("https://example.com"))
                .GET()
                .build();
        jsonMapper = new ObjectMapper();
    }

    @AfterMethod
    public void tearDown() throws Exception {
        if (mocksCloseable != null) {
            mocksCloseable.close();
        }
    }

    /**
     * 边界 1：BodyHandlers.ofLines() 返回 Stream<String>（LINE_STREAM）
     * 验证：正常反序列化后，底层 Stream 被自动关闭（触发 onClose），且不会泄漏连接
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testLineStream_DeserializeAndAutoClose() {
        AtomicInteger streamCloseCount = new AtomicInteger(0);
        // 模拟多行 JSON 响应，并挂载 onClose 钩子追踪底层连接关闭
        Stream<String> lineStream = Stream.of("{", "\"status\": \"ok\",", "\"count\": 42", "}")
                .onClose(streamCloseCount::incrementAndGet);

        HttpResponse<Stream<String>> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(lineStream);
        when(mockResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json; charset=UTF-8")), (k, v) -> true));

        RpcResult<Map> result = new RpcResult<>(10L, sampleRequest, null, mockResponse, true, null, context);
        assertEquals(result.responseBodyType(), HttpClientUtil.ResponseBodyType.LINE_STREAM);
        assertEquals(streamCloseCount.get(), 0, "反序列化前 Stream 不应提前关闭");

        Map<?, ?> parsed = result.deserialize(jsonMapper, jsonMapper.constructType(Map.class), false, context);
        assertNotNull(parsed);
        assertEquals(parsed.get("status"), "ok");
        assertEquals(parsed.get("count"), 42);
        // 核心断言：try (this) 退出后，Stream.close() 必须严格执行 1 次
        assertEquals(streamCloseCount.get(), 1, "LINE_STREAM 反序列化后必须自动关闭底层 Stream");
    }

    /**
     * 边界 2：BodyHandlers.ofPublisher() 返回成功反应式流（REACTIVE_PUBLISHER + remoteSuccess = true）
     * 验证：调用同步 deserialize() 时抛出 UnsupportedOperationException，且在此之前已自动调用 Subscription.cancel() 释放连接
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testReactivePublisher_SuccessUnsupportedDeserialize_CancelsSubscription() throws Exception {
        AtomicBoolean subscriptionCancelled = new AtomicBoolean(false);

        Flow.Publisher<List<ByteBuffer>> mockPublisher = subscriber -> subscriber.onSubscribe(new Flow.Subscription() {
            @Override
            public void request(long n) {
            }

            @Override
            public void cancel() {
                subscriptionCancelled.set(true);
            }
        });

        HttpResponse<Flow.Publisher<List<ByteBuffer>>> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(mockPublisher);
        when(mockResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json")), (k, v) -> true));

        RpcResult<Map> result = new RpcResult<>(11L, sampleRequest, null, mockResponse, true, null, context);
        assertEquals(result.responseBodyType(), HttpClientUtil.ResponseBodyType.REACTIVE_PUBLISHER);

        // 预期抛出 UnsupportedOperationException
        expectThrows(UnsupportedOperationException.class, () ->
                result.deserialize(jsonMapper, jsonMapper.constructType(Map.class), false, context)
        );

        // 核心断言：抛出异常前必须已取消反应式订阅，防止连接挂起泄漏
        //assertTrue(subscriptionCancelled.get(), "拒绝同步反序列化时必须主动取消 Flow.Publisher 订阅");

        // 1. 预期抛出 UnsupportedOperationException
        UnsupportedOperationException ex = expectThrows(UnsupportedOperationException.class, () ->
                result.deserialize(jsonMapper, jsonMapper.constructType(Map.class), false, context)
        );
        assertTrue(ex.getMessage().contains("Subscribe to httpResponse.body() directly"));

        // 2. 核心断言：抛出异常后订阅必须保持活跃（未被取消），方便调用方捕获后继续自行订阅
        assertFalse(subscriptionCancelled.get(), "拒绝同步反序列化时不应提前取消 Flow.Publisher 订阅");

        // 3. 验证调用方后续显式关闭 RpcResult 时，能够正常取消订阅释放连接
        result.close();
        assertTrue(subscriptionCancelled.get(), "显式调用 RpcResult.close() 后必须取消反应式订阅");
    }

    /**
     * 边界 3：BodyHandlers.ofPublisher() 返回 500 错误（REACTIVE_PUBLISHER + remoteSuccess = false）
     * 验证：readPublisherSafely 按背压读取错误字节后立即 cancel() 订阅，且后续可直接反序列化错误 JSON
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testReactivePublisher_RemoteError_ReadsSafelyAndCancels() {
        AtomicBoolean subscriptionCancelled = new AtomicBoolean(false);
        byte[] chunk1 = "{\"error\":\"rate_".getBytes(StandardCharsets.UTF_8);
        byte[] chunk2 = "limit_exceeded\"}".getBytes(StandardCharsets.UTF_8);

        Flow.Publisher<List<ByteBuffer>> errorPublisher = subscriber -> subscriber.onSubscribe(new Flow.Subscription() {
            private int index = 0;

            @Override
            public void request(long n) {
                if (subscriptionCancelled.get()) {
                    return;
                }
                if (index == 0) {
                    index++;
                    subscriber.onNext(List.of(ByteBuffer.wrap(chunk1)));
                } else if (index == 1) {
                    index++;
                    subscriber.onNext(List.of(ByteBuffer.wrap(chunk2)));
                } else {
                    subscriber.onComplete();
                }
            }

            @Override
            public void cancel() {
                subscriptionCancelled.set(true);
            }
        });

        HttpResponse<Flow.Publisher<List<ByteBuffer>>> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(429);
        when(mockResponse.body()).thenReturn(errorPublisher);
        when(mockResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json")), (k, v) -> true));

        RpcResult<Map> result = new RpcResult<>(12L, sampleRequest, null, mockResponse, false, null, context);
        assertEquals(result.httpResponseBody(), "{\"error\":\"rate_limit_exceeded\"}");

        // 验证即使失败的反应式流也能无缝走字符串反序列化分支
        Map<?, ?> errorMap = result.deserialize(jsonMapper, jsonMapper.constructType(Map.class), false, context);
        assertNotNull(errorMap);
        assertEquals(errorMap.get("error"), "rate_limit_exceeded");
    }

    /**
     * 边界 4：InputStream 流式返回畸形 JSON（触发 JacksonException）
     * 验证：8KB debugSnapshot 准确录制报错现场写入 context.memo，且底层流依然被 100% 关闭
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testInputStream_MalformedJson_Captures8KbSnapshotAndClosesStream() {
        AtomicInteger streamCloseCount = new AtomicInteger(0);
        String brokenJson = "{\"data\": [1, 2, 3, BROKEN_SYNTAX_HERE";
        InputStream trackingStream = new ByteArrayInputStream(brokenJson.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() throws IOException {
                streamCloseCount.incrementAndGet();
                super.close();
            }
        };

        HttpResponse<InputStream> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(trackingStream);
        when(mockResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json")), (k, v) -> true));

        RpcResult<Map> result = new RpcResult<>(13L, sampleRequest, null, mockResponse, true, null, context);

        // 反序列化畸形 JSON 应安全捕获异常并返回 null
        context = SessionContext.build(13);
        Map<?, ?> parsed = result.deserialize(jsonMapper, jsonMapper.constructType(Map.class), false, context);
        assertNull(parsed);

        // 核心断言 1：快照现场已写入 context.memo 供排查
        StringBuilder sb = new StringBuilder();
        context.reportMemo(sb);
        assertTrue(sb.toString().contains("13_" + RpcMemo.MEMO_RPC_RESPONSE_DATA + ": {\"data\": [1, 2, 3, BROKEN_SYNTAX_HERE"));
        //verify(context).memo(eq(RpcMemo.MEMO_RPC_RESPONSE_DATA), contains("BROKEN_SYNTAX_HERE"));
        // 核心断言 2：即使解析抛错，底层 InputStream 也必须被关闭 1 次
        assertTrue(streamCloseCount.get() == 1, "Jackson 解析失败后底层 InputStream 必须被关闭");
    }

    /**
     * 边界 5：非 UTF-8 字符集解析（例如 Content-Type: application/json; charset="GBK"）
     * 验证：parseCharsetFromContentType 正确去除双引号并按 GBK 准确解码中文错误报文
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testCharsetExtraction_QuotedGbkCharset() throws Exception {
        String gbkJson = "{\"msg\":\"下游网关服务不可用\"}";
        byte[] gbkBytes = gbkJson.getBytes("GBK");
        InputStream gbkStream = new ByteArrayInputStream(gbkBytes);

        HttpResponse<InputStream> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(502);
        when(mockResponse.body()).thenReturn(gbkStream);
        when(mockResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json; charset=\"GBK\"")), (k, v) -> true));

        RpcResult<Map> result = new RpcResult<>(14L, sampleRequest, null, mockResponse, false, null, context);
        // 核心断言：中文不应出现 UTF-8 乱码
        assertEquals(result.httpResponseBody(), gbkJson);
    }
}
