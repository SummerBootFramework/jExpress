package org.summerboot.jexpress.security.token.jwt.issuer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.security.PublicKey;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Keys of a JWKS endpoint. Fetched lazily and cached:
 * <ul>
 * <li>refreshed after cacheTtl, or when an unknown kid is seen (rotation), but never more often than refreshCooldown</li>
 * <li>a failed fetch is retried after retryInterval, the cached keys stay in use until maxStale</li>
 * <li>an invalid or empty response is treated as a failed fetch</li>
 * </ul>
 */
public class JwksKeyProvider implements JwtKeyProvider {
    private static final Logger log = LogManager.getLogger(JwksKeyProvider.class);

    private final JwksConfig cfg;
    private final JwksFetcher fetcher;
    private final LongSupplier clockMillis;
    private Map<String, PublicKey> keys;
    private long loadedAt;
    private long nextAttemptAt;

    public JwksKeyProvider(JwksConfig cfg, JwksFetcher fetcher, LongSupplier clockMillis) {
        this.cfg = cfg;
        this.fetcher = fetcher;
        this.clockMillis = clockMillis;
    }

    @Override
    public synchronized PublicKey find(String kid) {
        long now = clockMillis.getAsLong();
        expireStale(now);
        PublicKey key = lookup(kid);
        boolean fresh = keys != null && now - loadedAt < cfg.cacheTtl().toMillis();
        if (fresh && key != null) {
            return key;
        }
        if (now >= nextAttemptAt) {
            refresh(now);
            key = lookup(kid);
        }
        return key;
    }

    /**
     * Tries to load the keys now (if allowed), logs a warning instead of failing.
     */
    public synchronized void warmUp() {
        long now = clockMillis.getAsLong();
        expireStale(now);
        if (now >= nextAttemptAt) {
            refresh(now);
        }
    }

    public synchronized boolean isReady() {
        expireStale(clockMillis.getAsLong());
        return keys != null;
    }

    private void expireStale(long now) {
        if (keys != null && now - loadedAt > cfg.maxStale().toMillis()) {
            keys = null;
        }
    }

    private PublicKey lookup(String kid) {
        if (keys == null) {
            return null;
        }
        if (kid == null) {
            return keys.size() == 1 ? keys.values().iterator().next() : null;
        }
        return keys.get(kid);
    }

    private void refresh(long now) {
        try {
            Map<String, PublicKey> loaded = JwksParser.parse(fetcher.fetch(cfg.url()));
            if (loaded.isEmpty()) {
                throw new IllegalStateException("no usable signature key");
            }
            keys = loaded;
            loadedAt = now;
            nextAttemptAt = now + cfg.refreshCooldown().toMillis();
        } catch (Exception ex) {
            nextAttemptAt = now + cfg.retryInterval().toMillis();
            log.warn("Failed to load JWKS from {}, will retry in {}: {}", cfg.url(), cfg.retryInterval(), ex.toString());
        }
    }
}
