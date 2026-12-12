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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;


/**
 * REF283-V5-03: throttles the failed logins, in the memory of this node (override
 * {@link BootAuthenticator#loginThrottle()} to share the counters between the nodes of a cluster).
 * <p>
 * Two counters are kept, a counter that reaches its limit locks its key for a time that doubles with every following lock (up to the maximum),
 * a successful login of the user clears the counter of the user and the address:
 * <ul>
 * <li>per user name + address: a guessed password of one account</li>
 * <li>per address: a password spraying over many accounts</li>
 * </ul>
 * A lock does not tell whether the user exists. Locking a (user name, address) pair only, not the user name,
 * keeps an attacker from locking the account of a user who logs in from another address; the address is the TCP peer, behind a reverse proxy
 * it is the address of the proxy (the framework never trusts X-Forwarded-For), raise or turn off the per-address limit there.
 * <p>
 * REF283-V6-01: an attempt reserves its place when it starts ({@link #begin}): the failures that are counted and the attempts that are still running never exceed the limit, so a burst
 * of parallel guesses cannot get more than the limit through before the first failure is counted. Every attempt that was let through has to end with exactly one of
 * {@link #failure}, {@link #success} or {@link #release}.
 * <p>
 * REF283-V6-02: the key of a user name is {@link SecurityUtil#normalizeLoginName(String)} of it, so the spellings that the directory reads as one name (case, full-width letters, zero width characters,
 * the characters that are removed from the search filter) share one counter; {@link BootAuthenticator} passes an IPv4 address, or the /64 prefix of an IPv6 address (the addresses of one /64 are one client).
 * The number of the tracked keys is limited: an entry that is not locked is removed when it has not been used for the window (or for the maximum lock time if that is longer), and when the table is full
 * the entries that were not used for the longest time are dropped, so a new key is always tracked, a flood of failed logins cannot fill the table to get its guesses uncounted.
 */
public class LoginThrottle {


    protected static final DeferredLog log = DeferredLog.of(LoginThrottle.class);


    /**
     * a longer user name is cut, the key of a counter must not be as long as the attacker likes
     */
    protected static final int MAX_NAME_LENGTH = 128;


    protected static final long SWEEP_INTERVAL_MS = 10_000;


    /**
     * REF283-V6-01: the Retry-After of an attempt that is refused only because the attempts of its key that are still running use up the limit
     */
    protected static final long IN_FLIGHT_RETRY_MS = 1000;


    /**
     * REF283-V6-02: a full table drops 1/EVICT_FRACTION of its size at once, so the table is not scanned for every new key
     */
    protected static final int EVICT_FRACTION = 16;


    protected static final long FULL_WARN_INTERVAL_MS = 60_000;


    /**
     * REF283-V6-02: added to the eviction order of a locked entry, so that it comes after every entry that is not locked
     */
    private static final long LOCKED_ORDER = Long.MAX_VALUE / 2;


    protected final int maxFailuresPerUser;
    protected final int maxFailuresPerAddress;
    protected final long windowMs;
    protected final long lockMs;
    protected final long maxLockMs;
    protected final int maxEntries;
    protected final LongSupplier clock;


    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final AtomicLong nextSweepTs = new AtomicLong(0);
    private final AtomicLong nextFullWarnTs = new AtomicLong(0);
    private final Object evictionLock = new Object();


    private record Candidate(String key, long order) {
    }


    private static final class Entry {
        private int failures;
        private int inFlight; // REF283-V6-01: the attempts that were let through and have not ended yet
        private long windowStart;
        private long lockedUntil;
        private int locks;
        private long lastTouch;


        private synchronized long remainingLockMs(long now) {
            return lockedUntil > now ? lockedUntil - now : 0;
        }


        /**
         * REF283-V6-02: the order in which the entries are given up when the table is full, the smallest first: the entries that are not locked, the one that was not used for the longest time first,
         * then the entries whose lock ends first
         *
         * @return -1 if the entry must be kept, an attempt of it is running
         */
        private synchronized long evictionOrder(long now) {
            if (inFlight > 0) {
                return -1;
            }
            return lockedUntil > now ? LOCKED_ORDER + lockedUntil : lastTouch;
        }


