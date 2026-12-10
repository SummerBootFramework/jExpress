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

import org.summerboot.jexpress.security.EncryptorUtil;

import java.io.File;
import java.security.PublicKey;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Keys loaded from public key files (PEM public key or X.509 certificate).
 */
public class StaticKeyProvider implements JwtKeyProvider {
    private final Map<String, PublicKey> keys;

    public StaticKeyProvider(Map<String, PublicKey> keys) {
        this.keys = Map.copyOf(keys);
    }

    /**
     * @param kidFunction computes the kid of keys without a configured kid
     * @throws IllegalArgumentException if a file cannot be read, is not a public key or certificate, or a kid is duplicated
     */
    public static StaticKeyProvider load(List<StaticKeyConfig> configs, Function<PublicKey, String> kidFunction) {
        Map<String, PublicKey> keys = new LinkedHashMap<>();
        for (StaticKeyConfig c : configs) {
            File file = c.file();
            PublicKey key;
            try {
                key = EncryptorUtil.loadPublicKey(EncryptorUtil.detectPublicKeyFileType(file), file);
            } catch (Exception ex) {
                throw new IllegalArgumentException("Invalid public key file " + file + ": " + ex.getMessage(), ex);
            }
            String kid = c.kid() != null ? c.kid() : kidFunction.apply(key);
            if (keys.put(kid, key) != null) {
                throw new IllegalArgumentException("Duplicated kid " + kid + " in " + file);
            }
        }
        return new StaticKeyProvider(keys);
    }

    @Override
    public PublicKey find(String kid) {
        if (kid == null) {
            return keys.size() == 1 ? keys.values().iterator().next() : null;
        }
        return keys.get(kid);
    }
}
