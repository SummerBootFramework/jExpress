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

import com.google.inject.Inject;
import com.google.inject.Key;
import com.google.inject.name.Named;
import com.google.inject.name.Names;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.websocketx.extensions.compression.WebSocketServerCompressionHandler;
import io.netty.handler.logging.LogLevel;
import io.netty.handler.logging.LoggingHandler;
import io.netty.handler.stream.ChunkedWriteHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.infra.netty.handler.BootHttpFileUploadRejector;
import org.summerboot.jexpress.infra.netty.handler.HeartbeatRecIdleStateHandler;
import org.summerboot.jexpress.infra.netty.handler.HeartbeatSentIdleStateHandler;
import org.summerboot.jexpress.infra.netty.handler.HttpIdleStateHandler;
import org.summerboot.jexpress.infra.netty.handler.HttpPipeliningHandler;
import org.summerboot.jexpress.infra.netty.handler.HttpRequestReadTimeoutHandler;
import org.summerboot.jexpress.infra.netty.handler.ResponseWriteTimeoutHandler;
import org.summerboot.jexpress.infra.websocket.handler.WebSocketAuthHandlerOtt;

import java.util.ArrayList;
import java.util.List;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class HttpNioChannelInitializer extends NioChannelInitializer {

    protected final static ChannelHandler DefaultFileUploadRejector = new BootHttpFileUploadRejector();

    protected static final Logger LoggingHandlerLogger = LogManager.getLogger(LoggingHandler.class);

    @Inject
    @Named("BootHttpPingHandler")
    protected ChannelHandler defaultHttpPingHandler;

    @Inject
    @Named("BootHttpRequestHandler")
    protected ChannelHandler defaultHttpRequestHandler;

    protected final ChannelHandler defaultLoggingHandler = new LoggingHandler(LogLevel.DEBUG);

    @Override
    protected void initChannelPipeline(ChannelPipeline channelPipeline, NioConfig nioCfg) {
        ChannelHandler ch;

        // 0. logging
        if (LoggingHandlerLogger.isDebugEnabled()) {
            channelPipeline.addLast(defaultLoggingHandler);
        }

        // 0.1 REF283-V5-08: a connection that has nothing to do is closed (HTTP only: the handler leaves a WebSocket connection alone)
        if (nioCfg.getHttpIdleTimeoutSeconds() > 0) {
            channelPipeline.addLast(HttpIdleStateHandler.NAME, new HttpIdleStateHandler(nioCfg.getHttpIdleTimeoutSeconds()));
        }

        // 0.2 REF283-V6-04: a client that sends a request too slowly is closed, the time of a request ends after the HTTP codec (see below)
        final boolean readTimeout = nioCfg.getHttpRequestReadTimeoutSeconds() > 0;
        if (readTimeout) {
            channelPipeline.addLast(HttpRequestReadTimeoutHandler.NAME, new HttpRequestReadTimeoutHandler(nioCfg.getHttpRequestReadTimeoutSeconds(), nioCfg.getHttpRequestReadMinBytesPerSecond()));
        }

        // 1*. Heartbeat: Non-HTTP
        if (nioCfg.getReaderIdleSeconds() > 0) {
            if (namedReadIdle != null) {
                for (String named : namedReadIdle) {
                    ch = injector.getInstance(Key.get(ChannelHandler.class, Names.named(named)));
                    channelPipeline.addLast("tcp-ping_" + named, ch);
                }
            } else {
                channelPipeline.addLast("tcp-ping", new HeartbeatRecIdleStateHandler(nioCfg.getReaderIdleSeconds()));
            }
        }
        if (nioCfg.getWriterIdleSeconds() > 0) {
            if (namedWriteIdle != null) {
                for (String named : namedWriteIdle) {
                    ch = injector.getInstance(Key.get(ChannelHandler.class, Names.named(named)));
                    channelPipeline.addLast("tcp-pong_" + named, ch);
                }
            } else {
                channelPipeline.addLast("tcp-pong", new HeartbeatSentIdleStateHandler(nioCfg.getWriterIdleSeconds()));
            }
        }

        // 2. HTTP base: codec, chunked
        channelPipeline.addLast("http-codec", new HttpServerCodec(nioCfg.getHttpServerCodec_MaxInitialLineLength(), nioCfg.getHttpServerCodec_MaxHeaderSize(), nioCfg.getHttpServerCodec_MaxChunkSize()));// to support both HTTP encode and decode in one handler for performance
        if (readTimeout) {
            channelPipeline.addLast(HttpRequestReadTimeoutHandler.END_NAME, HttpRequestReadTimeoutHandler.END_OF_REQUEST); // REF283-V6-04: the last content of a request ends its time
        }
        // 2.1 REF284-C3: a client that does not read what the server writes (slow read) is closed. It is before the chunked handler: a large file is written in chunks, the time is kept for every chunk
        if (nioCfg.getResponseWriteTimeoutSeconds() > 0) {
            channelPipeline.addLast(ResponseWriteTimeoutHandler.NAME, new ResponseWriteTimeoutHandler(nioCfg.getResponseWriteTimeoutSeconds(), nioCfg.getResponseWriteMinBytesPerSecond()));
        }
        channelPipeline.addLast("http-chunked", new ChunkedWriteHandler());// to support large file transfer
        //channelPipeline.addLast(new HttpContentCompressor());

        // 3*. File upload: after codec, chunked and before aggregator
        if (namedFileUpload != null && !namedFileUpload.isEmpty()) {
            for (String named : namedFileUpload) {
                ch = injector.getInstance(Key.get(ChannelHandler.class, Names.named(named)));
                channelPipeline.addLast("file-upload-" + named, ch);// to support file upload, must before HttpObjectAggregator
            }
        } else {
            channelPipeline.addLast("file-upload-reject", DefaultFileUploadRejector);
        }

        // 4. HTTP base: aggregator
        channelPipeline.addLast("http-aggregator", new HttpObjectAggregator(nioCfg.getHttpObjectAggregatorMaxContentLength()));// to merge multple messages into single request or response

        // 4.1 REF284-M3: the requests of a connection are served one at a time, in order (HTTP/1.1 pipelining), what answers is behind this handler
        channelPipeline.addLast(HttpPipeliningHandler.NAME, new HttpPipeliningHandler(nioCfg.getHttpPipeliningMaxQueued()));

        // 5. websocket
        if (namedWebsocket != null) {
            boolean isWebSocketCompress = nioCfg.isWebSocketCompress();
            if (isWebSocketCompress) {
                channelPipeline.addLast("ws-compress", new WebSocketServerCompressionHandler(nioCfg.getMaxCompressAllocation()));
            }

            // A dynamic route authentication handler is added. After the handler finishes execution,
            // it will dynamically add a WebSocketServerProtocolHandler and either ChatModuleHandler or GameModuleHandler to the end of the pipeline based on the path.
            channelPipeline.addLast(WebSocketAuthHandlerOtt.BASENAME, new WebSocketAuthHandlerOtt(injector, namedWebsocket));
        }

        // 6*. Ping
        if (namedPing != null) {
            for (String named : namedPing) {
                ch = injector.getInstance(Key.get(ChannelHandler.class, Names.named(named)));
                channelPipeline.addLast("Ping_" + named, ch);
            }
        } else {
            channelPipeline.addLast("Ping", defaultHttpPingHandler);
        }

        // 7*. Tell the pipeline to run My Business Logic Handler's event handler methods in a different thread than an I/O thread, so that the I/O thread is not blocked by a time-consuming task.
        // If the business logic is fully asynchronous or finished very quickly, no need to specify a group.
        if (namedBusiness != null) {
            List<String> orderedNames = new ArrayList<>(namedBusiness);
            orderedNames.sort(String.CASE_INSENSITIVE_ORDER);
            for (String named : orderedNames) {
                ch = injector.getInstance(Key.get(ChannelHandler.class, Names.named(named)));
                if (ch != null) {
                    channelPipeline.addLast("Biz_" + named, ch);
                }
            }
        }
        channelPipeline.addLast("Biz_jExpress", defaultHttpRequestHandler);
    }

}
