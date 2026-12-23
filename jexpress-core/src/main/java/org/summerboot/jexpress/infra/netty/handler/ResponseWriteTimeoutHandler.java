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
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.ScheduledFuture;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.util.concurrent.LogRateLimiter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * REF284-C3: closes a connection whose client does not read what the server writes to it, or reads it too slowly. {@link HttpIdleStateHandler} does not: it watches the progress of the flush, and a client that
 * takes a few bytes every few seconds (slow read) always makes progress, so the response (for a request that is cheap to send, a large one) stayed in the memory of the server, with the connection, for as long as
 * the client wanted.
 * <p>
 * <b>{@code minBytesPerSecond > 0} (the default): a minimum speed.</b> While the connection has something that the client has not taken (a busy period), the client has {@code timeout} first (the grace
 * period, given once for the busy period), then it has to take {@code minBytesPerSecond} bytes for every second: what the busy period has written up to and including a write has to be taken by
 * {@code start + timeout + bytes / minBytesPerSecond}. A client that reads at least that fast is never cut, however large the response is, one that reads slower is closed as soon as it is behind that line, and one
 * that reads nothing is closed after the {@code timeout} (plus the time of one piece, see below).
 * <p>
 * The time of a write used to be given when the write started, and in proportion to its size ({@code timeout + size / minBytesPerSecond}). It could not tell a client that reads from one that does not: a client
 * that read 2 KB/s of a response of 16 MB was not cut for 28 minutes, as one that read nothing. The progress has to be seen while the write is going on, so a large write ({@code ByteBuf}) is cut into pieces of 8 to 64 KB
 * (2 seconds of {@code minBytesPerSecond}) that are written one after the other, and the time of every piece is the line above: the promise of a piece is done when the client (the kernel, for TLS the TLS records of it)
 * has taken it, nothing else is needed to know the progress. The promise of the write is the one of its last piece, so it is done when the whole write is. The bytes are the same, the same order.
 * <p>
 * <b>{@code minBytesPerSecond = 0}: no minimum speed.</b> A write has {@code timeout} to be taken. The writes of a connection are taken in order, so the time of a write starts when it is the next one to be taken, not when
 * it was queued behind a write that is still being taken. A write is not cut into pieces.
 * <p>
 * It has to be added where the bytes are, in front of the HTTP codec and of the WebSocket frame encoder (see {@code WebSocketServerHandshaker}), behind the {@code SslHandler}: it sees the bytes of every response, of
 * every chunk of a file (the {@code ChunkedWriteHandler} writes them one by one) and of every WebSocket frame, so a WebSocket client that does not read is closed too. A write with a void promise cannot be watched,
 * a message that is not a {@code ByteBuf} is not cut.
 * <p>
 * It costs nothing for the usual write: the time is only scheduled (one timer for the connection, not one for every write) for a write that is not done when the flush returns. All of it runs on the event loop
 * of the channel.
 */
public class ResponseWriteTimeoutHandler extends ChannelOutboundHandlerAdapter {

    public static final String NAME = "write-timeout";

    protected static final Logger log = LogManager.getLogger(ResponseWriteTimeoutHandler.class.getName());

    // a flood of slow clients must not become a flood of log lines
    private static final LogRateLimiter LOG_LIMITER = new LogRateLimiter(1, TimeUnit.SECONDS);

    private static final int MIN_PIECE_BYTES = 8 * 1024;
    private static final int MAX_PIECE_BYTES = 64 * 1024;

    protected final long timeoutNanos;
    protected final int minBytesPerSecond;
    protected final long nanosPerByte; // 0 = no minimum speed
    protected final int pieceBytes; // the size of the pieces that a large write is cut into, Integer.MAX_VALUE = it is not cut
    private final LongSupplier clock;

    private ChannelHandlerContext ctx;
    private List<Pending> written; // written, not flushed yet
    private final ArrayDeque<Pending> pending = new ArrayDeque<>(); // flushed, not done yet, in the order of the writes: the first one is the one that the client is reading
    private ScheduledFuture<?> timer;
    private long busyStartNanos; // the flush that started the busy period: the first one that the client did not take at once
    private long busyBytes; // what the busy period has written up to the last write that was watched

    private static final class Pending {
        final ChannelPromise promise;
        final long bytes;
        long offsetNanos; // minimum speed: when this write has to be taken, from the start of the busy period

        Pending(ChannelPromise promise, long bytes) {
            this.promise = promise;
            this.bytes = bytes;
        }
    }

    /**
     * @param timeoutSeconds    the time that a client has to start taking what the server writes (with a minimum speed, once for a busy period), or to take a write (without)
     * @param minBytesPerSecond the minimum speed of a client that reads, in bytes per second, after the time: it is behind when it has not taken what it should have, 0 = no minimum speed
     */
    public ResponseWriteTimeoutHandler(int timeoutSeconds, int minBytesPerSecond) {
        this(timeoutSeconds, minBytesPerSecond, System::nanoTime);
    }

