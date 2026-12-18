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

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufHolder;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.FileRegion;
import io.netty.util.concurrent.ScheduledFuture;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.util.concurrent.LogRateLimiter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * REF284-C3: closes a connection whose client does not read what the server writes to it. {@link HttpIdleStateHandler} does not: it watches the progress of the flush, and a client that takes a few bytes
 * every few seconds (slow read) always makes progress, so the response (for a request that is cheap to send, a large one) stayed in the memory of the server, with the connection, for as long as the client wanted.
 * <p>
 * A write has {@code timeout} from the flush that sends it to the moment that the client has taken all of it (the promise of the write is done). The time is extended by one second for every
 * {@code minBytesPerSecond} bytes of the write, so a client that reads at least that fast, e.g. a large response, is never cut, and a client that reads slower is closed when the time is over.
 * {@code minBytesPerSecond = 0}: the time is not extended. The writes of a connection are taken in order, so the time of a write starts when it is the next one to be taken, not when it was queued behind
 * a write that is still being taken.
 * <p>
 * It has to be added right after the HTTP codec, before the {@code ChunkedWriteHandler}: a large file is written in chunks, and the time is kept for every chunk, not for the whole file. It also keeps the time of
 * the WebSocket frames that a handler writes (the frame encoder is before the HTTP codec, see {@code WebSocketServerHandshaker}), so a WebSocket client that does not read is closed too. A write with a void
 * promise cannot be watched.
 * <p>
 * It costs nothing for the usual write: the time is only scheduled (one timer for the connection, not one for every write) for a write that is not done when the flush returns. All of it runs on the event loop
 * of the channel.
 */
public class ResponseWriteTimeoutHandler extends ChannelOutboundHandlerAdapter {

    public static final String NAME = "write-timeout";

    protected static final Logger log = LogManager.getLogger(ResponseWriteTimeoutHandler.class.getName());

    // a flood of slow clients must not become a flood of log lines
    private static final LogRateLimiter LOG_LIMITER = new LogRateLimiter(1, TimeUnit.SECONDS);

    protected final long timeoutNanos;
    protected final long nanosPerByte; // 0 = the time is not extended

    private ChannelHandlerContext ctx;
    private List<Pending> written; // written, not flushed yet
    private final ArrayDeque<Pending> pending = new ArrayDeque<>(); // flushed, not done yet, in the order of the writes: the first one is the one that the client is reading
    private ScheduledFuture<?> timer;

    private static final class Pending {
        final ChannelPromise promise;
        final long budgetNanos;

        Pending(ChannelPromise promise, long budgetNanos) {
            this.promise = promise;
            this.budgetNanos = budgetNanos;
        }
    }

    /**
     * @param timeoutSeconds    the time that a client has to take a write, extended as the size of the write grows
     * @param minBytesPerSecond one second is added to the time for this number of bytes, 0 = the time is not extended
     */
    public ResponseWriteTimeoutHandler(int timeoutSeconds, int minBytesPerSecond) {
        this.timeoutNanos = TimeUnit.SECONDS.toNanos(Math.max(timeoutSeconds, 1));
        this.nanosPerByte = minBytesPerSecond > 0 ? Math.max(1, TimeUnit.SECONDS.toNanos(1) / minBytesPerSecond) : 0;
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        this.ctx = ctx;
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        stop();
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        if (!promise.isVoid()) {
            if (written == null) {
                written = new ArrayList<>(2);
            }
            written.add(new Pending(promise, budgetNanos(sizeOf(msg)))); // before the write: the write may release the message
        }
        ctx.write(msg, promise);
    }

    @Override
    public void flush(ChannelHandlerContext ctx) {
        ctx.flush();
        if (written == null || written.isEmpty()) {
            return;
        }
        List<Pending> flushed = written;
        written = null;
        for (Pending p : flushed) {
            if (!p.promise.isDone()) { // the usual write is taken by the kernel during the flush: no timer, no listener
                watch(p);
            }
        }
    }

    private void watch(Pending p) {
        pending.addLast(p);
        p.promise.addListener(f -> taken(p));
        if (timer == null && pending.peekFirst() == p) {
            start(p);
        }
    }

    private void taken(Pending p) {
        boolean first = pending.peekFirst() == p;
        pending.remove(p);
        if (first) { // the next write is the one that the client reads now
            cancelTimer();
            Pending next = pending.peekFirst();
            if (next != null) {
                start(next);
            }
        }
    }

    private void start(Pending p) {
        timer = ctx.executor().schedule(() -> check(p), p.budgetNanos, TimeUnit.NANOSECONDS);
    }

    private void check(Pending p) {
        timer = null;
        if (p.promise.isDone() || pending.peekFirst() != p) {
            return;
        }
        long held = LOG_LIMITER.tryAcquire();
        if (held >= 0) {
            log.info(() -> "The client does not read what the server writes (" + TimeUnit.NANOSECONDS.toSeconds(p.budgetNanos) + " seconds for a write, " + pending.size()
                    + " writes wait), close " + ctx.channel() + (held > 0 ? " (" + held + " more closed since the last report)" : ""));
        }
        ctx.close(); // the promises of the writes that wait fail
        stop();
    }

    private long budgetNanos(long bytes) {
        if (nanosPerByte == 0 || bytes <= 0) {
            return timeoutNanos;
        }
        long extra = bytes > Long.MAX_VALUE / 4 / nanosPerByte ? Long.MAX_VALUE / 4 : bytes * nanosPerByte;
        return timeoutNanos + extra;
    }

    private static long sizeOf(Object msg) {
        if (msg instanceof ByteBuf buf) {
            return buf.readableBytes();
        }
        if (msg instanceof ByteBufHolder holder) {
            return holder.content().readableBytes();
        }
        if (msg instanceof FileRegion region) {
            return Math.max(0, region.count() - region.transferred());
        }
        return 0; // a header, or something of an unknown size
    }

    private void cancelTimer() {
        if (timer != null) {
            timer.cancel(false);
            timer = null;
        }
    }

    private void stop() {
        cancelTimer();
        pending.clear();
        written = null;
    }

    @Override
    public void close(ChannelHandlerContext ctx, ChannelPromise promise) throws Exception {
        stop();
        ctx.close(promise);
    }
}
