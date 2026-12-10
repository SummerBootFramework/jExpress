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

import java.net.URI;
import java.time.Duration;
import java.util.Set;

/**
 * Exactly one of url and discoveryUrl is set.
 *
 * @param url               https URL of the JWKS endpoint
 * @param cacheTtl          keys are refreshed after this time
 * @param refreshCooldown   minimum time between two refreshes, so unknown kids cannot flood the endpoint
 * @param maxStale          cached keys are still used when the endpoint is down, but not longer than this
 * @param retryInterval     minimum time before retrying a failed fetch
 * @param discoveryUrl      https URL of the OIDC discovery document, its jwks_uri is used instead of url
 * @param issuer            the "issuer" the discovery document must state, the iss of the channel
 * @param jwksHostAllowList REF283-16.8: lower case hosts a discovered jwks_uri may point to besides the issuer's own registrable domain
 */
public record JwksConfig(URI url, Duration cacheTtl, Duration refreshCooldown, Duration maxStale, Duration retryInterval, Duration connectTimeout, Duration readTimeout,
                         URI discoveryUrl, String issuer, Set<String> jwksHostAllowList) {

    public JwksConfig(URI url, Duration cacheTtl, Duration refreshCooldown, Duration maxStale, Duration retryInterval, Duration connectTimeout, Duration readTimeout,
                      URI discoveryUrl, String issuer) {
        this(url, cacheTtl, refreshCooldown, maxStale, retryInterval, connectTimeout, readTimeout, discoveryUrl, issuer, Set.of());
    }

    public JwksConfig(URI url, Duration cacheTtl, Duration refreshCooldown, Duration maxStale, Duration retryInterval, Duration connectTimeout, Duration readTimeout) {
        this(url, cacheTtl, refreshCooldown, maxStale, retryInterval, connectTimeout, readTimeout, null, null);
    }

    /**
     * @return the URL shown in logs
     */
    public URI source() {
        return url != null ? url : discoveryUrl;
    }
}