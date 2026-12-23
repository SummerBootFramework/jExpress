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
package org.summerboot.jexpress.infra.netty;

import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpUtil;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.handler.codec.http.TooLongHttpContentException;
import io.netty.util.ReferenceCountUtil;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.ThreadContext;
import org.summerboot.jexpress.api.auth.Caller;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.BootPoi;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.ProcessorSettings;
import org.summerboot.jexpress.api.common.RequestProcessor;
import org.summerboot.jexpress.api.common.ServiceError;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.api.rest.ErrorAuditor;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.infra.netty.handler.HttpIdleStateHandler;
import org.summerboot.jexpress.infra.netty.util.NioHttpUtil;
import org.summerboot.jexpress.integration.HealthMonitor;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.security.UrlSanitizer;
import org.summerboot.jexpress.util.concurrent.BoundedVirtualThreadExecutor;
import org.summerboot.jexpress.util.concurrent.LogRateLimiter;
import org.summerboot.jexpress.util.format.FormatterUtil;
import org.summerboot.jexpress.util.net.GeoIpUtil;
import org.summerboot.jexpress.webserver.jaxrs.JaxRsRequestProcessorManager;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
@ChannelHandler.Sharable
public abstract class NioServerHttpRequestHandler extends SimpleChannelInboundHandler<FullHttpRequest> implements ErrorAuditor {

    protected Logger log = LogManager.getLogger(this.getClass());

    protected ZoneId zoneId = ZoneId.systemDefault();

    protected static NioConfig nioCfg = NioConfig.cfg;

    // REF284-C2
    protected static final LogRateLimiter REJECTED_LOG_LIMITER = new LogRateLimiter(1, TimeUnit.SECONDS);

    // REF284-R3M5: a beforeSendingError that fails, fails for every error
    private static final LogRateLimiter LAST_RESORT_LOG_LIMITER = new LogRateLimiter(1, TimeUnit.SECONDS);

    public NioServerHttpRequestHandler() {
        super(FullHttpRequest.class, false);//set AutoRelease to false to enable keepalive
    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        log.trace(() -> evt + " - " + info(ctx));
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        //a new client is connected
        NioCounter.ActiveChannel.increment();
        log.trace(() -> info(ctx));
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        NioCounter.ActiveChannel.decrement();
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable ex) {
        NioHttpUtil.onExceptionCaught(ctx, ex, log);
    }

    @Override
    public void channelReadComplete(ChannelHandlerContext ctx) {
        log.trace(() -> info(ctx));
        ctx.flush();
    }

