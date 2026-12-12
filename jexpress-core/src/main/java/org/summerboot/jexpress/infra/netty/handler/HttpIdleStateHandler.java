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
package org.summerboot.jexpress.infra.netty.handler;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.timeout.IdleStateEvent;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.AttributeKey;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * REF283-V5-08: closes an HTTP connection that has had nothing to do for {@code nio.server.HttpIdleTimeoutSeconds}: no read, no write
 * (a response that is being sent counts) and no request in progress (a request that is being processed counts, the client is waiting).
 * A connection that was upgraded to WebSocket is not closed by this handler.
 * <p>
 * It is not {@link HeartbeatRecIdleStateHandler}, which closes a connection that has not received a byte, whatever it is doing:
 * that is right for the heartbeat of a socket client, and wrong for a request that takes longer than the time or a large download.
 * <p>
 * A client that keeps a request open by sending a byte now and then is not idle: {@link HttpRequestReadTimeoutHandler} (REF283-V6-04) closes it.
 */
public class HttpIdleStateHandler extends IdleStateHandler {

    public static final String NAME = "http-idle";

    protected static final Logger log = LogManager.getLogger(HttpIdleStateHandler.class.getName());

    private static final AttributeKey<AtomicInteger> IN_PROGRESS = AttributeKey.valueOf("jexpress.http.requestsInProgress");

    protected final int idleSeconds;

    public HttpIdleStateHandler(int idleSeconds) {
        super(true, 0, 0, idleSeconds, TimeUnit.SECONDS); // observeOutput: a large response that is still being flushed is not idle
        this.idleSeconds = idleSeconds;
    }

    /**
     * a request is handed over to the business executor
     */
    public static void requestStarted(Channel channel) {
        channel.attr(IN_PROGRESS).setIfAbsent(new AtomicInteger());
        channel.attr(IN_PROGRESS).get().incrementAndGet();
    }

    /**
     * the request is processed (its response is written, or the request was rejected), a response that is still being flushed is covered by the write observation
     */
    public static void requestEnded(Channel channel) {
        AtomicInteger inProgress = channel.attr(IN_PROGRESS).get();
        if (inProgress != null) {
            inProgress.updateAndGet(n -> Math.max(0, n - 1));
        }
    }

    public static boolean hasRequestInProgress(Channel channel) {
        AtomicInteger inProgress = channel.attr(IN_PROGRESS).get();
        return inProgress != null && inProgress.get() > 0;
    }

    @Override
    protected void channelIdle(ChannelHandlerContext ctx, IdleStateEvent evt) {
        Channel channel = ctx.channel();
        if (hasRequestInProgress(channel) || ctx.pipeline().get(WebSocketServerProtocolHandler.class) != null) {
            return; // checked again after the next idle time
        }
        log.debug(() -> "HTTP connection idle for " + idleSeconds + " seconds, close " + channel);
        ctx.close();
    }
}
