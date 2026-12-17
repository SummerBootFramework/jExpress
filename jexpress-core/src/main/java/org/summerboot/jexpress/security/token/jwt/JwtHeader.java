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
package org.summerboot.jexpress.security.token.jwt;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.Base64;
import java.util.Collections;
import java.util.Map;

/**
 * REF284-2: the JOSE header of a JWS token (alg, kid, typ, ...). {@link JwtClaims} does not carry it, so it is read from the first part of the token.
 * <p>
 * Nothing is verified here: read the header of a token that a {@link JwtAgent} has accepted, the signature covers it, so it is as trustworthy as the claims.
 * A header with duplicate parameter names is rejected (RFC 7515 4), otherwise this parser and the one of the JWT library could read different values
 * (the first one or the last one) of the same token.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public final class JwtHeader {
    private static final ObjectMapper MAPPER = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    private static final TypeReference<Map<String, Object>> TYPE = new TypeReference<>() {
    };

    private JwtHeader() {
    }

    /**
     * @param token a compact JWS, only its first part is read
     * @return the header parameters in the order of the token, unmodifiable
     * @throws JwtAuthException if the token has not 3 parts, or the first part is not the base64url of a JSON object with unique parameter names
     */
    public static Map<String, Object> parse(String token) {
        String[] parts = token == null ? new String[0] : token.split("\\.", -1);
        if (parts.length != 3) {
            throw new JwtAuthException("Malformed token", null);
        }
        Map<String, Object> header;
        try {
            header = MAPPER.readValue(Base64.getUrlDecoder().decode(parts[0]), TYPE);
        } catch (Exception ex) {
            throw new JwtAuthException("Malformed token", ex);
        }
        if (header == null) { // the JSON text null
            throw new JwtAuthException("Malformed token", null);
        }
        return Collections.unmodifiableMap(header);
    }
}

