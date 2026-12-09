package org.summerboot.jexpress.security.token.jwt.issuer;

import java.security.PublicKey;

/**
 * Finds the verification key of an issuer channel.
 */
public interface JwtKeyProvider {
    /**
     * @param kid the kid header of the token, may be null
     * @return the public key, or null if not found (null kid matches only a provider holding exactly one key)
     */
    PublicKey find(String kid);
}