    @Override
    public void channelRead0(final ChannelHandlerContext ctx, final FullHttpRequest req) {
        final long start = System.currentTimeMillis();
        NioCounter.HitPerSec.increment();
        final long hitIndex = NioCounter.COUNTER_BIZ_HIT.incrementAndGet();
        final String txId = BootConstants.APP_ID + "-" + hitIndex;
        // REF284-4 (anti-blocking): this runs on the event loop, which must never wait. First a snapshot of the limit of the business executor, without a permit and without a wait: a request that is going to be rejected
        // is answered 429 below before its body is decoded (execute() stays the authority, it is the one that takes the permit, with a non-blocking tryAcquire())
        final boolean overloaded = isBizExecutorSaturated();
        final boolean isDecoderSuccess;
        final Throwable decoderFailure;
        final String protocol;
        final long requestDataBytes;
        final HttpMethod httpMethod;
        final String httpRequestUriRaw;
        final boolean isKeepAlive;
        final HttpHeaders requestHeaders;
        final String httpPostRequestBody;// = NioHttpUtil.getHttpPostBodyString(req);
        try {
            isDecoderSuccess = req.decoderResult().isSuccess();
            decoderFailure = req.decoderResult().cause();

//        if (HttpUtil.is100ContinueExpected(req)) {
//            ctx.write(new DefaultFullHttpResponse(HTTP_1_1, CONTINUE, Unpooled.EMPTY_BUFFER));
//        }
            protocol = req.protocolVersion().toString();
            requestDataBytes = req.content().capacity();
            httpMethod = req.method();
            httpRequestUriRaw = req.uri();
            isKeepAlive = isDecoderSuccess && HttpUtil.isKeepAlive(req) && !HealthMonitor.isShuttingDown(); // REF284-M7: after a decoding failure the codec discards the rest of the stream, a "keep-alive" answer would leave the client with a connection that never answers. REF284-M5: a server that is shutting down ends the connection with the answer
            requestHeaders = req.headers();
            if (overloaded || HttpMethod.GET.equals(httpMethod) || HttpMethod.HEAD.equals(httpMethod)) {
                httpPostRequestBody = null;
            } else {
                httpPostRequestBody = NioHttpUtil.getHttpPostBodyString(req);
            }
        } finally {
            // REF284-4 (anti-leak): autoRelease is off (see the constructor), so the request is released here, once, on every path, also when the copy above throws, and before anything is handed to another thread.
            // What the business thread needs is copied to the heap above (strings, the headers object): no ByteBuf crosses the thread boundary, so there is no retain() to balance, and the 429 path has nothing left to release
            ReferenceCountUtil.release(req);
        }
//        if (dataSize > _5MB) {
//            ServiceError e = new ServiceError(BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT, null, "Upload file cannot over 5MB", null);
//            SessionContext ioc = SessionContext.build(hitIndex).txt(e.toJson()).status(HttpResponseStatus.INSUFFICIENT_STORAGE).errorCode(BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT).level(Level.DEBUG);
//            NioHttpUtil.sendText(ctx, true, null, ioc.status(), ioc.txt(), ioc.contentType(), true);
//            return;
//        }
        final String requestMetaInfo = requestMetaInfo(ctx, txId, protocol, httpMethod, httpRequestUriRaw, isKeepAlive, requestDataBytes);
        log.debug(() -> requestMetaInfo);
        final SessionContext context = SessionContext.build(ctx, txId, hitIndex, start, requestHeaders, protocol, httpMethod, httpRequestUriRaw, httpPostRequestBody).responseHeaders(nioCfg.getServerDefaultResponseHeaders()).clientAcceptContentType(requestHeaders.get(HttpHeaderNames.ACCEPT));
        if (overloaded) {
            rejectTooManyRequests(ctx, context, isKeepAlive, null, txId, start, requestMetaInfo, requestHeaders); // REF284-4 (429): at the limit, no thread is created for the request
            return;
        }

        //ScopedValue.where(SessionContext.SESSION_CONTEXT, ioc).run(() -> {
        Runnable asyncTask = () -> {
            final Thread thread = Thread.currentThread();
            final String threadName = thread.getName(); // REF284-R3Minor5: given back at the end of the request
            long queuingTime = System.currentTimeMillis() - start;
            ThreadContext.put(BootConstants.SYS_PROP_HITINDEX, "-" + hitIndex);// REF269-2
            NioServer.IDLE_EVENT_MONITOR.resetIdleTimer(txId + " " + httpRequestUriRaw);
            String acceptCharset = requestHeaders.get(HttpHeaderNames.ACCEPT_CHARSET);
            if (StringUtils.isNotBlank(acceptCharset)) {
                context.charsetName(acceptCharset);//.contentType(SessionContext.CONTENT_TYPE_JSON_ + acceptCharset); do not build content type with charset now, don't know charset valid or not
            }
            long responseDataBytes = -1;
            Throwable ioEx = null;
            long processTime = -1;
            ProcessorSettings processorSettings = null;
            Map<String, List<String>> parameters = null;
            String httpRequestUri = httpRequestUriRaw;
            try {
                UrlSanitizer.UrlSanitized urlSanitizedVo = UrlSanitizer.cleanUrl(httpRequestUriRaw);
                final String urlSanitized = urlSanitizedVo.cleanedURL();
                // REF283-18.4: cleanPath is already decoded (once) and checked, it is used as it is; only the query string is decoded here
                httpRequestUri = urlSanitizedVo.cleanPath() == null ? "" : urlSanitizedVo.cleanPath();
                parameters = new QueryStringDecoder(urlSanitizedVo.cleanQuery() == null ? "" : urlSanitizedVo.cleanQuery(), StandardCharsets.UTF_8, false).parameters();
                if (urlSanitizedVo.isPathTraversal() || !httpRequestUriRaw.equals(urlSanitized)) {
                    context.memo("URL_Received", httpRequestUriRaw);
                    context.memo("URLSanitized", urlSanitized);
                    context.memo("URLQueryPath", httpRequestUri);
                }
                if (urlSanitizedVo.isPathTraversal()) {
                    Err err = new Err(BootErrorCode.BAD_REQUEST_DATA, null, "Invalid URL", null, "PathTraversal URL: " + httpRequestUriRaw);
                    context.error(err).status(HttpResponseStatus.BAD_REQUEST);
                } else if (!isDecoderSuccess) {
                    Throwable cause = decoderFailure; // REF284-4: copied before the request was released
                    Err err = new Err(BootErrorCode.NIO_REQUEST_BAD_ENCODING, null, cause == null ? "" : cause.getMessage(), null, cause == null ? null : cause.toString()); // REF283-16.12e
                    // REF284-Minor3: a body that is over nio.server.HttpObjectAggregator.maxContentLength is the 413 that the aggregator wrote itself, out of the order of the requests of the connection. It is written here now, in its order
                    context.error(err).status(cause instanceof TooLongHttpContentException ? HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE : HttpResponseStatus.BAD_REQUEST);
                } else {
                    String error = GeoIpUtil.callerAddressFilter(context.remoteIP(), nioCfg.getCallerAddressFilterWhitelistRules(), nioCfg.getCallerAddressFilterBlacklistRules(), nioCfg.getCallerAddressFilterOption()); // REF284-R3Minor4
                    if (error != null) {
                        Err err = new Err(BootErrorCode.AUTH_FORBIDDEN_IP, null, "Blocked caller IP", null, "Blocked caller IP: " + error);
                        context.error(err).status(HttpResponseStatus.FORBIDDEN);
                    } else {
                        String request = httpMethod + httpRequestUri;
                        error = SecurityUtil.whitelistbalcklistilter("request", request, nioCfg.getRequestFilterWhitelist(), nioCfg.getRequestFilterBlacklist());
                        if (error != null) {
                            Err err = new Err(BootErrorCode.AUTH_FORBIDDEN_REQUEST, null, "Blocked URL", null, "Blocked URL: " + error);
                            context.error(err).status(HttpResponseStatus.FORBIDDEN);
                        } else {
                            processorSettings = service(ctx, requestHeaders, httpMethod, httpRequestUri, parameters, httpPostRequestBody, context);
                        }
                    }
                }
                if (BoundedVirtualThreadExecutor.isCurrentTaskTimedOut()) { // REF284-NM1
                    onServiceTimeout(context, null);
                }
                processTime = System.currentTimeMillis() - start;
                responseDataBytes = NioHttpUtil.sendResponse(ctx, isKeepAlive, context, this, processorSettings);
                context.poi(BootPoi.SERVICE_END);
            } catch (IllegalArgumentException ex) {
                // may caused by queryStringDecoder.parameters() when process query string contains invalid hex byte, like '%', below are sample requests:
                // /jackrabbit/search.jsp?q=%"<script>alert(1770213717)</script>
                // /?action:%{(new java.lang.ProcessBuilder(new java.lang.String[]{'id'})).start()}
                ioEx = ex;
                Err e = new Err(BootErrorCode.BAD_REQUEST_DATA, null, "Unable to serve client request", ex);
                context.error(e).status(HttpResponseStatus.BAD_REQUEST).level(Level.WARN);
                responseDataBytes = sendError(ctx, isKeepAlive, context, processorSettings, null);
            } catch (Throwable ex) { // REF284-R3M5: an Error too. It was Exception: a StackOverflowError, a NoClassDefFoundError, an AssertionError ... ended the thread without an answer, and the report said 200
                ioEx = ex;
                responseDataBytes = sendError(ctx, isKeepAlive, context, processorSettings, ex);
                if (ex instanceof VirtualMachineError vmError && !(ex instanceof StackOverflowError)) {
                    throw vmError; // after the answer and the report (finally): an OutOfMemoryError goes on to the handler of the thread, as it did
                }
            } finally {
                try {
                    NioCounter.SentPerSec.increment();
                    long responseTime = System.currentTimeMillis() - start;
                    this.afterService(requestHeaders, httpMethod, httpRequestUri, parameters, httpPostRequestBody, context);
                    String report = null;
                    try {
                        boolean overtime = responseTime > nioCfg.getBizTimeoutWarnThresholdMs();
                        HttpResponseStatus status = context.status();
                        Level level = context.level();
                        if ((overtime || status.code() >= 400) && level.isLessSpecificThan(Level.WARN)) {
                            level = Level.WARN;
                        }
                        if (log.isEnabled(level)) {
                            boolean isTraceAll = BootConstants.isDebugMode();
                            if (!isTraceAll && requestHeaders.contains(HttpHeaderNames.AUTHORIZATION)) {
                                requestHeaders.set(HttpHeaderNames.AUTHORIZATION, BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT);// protect authenticator token from being logged
                            }
                            StringBuilder sb = new StringBuilder();
                            context.reportOverall(queuingTime, processTime, responseTime, sb);
                            context.reportPOI(nioCfg, sb);
                            String sanitizedUserInput = SecurityUtil.sanitizeCRLF(httpPostRequestBody);// CWE-117 False Positive prove
                            verboseClientServerCommunication(nioCfg, requestHeaders, requestDataBytes, sanitizedUserInput, context.responseHeaders(), responseDataBytes, context.txt(), context, sb, isTraceAll);
                            context.reportMemo(sb, log.getLevel());
                            context.reportError(sb);
                            sb.append(BootConstants.BR);
                            report = sb.toString();
                            if (!isTraceAll && processorSettings != null) {
                                //isSendRequestParsingErrorToClient
                                ProcessorSettings.LogSettings logSettings = processorSettings.getLogSettings();
                                if (logSettings != null) {
                                    List<String> protectedDataFields = logSettings.getProtectDataFieldsFromLogging();
                                    if (protectedDataFields != null) {
                                        for (String protectedDataField : protectedDataFields) {
                                            report = FormatterUtil.replaceDataField(report, protectedDataField, BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT);
                                        }
                                    }
                                }
                            }
                            report = beforeLogging(report, requestHeaders, httpMethod, httpRequestUriRaw, httpPostRequestBody, context, queuingTime, processTime, responseTime, responseDataBytes, ioEx);
                            // should only sanitize user input: report = SecurityUtil.sanitizeCRLF(report);
                            log.log(level, "{}", report);// CWE-117 False Positive
                        }
                    } catch (Exception ex) {
                        log.fatal("logging failed \n{}", report, ex);// CWE-117 False Positive
                    }
                    try {
                        afterLogging(report, requestHeaders, httpMethod, httpRequestUriRaw, httpPostRequestBody, context, queuingTime, processTime, responseTime, responseDataBytes, ioEx);
                    } catch (Exception ex) {
                        log.error("afterLogging failed", ex);
                    }
                } finally {
                    ThreadContext.remove(BootConstants.SYS_PROP_HITINDEX);// REF269-2
                    // REF284-R3Minor5: the caller in the name of the thread (BootHttpRequestHandler.authenticationCheck, REF273-1) is for the logs of this request, its report included. A thread of a pool (the
                    // modes CPU, IO and Mixed) kept it, and the next request of the thread, anonymous or of another caller, was logged in the name of this one. A virtual thread ends with the request
                    if (!threadName.equals(thread.getName())) {
                        thread.setName(threadName);
                    }
                    //ioc.clear();
                }
            }
        };
        final var channel = ctx.channel();
        HttpIdleStateHandler.requestStarted(channel); // REF283-V5-08: a request that is being processed keeps the connection open
        try {
            // REF284-4 (anti-blocking, permit): the business executor takes its permit here, on the event loop, with a non-blocking tryAcquire(): a request above the limit is rejected at once, no virtual thread is created for it
            // and nothing waits. The permit goes back when the task ends (finally in the virtual thread), or here, in the executor, when the thread could not be started
            nioCfg.getBizExecutor().execute(() -> {
                try {
                    asyncTask.run();
                } finally {
                    HttpIdleStateHandler.requestEndedAfterTheAnswer(ctx); // REF284-R3Minor9: after the writes of the answer, it was at once
                }
            });
        } catch (RejectedExecutionException ex) {
            HttpIdleStateHandler.requestEnded(channel);
            rejectTooManyRequests(ctx, context, isKeepAlive, ex, txId, start, requestMetaInfo, requestHeaders);
        } catch (Throwable ex) {
            HttpIdleStateHandler.requestEnded(channel);
            long queuingTime = System.currentTimeMillis() - start;
            //SessionContext ioc = SessionContext.build(ctx, txId, hitIndex, start, requestHeaders, httpMethod, httpRequestUri, httpPostRequestBody).responseHeaders(nioCfg.getServerDefaultResponseHeaders()).clientAcceptContentType(requestHeaders.get(HttpHeaderNames.ACCEPT));
            Err e = new Err(BootErrorCode.NIO_UNEXPECTED_EXECUTOR_FAILURE, null, "NIO unexpected executor failure", ex);
            context.error(e).status(HttpResponseStatus.INTERNAL_SERVER_ERROR).level(Level.FATAL);
            long responseDataBytes = sendError(ctx, isKeepAlive, context, null, null); // REF284-R3M5
            StringBuilder sb = new StringBuilder();
            sb.append("request_").append(txId).append("=").append(ex.toString())
                    .append("ms\n\t").append(requestMetaInfo).append("\n\tresponse#").append(txId)
                    .append("=").append(context.status())
                    .append(", errorCode=").append(e.getErrorCode())
                    .append(", queuing=").append(queuingTime)
                    .append("ms, cont.len=").append(responseDataBytes)
                    .append("\n\t1req.headers=").append(maskSensitiveHeaders(requestHeaders))
                    .append("\n\t4resp.body=").append(context.txt());
            log.fatal(sb.toString());
        }
        //});
    }