        /**
         * REF283-V6-01: reserves an attempt. The attempts that are still running count like the failures that may still come, so the failures and the running attempts never exceed max.
         *
         * @return 0 if the attempt is reserved, otherwise the milliseconds to wait: the rest of the lock, or IN_FLIGHT_RETRY_MS when only the running attempts use up the limit
         */
        private synchronized long reserve(long now, int max, long windowMs) {
            if (lockedUntil > now) {
                return lockedUntil - now;
            }
            if (now - windowStart > windowMs) {
                failures = 0;
                windowStart = now;
            }
            if (failures + inFlight >= max) {
                return IN_FLIGHT_RETRY_MS;
            }
            inFlight++;
            lastTouch = now;
            return 0;
        }


        /**
         * the attempt ended without a verdict (the directory is down, an error): nothing is counted, its reservation is given back
         *
         * @return true if the entry still holds something, false if it can be removed
         */
        private synchronized boolean release(long now) {
            lastTouch = now;
            if (inFlight > 0) {
                inFlight--;
            }
            return isUsed(now);
        }


        /**
         * a successful login: the failures of the key start again, the attempts that are still running keep their reservation
         *
         * @return true if the entry still holds something, false if it can be removed
         */
        private synchronized boolean success(long now) {
            lastTouch = now;
            if (inFlight > 0) {
                inFlight--;
            }
            failures = 0;
            locks = 0;
            lockedUntil = 0;
            windowStart = now;
            return isUsed(now);
        }


        private boolean isUsed(long now) {
            return inFlight > 0 || failures > 0 || locks > 0 || lockedUntil > now;
        }


