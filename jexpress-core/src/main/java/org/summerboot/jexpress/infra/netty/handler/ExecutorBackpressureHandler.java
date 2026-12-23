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

import io.netty.channel.ChannelConfig;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.ScheduledFuture;
import io.netty.util.concurrent.SingleThreadEventExecutor;

import java.util.concurrent.TimeUnit;
import java.util.function.ToIntFunction;

/**
 * REF284-M1: back pressure for the handlers that run on an {@code EventExecutorGroup}. The event loop reads from the socket and hands every message to the executor of the next handler, whatever
 * the executor is doing: while a handler on it waits for a database, the messages of the connections that share it pile up in its queue (an upload is a stream of chunks of up to 64 KB, in direct memory),
 * and nothing slows the client down. When the handlers ran on the event loop itself, a handler that waited stopped the reading by itself.
 * <p>
 * This handler is added right before the first handler of the group. When the executor of that handler has more than {@code highWater} tasks waiting, the connection stops reading ({@code autoRead} off: the
 * rest stays in the socket buffer of the kernel, the client is slowed down by TCP), and it reads again when the executor is down to {@code lowWater}. The queue of an executor is shared by its connections, so
 * all of them wait for it to catch up. It does not turn on a read that somebody else stopped ({@link HttpPipeliningHandler}): it only gives back the one that it stopped. It runs on the event loop of the channel.
 */
public class ExecutorBackpressureHandler extends ChannelInboundHandlerAdapter {

    public static final String NAME = "handler-executor-backpressure";

    /**
     * the tasks that wait on the executor, above this the connection stops reading
     */
    public static final int DEFAULT_HIGH_WATER_MARK = 128;
    /**
     * the tasks that wait on the executor, at or below this the connection reads again
     */
    public static final int DEFAULT_LOW_WATER_MARK = 32;

    private static final long RECHECK_MILLIS = 5;

    protected final ToIntFunction<ChannelHandlerContext> pendingTasks;
    protected final int highWater;
    protected final int lowWater;

    private boolean paused; // this handler stopped the reading
    private ScheduledFuture<?> recheck;

    /**
     * @param nextHandlerName the name of the first handler (in the pipeline of the channel) that runs on the executor group: the tasks that wait on its executor are counted
     */
    public ExecutorBackpressureHandler(String nextHandlerName) {
        this(ctx -> {
            ChannelHandlerContext next = ctx.pipeline().context(nextHandlerName);
            if (next != null) {
                EventExecutor executor = next.executor();
                if (executor instanceof SingleThreadEventExecutor single) {
                    return single.pendingTasks();
                }
            }
            return 0;
        }, DEFAULT_HIGH_WATER_MARK, DEFAULT_LOW_WATER_MARK);
    }

    /**
     * @param pendingTasks how many tasks wait on the executor of the handlers behind this one
     */
    public ExecutorBackpressureHandler(ToIntFunction<ChannelHandlerContext> pendingTasks, int highWater, int lowWater) {
        this.pendingTasks = pendingTasks;
        this.highWater = Math.max(1, highWater);
        this.lowWater = Math.max(0, Math.min(lowWater, this.highWater));
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        try {
            ctx.fireChannelRead(msg); // the message is on the queue of the executor when this returns
        } finally {
            if (!paused && pendingTasks.applyAsInt(ctx) > highWater) {
                pause(ctx);
            }
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        stop();
        ctx.fireChannelInactive();
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        stop();
        resume(ctx);
    }

    private void pause(ChannelHandlerContext ctx) {
        ChannelConfig config = ctx.channel().config();
        if (!config.isAutoRead()) {
            return; // the reading is already stopped by somebody else, it is theirs to start
        }
        paused = true;
        config.setAutoRead(false);
        schedule(ctx);
    }

    private void schedule(ChannelHandlerContext ctx) {
        recheck = ctx.executor().schedule(() -> check(ctx), RECHECK_MILLIS, TimeUnit.MILLISECONDS);
    }

    private void check(ChannelHandlerContext ctx) {
        recheck = null;
        if (!paused || !ctx.channel().isActive()) {
            return;
        }
        if (pendingTasks.applyAsInt(ctx) <= lowWater) {
            resume(ctx);
        } else {
            schedule(ctx);
        }
    }

    private void resume(ChannelHandlerContext ctx) {
        if (paused) {
            paused = false;
            if (ctx.channel().isActive()) {
                ctx.channel().config().setAutoRead(true);
            }
        }
    }

    private void stop() {
        if (recheck != null) {
            recheck.cancel(false);
            recheck = null;
        }
    }
}
