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
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Library-neutral JWT claims builder, it only collects data: each JwtAgent converts it to its own library's builder when signing.
 * Null values and null names are ignored.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class JwtClaimsBuilder {
    private final Map<String, Object> claims = new LinkedHashMap<>();

    public JwtClaimsBuilder id(String id) {
        return claim(JwtClaims.ID, id);
    }

    public JwtClaimsBuilder issuer(String issuer) {
        return claim(JwtClaims.ISSUER, issuer);
    }

    public JwtClaimsBuilder subject(String subject) {
        return claim(JwtClaims.SUBJECT, subject);
    }

    public JwtClaimsBuilder audience(Collection<String> audience) {
        if (audience == null || audience.isEmpty()) {
            return this;
        }
        return claim(JwtClaims.AUDIENCE, new java.util.ArrayList<>(audience));
    }

    public JwtClaimsBuilder expiration(Date expiration) {
        return claim(JwtClaims.EXPIRATION, expiration);
    }

    public JwtClaimsBuilder issuedAt(Date issuedAt) {
        return claim(JwtClaims.ISSUED_AT, issuedAt);
    }

    public JwtClaimsBuilder notBefore(Date notBefore) {
        return claim(JwtClaims.NOT_BEFORE, notBefore);
    }

    /**
     * Sets exp to now + ttl, no exp if ttl is null, zero, negative, or the result overflows.
     */
    public JwtClaimsBuilder expireAfter(Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            return this;
        }
        long ttlMilsec;
        try {
            ttlMilsec = ttl.toMillis();
        } catch (ArithmeticException ex) {
            return this;
        }
        if (ttlMilsec > 0) {
            long expireTimeMilsec = System.currentTimeMillis() + ttlMilsec;
            if (expireTimeMilsec > 0) {
                expiration(new Date(expireTimeMilsec));
            }
        }
        return this;
    }

    public JwtClaimsBuilder claim(String name, Object value) {
        if (name != null && value != null) {
            claims.put(name, value);
        }
        return this;
    }

    public JwtClaims build() {
        return new JwtClaims(claims);
    }
}