    /**
     * REF284-4: a snapshot of the limit of the business executor, taken without a permit and without a wait (the caller is an event loop, it must never wait). Override it to apply another overload policy.
     *
     * @return true when the business executor is a {@link BoundedVirtualThreadExecutor} that has no permit left, so that it rejects the next request
     */
    protected boolean isBizExecutorSaturated() {
        return nioCfg.getBizExecutor() instanceof BoundedVirtualThreadExecutor bounded && bounded.isSaturated();
    }

    /**
     * REF284-NM1: the task of this request ran over {@code nio.server.BizExecutor.TaskTimeoutSeconds}, so its thread was interrupted (a dependency that does not answer would keep the request, and its permit, for
     * ever). A request that failed, because {@link #service} turned the exception that the interrupt caused into a 5xx answer, or because the exception escaped from it, is answered 504 Gateway Timeout with the
     * level WARN: the failure of the thing that was cut short is not the problem of this request. What the service had set as its error is kept in the internal info of the new one. A request that ended with a normal
     * answer keeps it. Override it to answer in another way.
     *
     * @param ex the exception that escaped from {@code service}, null when it returned
     */
    protected void onServiceTimeout(final SessionContext context, final Throwable ex) {
        Thread.interrupted(); // the interrupt has done its work: this thread writes the answer and the log
        if (ex == null && context.status().code() < 500) {
            return;
        }
        Err first = context.hasError() ? context.errors().get(0) : null;
        Throwable cause = ex != null ? ex : first == null ? null : first.getCause();
        String info = "the request ran for more than " + nioCfg.getTpeTaskTimeoutSeconds() + " seconds and its thread was interrupted" + (first == null || first.getInternalInfo() == null ? "" : ": " + first.getInternalInfo());
        context.errors(null);
        context.status(HttpResponseStatus.GATEWAY_TIMEOUT).error(new Err(BootErrorCode.SERVICE_TIMEOUT, null, "Service timeout, try again later", cause, info)).level(Level.WARN);
    }

