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
package org.summerboot.jexpress.integration.rpc.http;

import io.netty.handler.codec.http.HttpResponseStatus;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.Level;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.BootPoi;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.api.rpc.RpcClient;
import org.summerboot.jexpress.api.rpc.RpcMemo;
import org.summerboot.jexpress.api.rpc.RpcResult;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.lifecycle.app.IdleEventMonitor;
import org.summerboot.jexpress.integration.rpc.http.config.HttpClientConfig;
import org.summerboot.jexpress.util.runtime.ApplicationUtil;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public abstract class HttpRpcClient implements RpcClient, IdleEventMonitor.IdleEventListener {

    protected static AtomicLong requestSequence = new AtomicLong(0);

    protected final IdleEventMonitor idleEventMonitor = new IdleEventMonitor(getConfig().getIdleEventMonitorName()) {
        @Override
        public long getIdleIntervalMillis() {
            return TimeUnit.SECONDS.toMillis(getConfig().getIdleThresholdSeconds());
        }
    };

    @Override
    public void monitorIdleEvent() throws Exception {
        IdleEventMonitor.start(idleEventMonitor, this);
    }

    @Override
    public IdleEventMonitor getIdleEventMonitor() {
        return idleEventMonitor;
    }

    @Override
    public <T, B> RpcResult<T> rpc(SessionContext context, boolean updateContext, HttpRequest httpRequest, String originRequestBody, HttpResponse.BodyHandler<B> responseBodyHandler, HttpResponseStatus... goodStatus) throws IOException {
        Objects.requireNonNull(httpRequest, "httpRequest must not be null");
        Objects.requireNonNull(responseBodyHandler, "responseBodyHandler must not be null");
        HttpClientConfig httpCfg = Objects.requireNonNull(getConfig(), "HttpClientConfig must not be null");

        long requestSeq = requestSequence.incrementAndGet();
        String requestId = requestSeq + "_";
        //1. log memo
        if (context != null) {
            context.memo(requestId + RpcMemo.MEMO_RPC_REQUEST, httpRequest + " caller=" + context.caller());
            if (originRequestBody != null) {
                context.memo(requestId + RpcMemo.MEMO_RPC_REQUEST_DATA, originRequestBody, Level.DEBUG); // REF283-v4
            }
        }

        // 2. Acquire semaphore for concurrent request limit
        final Semaphore concurrentRequestLimiter = httpCfg.getConcurrentRequestLimiter();
        final Long concurrentRequestQueuingTimeoutMs = httpCfg.getConcurrentRequestQueuingTimeoutMs();
        boolean acquired = false;

        if (concurrentRequestLimiter != null) {
            if (context != null) {
                context.poi(requestId + BootPoi.RPC_QUEUING);
            }
            try {
                if (concurrentRequestQueuingTimeoutMs == null) {
                    concurrentRequestLimiter.acquire();
                } else {
                    if (!concurrentRequestLimiter.tryAcquire(concurrentRequestQueuingTimeoutMs, TimeUnit.MILLISECONDS)) {
                        String msg = "Concurrent request limit exceeded: max = " + httpCfg.getMaxAllowedConcurrentRequests() + ", queuing timeout = " + concurrentRequestQueuingTimeoutMs + " ms";
                        msg = buildError(requestId, null, msg, BootErrorCode.HTTPCLIENT_TOO_MANY_CONNECTIONS_REJECT, HttpResponseStatus.TOO_MANY_REQUESTS, updateContext, context);
                        throw new RejectedExecutionException(msg);
                    }
                }
                acquired = true;

            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                String msg = buildError(requestId, ex, "HttpClient queuing interrupted", BootErrorCode.APP_INTERRUPTED, HttpResponseStatus.SERVICE_UNAVAILABLE, updateContext, context);
                RejectedExecutionException rejectEx = new RejectedExecutionException(msg);
                rejectEx.initCause(ex);
                throw rejectEx;
            }
        }

        // 3. Do the actual HTTP request and handle the response
        HttpResponse<B> httpResponse = null;

        URI uri = httpRequest.uri();
        String candidateIps = "n/a";
        long requestStartTime = 0, timeCost = 0;
        try {
            HttpClient sharedHttpClient = httpCfg.getHttpClient();
            if (context != null) {
                context.poi(requestId + BootPoi.RPC_BEGIN);
            }
            candidateIps = HttpClientUtil.resolveHostIps(uri); // immediate to send to capture the full list of candidate IP addresses resolved for the current domain name

            // WARNING#1 - streaming: response body is not logged unless an error occurs; caller must consume or close RpcResult
            // WARNING#2 - streaming: concurrentRequestLimiter is released once headers/initial response arrive
            requestStartTime = System.currentTimeMillis();
            httpResponse = sharedHttpClient.send(httpRequest, responseBodyHandler);
            String accessedBy = (context == null ? "" : context.txId()) + " " + uri + " @HttpClient#" + requestSeq;
            idleEventMonitor.resetIdleTimer(accessedBy);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();

            String msg = buildError(requestId, ex, "HttpClient interrupted @" + uri, BootErrorCode.APP_INTERRUPTED, HttpResponseStatus.SERVICE_UNAVAILABLE, updateContext, context);
            CancellationException cancelEx = new CancellationException(msg);
            cancelEx.initCause(ex);
            throw cancelEx;
        } catch (HttpTimeoutException ex) {
            String msg = buildError(requestId, ex, "HttpClient gateway timeout @" + uri + " [ips=" + candidateIps + "]", BootErrorCode.HTTP_REQUEST_TIMEOUT, HttpResponseStatus.GATEWAY_TIMEOUT, updateContext, context);
            throw new IOException(msg, ex);
        } /*catch (SSLException ex) {
            String candidateIps = UrlSanitizer.resolveHostIps(uri);
            String msg = buildError(requestId, ex, "HttpClient SSL handshake failed [ips=" + candidateIps + "]", BootErrorCode.IO_BASE, HttpResponseStatus.BAD_GATEWAY, updateContext, context);
            throw new IOException(msg, ex);
        }*/ catch (Throwable ex) {
            final String msg;
            if (ApplicationUtil.hasCauseOfType(ex, HttpTimeoutException.class)) {
                msg = buildError(requestId, ex, "HttpClient gateway timeout @" + uri + " [ips=" + candidateIps + "]", BootErrorCode.HTTP_REQUEST_TIMEOUT, HttpResponseStatus.GATEWAY_TIMEOUT, updateContext, context);
            } else if (ApplicationUtil.hasCauseOfType(ex, SSLException.class)) {
                msg = buildError(requestId, ex, "HttpClient SSL handshake failed @" + uri + " [ips=" + candidateIps + "]", BootErrorCode.IO_BASE, HttpResponseStatus.BAD_GATEWAY, updateContext, context);
            } else {
                msg = buildError(requestId, ex, "HttpClient exception @" + uri + " [ips=" + candidateIps + "]", BootErrorCode.IO_BASE, HttpResponseStatus.BAD_GATEWAY, updateContext, context);
            }
            throw new IOException(msg, ex);
        } finally {
            timeCost = System.currentTimeMillis() - requestStartTime;
            if (context != null) {
                context.poi(requestId + BootPoi.RPC_END);
                context.memo(requestId + RpcMemo.MEMO_RPC_RESPONSE_IPS, candidateIps);
            }
            if (acquired) {
                concurrentRequestLimiter.release();
            }
        }

        // 4. Check remote success or not
        boolean isRemoteSuccess = false;
        int statusCode = httpResponse.statusCode();
        if (goodStatus == null || goodStatus.length == 0) {
            isRemoteSuccess = (statusCode >= 200 && statusCode <= 299);
        } else {
            for (HttpResponseStatus successStatus : goodStatus) {// a simple loop is way faster than Arrays
                if (statusCode == successStatus.code()) {
                    isRemoteSuccess = true;
                    break;
                }
            }
        }

        // 5. Build RpcResult and return
        if (context != null) {
            try {
                context.memo(requestId + RpcMemo.MEMO_RPC_RESPONSE, HttpResponseStatus.valueOf(statusCode) + " (" + timeCost + "ms) " + maskSensitiveHeaders(httpResponse.headers()));
            } catch (Exception e) {
                context.memo(requestId + RpcMemo.MEMO_RPC_RESPONSE, statusCode + " " + maskSensitiveHeaders(httpResponse.headers()));
            }
        }
        try {
            RpcResult<T> rpcResult = new RpcResult<>(requestSeq, httpRequest, originRequestBody, httpResponse, isRemoteSuccess, timeCost, httpCfg, context);
            if (context != null) {
                context.memo(requestId + RpcMemo.MEMO_RPC_RESPONSE_DATA, rpcResult.httpResponseBody(), Level.DEBUG); // REF283-v4
            }
            return rpcResult;
        } catch (UncheckedIOException ex) {
            Exception closeEx = HttpClientUtil.closeHttpResponseStream(httpResponse);
            if (closeEx != null) {
                ex.addSuppressed(closeEx);
            }
            String msg = buildError(requestId, ex, "Failed to build RpcResult", BootErrorCode.IO_BASE, HttpResponseStatus.BAD_GATEWAY, updateContext, context);
            throw new IOException(msg, ex);
        } catch (Throwable ex) {
            Exception closeEx = HttpClientUtil.closeHttpResponseStream(httpResponse);
            if (closeEx != null && closeEx != ex) {
                ex.addSuppressed(closeEx);
            }
            buildError(requestId, ex, "Failed to build RpcResult", BootErrorCode.IO_BASE, HttpResponseStatus.INTERNAL_SERVER_ERROR, updateContext, context);
            throw ex;
        }
    }

    /**
     * REF283-18.2: the values of the headers listed in {@link BootConstants#SENSITIVE_HEADERS} (e.g. Set-Cookie, tokens) of the remote response must not be written to the access log
     */
    protected static Map<String, List<String>> maskSensitiveHeaders(java.net.http.HttpHeaders headers) {
        if (BootConstants.isDebugMode()) {
            return headers.map();
        }
        Map<String, List<String>> masked = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        masked.putAll(headers.map());
        for (String name : BootConstants.SENSITIVE_HEADERS) {
            if (masked.containsKey(name)) {
                masked.put(name, List.of(BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT));
            }
        }
        return masked;
    }

    protected static Throwable getRootCause(Throwable ex) {
        Throwable cause = ExceptionUtils.getRootCause(ex);
        if (cause == null) {
            return ex;
        }
        return cause;
    }

    protected String buildError(String requestId, Throwable ex, String title, int errorCode, HttpResponseStatus status, boolean updateContext, SessionContext context) {
        String msg;
        if (ex == null) {
            msg = title;
        } else {
            Throwable cause = getRootCause(ex);
            msg = title + ": " + cause;
        }
        if (context != null) {
            context.memo(requestId + RpcMemo.MEMO_RPC_RESPONSE, msg);
        }
        msg = requestId + "rpc: " + msg;
        if (updateContext && context != null) {
            // REF284-R3M2: the URI (with its query), the addresses of the host and the exception are the internalInfo, in the log of the server only (the report of the request, Err.toStringEx(true)); the client
            // gets the error code and the ref. They were the errorDesc, in the response to the client
            Err e = new Err(errorCode, null, null, ex, msg);
            context.status(status).error(e);
        }

        return msg;
    }
}
