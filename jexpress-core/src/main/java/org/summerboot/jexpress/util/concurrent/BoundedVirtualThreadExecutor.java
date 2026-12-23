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
package org.summerboot.jexpress.util.concurrent;

import org.summerboot.jexpress.boot.config.DeferredLog;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAccumulator;
import java.util.concurrent.atomic.LongAdder;

/**
 * REF284-4: starts one virtual thread for every task, and limits with a {@link Semaphore} how many tasks run at the same time.
 * <p>
 * It replaces a {@code ThreadPoolExecutor} that was given the factory of virtual threads. A virtual thread is cheap to start and is not to be reused, so there is nothing to pool: the pool only added a waiting
 * list, a keep alive time and workers that stayed behind (an idle virtual thread for every request, REF284-C2), and its core size, its maximum size and its queue size were three settings for one limit. Here the limit
 * is the number of permits of the semaphore, there is no waiting list, and a thread ends with its task. The threads are started by the thread-per-task executor of the JDK
 * ({@code Executors.newThreadPerTaskExecutor}), which also keeps track of them for {@link #shutdown()}, {@link #awaitTermination} and {@link #shutdownNow()} (a thread dump groups them under it).
 * <p>
 * What happens to a task above the limit is the {@link Overflow}:
 * <ul>
 * <li>{@link Overflow#REJECT}: the caller of {@link #execute} takes the permit with {@code tryAcquire()}, a task above the limit is rejected at once with a {@link RejectedExecutionException} (429 for an HTTP
 * request). The caller of a server is an event loop of Netty or a transport thread of gRPC: it must never wait, and a waiting list would pile up the requests in the memory of a server that is overloaded.</li>
 * <li>{@link Overflow#WAIT}: no task is rejected. The virtual thread of the task takes the permit with {@code acquire()}, so only that thread waits (a parked virtual thread costs little), in the order in which the
 * threads arrive at the semaphore (which is nearly the order of the submissions, not exactly it: use a single thread executor when the order matters). For the tasks that must not be lost and whose caller must
 * not wait: the background tasks of an application, the callbacks of the HTTP client.</li>
 * </ul>
 * The permit is released in a {@code finally}, whatever the task does. An exception of a task that is run with {@link #execute} ends its thread like it ends the thread of a pool (the uncaught exception handler of the
 * thread), a task that is submitted keeps it in its {@link java.util.concurrent.Future}.
 * <p>
 * REF284-NM1: a task that never returns never gives its permit back. A dependency that does not answer (a directory server, a database or an HTTP service that is called without a timeout) takes the permits one by one,
 * and when they are all taken every new task is rejected (429) while nothing is overloaded. {@link #setTaskTimeout} is the longest time that a task may run: a task that runs for longer is flagged
 * ({@link #isCurrentTaskTimedOut()}) and its thread is interrupted, again every second until the task ends (a library that gets the interrupt may clear it and go on with the next blocking call). A thread that is blocked in
 * an interruptible call (socket I/O of a virtual thread, {@code Thread.sleep}, {@code Future.get}, a lock) is set free and the task ends with an exception; a task that does not react to an interrupt (a loop that never
 * checks it) keeps its permit, the limit of the executor stays the limit of the threads. There is one thread per task, so an interrupt cannot reach another task. The clock starts when the task starts to run, not
 * while it waits for a permit. The limit is off (0) by default: it is for the executors of a server, a background executor runs tasks of any length.
 */
public final class BoundedVirtualThreadExecutor extends AbstractExecutorService {

    /**
     * what happens to a task when the limit is reached
     */
    public enum Overflow {
        /**
         * the task is rejected at once, the caller never waits
         */
        REJECT,
        /**
         * the task waits in its own virtual thread for a permit
         */
        WAIT
    }

    /**
     * a semaphore whose permits can be taken away: the limit is lowered while tasks run, they finish and the new ones wait (or are rejected) until fewer than the new limit run
     */
    private static final class LimitedSemaphore extends Semaphore {

        private static final long serialVersionUID = 1L;

        LimitedSemaphore(int permits, boolean fair) {
            super(permits, fair);
        }

        void reduce(int reduction) {
            reducePermits(reduction);
        }
    }

    // REF284-logging: BackOffice builds an executor while boot.conf is loaded (the static initializer of SummerSingularity), before the logging is initialized. A Log4j logger created here would initialize Log4j
    // without the log4j2.xml of the application (it is set later), and every log of the application would be gone: DeferredLog (REF283-17) creates the real logger when the logging is initialized
    private static final DeferredLog log = DeferredLog.of(BoundedVirtualThreadExecutor.class);

    /**
     * REF284-NM1: a task that runs under a time limit. It is registered when the task starts and removed when it ends, one entry for every task that runs, in the table of all the executors (so
     * {@link #isCurrentTaskTimedOut()} needs no executor, and one thread watches them all).
     */
    private static final class Deadline {