    /**
     * REF284-R3M5: the answer to a request whose service, or whose answer, failed. What the failed attempt left in the context is dropped (a file, data or a redirect was sent again, and failed again), the error is
     * set from the failure, and it is sent. When that fails too ({@code beforeSendingError} of the application, the serialization of the error, a {@code ResponseEncoder}, an override of {@link #onServiceTimeout}
     * ... threw), the last resort is sent ({@link NioHttpUtil#sendLastResort}: no code of the application, and the connection is closed). It was the same call again: a second failure left the request without
     * an answer, and its connection, with the requests pipelined behind it, until the idle timeout.
     *
     * @param failure the exception that ended the service or its answer: the error is 504 when the task ran over its limit ({@link #onServiceTimeout}), 500 otherwise; null when the caller set the error
     * @return the length of the body that was sent
     */
    private long sendError(final ChannelHandlerContext ctx, final boolean isKeepAlive, final SessionContext context, final ProcessorSettings processorSettings, final Throwable failure) {
        try {
            NioHttpUtil.dropFailedAnswer(context);
            if (failure != null) {
                if (BoundedVirtualThreadExecutor.isCurrentTaskTimedOut()) { // REF284-NM1: the interrupt of the limit of the time ended the service with this exception
                    onServiceTimeout(context, failure);
                } else {
                    Err e = new Err(BootErrorCode.NIO_UNEXPECTED_SERVICE_FAILURE, null, "Failed to serve client request", failure);
                    context.error(e).status(HttpResponseStatus.INTERNAL_SERVER_ERROR).level(Level.FATAL);
                }
            }
            return NioHttpUtil.sendResponse(ctx, isKeepAlive, context, this, processorSettings);
        } catch (Throwable ex) {
            String refHeaderName = processorSettings == null ? BootConstants.RESPONSE_HEADER_KEY_REF : processorSettings.getHttpServiceResponseHeaderName_Reference();
            long sent = NioHttpUtil.sendLastResort(ctx, context, refHeaderName);
            context.memo("lastResort", String.valueOf(ex));
            long held = LAST_RESORT_LOG_LIMITER.tryAcquire();
            if (held >= 0) {
                log.error("request_" + context.txId() + ": the answer of its error failed, the last resort was sent and the connection is closed" + (held > 0 ? " (" + held + " more since the last report)" : ""), ex);
            }
            return sent;
        }
    }

