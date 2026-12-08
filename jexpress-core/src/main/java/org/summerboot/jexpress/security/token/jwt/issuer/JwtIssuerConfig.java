package org.summerboot.jexpress.security.token.jwt.issuer;

import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.security.token.jwt.JwtClaims;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One trusted external token issuer (channel), matched by the iss of the token.
 * REF283-14: audience, groupsClaim, allowedGroups and groupMapping are the authorization settings of this channel.
 *
 * @param name          unique label for logs
 * @param iss           unique, matched exactly against the iss claim
 * @param algorithms    allowed JWS algorithms, e.g. RS256, ES256 (never none or HMAC)
 * @param allowedKids   if not empty, only these kids are accepted
 * @param keys          static public keys (PEM public key or X.509 certificate)
 * @param jwks          JWKS endpoint, nullable
 * @param audience      if not empty, the aud of the token must contain one of these values (this service's identifier at the issuer), otherwise it is rejected
 * @param groupsClaim   the claim that carries the groups of the caller, never aud
 * @param allowedGroups groups of the token that are granted as they are, a group that is neither here nor in groupMapping is dropped
 * @param groupMapping  group of the token to local group, e.g. idp-admins to Admin
 */
public record JwtIssuerConfig(String name, String iss, Set<String> algorithms, Set<String> allowedKids, List<StaticKeyConfig> keys, JwksConfig jwks,
                              Set<String> audience, String groupsClaim, Set<String> allowedGroups, Map<String, String> groupMapping) {
    public static final String DEFAULT_GROUPS_CLAIM = BackOffice.agent.getJwtGroupsClaim(); // REF283-14: jwt.groupsClaim, 5.7 of BackOffice

    public JwtIssuerConfig(String name, String iss, Set<String> algorithms, Set<String> allowedKids, List<StaticKeyConfig> keys, JwksConfig jwks) {
        this(name, iss, algorithms, allowedKids, keys, jwks, Set.of(), DEFAULT_GROUPS_CLAIM, Set.of(), Map.of());
    }

    public boolean audienceAccepted(JwtClaims claims) {
        return audience.isEmpty() || claims.getAudience().stream().anyMatch(audience::contains);
    }

    /**
     * @return the local groups granted to the token: mapped groups, plus the groups listed in allowedGroups; nothing else
     */
    public Set<String> resolveGroups(JwtClaims claims) {
        Set<String> result = new LinkedHashSet<>();
        for (String g : claims.getStringSet(groupsClaim)) {
            String mapped = groupMapping.get(g);
            if (mapped != null) {
                result.add(mapped);
            } else if (allowedGroups.contains(g)) {
                result.add(g);
            }
        }
        return result;
    }
}
