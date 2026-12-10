/*
 *
 *  * Copyright 2005-2026 Du Law Office - jExpress, The Summer Boot Framework Project
 *  *
 *  * Licensed under the Apache License, Version 2.0 (the "License");
 *  * you may not use this file except in compliance with the License.
 *  * You may obtain a copy of the License at
 *  *
 *  *     https://apache.org
 *  *
 *  * Unless required by applicable law or agreed to in writing, software
 *  * distributed under the License is distributed on an "AS IS" BASIS,
 *  * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  * See the License for the specific language governing permissions and
 *  * limitations under the License.
 *  *
 *
 */

package org.summerboot.jexpress.security.token.jwt.issuer;

import org.summerboot.jexpress.boot.config.DeferredLog;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/**
 * Keys of a JWKS endpoint, given directly or found by OIDC discovery. Fetched lazily and cached:
 * <ul>
 * <li>refreshed after cacheTtl, or when an unknown kid is seen (rotation), but never more often than refreshCooldown</li>
 * <li>a failed fetch is retried after retryInterval, the cached keys stay in use until maxStale</li>
 * <li>an invalid or empty response is treated as a failed fetch</li>
 * <li>with discovery, the jwks_uri is cached and discovered again after a failed fetch</li>
 * </ul>
 */
public class JwksKeyProvider implements JwtKeyProvider {
    private static final DeferredLog log = DeferredLog.of(JwksKeyProvider.class); // REF283-17
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final JwksConfig cfg;
    private final JwksFetcher fetcher;
    private final LongSupplier clockMillis;
    private final ReentrantLock refreshLock = new ReentrantLock();
    private URI resolvedUrl; // guarded by refreshLock
    private volatile Snapshot snapshot; // REF283-12: immutable, replaced as a whole, read without lock
    private volatile long nextAttemptAt;

    private record Snapshot(Map<String, PublicKey> keys, long loadedAt) {
    }

    public JwksKeyProvider(JwksConfig cfg, JwksFetcher fetcher, LongSupplier clockMillis) {
        this.cfg = cfg;
        this.fetcher = fetcher;
        this.clockMillis = clockMillis;
    }

    /**
     * REF283-12: cached keys are read without lock. Only one thread fetches at a time, the others keep using the cached keys instead of waiting
     * for a slow endpoint. Only a provider without usable keys (first use, or older than maxStale) makes the callers wait, for at most the fetch timeouts.
     */
    @Override
    public PublicKey find(String kid) {
        long now = clockMillis.getAsLong();
        Snapshot s = usable(now);
        PublicKey key = lookup(s, kid);
        boolean fresh = s != null && now - s.loadedAt() < cfg.cacheTtl().toMillis();
        if (fresh && key != null) {
            return key;
        }
        if (now >= nextAttemptAt && tryRefresh(s == null)) {
            return lookup(usable(clockMillis.getAsLong()), kid);
        }
        return key;
    }

    /**
     * Tries to load the keys now (if allowed), logs a warning instead of failing.
     */
    public void warmUp() {
        if (clockMillis.getAsLong() >= nextAttemptAt) {
            tryRefresh(true);
        }
    }

    public boolean isReady() {
        return usable(clockMillis.getAsLong()) != null;
    }