    /**
     * REF284-4: the 429 Too Many Requests answer of a request that the business executor rejected, or is about to reject. It is built and written on the event loop (non-blocking {@code ctx.writeAndFlush} in
     * {@link NioHttpUtil}), no virtual thread and no permit are involved, and the ByteBuf of the request is already released by channelRead0. The answer has Content-Length and Content-Type (the error body), and
     * Retry-After ({@code nio.server.BizExecutor.RejectedRetryAfterSeconds}); the connection is closed after it when the request is not keep-alive, or when {@code nio.server.BizExecutor.RejectedCloseConnection} is on
     * (overload protection).
     *
     * @param cause the rejection of the executor, null when the request was turned away before it reached the executor
     */
    private void rejectTooManyRequests(final ChannelHandlerContext ctx, final SessionContext context, final boolean isKeepAlive, final RejectedExecutionException cause, final String txId, final long start, final String requestMetaInfo, final HttpHeaders requestHeaders) {
        long queuingTime = System.currentTimeMillis() - start;
        Err e = new Err(BootErrorCode.NIO_TOO_MANY_REQUESTS, null, "Too many request, try again later", cause);
        context.error(e).status(HttpResponseStatus.TOO_MANY_REQUESTS).level(Level.FATAL);
        int retryAfterSeconds = nioCfg.getTpeRejectedRetryAfterSeconds();
        if (retryAfterSeconds > 0) {
            context.responseHeader(HttpHeaderNames.RETRY_AFTER.toString(), retryAfterSeconds);
        }
        // a connection that is not keep-alive, or the overload protection policy: NioHttpUtil adds "Connection: close" and the ChannelFutureListener.CLOSE
        // REF284-R3M5: when the answer fails (beforeSendingError of the application), the last resort 429: it was the end of the connection without an answer
        long responseDataBytes = sendError(ctx, isKeepAlive && !nioCfg.isTpeRejectedCloseConnection(), context, null, null);

        long held = REJECTED_LOG_LIMITER.tryAcquire(); // REF284-C2: the executor that is at its limit rejects every request above it, the log of one per second tells it
        if (held >= 0) {
            StringBuilder sb = new StringBuilder();
            sb.append("request_").append(txId).append("=").append(cause == null ? "the business executor is at its limit" : cause.toString())
                    .append("\n\t").append(requestMetaInfo).append("\n\tresponse#").append(txId)
                    .append("=").append(context.status())
                    .append(", errorCode=").append(e.getErrorCode())
                    .append(", queuing=").append(queuingTime)
                    .append("ms, cont.len=").append(responseDataBytes)
                    .append("\n\t1req.headers=").append(maskSensitiveHeaders(requestHeaders))
                    .append("\n\t4resp.body=").append(context.txt());
            if (held > 0) {
                sb.append("\n\t").append(held).append(" more requests were rejected (429) since the last report");
            }
            log.fatal(sb.toString());
        }
    }