        /**
         * @return the lock time in ms when this failure starts a lock, otherwise 0
         */
        private synchronized long failure(long now, int max, long windowMs, long lockMs, long maxLockMs) {
            lastTouch = now;
            if (inFlight > 0) {
                inFlight--; // REF283-V6-01: the attempt ended
            }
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
     * @param maxEntries            the maximum number of the tracked keys, when the table is full the keys that were not used for the longest time are dropped (REF283-V6-02)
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
     * Only looks, it does not reserve an attempt, so it cannot decide on a login: use {@link #begin(String, String)} for that.
     *
     * @return 0 if the user name and the address are not locked, otherwise the milliseconds until they can try again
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
     * REF283-V6-01: a login attempt starts. The attempt reserves its place at the counter of the user name + address and at the counter of the address, so the failures that are counted
     * and the attempts that are still running never exceed the limits: a burst of parallel guesses cannot get more than the limit through before the first failure is counted.
     * Every attempt that was let through (the result is 0) has to end with exactly one of {@link #failure}, {@link #success} or {@link #release}.
     *
     * @return 0 if the login may be tried and the attempt is reserved, otherwise the milliseconds until the user name or the address can try again, nothing is reserved
     */
    public long begin(String username, String address) {
        if (!isEnabled()) {
            return 0;
        }
        long now = clock.getAsLong();
        String uKey = maxFailuresPerUser > 0 ? userKey(username, address) : null;
        String aKey = maxFailuresPerAddress > 0 ? addressKey(address) : null;
        if (uKey != null) {
            long wait = reserve(uKey, maxFailuresPerUser, now);
            if (wait > 0) {
                return wait;
            }
        }
        if (aKey != null) {
            long wait = reserve(aKey, maxFailuresPerAddress, now);
            if (wait > 0) {
                if (uKey != null) {
                    giveBack(uKey, now); // the attempt is refused as a whole
                }
                return wait;
            }
        }
        return 0;
    }


    /**
     * REF283-V6-01: the attempt ended without a verdict (the directory is down, an error): nothing is counted, its reservation is given back
     */
    public void release(String username, String address) {
        if (!isEnabled()) {
            return;
        }
        long now = clock.getAsLong();
        if (maxFailuresPerUser > 0) {
            giveBack(userKey(username, address), now);
        }
        if (maxFailuresPerAddress > 0) {
            giveBack(addressKey(address), now);
        }
    }


    /**
     * count a failed login (a wrong password or an unknown user name), it also ends the attempt that was started with {@link #begin}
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
     * a successful login clears the counter of the user name and the address, the counter of the address stays (a valid account of the attacker must not reset it);
     * it also ends the attempt that was started with {@link #begin}
     */
    public void success(String username, String address) {
        if (!isEnabled()) {
            return;
        }
        long now = clock.getAsLong();
        if (maxFailuresPerUser > 0) {
            entries.computeIfPresent(userKey(username, address), (k, e) -> e.success(now) ? e : null);
        }
        if (maxFailuresPerAddress > 0) {
            giveBack(addressKey(address), now);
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
        long[] started = new long[1];
        if (!entries.containsKey(key) && !hasRoomFor(now)) {
            return; // every entry has an attempt that is running (begin() refuses the new keys then): only a caller that did not call begin() gets here, the failure cannot be counted
        }
        entries.compute(key, (k, e) -> {
            Entry entry = e == null ? new Entry() : e;
            started[0] = entry.failure(now, max, windowMs, lockMs, maxLockMs);
            return entry;
        });
        long lock = started[0];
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
        for (String key : entries.keySet()) {
            entries.computeIfPresent(key, (k, e) -> e.isIdle(now, idleMs) ? null : e); // atomic: an entry that was just reserved is not removed
        }
    }


    /**
     * REF283-V6-01
     *
     * @return 0 if the attempt is reserved at the key, otherwise the milliseconds to wait
     */
    private long reserve(String key, int max, long now) {
        if (!entries.containsKey(key) && !hasRoomFor(now)) {
            return IN_FLIGHT_RETRY_MS; // REF283-V6-02: every entry has an attempt that is running: a key is never left untracked, the attempt is refused for a moment
        }
        long[] wait = new long[1];
        entries.compute(key, (k, e) -> {
            Entry entry = e == null ? new Entry() : e;
            wait[0] = entry.reserve(now, max, windowMs);
            return e == null && wait[0] > 0 ? null : entry;
        });
        return wait[0];
    }


    private void giveBack(String key, long now) {
        entries.computeIfPresent(key, (k, e) -> e.release(now) ? e : null);
    }


    /**
     * REF283-V6-02: the table is full. A new key is never left untracked (an attacker could fill the table, and then guess without being counted): the entries that have no attempt running are dropped,
     * those that are not locked first, the one that was not used for the longest time first, then the locks that end first. A part of the table goes at once so that the table is not scanned for every new key.
     * To keep the whole table locked, an attacker needs the failed logins that start a lock for every key of it, and he gets only the locks that were about to end earlier.
     *
     * @return false only when every entry has an attempt that is running
     */
    private boolean hasRoomFor(long now) {
        if (entries.size() < maxEntries) {
            return true;
        }
        synchronized (evictionLock) { // one thread makes the room, the others find it made
            if (entries.size() < maxEntries) {
                return true;
            }
            sweep(now, true);
            return entries.size() < maxEntries || evict(now);
        }
    }


    private boolean evict(long now) {
        List<Candidate> candidates = new ArrayList<>(entries.size());
        for (Map.Entry<String, Entry> me : entries.entrySet()) {
            long order = me.getValue().evictionOrder(now);
            if (order >= 0) {
                candidates.add(new Candidate(me.getKey(), order));
            }
        }
        candidates.sort(Comparator.comparingLong(Candidate::order));
        final int wanted = Math.max(1, maxEntries / EVICT_FRACTION);
        int dropped = 0;
        int droppedLocks = 0;
        for (Candidate c : candidates) {
            boolean[] removed = new boolean[1];
            entries.computeIfPresent(c.key(), (k, e) -> {
                if (e.evictionOrder(now) == c.order()) { // not used, locked or reserved since it was looked at
                    removed[0] = true;
                    return null;
                }
                return e;
            });
            if (removed[0]) {
                dropped++;
                if (c.order() >= LOCKED_ORDER) {
                    droppedLocks++;
                }
                if (dropped >= wanted) {
                    break;
                }
            }
        }
        if (dropped == 0) {
            warnTableFull(now, "login throttle: the table of {} keys is full of logins that are running, a new login is refused for a moment");
        } else if (droppedLocks > 0) {
            warnTableFull(now, "login throttle: the table of {} keys is full of locked keys, the locks that end first were released: a distributed attack on the logins?");
        } else {
            warnTableFull(now, "login throttle: the table of {} keys is full, the keys that were not used for the longest time were dropped: a flood of failed logins from many addresses or user names, "
                    + "or the table is too small for this node (login.throttle.maxEntries)");
        }
        return dropped > 0;
    }


    private void warnTableFull(long now, String message) {
        long next = nextFullWarnTs.get();
        if (now >= next && nextFullWarnTs.compareAndSet(next, now + FULL_WARN_INTERVAL_MS)) {
            log.warn(message, maxEntries);
        }
    }


    private static String truncate(String s) {
        return s.length() > MAX_NAME_LENGTH ? s.substring(0, MAX_NAME_LENGTH) : s;
    }


    private static String userKey(String username, String address) {
        return "u\u0000" + truncate(SecurityUtil.normalizeLoginName(username)) + "\u0000" + address; // REF283-V6-02
    }


    private static String addressKey(String address) {
        return "a\u0000" + address;
    }
}

