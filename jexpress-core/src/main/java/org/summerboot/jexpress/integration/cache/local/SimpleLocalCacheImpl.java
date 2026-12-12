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
package org.summerboot.jexpress.integration.cache.local;

import com.google.inject.Singleton;
import org.summerboot.jexpress.api.cache.SimpleLocalCache;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * @param <K>
 * @param <V>
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
@Singleton
public class SimpleLocalCacheImpl<K, V> implements SimpleLocalCache<K, V> {

    /**
     * REF283-V5-01: the expired entries are removed by a full scan at most once per this interval, every get() used to scan the whole map (O(n) per request)
     */
    protected static final long SWEEP_INTERVAL_MS = 1000;

    protected final Map<Object, CacheEntity<V>> debouncingData = new ConcurrentHashMap<>();

    /**
     * REF283-V5-01: soft limit of the number of entries, 0 (default) = unlimited
     */
    protected final int maxEntries;

    private final AtomicLong nextSweepTs = new AtomicLong(0);

    public SimpleLocalCacheImpl() {
        this(0);
    }

    /**
     * @param maxEntries REF283-V5-01: when the cache is full a new key is not cached (nothing is evicted, so a flood of new keys cannot push out the existing entries);
     *                   a key that is already cached is always updated. 0 or negative = unlimited
     */
    public SimpleLocalCacheImpl(int maxEntries) {
        this.maxEntries = Math.max(maxEntries, 0);
    }

    protected void evict() {
        evict(System.currentTimeMillis());
    }

    protected void evict(long targetTime) {
        debouncingData.keySet().forEach(key -> {
            CacheEntity<V> ce = debouncingData.get(key);
            if (ce != null && ce.isExpiredWhen(targetTime)) {
                if (ce.isKeepEvicted()) {
                    ce.setEvicted(true);
                } else {
                    debouncingData.remove(key);
                }
            }
        });
    }

    /**
     * REF283-V5-01: evict() at most once per {@link #SWEEP_INTERVAL_MS}, the entry that is read is checked on its own (see getWithEvicted)
     */
    protected void evictIfDue() {
        long now = System.currentTimeMillis();
        long next = nextSweepTs.get();
        if (now >= next && nextSweepTs.compareAndSet(next, now + SWEEP_INTERVAL_MS)) {
            evict(now);
        }
    }

    /**
     * @param key
     * @param value
     * @param ttlMilliseconds
     */
    @Override
    public void put(K key, V value, Long ttlMilliseconds) {
        store(key, new CacheEntity<>(value, ttlMilliseconds, false));
    }

    @Override
    public void putAndKeepEvicted(K key, V value, Long ttlMilliseconds) {
        store(key, new CacheEntity<>(value, ttlMilliseconds, true));
    }

    /**
     * REF283-V5-01
     *
     * @return false if the cache is full and the key is new, the entry is not cached
     */
    protected boolean store(K key, CacheEntity<V> entity) {
        if (maxEntries > 0 && debouncingData.size() >= maxEntries && !debouncingData.containsKey(key)) {
            evictIfDue();
            if (debouncingData.size() >= maxEntries) {
                return false;
            }
        }
        debouncingData.put(key, entity);
        return true;
    }

    /**
     * @param key
     * @return
     */
    @Override
    public V get(K key) {
        CacheEntity<V> ce = getWithEvicted(key);
        if (ce == null) {
            return null;
        }
        //System.out.println("ttl left=" + (e.getTtlSec() - now));
        if (ce.isExpiredWhen(System.currentTimeMillis())) {
            return null;
        }
        return ce.getValue();
    }

    @Override
    public CacheEntity<V> getWithEvicted(K key) {
        if (key == null) {
            return null;
        }
        evictIfDue();
        CacheEntity<V> ce = debouncingData.get(key);
        if (ce != null && ce.isExpiredWhen(System.currentTimeMillis())) { // REF283-V5-01: this entry is evicted now, as before, without scanning the others
            if (ce.isKeepEvicted()) {
                ce.setEvicted(true);
            } else {
                debouncingData.remove(key, ce);
                return null;
            }
        }
        return ce;
    }

    /**
     * @param key
     * @return
     */
    /**
     * REF283-16.10: atomically removes the entry, so only one concurrent caller gets the value
     *
     * @param key
     * @return the live value, or null if absent or expired
     */
    public V getAndDelete(K key) {
        if (key == null) {
            return null;
        }
        CacheEntity<V> ce = debouncingData.remove(key);
        if (ce == null || ce.isExpiredWhen(System.currentTimeMillis())) {
            return null;
        }
        return ce.getValue();
    }

    @Override
    public V delete(K key) {
        V ret = get(key);
        debouncingData.remove(key);
        return ret;
    }
}
