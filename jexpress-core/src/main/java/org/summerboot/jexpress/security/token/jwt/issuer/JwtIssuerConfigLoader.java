package org.summerboot.jexpress.security.token.jwt.issuer;

import tools.jackson.databind.ObjectMapper;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads and validates the issuer channels file, see the AuthConfig jwt.issuers.file setting.
 * Relative key file paths are resolved against the directory of the channels file.
 */
public final class JwtIssuerConfigLoader {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> ALLOWED_ALGORITHMS = Set.of("RS256", "RS384", "RS512", "PS256", "PS384", "PS512", "ES256", "ES384", "ES512");

    private JwtIssuerConfigLoader() {
    }

    public static List<JwtIssuerConfig> load(File file) throws IOException {
        File base = file.getAbsoluteFile().getParentFile();
        return parse(Files.readString(file.toPath(), StandardCharsets.UTF_8), base);
    }

    /**
     * @throws IllegalArgumentException if the document is invalid, the message tells what and where
     */
    public static List<JwtIssuerConfig> parse(String json, File baseDir) {
        Object root;
        try {
            root = MAPPER.readValue(json, Object.class);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid JWT issuers JSON: " + ex.getMessage(), ex);
        }
        if (!(root instanceof Map<?, ?> doc) || !(doc.get("issuers") instanceof List<?> issuers)) {
            throw new IllegalArgumentException("JWT issuers JSON must be an object with an \"issuers\" array");
        }
        List<JwtIssuerConfig> result = new ArrayList<>();
        Set<String> names = new HashSet<>();
        Set<String> issSet = new HashSet<>();
        int i = 0;
        for (Object o : issuers) {
            String where = "issuers[" + i++ + "]";
            if (!(o instanceof Map<?, ?> m)) {
                throw new IllegalArgumentException(where + " must be an object");
            }
            JwtIssuerConfig cfg = parseIssuer(m, where, baseDir);
            if (!names.add(cfg.name())) {
                throw new IllegalArgumentException(where + ": duplicated name " + cfg.name());
            }
            if (!issSet.add(cfg.iss())) {
                throw new IllegalArgumentException(where + ": duplicated iss " + cfg.iss());
            }
            result.add(cfg);
        }
        return result;
    }

    private static JwtIssuerConfig parseIssuer(Map<?, ?> m, String where, File baseDir) {
        String name = requiredString(m, "name", where);
        String iss = requiredString(m, "iss", where);
        where = where + "(" + name + ")";

        Set<String> algorithms = stringSet(m.get("algorithms"), "algorithms", where);
        if (algorithms.isEmpty()) {
            throw new IllegalArgumentException(where + ": algorithms is required");
        }
        for (String alg : algorithms) {
            if (!ALLOWED_ALGORITHMS.contains(alg)) {
                throw new IllegalArgumentException(where + ": algorithm " + alg + " is not allowed, valid values: " + new java.util.TreeSet<>(ALLOWED_ALGORITHMS));
            }
        }
        Set<String> allowedKids = stringSet(m.get("allowedKids"), "allowedKids", where);

        List<StaticKeyConfig> keys = new ArrayList<>();
        Object keysNode = m.get("keys");
        if (keysNode != null) {
            if (!(keysNode instanceof List<?> list)) {
                throw new IllegalArgumentException(where + ": keys must be an array");
            }
            for (Object k : list) {
                if (!(k instanceof Map<?, ?> km)) {
                    throw new IllegalArgumentException(where + ": keys items must be objects");
                }
                String path = requiredString(km, "file", where + ".keys");
                File f = new File(path);
                if (!f.isAbsolute() && !path.startsWith("/") && !path.startsWith("\\")) {
                    f = new File(baseDir, path);
                }
                keys.add(new StaticKeyConfig(optionalString(km, "kid", where + ".keys"), f));
            }
        }

        JwksConfig jwks = null;
        Object jwksNode = m.get("jwks");
        if (jwksNode != null) {
            if (!(jwksNode instanceof Map<?, ?> jm)) {
                throw new IllegalArgumentException(where + ": jwks must be an object");
            }
            jwks = parseJwks(jm, where + ".jwks");
        }
        if (keys.isEmpty() && jwks == null) {
            throw new IllegalArgumentException(where + ": keys or jwks is required");
        }
        return new JwtIssuerConfig(name, iss, algorithms, allowedKids, keys, jwks);
    }

    private static JwksConfig parseJwks(Map<?, ?> jm, String where) {
        String url = requiredString(jm, "url", where);
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(where + ".url is invalid: " + url, ex);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new IllegalArgumentException(where + ".url must be an https URL: " + url);
        }
        return new JwksConfig(uri,
                Duration.ofMinutes(positive(jm, "cacheTtlMinutes", 10, where)),
                Duration.ofSeconds(positive(jm, "refreshCooldownSeconds", 30, where)),
                Duration.ofMinutes(positive(jm, "maxStaleMinutes", 1440, where)),
                Duration.ofSeconds(positive(jm, "retryIntervalSeconds", 60, where)),
                Duration.ofSeconds(positive(jm, "connectTimeoutSeconds", 3, where)),
                Duration.ofSeconds(positive(jm, "readTimeoutSeconds", 5, where)));
    }

    private static long positive(Map<?, ?> m, String key, long defaultValue, String where) {
        Object v = m.get(key);
        if (v == null) {
            return defaultValue;
        }
        if (!(v instanceof Number n) || n.longValue() <= 0) {
            throw new IllegalArgumentException(where + "." + key + " must be a positive number");
        }
        return n.longValue();
    }

    private static String requiredString(Map<?, ?> m, String key, String where) {
        String v = optionalString(m, key, where);
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException(where + ": " + key + " is required");
        }
        return v;
    }

    private static String optionalString(Map<?, ?> m, String key, String where) {
        Object v = m.get(key);
        if (v == null) {
            return null;
        }
        if (!(v instanceof String s)) {
            throw new IllegalArgumentException(where + ": " + key + " must be a string");
        }
        return s;
    }

    private static Set<String> stringSet(Object node, String key, String where) {
        Set<String> set = new LinkedHashSet<>();
        if (node == null) {
            return set;
        }
        if (!(node instanceof List<?> list)) {
            throw new IllegalArgumentException(where + ": " + key + " must be an array");
        }
        for (Object o : list) {
            if (!(o instanceof String s) || s.isBlank()) {
                throw new IllegalArgumentException(where + ": " + key + " items must be non-blank strings");
            }
            if (!set.add(s)) {
                throw new IllegalArgumentException(where + ": " + key + " has a duplicated item " + s);
            }
        }
        return set;
    }
}
