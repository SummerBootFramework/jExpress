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

import org.summerboot.jexpress.security.token.jwt.JwtClaims;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One trusted external token issuer (channel), matched by the iss of the token.
 * REF283-14: audience, groupsClaim, allowedGroups and groupMapping are the authorization settings of this channel.
 *
 * @param name             unique label for logs
 * @param iss              unique, matched exactly against the iss claim
 * @param algorithms       allowed JWS algorithms, e.g. RS256, ES256 (never none or HMAC)
 * @param allowedKids      if not empty, only these kids are accepted
 * @param keys             static public keys (PEM public key or X.509 certificate)
 * @param jwks             JWKS endpoint, nullable
 * @param audience         if not empty, the aud of the token must contain one of these values (this service's identifier at the issuer), otherwise it is rejected
 * @param audienceRequired REF283-18.5: true (default) makes an empty audience an error; false explicitly accepts any aud (a warning is logged)
 * @param groupsClaim      the claim that carries the groups of the caller, never aud
 * @param allowedGroups    groups of the token that are granted with the groupPrefix, a group that is neither here nor in groupMapping is dropped
 * @param groupMapping     group of the token to local group, e.g. idp-admins to Admin, the local group is used as it is (no groupPrefix)
 * @param groupPrefix      prepended to every group granted by allowedGroups, so it cannot collide with a local group or with another channel; null means name + ".", empty means none
 */
public record JwtIssuerConfig(String name, String iss, Set<String> algorithms, Set<String> allowedKids, List<StaticKeyConfig> keys, JwksConfig jwks,
                              Set<String> audience, boolean audienceRequired, String groupsClaim, Set<String> allowedGroups, Map<String, String> groupMapping,
                              String groupPrefix) {
    public static final String DEFAULT_GROUPS_CLAIM = "groups"; // REF283-14: the default of jwt.groupsClaim in AuthConfig

    public JwtIssuerConfig {
        if (groupPrefix == null) {
            groupPrefix = defaultGroupPrefix(name);
        }
    }

    public JwtIssuerConfig(String name, String iss, Set<String> algorithms, Set<String> allowedKids, List<StaticKeyConfig> keys, JwksConfig jwks) {
        this(name, iss, algorithms, allowedKids, keys, jwks, Set.of(), true, DEFAULT_GROUPS_CLAIM, Set.of(), Map.of(), null);
    }

    public static String defaultGroupPrefix(String channelName) {
        return channelName + ".";
    }

    public boolean audienceAccepted(JwtClaims claims) {
        return audience.isEmpty() || claims.getAudience().stream().anyMatch(audience::contains);
    }

    /**
     * @return the local groups granted to the token: mapped groups as they are, plus the groups listed in allowedGroups with the groupPrefix; nothing else
     */
    public Set<String> resolveGroups(JwtClaims claims) {
        Set<String> result = new LinkedHashSet<>();
        for (String g : claims.getStringSet(groupsClaim)) {
            String mapped = groupMapping.get(g);
            if (mapped != null) {
                result.add(mapped);
            } else if (allowedGroups.contains(g)) {
                result.add(groupPrefix + g);
            }
        }
        return result;
    }
}
