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

package org.summerboot.jexpress.infra.websocket.stomp;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.websocketx.BinaryWebSocketFrame;
import io.netty.handler.codec.http.websocketx.ContinuationWebSocketFrame;
import io.netty.handler.codec.http.websocketx.TextWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketFrame;

/**
 * Minimal bridge: accept Text/Binary/Continuation websocket frames and pass payload to STOMP decoder.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class WebSocketFrameToByteBufDecoder extends SimpleChannelInboundHandler<WebSocketFrame> {
    @Override
    protected void channelRead0(ChannelHandlerContext ctx, WebSocketFrame frame) {
        // Process only data frames. Ping/Pong/Close are handled by upstream protocol handlers.
        // Extract and forward the inner ByteBuf to downstream STOMP decoder.
        // REF284-M6: a message that a peer (or a proxy) sends in fragments (RFC 6455 5.4) is a Text or Binary frame with FIN=0 followed by Continuation frames: the Continuation frames were dropped,
        // so the STOMP frame was never complete (the aggregator waited for the rest of it, and the application never saw it). The STOMP decoder is a stream decoder: it takes the payloads in order.
        if (frame instanceof TextWebSocketFrame || frame instanceof BinaryWebSocketFrame || frame instanceof ContinuationWebSocketFrame) {
            ctx.fireChannelRead(frame.content().retain());
        }
        // Note: non-data websocket control frames are intentionally ignored here.
    }
}
