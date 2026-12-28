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
package org.summerboot.jexpress.infra.netty;

import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.handler.codec.http.websocketx.CloseWebSocketFrame;
import io.netty.handler.codec.http.websocketx.WebSocketCloseStatus;
import io.netty.handler.codec.http.websocketx.WebSocketServerProtocolHandler;
import io.netty.util.AttributeKey;
import org.summerboot.jexpress.infra.netty.handler.HttpIdleStateHandler;
import org.summerboot.jexpress.infra.netty.handler.HttpRequestReadTimeoutHandler;

import java.util.concurrent.RejectedExecutionException;

/**
 * REF284-M5: what a server that shuts down does to a connection: a connection that has no request in progress is closed (after what it still has to write), one that has is left to finish and is closed when
 * it is done, and a WebSocket is told that the server is going away. See {@link NioServer#shutdown(long, long)}.
 * <p>
 * A request is in progress from its first byte (a slow upload is not cut: {@link HttpRequestReadTimeoutHandler#isReceiving}) to the end of the work of the business handler (the response is written by then, what
 * is still to be written is flushed before the connection is closed): {@link HttpIdleStateHandler#hasRequestInProgress}.
 */
public final class ConnectionDrain {

    private static final AttributeKey<Boolean> CLOSING = AttributeKey.valueOf("jexpress.connection.draining");

    private ConnectionDrain() {
    }

    /**
     * @return true: a request of the connection is being received, processed or answered
     */
    public static boolean isBusy(Channel channel) {
        return HttpIdleStateHandler.hasRequestInProgress(channel) || HttpRequestReadTimeoutHandler.isReceiving(channel);
    }

    public static boolean isWebSocket(Channel channel) {
        return channel.pipeline().get(WebSocketServerProtocolHandler.class) != null;
    }

    /**
     * closes the connection if it has nothing in progress (it is looked at on its event loop, so that a request that is being read is not missed), otherwise leaves it: call it again later.
     * The close is asked once, whatever the number of calls.
     */
    public static void closeWhenIdle(Channel channel) {
        if (!channel.isOpen() || channel.attr(CLOSING).get() != null) {
            return;
        }
        try {
            channel.eventLoop().execute(() -> {
                if (!channel.isOpen() || channel.attr(CLOSING).get() != null) {
                    return;
                }
                if (isWebSocket(channel)) {
                    channel.attr(CLOSING).set(Boolean.TRUE);
                    channel.writeAndFlush(new CloseWebSocketFrame(WebSocketCloseStatus.ENDPOINT_UNAVAILABLE, "the server is shutting down")).addListener(ChannelFutureListener.CLOSE);
                } else if (!isBusy(channel)) {
                    channel.attr(CLOSING).set(Boolean.TRUE);
                    channel.writeAndFlush(Unpooled.EMPTY_BUFFER).addListener(ChannelFutureListener.CLOSE); // after what was written before: the response of the last request is not cut
                }
            });
        } catch (RejectedExecutionException ex) { // the event loop is down, the connection with it
            channel.close();
        }
    }
}