        private final BoundedVirtualThreadExecutor owner;
        private final Thread thread;
        private final long startNanos;
        private volatile boolean expired;
        private long interruptedNanos; // read and written by the watchdog only

        private Deadline(BoundedVirtualThreadExecutor owner, Thread thread, long startNanos) {
            this.owner = owner;
            this.thread = thread;
            this.startNanos = startNanos;
        }
    }

    private static final ConcurrentHashMap<Thread, Deadline> DEADLINES = new ConcurrentHashMap<>();
    private static final AtomicBoolean WATCHDOG_STARTED = new AtomicBoolean();
    // how often the watchdog looks at the tasks, a task is interrupted at most this much later than its limit (the tests of the limit use a shorter one)
    static volatile long watchdogIntervalMillis = 250;
    // the time between two interrupts of the same task that does not end
    static volatile long reinterruptMillis = 1000;

    private final String name;
    private final Overflow overflow;
    private final ExecutorService threads;
    private final LimitedSemaphore permits;
    // REF284-shutdownNow: shutdownNow() was called: a task that waits, and gets a permit after it, is not started (see waitAndRun)
    private volatile boolean stoppingNow;
    private volatile int maxConcurrency;
    private final AtomicInteger active = new AtomicInteger();
    private final LongAccumulator largest = new LongAccumulator(Math::max, 0);
    private final LongAdder submitted = new LongAdder();
    private final LongAdder completed = new LongAdder();
    private final LongAdder rejected = new LongAdder();
    // a server that is above its limit rejects every task above it: one log line per second is enough to tell (a flood must not become a log flood)
    private final LogRateLimiter rejectedLogLimiter = new LogRateLimiter(1, TimeUnit.SECONDS);
    // REF284-NM1: the longest time that a task may run, 0 = no limit. A reload of the configuration changes it for the tasks that run under a limit too
    private volatile long taskTimeoutNanos;
    private final LongAdder timedOut = new LongAdder();
    // when a dependency does not answer, thousands of tasks reach their limit within seconds: one log line (with the stack of the task) per second
    private final LogRateLimiter timeoutLogLimiter = new LogRateLimiter(1, TimeUnit.SECONDS);

    /**
     * @param name           the name of the threads ({@code name-<n>-vt-<m>}) and of this executor in the logs
     * @param maxConcurrency the most tasks that run at the same time, the permits of the semaphore
     * @param overflow       what happens to a task above it
     */
    public BoundedVirtualThreadExecutor(String name, int maxConcurrency, Overflow overflow) {
        this(name, maxConcurrency, overflow, null);
    }

    /**
     * @param threads the executor that starts the threads, null = the thread-per-task executor of the JDK for virtual threads (a test passes one that fails to start a thread)
     */
    BoundedVirtualThreadExecutor(String name, int maxConcurrency, Overflow overflow, ExecutorService threads) {
        if (maxConcurrency < 1) {
            throw new IllegalArgumentException("maxConcurrency must be positive: " + maxConcurrency);
        }
        this.name = name;
        this.overflow = Objects.requireNonNull(overflow, "overflow");
        this.maxConcurrency = maxConcurrency;
        this.permits = new LimitedSemaphore(maxConcurrency, overflow == Overflow.WAIT); // fair: the tasks that wait are served in the order in which they arrived
        this.threads = threads != null ? threads : Executors.newThreadPerTaskExecutor(NamedDefaultThreadFactory.build(name, true));
    }

    @Override
    public void execute(Runnable task) {
        Objects.requireNonNull(task, "task");
        if (overflow == Overflow.REJECT) {
            executeOrReject(task);
        } else {
            executeAndWait(task);
        }
    }

    private void executeOrReject(Runnable task) {
        if (threads.isShutdown() || !permits.tryAcquire()) { // never waits for a permit: the caller is an event loop
            throw reject();
        }
        entered();
        submitted.increment();
        try {
            threads.execute(() -> run(task));
        } catch (Throwable ex) { // the executor was shut down after the check, or no thread can be started: the permit goes back
            submitted.decrement();
            left(false);
            if (ex instanceof RejectedExecutionException) {
                throw reject();
            }
            throw ex;
        }
    }

    private void executeAndWait(Runnable task) {
        if (threads.isShutdown()) {
            throw reject();
        }
        submitted.increment();
        try {
            threads.execute(() -> waitAndRun(task));
        } catch (Throwable ex) {
            submitted.decrement();
            if (ex instanceof RejectedExecutionException) {
                throw reject();
            }
            throw ex;
        }
    }

