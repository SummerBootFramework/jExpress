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
package org.summerboot.jexpress.infra.websocket.handler;

import org.summerboot.jexpress.api.auth.Caller;

import java.util.concurrent.ConcurrentHashMap;

/**
 * REF284-M6: counts the WebSocket connections of every caller. A caller that can get one-time tokens (and every logged-in user can) could open WebSocket connections until the server ran out of file descriptors
 * (nothing limited them per caller, and the connections of a WebSocket are never idle: they are not closed by the idle timeout of the HTTP connections).
 * <pre>
 * String key = WebSocketConnectionLimiter.userKey(caller);
 * if (key != null &amp;&amp; limiter.tryAcquire(key, max)) {
 *     channel.closeFuture().addListener(f -&gt; limiter.release(key));
 * }
 * </pre>
 * It is thread-safe. A caller with no open connection has no entry.
 */
public final class WebSocketConnectionLimiter {

    private final ConcurrentHashMap<String, Integer> open = new ConcurrentHashMap<>();

    /**
     * the identity of a caller: issuer, tenant, id and uid (the same uid of two issuers or two tenants are two callers, REF283-V5-02)
     *
     * @return null when the caller has no identity (no id and no uid): it is not counted, all such callers together must not share one limit
     */
    public static String userKey(Caller caller) {
        if (caller == null) {
            return null;
        }
        Number id = caller.getId();
        String uid = caller.getUid();
        boolean hasId = id != null && id.longValue() != 0;
        boolean hasUid = uid != null && !uid.isBlank() && !"0".equals(uid); // User uses "0" for the uid that it was not given
        if (!hasId && !hasUid) {
            return null;
        }
        Number tenant = caller.getTenantId();
        String issuer = caller.getIssuer();
        return (issuer == null ? "" : issuer) + "|" + (tenant == null ? 0 : tenant.longValue()) + "|" + (hasId ? id.longValue() : 0) + "|" + (hasUid ? uid : "");
    }

    /**
     * @param max the most connections of one caller, 0 or less = unlimited (the connection is not counted)
     * @return true: the connection is counted, give it back with {@link #release}. false: the caller has {@code max} connections open
     */
    public boolean tryAcquire(String key, int max) {
        if (max <= 0) {
            return true;
        }
        final boolean[] granted = {false};
        open.compute(key, (k, n) -> {
            int current = n == null ? 0 : n;
            if (current >= max) {
                return n;
            }
            granted[0] = true;
            return current + 1;
        });
        return granted[0];
    }

    public void release(String key) {
        open.computeIfPresent(key, (k, n) -> n <= 1 ? null : n - 1);
    }

    /**
     * @return the connections that the caller has open
     */
    public int count(String key) {
        Integer n = open.get(key);
        return n == null ? 0 : n;
    }

    /**
     * @return the callers that have a connection open
     */
    public int size() {
        return open.size();
    }
}
