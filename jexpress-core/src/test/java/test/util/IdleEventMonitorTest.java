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

package test.util;


import org.summerboot.jexpress.boot.lifecycle.app.IdleEventMonitor;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class IdleEventMonitorTest {
    // Helper method to create a test monitor with a dynamic threshold
    private IdleEventMonitor createTestMonitor(String name, AtomicLong intervalMillis) {
        return new IdleEventMonitor(name) {
            @Override
            public long getIdleIntervalMillis() {
                return intervalMillis.get();
            }
        };
    }

    @AfterMethod
    public void tearDown() {
        // Ensure all test monitors are cleaned up after each test method
        IdleEventMonitor.stopAll();
    }

    @Test
    public void testOnIdleTriggeredAfterThreshold() throws Exception {
        AtomicLong threshold = new AtomicLong(100); // 100ms idle threshold
        IdleEventMonitor monitor = createTestMonitor("BasicIdleTest", threshold);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger idleCount = new AtomicInteger(0);

        IdleEventMonitor.start(monitor, m -> {
            idleCount.incrementAndGet();
            latch.countDown();
        });

        // Wait up to 500ms for the 100ms idle event to fire
        assertTrue(latch.await(500, TimeUnit.MILLISECONDS), "Idle event should be triggered within 500ms");
        assertEquals(idleCount.get(), 1);
    }

    @Test
    public void testOnCallPreventsIdleTrigger() throws Exception {
        AtomicLong threshold = new AtomicLong(150); // 150ms idle threshold
        IdleEventMonitor monitor = createTestMonitor("KeepAliveTest", threshold);

        AtomicInteger idleCount = new AtomicInteger(0);
        IdleEventMonitor.start(monitor, m -> idleCount.incrementAndGet());

        // Simulate incoming calls every 60ms for 300ms total (well over the 150ms threshold)
        for (int i = 0; i < 5; i++) {
            Thread.sleep(60);
            monitor.resetIdleTimer("tx-" + i);
        }

        // Since calls arrived within every 150ms window, onIdle must NOT have fired
        assertEquals(idleCount.get(), 0, "Idle event should not trigger while active calls arrive");
        assertTrue(monitor.getLastTransactionId().contains("tx-4"));

        // Stop sending calls and wait for idle timeout to finally trigger
        Thread.sleep(200);
        assertTrue(idleCount.get() >= 1, "Idle event should trigger after calls stop");
    }

    @Test
    public void testPauseAndResume() throws Exception {
        AtomicLong threshold = new AtomicLong(100);
        IdleEventMonitor monitor = createTestMonitor("PauseResumeTest", threshold);

        AtomicInteger idleCount = new AtomicInteger(0);
        IdleEventMonitor.start(monitor, m -> idleCount.incrementAndGet());

        // Immediately pause before the first 100ms expires
        Thread.sleep(20);
        IdleEventMonitor.pause(monitor);

        // Wait 250ms while paused; no idle events should fire
        Thread.sleep(250);
        assertEquals(idleCount.get(), 0, "No idle events should fire while paused");

        // Resume monitoring; timer resets and should fire ~100ms later
        IdleEventMonitor.resume(monitor);
        Thread.sleep(150);
        assertTrue(idleCount.get() >= 1, "Idle event should fire after resuming");
    }

    @Test
    public void testStopPreventsFurtherTriggers() throws Exception {
        AtomicLong threshold = new AtomicLong(80);
        IdleEventMonitor monitor = createTestMonitor("StopTest", threshold);

        AtomicInteger idleCount = new AtomicInteger(0);
        IdleEventMonitor.start(monitor, m -> idleCount.incrementAndGet());

        // Wait for first trigger
        Thread.sleep(120);
        assertEquals(idleCount.get(), 1);

        // Stop the monitor permanently
        IdleEventMonitor.stop(monitor);

        // Wait another 200ms; count must remain 1
        Thread.sleep(200);
        assertEquals(idleCount.get(), 1, "Stopped monitor must not fire again");
    }

    @Test
    public void testHighConcurrencyOnCallSafety() throws Exception {
        AtomicLong threshold = new AtomicLong(120);
        IdleEventMonitor monitor = createTestMonitor("ConcurrencyTest", threshold);

        AtomicInteger idleCount = new AtomicInteger(0);
        IdleEventMonitor.start(monitor, m -> idleCount.incrementAndGet());

        int threadCount = 10;
        try (ExecutorService executor = Executors.newFixedThreadPool(threadCount)) {
            // Blast concurrent onCall() updates across 10 threads for 250ms
            long endTime = System.currentTimeMillis() + 250;
            for (int t = 0; t < threadCount; t++) {
                final int threadId = t;
                executor.submit(() -> {
                    int seq = 0;
                    while (System.currentTimeMillis() < endTime) {
                        monitor.resetIdleTimer("t" + threadId + "-" + (seq++));
                        try {
                            Thread.sleep(10);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                    }
                });
            }
            executor.shutdown();
            assertTrue(executor.awaitTermination(1, TimeUnit.SECONDS));
        }

        // Double-check locking and atomic snapshot should prevent any false triggers during high load
        assertEquals(idleCount.get(), 0, "No false idle events should occur under high concurrent load");
    }
}