    private void waitAndRun(Runnable task) {
        try {
            permits.acquire(); // only this virtual thread waits
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt(); // shutdownNow(): the task that did not start is dropped, the thread ends with its status
            return;
        }
        if (stoppingNow) {
            // REF284-shutdownNow: shutdownNow() interrupts the threads one after the other. A task that ended at its interrupt gave its permit back, and this task got it before its own interrupt: it ran after
            // shutdownNow(). It did not start, it is dropped as the other tasks that wait: its permit goes to the next one, that does the same
            permits.release();
            return;
        }
        entered();
        run(task);
    }

    private void run(Runnable task) {
        Deadline deadline = null;
        if (taskTimeoutNanos > 0) { // REF284-NM1: the clock starts here, when the task runs, not while it waits for a permit
            deadline = new Deadline(this, Thread.currentThread(), System.nanoTime());
            DEADLINES.put(deadline.thread, deadline);
            startWatchdog();
        }
        try {
            task.run();
        } finally {
            if (deadline != null) {
                DEADLINES.remove(deadline.thread, deadline);
            }
            left(true); // the permit is released whatever the task does
        }
    }

    private static void startWatchdog() {
        if (!WATCHDOG_STARTED.get() && WATCHDOG_STARTED.compareAndSet(false, true)) {
            Thread.ofPlatform().daemon().name("BoundedVirtualThreadExecutor-deadline").start(BoundedVirtualThreadExecutor::watch);
        }
    }

    private static void watch() {
        while (true) {
            try {
                Thread.sleep(watchdogIntervalMillis);
                scan(System.nanoTime());
            } catch (InterruptedException ex) {
                // nobody interrupts the watchdog: if somebody does, it goes on (the tasks that run over their limit need it)
            } catch (Throwable ex) {
                // the watchdog must not end: the next round looks at the tasks again
            }
        }
    }

    /**
     * Interrupts the tasks that run for longer than the limit of their executor: once when they reach it, then every {@link #reinterruptMillis} while they do not end.
     */
    static void scan(long nowNanos) {
        long reinterruptNanos = TimeUnit.MILLISECONDS.toNanos(reinterruptMillis);
        for (Deadline deadline : DEADLINES.values()) {
            long limit = deadline.owner.taskTimeoutNanos;
            long elapsed = nowNanos - deadline.startNanos;
            if (limit <= 0 || elapsed < limit) {
                continue;
            }
            if (!deadline.expired) {
                deadline.expired = true;
                deadline.owner.timedOut.increment();
                deadline.owner.reportTimeout(deadline, elapsed);
            } else if (nowNanos - deadline.interruptedNanos < reinterruptNanos) {
                continue;
            }
            deadline.interruptedNanos = nowNanos;
            deadline.thread.interrupt();
        }
    }

    private void reportTimeout(Deadline deadline, long elapsedNanos) {
        long held = timeoutLogLimiter.tryAcquire();
        if (held < 0) {
            return;
        }
        StringBuilder sb = new StringBuilder(name).append(": a task has run for ").append(TimeUnit.NANOSECONDS.toMillis(elapsedNanos)).append(" ms, the limit is ")
                .append(TimeUnit.NANOSECONDS.toMillis(taskTimeoutNanos)).append(" ms: the thread ").append(deadline.thread).append(" is interrupted. It is at:");
        StackTraceElement[] stack = deadline.thread.getStackTrace();
        for (int i = 0; i < stack.length && i < 30; i++) {
            sb.append("\n\tat ").append(stack[i]);
        }
        if (held > 0) {
            sb.append("\n(").append(held).append(" more tasks have run over the limit since the last report)");
        }
        log.warn("{}", sb);
    }

    private void entered() {
        largest.accumulate(active.incrementAndGet());
    }

    private void left(boolean executed) {
        active.decrementAndGet();
        if (executed) {
            completed.increment();
        }
        permits.release();
    }

    private RejectedExecutionException reject() {
        rejected.increment();
        long held = rejectedLogLimiter.tryAcquire();
        if (held >= 0) {
            ExecutorStatus s = status();
            String msg = name + "[ Pool Size=" + s.pool() + " (queue=" + s.queue() + ", active=" + s.active() + ", core=" + s.core() + ", max=" + s.max() + ", largest=" + s.largest()
                    + "), Task=" + s.task() + " (completed: " + s.completed() + "), Executor status:(isShutdown:" + isShutdown() + ", isTerminated:" + isTerminated() + ")]";
            log.warn(held == 0 ? msg : msg + " (" + held + " more tasks were rejected since the last report)");
        }
        return new RejectedExecutionException(name + " rejected a task: max=" + maxConcurrency + ", isShutdown=" + isShutdown());
    }

