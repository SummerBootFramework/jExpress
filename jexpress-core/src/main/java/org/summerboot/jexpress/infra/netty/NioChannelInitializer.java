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

import com.google.inject.Injector;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.SslProvider;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.annotation.Service;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.infra.netty.handler.ConnectionGuardHandler;
import org.summerboot.jexpress.security.ssl.SslUtil;

import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
abstract public class NioChannelInitializer extends ChannelInitializer<SocketChannel> {

    protected static final Logger log = LogManager.getLogger(NioChannelInitializer.class.getName());

    protected Injector injector;
    protected SslContext nettySslContext;
    protected NioConfig nioCfg;
    protected Map<Service.ChannelHandlerType, Set<String>> channelHandlerNames;

    // trade space for perofrmance
    protected Set<String> namedReadIdle;
    protected Set<String> namedWriteIdle;
    protected Set<String> namedFileUpload;
    protected Set<String> namedWebsocket;
    protected Set<String> namedPing;
    protected Set<String> namedBusiness;

    /**
     * REF284-M2: the first handler of every connection: the address filter and the limits of the connections, before the TLS handshake
     */
    protected final ConnectionGuardHandler connectionGuard = new ConnectionGuardHandler(() -> nioCfg == null ? NioConfig.cfg : nioCfg);

    private volatile ThreadPoolExecutor sslTaskExecutor;

    public NioChannelInitializer() {
    }

    public NioChannelInitializer init(Injector injector, Map<Service.ChannelHandlerType, Set<String>> channelHandlerNames) {
        this.injector = injector;
        this.channelHandlerNames = channelHandlerNames;
        // trade space for perofrmance
        namedReadIdle = channelHandlerNames.get(Service.ChannelHandlerType.ReadIdle);
        if (namedReadIdle != null && namedReadIdle.isEmpty()) {
            namedReadIdle = null;
        }

        namedWriteIdle = channelHandlerNames.get(Service.ChannelHandlerType.WriteIdle);
        if (namedWriteIdle != null && namedWriteIdle.isEmpty()) {
            namedWriteIdle = null;
        }

        namedFileUpload = channelHandlerNames.get(Service.ChannelHandlerType.FileUpload);
        if (namedFileUpload != null && namedFileUpload.isEmpty()) {
            namedFileUpload = null;
        }

        namedWebsocket = channelHandlerNames.get(Service.ChannelHandlerType.Websocket);
        if (namedWebsocket != null && namedWebsocket.isEmpty()) {
            namedWebsocket = null;
        }

        namedPing = channelHandlerNames.get(Service.ChannelHandlerType.Ping);
        if (namedPing != null && namedPing.isEmpty()) {
            namedPing = null;
        }

        namedBusiness = channelHandlerNames.get(Service.ChannelHandlerType.Business);
        if (namedBusiness != null && namedBusiness.isEmpty()) {
            namedBusiness = null;
        }

        return this;
    }

    public void initSSL(SslContext nettySslContext, NioConfig nioCfg) {
        this.nettySslContext = nettySslContext;
        this.nioCfg = nioCfg;
    }

    @Override
    public void initChannel(SocketChannel socketChannel) {
        NioCounter.TotalChannel.increment();
        long tc = NioCounter.TotalChannel.sum();
        log.debug(() -> tc + "[" + this.hashCode() + "]" + socketChannel);

        ChannelPipeline channelPipeline = socketChannel.pipeline();
        channelPipeline.addLast(ConnectionGuardHandler.NAME, connectionGuard); // REF284-M2: first, a connection that is not wanted is closed before the TLS handshake
        if (nettySslContext != null) {
            initSSL_OpenSSL(socketChannel, channelPipeline);
        }
        initChannelPipeline(channelPipeline, nioCfg);
    }

