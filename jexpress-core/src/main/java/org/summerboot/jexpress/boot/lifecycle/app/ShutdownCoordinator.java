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
package org.summerboot.jexpress.boot.lifecycle.app;

import org.summerboot.jexpress.boot.BackOffice;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.function.ToLongFunction;

/**
 * REF284-R3M1: the shutdown of the process, in one hook of the JVM. The JVM starts all its hooks at the same time and in no order, and there were about ten (the HTTP server, the gRPC server, every config file, the HTTP
 * clients, the gRPC clients, BackOffice, the health monitor, the idle monitors, JMX, the application, Log4j): what the requests in progress used (the database, Redis, the clients of other services) was released while
 * the servers drained them. The components register what they release in a {@link Phase}, and the phases run one after the other:
 * <ol>
 * <li>{@link Phase#ANNOUNCE}: the ping of the servers answers 503 (HTTP) and UNAVAILABLE (gRPC), nothing new is started (the reload of the config files, the idle monitors, the scheduled jobs).</li>
 * <li>{@code shutdown.DelaySeconds} (boot.conf), when there is something to drain (a server, the scheduler): the servers keep serving, a load balancer takes the instance out.</li>
 * <li>{@link Phase#DRAIN}: the servers stop listening and answer what is in progress, the scheduled jobs that run are finished, all of them at the same time, within {@code shutdown.TimeoutSeconds}.</li>
 * <li>{@link Phase#APPLICATION}: {@code AppLifecycleListener.onApplicationStop}, what the application uses is still open.</li>
 * <li>{@link Phase#EXECUTORS}, {@link Phase#CLIENTS}, {@link Phase#RESOURCES}: the executors, the clients of the other services, what the configurations hold (JPA, Redis ...).</li>
 * <li>{@link Phase#LOGGING}: Log4j, last (its own shutdown hook is off, see {@code SummerSingularity}).</li>
 * </ol>
 * The tasks of a phase run at the same time, each on a thread of its own. A phase is waited for at most its time: a task that is not done then is interrupted and left behind, and the next phase starts (a resource
 * that does not answer does not hold the JVM until the container is killed). The shutdown runs once, from the hook of the JVM (or a call of {@link #shutdown(String)}, the hook is removed then); a second call waits
 * for the first one. {@code SummerApplication.shutdown()} is not this shutdown: it stops the servers of an application, that can be started again in the same JVM.
 */
public class ShutdownCoordinator {

    public enum Phase {
        /**
         * the servers say that they are shutting down (the ping), nothing new is started
         */
        ANNOUNCE(5),
        /**
         * the servers stop listening and answer what is in progress, the scheduled jobs that run are finished, at the same time, within shutdown.TimeoutSeconds
         */
        DRAIN(-1),
        /**
         * the application is told, what it uses is still open
         */
        APPLICATION(10),
        /**
         * the executors of the framework finish what they have
         */
        EXECUTORS(10),
        /**
         * the clients of the other services (HTTP, gRPC)
         */
        CLIENTS(5),
        /**
         * what the configurations hold (JPA, Redis, the executors of the configurations), the health monitor, JMX
         */
        RESOURCES(10),
        /**
         * the logs
         */
        LOGGING(5);

        private final long limitSeconds;

        Phase(long limitSeconds) {
            this.limitSeconds = limitSeconds;
        }

        /**
         * @return the most time that the phase is waited for, -1 for {@link #DRAIN}: {@code shutdown.TimeoutSeconds} plus {@link #DRAIN_CLOSE_SECONDS}
         */
        public long limitSeconds() {
            return limitSeconds;
        }
    }

    /**
     * REF284-R3M1: the time that the {@link Phase#DRAIN} phase is waited for on top of {@code shutdown.TimeoutSeconds}: when the time of the requests is over a server closes its connections and stops its threads (the
     * event loops of Netty take up to 6 s)
     */
    public static final long DRAIN_CLOSE_SECONDS = 10;

