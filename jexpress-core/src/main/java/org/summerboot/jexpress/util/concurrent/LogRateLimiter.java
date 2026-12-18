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

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * REF284-C2: lets one log line through per interval, and counts what it holds back. A server that rejects the requests above its limit (429, a connection that is refused) must not
 * write a log entry for every one of them: a flood that is above the limit would then cost more in the logging than the rejection saves.
 * <pre>
 * long held = LIMITER.tryAcquire();
 * if (held >= 0) {
 *     log.warn("... (" + held + " more since the last one)");
 * }
 * </pre>
 * It is thread-safe and lock-free.
 */
public final class LogRateLimiter {

    private final long intervalNanos;
    private final AtomicLong next;
    private final AtomicLong held = new AtomicLong();

    public LogRateLimiter(long interval, TimeUnit unit) {
        this.intervalNanos = Math.max(0, unit.toNanos(interval));
        this.next = new AtomicLong(System.nanoTime() - 1); // the first one is never held back
    }

    /**
     * @return -1 if this log has to be held back (it is counted), otherwise the number of logs that were held back since the last one that was let through
     */
    public long tryAcquire() {
        long now = System.nanoTime();
        long n = next.get();
        if (now - n >= 0 && next.compareAndSet(n, now + intervalNanos)) {
            return held.getAndSet(0);
        }
        held.incrementAndGet();
        return -1;
    }
}
