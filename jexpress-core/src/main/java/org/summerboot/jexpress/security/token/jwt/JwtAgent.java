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
 * (bad signature, malformed, alg none, algorithm not matching the key type, no exp or a lifetime above the maxTtl given to init)</li>
 * <li>an implementation applies {@link JwtClaims#check(Duration)} with the maxTtl given to init before parse returns the claims</li>
 * <li>every agent holds its own settings, so one application can use several agents for several AuthConfig</li>
 * </ul>
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public interface JwtAgent {

    /**
     * 1. symmetric key first, 2. asymmetric private key overrides the symmetric signing key,
     * 3. asymmetric public key (PUBLIC KEY PEM or X.509 certificate) overrides the symmetric parser key and sets the kid.
     *
     * @param symmetricKey   base64 encoded HMAC key, nullable
     * @param acceptedMaxTtl the longest lifetime (exp - iat) parse accepts, null, zero or negative means no limit
     * @return this agent
     */
    JwtAgent init(String symmetricKey, File privateKeyFile, String privateKeyPwd, File publicKeyFile, Duration acceptedMaxTtl) throws GeneralSecurityException, IOException, OperatorCreationException;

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
     * Verifies with the key loaded by init, then applies the maxTtl given to init.
     */
    JwtClaims parse(String token);

    /**
     * @param verifyKey SecretKey (HMAC) or PublicKey
     */
    JwtClaims parse(Key verifyKey, String token);
}
