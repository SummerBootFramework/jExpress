package org.summerboot.jexpress.security.token.jwt.issuer;

import java.net.URI;
import java.time.Duration;

/**
 * @param url             https URL of the JWKS endpoint
 * @param cacheTtl        keys are refreshed after this time
 * @param refreshCooldown minimum time between two refreshes, so unknown kids cannot flood the endpoint
 * @param maxStale        cached keys are still used when the endpoint is down, but not longer than this
 * @param retryInterval   minimum time before retrying a failed fetch
 */
public record JwksConfig(URI url, Duration cacheTtl, Duration refreshCooldown, Duration maxStale, Duration retryInterval, Duration connectTimeout, Duration readTimeout) {
}
