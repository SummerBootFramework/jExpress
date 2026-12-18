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
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.security.UrlSanitizer;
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
        boolean isDecoderSuccess = req.decoderResult().isSuccess();

//        if (HttpUtil.is100ContinueExpected(req)) {
//            ctx.write(new DefaultFullHttpResponse(HTTP_1_1, CONTINUE, Unpooled.EMPTY_BUFFER));
//        }
        final String protocol = req.protocolVersion().toString();
        final long requestDataBytes = req.content().capacity();
        final HttpMethod httpMethod = req.method();
        final String httpRequestUriRaw = req.uri();
        final boolean isKeepAlive = HttpUtil.isKeepAlive(req);
        final HttpHeaders requestHeaders = req.headers();
        final String httpPostRequestBody;// = NioHttpUtil.getHttpPostBodyString(req);
        if (HttpMethod.GET.equals(httpMethod) || HttpMethod.HEAD.equals(httpMethod)) {
            httpPostRequestBody = null;
        } else {
            httpPostRequestBody = NioHttpUtil.getHttpPostBodyString(req);
        }
        ReferenceCountUtil.release(req);

//        if (dataSize > _5MB) {
//            ServiceError e = new ServiceError(BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT, null, "Upload file cannot over 5MB", null);
//            SessionContext ioc = SessionContext.build(hitIndex).txt(e.toJson()).status(HttpResponseStatus.INSUFFICIENT_STORAGE).errorCode(BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT).level(Level.DEBUG);
//            NioHttpUtil.sendText(ctx, true, null, ioc.status(), ioc.txt(), ioc.contentType(), true);
//            return;
//        }
        final String requestMetaInfo = requestMetaInfo(ctx, txId, protocol, httpMethod, httpRequestUriRaw, isKeepAlive, requestDataBytes);
        log.debug(() -> requestMetaInfo);
        final SessionContext context = SessionContext.build(ctx, txId, hitIndex, start, requestHeaders, protocol, httpMethod, httpRequestUriRaw, httpPostRequestBody).responseHeaders(nioCfg.getServerDefaultResponseHeaders()).clientAcceptContentType(requestHeaders.get(HttpHeaderNames.ACCEPT));

        //ScopedValue.where(SessionContext.SESSION_CONTEXT, ioc).run(() -> {
        Runnable asyncTask = () -> {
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
                    Throwable cause = req.decoderResult().cause();
                    Err err = new Err(BootErrorCode.NIO_REQUEST_BAD_ENCODING, null, cause == null ? "" : cause.getMessage(), null, cause == null ? null : cause.toString()); // REF283-16.12e
                    context.error(err).status(HttpResponseStatus.BAD_REQUEST);
                } else {
                    String error = GeoIpUtil.callerAddressFilter(context.remoteIP(), nioCfg.getCallerAddressFilterWhitelist(), nioCfg.getCallerAddressFilterBlacklist(), nioCfg.getCallerAddressFilterOption());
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
                responseDataBytes = NioHttpUtil.sendResponse(ctx, isKeepAlive, context, this, processorSettings);
            } catch (Exception ex) {
                ioEx = ex;
                Err e = new Err(BootErrorCode.NIO_UNEXPECTED_SERVICE_FAILURE, null, "Failed to serve client request", ex);
                context.error(e).status(HttpResponseStatus.INTERNAL_SERVER_ERROR).level(Level.FATAL);
                responseDataBytes = NioHttpUtil.sendResponse(ctx, isKeepAlive, context, this, processorSettings);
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
                    //ioc.clear();
                }
            }
        };
        final var channel = ctx.channel();
        HttpIdleStateHandler.requestStarted(channel); // REF283-V5-08: a request that is being processed keeps the connection open
        try {
            nioCfg.getBizExecutor().execute(() -> {
                try {
                    asyncTask.run();
                } finally {
                    HttpIdleStateHandler.requestEnded(channel);
                }
            });
        } catch (RejectedExecutionException ex) {
            HttpIdleStateHandler.requestEnded(channel);
            long queuingTime = System.currentTimeMillis() - start;
            //SessionContext ioc = SessionContext.build(ctx, txId, hitIndex, start, requestHeaders, httpMethod, httpRequestUri, httpPostRequestBody).responseHeaders(nioCfg.getServerDefaultResponseHeaders()).clientAcceptContentType(requestHeaders.get(HttpHeaderNames.ACCEPT));
            Err e = new Err(BootErrorCode.NIO_TOO_MANY_REQUESTS, null, "Too many request, try again later", ex);
            context.error(e).status(HttpResponseStatus.TOO_MANY_REQUESTS).level(Level.FATAL);
            long responseDataBytes = NioHttpUtil.sendResponse(ctx, isKeepAlive, context, this, null);

            long held = REJECTED_LOG_LIMITER.tryAcquire(); // REF284-C2: the pool that is full rejects every request above its limit, the log of one per second tells it
            if (held >= 0) {
                StringBuilder sb = new StringBuilder();
                sb.append("request_").append(txId).append("=").append(ex.toString())
                        .append("ms\n\t").append(requestMetaInfo).append("\n\tresponse#").append(txId)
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
        } catch (Throwable ex) {
            HttpIdleStateHandler.requestEnded(channel);
            long queuingTime = System.currentTimeMillis() - start;
            //SessionContext ioc = SessionContext.build(ctx, txId, hitIndex, start, requestHeaders, httpMethod, httpRequestUri, httpPostRequestBody).responseHeaders(nioCfg.getServerDefaultResponseHeaders()).clientAcceptContentType(requestHeaders.get(HttpHeaderNames.ACCEPT));
            Err e = new Err(BootErrorCode.NIO_UNEXPECTED_EXECUTOR_FAILURE, null, "NIO unexpected executor failure", ex);
            context.error(e).status(HttpResponseStatus.INTERNAL_SERVER_ERROR).level(Level.FATAL);
            long responseDataBytes = NioHttpUtil.sendResponse(ctx, isKeepAlive, context, this, null);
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