    protected final String me = ", hdl=" + this.toString();

    protected String info(ChannelHandlerContext ctx) {
        return new StringBuilder()
                .append(", chn=").append(ctx.channel())
                .append(", ctx=").append(ctx.hashCode())
                .append(me)
                .toString();
    }

    protected String requestMetaInfo(ChannelHandlerContext ctx, String hitIndex, String protol, HttpMethod httpMethod, String httpRequestUriRaw, boolean isKeepAlive, long requestDataBytes) {
        StringBuilder sb = new StringBuilder().append(protol)
                .append("_request_").append(hitIndex)
                .append("=").append(httpMethod).append(" ").append(httpRequestUriRaw)
                .append(", requestDataBytes=").append(requestDataBytes)
                .append(", KeepAlive=").append(isKeepAlive)
                .append(", chn=").append(ctx.channel())
                .append(", ctx=").append(ctx.hashCode())
                .append(me);
        return sb.toString();
    }

    public static void verboseClientServerCommunication(NioConfig cfg, HttpHeaders requestHeaders, long requestDataBytes, String httpPostRequestBody, HttpHeaders responseHeaders, long responseDataBytes, String responseBody, SessionContext context, StringBuilder sb, boolean isTraceAll) {
        boolean isInFilter = false;
        // 3a. caller filter
        Caller caller = context.caller();
        NioConfig.VerboseTargetUserType verboseTargetUserType = cfg == null ? NioConfig.VerboseTargetUserType.ignore : cfg.getFilterUserType();
        switch (verboseTargetUserType) {
            case ignore:
                isInFilter = true;
                break;
            case uid:
                if (StringUtils.isNotBlank(context.callerId())) {
                    isInFilter = cfg.getFilterCallerNameSet().contains(context.callerId());
                }
                break;
            case id:
                if (caller != null && caller.getId() != null) {
                    Long target = caller.getId().longValue();
                    Set<Long> s = cfg.getFilterCallerIdSet();
                    if (s == null) {
                        isInFilter = target >= cfg.getFilterCallerIdFrom() && target <= cfg.getFilterCallerIdTo();
                    } else {
                        isInFilter = s.contains(target);
                    }
                }
                break;
            case group:
                if (caller != null) {
                    isInFilter = cfg.getFilterCallerNameSet().stream().anyMatch((target) -> (caller.isInGroup(target)));
                }
                break;
            case role:
                if (caller != null) {
                    isInFilter = cfg.getFilterCallerNameSet().stream().anyMatch((target) -> (caller.isInRole(target)));
                }
                break;
        }
        if (!isInFilter) {
            return;
        }
        // 3b. code filter
        isInFilter = false;
        NioConfig.VerboseTargetCodeType verboseTargetCodeType = cfg == null ? NioConfig.VerboseTargetCodeType.all : cfg.getFilterCodeType();
        Set<Long> s = cfg == null ? null : cfg.getFilterCodeSet();
        switch (verboseTargetCodeType) {
            case all:
                isInFilter = true;
                break;
            case ignore:
                isInFilter = false;
                break;
            case HttpStatusCode:
                long target = context.status().code();
                if (s == null) {
                    isInFilter = target >= cfg.getFilterCodeRangeFrom() && target <= cfg.getFilterCodeRangeTo();
                } else {
                    isInFilter = s.contains(target);
                }
                break;
            case ApplicationErrorCode:
                ServiceError e = context.error();
                if (e == null) {
                    break;
                }
                for (Err j : e.getErrors()) {
                    String errorCode = j.getErrorCode();
                    try {
                        target = Integer.parseInt(errorCode);
                        if (s == null) {
                            isInFilter = target >= cfg.getFilterCodeRangeFrom() && target <= cfg.getFilterCodeRangeTo();
                        } else {
                            isInFilter = s.contains(target);
                        }
                    } catch (Exception ex) {
                    }
                    if (isInFilter) {
                        break;
                    }
                }
//                target = ioc.errorCode();
//                if (s == null) {
//                    isInFilter = target >= instance.getFilterCodeRangeFrom() && target <= instance.getFilterCodeRangeTo();
//                } else {
//                    isInFilter = s.contains(target);
//                }
                break;
        }
        if (!isInFilter) {
            return;
        }

        // 3c. verbose aspect
        // 3.1 request responseHeader
        boolean isVerbose = cfg == null ? true : cfg.isVerboseReqHeader();
        sb.append("\n\t1.client_req.headers=").append(isTraceAll ? requestHeaders : context.logRequestHeader() && isVerbose ? maskSensitiveHeaders(requestHeaders) : BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT);
        // 3.2 request body
        isVerbose = cfg == null ? true : cfg.isVerboseReqContent();
        sb.append("\n\t2.client_req.body(").append(requestDataBytes).append(" bytes)=").append((isTraceAll || context.logRequestBody() && isVerbose) ? httpPostRequestBody : BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT);
        // 3.3 ioc responseHeader
        isVerbose = cfg == null ? true : cfg.isVerboseRespHeader();
        sb.append("\n\t3.server_resp.headers=").append(isTraceAll ? responseHeaders : context.logResponseHeader() && isVerbose ? maskSensitiveHeaders(responseHeaders) : BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT);
        // 3.4 ioc body
        isVerbose = cfg == null ? true : cfg.isVerboseRespContent();
        sb.append("\n\t4.server_resp.body(").append(responseDataBytes).append(" bytes)=").append((isTraceAll || context.logResponseBody() && isVerbose) ? responseBody : BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT);
    }

