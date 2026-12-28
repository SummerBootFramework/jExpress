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

import com.google.inject.Binding;
import com.google.inject.ConfigurationException;
import com.google.inject.Injector;
import com.google.inject.Key;
import com.google.inject.Scopes;
import com.google.inject.name.Names;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.SslProvider;
import io.netty.util.concurrent.DefaultEventExecutorGroup;
import io.netty.util.concurrent.EventExecutorGroup;
import io.netty.util.concurrent.GlobalEventExecutor;
import io.netty.util.concurrent.ImmediateExecutor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.annotation.Service;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.config.BootConfig;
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
import java.util.concurrent.ThreadFactory;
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

    private volatile DefaultEventExecutorGroup handlerExecutor;

    /**
     * REF284-R3Minor9: the server was shut down ({@link #shutdown()}), until it starts again ({@link #initSSL})
     */
    private volatile boolean closed;

    /**
     * REF284-M5: the connections of the server that are open, to drain them when the server shuts down (a closed connection leaves the group by itself)
     */
    protected final ChannelGroup connections = new DefaultChannelGroup("jexpress-connections", GlobalEventExecutor.INSTANCE);

    public NioChannelInitializer() {
    }

    /**
     * REF284-M5: the connections of the server that are open
     */
    public ChannelGroup connections() {
        return connections;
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
        this.closed = false; // REF284-R3Minor9: a server starts with it (it can be used again after a shutdown)
    }

    /**
     * REF284-M8: called by the server when it starts, before it listens: what has to stop the startup when it is not right (the folder of the uploads) is checked here. It used to be checked by the static
     * initializer of a handler, when the first connection was accepted, and then every connection failed. REF284-Minor7: the handlers of the application are checked too ({@link #checkSharable()}).
     *
     * @throws IllegalStateException the server must not start
     */
    public void onServerStart(NioConfig nioCfg) {
        checkSharable();
    }

    /**
     * REF284-Minor7: a handler of the application ({@code @Service(binding = ChannelHandler.class)}) that is a Guice singleton is the same instance for every connection, and Netty adds a handler that is not
     * {@code @ChannelHandler.Sharable} to one pipeline only: the first connection was served, every other one failed in {@code initChannel} with a {@code ChannelPipelineException} ("... is not a @Sharable handler,
     * so can't be added or removed multiple times") that is about Netty and says nothing of what to change, and nothing was checked at the startup. It is checked here, once, before the server listens.
     * <p>
     * Only a handler that is a singleton is looked at, by its binding: a handler that is made for every connection is not created here (the constructor is the code of the application), it is always fine. A singleton is
     * created (it would be at the first connection).
     *
     * @throws IllegalStateException a handler is a singleton and is not sharable
     */
    protected void checkSharable() {
        if (injector == null || channelHandlerNames == null) {
            return;
        }
        for (Map.Entry<Service.ChannelHandlerType, Set<String>> entry : channelHandlerNames.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            for (String named : entry.getValue()) {
                final Key<ChannelHandler> key = Key.get(ChannelHandler.class, Names.named(named));
                final Binding<ChannelHandler> binding;
                try {
                    binding = injector.getBinding(key);
                } catch (ConfigurationException ex) {
                    continue; // not bound: it fails when a connection asks for it, as it did
                }
                if (!Scopes.isSingleton(binding)) {
                    continue;
                }
                ChannelHandler handler = injector.getInstance(key);
                if (handler instanceof ChannelHandlerAdapter adapter && !adapter.isSharable()) {
                    throw new IllegalStateException("The handler \"" + named + "\" (" + handler.getClass().getName() + ", @Service type=" + entry.getKey() + ") is a singleton but is not @ChannelHandler.Sharable: "
                            + "the same instance is added to the pipeline of every connection and Netty refuses it from the second one, so only the first connection could be served. "
                            + "Make it @ChannelHandler.Sharable (and safe for the use by many connections at the same time), or remove @Singleton so that every connection gets its own instance");
                }
            }
        }
    }

    @Override
    public void initChannel(SocketChannel socketChannel) {
        if (closed) {
            // REF284-R3Minor9: a connection that was accepted before the server stopped listening, and that is initialized after it was shut down: it is closed, its pipeline would create the executors again (the
            // lazy getters below), and nobody would stop them
            socketChannel.close();
            return;
        }
        NioCounter.TotalChannel.increment();
        long tc = NioCounter.TotalChannel.sum();
        log.debug(() -> tc + "[" + this.hashCode() + "]" + socketChannel);

        ChannelPipeline channelPipeline = socketChannel.pipeline();
        connections.add(socketChannel); // REF284-M5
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
                    if (closed) {
                        return ImmediateExecutor.INSTANCE; // REF284-R3Minor9: a connection that was initialized while the server shut down, on its event loop: nothing is created that nobody stops
                    }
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
     * REF284-M1: the executor group of the handlers of the application (the file upload handlers, the business handlers): {@code nio.server.HandlerExecutor.Size} single-thread executors, virtual threads when the
     * business executor is. A connection is given one of them (for all its handlers that use the group, in order). It is created for the first connection that needs it.
     *
     * @return null when the size is 0: the handlers run on the event loop of the channel
     */
    protected EventExecutorGroup handlerExecutor(NioConfig cfg) {
        int size = cfg.getHandlerExecutorSize();
        if (size < 1) {
            return null;
        }
        DefaultEventExecutorGroup group = handlerExecutor;
        if (group == null) {
            synchronized (this) {
                group = handlerExecutor;
                if (group == null) {
                    if (closed) {
                        return null; // REF284-R3Minor9: the event loop, see sslTaskExecutor()
                    }
                    ThreadFactory threadFactory;
                    if (BootConfig.ThreadingMode.VirtualThread.equals(cfg.getTpeThreadingMode())) {
                        threadFactory = Thread.ofVirtual().name("Netty-HTTP.Handler-vt-", 0).factory();
                    } else {
                        final AtomicInteger counter = new AtomicInteger();
                        threadFactory = r -> {
                            Thread t = new Thread(r, "Netty-HTTP.Handler-pt-" + counter.incrementAndGet());
                            t.setDaemon(true);
                            return t;
                        };
                    }
                    group = new DefaultEventExecutorGroup(size, threadFactory);
                    handlerExecutor = group;
                }
            }
        }
        return group;
    }

    /**
     * REF284-M2: stops the threads of the TLS handshakes, called when the server is shut down (they are created again if the initializer is used for another server)
     */
    public void shutdown() {
        ThreadPoolExecutor executor;
        DefaultEventExecutorGroup handlers;
        synchronized (this) {
            closed = true; // REF284-R3Minor9: before the executors are taken away, under the lock of the getters
            executor = sslTaskExecutor;
            sslTaskExecutor = null;
            handlers = handlerExecutor; // REF284-M1
            handlerExecutor = null;
        }
        if (executor != null) {
            executor.shutdownNow();
        }
        if (handlers != null) {
            NettyShutdown.stop("handler executor", handlers); // what is queued is run first
        }
    }

    protected void initSSL_OpenSSL(SocketChannel socketChannel, ChannelPipeline pipeline) {
        SslHandler sslHandler = nettySslContext.newHandler(socketChannel.alloc(), sslTaskExecutor()); // REF284-M2
        // REF284-M2: ssl.HandshakeTimeoutSeconds was read and printed at the start, but never applied (the 10 seconds of Netty were in effect)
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
