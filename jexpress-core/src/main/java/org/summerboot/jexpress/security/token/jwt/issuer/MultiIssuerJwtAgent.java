package org.summerboot.jexpress.security.token.jwt.issuer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.bouncycastle.operator.OperatorCreationException;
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
import java.util.List;
import java.util.Map;

/**
 * Verifies tokens of several trusted issuers (channels) next to the default key of the wrapped agent.
 * <p>
 * parse(token) looks at the unverified header and iss only to choose the key:
 * <ol>
 * <li>no iss, or iss equal to this service's own issuer: the wrapped agent and its default key (unchanged behavior)</li>
 * <li>iss not configured as a channel: rejected (iss is a whitelist)</li>
 * <li>alg not in the channel's algorithms, or kid not in its allowedKids (if specified): rejected before any key lookup</li>
 * <li>otherwise the key is looked up by kid in the channel (static keys, JWKS) and the wrapped agent verifies the signature, exp and nbf</li>
 * </ol>
 * Signing and everything else is delegated.
 */
public class MultiIssuerJwtAgent implements JwtAgent {
    private static final Logger log = LogManager.getLogger(MultiIssuerJwtAgent.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public record Channel(JwtIssuerConfig config, JwtKeyProvider keys) {
    }

    private final JwtAgent delegate;
    private final String selfIssuer;
    private final Map<String, Channel> channelsByIss = new HashMap<>();

    public MultiIssuerJwtAgent(JwtAgent delegate, String selfIssuer, List<Channel> channels) {
        this.delegate = delegate;
        this.selfIssuer = selfIssuer;
        for (Channel c : channels) {
            if (channelsByIss.put(c.config().iss(), c) != null) {
                throw new IllegalArgumentException("Duplicated issuer: " + c.config().iss());
            }
        }
    }

    /**
     * Builds the key providers of the configs: static keys first, then JWKS. JWKS endpoints are tried once now, a failure is only a warning
     * and retried lazily.
     */
    public static MultiIssuerJwtAgent create(JwtAgent delegate, String selfIssuer, List<JwtIssuerConfig> configs) {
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
            if (cfg.audience().isEmpty()) { // REF283-14
                log.warn("SECURITY WARNING: JWT issuer channel {} has no audience, tokens issued by {} for other services are accepted too", cfg.name(), cfg.iss());
            }
            channels.add(new Channel(cfg, new CompositeKeyProvider(providers)));
            log.info("JWT issuer channel {}: iss={}, algorithms={}, static keys={}, jwks={}", cfg.name(), cfg.iss(), cfg.algorithms(), cfg.keys().size(), cfg.jwks() != null ? cfg.jwks().source() : "-");
        }
        return new MultiIssuerJwtAgent(delegate, selfIssuer, channels);
    }

    public JwtAgent delegate() {
        return delegate;
    }

    @Override
    public JwtClaims parseEx(String token) {
        Peek peek = Peek.of(token);
        if (peek.iss == null || peek.iss.equals(selfIssuer)) {
            return delegate.parseEx(token);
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
        JwtClaims claims = delegate.parseEx(key, token);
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
    public void init(String symmetricKey, File privateKeyFile, String privateKeyPwd, File publicKeyFile) throws GeneralSecurityException, IOException, OperatorCreationException {
        delegate.init(symmetricKey, privateKeyFile, privateKeyPwd, publicKeyFile);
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
    public JwtClaims parseEx(Key verifyKey, String token) {
        return delegate.parseEx(verifyKey, token);
    }
}
