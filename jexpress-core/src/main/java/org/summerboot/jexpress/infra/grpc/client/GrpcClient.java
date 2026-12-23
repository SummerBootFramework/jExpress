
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
package org.summerboot.jexpress.infra.grpc.client;

import io.grpc.CallCredentials;
import io.grpc.ClientInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.stub.AbstractStub;
import org.summerboot.jexpress.boot.config.DeferredLog;
import org.summerboot.jexpress.boot.lifecycle.app.IdleEventMonitor;
import org.summerboot.jexpress.boot.lifecycle.app.ShutdownCoordinator;
import org.summerboot.jexpress.infra.grpc.client.config.GrpcClientConfig;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Base gRPC client managing channel lifecycle, thread-safe reconnection,
 * dynamic configuration updates, and idle connection monitoring.
 *
 * @param <T> the concrete subclass type for fluent method chaining
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public abstract class GrpcClient<T extends GrpcClient<T>> implements IdleEventMonitor.IdleEventListener, AutoCloseable {

    private final ReadWriteLock rwLock = new ReentrantReadWriteLock();
    private final Lock readLock = rwLock.readLock();
    private ShutdownCoordinator.Registration shutdownRegistration; // REF284-R3M1: it was a hook of the JVM

    /**
     * REF284-R3Minor2: the log of the channels that a new connection replaced (deferred: a client may be created before the logging is initialized)
     */
    private static final DeferredLog log = DeferredLog.of(GrpcClient.class);

    /**
     * REF284-R3Minor2: how often a channel that a new connection replaced is looked at, until its minimum time is over
     */
    protected static final long RETIRE_POLL_MILLIS = 200;

    /**
     * REF284-R3Minor2: the config that tells this client its reloads, null when it was given a builder
     */
    private final GrpcClientConfig cfg;

    protected NettyChannelBuilder channelBuilder;
    protected ManagedChannel channel;

    protected final IdleEventMonitor idleEventMonitor;

    private final ClientInterceptor idleResetInterceptor;
    private boolean interceptorRegistered;

    protected CallCredentials callCredentials;

    /**
     * Constructs a GrpcClient using a {@link GrpcClientConfig} and registers this client
     * as a configuration update listener.
     *
     * @param cfg the client configuration (must not be null)
     */
    protected GrpcClient(GrpcClientConfig cfg) {
        this(
                Objects.requireNonNull(cfg, "GrpcClientConfig must not be null").getChannelBuilder(),
                cfg.getIdleEventMonitorName(),
                cfg.getIdleThresholdSeconds(),
                cfg
        );
        // Register listener only after all fields are completely initialized to prevent 'this' escape
        cfg.addConfigUpdateListener(this);
    }

    /**
     * Constructs a GrpcClient with an explicit {@link NettyChannelBuilder} and idle monitoring settings.
     *
     * @param channelBuilder       the NettyChannelBuilder used to create channels (must not be null)
     * @param idleEventMonitorName name identifier for the idle monitor
     * @param idleThresholdSeconds idle timeout threshold in seconds (must be positive)
     */
    protected GrpcClient(NettyChannelBuilder channelBuilder, String idleEventMonitorName, int idleThresholdSeconds) {
        this(channelBuilder, idleEventMonitorName, idleThresholdSeconds, null);
    }

    private GrpcClient(NettyChannelBuilder channelBuilder, String idleEventMonitorName, int idleThresholdSeconds, GrpcClientConfig cfg) {
        this.channelBuilder = Objects.requireNonNull(channelBuilder, "NettyChannelBuilder must not be null");
        if (idleThresholdSeconds <= 0) {
            throw new IllegalArgumentException("idleThresholdSeconds must be positive");
        }
        this.idleEventMonitor = new IdleEventMonitor(idleEventMonitorName) {
            @Override
            public long getIdleIntervalMillis() {
                return TimeUnit.SECONDS.toMillis(idleThresholdSeconds);
            }
        };
        this.idleResetInterceptor = new GrpcClientInterceptor(this.idleEventMonitor);
        this.cfg = cfg;
    }

    /**
     * Callback invoked when the configuration is updated via {@link GrpcClientConfig}.
     *
     * @param newChannelBuilder the updated channel builder (must not be null)
     */
    public void updateChannelBuilder(NettyChannelBuilder newChannelBuilder) {
        Objects.requireNonNull(newChannelBuilder, "NettyChannelBuilder must not be null");
        rwLock.writeLock().lock();
        try {
            if (this.channelBuilder != newChannelBuilder) {
                this.channelBuilder = newChannelBuilder;
                this.interceptorRegistered = false; // Reset flag only if a new builder instance is provided
            }
        } finally {
            rwLock.writeLock().unlock();
        }
        onChannelBuilderUpdated();
    }

    /**
     * Hook triggered after {@link #updateChannelBuilder(NettyChannelBuilder)} completes.
     * By default, reconnects using the updated settings when the client is connected. Override to customize behavior.
     * REF284-R3Minor2: a client that is not connected (never connected, disconnected, closed) is not connected by a reload, it uses the updated settings when it connects. It was: a client that the application had
     * closed was open again after every reload of its config.
     */
    protected void onChannelBuilderUpdated() {
        rwLock.writeLock().lock();
        try {
            if (channel != null) {
                connect(this.callCredentials);
            }
        } finally {
            rwLock.writeLock().unlock();
        }
    }

    /**
     * Disconnects any existing channel and establishes a new connection under a write lock.
     * Rolls back partially initialized resources if connection setup fails.
     *
     * @return this client instance for chaining
     */
    @SuppressWarnings("unchecked")
    public T connect() {
        return connect((CallCredentials) null);
    }

    /**
     * Disconnects any existing channel and establishes a new connection under a write lock.
     * Rolls back partially initialized resources if connection setup fails.
     *
     * @param jwt
     * @return this client instance for chaining
     */
    @SuppressWarnings("unchecked")
    public T connect(String jwt) {
        return connect(jwt == null ? null : new BearerAuthCredential(jwt));
    }

    /**
     * Disconnects any existing channel and establishes a new connection under a write lock.
     * Rolls back partially initialized resources if connection setup fails.
     * REF284-R3Minor2: the channel that this replaces is closed when its calls are done, see {@link #retire(ManagedChannel)}: it was closed with shutdownNow(), its calls were cancelled (a reload of the config
     * connects the client again).
     *
     * @param callCredentials
     * @return this client instance for chaining
     */
    @SuppressWarnings("unchecked")
    public T connect(CallCredentials callCredentials) {
        rwLock.writeLock().lock();
        try {
            ManagedChannel replaced = release();
            if (replaced != null) {
                retire(replaced);
            }

            if (!interceptorRegistered) {
                channelBuilder.intercept(idleResetInterceptor);
                interceptorRegistered = true;
            }

            final ManagedChannel newChannel = channelBuilder.build();
            this.channel = newChannel;

            String info = newChannel.authority();
            // REF284-R3M1: the CLIENTS phase of the shutdown of the process, after the servers drained (it was a hook of the JVM that ran while they drained: the calls of their requests were cancelled)
            shutdownRegistration = ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.CLIENTS, "GrpcClient " + info + "@" + Integer.toHexString(System.identityHashCode(this)),
                    timeLeftMillis -> newChannel.shutdownNow());

            this.callCredentials = callCredentials;
            onConnected(newChannel).withCallCredentials(callCredentials);
            IdleEventMonitor.start(idleEventMonitor, this);
            if (cfg != null) {
                cfg.addConfigUpdateListener(this); // REF284-R3Minor2: close() removed it, a client that connects again takes the reloads again
            }
        } catch (Throwable t) {
            // Ensure partial resources (channel, shutdownHook) are cleaned up if onConnected() fails
            disconnect(false);
            throw t;
        } finally {
            rwLock.writeLock().unlock();
        }
        return (T) this;
    }

    /**
     * Resets the idle timer without specifying a caller identifier.
     */
    protected void resetIdleTimer() {
        resetIdleTimer(null);
    }

    /**
     * Resets the idle timer, recording the method or component that accessed the client.
     *
     * @param accessedBy identifier of the caller (e.g., gRPC full method name)
     */
    protected void resetIdleTimer(String accessedBy) {
        idleEventMonitor.resetIdleTimer(accessedBy);
    }

    /**
     * Invoked during {@link #connect(CallCredentials)} once the {@link ManagedChannel} is built.
     * Subclasses should initialize their gRPC stubs here.
     * <p>
     * <b>Warning:</b> Do not dispatch blocking work to external threads that attempt to acquire
     * {@link #lock()} inside this method, as the current thread holds the write lock and will deadlock.
     *
     * @param channel the newly established ManagedChannel
     * @return
     */
    protected abstract AbstractStub onConnected(ManagedChannel channel);

    /**
     * Disconnects the current channel and stops idle monitoring in a thread-safe manner.
     */
    public void disconnect() {
        disconnect(true);
    }

    protected void disconnect(boolean withLock) {
        if (withLock) {
            rwLock.writeLock().lock();
        }
        try {
            ManagedChannel released = release();
            if (released != null) {
                try {
                    released.shutdownNow();
                } catch (Exception ignore) {
                }
            }
        } finally {
            if (withLock) {
                rwLock.writeLock().unlock();
            }
        }
    }

    /**
     * stops the idle monitor, and takes the channel and its registration for the shutdown of the process off this client
     *
     * @return the channel, null when there is none
     */
    private ManagedChannel release() {
        try {
            IdleEventMonitor.stop(idleEventMonitor);
        } catch (Exception ignore) {
        }
        ManagedChannel released = channel;
        channel = null;
        if (shutdownRegistration != null) {
            shutdownRegistration.unregister();
            shutdownRegistration = null;
        }
        return released;
    }

    /**
     * REF284-R3Minor2: closes a channel that a new connection replaced when its calls are done. After {@link #retireMinWait()} it takes no new call ({@link ManagedChannel#shutdown()}: a call that took the stubs
     * just before is started), its calls go on until {@link #retireMaxWait()} at the latest ({@link ManagedChannel#shutdownNow()}: they are cancelled). The CLIENTS phase of the shutdown of the process closes it
     * at once.
     *
     * @param replaced the channel that a new connection replaced
     */
    protected void retire(ManagedChannel replaced) {
        final ShutdownCoordinator.Registration registration = ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.CLIENTS,
                "GrpcClient replaced " + replaced.authority() + "@" + Integer.toHexString(System.identityHashCode(replaced)), timeLeftMillis -> replaced.shutdownNow());
        final long minWait = retireMinWait().toNanos();
        final Duration maxWait = retireMaxWait();
        Thread.ofVirtual().name("GrpcClientRetire." + replaced.authority()).start(() -> {
            final long start = System.nanoTime();
            try {
                long waited;
                while (!replaced.isShutdown() && (waited = System.nanoTime() - start) < minWait) {
                    Thread.sleep(Math.max(1, Math.min(RETIRE_POLL_MILLIS, TimeUnit.NANOSECONDS.toMillis(minWait - waited))));
                }
                replaced.shutdown(); // no new call, the calls in progress go on
                long left = maxWait.toNanos() - (System.nanoTime() - start);
                if (!replaced.awaitTermination(Math.max(1, left), TimeUnit.NANOSECONDS)) {
                    replaced.shutdownNow();
                    log.warn("the gRPC channel to {} replaced by a new connection is closed after {}, some of its calls were not done", replaced.authority(), maxWait);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                replaced.shutdownNow();
            } finally {
                registration.unregister();
            }
        });
    }

    /**
     * REF284-R3Minor2: a channel that a new connection replaced takes calls for this time: a call that took the stubs just before is started
     *
     * @return 5 seconds
     */
    protected Duration retireMinWait() {
        return Duration.ofSeconds(5);
    }

    /**
     * REF284-R3Minor2: a channel that a new connection replaced is closed after this time even when some of its calls are not done, they are cancelled
     *
     * @return 120 seconds, the default time limit of a task of the business executor ({@code nio.server.BizExecutor.TaskTimeoutSeconds})
     */
    protected Duration retireMaxWait() {
        return Duration.ofSeconds(120);
    }

    @Override
    public void close() {
        disconnect();
        if (cfg != null) {
            cfg.removeConfigUpdateListener(this); // REF284-R3Minor2: its config kept it, and connected it again at every reload
        }
    }

    /**
     * Acquires the read lock for business RPC calls to prevent concurrent connect/disconnect operations.
     */
    protected void lock() {
        readLock.lock();
    }

    /**
     * Attempts to acquire the read lock immediately without blocking.
     *
     * @return {@code true} if the lock was acquired
     */
    protected boolean tryLock() {
        return readLock.tryLock();
    }

    /**
     * Attempts to acquire the read lock within the given waiting time.
     *
     * @param time the maximum time to wait for the lock
     * @param unit the time unit of the {@code time} argument
     * @return {@code true} if the lock was acquired
     * @throws InterruptedException if the current thread is interrupted while acquiring the lock
     */
    protected boolean tryLock(long time, TimeUnit unit) throws InterruptedException {
        return readLock.tryLock(time, unit);
    }

    /**
     * Releases the read lock acquired for business RPC calls.
     */
    protected void unlock() {
        readLock.unlock();
    }

    /**
     * Returns the read lock used to guard RPC executions against lifecycle transitions.
     *
     * @return the read lock
     */
    protected Lock getLock() {
        return readLock;
    }
}
