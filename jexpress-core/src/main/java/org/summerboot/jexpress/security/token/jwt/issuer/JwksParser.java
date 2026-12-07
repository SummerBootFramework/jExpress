package org.summerboot.jexpress.security.token.jwt.issuer;

import tools.jackson.databind.ObjectMapper;

import java.math.BigInteger;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.PublicKey;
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
 * symmetric (oct) keys, keys carrying private parameters, use=enc keys and unknown key types are skipped.
 */
public final class JwksParser {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> PRIVATE_PARAMS = Set.of("d", "p", "q", "dp", "dq", "qi", "oth", "k");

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
            return KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(bigInt(jwk.get("n")), bigInt(jwk.get("e"))));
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
            return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(bigInt(jwk.get("x")), bigInt(jwk.get("y"))), spec));
        }
        return null;
    }

    private static BigInteger bigInt(Object base64Url) {
        return new BigInteger(1, Base64.getUrlDecoder().decode(str(base64Url)));
    }

    private static String str(Object o) {
        return o instanceof String s ? s : null;
    }
}
