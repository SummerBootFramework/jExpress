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
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.security.ssl.SslUtil;

import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;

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
        if (nettySslContext != null) {
            initSSL_OpenSSL(socketChannel, channelPipeline);
        }
        initChannelPipeline(channelPipeline, nioCfg);
    }


    protected void initSSL_OpenSSL(SocketChannel socketChannel, ChannelPipeline pipeline) {
        SslHandler sslHandler = nettySslContext.newHandler(socketChannel.alloc());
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

    /*@Deprecated
    protected void initSSL_JDK(ChannelPipeline pipeline) {
        if (ctx.jdkSslContext == null) {
            return;
        }
        // create SSL engine
        SSLEngine engine = ctx.jdkSslContext.createSSLEngine();
        engine.setUseClientMode(false);
        engine.setNeedClientAuth(ctx.verifyClient);
        engine.setWantClientAuth(ctx.verifyClient);
        // specify protocols
        String[] protocols = ctx.getNioCfg().getSslProtocols();
        if (protocols != null && protocols.length > 0) {
            engine.setEnabledProtocols(protocols);
        }
        // specify cipher suites
        String[] cipherSuites = ctx.getNioCfg().getSslCipherSuites();
        if (cipherSuites != null && cipherSuites.length > 0) {
            engine.setEnabledCipherSuites(cipherSuites);
        }
        // Add SSL handler first to encrypt and decrypt everything.
        SslHandler sslHandler = new SslHandler(engine);
        long sslHandshakeTimeoutSeconds = ctx.getNioCfg().getSslHandshakeTimeoutSeconds();
        if (sslHandshakeTimeoutSeconds > 0) {
            sslHandler.setHandshakeTimeout(sslHandshakeTimeoutSeconds, TimeUnit.SECONDS);
        }
        // log
        if (log.isTraceEnabled()) {
            for (String s : engine.getEnabledProtocols()) {
                log.trace("\tProtocol = " + s);
            }
            for (String s : engine.getEnabledCipherSuites()) {
                log.trace("\tCipher = " + s);
            }
        }
        pipeline.addLast("ssl", sslHandler);
    }*/
}