    @FunctionalInterface
    public interface Task {
        /**
         * @param timeLeftMillis the time of the task: {@code shutdown.TimeoutSeconds} in the {@link Phase#DRAIN} phase (the time of the requests in progress), the time of the phase in the others
         * @throws Exception it is logged, the other tasks go on
         */
        void run(long timeLeftMillis) throws Exception;
    }

    /**
     * what a component registered, to unregister it (a client that disconnects, a server that the application stops)
     */
    public final class Registration {
        private final Phase phase;
        private final String name;
        private final Task task;

        private Registration(Phase phase, String name, Task task) {
            this.phase = phase;
            this.name = name;
            this.task = task;
        }

        public Phase phase() {
            return phase;
        }

        public String name() {
            return name;
        }

        public Task task() {
            return task;
        }

        /**
         * @return false if it was not registered any more (it was run, it was unregistered, or a registration with the same name replaced it: the newer one stays)
         */
        public boolean unregister() {
            synchronized (ShutdownCoordinator.this) {
                return registrations.remove(name, this);
            }
        }

        public boolean isRegistered() {
            synchronized (ShutdownCoordinator.this) {
                return registrations.get(name) == this;
            }
        }
    }

    /**
     * REF284-R3M1: the shutdown of this process, with the times of boot.conf ({@code shutdown.DelaySeconds}, {@code shutdown.TimeoutSeconds}). Its hook of the JVM is added by the first registration
     */
    public static final ShutdownCoordinator JVM = new ShutdownCoordinator("ShutdownHook.jExpress", true,
            () -> TimeUnit.SECONDS.toMillis(BackOffice.agent.getShutdownDelaySeconds()),
            () -> TimeUnit.SECONDS.toMillis(BackOffice.agent.getShutdownTimeoutSeconds()),
            phase -> TimeUnit.SECONDS.toMillis(phase.limitSeconds()));

    private final String name;
    private final boolean installsHook;
    private final LongSupplier delayMillis;
    private final LongSupplier drainMillis;
    private final ToLongFunction<Phase> limitMillis;
    private final Map<String, Registration> registrations = new LinkedHashMap<>(); // guarded by this
    private final AtomicBoolean started = new AtomicBoolean();
    private final CountDownLatch done = new CountDownLatch(1);
    private volatile Thread hook;

    /**
     * @param name         the name of the hook of the JVM, and of the threads of the tasks
     * @param installsHook false: only {@link #shutdown(String)} runs it (a test)
     * @param delayMillis  the time that the servers keep serving after {@link Phase#ANNOUNCE}, when {@link Phase#DRAIN} has a task
     * @param drainMillis  the time of the requests in progress in {@link Phase#DRAIN}
     * @param limitMillis  the most time that a phase other than {@link Phase#DRAIN} is waited for
     */
    ShutdownCoordinator(String name, boolean installsHook, LongSupplier delayMillis, LongSupplier drainMillis, ToLongFunction<Phase> limitMillis) {
        this.name = name;
        this.installsHook = installsHook;
        this.delayMillis = delayMillis;
        this.drainMillis = drainMillis;
        this.limitMillis = limitMillis;
    }

    /**
     * @param phase when the task runs
     * @param name  a registration with the same name replaces the previous one (a config file that is loaded again, a client that connects again): it is run once
     * @param task  what is released
     * @return the registration, to unregister the task; it is not run when the shutdown has started already
     */
    public synchronized Registration register(Phase phase, String name, Task task) {
        Registration registration = new Registration(Objects.requireNonNull(phase, "phase"), Objects.requireNonNull(name, "name"), Objects.requireNonNull(task, "task"));
        if (started.get()) {
            return registration; // the shutdown has collected its tasks
        }
        registrations.put(name, registration);
        if (installsHook && hook == null) {
            Thread h = new Thread(() -> shutdown("the JVM is exiting"), this.name);
            try {
                Runtime.getRuntime().addShutdownHook(h);
                hook = h;
            } catch (IllegalStateException ex) {
                // the JVM is exiting already
            }
        }
        return registration;
    }

    public boolean isShuttingDown() {
        return started.get();
    }

    /**
     * @return the registration with this name, null when there is none (it was run, it was unregistered, or it was never registered)
     */
    public synchronized Registration registration(String name) {
        return registrations.get(name);
    }

