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
package org.summerboot.jexpress.infra.websocket.handler;

import com.google.inject.Injector;
import com.google.inject.Key;
import com.google.inject.name.Names;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpUtil;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.websocketx.WebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketFrameAggregator;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.codec.stomp.StompFrame;
import io.netty.handler.codec.stomp.StompSubframeAggregator;
import io.netty.handler.codec.stomp.StompSubframeDecoder;
import io.netty.util.AttributeKey;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.EventExecutor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.api.auth.Authenticator;
import org.summerboot.jexpress.api.auth.Caller;
import org.summerboot.jexpress.api.websocket.WebSocketPipelinesInitializer;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.infra.websocket.stomp.StompToWebSocketTextFrameEncoder;
import org.summerboot.jexpress.infra.websocket.stomp.WebSocketFrameToByteBufDecoder;
import org.summerboot.jexpress.util.reflect.ReflectionUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class WebSocketAuthHandlerOtt extends ChannelInboundHandlerAdapter {

    protected static final Logger log = LogManager.getLogger(WebSocketAuthHandlerOtt.class.getName());

    public static final AttributeKey<Caller> USER_ID_KEY = AttributeKey.valueOf("userId");
    public static final String BASENAME = "ws-ott";

    protected final Injector injector;
    protected final List<String> orderedNamedWebsocket;
    protected Authenticator authenticator;
    /**
     * REF284-C4: where the one-time token is verified, null = the business executor of NioConfig. The Authenticator may block (the Redis AuthTokenCache),
     * so it is never called on the event loop: a wait there stops every connection of the event loop, and the request has no credentials yet.
     */
    protected final Executor verifyExecutor;

    /**
     * REF284-C4: the one-time token of a handshake is being verified, read and written only by the event loop of the channel
     */
    private boolean verifying;

    public WebSocketAuthHandlerOtt(Injector injector, Set<String> namedWebsocket) {
        this(injector, namedWebsocket, null);
    }

    /**
     * @param verifyExecutor REF284-C4: runs {@link #verifyAndDestroyOneTimeToken}, null = the business executor of {@link NioConfig}
     */
    public WebSocketAuthHandlerOtt(Injector injector, Set<String> namedWebsocket, Executor verifyExecutor) {
        this.injector = injector;
        this.authenticator = injector.getInstance(Authenticator.class);
        orderedNamedWebsocket = new ArrayList<>(namedWebsocket);
        orderedNamedWebsocket.sort(String.CASE_INSENSITIVE_ORDER);
        this.verifyExecutor = verifyExecutor;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (verifying) {
            // REF284-C4: the client has to wait for the response of its handshake, what arrives before it is dropped (and released)
            ReferenceCountUtil.release(msg);
            return;
        }
        if (msg instanceof FullHttpRequest) {
            FullHttpRequest request = (FullHttpRequest) msg;
            String uriRequestedWithOTT = request.uri(); // "/ws/chat/oneTimeToken"
            String oneTimeToken = null;
            String uriRequested = null;

            for (String name : orderedNamedWebsocket) { // uriPredefined = "/ws/chat"
                String uriFormatted = name.endsWith("/") ? name : name + "/";
                if (uriRequestedWithOTT.startsWith(uriFormatted)) {
                    oneTimeToken = uriRequestedWithOTT.substring(uriFormatted.length());
                    uriRequested = name;
                    break;
                }
            }
            if (oneTimeToken == null) {
                //sendHttpResponse(ctx, request, new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.NOT_FOUND));
                //ctx.close();
                ctx.fireChannelRead(msg);
                return;
            }

            // REF284-C1, REF284-C4: a handshake is a GET without a body. Any other request is answered before the cache is asked for the token (a valid token is not used up by it),
            // and the content of a request is not held while the token is verified. A request without a token has nothing to ask the cache for.
            if (!HttpMethod.GET.equals(request.method()) || request.content().isReadable()) {
                reject(ctx, request, HttpResponseStatus.BAD_REQUEST);
                return;
            }
            if (oneTimeToken.isEmpty()) {
                reject(ctx, request, HttpResponseStatus.UNAUTHORIZED);
                return;
            }
            startVerification(ctx, request, uriRequested, oneTimeToken); // the request is rejected (released) or handed over later
            return;
        }

        ctx.fireChannelRead(msg);
    }

    /**
     * REF284-C4: verifies and consumes the one-time token on the verify executor, the rest of the handshake continues on the event loop of the channel
     */
    private void startVerification(final ChannelHandlerContext ctx, final FullHttpRequest request, final String uriRequested, final String oneTimeToken) {
        final Runnable verification = () -> {
            Caller verified = null;
            Throwable failure = null;
            try {
                verified = verifyAndDestroyOneTimeToken(uriRequested, oneTimeToken); // verify and consume one-time token, REF283-18.7: bound to this WebSocket URI
            } catch (Throwable ex) {
                failure = ex;
            }
            final Caller caller = verified;
            final Throwable error = failure;
            final EventExecutor eventLoop = ctx.executor();
            try {
                if (eventLoop.inEventLoop()) {
                    onVerified(ctx, request, uriRequested, caller, error);
                } else {
                    eventLoop.execute(() -> onVerified(ctx, request, uriRequested, caller, error));
                }
            } catch (RejectedExecutionException ex) { // the event loop is shut down, and the channel with it
                ReferenceCountUtil.release(request); // REF284-C1
            }
        };
        final Executor executor = verifyExecutor != null ? verifyExecutor : NioConfig.cfg.getBizExecutor();
        verifying = true;
        if (executor == null) { // a pipeline without the business executor (it is not a NioServer): verified here, as it used to be
            verification.run();
            return;
        }
        try {
            executor.execute(verification);
        } catch (RejectedExecutionException ex) { // the executor is full, or shut down
            verifying = false;
            log.warn("WebSocket {}: the one-time token is not verified: {}", uriRequested, ex.toString());
            reject(ctx, request, HttpResponseStatus.TOO_MANY_REQUESTS);
        }
    }

    /**
     * REF284-C4: on the event loop of the channel, the token is valid (caller), is not (no caller), or could not be verified (failure)
     */
    private void onVerified(ChannelHandlerContext ctx, FullHttpRequest request, String uriRequested, Caller caller, Throwable failure) {
        verifying = false;
        try {
            if (ctx.isRemoved() || !ctx.channel().isActive()) { // the client is gone while the token was verified
                ReferenceCountUtil.release(request); // REF284-C1
            } else if (failure != null) {
                log.warn("WebSocket {}: failed to verify the one-time token: {}", uriRequested, failure.toString());
                reject(ctx, request, HttpResponseStatus.SERVICE_UNAVAILABLE);
            } else if (caller == null) {
                reject(ctx, request, HttpResponseStatus.UNAUTHORIZED);
            } else {
                accept(ctx, request, uriRequested, caller);
            }
        } catch (Throwable ex) {
            log.error("WebSocket {}: the handshake failed", uriRequested, ex);
            ctx.close();
        }
    }

    /**
     * REF284-C1: answers a handshake that is not accepted, and closes the connection. The aggregated request holds pooled direct memory: it is released here, exactly once, whatever
     * happens to the response (which does not need it). It does not throw, so a caller never rejects (and releases) the same request twice.
     */
    protected void reject(ChannelHandlerContext ctx, FullHttpRequest request, HttpResponseStatus status) {
        try {
            FullHttpResponse res = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status);
            res.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
            sendHttpResponse(ctx, request, res);
        } catch (Throwable ex) {
            log.warn("WebSocket: failed to send {}, the connection is closed: {}", status.code(), ex.toString());
            ctx.close();
        } finally {
            ReferenceCountUtil.release(request);
        }
    }

    /**
     * REF284-M6: the WebSocket connections of every caller, all the connections of the server
     */
    protected static final WebSocketConnectionLimiter CONNECTIONS = new WebSocketConnectionLimiter();

    /**
     * the token is valid: sets up the WebSocket pipeline of the URI and hands the request over to it
     */
    private void accept(ChannelHandlerContext ctx, FullHttpRequest request, String uriRequested, Caller caller) {
        boolean handedOver = false;
        try {
            // REF284-M6: a caller has a limited number of WebSocket connections, the place is given back when the connection is closed (whatever the reason)
            final String userKey = WebSocketConnectionLimiter.userKey(caller);
            final int maxPerUser = NioConfig.cfg.getWebSocketMaxConnectionsPerUser();
            if (userKey != null && maxPerUser > 0) {
                if (!CONNECTIONS.tryAcquire(userKey, maxPerUser)) {
                    log.warn("WebSocket {}: the caller has {} connections open, the handshake is rejected", uriRequested, maxPerUser);
                    reject(ctx, request, HttpResponseStatus.TOO_MANY_REQUESTS);
                    return;
                }
                ctx.channel().closeFuture().addListener(f -> CONNECTIONS.release(userKey));
            }

            // save OTT result to channel attr
            ctx.channel().attr(USER_ID_KEY).set(caller);

            // rewrite URI so downstream WebSocketServerProtocolHandler can match upgrade path exactly
            request.setUri(uriRequested); // "/ws/chat"

            // load settings for WebSocketServerProtocolHandler
            NioConfig nioCfg = NioConfig.cfg;
            boolean allowExtensions = nioCfg.isWebSocketAllowExtensions();
            int maxFrameSize = nioCfg.getWebSocketMaxFrameSize();
            boolean allowMaskMismatch = nioCfg.isWebSocketAllowMaskMismatch();
            boolean checkStartsWith = nioCfg.isWebSocketCheckStartsWith();
            boolean dropPongFrames = nioCfg.isWebSocketDropPongFrames();
            long handshakeTimeoutMillis = nioCfg.getWebSocketHandshakeTimeoutMs();

            // [Key Point] Dynamically adding chat-specific services to the end of the pipeline (Handler)
            ChannelHandler ch = injector.getInstance(Key.get(ChannelHandler.class, Names.named(uriRequested))); // "/ws/chat"
            ChannelPipeline pipeline = ctx.pipeline();
            Class<?> type = ReflectionUtil.getInboundType(ch, 0);
            if (type == StompFrame.class) {
                final String webSocketStompSubprotocol = nioCfg.getWebSocketStompSubprotocol();
                // ==========================================
                // Layer 1: WebSocket Protocol and Conversion Layer
                // ==========================================
                // 1) Upgraded to the WebSocket protocol (responsible for: unpacking inbound WS frames and packaging outbound WS frames).
                pipeline.addAfter(BASENAME, "ws-protocol-handler", new WebSocketServerProtocolHandler(uriRequested, webSocketStompSubprotocol, allowExtensions, maxFrameSize, allowMaskMismatch, checkStartsWith, dropPongFrames, handshakeTimeoutMillis));
                // 2) [outbound] STOMP -> WebSocket text frame encoder
                pipeline.addAfter("ws-protocol-handler", "stomp-to-ws-encoder", new StompToWebSocketTextFrameEncoder());
                // 3) [inbound] WebSocket frame -> ByteBuf decoder
                pipeline.addAfter("stomp-to-ws-encoder", "ws-to-bytebuf-decoder", new WebSocketFrameToByteBufDecoder());

                // ==========================================
                // Layer 2: STOMP Protocol Parsing Layer
                // ==========================================
                // 4) [inbound] STOMP subframe decoder
                pipeline.addAfter("ws-to-bytebuf-decoder", "stomp-subframe-decoder", new StompSubframeDecoder());
                // 5) [inbound] STOMP subframe aggregator
                pipeline.addAfter("stomp-subframe-decoder", "stomp-subframe-aggregator", new StompSubframeAggregator(maxFrameSize));

                // ==========================================
                // Layer 3: Application Business Logic Layer
                // ==========================================
                // 6. STOMP business logic
                pipeline.addAfter("stomp-subframe-aggregator", "stomp-biz-handler", ch); // Extends SimpleChannelInboundHandler<FullStompFrame>
            } else if (type == WebSocketFrame.class) {
                // 1) Upgrade to websocket
                pipeline.addAfter(BASENAME, "ws-protocol", new WebSocketServerProtocolHandler(uriRequested, null, allowExtensions, maxFrameSize, allowMaskMismatch, checkStartsWith, dropPongFrames, handshakeTimeoutMillis));
                // 2) REF284-M6: a message that the peer (or a proxy) sends in fragments (RFC 6455 5.4: a Text or Binary frame with FIN=0, then Continuation frames) is one frame for the handler, as it is for the STOMP
                // handler. The handler got the fragments one by one, and a handler that looks for Text and Binary frames dropped the rest of the message without a trace. The size of the message is limited like the size of a frame
                // (the handler that collected the fragments itself had no limit). The control frames (Ping, Pong, Close) pass.
                pipeline.addAfter("ws-protocol", "ws-aggregator", new WebSocketFrameAggregator(maxFrameSize));
                // 3) business logic
                pipeline.addAfter("ws-aggregator", "ws-biz", ch); // Extends SimpleChannelInboundHandler<WebSocketFrame>
            } else {
                WebSocketPipelinesInitializer initializer = null;
                try {
                    initializer = injector.getInstance(WebSocketPipelinesInitializer.class);
                } catch (Exception ex) {
                    // No WebSocketPipelinesInitializer defined, skip pipeline initialization
                }
                if (initializer == null) {
                    reject(ctx, request, HttpResponseStatus.NOT_IMPLEMENTED); // REF284-C1: the request is released
                    return;
                }
                initializer.initCustomizedPipelines(ctx, BASENAME, type, uriRequested, caller);
            }

            // REF284-M6: the keep-alive and the end of the connection, in front of what was added (it must see the Pong frames that the protocol handler drops)
            int idleSeconds = nioCfg.getWebSocketIdleTimeoutSeconds();
            int lifetimeSeconds = nioCfg.getWebSocketMaxLifetimeSeconds();
            if (idleSeconds > 0 || lifetimeSeconds > 0) {
                pipeline.addAfter(BASENAME, WebSocketIdleHandler.NAME, new WebSocketIdleHandler(idleSeconds, lifetimeSeconds));
            }

            handedOver = true;
            ctx.fireChannelRead(request);
        } catch (Throwable ex) {
            log.error("WebSocket {}: failed to set up the pipeline", uriRequested, ex);
            if (!handedOver) {
                reject(ctx, request, HttpResponseStatus.INTERNAL_SERVER_ERROR); // REF284-C1: the request is released (the token is used up)
            }
        }
    }

    public void initCustomizedPipelines(ChannelHandlerContext ctx, String basename, Class<?> type, String uriRequested, Caller caller) {
    }

    /**
     * REF284-C4: called on the verify executor (the business executor), not on the event loop: it may block
     */
    protected Caller verifyAndDestroyOneTimeToken(String wsURI, String oneTimeToken) {
        if (authenticator == null) {
            return null;
        }
        return authenticator.oneTimeTokenVerifyAndDestroy(wsURI, oneTimeToken);
    }

    protected void sendHttpResponse(ChannelHandlerContext ctx, FullHttpRequest req, FullHttpResponse res) {
        HttpUtil.setContentLength(res, 0);
        ctx.channel().writeAndFlush(res).addListener(ChannelFutureListener.CLOSE);
    }
}