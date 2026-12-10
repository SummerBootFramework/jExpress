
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

package org.summerboot.jexpress.security.token.jwt.jjwt;


import io.jsonwebtoken.security.SecureDigestAlgorithm;
import io.jsonwebtoken.security.SecureRequest;
import io.jsonwebtoken.security.SecurityException;
import io.jsonwebtoken.security.VerifySecureDigestRequest;
import org.bouncycastle.jcajce.spec.MLDSAParameterSpec;
import org.summerboot.jexpress.security.BcProvider;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.util.List;

/**
 * REF283-5: JWS signature algorithm ML-DSA (FIPS 204, post-quantum) for JJWT, JOSE ids: ML-DSA-44, ML-DSA-65, ML-DSA-87.
 * Register it on the parser with {@code Jwts.parser().sig().add(alg)}, see {@link JwtAgentJjwtImpl}.
 *
 * @author Changski Tie Zheng Zhang å¼ é“é“®, é­æ³½åŒ—, æœæ—ºè´¢, æœå¯Œè´µ
 */

public final class MlDsaJwsAlgorithm implements SecureDigestAlgorithm<PrivateKey, PublicKey> {

    public static final MlDsaJwsAlgorithm ML_DSA_44 = new MlDsaJwsAlgorithm("ML-DSA-44", MLDSAParameterSpec.ml_dsa_44);
    public static final MlDsaJwsAlgorithm ML_DSA_65 = new MlDsaJwsAlgorithm("ML-DSA-65", MLDSAParameterSpec.ml_dsa_65);
    public static final MlDsaJwsAlgorithm ML_DSA_87 = new MlDsaJwsAlgorithm("ML-DSA-87", MLDSAParameterSpec.ml_dsa_87);

    private final String id;
    private final MLDSAParameterSpec spec;

    private MlDsaJwsAlgorithm(String id, MLDSAParameterSpec spec) {
        this.id = id;
        this.spec = spec;
    }

    public static List<MlDsaJwsAlgorithm> all() {
        return List.of(ML_DSA_44, ML_DSA_65, ML_DSA_87);
    }

    /**
     * @return the algorithm with this JOSE id, or null
     */
    public static MlDsaJwsAlgorithm forId(String id) {
        for (MlDsaJwsAlgorithm alg : all()) {
            if (alg.id.equals(id)) {
                return alg;
            }
        }
        return null;
    }

    public static boolean isMlDsa(Key key) {
        return key != null && key.getAlgorithm() != null && key.getAlgorithm().toUpperCase().startsWith("ML-DSA");
    }

    private static boolean jdkMlDsa() {
        return org.summerboot.jexpress.security.PqcKemUtil.isJdkMlDsa();
    }

    /**
     * Keys loaded from X.509/PKCS#8 only report the generic "ML-DSA", so the parameter set comes from the key OID.
     * Keys are converted to the provider that performs the signature (JDK 24+ native, otherwise BouncyCastle).
     */
    private static Key toProviderKey(Key key) throws GeneralSecurityException {
        boolean bcKey = key.getClass().getName().startsWith("org.bouncycastle.");
        if (bcKey != jdkMlDsa()) {
            return key;
        }
        java.security.KeyFactory kf = jdkMlDsa() ? java.security.KeyFactory.getInstance("ML-DSA") : java.security.KeyFactory.getInstance("ML-DSA", BcProvider.provider());
        if (key instanceof PublicKey) {
            return kf.generatePublic(new java.security.spec.X509EncodedKeySpec(key.getEncoded()));
        }
        return kf.generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(key.getEncoded()));
    }

    private static Signature newSignature() throws GeneralSecurityException {
        return jdkMlDsa() ? Signature.getInstance("ML-DSA") : Signature.getInstance("ML-DSA", BcProvider.provider());
    }

    private static String paramName(Key key) {
        try {
            byte[] encoded = key.getEncoded();
            org.bouncycastle.asn1.ASN1Sequence seq = org.bouncycastle.asn1.ASN1Sequence.getInstance(encoded);
            Object algId = seq.getObjectAt(0) instanceof org.bouncycastle.asn1.ASN1Integer ? seq.getObjectAt(1) : seq.getObjectAt(0); // PKCS#8 or X.509
            String oid = org.bouncycastle.asn1.ASN1ObjectIdentifier.getInstance(org.bouncycastle.asn1.ASN1Sequence.getInstance(algId).getObjectAt(0)).getId();
            switch (oid) {
                case "2.16.840.1.101.3.4.3.17":
                    return "ML-DSA-44";
                case "2.16.840.1.101.3.4.3.18":
                    return "ML-DSA-65";
                case "2.16.840.1.101.3.4.3.19":
                    return "ML-DSA-87";
                default:
                    break;
            }
        } catch (RuntimeException ignored) {
            // fall through to the algorithm name
        }
        return key.getAlgorithm();
    }

    /**
     * @param key an ML-DSA key
     * @return the algorithm matching the key parameter set
     */
    public static MlDsaJwsAlgorithm forKey(Key key) {
        if (key != null && key.getAlgorithm() != null) {
            String name = paramName(key);
            for (MlDsaJwsAlgorithm alg : all()) {
                if (alg.id.equalsIgnoreCase(name)) {
                    return alg;
                }
            }
        }
        throw new IllegalArgumentException("Not an ML-DSA-44/65/87 key: " + (key == null ? null : key.getAlgorithm()));
    }

    public KeyPair generateKeyPair() throws GeneralSecurityException {
        if (jdkMlDsa()) {
            KeyPairGenerator jdkKpg = KeyPairGenerator.getInstance(id);
            return jdkKpg.generateKeyPair();
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("ML-DSA", BcProvider.provider());
        kpg.initialize(spec);
        return kpg.generateKeyPair();
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public byte[] digest(SecureRequest<InputStream, PrivateKey> request) throws SecurityException {
        try {
            return sign(request.getKey(), request.getPayload().readAllBytes());
        } catch (IOException ex) {
            throw new SecurityException("Unable to compute " + id + " signature", ex);
        }
    }

    /**
     * Independent of any JWT library, so other implementations (e.g. Nimbus) can use it.
     *
     * @param privateKey   an ML-DSA private key
     * @param signingInput the JWS signing input (header.payload)
     * @return the raw signature
     */
    public byte[] sign(PrivateKey privateKey, byte[] signingInput) {
        try {
            Signature signature = newSignature();
            signature.initSign((PrivateKey) toProviderKey(privateKey));
            signature.update(signingInput);
            return signature.sign();
        } catch (GeneralSecurityException ex) {
            throw new SecurityException("Unable to compute " + id + " signature", ex);
        }
    }

    /**
     * @return true if the signature is valid and the key parameter set is the one of this algorithm
     */
    public boolean verify(PublicKey publicKey, byte[] signingInput, byte[] signatureBytes) {
        try {
            if (!id.equalsIgnoreCase(paramName(publicKey))) { // the key parameter set must match the JWS alg header
                return false;
            }
            Signature signature = newSignature();
            signature.initVerify((PublicKey) toProviderKey(publicKey));
            signature.update(signingInput);
            return signature.verify(signatureBytes);
        } catch (GeneralSecurityException ex) {
            throw new SecurityException("Unable to verify " + id + " signature", ex);
        }
    }

    @Override
    public boolean verify(VerifySecureDigestRequest<PublicKey> request) throws SecurityException {
        try {
            return verify(request.getKey(), request.getPayload().readAllBytes(), request.getDigest());
        } catch (IOException ex) {
            throw new SecurityException("Unable to verify " + id + " signature", ex);
        }
    }
}