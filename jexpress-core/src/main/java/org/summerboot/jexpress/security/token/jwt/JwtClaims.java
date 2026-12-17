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
package org.summerboot.jexpress.security.token.jwt;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Library-neutral, read-only JWT claims, independent of jjwt or Nimbus.
 * The kid is a header value, not a claim, see {@link JwtAgent#getKid()}.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class JwtClaims {
    public static final String ID = "jti";
    public static final String ISSUER = "iss";
    public static final String SUBJECT = "sub";
    public static final String AUDIENCE = "aud";
    public static final String EXPIRATION = "exp";
    public static final String NOT_BEFORE = "nbf";
    public static final String ISSUED_AT = "iat";

    private final Map<String, Object> claims;

    public JwtClaims(Map<String, ?> claims) {
        this.claims = Collections.unmodifiableMap(new LinkedHashMap<>(claims));
    }

    public Map<String, Object> asMap() {
        return claims;
    }

    public Object get(String name) {
        return claims.get(name);
    }

    /**
     * @return the claim value, or null if absent or not an instance of type
     */
    public <T> T get(String name, Class<T> type) {
        Object v = claims.get(name);
        return type.isInstance(v) ? type.cast(v) : null;
    }

    public Set<String> keySet() {
        return claims.keySet();
    }

    public String getId() {
        return asString(claims.get(ID));
    }

    public String getIssuer() {
        return asString(claims.get(ISSUER));
    }

    public String getSubject() {
        return asString(claims.get(SUBJECT));
    }

    /**
     * @return never null, aud may be a single string or an array in a token
     */
    public Set<String> getAudience() {
        Object aud = claims.get(AUDIENCE);
        if (aud == null) {
            return Collections.emptySet();
        }
        if (aud instanceof Collection<?> c) {
            Set<String> result = new LinkedHashSet<>();
            c.forEach(e -> result.add(String.valueOf(e)));
            return result;
        }
        return Set.of(aud.toString());
    }

    /**
     * REF283-14
     *
     * @return never null, the values of an array claim, or the single value of a string claim (blank values are skipped)
     */
    public Set<String> getStringSet(String name) {
        Object v = name == null ? null : claims.get(name);
        Set<String> result = new LinkedHashSet<>();
        if (v instanceof Collection<?> c) {
            c.forEach(e -> {
                if (e != null && !String.valueOf(e).isBlank()) {
                    result.add(String.valueOf(e));
                }
            });
        } else if (v instanceof String s && !s.isBlank()) {
            result.add(s);
        }
        return result;
    }

    public Date getExpiration() {
        return asDate(claims.get(EXPIRATION));
    }

    public Date getIssuedAt() {
        return asDate(claims.get(ISSUED_AT));
    }

    public Date getNotBefore() {
        return asDate(claims.get(NOT_BEFORE));
    }

    /**
     * @return false if the token has no exp
     */
    public boolean isExpired() {
        Date exp = getExpiration();
        return exp != null && exp.getTime() <= System.currentTimeMillis();
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }

    // JWT NumericDate is in seconds, jjwt and Nimbus expose Date
    private static Date asDate(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Date d) {
            return d;
        }
        if (value instanceof Instant i) {
            return Date.from(i);
        }
        if (value instanceof Number n) {
            return new Date(n.longValue() * 1000);
        }
        throw new JwtAuthException("Invalid date claim: " + value, null); // REF283-16.12d
    }

    /**
     * @param maxTtl the longest accepted lifetime (exp - iat, measured from now if there is no iat), null, zero or negative disables the check
     * @return this
     * @throws JwtAuthException if the token has no exp, or lives longer than maxTtl
     */
    public JwtClaims check(Duration maxTtl) {
        if (maxTtl == null || maxTtl.isZero() || maxTtl.isNegative()) {
            return this;
        }
        Date exp = this.getExpiration();
        if (exp == null) {
            throw new JwtAuthException("JWT has no exp (expiration time), every token must expire within " + maxTtl.toMinutes() + " minutes (" + CONFIG_KEY + ")", null);
        }
        Date iat = this.getIssuedAt();
        long from = iat != null ? iat.getTime() : System.currentTimeMillis();
        Duration lifetime = Duration.ofMillis(exp.getTime() - from);
        if (lifetime.compareTo(maxTtl) > 0) {
            throw new JwtAuthException("JWT lifetime (exp - " + (iat != null ? "iat" : "now") + ") of " + lifetime.toMinutes() + " minutes exceeds the maximum of "
                    + maxTtl.toMinutes() + " minutes (" + CONFIG_KEY + ")", null);
        }
        return this;
    }

    // REF284-1: jwt.all.parse.*, applies to every parsed token, also those of other issuers
    public static final String CONFIG_KEY = "jwt.all.parse.maxTtl.minutes";
}
