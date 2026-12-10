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
package org.summerboot.jexpress.boot.lifecycle.auth;

import org.summerboot.jexpress.security.token.jwt.JwtClaims;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public interface AuthenticatorListener {

    void onLoginSuccess(String username, String token);

    /**
     * @param password REF283-16.4: LdapAgent passes the masked value {@code ******}, never the submitted password; do not rely on it being the real one
     */
    void onLoginRejected(String username, String password);

    /**
     * @param password REF283-16.4: LdapAgent passes the masked value {@code ******}, never the submitted password; do not rely on it being the real one
     */
    void onLoginUserNotFound(String username, String password);

    void onLogout(JwtClaims claims, String token, long expireInMilliseconds); // REF283-9
}
