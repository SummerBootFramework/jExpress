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

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.util.ReferenceCountUtil;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.util.concurrent.LogRateLimiter;
import org.summerboot.jexpress.webserver.multipart.MultipartUtil;

import java.util.concurrent.TimeUnit;

/**
 * REF284-M3: a multipart upload is not accepted behind a request of the same connection that is not answered yet (HTTP/1.1 pipelining).
 * <p>
 * {@link HttpPipeliningHandler} serves the requests of a connection one at a time, in order, but it is behind the {@code HttpObjectAggregator}, and the upload handlers are before it: they decode the body
 * chunk by chunk, and answer on their own. An upload that is pipelined behind a request that is still in progress (a {@code GET /slow} on the business executor) was answered at once, before that request:
 * the client takes the response of the upload for the one of the {@code GET} (RFC 7230 6.3.2: the responses are in the order of the requests).
 * <p>
 * This handler counts the requests that are not answered (a request is counted when its head arrives, it is answered by the last content that is written for it, a {@code FullHttpResponse} is one, a
 * {@code 1xx} response is not: the final one follows). When a multipart request arrives while the count is not 0, it is refused: it is dropped with the rest of what the client sends, and the connection is
 * closed when the responses that are owed are written, after {@code closeDelayMillis} (the client is still sending the body, closing at once may reset the connection before it has read them). A client that
 * pipelines has to retry what the server did not answer (RFC 7230 6.3.2); one that does not (a browser, curl) sends the upload after the response, it is never refused. What is not an upload is not touched.
 * A {@code 101} response (WebSocket) ends the HTTP of the connection, this handler does nothing after it.
 * <p>
 * It has to be added after the HTTP codec (and the handler that ends the time of a request), before the handlers that answer: it sees every request before them, and every response that is written for a
 * request. It has no state that needs to be released, it runs on the event loop of the channel.
 */
public class PipelinedUploadGuard extends ChannelDuplexHandler {

    public static final String NAME = "http-upload-guard";

    /**
     * the same as the one that the upload handlers wait before they close a connection whose upload they reject
     */
    public static final long DEFAULT_CLOSE_DELAY_MILLIS = 1000;

    protected static final Logger log = LogManager.getLogger(PipelinedUploadGuard.class.getName());

    private static final LogRateLimiter LOG_LIMITER = new LogRateLimiter(1, TimeUnit.SECONDS);

    protected final long closeDelayMillis;

    private int unanswered; // the requests whose last response is not written yet
    private boolean closing; // an upload was refused: nothing more is read, the connection is closed when the responses that are owed are written
    private boolean upgraded; // the connection is WebSocket now

    public PipelinedUploadGuard() {
        this(DEFAULT_CLOSE_DELAY_MILLIS);
    }

    public PipelinedUploadGuard(long closeDelayMillis) {
        this.closeDelayMillis = Math.max(0, closeDelayMillis);
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (closing) {
            ReferenceCountUtil.release(msg); // the body of the upload that was refused, and whatever follows: the connection is closed after the responses that are owed
            return;
        }
        if (!upgraded && msg instanceof HttpRequest request) {
            if (unanswered > 0 && isUpload(request)) {
                closing = true;
                long held = LOG_LIMITER.tryAcquire();
                if (held >= 0) {
                    final int owed = unanswered;
                    log.info(() -> "A multipart upload is pipelined behind " + owed + " request(s) that are not answered yet, it is refused, " + ctx.channel() + " is closed after their responses" + (held > 0 ? " (" + held + " more were refused since the last report)" : ""));
                }
                ReferenceCountUtil.release(msg);
                return;
            }
            unanswered++;
        }
        ctx.fireChannelRead(msg);
    }

    /**
     * a request that is declared multipart, and can not be understood (an empty parameter of its Content-Type) is an upload too: the upload handler answers it, with 400
     */
    private static boolean isUpload(HttpRequest request) {
        try {
            return MultipartUtil.isMultipart(request);
        } catch (DecoderException ex) {
            return true;
        }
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
            } else {
                last = msg instanceof LastHttpContent;
            }
        }
        ctx.write(msg, promise);
        // the order of the responses on the wire is the order of the writes: from here on nothing that is written can pass this response
        if (switched) {
            upgraded = true;
            if (closing) {
                closeLater(ctx, promise); // what the client sent after the handshake request is not a WebSocket frame
            }
        } else if (last && unanswered > 0) {
            unanswered--;
            if (closing && unanswered == 0) {
                closeLater(ctx, promise);
            }
        }
    }

    /**
     * closes the connection, when the response that was just written is flushed, and the client has had the time to read it
     */
    private void closeLater(ChannelHandlerContext ctx, ChannelPromise written) {
        if (written.isVoid()) {
            scheduleClose(ctx);
        } else {
            written.addListener(f -> scheduleClose(ctx));
        }
    }

    private void scheduleClose(ChannelHandlerContext ctx) {
        ctx.executor().schedule(() -> ctx.channel().close(), closeDelayMillis, TimeUnit.MILLISECONDS);
    }
}
