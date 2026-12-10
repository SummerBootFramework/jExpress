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

/**
 * Finds the verification key of an issuer channel.
 */
public interface JwtKeyProvider {
    /**
     * @param kid the kid header of the token, may be null
     * @return the public key, or null if not found (null kid matches only a provider holding exactly one key)
     */
    PublicKey find(String kid);
}
