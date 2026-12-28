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

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.IoHandlerFactory;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.ServerChannel;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.channel.epoll.Epoll;
import io.netty.channel.epoll.EpollChannelOption;
import io.netty.channel.epoll.EpollIoHandler;
import io.netty.channel.epoll.EpollServerSocketChannel;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.channel.kqueue.KQueue;
import io.netty.channel.kqueue.KQueueIoHandler;
import io.netty.channel.kqueue.KQueueServerSocketChannel;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.ssl.ClientAuth;
import io.netty.handler.ssl.OpenSslContextOption;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.SslProvider;
import io.netty.handler.ssl.SupportedCipherSuiteFilter;
import io.netty.util.concurrent.GlobalEventExecutor;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.lifecycle.app.IdleEventMonitor;
import org.summerboot.jexpress.boot.lifecycle.app.ShutdownCoordinator;
import org.summerboot.jexpress.infra.metrics.NioStatusListener;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.infra.netty.util.IoMultiplexer;
import org.summerboot.jexpress.integration.HealthMonitor;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.security.ssl.SslUtil;
import org.summerboot.jexpress.util.concurrent.ExecutorStatus;
import org.summerboot.jexpress.util.concurrent.NamedDefaultThreadFactory;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.TrustManagerFactory;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class NioServer {

    protected static final Logger log = LogManager.getLogger(NioServer.class.getName());

    protected EventLoopGroup bossGroup;// the pool to accept new connection requests
    protected EventLoopGroup workerGroup;// the pool to process IO logic
    //protected  EventExecutorGroup sharedNioExecutorGroup;// a thread pool to handle time-consuming business
    protected ScheduledExecutorService QPS_SERVICE;// = Executors.newSingleThreadScheduledExecutor();

    protected final NioChannelInitializer channelInitializer;
    protected final NioStatusListener nioListener;

    /**
     * REF284-M5: the channels that listen (one for every binding), closed first when the server shuts down. REF284-5: a group like the connections, it closes them together
     */
    protected final ChannelGroup serverChannels = new DefaultChannelGroup("jexpress-listeners", GlobalEventExecutor.INSTANCE);
    protected volatile NioConfig nioCfg;
    private final AtomicBoolean stopping = new AtomicBoolean();
    private volatile CountDownLatch stopped = new CountDownLatch(1);
    private volatile ShutdownCoordinator.Registration shutdownRegistration;

    /**
     * REF284-5: how often a server that drains looks at the connections that have a request in progress
     */
    private static final long DRAIN_POLL_MILLIS = 25;

    /**
     * REF284-5: the most time that the business executor gets to finish what a connection that was cut left running
     */
    private static final long BIZ_EXECUTOR_TERMINATION_SECONDS = 2;

    /**
     * REF284-5: the time that a second call of {@code shutdown} waits for the first one, on top of the delay and the timeout (what follows the drain: the connections, the executors and the event loops are stopped)
     */
    private static final long SECOND_CALL_EXTRA_WAIT_MILLIS = 30_000;

    /**
     * REF284-M5, REF284-R3M1: what the DRAIN phase of the shutdown of the process runs to stop this server, null when it has none (the server is not bound, or it was stopped)
     */
    ShutdownCoordinator.Registration shutdownRegistration() {
        return shutdownRegistration;
    }

    public static final String IDLE_EVENT_MONITOR_ID = "HTTPServer";
    public static final IdleEventMonitor IDLE_EVENT_MONITOR = new IdleEventMonitor(IDLE_EVENT_MONITOR_ID) {
        @Override
        public long getIdleIntervalMillis() {
            return TimeUnit.SECONDS.toMillis(NioConfig.cfg.getIdleThresholdSeconds());
        }
    };

    public NioServer(NioChannelInitializer channelInitializer, NioStatusListener nioListener) {
        this.channelInitializer = channelInitializer;
        this.nioListener = nioListener;
    }

    /**
     * @param nioCfg
     * @throws InterruptedException
     * @throws SSLException
     */
    public void bind(NioConfig nioCfg, StringBuilder memo) throws InterruptedException, SSLException {
        List<InetSocketAddress> bindingAddresses = nioCfg.getBindingAddresses();
        if (bindingAddresses == null || bindingAddresses.isEmpty()) {
            log.info("Skip HTTP server due to no bindingAddresses in config file: " + nioCfg.getCfgFile());
            return;
        }
//        if (nioCfg.getRequestHandler() == null) {
//            log.warn("Skip HTTP server due to no RequestHandler in config file: " + nioCfg.getCfgFile());
//            return;
//        }

        IoMultiplexer multiplexer = nioCfg.getMultiplexer();
        this.nioCfg = nioCfg; // REF284-M5
        stopping.set(false);
        stopped = new CountDownLatch(1);
        HealthMonitor.setShuttingDown(false);
        log.info("starting... Epoll=" + Epoll.isAvailable() + ", KQueue=" + KQueue.isAvailable() + ", multiplexer=" + multiplexer);
//        System.setProperty("io.netty.recycler.maxCapacity", "0");
//        System.setProperty("io.netty.allocator.tinyCacheSize", "0");
//        System.setProperty("io.netty.allocator.smallCacheSize", "0");
//        System.setProperty("io.netty.allocator.normalCacheSize", "0");

        // Configure SSL.
        SSLContext jdkSslContext = null;
        SslContext nettySslContext = null;
        KeyManagerFactory kmf = nioCfg.getKmf();
        TrustManagerFactory tmf = nioCfg.getTmf();
        boolean isTLSEnabled = nioCfg.isTLSEnabled();
        ClientAuth clientAuth = isTLSEnabled && tmf != null ? ClientAuth.REQUIRE : ClientAuth.NONE;
        if (isTLSEnabled) {
            if (kmf == null) {
                throw new IllegalStateException("NioConfig with TLS is enabled by assigning TLS protocols, but " + NioConfig.KEY_kmf_key + " for TLS/SSL configuration is not properly configured");
            }
            List<String> ciphers;
            String[] cipherSuites = nioCfg.getTlsCipherSuites();
            if (cipherSuites != null && cipherSuites.length > 0) {
                ciphers = Arrays.asList(cipherSuites);
            } else {
                ciphers = Arrays.asList(SecurityUtil.CIPHER_SUITES); // REF283-11, REF283-3.P0: forward-secret AEAD only, instead of Netty's Http2SecurityUtil.CIPHERS
            }
            SslProvider sp = SslUtil.checkProvider(nioCfg.getSslProvider()); // REF283-5
//            if (sp == null) {
//                jdkSslContext = SSLContext.getInstance(instance.getSslProtocols()[0]);
//                jdkSslContext.init(kmf.getKeyManagers(), tmf == null ? SslUtil.TRUST_ALL_CERTIFICATES : tmf.getTrustManagers(), SecureRandom.getInstanceStrong());
//            } else {
            String[] tlsProtocols = nioCfg.getTlsProtocols();
            /* REF283-3.P1
            nettySslContext = SslContextBuilder.forServer(kmf)
                    .trustManager(tmf)
                    .clientAuth(clientAuth)
                    .sslProvider(sp)
                    .sessionTimeout(0)
                    .protocols(tlsProtocols)
                    .ciphers(ciphers, SupportedCipherSuiteFilter.INSTANCE)
                    .build();
//            }*/
            // REF283-3.P1
            SslContextBuilder sslBuilder = SslContextBuilder.forServer(kmf)
                    .trustManager(tmf)
                    .clientAuth(clientAuth)
                    .sslProvider(sp)
                    .sessionTimeout(Math.max(0, nioCfg.getTlsSessionTimeoutSeconds())) // REF283-3.P0
                    .protocols(tlsProtocols)
                    .ciphers(ciphers, SupportedCipherSuiteFilter.INSTANCE);
            String[] tlsGroups = nioCfg.getTlsGroups();
            if (tlsGroups != null && tlsGroups.length > 0) {
                if (sp == SslProvider.OPENSSL || sp == SslProvider.OPENSSL_REFCNT) {
                    try {
                        nettySslContext = sslBuilder.option(OpenSslContextOption.GROUPS, tlsGroups).build();
                        log.info("TLS key exchange groups: " + Arrays.asList(tlsGroups));
                    } catch (Exception ex) {
                        log.warn("TLS key exchange groups " + Arrays.asList(tlsGroups) + " are not supported by the SSL library, fall back to its default groups: " + ex);
                        sslBuilder.option(OpenSslContextOption.GROUPS, null);
                    }
                } else {
                    log.info("TLS key exchange groups (applied per connection by the JDK engine): " + Arrays.asList(tlsGroups)); // REF283-5
                    SslUtil.logEffectiveGroups("HTTP server", sp, tlsGroups); // REF283-6
                }
            }
            if (nettySslContext == null) {
                nettySslContext = sslBuilder.build();
            }
            log.info(StringUtils.join("[" + sp + "] " + Arrays.asList(tlsProtocols)) + " (" + nioCfg.getSslHandshakeTimeoutSeconds() + "s): " + ciphers);
        }

        // Configure the server.
        //boss and worker groups
        channelInitializer.onServerStart(nioCfg); // REF284-M8: what stops the startup is checked before any thread is started

        int bossSize = Math.max(0, nioCfg.getNioEventLoopGroupAcceptorSize());
        int workerSize = Math.max(0, nioCfg.getNioEventLoopGroupWorkerSize());

        Class<? extends ServerChannel> serverChannelClass;
        // REF284-4: the acceptor and the worker threads are always platform threads. An event loop waits in a native select/epoll_wait call, which pins the carrier thread of a virtual thread, and the 2N+1 loops
        // are more than the carriers there are (they would also take the carriers away from the virtual threads of the requests). The options to run them on virtual threads are removed
        ThreadFactory threadFactoryBoss = NamedDefaultThreadFactory.build("Netty-HTTP.Boss", false);
        ThreadFactory threadFactoryWorker = NamedDefaultThreadFactory.build("Netty-HTTP.Worker", false);

        multiplexer = selectMultiplexer(multiplexer, Epoll.isAvailable(), KQueue.isAvailable()); // REF284-M4
        bossGroup = new MultiThreadIoEventLoopGroup(bossSize, threadFactoryBoss, newIoHandlerFactory(multiplexer));
        workerGroup = new MultiThreadIoEventLoopGroup(workerSize, threadFactoryWorker, newIoHandlerFactory(multiplexer));
        serverChannelClass = serverChannelClass(multiplexer);
        ServerBootstrap boot = new ServerBootstrap();
        if (useSoReusePort(multiplexer, nioCfg.isSoReusePort())) {
            boot.option(EpollChannelOption.SO_REUSEPORT, true); // REF284-minor5: opt-in, it used to be always on
        } else if (nioCfg.isSoReusePort()) {
            log.warn("nio.server.socket.SO_REUSEPORT=true is ignored: the transport is {}, only epoll has it", multiplexer);
        }
        boot.option(ChannelOption.SO_BACKLOG, nioCfg.getSoBacklog())
                .option(ChannelOption.SO_REUSEADDR, nioCfg.isSoReuseAddr())
                .option(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childOption(ChannelOption.SO_REUSEADDR, nioCfg.isSoReuseAddr())
                .childOption(ChannelOption.SO_KEEPALIVE, nioCfg.isSoKeepAlive())
                .childOption(ChannelOption.TCP_NODELAY, nioCfg.isSoTcpNodelay())
                .childOption(ChannelOption.SO_LINGER, nioCfg.getSoLinger())
                // REF284-minor2: no CONNECT_TIMEOUT_MILLIS here, it is the time of the connect() of a client channel: a connection that the server accepted is connected already
                .childOption(ChannelOption.SO_RCVBUF, nioCfg.getSoRcvBuf())
                .childOption(ChannelOption.SO_SNDBUF, nioCfg.getSoSndBuf())
                //.childOption(ChannelOption.SINGLE_EVENTEXECUTOR_PER_GROUP, false)
                .childOption(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT);// need to call ReferenceCountUtil.release(msg) after use. 使用内存池之后，内存的申请和释放必须成对出现，即retain()和release()要成对出现，否则会导致内存泄露。 值得注意的是，如果使用内存池，完成ByteBuf的解码工作之后必须显式的调用ReferenceCountUtil.release(msg)对接收缓冲区ByteBuf进行内存释放，否则它会被认为仍然在使用中，这样会导致内存泄露。

        channelInitializer.initSSL(nettySslContext, nioCfg);
        WriteBufferWaterMark writeBufferWaterMark = writeBufferWaterMark(nioCfg); // REF284-C3
        if (writeBufferWaterMark != null) {
            boot.childOption(ChannelOption.WRITE_BUFFER_WATER_MARK, writeBufferWaterMark);
        }
        boot.group(bossGroup, workerGroup)
                .channel(serverChannelClass)
                //.handler(new LoggingHandler(LogLevel.INFO))
                .childHandler(channelInitializer);

        String appInfo = BootConstants.VERSION + " " + BootConstants.PID;
        Set<String> loadBalancingPingEndpoints = BackOffice.agent.getLoadBalancingPingEndpoints();
        if (loadBalancingPingEndpoints.isEmpty()) {
            loadBalancingPingEndpoints.add("");
        }
        //for (String bindAddr : bindingAddresses.keySet()) {
        for (InetSocketAddress addr : bindingAddresses) {
            // info
            String sslMode;
            String protocol;
            if (jdkSslContext == null && nettySslContext == null) {
                sslMode = "non-ssl";
                protocol = "http://";
            } else {
                sslMode = "Client Auth: " + clientAuth;
                protocol = "https://";
            }
            String listenerInfo = "[multiplexer=" + multiplexer + "] " + sslMode;
            String bindAddr = addr.getAddress().getHostAddress();
            int listeningPort = addr.getPort();
// bind
            ChannelFuture f = boot.bind(bindAddr, listeningPort).sync();
            serverChannels.add(f.channel()); // REF284-M5
            f.channel().closeFuture().addListener((ChannelFutureListener) (ChannelFuture f1) -> {
                //shutdown();
                System.out.println("Server " + appInfo + " (" + listenerInfo + ") is stopped");
            });

            for (String loadBalancingPingEndpoint : loadBalancingPingEndpoints) {
                String info = "Netty HTTP server [" + appInfo + "] (" + listenerInfo + ") is listening on " + protocol + bindAddr + ":" + listeningPort + (loadBalancingPingEndpoint == null ? "" : loadBalancingPingEndpoint);
                memo.append(BootConstants.BR).append(info);
                log.info(() -> info);
            }

            if (nioListener != null) {
                nioListener.onNIOBindNewPort(appInfo, listenerInfo, protocol, bindAddr, listeningPort, loadBalancingPingEndpoints);
            }
        }

        // REF284-M5: nothing stopped the HTTP server when the JVM was asked to stop (the only hooks shut down the business executor, the logs, the health monitor ... each on its own, the connections were reset)
        // REF284-R3M1: the DRAIN phase of the shutdown of the process stops it, after the delay (shutdown.DelaySeconds), at the same time as the other servers, and before what the requests use is released (the
        // configurations, the clients); it was a hook of its own, that ran at the same time as the hooks that released them
        nioCfg.setBizExecutorOwnedByServer(true); // the server shuts it down when the requests are answered, the configuration does not
        shutdownRegistration = ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.DRAIN, "NioServer@" + Integer.toHexString(System.identityHashCode(this)),
                timeLeftMillis -> shutdown(0, timeLeftMillis, true));
        //final long[] lastBizHit = {0, 0};
        final AtomicReference<Long> lastBizHitRef = new AtomicReference<>();
        lastBizHitRef.set(-1L);
        if (nioListener != null || log.isDebugEnabled()) {
            final AtomicLong lastChecksum = new AtomicLong(0);
            int interval = 1;
            // REF284-4: the timer of the report is a platform thread of the daemon kind: a scheduled executor with one thread gets nothing from a virtual thread
            QPS_SERVICE = Executors.newSingleThreadScheduledExecutor(NamedDefaultThreadFactory.buildDaemon("NIO.QPS_SERVICE"));
            QPS_SERVICE.scheduleAtFixedRate(() -> {
                long hps = NioCounter.HitPerSec.sumThenReset();
                long tps = NioCounter.SentPerSec.sumThenReset();
                if (nioListener == null && !log.isDebugEnabled()) {
                    return;
                }
                long bizHit = NioCounter.COUNTER_BIZ_HIT.get();
                //if (lastBizHit[0] == bizHit && !servicePaused) {
//                if (lastBizHitRef.get() == bizHit && !HealthMonitor.isServicePaused()) {
//                    return;
//                }
                //lastBizHit[0] = bizHit;
                lastBizHitRef.set(bizHit);
                ExecutorStatus biz = ExecutorStatus.of(nioCfg.getBizExecutor()); // REF284-4: a thread pool, or a virtual thread executor
                long active = biz.active();
                long queue = biz.queue();
                long activeChannel = NioCounter.ActiveChannel.sum();
                //if (hps > 0 || tps > 0 || active > 0 || queue > 0 || activeChannel > 0) {
                long totalChannel = NioCounter.TotalChannel.sum();
                long pool = biz.pool();
                long core = biz.core();
                long max = biz.max();
                long largest = biz.largest();
                long task = biz.task();
                long completed = biz.completed();
                long pingHit = NioCounter.COUNTER_PING_HIT.get();
                long totalHit = bizHit + pingHit;
                long checksum = hps + tps + bizHit + task + completed + queue + active + core + max + largest;
                if (log.isTraceEnabled()) {
                    checksum += pool;
                }
                if (lastChecksum.get() != checksum) {
                    lastChecksum.set(checksum);
                    log.debug(() -> "hps=" + hps + ", tps=" + tps + ", activeChannel=" + activeChannel + ", totalChannel=" + totalChannel + ", totalHit=" + totalHit + " (ping" + pingHit + " + biz" + bizHit + "), task=" + task + ", completed=" + completed + ", queue=" + queue + ", active=" + active + ", pool=" + pool + ", core=" + core + ", max=" + max + ", largest=" + largest);
                    if (nioListener != null) {
                        nioListener.onNIOAccessReportUpdate(appInfo, hps, tps, totalHit, pingHit, bizHit, totalChannel, activeChannel, task, completed, queue, active, pool, core, max, largest);
                        //listener.onUpdate(data);//bad performance
                    }
                }
            }, 0, interval, TimeUnit.SECONDS);
        }
    }

    /**
     * REF284-M4: the transport of the server: the configured one when the host has it, AVAILABLE = epoll on Linux, kqueue on macOS and BSD, otherwise the JDK selector
     */
    protected static IoMultiplexer selectMultiplexer(IoMultiplexer configured, boolean epollAvailable, boolean kqueueAvailable) {
        boolean any = IoMultiplexer.AVAILABLE.equals(configured);
        if (epollAvailable && (any || IoMultiplexer.EPOLL.equals(configured))) {
            return IoMultiplexer.EPOLL;
        }
        if (kqueueAvailable && (any || IoMultiplexer.KQUEUE.equals(configured))) {
            return IoMultiplexer.KQUEUE;
        }
        return IoMultiplexer.JDK;
    }

    /**
     * REF284-M4: the kqueue branch used EpollIoHandler.newFactory(), it fails on macOS and BSD (the only hosts that have kqueue): UnsatisfiedLinkError at startup
     */
    protected static IoHandlerFactory newIoHandlerFactory(IoMultiplexer multiplexer) {
        return switch (multiplexer) {
            case EPOLL -> EpollIoHandler.newFactory();
            case KQUEUE -> KQueueIoHandler.newFactory();
            default -> NioIoHandler.newFactory();
        };
    }

    protected static Class<? extends ServerChannel> serverChannelClass(IoMultiplexer multiplexer) {
        return switch (multiplexer) {
            case EPOLL -> EpollServerSocketChannel.class;
            case KQUEUE -> KQueueServerSocketChannel.class;
            default -> NioServerSocketChannel.class;
        };
    }

    /**
     * REF284-minor5: SO_REUSEPORT is an option of the epoll transport, and of the operator ({@code nio.server.socket.SO_REUSEPORT}, default false). It was always on for epoll: on Linux a second instance that was started
     * on the same address and port did not stop with an address in use error, it listened too and took its share of the connections, so that the old version and the new one served the clients together without a word,
     * and so could any other process of the same user.
     */
    protected static boolean useSoReusePort(IoMultiplexer multiplexer, boolean configured) {
        return configured && IoMultiplexer.EPOLL.equals(multiplexer);
    }

    /**
     * REF284-C3: the water marks of the connections: Channel.isWritable() is false while a connection has more than the high one still to write, and true again below the low one. Without them Netty
     * uses 32 KB / 64 KB, and nothing in the server looked at isWritable(). null = the values are not set (0 or less, or low above high): Netty keeps its own.
     */
    protected static WriteBufferWaterMark writeBufferWaterMark(NioConfig nioCfg) {
        int low = nioCfg.getSoWriteBufferLowWaterMark();
        int high = nioCfg.getSoWriteBufferHighWaterMark();
        return low > 0 && high >= low ? new WriteBufferWaterMark(low, high) : null;
    }

    /**
     * REF284-M5: stops the server gracefully, with the times of boot.conf ({@code shutdown.DelaySeconds}, {@code shutdown.TimeoutSeconds}, REF284-R3M1: they were {@code nio.server.Shutdown.*}). It is what an
     * application calls to stop this server; the shutdown of the process stops it in its DRAIN phase. It waits for the requests that are in progress, at most the timeout. A second call (the shutdown of the process,
     * while the application is shutting the server down) waits for the first one.
     */
    public void shutdown() {
        shutdown(TimeUnit.SECONDS.toMillis(BackOffice.agent.getShutdownDelaySeconds()), TimeUnit.SECONDS.toMillis(BackOffice.agent.getShutdownTimeoutSeconds()));
    }

    /**
     * REF284-M5: the application stops this server, see {@link #shutdown(long, long, boolean)}: the business executor is kept (an application that stops the server and starts it again needs it)
     */
    public void shutdown(long delayMillis, long timeoutMillis) {
        shutdown(delayMillis, timeoutMillis, false);
    }

    /**
     * REF284-M5: the HTTP server did not stop gracefully: the only thing that happened when the JVM was asked to stop was that the hooks of the other components (the business executor, the health monitor, the logs ...)
     * ran together, with nothing that waited for the requests in progress, so a rolling deployment reset them.
     * <ol>
     * <li>The server is shutting down: the ping answers 503 (a load balancer takes the instance out), and the responses end their connections ({@code Connection: close}).</li>
     * <li>It serves for {@code delayMillis} more, so that the load balancer has time to notice (0 when the shutdown of the process stops it: it waited already, once for all the servers).</li>
     * <li>It stops listening.</li>
     * <li>The connections that have no request in progress are closed, and the others when their request is answered (a WebSocket is told 1001), for at most {@code timeoutMillis}.
     * 0: nothing is waited for.</li>
     * <li>The connections that are still open are closed, then the TLS threads, the handler executor and the event loops are stopped. When the process is shutting down the business executor is shut down too, after the
     * requests that are in progress are done (an application that stops the server and starts it again keeps it: it is shut down with the process).</li>
     * </ol>
     *
     * @param processExiting REF284-R3M1: true when the shutdown of the process stops it (it was "the current thread is the shutdown hook of the server"): the business executor is shut down, and the server stays
     *                       "shutting down" (the other servers may still be draining, their ping must not answer again)
     */
    protected void shutdown(long delayMillis, long timeoutMillis, boolean processExiting) {
        final CountDownLatch done = stopped;
        if (!stopping.compareAndSet(false, true)) { // the shutdown of the process and the application at the same time: the second waits for the first
            try {
                done.await(Math.max(0, timeoutMillis + delayMillis) + SECOND_CALL_EXTRA_WAIT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        final String tn = Thread.currentThread().getName();
        final NioConfig cfg = config();
        try {
            final ShutdownCoordinator.Registration registration = shutdownRegistration;
            shutdownRegistration = null;
            if (registration != null && !processExiting) {
                registration.unregister(); // the application stopped the server, the shutdown of the process has nothing left to do here
            }
            final boolean jvmIsExiting = processExiting;
            final boolean listening = !serverChannels.isEmpty();
            if (listening) {
                HealthMonitor.setShuttingDown(true);
                System.out.println(tn + ": shutdown HTTP server: ping answers 503, delay=" + delayMillis + "ms, timeout=" + timeoutMillis + "ms");
                sleepQuietly(delayMillis);
                NettyShutdown.close(serverChannels); // stops listening
                serverChannels.clear();
                drain(timeoutMillis);
            }
            NettyShutdown.close(connections());

            // the requests are answered, or were cut: nothing is going to ask for the executors any more
            cfg.setBizExecutorOwnedByServer(false);
            if (jvmIsExiting) { // an application that stops the server and starts it again needs the business executor, it is shut down with the process
                ExecutorService bizExecutor = cfg.getBizExecutor();
                cfg.shutdownBizExecutor();
                if (bizExecutor != null && timeoutMillis > 0) {
                    try {
                        bizExecutor.awaitTermination(BIZ_EXECUTOR_TERMINATION_SECONDS, TimeUnit.SECONDS); // what a connection that was cut left running
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
            if (channelInitializer != null) {
                channelInitializer.shutdown(); // REF284-M2, REF284-M1
            }
            NettyShutdown.await(NettyShutdown.GROUP_AWAIT_SECONDS, TimeUnit.SECONDS, // stopped together, waited for together
                    NettyShutdown.stop("bossGroup", bossGroup), NettyShutdown.stop("workerGroup", workerGroup));

//        EventExecutorGroup childExecutor = instance.getNioSharedChildExecutor();
//        if (childExecutor != null) {
//            childExecutor.shutdownGracefully();
//        }
            if (QPS_SERVICE != null && !QPS_SERVICE.isShutdown()) {
                System.out.println(tn + ": shutdown QPS_SERVICE");
                QPS_SERVICE.shutdownNow();
            }
        } finally {
            if (!processExiting) {
                HealthMonitor.setShuttingDown(false); // the application stopped this server: its ping answers again when it is started again
            } // REF284-R3M1: the process is shutting down, the other servers may still drain: their ping keeps answering 503 / UNAVAILABLE (it was cleared here, while the gRPC server drained)
            done.countDown();
        }
    }

    private static void sleepQuietly(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private NioConfig config() {
        return nioCfg != null ? nioCfg : NioConfig.cfg;
    }

    /**
     * @return the connections that are open, null when the server has no channel initializer
     */
    private ChannelGroup connections() {
        return channelInitializer == null ? null : channelInitializer.connections();
    }

    /**
     * waits until the connections that are open are closed, or the time is over: every connection that has no request in progress is closed (see {@link ConnectionDrain})
     */
    private void drain(long timeoutMillis) {
        ChannelGroup connections = connections();
        if (connections == null || connections.isEmpty() || timeoutMillis <= 0) {
            return;
        }
        drain(connections, timeoutMillis, DRAIN_POLL_MILLIS);
        if (!connections.isEmpty()) {
            System.out.println(Thread.currentThread().getName() + ": " + connections.size() + " connections still have a request in progress after " + timeoutMillis + "ms, they are closed");
        }
    }

    /**
     * REF284-R3Minor9: a thread that is interrupted drains to the end of the time: an interrupt does not cut the requests in progress, and the flag is set again when the drain is over. It was set again at once, so every
     * next sleep returned at once: the loop spun for the whole time and gave the event loop of every connection a task in every round (a busy CPU, the queues of the event loops filled up).
     *
     * @return the number of rounds
     */
    static int drain(ChannelGroup connections, long timeoutMillis, long pollMillis) {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        boolean interrupted = false;
        int rounds = 0;
        try {
            while (true) {
                rounds++;
                for (Channel connection : connections) {
                    ConnectionDrain.closeWhenIdle(connection);
                }
                if (connections.isEmpty() || System.nanoTime() - deadline >= 0) {
                    return rounds;
                }
                try {
                    Thread.sleep(pollMillis);
                } catch (InterruptedException ex) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

}
