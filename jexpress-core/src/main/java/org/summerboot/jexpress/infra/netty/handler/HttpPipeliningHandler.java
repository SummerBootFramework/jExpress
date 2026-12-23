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
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpUtil;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.util.ReferenceCountUtil;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.util.concurrent.LogRateLimiter;

import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;

/**
 * REF284-M3: serves the requests of a connection one at a time, in the order in which they arrived (HTTP/1.1 pipelining: a client sends the next request before it has the response of the previous one,
 * RFC 7230 6.3.2: the responses have to be in the order of the requests).
 * <p>
 * The business handler answers from the business executor, so the requests of a connection used to be processed at the same time, and the response of the one that finished first was written first
 * (a pipelined {@code GET /slow} and {@code GET /fast} were answered fast, slow: the client took the body of the second as the response of the first). A connection could also have any number of them
 * running: 100 000 small requests in a few TCP segments started 100 000 virtual threads (REF284-C2).
 * <p>
 * Now a request is handed over (to the handlers behind this one) only when nothing is in progress on the connection: the response of the previous request was written (its last content is flushed to the
 * socket: the client has taken it, a client that does not read it does not get the next request processed, REF284-C3). A request that arrives before that waits, at most {@code maxQueued} of them: when a
 * client sends more, or {@code maxQueued} is 0, the connection is closed (a client that pipelines has to retry what the server did not answer, RFC 7230 6.3.2). While requests wait, the connection
 * stops reading (the rest stays in the socket buffer of the kernel, the client is slowed down by TCP) and reads again when the last of them is handed over. A client that does not pipeline never waits and
 * never sees the reading stopped: its next request arrives after the response.
 * <p>
 * A request that is not keep-alive ({@code Connection: close}, HTTP/1.0) is the last one that is served on the connection, what comes after it is dropped (RFC 7230 6.6). So is a response that is not keep-alive
 * (REF284-R3M5: {@code Connection: close}, the server closes the connection after it).
 * What it knows about a response: the last content that is written through it (a {@code FullHttpResponse} is one, a streamed response ends with {@code LastHttpContent}, as the ones of {@code NioHttpUtil.sendFile} and
 * {@code NioHttpUtil.sendData} do, REF284-minor4); a response that is not ended by one (a raw stream of a handler of the application) is followed by the close of the connection. A {@code 101} response (WebSocket) ends
 * the HTTP of the connection, this handler does nothing after it.
 * <p>
 * It has to be added right after the {@code HttpObjectAggregator}, before the handlers that answer (ping, the business handler, the WebSocket handshake): they must not see a request while another one is in
 * progress. What the aggregator writes by itself does not pass this handler (a write goes from the handler that makes it towards the socket): {@link InOrderHttpObjectAggregator} is the aggregator that does not write
 * the answer to a request that is too large, it hands that request over (REF284-Minor3). A handler before the aggregator (the file upload handlers) answers on its own, it is not serialized with the others:
 * {@link PipelinedUploadGuard} refuses an upload that is pipelined behind a request that is not answered yet (REF284-M3). All of it runs on the event loop of the channel.
 */
public class HttpPipeliningHandler extends ChannelDuplexHandler {

    public static final String NAME = "http-pipelining";

    protected static final Logger log = LogManager.getLogger(HttpPipeliningHandler.class.getName());

    private static final LogRateLimiter LOG_LIMITER = new LogRateLimiter(1, TimeUnit.SECONDS);

    protected final int maxQueued;

    private ArrayDeque<FullHttpRequest> queue;
    private boolean responding; // a request was handed over, its response is not written yet
    private boolean closing; // the last request that is served on the connection was handed over, or the connection is being closed
    private boolean upgraded; // the connection is WebSocket now
    private boolean paused; // this handler stopped the reading
    private boolean draining;

