package org.summerboot.jexpress.security.token.jwt;

import org.bouncycastle.operator.OperatorCreationException;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.PublicKey;
import java.time.Duration;

/**
 * A JWT library binding (jjwt, Nimbus, or a third party one), selected at startup by the AuthConfig jwt.impl setting.
 * A third party implementation needs a public no-arg constructor.
 * <p>
 * Contract:
 * <ul>
 * <li>sign/parse without a Key use the keys loaded by {@link #init}, and throw {@link UnsupportedOperationException} if none is configured</li>
 * <li>parse fails with {@link JwtExpiredException} for an expired token, and {@link JwtAuthException} for anything else invalid
 * (bad signature, malformed, alg none, algorithm not matching the key type, no exp or a lifetime above {@link #getAcceptedMaxTtl()})</li>
 * <li>an implementation implements parseEx (verify and convert only), the default parse adds the lifetime check</li>
 * </ul>
 */
public interface JwtAgent {

    /**
     * @return the agent selected at startup by {@link #use}, a jjwt one if none was selected
     */
    static JwtAgent current() {
        return Holder.current;
    }

    /**
     * @param agent the implementation the framework uses from now on, null restores the default jjwt one
     */
    static void use(JwtAgent agent) {
        Holder.current = agent != null ? agent : JwtAgentFactory.create(JwtAgentFactory.DEFAULT);
    }

    final class Holder {
        private static volatile JwtAgent current = JwtAgentFactory.create(JwtAgentFactory.DEFAULT);
                private static volatile Duration acceptedMaxTtl;

                private Holder() {
        }
    }

    /**
     * 1. symmetric key first, 2. asymmetric private key overrides the symmetric signing key,
     * 3. asymmetric public key (PUBLIC KEY PEM or X.509 certificate) overrides the symmetric parser key and sets the kid.
     *
     * @param symmetricKey base64 encoded HMAC key, nullable
     */
    void init(String symmetricKey, File privateKeyFile, String privateKeyPwd, File publicKeyFile) throws GeneralSecurityException, IOException, OperatorCreationException;

    String getKid();

    void setKid(String kid);

    /**
     * @return an RFC 7638 SHA-256 thumbprint of the public key
     */
    String generateKid(PublicKey publicKey);

    /**
     * @param algorithm HS256, HS384 or HS512
     * @return a base64 encoded random key
     * @throws IllegalArgumentException for any other algorithm
     */
    String generateHmacKey(String algorithm);

    /**
     * @param encodedKey base64 encoded HMAC key
     */
    Key parseSymmetricKey(String encodedKey);

    /**
     * Sets iat and exp (now + ttl, no exp if ttl is null, zero or negative), then signs with the key loaded by init.
     */
    String sign(JwtClaimsBuilder claims, Duration ttl);

    /**
     * @param signingKey SecretKey (HMAC) or PrivateKey
     */
    String sign(Key signingKey, JwtClaimsBuilder claims, Duration ttl);

    /**
     * Verifies with the key loaded by init, then applies {@link #getAcceptedMaxTtl()}.
     */
    default JwtClaims parse(String token) {
        return parseEx(token).check(getAcceptedMaxTtl());
    }

    /**
     * @param verifyKey SecretKey (HMAC) or PublicKey
     */
    default JwtClaims parse(Key verifyKey, String token) {
        return parseEx(verifyKey, token).check(getAcceptedMaxTtl());
    }

    /**
     * What an implementation provides: verify the token with the key loaded by init and convert it, without the lifetime check.
     * Callers use {@link #parse(String)}, which adds the check; an implementation should not override parse.
     */
    JwtClaims parseEx(String token);

    /**
     * @param verifyKey SecretKey (HMAC) or PublicKey
     * @see #parseEx(String)
     */
    JwtClaims parseEx(Key verifyKey, String token);

    /**
     * @return the longest lifetime (exp - iat) parse accepts, null if not limited; an implementation may override it
     */
    default Duration getAcceptedMaxTtl() {
        return Holder.acceptedMaxTtl;
    }

    /**
     * @param maxTtl null, zero or negative means no limit, which is the default until AuthConfig sets jwt.parse.maxTtl.minutes
     */
    static void setAcceptedMaxTtl(Duration maxTtl) {
        Holder.acceptedMaxTtl = maxTtl == null || maxTtl.isZero() || maxTtl.isNegative() ? null : maxTtl;
    }
}
