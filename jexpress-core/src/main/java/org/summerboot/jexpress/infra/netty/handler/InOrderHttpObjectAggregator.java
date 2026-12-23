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

import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.DecoderResult;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.HttpMessage;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpUtil;
import io.netty.handler.codec.http.TooLongHttpContentException;

/**
 * REF284-Minor3: an {@link HttpObjectAggregator} that leaves the answer to a request that is over its limit to the handlers behind it, in the order of the requests of the connection.
 * <p>
 * The aggregator writes the 413 that it gives to such a request itself, from its own context: the write goes towards the socket, it does not pass the {@link HttpPipeliningHandler} that is behind the aggregator
 * (REF284-M3), which has the responses of the requests before it still to write. A client that pipelined {@code GET /slow} and then a body that is too large got the 413 first and the response of {@code /slow} after
 * it: it took the 413 for the answer to {@code /slow} and the answer of {@code /slow} for the one to the other request. The same is true of the 413 that is the answer to {@code Expect: 100-continue} with a
 * {@code Content-Length} that is too large (the aggregator closed the connection after it, before the earlier responses were written).
 * <p>
 * Now the request that is over the limit is handed over like a request that failed to decode: an empty {@link io.netty.handler.codec.http.FullHttpRequest} that has its method, its URI and its headers, and a
 * {@link DecoderResult} that failed with a {@link TooLongHttpContentException}. It goes through the {@link HttpPipeliningHandler} in its turn, and the handler that answers it (the {@code NioServerHttpRequestHandler}
 * answers {@code 413} for it, and closes the connection: the rest of the body is still to come, and the aggregator drops it) writes the response in its turn. Nothing is written to the connection before that.
 * <p>
 * What is not changed: {@code 100 Continue} (it is an interim response, the client has to read it before any final response, whichever request it is for) and {@code 417} (an {@code Expect} that is not
 * {@code 100-continue}, which is rare).
 */
public class InOrderHttpObjectAggregator extends HttpObjectAggregator {

    public InOrderHttpObjectAggregator(int maxContentLength) {
        super(maxContentLength);
    }

    @Override
    protected Object newContinueResponse(HttpMessage start, int maxContentLength, ChannelPipeline pipeline) {
        if (HttpUtil.is100ContinueExpected(start) && isContentLengthInvalid(start, maxContentLength)) {
            return null; // not the 413 (and the close) of the aggregator: the request is handed over by handleOversizedMessage, in its order
        }
        return super.newContinueResponse(start, maxContentLength, pipeline);
    }

    @Override
    protected void handleOversizedMessage(ChannelHandlerContext ctx, HttpMessage oversized) {
        if (oversized instanceof HttpRequest request) {
            // the oversized message is released by the caller, and the rest of the content of this request is dropped by the aggregator: nothing of it is kept here
            DefaultFullHttpRequest failed = new DefaultFullHttpRequest(request.protocolVersion(), request.method(), request.uri(), Unpooled.EMPTY_BUFFER);
            failed.headers().add(request.headers());
            failed.setDecoderResult(DecoderResult.failure(new TooLongHttpContentException("HTTP content length exceeded " + maxContentLength() + " bytes.")));
            ctx.fireChannelRead(failed);
        } else {
            ctx.close(); // a response that is too large: the aggregator of a server does not get one
        }
    }
}