    /**
     * @param clock the nanoseconds, {@code System.nanoTime()} for the server (a test that moves the time of an {@code EmbeddedChannel} moves its own clock too)
     */
    ResponseWriteTimeoutHandler(int timeoutSeconds, int minBytesPerSecond, LongSupplier clock) {
        this.timeoutNanos = TimeUnit.SECONDS.toNanos(Math.max(timeoutSeconds, 1));
        this.minBytesPerSecond = Math.max(0, minBytesPerSecond);
        this.nanosPerByte = this.minBytesPerSecond > 0 ? Math.max(1, TimeUnit.SECONDS.toNanos(1) / this.minBytesPerSecond) : 0;
        this.pieceBytes = this.minBytesPerSecond > 0 ? (int) Math.min(MAX_PIECE_BYTES, Math.max(MIN_PIECE_BYTES, 2L * this.minBytesPerSecond)) : Integer.MAX_VALUE;
        this.clock = clock;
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
        if (promise.isVoid()) {
            ctx.write(msg, promise); // nobody is told when it is done: it cannot be watched
            return;
        }
        if (msg instanceof ByteBuf buf && buf.readableBytes() > pieceBytes) {
            writeInPieces(ctx, buf, promise);
            return;
        }
        track(promise, sizeOf(msg)); // before the write: the write may release the message
        ctx.write(msg, promise);
    }

    /**
     * a large write is written as pieces, in order: the promise of a piece is done when the client has taken it, that is how the progress of the client is known. The promise of the write is the one of the last
     * piece (the pieces are taken in order, and fail together when the connection is closed): it is done when the whole write is.
     */
    private void writeInPieces(ChannelHandlerContext ctx, ByteBuf buf, ChannelPromise promise) {
        final List<ByteBuf> pieces = new ArrayList<>(buf.readableBytes() / pieceBytes);
        try {
            while (buf.readableBytes() > pieceBytes) {
                pieces.add(buf.readRetainedSlice(pieceBytes));
            }
        } catch (Throwable ex) {
            pieces.forEach(ReferenceCountUtil::safeRelease);
            ReferenceCountUtil.safeRelease(buf);
            promise.tryFailure(ex);
            return;
        }
        for (ByteBuf piece : pieces) {
            ChannelPromise piecePromise = ctx.newPromise();
            track(piecePromise, piece.readableBytes());
            ctx.write(piece, piecePromise);
        }
        track(promise, buf.readableBytes()); // what is left of the buffer
        ctx.write(buf, promise);
    }

    private void track(ChannelPromise promise, long bytes) {
        if (written == null) {
            written = new ArrayList<>(2);
        }
        written.add(new Pending(promise, bytes));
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
        final long now = clock.getAsLong();
        if (pending.isEmpty()) { // the client has taken everything before: a new busy period, with its own grace period
            busyStartNanos = now;
            busyBytes = 0;
        }
        if (nanosPerByte > 0) {
            busyBytes += p.bytes;
            p.offsetNanos = timeoutNanos + mulSaturated(busyBytes, nanosPerByte); // what was written up to this write has to be taken by then
        }
        pending.addLast(p);
        p.promise.addListener(f -> taken(p));
        if (timer == null && pending.peekFirst() == p) {
            start(p, now);
        }
    }

    private void taken(Pending p) {
        boolean first = pending.peekFirst() == p;
        pending.remove(p);
        if (first) { // the next write is the one that the client reads now
            cancelTimer();
            Pending next = pending.peekFirst();
            if (next != null) {
                start(next, clock.getAsLong());
            }
        }
    }

    private void start(Pending p, long now) {
        // a minimum speed: the line of the busy period (the grace period is not given again for every write). None: the time of a write starts when it is the next one that the client reads
        long delay = nanosPerByte > 0 ? (busyStartNanos - now) + p.offsetNanos : timeoutNanos;
        timer = ctx.executor().schedule(() -> check(p), Math.max(0, delay), TimeUnit.NANOSECONDS);
    }

    private void check(Pending p) {
        timer = null;
        if (p.promise.isDone() || pending.peekFirst() != p) {
            return;
        }
        long held = LOG_LIMITER.tryAcquire();
        if (held >= 0) {
            log.info(() -> "The client does not read what the server writes (" + TimeUnit.NANOSECONDS.toSeconds(timeoutNanos) + " seconds, then " + minBytesPerSecond + " bytes per second, " + pending.size()
                    + " writes wait), close " + ctx.channel() + (held > 0 ? " (" + held + " more closed since the last report)" : ""));
        }
        ctx.close(); // the promises of the writes that wait fail
        stop();
    }

    private static long mulSaturated(long a, long b) {
        return a > Long.MAX_VALUE / 4 / b ? Long.MAX_VALUE / 4 : a * b;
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
