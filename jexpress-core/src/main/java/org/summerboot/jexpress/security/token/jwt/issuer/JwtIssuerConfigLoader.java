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

package org.summerboot.jexpress.security.token.jwt.issuer;

import org.summerboot.jexpress.boot.config.DeferredLog;
import org.summerboot.jexpress.security.token.jwt.JwtClaims;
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
    private static final DeferredLog log = DeferredLog.of(JwtIssuerConfigLoader.class); // REF283-17
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> ALLOWED_ALGORITHMS = Set.of("RS256", "RS384", "RS512", "PS256", "PS384", "PS512", "ES256", "ES384", "ES512");

    private JwtIssuerConfigLoader() {
    }

    public static List<JwtIssuerConfig> load(File file) throws IOException {
        return load(file, JwtIssuerConfig.DEFAULT_GROUPS_CLAIM);
    }

    public static List<JwtIssuerConfig> load(File file, String defaultGroupsClaim) throws IOException {
        File base = file.getAbsoluteFile().getParentFile();
        return parse(Files.readString(file.toPath(), StandardCharsets.UTF_8), base, defaultGroupsClaim);
    }

    public static List<JwtIssuerConfig> parse(String json, File baseDir) {
        return parse(json, baseDir, JwtIssuerConfig.DEFAULT_GROUPS_CLAIM);
    }

    /**
     * @param defaultGroupsClaim the groupsClaim of the channels that do not set one
     * @throws IllegalArgumentException if the document is invalid, the message tells what and where
     */
    public static List<JwtIssuerConfig> parse(String json, File baseDir, String defaultGroupsClaim) {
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
        Set<String> prefixSet = new HashSet<>();
        int i = 0;
        for (Object o : issuers) {
            String where = "issuers[" + i++ + "]";
            if (!(o instanceof Map<?, ?> m)) {
                throw new IllegalArgumentException(where + " must be an object");
            }
            JwtIssuerConfig cfg = parseIssuer(m, where, baseDir, defaultGroupsClaim);
            if (!names.add(cfg.name())) {
                throw new IllegalArgumentException(where + ": duplicated name " + cfg.name());
            }
            if (!issSet.add(cfg.iss())) {
                throw new IllegalArgumentException(where + ": duplicated iss " + cfg.iss());
            }
            if (!cfg.groupPrefix().isEmpty() && !prefixSet.add(cfg.groupPrefix())) {
                throw new IllegalArgumentException(where + ": duplicated groupPrefix " + cfg.groupPrefix());
            }
            result.add(cfg);
        }
        return result;
    }

    private static JwtIssuerConfig parseIssuer(Map<?, ?> m, String where, File baseDir, String defaultGroupsClaim) {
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
            jwks = parseJwks(jm, where + ".jwks", iss);
        }
        if (keys.isEmpty() && jwks == null) {
            throw new IllegalArgumentException(where + ": keys or jwks is required");
        }
        // REF283-14
        Set<String> audience = stringSet(m.get("audience"), "audience", where);
        Object audienceRequiredNode = m.get("audienceRequired");
        if (audienceRequiredNode != null && !(audienceRequiredNode instanceof Boolean)) {
            throw new IllegalArgumentException(where + ": audienceRequired must be true or false");
        }
        boolean audienceRequired = !Boolean.FALSE.equals(audienceRequiredNode);
        if (audience.isEmpty() && audienceRequired) { // REF283-16.2, REF283-18.5
            throw new IllegalArgumentException(where + ": audience is required (the aud of this service at the issuer), or set audienceRequired to false to accept any aud");
        }
        String groupsClaim = optionalString(m, "groupsClaim", where);
        if (groupsClaim == null) {
            groupsClaim = defaultGroupsClaim;
        } else if (groupsClaim.isBlank() || JwtClaims.AUDIENCE.equals(groupsClaim)) {
            throw new IllegalArgumentException(where + ": groupsClaim must not be blank or aud (aud identifies the recipient, not the groups of the caller)");
        }
        Set<String> allowedGroups = stringSet(m.get("allowedGroups"), "allowedGroups", where);
        Map<String, String> groupMapping = new java.util.LinkedHashMap<>();
        Object mappingNode = m.get("groupMapping");
        if (mappingNode != null) {
            if (!(mappingNode instanceof Map<?, ?> mm)) {
                throw new IllegalArgumentException(where + ": groupMapping must be an object");
            }
            for (Map.Entry<?, ?> e : mm.entrySet()) {
                if (!(e.getKey() instanceof String k) || k.isBlank() || !(e.getValue() instanceof String v) || v.isBlank()) {
                    throw new IllegalArgumentException(where + ": groupMapping must map non-blank strings to non-blank strings");
                }
                groupMapping.put(k, v);
            }
        }
        if (allowedGroups.isEmpty() && groupMapping.isEmpty()) {
            log.warn("JWT issuer channel {} has no allowedGroups and no groupMapping: its tokens are authenticated but granted no group", name);
        }
        String groupPrefix = optionalString(m, "groupPrefix", where);
        if (groupPrefix == null) {
            if (name.contains(".")) { // the default prefix is name + ".", a "." in the name would let two channels produce the same group
                throw new IllegalArgumentException(where + ": name must not contain \".\" because it is the default groupPrefix, rename it or set groupPrefix");
            }
        } else if (!groupPrefix.isEmpty() && groupPrefix.isBlank()) {
            throw new IllegalArgumentException(where + ": groupPrefix must not be blank, use an empty string for no prefix");
        } else if (groupPrefix.isEmpty() && !allowedGroups.isEmpty()) {
            log.warn("JWT issuer channel {} has an empty groupPrefix: the allowedGroups are granted without a prefix and can collide with the local groups", name);
        }
        return new JwtIssuerConfig(name, iss, algorithms, allowedKids, keys, jwks, audience, audienceRequired, groupsClaim, allowedGroups, groupMapping, groupPrefix);
    }

    private static JwksConfig parseJwks(Map<?, ?> jm, String where, String iss) {
        String url = optionalString(jm, "url", where);
        String discoveryUrl = optionalString(jm, "discoveryUrl", where);
        Object discoveryNode = jm.get("discovery");
        if (discoveryNode != null && !(discoveryNode instanceof Boolean)) {
            throw new IllegalArgumentException(where + ".discovery must be true or false");
        }
        boolean discovery = Boolean.TRUE.equals(discoveryNode);
        int sources = (url != null ? 1 : 0) + (discoveryUrl != null ? 1 : 0) + (discovery ? 1 : 0);
        if (sources != 1) {
            throw new IllegalArgumentException(where + ": exactly one of url, discovery or discoveryUrl is required");
        }
        Set<String> hostAllowList = new LinkedHashSet<>(); // REF283-16.8
        for (String h : stringSet(jm.get("jwksHostAllowList"), "jwksHostAllowList", where)) {
            hostAllowList.add(h.toLowerCase(java.util.Locale.ROOT));
        }
        URI uri = null;
        URI discoveryUri = null;
        if (url != null) {
            uri = httpsUri(url, where + ".url");
        } else if (discoveryUrl != null) {
            discoveryUri = httpsUri(discoveryUrl, where + ".discoveryUrl");
        } else {
            URI issUri;
            try {
                issUri = URI.create(iss);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(where + ".discovery requires iss to be an https URL: " + iss, ex);
            }
            if (!"https".equalsIgnoreCase(issUri.getScheme()) || issUri.getHost() == null) {
                throw new IllegalArgumentException(where + ".discovery requires iss to be an https URL: " + iss);
            }
            String base = iss.endsWith("/") ? iss.substring(0, iss.length() - 1) : iss;
            discoveryUri = httpsUri(base + "/.well-known/openid-configuration", where + ".discovery");
        }
        return new JwksConfig(uri,
                Duration.ofMinutes(positive(jm, "cacheTtlMinutes", 10, where)),
                Duration.ofSeconds(positive(jm, "refreshCooldownSeconds", 30, where)),
                Duration.ofMinutes(positive(jm, "maxStaleMinutes", 1440, where)),
                Duration.ofSeconds(positive(jm, "retryIntervalSeconds", 60, where)),
                Duration.ofSeconds(positive(jm, "connectTimeoutSeconds", 3, where)),
                Duration.ofSeconds(positive(jm, "readTimeoutSeconds", 5, where)),
                discoveryUri, discoveryUri == null ? null : iss, hostAllowList);
    }

    private static URI httpsUri(String value, String where) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(where + " is invalid: " + value, ex);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new IllegalArgumentException(where + " must be an https URL: " + value);
        }
        return uri;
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
