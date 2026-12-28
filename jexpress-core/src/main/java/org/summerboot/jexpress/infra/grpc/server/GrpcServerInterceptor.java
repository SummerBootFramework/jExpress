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

package org.summerboot.jexpress.infra.grpc.server;

import com.google.inject.Inject;
import io.grpc.Context;
import io.grpc.ForwardingServerCall;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Grpc;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.api.auth.Authenticator;
import org.summerboot.jexpress.api.auth.Caller;
import org.summerboot.jexpress.api.cache.AuthTokenCache;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.ProcessorSettings;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.api.grpc.GrpcConstants;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.infra.grpc.server.config.GrpcServerConfig;
import org.summerboot.jexpress.integration.HealthMonitor;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.security.auth.BootAuthenticator;
import org.summerboot.jexpress.util.concurrent.BoundedVirtualThreadExecutor;
import org.summerboot.jexpress.util.net.GeoIpUtil;
import org.summerboot.jexpress.util.time.TimeUtil;

import java.net.SocketAddress;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class GrpcServerInterceptor implements ServerInterceptor {

    @Inject
    protected Authenticator authenticator;

    @Inject
    protected AuthTokenCache authTokenCache;

    /**
     * gRPC JWT verification
     *
     * @param <ReqT>
     * @param <RespT>
     * @param serverCall
     * @param metadata
     * @param serverCallHandler
     * @return
     */
    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(ServerCall<ReqT, RespT> serverCall, Metadata metadata, ServerCallHandler<ReqT, RespT> serverCallHandler) {
        Status status = null;
        Context ctx = Context.current();
        long start = System.currentTimeMillis();
        Caller caller = null;
        String jti = null;
        try {
            GrpcServerConfig grpcServerCfg = GrpcServerConfig.cfg;
            SocketAddress remoteAddr = serverCall.getAttributes().get(Grpc.TRANSPORT_ATTR_REMOTE_ADDR);
            String error = GeoIpUtil.callerAddressFilter(remoteAddr, grpcServerCfg.getCallerAddressFilterWhitelistRules(), grpcServerCfg.getCallerAddressFilterBlacklistRules(), grpcServerCfg.getCallerAddressFilterOption()); // REF284-R3Minor4
            if (error != null) {
                //Err err = new Err(BootErrorCode.AUTH_INVALID_IP, null, null, null, "Invalid IP address: " + error);
                log.warn("gRPC caller is blocked: {}", SecurityUtil.sanitizeCRLF(error));// CWE-117 False Positive prove, REF283-19.5: the filter details stay in the log, not in the status sent to the client
                status = Status.PERMISSION_DENIED.withDescription(BootAuthenticator.ERROR + "Blocked caller IP");
            } else {
                ctx = ctx.withValue(GrpcConstants.GrpcCallerAddr, remoteAddr);
                String headerValueAuthorization = metadata.get(GrpcConstants.Authorization);
                if (headerValueAuthorization == null) {
                    //status = Status.UNAUTHENTICATED.withDescription(ERROR + "Authorization header is missing");
                    //return Contexts.interceptCall(Context.current(), serverCall, metadata, serverCallHandler);
                    status = null;
                } else if (!headerValueAuthorization.startsWith(GrpcConstants.BEARER_TYPE)) {
                    status = Status.UNAUTHENTICATED.withDescription(BootAuthenticator.ERROR + "Unknown authorization type, non " + GrpcConstants.BEARER_TYPE + " token provided");
                } else {
                    String jwt = headerValueAuthorization.substring(GrpcConstants.BEARER_TYPE.length()).trim();
                    SessionContext context = SessionContext.build(0);
                    caller = authenticator.verifyToken(jwt, authTokenCache, null, context);
                    if (caller == null) {
                        String desc = context.error().getErrors().get(0).getErrorDesc();
                        if (StringUtils.isBlank(desc)) {
                            desc = context.status() + "";
                        }
                        status = Status.UNAUTHENTICATED.withDescription(BootAuthenticator.ERROR + desc);
                        //throw new StatusRuntimeException(status);
                    } else {
                        ctx = ctx.withValue(GrpcConstants.GrpcCaller, caller);
                        jti = context.callerId();
                        if (jti != null) {
                            ctx = ctx.withValue(GrpcConstants.GrpcCallerId, jti);
                        }
                        //return Contexts.interceptCall(ctx, serverCall, metadata, serverCallHandler);
                        status = null;
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("gRPC authentication failed", ex);// REF283-19.5: the exception message is not sent to the client
            status = Status.UNAUTHENTICATED.withDescription(BootAuthenticator.ERROR + "Authentication failed").withCause(ex);
        }

        if (status == null) {
            // success process
            //return Contexts.interceptCall(ctx, serverCall, metadata, serverCallHandler);
            return interceptCallEx(start, caller, jti, ctx, serverCall, metadata, serverCallHandler);
        }
        // error process
        serverCall.close(status, metadata);
        return new ServerCall.Listener<ReqT>() {
        };
    }

    protected final static Logger log = LogManager.getLogger(GrpcServerInterceptor.class);

    protected <ReqT, RespT> ServerCall.Listener<ReqT> interceptCallEx(long startTs, Caller caller, String jti, Context ctx, ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
        String fullMethodName = call.getMethodDescriptor().getFullMethodName();
        if (HealthMonitor.isShuttingDown() && fullMethodName != null && isPing(fullMethodName)) {
            // REF284-R3M4: like the ping of the HTTP server (503): a load balancer takes the instance out while the process shuts down (shutdown.DelaySeconds), the other calls are still served
            log.debug("gRPC ping is answered UNAVAILABLE, the server is shutting down");
            call.close(Status.UNAVAILABLE.withDescription("Service is shutting down"), new Metadata());
            return new ForwardingServerCallListener.SimpleForwardingServerCallListener(new ServerCall.Listener<ReqT>() {
            }) {
            };
        }
        String[] requiredHealthChecks = GrpcServer.getRequiredHealthChecks(fullMethodName);
        if (requiredHealthChecks == null) {
            requiredHealthChecks = GrpcServerConfig.cfg.getDefaultRequiredHealthChecks();
        }
        HealthMonitor.EmptyHealthCheckPolicy emptyHealthCheckPolicy = GrpcServerConfig.cfg.getEmptyHealthCheckPolicy();
        Set<String> failedHealthChecks = new HashSet<>();
        boolean isHealthCheckFailed = HealthMonitor.isRequiredHealthChecksFailed(requiredHealthChecks, emptyHealthCheckPolicy, failedHealthChecks);
        if (isHealthCheckFailed) {
            // REF283-19.5: like the HTTP response, the status has a fixed description, the failed health checks stay in the log
            log.debug("gRPC call is rejected, failed health checks: {}", failedHealthChecks);
            call.close(Status.FAILED_PRECONDITION.withDescription("Service health check failed by HealthMonitor"), new Metadata());
            return new ForwardingServerCallListener.SimpleForwardingServerCallListener(new ServerCall.Listener<ReqT>() {
            }) {
            };
        }
        if (HealthMonitor.isServicePaused()) {
            // REF283-19.5: the reason holds the caller (User JSON) that paused the service, it stays in the log
            log.debug("gRPC call is rejected, the service is paused: {}", HealthMonitor.getStatusReasonPaused());
            call.close(Status.UNAVAILABLE.withDescription("Service is temporarily paused by HealthMonitor"), new Metadata());
            return new ForwardingServerCallListener.SimpleForwardingServerCallListener(new ServerCall.Listener<ReqT>() {
            }) {
            };
        }

        Context previous;
        boolean isPing = fullMethodName == null ? true : isPing(fullMethodName);
        GrpcServerCallListener<ReqT> listener;
        final SessionContext sessionContext;
        var serverCall = call;

        try {
            if (isPing) {
                GrpcServer.getServiceCounter().incrementPing();
                sessionContext = null;
            } else {
                GrpcServer.getServiceCounter().incrementHit();
                final long hitIndex = GrpcServer.getServiceCounter().incrementBiz();
                final String txId = BootConstants.APP_ID + "-g" + hitIndex; // REF280-1
                GrpcServer.IDLE_EVENT_MONITOR.resetIdleTimer(txId + " " + fullMethodName);
                HttpHeaders httpHeaders = new DefaultHttpHeaders();
                copyAsciiMetadata(headers, httpHeaders); // REF284-Minor4

                String methodType = call.getMethodDescriptor().getType().name();
                SocketAddress remoteAddr = call.getAttributes().get(Grpc.TRANSPORT_ATTR_REMOTE_ADDR);
                SocketAddress localAddr = call.getAttributes().get(Grpc.TRANSPORT_ATTR_LOCAL_ADDR);
                sessionContext = new SessionContext(localAddr, remoteAddr, txId, hitIndex, startTs, httpHeaders, "gRPC HTTP/2", HttpMethod.POST, fullMethodName, null);
                sessionContext.caller(caller).callerId(jti).sessionAttribute("MethodType", methodType);
                // REF284-NC4: the response message that the report keeps, within gRpc.server.log.maxBodyChars, the report of the call reads it from the SessionContext (GrpcServerCallListener.buildReport)
                final BodyLogBudget responseBodyLog = GrpcServerCallListener.log.isInfoEnabled() ? BodyLogBudget.lastMessage(GrpcServerConfig.cfg.getLogMaxBodyChars()) : null;
                if (responseBodyLog != null) {
                    sessionContext.sessionAttribute(BodyLogBudget.RESPONSE_ATTRIBUTE, responseBodyLog);
                }
                ctx = ctx.withValue(GrpcConstants.SessionContext, sessionContext);
                serverCall = new ForwardingServerCall.SimpleForwardingServerCall<>(call) {
                    @Override
                    public void sendHeaders(Metadata responseHeaders) {
                        String headerKey_reference;
                        String headerKey_serverTimestamp;
                        ProcessorSettings processorSettings = sessionContext.processorSettings();
                        if (processorSettings == null) {
                            headerKey_reference = BootConstants.RESPONSE_HEADER_KEY_REF;
                            headerKey_serverTimestamp = BootConstants.RESPONSE_HEADER_KEY_TS;
                        } else {
                            headerKey_reference = processorSettings.getHttpServiceResponseHeaderName_Reference();
                            headerKey_serverTimestamp = processorSettings.getHttpServiceResponseHeaderName_ServerTimestamp();
                        }

                        responseHeaders.put(Metadata.Key.of(headerKey_reference, Metadata.ASCII_STRING_MARSHALLER), txId);
                        responseHeaders.put(Metadata.Key.of(headerKey_serverTimestamp, Metadata.ASCII_STRING_MARSHALLER), OffsetDateTime.now().format(TimeUtil.ISO_ZONED_DATE_TIME3));

                        HttpHeaders httpHeaders = new DefaultHttpHeaders();
                        copyAsciiMetadata(responseHeaders, httpHeaders); // REF284-Minor4
                        sessionContext.responseHeaders(httpHeaders);
                        super.sendHeaders(responseHeaders);
                    }

                    @Override
                    public void sendMessage(RespT message) {
                        if (responseBodyLog != null) {
                            responseBodyLog.add(message); // REF284-NC4: it was sessionContext.response(message.toString()) for every message, at any log level and of any size
                        }
                        super.sendMessage(message);
                    }

                    @Override
                    public void close(Status status, Metadata trailers) {
                        if (!status.isOk() && BoundedVirtualThreadExecutor.isCurrentTaskTimedOut()) { // REF284-NM1: the call is closed by the task that ran over its limit, with whatever the interrupt caused
                            Thread.interrupted(); // the interrupt has done its work: this thread closes the call and writes the log
                            sessionContext.errors(null);
                            sessionContext.status(HttpResponseStatus.GATEWAY_TIMEOUT).error(new Err(BootErrorCode.SERVICE_TIMEOUT, null, "Service timeout, try again later", status.getCause(), "the call ran for more than "
                                    + GrpcServerConfig.cfg.getTpeTaskTimeoutSeconds() + " seconds and its thread was interrupted, status=" + status)).level(Level.WARN);
                            status = Status.DEADLINE_EXCEEDED.withDescription("Service timeout, try again later").withCause(status.getCause());
                        }
                        super.close(status, trailers);
                    }
                };
            }
        } finally {
            previous = ctx.attach();
        }

        try {
            ServerCall.Listener<ReqT> delegate = next.startCall(serverCall, headers);
            if (!isPing) {
                delegate = closeTimedOutCall(delegate, serverCall);
            }
            listener = buildListener(delegate, ctx, fullMethodName, !isPing, headers, sessionContext, caller);
            if (!isPing) {
                log.trace("interceptCall: {}", listener);
            }
        } finally {
            ctx.detach(previous);
        }

        return listener;
    }

    public boolean isPing(String fullMethodName) {
        return fullMethodName.endsWith("/ping");
    }

    /**
     * REF284-Minor4: the ASCII metadata of a call as HTTP headers (the session context of the call has them, and the report of the call shows them), with every value of a key, in the order that they came in
     * ({@code Metadata.get} gives the last one only). The binary metadata (the keys that end with {@code -bin}, such as {@code grpc-trace-bin} that OpenCensus and OpenTelemetry send) is not text and is not an HTTP header: {@code Metadata.Key.of}
     * with the ASCII marshaller refuses its name with an {@code IllegalArgumentException}, which failed every call that had one, and it comes before the try of {@link #interceptCall}.
     */
    static void copyAsciiMetadata(Metadata metadata, HttpHeaders target) {
        for (String key : metadata.keys()) {
            if (key.endsWith(Metadata.BINARY_HEADER_SUFFIX)) {
                continue;
            }
            Iterable<String> values = metadata.getAll(Metadata.Key.of(key, Metadata.ASCII_STRING_MARSHALLER));
            if (values != null) {
                for (String value : values) {
                    target.add(key, value);
                }
            }
        }
    }

    /**
     * REF284-NM1: the callbacks of a call (a message, the half close that runs the method of a unary call) run in a task of the executor of the calls. When the limit of the time of a task
     * ({@code gRpc.server.BizExecutor.TaskTimeoutSeconds}) interrupted that task, the exception that comes out of the service is not a failure of the service: the call is closed, with the status
     * DEADLINE_EXCEEDED (the wrapper of the call of {@link #interceptCallEx} turns the status of the close into it), instead of the UNKNOWN status and the SEVERE log that gRPC gives to an exception of the
     * application. An exception of a task that ran in time goes on to gRPC as it did.
     */
    private static <ReqT, RespT> ServerCall.Listener<ReqT> closeTimedOutCall(ServerCall.Listener<ReqT> delegate, ServerCall<ReqT, RespT> call) {
        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<>(delegate) {
            @Override
            public void onMessage(ReqT message) {
                try {
                    super.onMessage(message);
                } catch (RuntimeException ex) {
                    closeIfTimedOut(ex);
                }
            }

            @Override
            public void onHalfClose() {
                try {
                    super.onHalfClose();
                } catch (RuntimeException ex) {
                    closeIfTimedOut(ex);
                }
            }

            @Override
            public void onReady() {
                try {
                    super.onReady();
                } catch (RuntimeException ex) {
                    closeIfTimedOut(ex);
                }
            }

            private void closeIfTimedOut(RuntimeException ex) {
                if (!BoundedVirtualThreadExecutor.isCurrentTaskTimedOut()) {
                    throw ex;
                }
                try {
                    call.close(Status.UNKNOWN.withCause(ex), new Metadata());
                } catch (IllegalStateException alreadyClosed) {
                    // the service closed the call before it failed: there is nothing left to say to the client
                }
            }
        };
    }

    protected <ReqT> GrpcServerCallListener buildListener(ServerCall.Listener<ReqT> delegate, Context ctx, String fullMethodName, boolean isBusinessRequest, Metadata metadata, SessionContext sessionContext, Caller caller) {
        return new GrpcServerCallListener<>(delegate, ctx, fullMethodName, isBusinessRequest, metadata, sessionContext, caller);
    }
}
