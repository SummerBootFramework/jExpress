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
package org.summerboot.jexpress.api.auth;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.Map;
import java.util.Set;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public interface Caller {
    String getJTI();

    Number getTenantId();

    String getTenantName();

    Number getId();

    String getUid();

    /**
     * REF283-V5-02: the issuer (iss) of the token of a caller that was authenticated by another issuer (a channel of jwt.issuers.file).
     * null for the callers of this service (own tokens, LDAP login).
     * A caller without a numeric id (id 0) is identified by issuer + uid, the same sub of two issuers are two different callers.
     */
    default String getIssuer() {
        return null;
    }

    String getDisplayName();

    @JsonIgnore
    String getPassword();

    int getType();

    boolean isEnabled();

    Long getTokenTtlSec();

    boolean isInGroup(String group);

    boolean isInRole(String role);

    Set<String> getGroups();

    <T extends Object> T getCustomizedField(String key);

    void setCustomizedField(String key, Object value);

    <T> T removeCustomizedField(String key);

    Set<String> customizedFieldKeys();

    Set<Map.Entry<String, Object>> customizedFields();
}
