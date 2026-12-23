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
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.websocketx.extensions.compression.WebSocketServerCompressionHandler;
import io.netty.handler.logging.ByteBufFormat;
import io.netty.handler.logging.LogLevel;
import io.netty.handler.logging.LoggingHandler;
import io.netty.handler.stream.ChunkedWriteHandler;
import io.netty.util.concurrent.EventExecutorGroup;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.api.web.BootHttpFileUploadHandler;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.infra.netty.handler.BootHttpFileUploadRejector;
import org.summerboot.jexpress.infra.netty.handler.ExecutorBackpressureHandler;
import org.summerboot.jexpress.infra.netty.handler.HeartbeatRecIdleStateHandler;
import org.summerboot.jexpress.infra.netty.handler.HeartbeatSentIdleStateHandler;
import org.summerboot.jexpress.infra.netty.handler.HttpIdleStateHandler;
import org.summerboot.jexpress.infra.netty.handler.HttpPipeliningHandler;
import org.summerboot.jexpress.infra.netty.handler.HttpRequestReadTimeoutHandler;
import org.summerboot.jexpress.infra.netty.handler.InOrderHttpObjectAggregator;
import org.summerboot.jexpress.infra.netty.handler.PipelinedUploadGuard;
import org.summerboot.jexpress.infra.netty.handler.ResponseWriteTimeoutHandler;
import org.summerboot.jexpress.infra.websocket.handler.WebSocketAuthHandlerOtt;

import java.io.IOException;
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

    // REF284-R3Minor3: the events of a connection and the sizes of what it reads and writes (READ: 512B), not the bytes. It is behind the TLS handler: its hex dump was the requests and the responses as they are,
    // with the Authorization header, the cookies, the tokens of the URLs and the passwords, out of the reach of the masking of the report (audit round 1, m-3)
    protected final ChannelHandler defaultLoggingHandler = new LoggingHandler(LogLevel.DEBUG, ByteBufFormat.SIMPLE);

    @Override
    public void onServerStart(NioConfig nioCfg) {
        super.onServerStart(nioCfg);
        if (namedFileUpload != null && !namedFileUpload.isEmpty()) { // REF284-M8
            try {
                BootHttpFileUploadHandler.initTempDirectory(nioCfg.getTempUploadDir());
            } catch (IOException | RuntimeException ex) {
                throw new IllegalStateException("The folder of the temp files of the uploads (nio.server.webserver.tempupload=" + nioCfg.getTempUploadDir() + ") can not be used: " + ex, ex);
            }
        }
    }

    @Override
    protected void initChannelPipeline(ChannelPipeline channelPipeline, NioConfig nioCfg) {
        ChannelHandler ch;

        // REF284-C3: a client that does not read what the server writes, or reads it too slowly (slow read), is closed. It is the first handler (behind the SSL handler, when there is one), in front of the HTTP codec and
        // of the WebSocket frame encoder: it has to see the bytes that go to the socket, to know how much of a response the client has taken while it is being written
        if (nioCfg.getResponseWriteTimeoutSeconds() > 0) {
            channelPipeline.addLast(ResponseWriteTimeoutHandler.NAME, new ResponseWriteTimeoutHandler(nioCfg.getResponseWriteTimeoutSeconds(), nioCfg.getResponseWriteMinBytesPerSecond()));
        }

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
        // 2.1 REF284-C3: the handler that closes a client that reads too slowly is the first handler of the pipeline (see the beginning)
        // 2.2 REF284-M3: the upload handlers (3, before the aggregator) answer on their own: the responses of the other requests are in order (4.1), an upload behind a request that is not answered yet is not accepted
        if (namedFileUpload != null && !namedFileUpload.isEmpty()) {
            channelPipeline.addLast(PipelinedUploadGuard.NAME, new PipelinedUploadGuard());
        }
        channelPipeline.addLast("http-chunked", new ChunkedWriteHandler());// to support large file transfer
        //channelPipeline.addLast(new HttpContentCompressor());

        // 3*. File upload: after codec, chunked and before aggregator
        // REF284-M1: the upload handlers and the business handlers of the application run on the handler executor, not on the event loop (the disk, the authentication, onFileUploaded of the application)
        final boolean hasHandlersOfTheApplication = (namedFileUpload != null && !namedFileUpload.isEmpty()) || (namedBusiness != null && !namedBusiness.isEmpty());
        final EventExecutorGroup handlerExecutor = hasHandlersOfTheApplication ? handlerExecutor(nioCfg) : null;
        if (namedFileUpload != null && !namedFileUpload.isEmpty()) {
            boolean first = true;
            for (String named : namedFileUpload) {
                ch = injector.getInstance(Key.get(ChannelHandler.class, Names.named(named)));
                final String handlerName = "file-upload-" + named;
                if (handlerExecutor != null && first) {
                    channelPipeline.addLast(ExecutorBackpressureHandler.NAME, new ExecutorBackpressureHandler(handlerName)); // the chunks of an upload do not pile up on the executor
                }
                first = false;
                channelPipeline.addLast(handlerExecutor, handlerName, ch);// to support file upload, must before HttpObjectAggregator
            }
        } else {
            channelPipeline.addLast("file-upload-reject", DefaultFileUploadRejector);
        }

        // 4. HTTP base: aggregator
        // REF284-Minor3: the answer to a request that is over the limit is written by the handler that answers, in its order (see InOrderHttpObjectAggregator), not by the aggregator in front of the pipelining handler
        channelPipeline.addLast("http-aggregator", new InOrderHttpObjectAggregator(nioCfg.getHttpObjectAggregatorMaxContentLength()));// to merge multple messages into single request or response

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

        // 7*. The Business Logic Handlers of the application (@Service type=Business), then the one of the framework.
        // REF284-M1: the comment said that these handlers run in a different thread than an I/O thread, but they were added without an executor group, so they ran on the event loop: a call to a database
        // there stopped every connection of the event loop. They run on the handler executor now (nio.server.HandlerExecutor.Size, 0 = the event loop). The handler of the framework (Biz_jExpress) stays on the event
        // loop, it hands every request over to the business executor of NioConfig.
        if (namedBusiness != null) {
            List<String> orderedNames = new ArrayList<>(namedBusiness);
            orderedNames.sort(String.CASE_INSENSITIVE_ORDER);
            for (String named : orderedNames) {
                ch = injector.getInstance(Key.get(ChannelHandler.class, Names.named(named)));
                if (ch != null) {
                    channelPipeline.addLast(handlerExecutor, "Biz_" + named, ch);
                }
            }
        }
        channelPipeline.addLast("Biz_jExpress", defaultHttpRequestHandler);
    }

}
