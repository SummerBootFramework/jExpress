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

package org.summerboot.jexpress.security.token.jwt.nimbus;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.bouncycastle.operator.OperatorCreationException;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.security.EncryptionUtil;
import org.summerboot.jexpress.security.token.jwt.JwtAgent;
import org.summerboot.jexpress.security.token.jwt.JwtAuthException;
import org.summerboot.jexpress.security.token.jwt.JwtClaims;
import org.summerboot.jexpress.security.token.jwt.JwtClaimsBuilder;
import org.summerboot.jexpress.security.token.jwt.JwtExpiredException;
import org.summerboot.jexpress.security.token.jwt.jjwt.MlDsaJwsAlgorithm;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.text.ParseException;
import java.time.Duration;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JwtAgent backed by Nimbus JOSE + JWT, supports HMAC, RSA, EC and ML-DSA (post-quantum, JDK 24+ native or BouncyCastle) keys.
 * <p>
 * Nimbus does not choose or restrict the algorithm for you, so this class does it: the signing algorithm is derived from the key
 * (the same choice as jjwt), and when verifying, the token algorithm must belong to the family of the key type and fit the key size.
 * This prevents "alg":"none" and HMAC-with-public-key algorithm confusion.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class JwtAgentNimbusImpl implements JwtAgent {

    private static final Set<JWSAlgorithm> HMAC_ALGS = Set.of(JWSAlgorithm.HS256, JWSAlgorithm.HS384, JWSAlgorithm.HS512);
    private static final Set<JWSAlgorithm> RSA_ALGS = Set.of(JWSAlgorithm.RS256, JWSAlgorithm.RS384, JWSAlgorithm.RS512, JWSAlgorithm.PS256, JWSAlgorithm.PS384, JWSAlgorithm.PS512);
    private static final Set<JWSAlgorithm> EC_ALGS = Set.of(JWSAlgorithm.ES256, JWSAlgorithm.ES384, JWSAlgorithm.ES512);
    private static final int MIN_HMAC_KEY_BYTES = 32;

    private final SecureRandom random = new SecureRandom();

    private volatile Key signingKey;
    private volatile Key verifyKey;
    private volatile String kid = "jExpress";
    private volatile Duration acceptedMaxTtl;
    private static final tools.jackson.databind.ObjectMapper JSON = new tools.jackson.databind.ObjectMapper();

    private static String errorNoCfg() {
        return "JWT is not configured at " + BackOffice.agent.getAuthConfigFileName();
    }

    private static boolean isMlDsa(Key key) {
        return MlDsaJwsAlgorithm.isMlDsa(key);
    }

    @Override
    public JwtAgent init(String symmetricKey, File privateKeyFile, String privateKeyPwd, File publicKeyFile, Duration acceptedMaxTtl) throws GeneralSecurityException, IOException, OperatorCreationException {
        this.acceptedMaxTtl = acceptedMaxTtl;
        // 1. try symmetric key first, if not found then try asymmetric keys
        if (symmetricKey != null) {
            Key key = parseSymmetricKey(symmetricKey);
            signingKey = key;
            verifyKey = key;
        }
        // 2. try asymmetric signing (private) key, overrides symmetric signing key if both are provided
        if (privateKeyFile != null) {
            Key key = EncryptionUtil.loadPrivateKey(privateKeyFile, privateKeyPwd == null ? null : privateKeyPwd.toCharArray()); // null or empty: unencrypted key
            signingKey = key;
        }
        // 3. try asymmetric parser (public) key, overrides symmetric parser key if both are provided
        if (publicKeyFile != null) {
            // only a "-----BEGIN PUBLIC KEY-----" PEM or an X.509 certificate (PEM/DER) is accepted, algorithm auto-detected
            EncryptionUtil.KeyFileType type = EncryptionUtil.detectPublicKeyFileType(publicKeyFile);
            PublicKey publicKey = EncryptionUtil.loadPublicKey(type, publicKeyFile);
            verifyKey = publicKey;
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
        try {
            if (publicKey instanceof RSAPublicKey rsa) {
                return new RSAKey.Builder(rsa).build().computeThumbprint().toString();
            }
            if (publicKey instanceof ECPublicKey ec) {
                return new ECKey.Builder(Curve.forECParameterSpec(ec.getParams()), ec).build().computeThumbprint().toString();
            }
            if (isMlDsa(publicKey)) {
                return mlDsaThumbprint(publicKey);
            }
        } catch (JOSEException | IllegalStateException ex) {
            throw new JwtAuthException("Failed to compute kid: " + ex.getMessage(), ex);
        }
        throw new IllegalArgumentException("Unsupported Key type: " + (publicKey == null ? null : publicKey.getAlgorithm()));
    }

    // RFC 7638 style SHA-256 thumbprint of the JWK {"alg","kty":"AKP","pub"} used for post-quantum keys, members in lexicographic order
    private static String mlDsaThumbprint(PublicKey publicKey) {
        try {
            String alg = MlDsaJwsAlgorithm.forKey(publicKey).getId();
            byte[] pub = org.bouncycastle.asn1.x509.SubjectPublicKeyInfo.getInstance(publicKey.getEncoded()).getPublicKeyData().getBytes();
            String json = "{\"alg\":\"" + alg + "\",\"kty\":\"AKP\",\"pub\":\"" + Base64.getUrlEncoder().withoutPadding().encodeToString(pub) + "\"}";
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException | RuntimeException ex) {
            throw new JwtAuthException("Failed to compute kid: " + ex.getMessage(), ex);
        }
    }

    @Override
    public String generateHmacKey(String algorithm) {
        int bytes = switch (algorithm) {
            case "HS256" -> 32;
            case "HS384" -> 48;
            case "HS512" -> 64;
            default -> throw new IllegalArgumentException("invalid algorithm: " + algorithm + ", valid values: <HS256, HS384, HS512>");
        };
        byte[] key = new byte[bytes];
        random.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    @Override
    public Key parseSymmetricKey(String encodedKey) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encodedKey);
        } catch (IllegalArgumentException ex) {
            throw new JwtAuthException("Invalid symmetric key: " + ex.getMessage(), ex);
        }
        if (bytes.length < MIN_HMAC_KEY_BYTES) {
            throw new JwtAuthException("Invalid symmetric key: shorter than 256 bits", null);
        }
        return new SecretKeySpec(bytes, bytes.length >= 64 ? "HmacSHA512" : bytes.length >= 48 ? "HmacSHA384" : "HmacSHA256");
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
        // same claim order as jjwt: standard claims first, then the audience, then the custom claims
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        putIfNotNull(payload, JwtClaims.ID, c.getId());
        putIfNotNull(payload, JwtClaims.ISSUER, c.getIssuer());
        putIfNotNull(payload, JwtClaims.SUBJECT, c.getSubject());
        putIfNotNull(payload, JwtClaims.EXPIRATION, c.getExpiration() == null ? null : c.getExpiration().getTime() / 1000);
        putIfNotNull(payload, JwtClaims.ISSUED_AT, c.getIssuedAt() == null ? null : c.getIssuedAt().getTime() / 1000);
        putIfNotNull(payload, JwtClaims.NOT_BEFORE, c.getNotBefore() == null ? null : c.getNotBefore().getTime() / 1000);
        if (!c.getAudience().isEmpty()) {
            payload.put(JwtClaims.AUDIENCE, List.copyOf(c.getAudience())); // always an array like jjwt, Nimbus writes a single audience as a string
        }
        for (Map.Entry<String, Object> e : c.asMap().entrySet()) {
            if (!JWTClaimsSet.getRegisteredNames().contains(e.getKey())) {
                putIfNotNull(payload, e.getKey(), e.getValue());
            }
        }
        try {
            JWSHeader.Builder header = new JWSHeader.Builder(algorithmFor(key)).type(JOSEObjectType.JWT);
            String currentKid = kid;
            if (currentKid != null && !currentKid.isBlank()) {
                header.keyID(currentKid); // lets verifiers pick the key from a JWKS
            }
            JWSObject jws = new JWSObject(header.build(), new Payload(JSON.writeValueAsString(payload))); // Nimbus' own Map serialization does not keep the order
            jws.sign(signerFor(key));
            return jws.serialize();
        } catch (JOSEException | IllegalStateException ex) {
            throw new JwtAuthException("Failed to sign JWT: " + ex.getMessage(), ex);
        }
    }

    private static void putIfNotNull(Map map, String name, Object value) {
        if (value != null) {
            map.put(name, value);
        }
    }

    // the strongest algorithm the key size allows, same as jjwt
    private static JWSAlgorithm algorithmFor(Key key) {
        if (key instanceof SecretKey secret) {
            int bytes = secret.getEncoded().length;
            return bytes >= 64 ? JWSAlgorithm.HS512 : bytes >= 48 ? JWSAlgorithm.HS384 : JWSAlgorithm.HS256;
        }
        if (key instanceof RSAPrivateKey rsa) {
            int bits = rsa.getModulus().bitLength();
            return bits >= 4096 ? JWSAlgorithm.RS512 : bits >= 3072 ? JWSAlgorithm.RS384 : JWSAlgorithm.RS256;
        }
        if (key instanceof ECPrivateKey ec) {
            int bits = ec.getParams().getOrder().bitLength();
            return bits >= 521 ? JWSAlgorithm.ES512 : bits >= 384 ? JWSAlgorithm.ES384 : JWSAlgorithm.ES256;
        }
        if (isMlDsa(key) && key instanceof PrivateKey) {
            return new JWSAlgorithm(MlDsaJwsAlgorithm.forKey(key).getId()); // the parameter set of the key
        }
        throw new JwtAuthException("Unsupported signing Key type: " + (key == null ? null : key.getAlgorithm()), null);
    }

    private static JWSSigner signerFor(Key key) throws JOSEException {
        if (key instanceof SecretKey secret) {
            return new MACSigner(secret);
        }
        if (key instanceof RSAPrivateKey rsa) {
            return new RSASSASigner(rsa);
        }
        if (key instanceof ECPrivateKey ec) {
            return new ECDSASigner(ec);
        }
        if (isMlDsa(key) && key instanceof PrivateKey pk) {
            return new MlDsaNimbus.Signer(pk);
        }
        throw new JwtAuthException("Unsupported signing Key type: " + (key == null ? null : key.getAlgorithm()), null);
    }

    @Override
    public JwtClaims parse(String token) {
        return parse(verifyKey, token);
    }

    @Override
    public JwtClaims parse(Key key, String token) {
        if (key == null) {
            throw new UnsupportedOperationException(errorNoCfg());
        }
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            JWSAlgorithm alg = jwt.getHeader().getAlgorithm();
            if (!verifier(key, alg).verify(jwt.getHeader(), jwt.getSigningInput(), jwt.getSignature())) {
                throw new JwtAuthException("JWT signature does not match", null);
            }
            JwtClaims claims = new JwtClaims(jwt.getJWTClaimsSet().getClaims());
            if (claims.isExpired()) {
                throw new JwtExpiredException("JWT expired at " + claims.getExpiration(), null);
            }
            Date nbf = claims.getNotBefore();
            if (nbf != null && nbf.getTime() > System.currentTimeMillis()) {
                throw new JwtAuthException("JWT not valid before " + nbf, null);
            }
            return claims.check(acceptedMaxTtl);
        } catch (ParseException | JOSEException | IllegalArgumentException ex) {
            throw new JwtAuthException(JwtAuthException.safe(ex.getMessage(), 300), ex); // REF283-15: the message of a parser may quote the token
        }
    }

    // the token algorithm must belong to the family of the key, never trust the token header to choose
    private static JWSVerifier verifier(Key key, JWSAlgorithm alg) throws JOSEException {
        if (key instanceof SecretKey secret && HMAC_ALGS.contains(alg)) {
            int minBytes = alg.equals(JWSAlgorithm.HS512) ? 64 : alg.equals(JWSAlgorithm.HS384) ? 48 : 32;
            if (secret.getEncoded().length < minBytes) {
                throw new JwtAuthException("Key is too short for " + JwtAuthException.safe(alg), null); // REF283-15
            }
            return new MACVerifier(secret);
        }
        if (key instanceof RSAPublicKey rsa && RSA_ALGS.contains(alg)) {
            return new RSASSAVerifier(rsa);
        }
        if (key instanceof ECPublicKey ec && EC_ALGS.contains(alg)) {
            return new ECDSAVerifier(ec);
        }
        if (isMlDsa(key) && key instanceof PublicKey pk && MlDsaNimbus.isMlDsaAlgorithm(alg)) {
            return new MlDsaNimbus.Verifier(pk); // the key parameter set must also match alg, checked while verifying
        }
        throw new JwtAuthException("Algorithm " + JwtAuthException.safe(alg) + " is not allowed for key type " + (key == null ? null : key.getAlgorithm()), null); // REF283-15
    }
}
