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

package org.summerboot.jexpress.security.token.jwt.jjwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.JwtParserBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Jwks;
import io.jsonwebtoken.security.Keys;
import org.bouncycastle.operator.OperatorCreationException;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.security.EncryptionUtil;
import org.summerboot.jexpress.security.token.jwt.JwtAgent;
import org.summerboot.jexpress.security.token.jwt.JwtAuthException;
import org.summerboot.jexpress.security.token.jwt.JwtClaims;
import org.summerboot.jexpress.security.token.jwt.JwtClaimsBuilder;
import org.summerboot.jexpress.security.token.jwt.JwtExpiredException;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.SecretKey;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.Set;

/**
 * JwtAgent backed by jjwt, supports HMAC, RSA, EC and ML-DSA (post-quantum).
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class JwtAgentJjwtImpl implements JwtAgent {

    private static final Set<String> STANDARD_CLAIMS = Set.of(JwtClaims.ID, JwtClaims.ISSUER, JwtClaims.SUBJECT, JwtClaims.AUDIENCE, JwtClaims.EXPIRATION, JwtClaims.ISSUED_AT, JwtClaims.NOT_BEFORE);

    private final ObjectMapper jackson3ObjectMapper = new ObjectMapper();

    private volatile Key signingKey;
    private volatile JwtParser parser;
    private volatile String kid = "jExpress";
    private volatile Duration acceptedMaxTtl;

    private static String errorNoCfg() {
        return "JWT is not configured at " + BackOffice.agent.getAuthConfigFileName();
    }

    @Override
    public JwtAgent init(String symmetricKey, File privateKeyFile, String privateKeyPwd, File publicKeyFile, Duration acceptedMaxTtl) throws GeneralSecurityException, IOException, OperatorCreationException {
        this.acceptedMaxTtl = acceptedMaxTtl;
        // 1. try symmetric key first, if not found then try asymmetric keys
        if (symmetricKey != null) {
            Key key = parseSymmetricKey(symmetricKey);
            signingKey = key;
            parser = buildParser(key);
        }
        // 2. try asymmetric signing (private) key, overrides symmetric signing key if both are provided
        if (privateKeyFile != null) {
            signingKey = EncryptionUtil.loadPrivateKey(privateKeyFile, privateKeyPwd == null ? null : privateKeyPwd.toCharArray()); // null or empty: unencrypted key
        }
        // 3. try asymmetric parser (public) key, overrides symmetric parser key if both are provided
        if (publicKeyFile != null) {
            // REF283-6: only a "-----BEGIN PUBLIC KEY-----" PEM or an X.509 certificate (PEM/DER) is accepted, algorithm auto-detected
            EncryptionUtil.KeyFileType type = EncryptionUtil.detectPublicKeyFileType(publicKeyFile);
            PublicKey publicKey = EncryptionUtil.loadPublicKey(type, publicKeyFile);
            parser = buildParser(publicKey); // REF283-5: RSA, EC or ML-DSA (post-quantum)
            kid = generateKid(publicKey);
        }
        return this;
    }

    @Override
    public String getKid() {
        return kid;
    }

    @Override
    public void setKid(String kid) {
        this.kid = kid;
    }

    @Override
    public String generateKid(PublicKey publicKey) {
        return Jwks.builder().key(publicKey).build().thumbprint().toString();
    }

    @Override
    public String generateHmacKey(String algorithm) {
        SecretKey key = switch (algorithm) {
            case "HS256" -> Jwts.SIG.HS256.key().build();
            case "HS384" -> Jwts.SIG.HS384.key().build();
            case "HS512" -> Jwts.SIG.HS512.key().build();
            default -> throw new IllegalArgumentException("invalid algorithm: " + algorithm + ", valid values: <HS256, HS384, HS512>");
        };
        return EncryptionUtil.keyToString(key);
    }

    @Override
    public Key parseSymmetricKey(String encodedKey) {
        try {
            return Keys.hmacShaKeyFor(Base64.getDecoder().decode(encodedKey));
        } catch (JwtException | IllegalArgumentException ex) { // WeakKeyException: shorter than 256 bits
            throw new JwtAuthException("Invalid symmetric key: " + ex.getMessage(), ex);
        }
    }

    @Override
    public String sign(JwtClaimsBuilder claims, Duration ttl) {
        return sign(signingKey, claims, ttl);
    }

    @Override
    public String sign(Key key, JwtClaimsBuilder claims, Duration ttl) {
        if (key == null) {
            throw new UnsupportedOperationException(errorNoCfg());
        }
        JwtClaims c = claims.expireAfter(ttl).issuedAt(new Date()).build();
        JwtBuilder builder = Jwts.builder()
                .json(new Jackson3Serializer(jackson3ObjectMapper)) // REF275-1: Enforce JJWT to use Jackson 3
                .id(c.getId())
                .issuer(c.getIssuer())
                .subject(c.getSubject())
                .expiration(c.getExpiration())
                .issuedAt(c.getIssuedAt())
                .notBefore(c.getNotBefore());
        String currentKid = kid;
        if (currentKid != null && !currentKid.isBlank()) {
            builder.header().keyId(currentKid); // lets verifiers pick the key from a JWKS
        }
        builder.audience().add(c.getAudience());
        for (Map.Entry<String, Object> e : c.asMap().entrySet()) {
            if (!STANDARD_CLAIMS.contains(e.getKey())) {
                builder.claim(e.getKey(), e.getValue());
            }
        }
        try {
            if (MlDsaJwsAlgorithm.isMlDsa(key)) { // REF283-5: post-quantum signature, not auto-detected by JJWT
                builder.signWith((PrivateKey) key, MlDsaJwsAlgorithm.forKey(key));
            } else {
                builder.signWith(key);
            }
            return builder.compact();
        } catch (JwtException | IllegalArgumentException ex) {
            throw new JwtAuthException("Failed to sign JWT: " + ex.getMessage(), ex);
        }
    }

    @Override
    public JwtClaims parse(String token) {
        return parse(parser, token).check(acceptedMaxTtl);
    }

    @Override
    public JwtClaims parse(Key verifyKey, String token) {
        return parse(buildParser(verifyKey), token).check(acceptedMaxTtl);
    }

    private JwtClaims parse(JwtParser jwtParser, String token) {
        if (jwtParser == null) {
            throw new UnsupportedOperationException(errorNoCfg());
        }
        try {
            Claims claims = jwtParser.parseSignedClaims(token).getPayload();
            return new JwtClaims(claims);
        } catch (ExpiredJwtException ex) {
            throw new JwtExpiredException(JwtAuthException.safe(ex.getMessage(), 300), ex); // REF283-15
        } catch (JwtException | IllegalArgumentException ex) {
            throw new JwtAuthException(JwtAuthException.safe(ex.getMessage(), 300), ex); // REF283-15: the message of a parser may quote the token
        }
    }

    /**
     * REF283-5: ML-DSA (post-quantum) algorithms are registered automatically.
     */
    private JwtParser buildParser(Key verifyKey) {
        JwtParserBuilder builder = Jwts.parser()
                .json(new Jackson3Deserializer(jackson3ObjectMapper)); // REF275-1: Enforce JJWT to use Jackson 3
        if (verifyKey instanceof SecretKey secretKey) {
            builder.verifyWith(secretKey);
        } else if (verifyKey instanceof PublicKey publicKey) {
            if (MlDsaJwsAlgorithm.isMlDsa(publicKey)) {
                builder.sig().add(MlDsaJwsAlgorithm.forKey(publicKey)); // only the algorithm matching the key, prevents alg confusion
            }
            builder.verifyWith(publicKey);
        } else {
            throw new IllegalArgumentException("Unsupported Key type: " + (verifyKey == null ? null : verifyKey.getClass().getName()));
        }
        return builder.build();
    }
}
