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
import io.netty.channel.EventLoop;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.handler.timeout.IdleStateEvent;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.AttributeKey;
import io.netty.util.concurrent.EventExecutor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.concurrent.RejectedExecutionException;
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

    /**
     * REF284-R3Minor9: the request is processed, by the thread that wrote its answer: the end is marked after that answer. A write from another thread is a task of the executor of the next outbound handler (the
     * event loop: the outbound handlers of the framework run on it), the end is a task that is queued after it. It was marked at once by the thread of the request, while its answer was still a task in a queue:
     * a server that shuts down saw the connection idle (a task of its drain that was in the queue of the event loop before the answer) and closed it, and the client got the end of the connection instead of the
     * answer.
     */
    public static void requestEndedAfterTheAnswer(ChannelHandlerContext ctx) {
        final Channel channel = ctx.channel();
        final EventLoop loop = channel.eventLoop();
        if (loop.inEventLoop()) {
            requestEnded(channel); // the answer was written by this thread: it is in the outbound buffer already
            return;
        }
        final EventExecutor executor = ctx.executor();
        if (executor == loop || executor.inEventLoop()) {
            endOnTheEventLoop(loop, channel); // the writes of this thread are in the queue of the event loop already
            return;
        }
        try {
            // another thread: its writes are tasks of the executor of the next outbound handler, the event loop (of this executor first, when an outbound handler toward the head runs on it, which gives them
            // to the event loop). The end goes through this executor, then the event loop: it is queued after the writes in both cases
            executor.execute(() -> endOnTheEventLoop(loop, channel));
        } catch (RejectedExecutionException ex) {
            requestEnded(channel);
        }
    }

    private static void endOnTheEventLoop(EventLoop loop, Channel channel) {
        try {
            loop.execute(() -> requestEnded(channel));
        } catch (RejectedExecutionException ex) { // the event loop is stopped, the connection with it
            requestEnded(channel);
        }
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