    /**
     * Changes the limit (a reload of the configuration): the tasks that run are not touched, a lower limit is reached when enough of them are done.
     */
    public synchronized void setMaxConcurrency(int newMaxConcurrency) {
        if (newMaxConcurrency < 1) {
            throw new IllegalArgumentException("maxConcurrency must be positive: " + newMaxConcurrency);
        }
        int delta = newMaxConcurrency - maxConcurrency;
        if (delta > 0) {
            permits.release(delta);
        } else if (delta < 0) {
            permits.reduce(-delta);
        }
        maxConcurrency = newMaxConcurrency;
    }

    public int getMaxConcurrency() {
        return maxConcurrency;
    }

    /**
     * REF284-NM1: sets the longest time that a task may run. A task that runs for longer is flagged, see {@link #isCurrentTaskTimedOut()}, and its thread is interrupted every {@code reinterruptMillis} until the
     * task ends. A reload of the configuration changes the limit of the tasks that run too, when they started under a limit: a task that started while there was none is not registered (that costs nothing), and is
     * not under a limit that is set afterwards.
     *
     * @param timeout 0 = no limit
     */
    public void setTaskTimeout(long timeout, TimeUnit unit) {
        if (timeout < 0) {
            throw new IllegalArgumentException("timeout must not be negative: " + timeout);
        }
        taskTimeoutNanos = unit.toNanos(timeout);
    }

    /**
     * @return the longest time that a task may run, 0 = no limit
     */
    public long getTaskTimeout(TimeUnit unit) {
        return unit.convert(taskTimeoutNanos, TimeUnit.NANOSECONDS);
    }

    /**
     * @return the number of the tasks that have run over their limit
     */
    public long getTimedOutCount() {
        return timedOut.sum();
    }

    /**
     * REF284-NM1: for the code that handles the failure of a task (the exception handler of a server): the exception that it got is most likely the interrupt of {@link #setTaskTimeout}, so it
     * answers with a timeout, and not with the failure of the thing that the interrupt cut short (an error with an alert for the operator).
     *
     * @return true when the task that runs in the current thread was started by an executor that has a limit, and has run over it
     */
    public static boolean isCurrentTaskTimedOut() {
        if (DEADLINES.isEmpty()) {
            return false;
        }
        Deadline deadline = DEADLINES.get(Thread.currentThread());
        return deadline != null && deadline.expired;
    }

    /**
     * @return the tasks that run under a limit, in all the executors (for the tests: nothing is left behind when the tasks end)
     */
    static int runningWithLimit() {
        return DEADLINES.size();
    }

    public Overflow getOverflow() {
        return overflow;
    }

    public String getName() {
        return name;
    }

    /**
     * @return the tasks that run
     */
    public int getActiveCount() {
        return Math.max(0, active.get());
    }

    /**
     * @return the tasks that wait for a permit, always 0 for {@link Overflow#REJECT}
     */
    public int getWaitingCount() {
        return overflow == Overflow.WAIT ? permits.getQueueLength() : 0;
    }

    /**
     * @return the permits that are free: the limit minus the tasks that run, below 0 while the limit was lowered under tasks that run
     */
    public int getAvailablePermits() {
        return permits.availablePermits();
    }

    /**
     * A look at the limit, for a caller that wants to turn a request away before it spends anything on it (a request that is going to be answered with 429 does not need its body decoded): it takes no permit and
     * never waits. It is a snapshot, {@link #execute} stays the authority: a permit may be taken or given back right after it.
     *
     * @return true when a task that is executed now is rejected because no permit is free, always false for {@link Overflow#WAIT} (it never rejects)
     */
    public boolean isSaturated() {
        return overflow == Overflow.REJECT && permits.availablePermits() <= 0;
    }

    public long getRejectedCount() {
        return rejected.sum();
    }

    public ExecutorStatus status() {
        long running = getActiveCount();
        long waiting = getWaitingCount();
        return new ExecutorStatus(running, waiting, running + waiting, 0, maxConcurrency, largest.get(), submitted.sum(), completed.sum());
    }

    @Override
    public void shutdown() {
        threads.shutdown();
    }

    /**
     * The tasks are not queued, they are threads: they are interrupted, the list that is returned is empty (the tasks that wait for a permit are dropped). REF284-shutdownNow: a task that waits is not started
     * after this call, also when it gets a permit before its thread is interrupted (the permit of a task that ended at its interrupt).
     */
    @Override
    public List<Runnable> shutdownNow() {
        stoppingNow = true; // before the interrupts
        return threads.shutdownNow();
    }

    @Override
    public boolean isShutdown() {
        return threads.isShutdown();
    }

    @Override
    public boolean isTerminated() {
        return threads.isTerminated();
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        return threads.awaitTermination(timeout, unit);
    }

    @Override
    public String toString() {
        return name + "[maxConcurrency=" + maxConcurrency + ", active=" + getActiveCount() + ", waiting=" + getWaitingCount() + ", overflow=" + overflow + (isShutdown() ? ", shutdown" : "") + "]";
    }
}