    /**
     * the hook of the JVM, null when it has none
     */
    Thread hook() {
        return hook;
    }

    /**
     * REF284-R3M1: runs the phases, once. A second call (the hook of the JVM while it runs) waits for the first one. Called by the code, it removes the hook of the JVM: the process is shut down already when the JVM
     * exits.
     *
     * @param reason what asked for it, in the console
     */
    public void shutdown(String reason) {
        if (!started.compareAndSet(false, true)) {
            try {
                done.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        boolean interrupted = false;
        try {
            Thread h = hook;
            if (h != null && h != Thread.currentThread()) {
                try {
                    Runtime.getRuntime().removeShutdownHook(h);
                } catch (IllegalStateException ex) {
                    // the JVM is exiting: its hook waits for this call
                }
            }
            Map<Phase, List<Registration>> tasks = new EnumMap<>(Phase.class);
            for (Phase phase : Phase.values()) {
                tasks.put(phase, new ArrayList<>());
            }
            synchronized (this) {
                registrations.values().forEach(r -> tasks.get(r.phase).add(r));
                registrations.clear();
            }
            long begin = System.nanoTime();
            print("shutdown, " + reason);
            for (Phase phase : Phase.values()) {
                List<Registration> phaseTasks = tasks.get(phase);
                if (phase == Phase.DRAIN) {
                    if (phaseTasks.isEmpty()) {
                        continue; // nothing to drain: no delay
                    }
                    long delay = millis(delayMillis, 0);
                    if (delay > 0) {
                        print("the servers answer their ping with 503/UNAVAILABLE and keep serving for " + delay + " ms (shutdown.DelaySeconds)");
                        interrupted |= sleep(delay);
                    }
                    long drain = millis(drainMillis, 30_000);
                    interrupted |= runPhase(phase, phaseTasks, drain, drain + TimeUnit.SECONDS.toMillis(DRAIN_CLOSE_SECONDS));
                } else {
                    long limit = Math.max(0, limitMillis.applyAsLong(phase));
                    interrupted |= runPhase(phase, phaseTasks, limit, limit);
                }
            }
            print("shutdown done in " + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin) + " ms");
        } finally {
            done.countDown();
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * @return true if the calling thread was interrupted while it waited
     */
    private boolean runPhase(Phase phase, List<Registration> phaseTasks, long timeLeftMillis, long waitMillis) {
        if (phaseTasks.isEmpty()) {
            return false;
        }
        print(phase + ": " + phaseTasks.stream().map(Registration::name).toList());
        List<Thread> threads = new ArrayList<>(phaseTasks.size());
        for (Registration r : phaseTasks) {
            Thread t = new Thread(() -> {
                try {
                    r.task.run(timeLeftMillis);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                } catch (Throwable ex) {
                    System.err.println(name + ": " + phase + " " + r.name + " failed: " + ex);
                }
            }, name + "." + phase + " " + r.name);
            t.setDaemon(true);
            t.start();
            threads.add(t);
        }
        boolean interrupted = false;
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMillis);
        for (int i = 0; i < threads.size(); i++) {
            Thread t = threads.get(i);
            long left = deadline - System.nanoTime();
            if (left > 0) {
                try {
                    t.join(Duration.ofNanos(left));
                } catch (InterruptedException ex) {
                    interrupted = true; // the shutdown goes on, the flag is set again at the end
                }
            }
            if (t.isAlive()) {
                System.err.println(name + ": " + phase + " " + phaseTasks.get(i).name + " is not done after " + waitMillis + " ms, it is interrupted and the shutdown goes on");
                t.interrupt();
            }
        }
        return interrupted;
    }

    private void print(String message) {
        System.out.println(name + ": " + message);
    }

    private static long millis(LongSupplier supplier, long fallback) {
        try {
            return Math.max(0, supplier.getAsLong());
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    /**
     * @return true if it was interrupted
     */
    private static boolean sleep(long millis) {
        try {
            Thread.sleep(millis);
            return false;
        } catch (InterruptedException ex) {
            return true;
        }
    }
}