    /**
     * REF283-18.2: credentials in headers (token, cookie, API key) must not be written to the log, the original headers are not changed
     */
    protected static HttpHeaders maskSensitiveHeaders(HttpHeaders headers) {
        if (headers == null || BootConstants.isDebugMode()) {
            return headers;
        }
        HttpHeaders masked = null;
        for (String name : BootConstants.SENSITIVE_HEADERS) {
            if (headers.contains(name)) {
                if (masked == null) {
                    masked = headers.copy();
                }
                masked.set(name, BootConstants.LOGGING_PROTECTED_CONTENT_REPLACEMENT);
            }
        }
        return masked == null ? headers : masked;
    }

    abstract protected ProcessorSettings service(final ChannelHandlerContext ctx, final HttpHeaders httpHeaders, final HttpMethod httpMethod, final String httpRequestPath, final Map<String, List<String>> queryParams, final String httpPostRequestBody, final SessionContext context);

    abstract protected void afterService(final HttpHeaders httpHeaders, final HttpMethod httpMethod, final String httpRequestPath, final Map<String, List<String>> queryParams, final String httpPostRequestBody, final SessionContext context);

    abstract protected String beforeLogging(final String originallLogContent, final HttpHeaders httpHeaders, final HttpMethod httpMethod, final String httpRequestUri, final String httpPostRequestBody,
                                            final SessionContext context, long queuingTime, long processTime, long responseTime, long responseDataBytes, Throwable ioEx) throws Exception;

    abstract protected void afterLogging(final String logContent, final HttpHeaders httpHeaders, final HttpMethod httpMethod, final String httpRequestUri, final String httpPostRequestBody,
                                         final SessionContext context, long queuingTime, long processTime, long responseTime, long responseDataBytes, Throwable ioEx) throws Exception;

    protected RequestProcessor getRequestProcessor(final HttpMethod httpMethod, final String httpRequestPath) {
        return JaxRsRequestProcessorManager.getRequestProcessor(httpMethod, httpRequestPath);
    }
}
