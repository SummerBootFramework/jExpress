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

import org.bouncycastle.operator.OperatorCreationException;
import org.summerboot.jexpress.boot.config.DeferredLog;
import org.summerboot.jexpress.security.token.jwt.JwtAgent;
import org.summerboot.jexpress.security.token.jwt.JwtAuthException;
import org.summerboot.jexpress.security.token.jwt.JwtClaims;
import org.summerboot.jexpress.security.token.jwt.JwtClaimsBuilder;
import tools.jackson.databind.ObjectMapper;

import java.io.File;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.PublicKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Verifies tokens of several trusted issuers (channels) next to the default key of the wrapped agent.
 * <p>
 * parse(token) looks at the unverified header and iss only to choose the key:
 * <ol>
 * <li>no iss, or iss equal to this service's own issuer: the wrapped agent and its default key, and the aud must contain one of the selfAudience values (if given)</li>
 * <li>iss not configured as a channel: rejected (iss is a whitelist)</li>
 * <li>alg not in the channel's algorithms, or kid not in its allowedKids (if specified): rejected before any key lookup</li>
 * <li>otherwise the key is looked up by kid in the channel (static keys, JWKS) and the wrapped agent verifies the signature, exp and nbf</li>
 * </ol>
 * Signing and everything else is delegated.
 */
public class MultiIssuerJwtAgent implements JwtAgent {
    private static final DeferredLog log = DeferredLog.of(MultiIssuerJwtAgent.class); // REF283-17
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public record Channel(JwtIssuerConfig config, JwtKeyProvider keys) {
    }

    private final JwtAgent delegate;
    private final String selfIssuer;
    private final Set<String> selfAudience; // REF283-18.6: empty = not checked
    private final Map<String, Channel> channelsByIss = new HashMap<>();

    public MultiIssuerJwtAgent(JwtAgent delegate, String selfIssuer, List<Channel> channels) {
        this(delegate, selfIssuer, null, channels);
    }

    /**
     * @param selfAudience REF283-18.6, REF284-1: the aud values that the tokens without iss or with selfIssuer must contain at least one of (blank values are ignored), null or empty to skip this check.
     *                     It is the aud that this service accepts, not the aud it writes into the tokens it issues
     */
    public MultiIssuerJwtAgent(JwtAgent delegate, String selfIssuer, Set<String> selfAudience, List<Channel> channels) {
        this.delegate = delegate;
        this.selfIssuer = selfIssuer;
        Set<String> audience = new LinkedHashSet<>();
        if (selfAudience != null) {
            for (String aud : selfAudience) {
                if (aud != null && !aud.isBlank()) {
                    audience.add(aud.trim());
                }
            }
        }
        this.selfAudience = Set.copyOf(audience);
        for (Channel c : channels) {
            if (channelsByIss.put(c.config().iss(), c) != null) {
                throw new IllegalArgumentException("Duplicated issuer: " + c.config().iss());
            }
        }
    }

    /**
     * @param selfAudience       REF283-18.6, REF284-1: the aud values that the own tokens must contain at least one of
     * @param issuersFile        the trusted issuers, null if only this service's own tokens are accepted
     * @param defaultGroupsClaim the groupsClaim of the channels that do not set one
     * @return the delegate wrapped by a MultiIssuerJwtAgent, also if issuersFile is null (the own tokens are always checked for selfAudience). Tokens of other issuers are whitelisted by iss, kid and algorithm,
     * tokens without iss or with selfIssuer keep using the keys of the delegate
     * @throws IOException if the issuers file cannot be loaded
     */
    public static JwtAgent create(JwtAgent delegate, String selfIssuer, Set<String> selfAudience, File issuersFile, String defaultGroupsClaim) throws IOException {
        List<JwtIssuerConfig> configs = issuersFile == null ? List.of() : JwtIssuerConfigLoader.load(issuersFile, defaultGroupsClaim);
        return create(delegate, selfIssuer, selfAudience, configs);
    }

    /**
     * Builds the key providers of the configs: static keys first, then JWKS. JWKS endpoints are tried once now, a failure is only a warning
     * and retried lazily.
     */
    public static MultiIssuerJwtAgent create(JwtAgent delegate, String selfIssuer, List<JwtIssuerConfig> configs) {
        return create(delegate, selfIssuer, null, configs);
    }

    public static MultiIssuerJwtAgent create(JwtAgent delegate, String selfIssuer, Set<String> selfAudience, List<JwtIssuerConfig> configs) {
        selfIssuer = selfIssuer == null || selfIssuer.isBlank() ? null : selfIssuer.trim();
        List<Channel> channels = new ArrayList<>();
        for (JwtIssuerConfig cfg : configs) {
            List<JwtKeyProvider> providers = new ArrayList<>();
            if (!cfg.keys().isEmpty()) {
                providers.add(StaticKeyProvider.load(cfg.keys(), delegate::generateKid));
            }
            if (cfg.jwks() != null) {
                JwksKeyProvider jwks = new JwksKeyProvider(cfg.jwks(), new HttpJwksFetcher(cfg.jwks().connectTimeout(), cfg.jwks().readTimeout()), System::currentTimeMillis);
                jwks.warmUp();
                providers.add(jwks);
            }
            if (cfg.audience().isEmpty()) { // REF283-14, REF283-18.5
                if (cfg.audienceRequired()) {
                    throw new IllegalArgumentException("JWT issuer channel " + cfg.name() + ": audience is required (the aud of this service at the issuer), or set audienceRequired to false to accept any aud");
                }
                log.warn("SECURITY WARNING: JWT issuer channel {} has no audience, tokens issued by {} for other services are accepted too", cfg.name(), cfg.iss());
            }
            channels.add(new Channel(cfg, new CompositeKeyProvider(providers)));
            log.info("JWT issuer channel {}: iss={}, algorithms={}, static keys={}, jwks={}", cfg.name(), cfg.iss(), cfg.algorithms(), cfg.keys().size(), cfg.jwks() != null ? cfg.jwks().source() : "-");
        }
        return new MultiIssuerJwtAgent(delegate, selfIssuer, selfAudience, channels);
    }

