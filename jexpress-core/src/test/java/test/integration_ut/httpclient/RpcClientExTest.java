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


import io.netty.handler.codec.http.HttpResponseStatus;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.summerboot.jexpress.api.auth.User;
import org.summerboot.jexpress.api.common.BootPoi;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.api.rpc.RpcResult;
import org.summerboot.jexpress.boot.lifecycle.app.IdleEventMonitor;
import org.summerboot.jexpress.integration.rpc.http.HttpRpcClient;
import org.summerboot.jexpress.integration.rpc.http.config.HttpClientConfig;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.expectThrows;

public class RpcClientExTest {

    private TestableRpcClient rpcClient;

    @Mock
    private HttpClientConfig httpCfg;

    @Mock
    private HttpClient sharedHttpClient;

    @Mock
    private User mockUser;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private SessionContext context;

    private AutoCloseable mocksCloseable;
    private HttpRequest sampleRequest;

    private class TestableRpcClient extends HttpRpcClient {
        @Override
        public HttpClientConfig getConfig() {
            return httpCfg;
        }

        @Override
        public void onIdle(IdleEventMonitor idleEventMonitor) throws Exception {
        }
    }

    @BeforeMethod
    public void setUp() {
        mocksCloseable = MockitoAnnotations.openMocks(this);
        rpcClient = new TestableRpcClient();
        sampleRequest = HttpRequest.newBuilder()
                .uri(URI.create("https://example.com"))
                .GET()
                .build();
        lenient().when(httpCfg.getHttpClient()).thenReturn(sharedHttpClient);
        lenient().when(context.caller()).thenReturn(mockUser);
    }

    @AfterMethod
    public void tearDown() throws Exception {
        Thread.interrupted();
        if (mocksCloseable != null) {
            mocksCloseable.close();
        }
    }

    /**
     * 校验新版埋点时序：
     * 1. 配置了限流器时，触发 RPC_QUEUING；
     * 2. 成功拿到许可（或无限流器）进入网络发送阶段时，触发成对的 RPC_BEGIN 与 RPC_END。
     */
    private String extractAndVerifyClosedPoi(boolean expectQueuing, boolean expectRpcExecuted) {
        ArgumentCaptor<String> poiCaptor = ArgumentCaptor.forClass(String.class);
        verify(context, atLeastOnce()).poi(poiCaptor.capture());
        List<String> recordedPois = poiCaptor.getAllValues();

        // 从任意首个埋点中动态提取 requestId 前缀（不再强依赖 RPC_BEGIN）
        assertFalse(recordedPois.isEmpty(), "至少应触发一个 POI 埋点");
        String firstPoi = recordedPois.get(0);
        String requestId = firstPoi.substring(0, firstPoi.indexOf('_') + 1);

        if (expectQueuing) {
            assertTrue(recordedPois.contains(requestId + BootPoi.RPC_QUEUING), "缺少 RPC_QUEUING 埋点");
        } else {
            assertFalse(recordedPois.contains(requestId + BootPoi.RPC_QUEUING), "不应触发 RPC_QUEUING 埋点");
        }

        if (expectRpcExecuted) {
            assertTrue(recordedPois.contains(requestId + BootPoi.RPC_BEGIN), "缺少 RPC_BEGIN 埋点");
            assertTrue(recordedPois.contains(requestId + BootPoi.RPC_END), "缺少 RPC_END 埋点，埋点未闭合");
            // 额外验证：若同时有排队与执行，排队埋点必须发生在 BEGIN 之前
            if (expectQueuing) {
                assertTrue(recordedPois.indexOf(requestId + BootPoi.RPC_QUEUING) < recordedPois.indexOf(requestId + BootPoi.RPC_BEGIN),
                        "RPC_QUEUING 必须在 RPC_BEGIN 之前触发");
            }
        } else {
            assertFalse(recordedPois.contains(requestId + BootPoi.RPC_BEGIN), "排队失败时不应触发 RPC_BEGIN");
            assertFalse(recordedPois.contains(requestId + BootPoi.RPC_END), "排队失败时不应触发 RPC_END");
        }

        return requestId;
    }

