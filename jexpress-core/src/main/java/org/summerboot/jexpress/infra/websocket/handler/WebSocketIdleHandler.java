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

import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.PingWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketCloseStatus;
import io.netty.handler.timeout.IdleState;
import io.netty.handler.timeout.IdleStateEvent;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.concurrent.ScheduledFuture;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.concurrent.TimeUnit;

/**
 * REF284-M6: the keep-alive and the end of a WebSocket connection. {@link org.summerboot.jexpress.infra.netty.handler.HttpIdleStateHandler} and {@code HttpRequestReadTimeoutHandler} leave a WebSocket
 * connection alone, and the server never pinged it, so a peer that was gone without a close (a phone that left the network, a NAT that dropped the entry, a cable) kept its connection until the TCP
 * keep-alive of the kernel found out (2 hours by default), and its file descriptor and memory with it.
 * <p>
 * <ul>
 * <li>The server sends a Ping when it has written nothing for half of {@code idleSeconds}. A WebSocket peer answers a Ping with a Pong at once (RFC 6455 5.5.2: browsers and the libraries do it without the
 * application), and the Pong is a read.</li>
 * <li>A connection that has read nothing (no message, no Pong) for {@code idleSeconds} is closed with the status 1001 (going away).</li>
 * <li>{@code maxLifetimeSeconds} (0 = no limit): the connection is closed with 1001 when it is that old, the client connects again with a new one-time token, so what the caller may do is checked again: the
 * token of the caller that logged out, or whose token expired or was revoked, does not keep a WebSocket for ever.</li>
 * </ul>
 * It has to be before the WebSocket protocol handler in the pipeline, which answers the Ping frames of the peer and drops its Pong frames (a message that does not get to a handler behind it is a read for this
 * one). It does not pass the idle events on.
 */
public class WebSocketIdleHandler extends IdleStateHandler {

    public static final String NAME = "ws-idle";

    protected static final Logger log = LogManager.getLogger(WebSocketIdleHandler.class.getName());

    protected final int idleSeconds;
    protected final int maxLifetimeSeconds;

    private ScheduledFuture<?> lifetime;

    /**
     * @param idleSeconds        no read for this time closes the connection, a Ping is sent after half of it without a write; 0 = neither
     * @param maxLifetimeSeconds the longest age of the connection, 0 = no limit
     */
    public WebSocketIdleHandler(int idleSeconds, int maxLifetimeSeconds) {
        super(Math.max(0, idleSeconds), idleSeconds > 0 ? Math.max(1, idleSeconds / 2) : 0, 0, TimeUnit.SECONDS);
        this.idleSeconds = Math.max(0, idleSeconds);
        this.maxLifetimeSeconds = Math.max(0, maxLifetimeSeconds);
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) throws Exception {
        super.handlerAdded(ctx);
        if (maxLifetimeSeconds > 0) {
            lifetime = ctx.executor().schedule(() -> closeConnection(ctx, "the maximum lifetime of " + maxLifetimeSeconds + " seconds is over"), maxLifetimeSeconds, TimeUnit.SECONDS);
        }
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) throws Exception {
        cancelLifetime();
        super.handlerRemoved(ctx);
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        cancelLifetime();
        super.channelInactive(ctx);
    }

    @Override
    protected void channelIdle(ChannelHandlerContext ctx, IdleStateEvent evt) {
        if (evt.state() == IdleState.WRITER_IDLE) {
            ctx.writeAndFlush(new PingWebSocketFrame()); // a live peer answers with a Pong: a read
        } else if (evt.state() == IdleState.READER_IDLE) {
            closeConnection(ctx, "nothing was received for " + idleSeconds + " seconds, not even the Pong of a Ping");
        }
    }

    private void closeConnection(ChannelHandlerContext ctx, String reason) {
        if (!ctx.channel().isActive()) {
            return;
        }
        log.debug(() -> "WebSocket " + ctx.channel() + " is closed: " + reason);
        ctx.writeAndFlush(new CloseWebSocketFrame(WebSocketCloseStatus.ENDPOINT_UNAVAILABLE, "going away")).addListener(ChannelFutureListener.CLOSE); // a peer that does not read it is closed by ResponseWriteTimeoutHandler
    }

    private void cancelLifetime() {
        if (lifetime != null) {
            lifetime.cancel(false);
            lifetime = null;
        }
    }
}