    /**
     * REF284-M2: the executor of the TLS handshake computations (the private key signature, the key exchange), not the event loop: SslHandler runs them on the thread that it is called on when it is given no
     * executor, so a flood of handshakes kept the event loops busy and stopped the connections that were already open. It is created for the first TLS connection, with the threads of the daemon kind.
     */
    protected Executor sslTaskExecutor() {
        ThreadPoolExecutor executor = sslTaskExecutor;
        if (executor == null) {
            synchronized (this) {
                executor = sslTaskExecutor;
                if (executor == null) {
                    int size = nioCfg.getSslHandshakeExecutorSize();
                    if (size < 1) {
                        size = Math.max(1, BootConstants.CPU_CORE / 2);
                    }
                    final AtomicInteger counter = new AtomicInteger();
                    executor = new ThreadPoolExecutor(size, size, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
                        Thread t = new Thread(r, "Netty-HTTP.TLS-" + counter.incrementAndGet());
                        t.setDaemon(true);
                        return t;
                    });
                    executor.allowCoreThreadTimeOut(true);
                    sslTaskExecutor = executor;
                }
            }
        }
        return executor;
    }

    /**
     * REF284-M2: stops the threads of the TLS handshakes, called when the server is shut down (they are created again if the initializer is used for another server)
     */
    public void shutdown() {
        ThreadPoolExecutor executor;
        synchronized (this) {
            executor = sslTaskExecutor;
            sslTaskExecutor = null;
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    protected void initSSL_OpenSSL(SocketChannel socketChannel, ChannelPipeline pipeline) {
        SslHandler sslHandler = nettySslContext.newHandler(socketChannel.alloc(), sslTaskExecutor()); // REF284-M2
        // REF284-M2: ssl.HandshakeTimeout.second was read and printed at the start, but never applied (the 10 seconds of Netty were in effect)
        sslHandler.setHandshakeTimeoutMillis(TimeUnit.SECONDS.toMillis(Math.max(0, nioCfg.getSslHandshakeTimeoutSeconds())));
        SSLEngine sslEngine = sslHandler.engine(); // REF283-5
        SSLParameters sslParameters = sslEngine.getSSLParameters(); // REF283-5
        boolean changed = false; // REF283-5
        if (nioCfg.isVerifyCertificateHost()) {
            // only available since Java 7
            sslParameters.setEndpointIdentificationAlgorithm("HTTPS");// default since Netty 4.2.0
            changed = true; // REF283-5
        }
        // REF283-5: the JDK provider applies ssl.Groups per engine, OPENSSL applies it in the SslContext (NioServer)
        String[] tlsGroups = nioCfg.getTlsGroups();
        if (nioCfg.getSslProvider() == SslProvider.JDK && tlsGroups != null && tlsGroups.length > 0 && !tlsGroups[0].isEmpty()) {
            try {
                sslParameters.setNamedGroups(tlsGroups);
                changed = true;
            } catch (RuntimeException ex) {
                log.warn("TLS key exchange groups " + Arrays.asList(tlsGroups) + " are rejected by the JDK, use its default groups: " + ex);
            }
        } // ~ REF283-5
        if (changed) { // REF283-5
            sslEngine.setSSLParameters(sslParameters);
        }
        // REF283-4: Add a handshake-complete listener that logs when a peer negotiates TLS 1.2 or lower.
        sslHandler.handshakeFuture().addListener(f -> {
            if (f.isSuccess()) {
                String provider = nioCfg.getSslProvider() + ""; // REF283-5
                SslUtil.logNegotiated("HTTP server", provider, sslHandler.engine().getSession(), socketChannel.remoteAddress()); // REF283-5
                String protocol = sslHandler.engine().getSession().getProtocol();
                if (!SslUtil.DEFAULT_PROTOCOL.equals(protocol)) {
                    log.info(() -> "Peer " + socketChannel.remoteAddress() + " negotiated " + protocol + ", no post-quantum hybrid key exchange (" + SslUtil.DEFAULT_PROTOCOL + " required)");
                }
            }
        });
        pipeline.addLast("ssl", sslHandler);
    }

    protected abstract void initChannelPipeline(ChannelPipeline pipeline, NioConfig nioCfg);
}