    /**
     * 场景 1：正常调用（验证信号量正常获取与释放、埋点完整闭合）
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testRpcEx_Success() throws Exception {
        Semaphore semaphore = new Semaphore(2);
        when(httpCfg.getConcurrentRequestLimiter()).thenReturn(semaphore);
        when(httpCfg.getConcurrentRequestQueuingTimeoutMs()).thenReturn(1000L);

        HttpResponse<String> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn("{\"code\":0}");
        when(mockResponse.headers()).thenReturn(HttpHeaders.of(Collections.emptyMap(), (k, v) -> true));

        when(sharedHttpClient.send(eq(sampleRequest), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockResponse);

        RpcResult<String> result = rpcClient.rpc(context, sampleRequest);

        assertNotNull(result);
        assertEquals(semaphore.availablePermits(), 2, "信号量许可未正确归还");
        extractAndVerifyClosedPoi(true, true);
    }

    /**
     * 场景 2：排队超时（验证抛出 RejectedExecutionException、映射 429 状态码、未获取许可绝不多释放）
     */
    @Test
    public void testRpcEx_QueuingTimeout() {
        Semaphore semaphore = new Semaphore(1);
        assertTrue(semaphore.tryAcquire());

        when(httpCfg.getConcurrentRequestLimiter()).thenReturn(semaphore);
        when(httpCfg.getConcurrentRequestQueuingTimeoutMs()).thenReturn(50L);
        when(httpCfg.getMaxAllowedConcurrentRequests()).thenReturn(1);

        RejectedExecutionException ex = expectThrows(RejectedExecutionException.class, () ->
                rpcClient.rpc(context, sampleRequest)
        );

        assertTrue(ex.getMessage().contains("Concurrent request limit exceeded"));
        assertEquals(semaphore.availablePermits(), 0, "未获取许可却意外释放了信号量");
        verify(context).status(HttpResponseStatus.TOO_MANY_REQUESTS);
        extractAndVerifyClosedPoi(true, false);
    }

    /**
     * 场景 3：排队期间被中断（验证恢复中断标志位、抛出 RejectedExecutionException、映射 503 状态码）
     */
    @Test
    public void testRpcEx_QueuingInterrupted() throws Exception {
        Semaphore semaphore = new Semaphore(1);
        semaphore.acquire();

        when(httpCfg.getConcurrentRequestLimiter()).thenReturn(semaphore);
        when(httpCfg.getConcurrentRequestQueuingTimeoutMs()).thenReturn(null);

        CountDownLatch threadStarted = new CountDownLatch(1);
        AtomicReference<Throwable> thrownRef = new AtomicReference<>();
        AtomicReference<Boolean> interruptFlagPreserved = new AtomicReference<>(false);

        Thread worker = new Thread(() -> {
            threadStarted.countDown();
            try {
                rpcClient.rpc(context, sampleRequest);
            } catch (Exception t) {
                thrownRef.set(t);
                interruptFlagPreserved.set(Thread.currentThread().isInterrupted());
            }
        });

        worker.start();
        assertTrue(threadStarted.await(1, TimeUnit.SECONDS));
        Thread.sleep(50);

        worker.interrupt();
        worker.join(2000);

        assertTrue(thrownRef.get() instanceof RejectedExecutionException, "应抛出 RejectedExecutionException");
        assertTrue(thrownRef.get().getCause() instanceof InterruptedException, "Cause 应为 InterruptedException");
        assertTrue(interruptFlagPreserved.get(), "捕获 InterruptedException 后必须恢复线程中断标志位");
        assertEquals(semaphore.availablePermits(), 0, "排队被中断不应释放他人持有的许可");

        verify(context).status(HttpResponseStatus.SERVICE_UNAVAILABLE);
        extractAndVerifyClosedPoi(true, false);
    }