    // true if this thread has waited for or done the refresh attempt (or somebody else finished it meanwhile), so the snapshot is worth reading again
    private boolean tryRefresh(boolean wait) {
        try {
            if (wait) {
                long maxWaitMs = 2 * (cfg.connectTimeout().toMillis() + cfg.readTimeout().toMillis());
                if (!refreshLock.tryLock(maxWaitMs, TimeUnit.MILLISECONDS)) {
                    return false;
                }
            } else if (!refreshLock.tryLock()) {
                return false; // another thread is fetching, use the cached keys meanwhile
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
        try {
            long now = clockMillis.getAsLong();
            if (now >= nextAttemptAt) { // otherwise the previous holder has just fetched or failed
                refresh(now);
            }
            return true;
        } finally {
            refreshLock.unlock();
        }
    }

    // null if nothing was loaded or the keys are older than maxStale
    private Snapshot usable(long now) {
        Snapshot s = snapshot;
        return s != null && now - s.loadedAt() <= cfg.maxStale().toMillis() ? s : null;
    }

    private PublicKey lookup(Snapshot s, String kid) {
        if (s == null) {
            return null;
        }
        Map<String, PublicKey> keys = s.keys();
        if (kid == null) {
            return keys.size() == 1 ? keys.values().iterator().next() : null;
        }
        return keys.get(kid);
    }

    private void refresh(long now) {
        URI source = cfg.source();
        try {
            if (resolvedUrl == null) {
                resolvedUrl = cfg.url() != null ? cfg.url() : discover();
            }
            source = resolvedUrl;
            Map<String, PublicKey> loaded = JwksParser.parse(fetcher.fetch(resolvedUrl));
            if (loaded.isEmpty()) {
                throw new IllegalStateException("no usable signature key");
            }
            snapshot = new Snapshot(Map.copyOf(loaded), now);
            nextAttemptAt = now + cfg.refreshCooldown().toMillis();
        } catch (Exception ex) {
            if (cfg.url() == null) {
                resolvedUrl = null; // the endpoint may have moved, discover it again
            }
            nextAttemptAt = now + cfg.retryInterval().toMillis();
            log.warn("Failed to load JWKS from {}, will retry in {}: {}", source, cfg.retryInterval(), ex.toString());
        }
    }

    // OIDC discovery: the document must state the expected issuer, and its jwks_uri must be https
    private URI discover() throws IOException {
        Object doc;
        try {
            doc = MAPPER.readValue(fetcher.fetch(cfg.discoveryUrl()), Object.class);
        } catch (JacksonException ex) {
            throw new IOException("invalid OIDC discovery document: " + ex.getOriginalMessage(), ex);
        }
        if (!(doc instanceof Map<?, ?> m)) {
            throw new IOException("invalid OIDC discovery document: not a JSON object");
        }
        if (!(m.get("issuer") instanceof String issuer) || !issuer.equals(cfg.issuer())) {
            throw new IOException("OIDC discovery issuer " + m.get("issuer") + " does not match " + cfg.issuer());
        }
        if (!(m.get("jwks_uri") instanceof String jwksUri)) {
            throw new IOException("OIDC discovery document has no jwks_uri");
        }
        URI uri;
        try {
            uri = URI.create(jwksUri);
        } catch (IllegalArgumentException ex) {
            throw new IOException("OIDC discovery jwks_uri is invalid: " + jwksUri, ex);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new IOException("OIDC discovery jwks_uri must be https: " + jwksUri);
        }
        if (!hostBound(uri.getHost())) { // REF283-16.8
            throw new IOException("OIDC discovery jwks_uri host " + uri.getHost() + " is not bound to issuer " + cfg.issuer()
                    + ", add it to jwksHostAllowList if it is trusted: " + jwksUri);
        }
        return uri;
    }

    // REF283-16.8: the jwks_uri host must be the issuer's host or discovery host, share their registrable domain, or be listed in jwksHostAllowList
    private boolean hostBound(String jwksHost) {
        String host = jwksHost.toLowerCase(Locale.ROOT);
        if (cfg.jwksHostAllowList() != null && cfg.jwksHostAllowList().contains(host)) {
            return true;
        }
        List<String> refs = new ArrayList<>();
        refs.add(cfg.discoveryUrl().getHost());
        try {
            String issuerHost = URI.create(cfg.issuer()).getHost();
            if (issuerHost != null) {
                refs.add(issuerHost);
            }
        } catch (IllegalArgumentException ex) {
            // the issuer is not a URL
        }
        String registrable = registrableDomain(host);
        for (String ref : refs) {
            String r = ref.toLowerCase(Locale.ROOT);
            if (r.equals(host) || (registrable != null && registrable.equals(registrableDomain(r)))) {
                return true;
            }
        }
        return false;
    }

    // no public suffix list: two labels, or three when the TLD is a 2-letter country code under a short second level label (co.uk, com.au); null for IP literals
    static String registrableDomain(String host) {
        if (host.indexOf(':') >= 0 || host.matches("[0-9.]+")) {
            return null;
        }
        String[] labels = host.split("\\.");
        int n = labels.length;
        if (n <= 2) {
            return host;
        }
        int take = labels[n - 1].length() == 2 && labels[n - 2].length() <= 3 ? 3 : 2;
        return String.join(".", java.util.Arrays.copyOfRange(labels, n - take, n));
    }
}