    public JwtAgent delegate() {
        return delegate;
    }

    @Override
    public JwtClaims parse(String token) {
        Peek peek = Peek.of(token);
        if (peek.iss == null || peek.iss.equals(selfIssuer)) {
            JwtClaims own = delegate.parse(token);
            if (!selfAudience.isEmpty() && own.getAudience().stream().noneMatch(selfAudience::contains)) { // REF283-18.6, REF284-1
                throw new JwtAuthException("Audience is not accepted for this service", null);
            }
            return own;
        }
        Channel channel = channelsByIss.get(peek.iss);
        if (channel == null) {
            throw new JwtAuthException("Issuer is not trusted: " + JwtAuthException.safe(peek.iss), null); // REF283-15
        }
        JwtIssuerConfig cfg = channel.config();
        if (peek.alg == null || !cfg.algorithms().contains(peek.alg)) {
            throw new JwtAuthException("Algorithm " + JwtAuthException.safe(peek.alg) + " is not allowed for issuer " + cfg.name(), null); // REF283-15
        }
        if (!cfg.allowedKids().isEmpty() && (peek.kid == null || !cfg.allowedKids().contains(peek.kid))) {
            throw new JwtAuthException("Key id " + JwtAuthException.safe(peek.kid) + " is not allowed for issuer " + cfg.name(), null); // REF283-15
        }
        PublicKey key = channel.keys().find(peek.kid);
        if (key == null) {
            throw new JwtAuthException("No verification key " + JwtAuthException.safe(peek.kid) + " available for issuer " + cfg.name(), null); // REF283-15
        }
        JwtClaims claims = delegate.parse(key, token);
        if (!cfg.audienceAccepted(claims)) { // REF283-14
            throw new JwtAuthException("Audience is not accepted for issuer " + cfg.name(), null);
        }
        return claims;
    }

    /**
     * REF283-14
     *
     * @return the channel settings of a trusted issuer, null for this service's own issuer or an unknown iss
     */
    public JwtIssuerConfig channelConfig(String iss) {
        Channel c = iss == null ? null : channelsByIss.get(iss);
        return c == null ? null : c.config();
    }

    /**
     * Unverified header and payload values, only used to choose the verification key.
     */
    private record Peek(String alg, String kid, String iss) {
        static Peek of(String token) {
            String[] parts = token == null ? new String[0] : token.split("\\.", -1);
            if (parts.length != 3) {
                throw new JwtAuthException("Malformed token", null);
            }
            try {
                Map<?, ?> header = MAPPER.readValue(Base64.getUrlDecoder().decode(parts[0]), Map.class);
                Map<?, ?> payload = MAPPER.readValue(Base64.getUrlDecoder().decode(parts[1]), Map.class);
                return new Peek(str(header.get("alg")), str(header.get("kid")), str(payload.get("iss")));
            } catch (Exception ex) {
                throw new JwtAuthException("Malformed token", ex);
            }
        }

        private static String str(Object o) {
            return o instanceof String s ? s : null;
        }
    }

    @Override
    public JwtAgent init(String symmetricKey, File privateKeyFile, String privateKeyPwd, File publicKeyFile, Duration acceptedMaxTtl) throws GeneralSecurityException, IOException, OperatorCreationException {
        delegate.init(symmetricKey, privateKeyFile, privateKeyPwd, publicKeyFile, acceptedMaxTtl);
        return this;
    }

    @Override
    public String getKid() {
        return delegate.getKid();
    }

    @Override
    public void setKid(String kid) {
        delegate.setKid(kid);
    }

    @Override
    public String generateKid(PublicKey publicKey) {
        return delegate.generateKid(publicKey);
    }

    @Override
    public String generateHmacKey(String algorithm) {
        return delegate.generateHmacKey(algorithm);
    }

    @Override
    public Key parseSymmetricKey(String encodedKey) {
        return delegate.parseSymmetricKey(encodedKey);
    }

    @Override
    public String sign(JwtClaimsBuilder claims, Duration ttl) {
        return delegate.sign(claims, ttl);
    }

    @Override
    public String sign(Key signingKey, JwtClaimsBuilder claims, Duration ttl) {
        return delegate.sign(signingKey, claims, ttl);
    }

    @Override
    public JwtClaims parse(Key verifyKey, String token) {
        return delegate.parse(verifyKey, token);
    }
}
