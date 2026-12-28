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

import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.LongAdder;

/**
 * REF284-NM1: the most things (connections, calls) of one kind that are in use at the same time. It never waits: {@link #tryAcquire()} fails at once when the limit is reached, so a dependency that does not
 * answer can keep at most this many of the callers (and what they hold: a thread, a connection), the others fail at once and the rest of the application is not touched.
 * <p>
 * The limit can be changed while the permits are in use ({@link #setLimit}): a lower limit is reached when enough of them are given back. Every {@code tryAcquire()} that succeeded is followed by exactly one
 * {@link #release()}.
 */
public final class ConcurrencyLimiter {

    /**
     * a semaphore whose permits can be taken away
     */
    private static final class LimitedSemaphore extends Semaphore {

        private static final long serialVersionUID = 1L;

        LimitedSemaphore(int permits) {
            super(permits);
        }

        void reduce(int reduction) {
            reducePermits(reduction);
        }
    }

    private final String name;
    private final LimitedSemaphore permits;
    private volatile int limit;
    private final LongAdder rejected = new LongAdder();

    /**
     * @param name  for the messages
     * @param limit the most permits that are in use at the same time, at least 1 ({@link Integer#MAX_VALUE} = no limit)
     */
    public ConcurrencyLimiter(String name, int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        this.name = name;
        this.limit = limit;
        this.permits = new LimitedSemaphore(limit);
    }

    /**
     * @return true when a permit was taken, it must be given back with {@link #release()}. false when the limit is reached (counted in {@link #getRejectedCount()}), it never waits
     */
    public boolean tryAcquire() {
        if (permits.tryAcquire()) {
            return true;
        }
        rejected.increment();
        return false;
    }

    /**
     * Gives back the permit that {@link #tryAcquire()} took
     */
    public void release() {
        permits.release();
    }

    /**
     * Changes the limit: the permits that are in use are not touched, a lower limit is reached when enough of them are given back.
     */
    public synchronized void setLimit(int newLimit) {
        if (newLimit < 1) {
            throw new IllegalArgumentException("limit must be positive: " + newLimit);
        }
        int delta = newLimit - limit;
        if (delta > 0) {
            permits.release(delta);
        } else if (delta < 0) {
            permits.reduce(-delta);
        }
        limit = newLimit;
    }

    public int getLimit() {
        return limit;
    }

    /**
     * @return the permits that are in use
     */
    public int getInUse() {
        return Math.max(0, limit - permits.availablePermits());
    }

    /**
     * @return how many times {@link #tryAcquire()} found the limit reached
     */
    public long getRejectedCount() {
        return rejected.sum();
    }

    public String getName() {
        return name;
    }

    @Override
    public String toString() {
        return name + "[limit=" + limit + ", inUse=" + getInUse() + ", rejected=" + getRejectedCount() + "]";
    }
}
