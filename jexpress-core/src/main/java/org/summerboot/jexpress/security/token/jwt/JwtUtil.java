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
package org.summerboot.jexpress.security.token.jwt;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.JwtParserBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Jwk;
import io.jsonwebtoken.security.Jwks;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.MacAlgorithm;
import io.jsonwebtoken.security.SignatureAlgorithm;
import org.bouncycastle.operator.OperatorCreationException;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.security.EncryptorUtil;
import org.summerboot.jexpress.security.token.jwt.jjwt.Jackson3Deserializer;
import org.summerboot.jexpress.security.token.jwt.jjwt.Jackson3Serializer;
import org.summerboot.jexpress.security.token.jwt.jjwt.MlDsaJwsAlgorithm;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.time.Duration;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class JwtUtil {
    protected static final String ERROR_NO_CFG = "JWT is not configured at " + BackOffice.agent.getAuthConfigFileName();

    @JsonIgnore
    protected static volatile Key jwtSigningKey;

    @JsonIgnore
    protected static volatile JwtParser jwtParser;

    protected static String jwtKid = "jExpress";

    public static void init(String symmetricKey, File privateKeyFile, String privateKeyPwd, File publicKeyFile) throws GeneralSecurityException, IOException, OperatorCreationException {
        // 1. try symmetric key first, if not found then try asymmetric keys
        if (symmetricKey != null) {
            jwtSigningKey = JwtUtil.parseSigningKey(symmetricKey);
            jwtParser = Jwts.parser() // (1)
                    .verifyWith((SecretKey) jwtSigningKey) // (2)
                    .build(); // (3)
        }
        // 2. try asymmetric signing (private) key, overrides symmetric signing key if both are provided
        //File rootFolder = cfgFile.getParentFile().getParentFile();
        if (privateKeyFile != null) {
            //createIfNotExist(JWT_PRIVATE_KEY_FILE, JWT_PRIVATE_KEY_FILE); throw new UnsupportedOperationException(ERROR_NO_CFG);
            jwtSigningKey = EncryptorUtil.loadPrivateKey(privateKeyFile, privateKeyPwd == null ? null : privateKeyPwd.toCharArray()); // null or empty: unencrypted key
        }
        // 3. try asymmetric parser (public) key, overrides symmetric parser key if both are provided
        if (publicKeyFile != null) {
            //createIfNotExist(JWT_PUBLIC_KEY_FILE, JWT_PUBLIC_KEY_FILE);
            // REF283-6: only a "-----BEGIN PUBLIC KEY-----" PEM or an X.509 certificate (PEM/DER) is accepted, algorithm auto-detected
            EncryptorUtil.KeyFileType detectedPublicKeyFileType = EncryptorUtil.detectPublicKeyFileType(publicKeyFile);
            PublicKey publicKey = EncryptorUtil.loadPublicKey(detectedPublicKeyFileType, publicKeyFile);
            /* REF283-5
            jwtParser = Jwts.parser() // (1)
                    .verifyWith(publicKey) // (2)
                    .build(); // (3)
            */
            jwtParser = JwtUtil.buildParser(publicKey); // REF283-5: RSA, EC or ML-DSA (post-quantum)
            jwtKid = JwtUtil.generateKidWithJjwt(publicKey);
        }
    }

    public static String getJwtKid() {
        return jwtKid;
    }

    public static void setJwtKid(String jwtKid) {
        JwtUtil.jwtKid = jwtKid;
    }

    public static String generateKidWithJjwt(PublicKey publicKey) {
        // 1. 将 Java 公钥包装为 JWK 对象
        Jwk<?> jwk = Jwks.builder().key(publicKey).build();
        // 2. 计算标准 SHA-256 指纹作为 kid（例如："NzbLsXh8uDCcd-6MNwXF4W_7noWXFZAfHkxZsRGC9Xs"）
        return jwk.thumbprint().toString();
    }

    public static String buildSigningKey(MacAlgorithm signatureAlgorithm) {
        SecretKey key = signatureAlgorithm.key().build();
        return EncryptorUtil.keyToString(key);
    }

    public static Key parseSigningKey(String encodedKey) {
        //return EncryptorUtil.keyFromString(sk, signatureAlgorithm.getJcaName()); "HmacSHA256"
        byte[] decodedKey = Base64.getDecoder().decode(encodedKey);
        return Keys.hmacShaKeyFor(decodedKey);
    }

    /**
     * <code>1. generate keypair: openssl genrsa -des3 -out keypair.pem 4096</code>
     * <code>2. export public key: openssl rsa -in keypair.pem -outform PEM -pubout -out public.pem</code>
     * <code>3. export private key: openssl rsa -in keypair.pem -out private_unencrypted.pem -outform PEM</code>
     * <code>4. encrypt and convert private key from PKCS#1 to PKCS#8: openssl pkcs8 -topk8 -inform PEM -outform PEM -in private_unencrypted.pem -out private.pem</code>
     *
     * @param signatureAlgorithm
     * @return
     */
    public static KeyPair buildSigningParsingKeyPair(SignatureAlgorithm signatureAlgorithm) {
        return signatureAlgorithm.keyPair().build();
    }

//    @Deprecated
//    public static String createJWT_091(SignatureAlgorithm signatureAlgorithm, String keyAlgorithm, String jwtSigningKey, String id, String issuer, String subject, String audience, int ttlSeconds) {
//        JwtBuilder builder = Jwts.builder()
//                .setId(id)
//                .setIssuer(issuer)
//                .setSubject(subject)
//                .setAudience(audience);
//        return createJWT_091(signatureAlgorithm, keyAlgorithm, jwtSigningKey, builder, TimeUnit.SECONDS, ttlSeconds);
//    }
//
//    @Deprecated
//    public static String createJWT_091(SignatureAlgorithm signatureAlgorithm, String keyAlgorithm, String jwtSigningKey, JwtBuilder builder, TimeUnit timeUnit, int ttl) {
//        byte[] key = Base64.getDecoder().decode(jwtSigningKey);
//        return createJWT_091(signatureAlgorithm, keyAlgorithm, key, builder, timeUnit, ttl);
//    }
//
//    @Deprecated
//    public static String createJWT_091(SignatureAlgorithm signatureAlgorithm, String keyAlgorithm, byte[] jwtSigningKey, String id, String issuer, String subject, String audience, int ttlSeconds) {
//        JwtBuilder builder = Jwts.builder()
//                .setId(id)
//                .setIssuer(issuer)
//                .setSubject(subject)
//                .setAudience(audience);
//        return createJWT_091(signatureAlgorithm, keyAlgorithm, jwtSigningKey, builder, TimeUnit.SECONDS, ttlSeconds);
//    }

//    @Deprecated
//    public static String createJWT_091(SignatureAlgorithm signatureAlgorithm, String keyAlgorithm, byte[] jwtSigningKey, JwtBuilder builder, TimeUnit timeUnit, int ttl) {
//        Key privateKey = new SecretKeySpec(jwtSigningKey, 0, jwtSigningKey.length, keyAlgorithm);
//        return createJWT_091(signatureAlgorithm, privateKey, builder, timeUnit, ttl);
//    }
//
//    @Deprecated
//    public static String createJWT_091(SignatureAlgorithm signatureAlgorithm, Key privateKey, String id, String issuer, String subject, String audience, int ttlSeconds) {
//        JwtBuilder builder = Jwts.builder()
//                .setId(id)
//                .setIssuer(issuer)
//                .setSubject(subject)
//                .setAudience(audience);
//        return createJWT_091(signatureAlgorithm, privateKey, builder, TimeUnit.SECONDS, ttlSeconds);
//    }
//
//    @Deprecated
//    public static String createJWT_091(SignatureAlgorithm signatureAlgorithm, Key privateKey, JwtBuilder builder, TimeUnit timeUnit, Duration ttl) {
//        //0. We will sign our JWT with our ApiKey secret
//        //byte[] apiKeySecretBytes = parseSigningKey(jwtRootSigningKeyString);
//        //The JWT signature algorithm we will be using to sign the token
//        //Key signingKey = new SecretKeySpec(jwtSigningKey, signatureAlgorithm.getJcaName());
//
//        //1. set ecpire time
//        setJwtExpireTime(builder, ttl);
//
//        //2. Let's set the JWT Claims
//        builder.setIssuedAt(new Date());
//        builder.signWith(signatureAlgorithm, privateKey);
//
//        //3. Builds the JWT and serializes it to a compact, URL-safe string
//        return builder.compact();
//    }

    private final static ObjectMapper jackson3ObjectMapper = new ObjectMapper();

    public static String createJWT(String keyAlgorithm, String jwtSigningKey, int ttlSeconds, String id, String issuer, String subject, Collection<String> audience) {
        JwtBuilder builder = Jwts.builder()
                .json(new Jackson3Serializer(jackson3ObjectMapper)) // REF275-1: Enforce JJWT to use Jackson 3
                .id(id)
                .issuer(issuer)
                .subject(subject);
        builder.audience().add(audience);
        return createJWT(keyAlgorithm, jwtSigningKey, builder, Duration.ofSeconds(ttlSeconds));
    }

    public static String createJWT(String keyAlgorithm, String jwtSigningKey, JwtBuilder builder, Duration ttl) {
        byte[] key = Base64.getDecoder().decode(jwtSigningKey);
        return createJWT(keyAlgorithm, key, builder, ttl);
    }

    public static String createJWT(String keyAlgorithm, byte[] jwtSigningKey, int ttlSeconds, String id, String issuer, String subject, Collection<String> audience) {
        JwtBuilder builder = Jwts.builder()
                .json(new Jackson3Serializer(jackson3ObjectMapper)) // REF275-1: Enforce JJWT to use Jackson 3
                .id(id)
                .issuer(issuer)
                .subject(subject);
        builder.audience().add(audience);
        return createJWT(keyAlgorithm, jwtSigningKey, builder, Duration.ofSeconds(ttlSeconds));
    }

    public static String createJWT(String keyAlgorithm, byte[] jwtSigningKey, JwtBuilder builder, Duration ttl) {
        Key privateKey = new SecretKeySpec(jwtSigningKey, 0, jwtSigningKey.length, keyAlgorithm);
        return createJWT(privateKey, builder, ttl);
    }

    public static void setJwtExpireTime(JwtBuilder builder, Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        long ttlMilsec = ttl.toMillis();
        if (ttlMilsec > 0) {// no expire if toMillis overflow
            long expireTimeMilsec = System.currentTimeMillis() + ttlMilsec;
            if (expireTimeMilsec > 0) {// no expire if (nowMillis + ttlMillis) overflow
                Date exp = new Date(expireTimeMilsec);
                builder.expiration(exp);
            }
        }
    }

    public static String createJWT(Key privateKey, int ttlSeconds, String id, String issuer, String subject, Collection<String> audience) {
        JwtBuilder builder = Jwts.builder()
                .json(new Jackson3Serializer(jackson3ObjectMapper)) // REF275-1: Enforce JJWT to use Jackson 3
                .id(id)
                .issuer(issuer)
                .subject(subject);
        builder.audience().add(audience);
        return createJWT(privateKey, builder, Duration.ofSeconds(ttlSeconds));
    }

    public static String createJWT(JwtBuilder builder, Duration ttl) {
        return createJWT(jwtSigningKey, builder, ttl);
    }

    public static String createJWT(Key privateKey, JwtBuilder builder, Duration ttl) {
        if (privateKey == null) {
            throw new UnsupportedOperationException(ERROR_NO_CFG);
        }
        setJwtExpireTime(builder, ttl);
        builder.issuedAt(new Date());
        if (MlDsaJwsAlgorithm.isMlDsa(privateKey)) { // REF283-5: post-quantum signature, not auto-detected by JJWT
            builder.signWith((PrivateKey) privateKey, MlDsaJwsAlgorithm.forKey(privateKey));
        } else {
            builder.signWith(privateKey);
        }
        // Builds the JWT and serializes it to a compact, URL-safe string
        return builder.compact();
    }

    /**
     * REF283-5: Builds a parser for the verification key, ML-DSA (post-quantum) algorithms are registered automatically.
     *
     * @param verifyKey SecretKey (HMAC) or PublicKey (RSA, EC, ML-DSA)
     */
    public static JwtParser buildParser(Key verifyKey) {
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

    public static Jws<Claims> parseJWT(Key verifyKey, String token) {
        if (verifyKey instanceof SecretKey) {
            return parseJWT((SecretKey) verifyKey, token);
        } else if (verifyKey instanceof PublicKey) {
            return parseJWT((PublicKey) verifyKey, token);
        } else {
            throw new IllegalArgumentException("Unsupported Key type: " + verifyKey.getClass().getName());
        }
    }

    public static Jws<Claims> parseJWT(SecretKey jwtRootSigningKey, String token) {
        JwtParser parser = Jwts.parser() // (1)
                .json(new Jackson3Deserializer(jackson3ObjectMapper)) // REF275-1: Enforce JJWT to use Jackson 3
                .verifyWith(jwtRootSigningKey) // (2)
                .build(); // (3)
        return parseJWT(parser, token); // (4)
    }

    public static Jws<Claims> parseJWT(PublicKey publicKey, String token) {
        /* REF283-5
        JwtParser parser = Jwts.parser() // (1)
                .json(new Jackson3Deserializer(jackson3ObjectMapper)) // REF275-1: Enforce JJWT to use Jackson 3
                .verifyWith(publicKey) // (2)
                .build(); // (3)
        return parseJWT(parser, token); // (4)*/
        return parseJWT(buildParser(publicKey), token); // REF283-5
    }

    /*public static Jws<Claims> parseJWT(byte[] jwtRootSigningKey, String token) {
        JwtParser parser = Jwts.parser() // (1)
                .verifyWith(jwtRootSigningKey) // (2)
                .build(); // (3)
        return parser.parseClaimsJws(token); // (4)
    }*/

    public static Jws<Claims> parseJWT(String token) {
        return parseJWT(jwtParser, token);
    }

    public static Jws<Claims> parseJWT(JwtParser parser, String token) {
        if (parser == null) {
            throw new UnsupportedOperationException(ERROR_NO_CFG);
        }
        //return parser.parseClaimsJws(token); // (4)
        return parser.parseSignedClaims(token);
    }

}
