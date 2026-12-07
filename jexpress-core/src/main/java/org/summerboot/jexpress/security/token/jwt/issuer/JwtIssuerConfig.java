package org.summerboot.jexpress.security.token.jwt.issuer;

import java.util.List;
import java.util.Set;

/**
 * One trusted external token issuer (channel), matched by the iss of the token.
 *
 * @param name        unique label for logs
 * @param iss         unique, matched exactly against the iss claim
 * @param algorithms  allowed JWS algorithms, e.g. RS256, ES256 (never none or HMAC)
 * @param allowedKids if not empty, only these kids are accepted
 * @param keys        static public keys (PEM public key or X.509 certificate)
 * @param jwks        JWKS endpoint, nullable
 */
public record JwtIssuerConfig(String name, String iss, Set<String> algorithms, Set<String> allowedKids, List<StaticKeyConfig> keys, JwksConfig jwks) {
}
