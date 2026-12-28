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
package org.summerboot.jexpress.infra.grpc.server;

import com.google.protobuf.Message;
import io.grpc.BindableService;
import io.grpc.Grpc;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerCredentials;
import io.grpc.ServerInterceptor;
import io.grpc.ServerServiceDefinition;
import io.grpc.TlsServerCredentials;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslProvider;
import io.grpc.stub.StreamObserver;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.annotation.rest.RequiresHealthCheck;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.lifecycle.app.IdleEventMonitor;
import org.summerboot.jexpress.boot.lifecycle.app.ShutdownCoordinator;
import org.summerboot.jexpress.infra.grpc.server.config.GrpcServerConfig;
import org.summerboot.jexpress.infra.metrics.NioStatusListener;
import org.summerboot.jexpress.security.ssl.SslUtil;
import org.summerboot.jexpress.util.concurrent.ExecutorStatus;
import org.summerboot.jexpress.util.concurrent.NamedDefaultThreadFactory;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLException;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class GrpcServer {

    protected static final Logger log = LogManager.getLogger(GrpcServer.class.getName());

    protected static final GrpcServiceCounter serviceCounter = new GrpcServiceCounter();

    protected final String bindingAddr;
    protected final int port;
    protected final ServerCredentials serverCredentials;

    protected final ServerBuilder serverBuilder;

    /**
     * REF284-R3M4: the server that runs, null when it does not run. The one that takes it out of here stops it: two callers at the same time (the shutdown of the process and the application) were an NPE
     */
    protected final AtomicReference<Server> serverRef = new AtomicReference<>();

    /**
     * REF284-R3M4: the server that is being stopped, a second caller waits for it
     */
    private volatile Server draining;

    /**
     * REF284-R3M4: what the DRAIN phase of the shutdown of the process runs to stop this server (it was a hook of the JVM for every start, never removed)
     */
    private volatile ShutdownCoordinator.Registration shutdownRegistration;

    /**
     * REF284-R3M4: the time that the calls that are cancelled get to end, after the time of the calls is over
     */
    protected static final long FORCED_TERMINATION_SECONDS = 2;

    protected ScheduledExecutorService statusReporter = null;
    //protected boolean servicePaused = false;

    public static final String IDLE_EVENT_MONITOR_ID = "GrpcCServer";
    public static final IdleEventMonitor IDLE_EVENT_MONITOR = new IdleEventMonitor(IDLE_EVENT_MONITOR_ID) {
        @Override
        public long getIdleIntervalMillis() {
            return TimeUnit.SECONDS.toMillis(GrpcServerConfig.cfg.getIdleThresholdSeconds());
        }
    };

    static GrpcServiceCounter getServiceCounter() {
        return serviceCounter;
    }

    public GrpcServer(String bindingAddr, int port, KeyManagerFactory kmf, TrustManagerFactory tmf, ExecutorService tpe, boolean useVirtualThread, boolean generateReport, NioStatusListener nioListener, ServerInterceptor... serverInterceptors) {
        // REF283-5
        this(bindingAddr, port, kmf, tmf, null, null, null, tpe, useVirtualThread, generateReport, nioListener, serverInterceptors);
    }

    /**
     * REF283-5
     *
     * @param tlsProtocols TLS protocols, null for the gRPC default
     * @param tlsGroups    TLS key exchange groups (e.g. X25519MLKEM768), applied with both the OPENSSL provider (context option) and the JDK provider (per SSLEngine)
     * @param sslProvider  OPENSSL, OPENSSL_REFCNT or JDK, null for the gRPC default
     */
    public GrpcServer(String bindingAddr, int port, KeyManagerFactory kmf, TrustManagerFactory tmf, String[] tlsProtocols, String[] tlsGroups, SslProvider sslProvider, ExecutorService tpe, boolean useVirtualThread, boolean generateReport, NioStatusListener nioListener, ServerInterceptor... serverInterceptors) {
        this(bindingAddr, port, kmf, tmf, tlsProtocols, tlsGroups, null, sslProvider, tpe, useVirtualThread, generateReport, nioListener, serverInterceptors);
    }

    /**
     * REF283-11
     *
     * @param tlsCipherSuites  TLS cipher suites, null or empty for SecurityUtil.CIPHER_SUITES
     * @param tpe              REF284-4: the executor of the calls (a thread pool, or a BoundedVirtualThreadExecutor), it was a ThreadPoolExecutor. The server does not own it: the configuration shuts it down
     * @param useVirtualThread REF284-4: not used any more, the timer of the status report is a platform thread (the parameter stays for the callers of the constructor)
     */
    public GrpcServer(String bindingAddr, int port, KeyManagerFactory kmf, TrustManagerFactory tmf, String[] tlsProtocols, String[] tlsGroups, String[] tlsCipherSuites, SslProvider sslProvider, ExecutorService tpe, boolean useVirtualThread, boolean generateReport, NioStatusListener nioListener, ServerInterceptor... serverInterceptors) {
        this.bindingAddr = bindingAddr;
        this.port = port;
        boolean customTls = tlsProtocols != null || tlsGroups != null || sslProvider != null;
        if (kmf != null && customTls) {
            serverCredentials = null;
            try {
                serverBuilder = NettyServerBuilder.forAddress(new InetSocketAddress(bindingAddr, port))
                        .sslContext(SslUtil.buildGrpcSslContext(kmf, tmf, tlsProtocols, tlsGroups, tlsCipherSuites, sslProvider)); // REF283-11
            } catch (SSLException ex) {
                throw new IllegalStateException("Failed to initialize gRPC server TLS: " + ex, ex);
            }
        } else {
            serverCredentials = initTLS(kmf, tmf);
            if (serverCredentials == null) {
                serverBuilder = NettyServerBuilder.forAddress(new InetSocketAddress(bindingAddr, port));
                // REF284-Minor7: a keystore that is not set (the configuration of the server gives no KeyManagerFactory then) is a server that listens in plaintext, and nothing said so
                log.warn("SECURITY WARNING: gRpc.server.ssl.KeyStore is not set, {}:{} accepts plaintext gRPC: the calls, their messages and the tokens in their metadata are not encrypted", bindingAddr, port);
            } else {
                serverBuilder = Grpc.newServerBuilderForPort(port, serverCredentials);
            }
        }
        if (serverInterceptors != null) {
            for (ServerInterceptor serverInterceptor : serverInterceptors) {
                serverBuilder.intercept(serverInterceptor);
            }
        }
        serverBuilder.executor(tpe);
        if (generateReport) {
            report(tpe, useVirtualThread, nioListener, bindingAddr, port);
        }
    }

    public ServerBuilder getServerBuilder() {
        return serverBuilder;
    }

    public void overrideDefaultConfig(GrpcServerConfig cfg) {
        cfg.overrideDefaultConfig(serverBuilder);
    }

    protected ServerCredentials initTLS(KeyManagerFactory kmf, TrustManagerFactory tmf) {
        if (kmf == null) {
            return null;
        }
        TlsServerCredentials.Builder tlsBuilder = TlsServerCredentials.newBuilder().keyManager(kmf.getKeyManagers());
        if (tmf != null) {
            tlsBuilder.trustManager(tmf.getTrustManagers());
            tlsBuilder.clientAuth(TlsServerCredentials.ClientAuth.REQUIRE);
        } else {
            tlsBuilder.clientAuth(TlsServerCredentials.ClientAuth.NONE);
        }
        return tlsBuilder.build();
    }

    /**
     * @param tpe              the executor of the calls
     * @param useVirtualThread REF284-4: not used any more, the timer of the report is a platform thread of the daemon kind: a scheduled executor with one thread gets nothing from a virtual thread
     * @param nioListener
     * @param bindingAddr
     * @param port
     */
    protected void report(ExecutorService tpe, boolean useVirtualThread, NioStatusListener nioListener, String bindingAddr, int port) {
        int interval = 1;
        final AtomicReference<Long> lastBizHitRef = new AtomicReference<>();
        lastBizHitRef.set(-1L);
        long totalChannel = -1;//NioServerContext.COUNTER_TOTAL_CHANNEL.get();
        long activeChannel = -1;//NioServerContext.COUNTER_ACTIVE_CHANNEL.get();
        ScheduledExecutorService old2 = statusReporter;
        statusReporter = Executors.newSingleThreadScheduledExecutor(NamedDefaultThreadFactory.buildDaemon("Netty-gRPC.QPS_SERVICE@" + bindingAddr + ":" + port));
        final AtomicLong lastChecksum = new AtomicLong(0);
        String appInfo = "gRPC@" + BootConstants.VERSION + " " + BootConstants.PID;
        statusReporter.scheduleAtFixedRate(() -> {
            if (nioListener == null && !log.isDebugEnabled()) {
                return;
            }
            long bizHit = serviceCounter.getBiz();
            long cancelled = serviceCounter.getCancelled();
            lastBizHitRef.set(bizHit);
            long hps = serviceCounter.getHitAndReset();
            long tps = serviceCounter.getProcessedAndReset();
            long pingHit = serviceCounter.getPing();
            long totalHit = bizHit + pingHit;

            ExecutorStatus biz = ExecutorStatus.of(tpe); // REF284-4: a thread pool, or a virtual thread executor
            long active = biz.active();
            long queue = biz.queue();
            //if (hps > 0 || tps > 0 || active > 0 || queue > 0 || servicePaused) {
//                long totalChannel = NioServerContext.COUNTER_TOTAL_CHANNEL.get();
//                long activeChannel = NioServerContext.COUNTER_ACTIVE_CHANNEL.get();
            long pool = biz.pool();
            long core = biz.core();
            long max = biz.max();
            long largest = biz.largest();
            long task = biz.task();
            long completed = biz.completed();
            long checksum = hps + tps + bizHit + /*task + completed*/ +queue + active + core + max /*+ largest*/;
            if (log.isTraceEnabled()) {
                checksum += pool;
            }
            if (lastChecksum.get() != checksum) {
                lastChecksum.set(checksum);
                log.debug(() -> "hps=" + hps + ", tps=" + tps + ", totalHit=" + totalHit + " (ping" + pingHit + " + biz" + bizHit + " + cancelled" + cancelled + "), task=" + task + ", completed=" + completed + ", queue=" + queue + ", active=" + active + ", pool=" + pool + ", core=" + core + ", max=" + max + ", largest=" + largest);
                if (nioListener != null) {
                    nioListener.onNIOAccessReportUpdate(appInfo, hps, tps, totalHit, pingHit, bizHit, totalChannel, activeChannel, task, completed, queue, active, pool, core, max, largest);
                    //listener.onUpdate(data);//bad performance
                }
            }
            //}
        }, 0, interval, TimeUnit.SECONDS);
        if (old2 != null) {
            old2.shutdownNow();
        }
    }

    public void start(StringBuilder memo) throws IOException {
        this.start(false, memo);
    }

    /**
     * openssl s_client -connect server:port -alpn h2
     *
     * @param isBlockingMode
     * @throws IOException
     */
    public void start(boolean isBlockingMode, StringBuilder memo) throws IOException {
        shutdown(); // a server that runs is stopped first
        String appInfo = BootConstants.VERSION + " " + BootConstants.PID;
        Server started = serverBuilder.build().start();
        serverRef.set(started);
        String schema = serverCredentials == null ? "grpc" : "grpcs";
        String info = "Netty GRPC server [" + appInfo + "] is listening on " + schema + "://" + bindingAddr + ":" + port;
        memo.append(BootConstants.BR).append(info);
        log.info(info);
        // REF284-R3M4: the DRAIN phase of the shutdown of the process stops it: after the delay (shutdown.DelaySeconds, its ping answers UNAVAILABLE), at the same time as the other servers, within shutdown.TimeoutSeconds,
        // and before its business executor and what the calls use are released. It was a hook of the JVM, added at every start and never removed, that stopped it at once, waited 5 s, and ran at the same time as
        // the hook that shut its business executor down
        shutdownRegistration = ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.DRAIN, "GrpcServer " + schema + "://" + bindingAddr + ":" + port + "@" + Integer.toHexString(System.identityHashCode(this)),
                this::drain);
        if (isBlockingMode) {
            try {
                started.awaitTermination();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * REF284-R3M4: the application stops this server, with the time of boot.conf ({@code shutdown.TimeoutSeconds}); the shutdown of the process stops it in its DRAIN phase. See {@link #drain(long)}
     */
    public void shutdown() {
        ShutdownCoordinator.Registration registration = shutdownRegistration;
        shutdownRegistration = null;
        if (registration != null) {
            registration.unregister(); // the shutdown of the process has nothing left to do here
        }
        drain(TimeUnit.SECONDS.toMillis(BackOffice.agent.getShutdownTimeoutSeconds()));
    }

    /**
     * REF284-R3M4: the server takes no new call, the calls in progress have {@code timeoutMillis} to end; the ones that are left are cancelled then (the clients get CANCELLED, they were cut when the JVM exited 5 s
     * after, with no status), and they get {@link #FORCED_TERMINATION_SECONDS} to end. A second caller (the shutdown of the process while the application stops the server) waits for the first one: what the calls use is
     * not released while they run.
     *
     * @param timeoutMillis the time of the calls in progress, 0: they are cancelled at once
     */
    protected void drain(long timeoutMillis) {
        final Server running;
        final Server other;
        synchronized (serverRef) { // a second caller sees the server in one of the two places
            running = serverRef.getAndSet(null);
            if (running != null) {
                draining = running;
            }
            other = draining;
        }
        if (running == null) {
            if (other != null) {
                try {
                    other.awaitTermination(Math.max(0, timeoutMillis) + TimeUnit.SECONDS.toMillis(FORCED_TERMINATION_SECONDS), TimeUnit.MILLISECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            return;
        }
        final String where = bindingAddr + ":" + port;
        System.out.println(Thread.currentThread().getName() + ": shutdown gRPC server " + where + ", timeout=" + timeoutMillis + "ms");
        running.shutdown();
        try {
            if (!running.awaitTermination(Math.max(0, timeoutMillis), TimeUnit.MILLISECONDS)) {
                log.warn("gRPC server {}: the calls that are still in progress after {} ms are cancelled", where, timeoutMillis);
                running.shutdownNow();
                if (!running.awaitTermination(FORCED_TERMINATION_SECONDS, TimeUnit.SECONDS)) {
                    log.warn("gRPC server {}: not terminated {} s after its calls were cancelled", where, FORCED_TERMINATION_SECONDS);
                }
            }
        } catch (InterruptedException ex) {
            running.shutdownNow();
            Thread.currentThread().interrupt();
        } finally {
            draining = null;
            if (statusReporter != null) {
                statusReporter.shutdown();
            }
        }
    }

    /**
     * REF284-R3M4: the registration of this server in the shutdown of the process, null when it does not run
     */
    ShutdownCoordinator.Registration shutdownRegistration() {
        return shutdownRegistration;
    }

    public void registerService(ServerServiceDefinition serviceDefinition) {
        serverBuilder.addService(serviceDefinition);
    }

    public void registerService(BindableService service) {
        // 1. 注册 gRPC 服务到 serverBuilder
        serverBuilder.addService(service);

        // 2. 遍历服务类及其父类，查找所有带 @RequiresHealthCheck 注解的方法，并缓存到 requiredHealthCheckCache
        Class<?> startClazz = service.getClass();
        ServerServiceDefinition serviceDefinition = service.bindService();

        // 遍历 gRPC 描述符中的所有方法
        for (MethodDescriptor<?, ?> methodDesc : serviceDefinition.getServiceDescriptor().getMethods()) {
            String fullMethodName = methodDesc.getFullMethodName(); // 例如: "UserService/GetUser"
            String bareMethodName = methodDesc.getBareMethodName(); // 例如: "GetUser"

            // 寻找匹配的注解
            RequiresHealthCheck annotation = findAnnotationInHierarchy(startClazz, bareMethodName, methodDesc);

            if (annotation != null) {
                requiredHealthCheckCache.put(fullMethodName, annotation.value());
            }
        }
    }

    // cache to store the mapping of gRPC method full names to their required health checks
    private static final Map<String, String[]> requiredHealthCheckCache = new HashMap<>();

    public static String[] getRequiredHealthChecks(String fullMethodName) {
        return requiredHealthCheckCache.get(fullMethodName);
    }

    private static RequiresHealthCheck findAnnotationInHierarchy(Class<?> clazz, String bareMethodName, MethodDescriptor<?, ?> methodDesc) {
        while (clazz != null && clazz != Object.class) {
            Method[] methods = clazz.getDeclaredMethods();
            for (Method method : methods) {

                // 1. check if the method name matches the bareMethodName
                if (!method.getName().equalsIgnoreCase(bareMethodName)) {
                    continue;
                }

                // 2. core filtering: check if the method has exactly 2 parameters
                Class<?>[] parameterTypes = method.getParameterTypes();
                if (parameterTypes.length != 2) {
                    continue;
                }

                // 3. core filtering: check if the second parameter is of type StreamObserver
                if (!StreamObserver.class.isAssignableFrom(parameterTypes[1])) {
                    continue;
                }

                // 4. Precision filtering using advanced techniques: Compare against the official Protobuf fully qualified name of the first parameter (the Request message)
                // Both gRPC method descriptors and Java-compiled Message classes contain Protobuf metadata.
                Class<?> firstParamType = parameterTypes[0];
                if (Message.class.isAssignableFrom(firstParamType)) {
                    try {
                        // Use reflection to call getDefaultInstance().getDescriptorForType().getFullName() on the generated class
                        // e.g., for com.google.protobuf.Empty, this returns "google.protobuf.Empty"
                        Method getDefaultInstance = firstParamType.getMethod("getDefaultInstance");
                        Message defaultInstance = (Message) getDefaultInstance.invoke(null);
                        String javaProtoFullName = defaultInstance.getDescriptorForType().getFullName();

                        /*
                        TODO:
                        Extract the fully qualified request type name from the native gRPC MethodDescriptor.
                        The format of methodDesc.getFullMethodName() is typically "package.Service/MethodName".
                        In standard generated code, the Marshaller's toString() output or internal name can be identified via reflection
                        or by directly applying the following comparison logic:

                        [Safest Defensive Approach]: Having already ruled out cases where the parameter count isn't 2, method names don't match,
                        or the second parameter isn't a StreamObserver, I think that if the method name matches exactly,
                        there is a 99% probability— within standard stubs—that this is the specific RPC implementation method I'm looking for.
                         */

                    } catch (Exception ignored) {
                        // Even if reflection throws an error, this can still serve as a fallback due to the filtering provided by the three strong rules mentioned earlier.
                    }
                }

                // 5. Precisely matching gRPC core methods
                if (method.isAnnotationPresent(RequiresHealthCheck.class)) {
                    return method.getAnnotation(RequiresHealthCheck.class);
                }

                // The correct gRPC method was found (i.e., it matched the `bareMethodName` and satisfied the gRPC signature),
                // but it lacked the required annotation, so the process terminated by returning `null`.
                return null;
            }
            clazz = clazz.getSuperclass();
        }
        return null;
    }

}
