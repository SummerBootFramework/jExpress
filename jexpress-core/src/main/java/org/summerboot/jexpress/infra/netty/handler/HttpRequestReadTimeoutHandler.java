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
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.HttpContent;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.util.AttributeKey;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.ScheduledFuture;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * REF283-V6-04: closes an HTTP connection whose client sends a request too slowly. {@link HttpIdleStateHandler} closes a connection that does nothing, but a client that sends one byte of the header every
 * few seconds (slowloris), or one byte of the body, is never idle and used to keep its connection (and its file descriptor) for ever.
 * <p>
 * A request has {@code timeout} from its first byte to its end (the header and the body) to arrive. The time is extended by one second for every {@code minBytesPerSecond} bytes that arrive, so a client
 * that sends at least that fast, e.g. a large upload, is never cut, and a client that sends slower is closed when the time is over. {@code minBytesPerSecond = 0}: the time is not extended.
 * <p>
 * It has to be added before the HTTP codec (it counts the bytes, the header of a request is not decoded while it trickles in) together with {@link #END_OF_REQUEST} after the codec, which tells it that
 * a request has arrived completely. A connection that was upgraded to WebSocket is left alone. The time is kept by the checks that are scheduled on the event loop of the channel, not by a clock.
 * <p>
 * REF284-R3Minor7: the bytes of the connection are counted until the head of the request is decoded, then the content that the codec decodes ({@link #END_OF_REQUEST} counts it): the chunk sizes, the chunk
 * extensions (up to the length of a line for every chunk) and the trailers of a chunked body earned the time of a request that delivered next to nothing (an upload that kept its place with one byte of
 * content and thousands of bytes of extensions a second), and so did the bytes that the codec drops after a request that it could not decode.
 */
public class HttpRequestReadTimeoutHandler extends ChannelInboundHandlerAdapter {

    public static final String NAME = "http-read-timeout";
    public static final String END_NAME = "http-read-end";

    /**
     * add it right after the HTTP codec: the last content of a request ends the time of that request
     */
    public static final ChannelHandler END_OF_REQUEST = new EndOfRequest();

    protected static final Logger log = LogManager.getLogger(HttpRequestReadTimeoutHandler.class.getName());

    private static final AttributeKey<HttpRequestReadTimeoutHandler> HANDLER = AttributeKey.valueOf("jexpress.http.requestReadTimeout");

    protected final long timeoutNanos;
    protected final long nanosPerByte; // 0 = the time is not extended
    protected final long minRecheckNanos; // a check is not repeated faster than this, the part that it gives for free has to be paid by the bytes that arrive after it

    private ChannelHandlerContext ctx;
    private volatile boolean receiving; // the first byte of a request was read, the last content of it was not (REF284-M5: read by the thread that shuts the server down)
    private boolean inBody; // REF284-R3Minor7: the head of the request was decoded: its content is counted, not the bytes of the connection
    private long bytes; // received since the first byte of the request
    private long checkedBytes; // the part of them that was already turned into time
    private long debtNanos; // the time that was given beyond what the bytes have earned
    private boolean webSocket;
    private ScheduledFuture<?> timer;

    /**
     * @param timeoutSeconds    the time to receive a request, extended as the bytes arrive
     * @param minBytesPerSecond one second is added to the time for this number of bytes, 0 = the time is not extended
     */
    public HttpRequestReadTimeoutHandler(int timeoutSeconds, int minBytesPerSecond) {
        this.timeoutNanos = TimeUnit.SECONDS.toNanos(Math.max(timeoutSeconds, 1));
        this.nanosPerByte = minBytesPerSecond > 0 ? Math.max(1, TimeUnit.SECONDS.toNanos(1) / minBytesPerSecond) : 0;
        this.minRecheckNanos = Math.max(TimeUnit.MILLISECONDS.toNanos(10), timeoutNanos / 10);
    }

    /**
     * REF284-M5: a request of the channel is being received (its first byte was read, its last content was not): the server that shuts down does not cut it. false when the handler is not in the pipeline
     * (the time to receive a request is not limited), or the channel is a WebSocket.
     */
    public static boolean isReceiving(Channel channel) {
        HttpRequestReadTimeoutHandler handler = channel.attr(HANDLER).get();
        return handler != null && handler.receiving;
    }

    /**
     * the request of the channel was received completely (its last content was decoded), what comes next is the processing of it, not a slow client
     */
    public static void requestReceived(Channel channel) {
        onTheEventLoop(channel, HttpRequestReadTimeoutHandler::stop);
    }

    /**
     * REF284-R3Minor7: the head of a request of the channel was decoded: its body is measured by its content (see {@link #contentReceived}), the bytes of the connection are not counted until it ends
     */
    public static void headReceived(Channel channel) {
        onTheEventLoop(channel, HttpRequestReadTimeoutHandler::bodyStarts);
    }

    /**
     * REF284-R3Minor7: a part of the body of the request of the channel was decoded
     *
     * @param bytes the length of the content of that part
     */
    public static void contentReceived(Channel channel, int bytes) {
        onTheEventLoop(channel, handler -> handler.content(bytes));
    }

    private static void onTheEventLoop(Channel channel, Consumer<HttpRequestReadTimeoutHandler> action) {
        HttpRequestReadTimeoutHandler handler = channel.attr(HANDLER).get();
        if (handler != null) {
            EventExecutor executor = handler.ctx.executor();
            if (executor.inEventLoop()) {
                action.accept(handler);
            } else {
                executor.execute(() -> action.accept(handler));
            }
        }
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        this.ctx = ctx;
        ctx.channel().attr(HANDLER).set(this);
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        stop();
        ctx.channel().attr(HANDLER).compareAndSet(this, null);
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        stop();
        ctx.fireChannelInactive();
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (msg instanceof ByteBuf buf && !webSocket) {
            if (ctx.pipeline().get(WebSocketServerProtocolHandler.class) != null) {
                webSocket = true; // the bytes are not HTTP any more
                stop();
            } else if (!inBody) {
                bytesRead(buf.readableBytes()); // before the codec takes the bytes: the head of a request is not decoded while it trickles in
            }
        }
        try {
            ctx.fireChannelRead(msg);
        } finally {
            if (receiving && timer == null) { // a request that arrives completely in one read, the usual one, is over by now and never needs a timer
                timer = ctx.executor().schedule(this::check, timeoutNanos, TimeUnit.NANOSECONDS);
            }
        }
    }

    private void bytesRead(int n) {
        if (!receiving) {
            start();
        }
        bytes += n;
    }

    private void start() {
        receiving = true;
        bytes = 0;
        checkedBytes = 0;
        debtNanos = 0;
    }

    /**
     * REF284-R3Minor7: the head of the request was decoded. A head that arrived in the read that ended the request before it starts the time of its request here
     */
    private void bodyStarts() {
        if (!receiving) {
            start();
        }
        inBody = true;
    }

    /**
     * REF284-R3Minor7: content of the body of the request was decoded
     */
    private void content(int n) {
        if (inBody) {
            bytes += n;
        }
    }

    /**
     * the time of the request is over: it is extended by what the bytes that arrived since the last check earned, less what was given beyond that before, or the connection is closed
     */
    private void check() {
        timer = null;
        if (!receiving) {
            return;
        }
        long newBytes = bytes - checkedBytes;
        checkedBytes = bytes;
        long credit = earned(newBytes) - debtNanos;
        if (credit <= 0) {
            receiving = false;
            log.debug(() -> "HTTP request is received too slowly (" + bytes + " bytes), close " + ctx.channel());
            ctx.close();
            return;
        }
        long delay = Math.max(credit, minRecheckNanos);
        debtNanos = delay - credit;
        timer = ctx.executor().schedule(this::check, delay, TimeUnit.NANOSECONDS);
    }

    private long earned(long newBytes) {
        if (nanosPerByte == 0) {
            return 0;
        }
        return newBytes > Long.MAX_VALUE / 4 / nanosPerByte ? Long.MAX_VALUE / 4 : newBytes * nanosPerByte;
    }

    private void stop() {
        receiving = false;
        inBody = false;
        if (timer != null) {
            timer.cancel(false);
            timer = null;
        }
    }

    @ChannelHandler.Sharable
    private static final class EndOfRequest extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (msg instanceof HttpRequest) {
                headReceived(ctx.channel()); // REF284-R3Minor7
            }
            if (msg instanceof HttpContent content) {
                contentReceived(ctx.channel(), content.content().readableBytes()); // REF284-R3Minor7: the content, without the chunk sizes, the chunk extensions and the trailers around it
            }
            if (msg instanceof LastHttpContent) {
                requestReceived(ctx.channel());
            }
            ctx.fireChannelRead(msg);
        }
    }
}