    /**
     * 场景 4：HTTP I/O 期间被中断（验证信号量正确释放、恢复中断标志位、抛出 CancellationException、映射 503）
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testRpcEx_HttpIoInterrupted() throws Exception {
        Semaphore semaphore = new Semaphore(1);
        when(httpCfg.getConcurrentRequestLimiter()).thenReturn(semaphore);
        when(httpCfg.getConcurrentRequestQueuingTimeoutMs()).thenReturn(500L);

        when(sharedHttpClient.send(eq(sampleRequest), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new InterruptedException("I/O thread interrupted"));

        CancellationException ex = expectThrows(CancellationException.class, () ->
                rpcClient.rpc(context, sampleRequest)
        );

        assertTrue(ex.getCause() instanceof InterruptedException);
        assertTrue(Thread.currentThread().isInterrupted(), "I/O 中断后必须恢复当前线程的中断标志位");
        assertEquals(semaphore.availablePermits(), 1, "I/O 中断后未能归还已获取的信号量许可");

        verify(context).status(HttpResponseStatus.SERVICE_UNAVAILABLE);
        extractAndVerifyClosedPoi(true, true);
    }

    /**
     * 场景 5：网关超时（验证嵌套包装的 HttpTimeoutException 映射为 504 GATEWAY_TIMEOUT 并归还信号量）
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testRpcEx_GatewayTimeout() throws Exception {
        Semaphore semaphore = new Semaphore(1);
        when(httpCfg.getConcurrentRequestLimiter()).thenReturn(semaphore);
        when(httpCfg.getConcurrentRequestQueuingTimeoutMs()).thenReturn(500L);

        HttpTimeoutException rootTimeout = new HttpTimeoutException("request timed out");
        IOException wrappedIoEx = new IOException("Wrapper I/O error", rootTimeout);

        when(sharedHttpClient.send(eq(sampleRequest), any(HttpResponse.BodyHandler.class)))
                .thenThrow(wrappedIoEx);

        IOException ex = expectThrows(IOException.class, () ->
                rpcClient.rpc(context, sampleRequest)
        );

        assertTrue(ex.getMessage().contains("HttpClient gateway timeout"));
        assertEquals(semaphore.availablePermits(), 1, "超时异常后未能归还信号量许可");
        verify(context).status(HttpResponseStatus.GATEWAY_TIMEOUT);
        extractAndVerifyClosedPoi(true, true);
    }

    /**
     * 场景 6：流式调用 200 成功（验证流保持打开供外层消费，且调用 close() 后正常关闭底层流）
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testRpcEx_StreamingSuccess_AutoCloseable() throws Exception {
        Semaphore semaphore = new Semaphore(1);
        when(httpCfg.getConcurrentRequestLimiter()).thenReturn(semaphore);

        AtomicBoolean streamClosed = new AtomicBoolean(false);
        InputStream trackingStream = new ByteArrayInputStream("{\"ok\":true}".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() throws IOException {
                streamClosed.set(true);
                super.close();
            }
        };
        HttpResponse mockStreamResponse = mock(HttpResponse.class);
        when(mockStreamResponse.statusCode()).thenReturn(200);
        when(mockStreamResponse.body()).thenReturn(trackingStream);
        when(mockStreamResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json")), (k, v) -> true));
        when(sharedHttpClient.send(eq(sampleRequest), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockStreamResponse);
        try (RpcResult result = rpcClient.rpc(context, true, sampleRequest, HttpResponse.BodyHandlers.ofInputStream())) {
            assertTrue(result.isRemoteSuccess());
            assertFalse(streamClosed.get(), "流式成功返回时，底层流在消费前不应被提前关闭");
            assertEquals(semaphore.availablePermits(), 1, "信号量应在 send 返回后即释放");
        }
        assertTrue(streamClosed.get(), "RpcResult 退出 try-with-resources 后必须关闭底层流");
        extractAndVerifyClosedPoi(true, true);
    }

    /**
     * 场景 7：流式调用返回 500 错误（验证 RpcResult 构造期自动读取错误体并立即关闭流，防止连接泄漏）
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testRpcEx_StreamingRemoteError_DrainAndCloseStream() throws Exception {
        AtomicBoolean streamClosed = new AtomicBoolean(false);
        String errorJson = "{\"error\":\"downstream internal error\"}";
        InputStream trackingErrorStream = new ByteArrayInputStream(errorJson.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() throws IOException {
                streamClosed.set(true);
                super.close();
            }
        };
        HttpResponse mockErrorResponse = mock(HttpResponse.class);
        when(mockErrorResponse.statusCode()).thenReturn(500);
        when(mockErrorResponse.body()).thenReturn(trackingErrorStream);
        when(mockErrorResponse.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("application/json")), (k, v) -> true));
        when(sharedHttpClient.send(eq(sampleRequest), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockErrorResponse);
        RpcResult result = rpcClient.rpc(context, true, sampleRequest, HttpResponse.BodyHandlers.ofInputStream());
        assertFalse(result.isRemoteSuccess());
        assertTrue(streamClosed.get(), "远端返回非 200 时，构造期必须自动关闭流以防泄漏");
        assertEquals(result.httpResponseBody(), errorJson, "错误响应体应被完整读入 rpcResponseBody");
        extractAndVerifyClosedPoi(false, true);
    }

    /**
     * 场景 8：流式返回 500 且读取错误流时发生 IOException（验证第 3b 步捕获 UncheckedIOException 并转为 IOException + 502）
     */
    @Test
    @SuppressWarnings("unchecked")
    public void testRpcEx_StreamingErrorReadFailure_ThrowsIOException502() throws Exception {
        AtomicBoolean streamClosed = new AtomicBoolean(false);
        InputStream brokenStream = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("Broken pipe while reading error stream");
            }

            @Override
            public void close() {
                streamClosed.set(true);
            }
        };
        HttpResponse mockBrokenResponse = mock(HttpResponse.class);
        when(mockBrokenResponse.statusCode()).thenReturn(500);
        when(mockBrokenResponse.body()).thenReturn(brokenStream);
        when(mockBrokenResponse.headers()).thenReturn(HttpHeaders.of(Collections.emptyMap(), (k, v) -> true));
        when(sharedHttpClient.send(eq(sampleRequest), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockBrokenResponse);
        IOException ex = expectThrows(IOException.class, () ->
                rpcClient.rpc(context, true, sampleRequest, HttpResponse.BodyHandlers.ofInputStream())
        );
        assertTrue(ex.getMessage().contains("Failed to build RpcResult"));
        assertTrue(streamClosed.get(), "读取错误流失败后必须确保关闭流");
        verify(context).status(HttpResponseStatus.BAD_GATEWAY);
        extractAndVerifyClosedPoi(false, true);
    }
}