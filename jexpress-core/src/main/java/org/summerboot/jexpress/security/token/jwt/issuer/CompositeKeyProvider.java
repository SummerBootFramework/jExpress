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

import java.security.PublicKey;
import java.util.List;

/**
 * Asks the providers in order, the first key found wins (e.g. static keys before JWKS).
 */
public class CompositeKeyProvider implements JwtKeyProvider {
    private final List<JwtKeyProvider> providers;

    public CompositeKeyProvider(List<JwtKeyProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    @Override
    public PublicKey find(String kid) {
        for (JwtKeyProvider p : providers) {
            PublicKey key = p.find(kid);
            if (key != null) {
                return key;
            }
        }
        return null;
    }
}
