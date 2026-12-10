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

import tools.jackson.databind.ObjectMapper;

import java.math.BigInteger;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the verification keys of a JWKS document (RFC 7517). Only RSA and EC public keys usable for signatures and having a kid are returned;
 * symmetric (oct) keys, keys carrying private parameters, use=enc keys, unknown key types, RSA keys below 2048 bits (or above 8192, or with an unusual exponent) and EC points that are not
 * on the curve are skipped.
 */
public final class JwksParser {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> PRIVATE_PARAMS = Set.of("d", "p", "q", "dp", "dq", "qi", "oth", "k");
    private static final int MIN_RSA_BITS = 2048;
    private static final int MAX_RSA_BITS = 8192;
    private static final int MAX_RSA_EXPONENT_BITS = 32;

    private JwksParser() {
    }

    /**
     * @return kid to public key, never null
     * @throws IllegalArgumentException if json is not a JWKS document
     */
    @SuppressWarnings("unchecked")
    public static Map<String, PublicKey> parse(String json) {
        if (json == null) {
            throw new IllegalArgumentException("JWKS is null");
        }
        Object root;
        try {
            root = MAPPER.readValue(json, Object.class);
        } catch (Exception ex) {
            throw new IllegalArgumentException("JWKS is not valid JSON: " + ex.getMessage(), ex);
        }
        if (!(root instanceof Map<?, ?> doc)) {
            throw new IllegalArgumentException("JWKS must be a JSON object");
        }
        Object keys = doc.get("keys");
        Map<String, PublicKey> result = new LinkedHashMap<>();
        if (keys == null) {
            return result;
        }
        if (!(keys instanceof List<?> list)) {
            throw new IllegalArgumentException("JWKS \"keys\" must be an array");
        }
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> jwk)) {
                continue;
            }
            String kid = str(jwk.get("kid"));
            if (kid == null || kid.isBlank() || result.containsKey(kid) || !usableForSignature((Map<String, Object>) jwk)) {
                continue;
            }
            try {
                PublicKey key = toPublicKey((Map<String, Object>) jwk);
                if (key != null) {
                    result.put(kid, key);
                }
            } catch (Exception ex) {
                // a malformed key must not make the other keys unusable
            }
        }
        return result;
    }

    private static boolean usableForSignature(Map<String, Object> jwk) {
        Object use = jwk.get("use");
        if (use != null && !"sig".equals(use)) {
            return false;
        }
        for (String p : PRIVATE_PARAMS) {
            if (jwk.containsKey(p)) {
                return false;
            }
        }
        return true;
    }

    private static PublicKey toPublicKey(Map<String, Object> jwk) throws Exception {
        String kty = str(jwk.get("kty"));
        if ("RSA".equals(kty)) {
            BigInteger n = bigInt(jwk.get("n"));
            BigInteger e = bigInt(jwk.get("e"));
            if (n.bitLength() < MIN_RSA_BITS || n.bitLength() > MAX_RSA_BITS) {
                throw new IllegalArgumentException("RSA key size must be " + MIN_RSA_BITS + ".." + MAX_RSA_BITS + " bits: " + n.bitLength());
            }
            if (!e.testBit(0) || e.compareTo(BigInteger.valueOf(3)) < 0 || e.bitLength() > MAX_RSA_EXPONENT_BITS) { // odd, >= 3 and small: a huge exponent makes every verification expensive
                throw new IllegalArgumentException("Invalid RSA public exponent");
            }
            return KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, e));
        }
        if ("EC".equals(kty)) {
            String curve = switch (String.valueOf(jwk.get("crv"))) {
                case "P-256" -> "secp256r1";
                case "P-384" -> "secp384r1";
                case "P-521" -> "secp521r1";
                default -> null;
            };
            if (curve == null) {
                return null;
            }
            AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
            params.init(new ECGenParameterSpec(curve));
            ECParameterSpec spec = params.getParameterSpec(ECParameterSpec.class);
            ECPoint point = new ECPoint(bigInt(jwk.get("x")), bigInt(jwk.get("y")));
            requireOnCurve(point, spec);
            return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, spec));
        }
        return null;
    }

    /**
     * Rejects a point that is not on the curve (invalid curve attack): 0 &lt;= x,y &lt; p and y^2 = x^3 + ax + b (mod p).
     */
    static void requireOnCurve(ECPoint point, ECParameterSpec spec) {
        BigInteger p = ((ECFieldFp) spec.getCurve().getField()).getP();
        BigInteger x = point.getAffineX();
        BigInteger y = point.getAffineY();
        if (x.signum() < 0 || x.compareTo(p) >= 0 || y.signum() < 0 || y.compareTo(p) >= 0) {
            throw new IllegalArgumentException("EC point coordinate out of range");
        }
        BigInteger left = y.multiply(y).mod(p);
        BigInteger right = x.multiply(x).multiply(x).add(spec.getCurve().getA().multiply(x)).add(spec.getCurve().getB()).mod(p);
        if (!left.equals(right)) {
            throw new IllegalArgumentException("EC point is not on the curve");
        }
    }

    private static BigInteger bigInt(Object base64Url) {
        return new BigInteger(1, Base64.getUrlDecoder().decode(str(base64Url)));
    }

    private static String str(Object o) {
        return o instanceof String s ? s : null;
    }
}