    /**
     * @param maxQueued the most requests that wait for the response of the previous one, 0 = none: a client that pipelines is closed
     */
    public HttpPipeliningHandler(int maxQueued) {
        this.maxQueued = Math.max(0, maxQueued);
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (upgraded || !(msg instanceof FullHttpRequest request)) {
            ctx.fireChannelRead(msg);
            return;
        }
        if (closing) {
            ReferenceCountUtil.release(request); // nothing is served after the last request of the connection
            return;
        }
        if (!responding && (queue == null || queue.isEmpty())) {
            handOver(ctx, request);
            return;
        }
        // the response of the previous request is not written yet: this one waits for its turn
        if (queue == null) {
            queue = new ArrayDeque<>();
        }
        if (queue.size() >= maxQueued) {
            ReferenceCountUtil.release(request);
            long held = LOG_LIMITER.tryAcquire();
            if (held >= 0) {
                log.info(() -> "The client pipelines more than " + maxQueued + " requests, close " + ctx.channel() + (held > 0 ? " (" + held + " more closed since the last report)" : ""));
            }
            closing = true;
            clearQueue();
            ctx.close();
            return;
        }
        queue.add(request);
        pause(ctx);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        boolean last = false;
        boolean switched = false;
        if (!upgraded) {
            if (msg instanceof HttpResponse response) {
                int code = response.status().code();
                switched = code == HttpResponseStatus.SWITCHING_PROTOCOLS.code();
                last = msg instanceof LastHttpContent && code >= HttpResponseStatus.OK.code(); // 1xx is an interim response, the final one follows
                if (code >= HttpResponseStatus.OK.code() && !switched && !HttpUtil.isKeepAlive(response)) {
                    // REF284-R3M5: a response that ends the connection (Connection: close) is the last one: RFC 7230 6.6, the server does not process the requests that the client sent after it. The one that
                    // waited was handed over when the response was written, while the connection was being closed (the last resort of a request, the 429 of RejectedCloseConnection, a server that shuts down)
                    closing = true;
                    clearQueue();
                    resume(ctx);
                }
            } else {
                last = msg instanceof LastHttpContent;
            }
        }
        ctx.write(msg, promise);
        if (switched) {
            upgraded = true;
            clearQueue();
            resume(ctx);
        } else if (last) {
            if (promise.isVoid()) {
                responseDone(ctx);
            } else {
                promise.addListener(f -> responseDone(ctx)); // done: the client has taken the response (or it failed, the client is gone)
            }
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        closing = true;
        clearQueue();
        ctx.fireChannelInactive();
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        clearQueue();
        resume(ctx);
    }

    private void handOver(ChannelHandlerContext ctx, FullHttpRequest request) {
        responding = true;
        if (!HttpUtil.isKeepAlive(request)) {
            closing = true; // RFC 7230 6.6: the client does not send more, or what it sends is not served
            clearQueue();
            resume(ctx);
        }
        ctx.fireChannelRead(request);
    }

    private void responseDone(ChannelHandlerContext ctx) {
        responding = false;
        drain(ctx);
    }

    /**
     * hands over the requests that wait, one at a time (a request that is answered at once, by the ping handler, lets the next one in)
     */
    private void drain(ChannelHandlerContext ctx) {
        if (draining) {
            return;
        }
        draining = true;
        try {
            while (!responding && queue != null && !queue.isEmpty()) {
                FullHttpRequest next = queue.poll();
                if (closing || upgraded || !ctx.channel().isActive()) {
                    ReferenceCountUtil.release(next);
                    continue;
                }
                handOver(ctx, next);
            }
            if (!responding && (queue == null || queue.isEmpty())) {
                resume(ctx);
            }
        } finally {
            draining = false;
        }
    }

    private void pause(ChannelHandlerContext ctx) {
        ChannelConfig config = ctx.channel().config();
        if (!paused && config.isAutoRead()) {
            paused = true;
            config.setAutoRead(false); // the requests that are already decoded still arrive, what the client sends next stays in the socket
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

    private void clearQueue() {
        if (queue != null) {
            FullHttpRequest request;
            while ((request = queue.poll()) != null) {
                ReferenceCountUtil.release(request);
            }
        }
    }
}
