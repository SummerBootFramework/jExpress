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
package org.summerboot.jexpress.security.auth;

import org.summerboot.jexpress.boot.config.DeferredLog;
import org.summerboot.jexpress.security.SecurityUtil;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * REF283-V5-03: throttles the failed logins, in the memory of this node (override
 * {@link BootAuthenticator#loginThrottle()} to share the counters between the nodes of a cluster).
 * <p>
 * Two counters are kept, a counter that reaches its limit locks its key for a time that doubles with every following lock
 * (up to the maximum), a successful login of the user clears the counter of the user and the address:
 * <ul>
 * <li>per user name + address: a guessed password of one account</li>
 * <li>per address: a password spraying over many accounts</li>
 * </ul>
 * A lock does not tell whether the user exists, the key is the name as it is submitted. Locking a (user name, address) pair only, not the user name,
 * keeps an attacker from locking the account of a user who logs in from another address; the address is the TCP peer, behind a reverse proxy
 * it is the address of the proxy (the framework never trusts X-Forwarded-For), raise or turn off the per-address limit there.
 * The number of the tracked keys is limited, an entry that is not locked is removed when it has not been used for the window.
 */
public class LoginThrottle {

    protected static final DeferredLog log = DeferredLog.of(LoginThrottle.class);

    /**
     * a longer user name is cut, the key of a counter must not be as long as the attacker likes
     */
    protected static final int MAX_NAME_LENGTH = 128;

    protected static final long SWEEP_INTERVAL_MS = 10_000;

    protected final int maxFailuresPerUser;
    protected final int maxFailuresPerAddress;
    protected final long windowMs;
    protected final long lockMs;
    protected final long maxLockMs;
    protected final int maxEntries;
    protected final LongSupplier clock;

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final AtomicLong nextSweepTs = new AtomicLong(0);

    private static final class Entry {
        private int failures;
        private long windowStart;
        private long lockedUntil;
        private int locks;
        private long lastTouch;

        private synchronized long remainingLockMs(long now) {
            return lockedUntil > now ? lockedUntil - now : 0;
        }

        /**
         * @return the lock time in ms when this failure starts a lock, otherwise 0
         */
        private synchronized long failure(long now, int max, long windowMs, long lockMs, long maxLockMs) {
            lastTouch = now;
            if (lockedUntil > now) {
                return 0;
            }
            if (now - windowStart > windowMs) {
                failures = 0;
                windowStart = now;
            }
            failures++;
            if (failures < max) {
                return 0;
            }
            long lock = Math.min(maxLockMs, lockMs << Math.min(locks, 20));
            locks++;
            lockedUntil = now + lock;
            failures = 0;
            windowStart = now;
            return lock;
        }

        private synchronized boolean isIdle(long now, long idleMs) {
            return lockedUntil <= now && now - lastTouch > idleMs;
        }
    }

    /**
     * @param maxFailuresPerUser    the failures of one user name from one address within the window that lock them, 0 = no limit
     * @param maxFailuresPerAddress the failures from one address within the window that lock it, 0 = no limit
     * @param windowMs              the time in which the failures are counted
     * @param lockMs                the first lock time, it doubles for every following lock of the same key
     * @param maxLockMs             the maximum lock time
     * @param maxEntries            the maximum number of the tracked keys, a key that does not fit in is not tracked
     */
    public LoginThrottle(int maxFailuresPerUser, int maxFailuresPerAddress, long windowMs, long lockMs, long maxLockMs, int maxEntries) {
        this(maxFailuresPerUser, maxFailuresPerAddress, windowMs, lockMs, maxLockMs, maxEntries, System::currentTimeMillis);
    }

    protected LoginThrottle(int maxFailuresPerUser, int maxFailuresPerAddress, long windowMs, long lockMs, long maxLockMs, int maxEntries, LongSupplier clock) {
        this.maxFailuresPerUser = Math.max(maxFailuresPerUser, 0);
        this.maxFailuresPerAddress = Math.max(maxFailuresPerAddress, 0);
        this.windowMs = Math.max(windowMs, 1);
        this.lockMs = Math.max(lockMs, 1);
        this.maxLockMs = Math.max(maxLockMs, this.lockMs);
        this.maxEntries = Math.max(maxEntries, 1);
        this.clock = clock;
    }

    public boolean isEnabled() {
        return maxFailuresPerUser > 0 || maxFailuresPerAddress > 0;
    }

    /**
     * @return 0 if the login may be tried, otherwise the milliseconds until the user name or the address can try again
     */
    public long check(String username, String address) {
        if (!isEnabled()) {
            return 0;
        }
        long now = clock.getAsLong();
        long wait = 0;
        if (maxFailuresPerUser > 0) {
            wait = Math.max(wait, remaining(userKey(username, address), now));
        }
        if (maxFailuresPerAddress > 0) {
            wait = Math.max(wait, remaining(addressKey(address), now));
        }
        return wait;
    }

    /**
     * count a failed login (a wrong password or an unknown user name)
     */
    public void failure(String username, String address) {
        if (!isEnabled()) {
            return;
        }
        long now = clock.getAsLong();
        if (maxFailuresPerUser > 0) {
            countFailure(userKey(username, address), maxFailuresPerUser, now, "user", username, address);
        }
        if (maxFailuresPerAddress > 0) {
            countFailure(addressKey(address), maxFailuresPerAddress, now, "address", null, address);
        }
    }

    /**
     * a successful login clears the counter of the user name and the address, the counter of the address stays (a valid account of the attacker must not reset it)
     */
    public void success(String username, String address) {
        if (maxFailuresPerUser > 0) {
            entries.remove(userKey(username, address));
        }
    }

    /**
     * @return the number of the tracked keys
     */
    public int size() {
        return entries.size();
    }

    private long remaining(String key, long now) {
        Entry e = entries.get(key);
        return e == null ? 0 : e.remainingLockMs(now);
    }

    private void countFailure(String key, int max, long now, String type, String username, String address) {
        Entry e = entries.get(key);
        if (e == null) {
            if (entries.size() >= maxEntries) {
                sweep(now, true);
                if (entries.size() >= maxEntries) {
                    return; // full of locked or recent keys: a new key is not tracked, nothing is evicted
                }
            }
            e = entries.computeIfAbsent(key, k -> new Entry());
        }
        long lock = e.failure(now, max, windowMs, lockMs, maxLockMs);
        if (lock > 0) {
            log.warn("login throttled: {} locked for {} seconds after {} failed logins, user={}, address={}", type, lock / 1000, max,
                    username == null ? "*" : SecurityUtil.sanitizeCRLF(truncate(username)), SecurityUtil.sanitizeCRLF(address)); // CWE-117 False Positive prove
        }
        sweep(now, false);
    }

    private void sweep(long now, boolean force) {
        long next = nextSweepTs.get();
        if (!force && (now < next || !nextSweepTs.compareAndSet(next, now + SWEEP_INTERVAL_MS))) {
            return;
        }
        long idleMs = Math.max(windowMs, maxLockMs);
        entries.entrySet().removeIf(en -> en.getValue().isIdle(now, idleMs));
    }

    private static String truncate(String s) {
        return s.length() > MAX_NAME_LENGTH ? s.substring(0, MAX_NAME_LENGTH) : s;
    }

    private static String userKey(String username, String address) {
        String name = username == null ? "" : truncate(username.trim()).toLowerCase(Locale.ROOT);
        return "u\u0000" + name + "\u0000" + address;
    }

    private static String addressKey(String address) {
        return "a\u0000" + address;
    }
}
