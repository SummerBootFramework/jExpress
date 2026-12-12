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
import com.fasterxml.jackson.annotation.JsonProperty;
import org.summerboot.jexpress.security.auth.RoleMapping;
import org.summerboot.jexpress.security.auth.config.AuthConfig;
import org.summerboot.jexpress.util.lang.BeanUtil;

import java.io.Serializable;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class User implements Serializable, Caller, Comparable<User> {
    protected String jti;
    protected Long tenantId;
    protected String tenantName;
    protected Long id;
    protected String uid;

    /**
     * REF283-V5-02: iss of the token of an external issuer, null for the callers of this service
     */
    protected String issuer;

    protected String displayName;
    @JsonIgnore
    protected String password;
    protected int type = 1;
    protected boolean enabled = true;
    protected Long tokenTtlSec;

    protected Set<String> groups;
    protected Map<String, Object> customizedFields;
    protected transient boolean usersRoleMappingEnabled = true;

    /**
     * REF283-16.1: roles.*.users is matched by uid only for tokens of this service, external-channel callers get roles via groups only.
     * Serialized with the caller, so a caller restored from a cache (one-time token) keeps the restriction.
     */
    public boolean isUsersRoleMappingEnabled() {
        return usersRoleMappingEnabled;
    }

    public void setUsersRoleMappingEnabled(boolean usersRoleMappingEnabled) {
        this.usersRoleMappingEnabled = usersRoleMappingEnabled;
    }


    public User(Long id, String uid) {
        this(null, null, id, uid);
    }

    //public User(@JsonProperty("tenantId") Long tenantId, @JsonProperty("tenantName") String tenantName, @JsonProperty("id") Long id, @JsonProperty("uid") String uid) {
    public User(Long tenantId, String tenantName, Long id, String uid) {
        this(null, tenantId, tenantName, id, uid);
    }

    public User(@JsonProperty("jti") String jti, @JsonProperty("tenantId") Long tenantId, @JsonProperty("tenantName") String tenantName, @JsonProperty("id") Long id, @JsonProperty("uid") String uid) {
        this.jti = jti;
        this.tenantId = tenantId == null ? 0L : tenantId;
        this.tenantName = tenantName == null ? "0" : tenantName;
        this.id = id == null ? 0L : id;
        this.uid = uid == null ? "0" : uid;
        this.displayName = uid;
    }

    @Override
    public String toString() {
        try {
            //return "User{" + "id=" + id + ", uid=" + uid + ", groups=" + groups + ", type=" + type + '}';
            return BeanUtil.toJson(this, false, true);
        } catch (RuntimeException ex) {
            return "User{" + "id=" + id + ", uid=" + uid + ", type=" + type + ", ex=" + ex + '}';
        }
    }


    @Override
    public int hashCode() {
        int hash = 5;
        hash = 59 * hash + Objects.hashCode(this.tenantId);
        hash = 59 * hash + Objects.hashCode(this.id);
        if (isIdentifiedByUid()) { // REF283-V5-02
            hash = 59 * hash + Objects.hashCode(this.issuer);
            hash = 59 * hash + Objects.hashCode(this.uid);
        }
        return hash;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        final User other = (User) obj;
        if (!Objects.equals(this.tenantId, other.tenantId)) {
            return false;
        }
        if (!Objects.equals(this.id, other.id)) {
            return false;
        }
        if (isIdentifiedByUid()) { // REF283-V5-02
            return Objects.equals(this.issuer, other.issuer) && Objects.equals(this.uid, other.uid);
        }
        return true;
    }

    /**
     * REF283-V5-02: a caller without a numeric id (id 0: the callers of an external issuer, LDAP login) is identified by issuer + uid,
     * otherwise all of them would be equal (tenantId 0, id 0)
     */
    private boolean isIdentifiedByUid() {
        return id == null || id == 0L;
    }

    private static int compareNullsFirst(String s1, String s2) {
        if (s1 == null) {
            return s2 == null ? 0 : -1;
        }
        return s2 == null ? 1 : s1.compareTo(s2);
    }

    @Override
    public int compareTo(User arg0) {
        if (arg0 == null) {
            return 1;
        }


        Long id2 = arg0.getId();
        if (id == null) {
            if (id2 == null) {
                return 0;
            } else {
                return -1;
            }
        } else {
            if (id2 == null) {
                return 1;
            } else {
                Long tenantId1 = this.getTenantId();
                if (tenantId1 == null) {
                    tenantId1 = 0L;
                }
                Long tenantId2 = arg0.getTenantId();
                if (tenantId2 == null) {
                    tenantId2 = 0L;
                }
                if (!tenantId1.equals(tenantId2)) {
                    return tenantId1.compareTo(tenantId2);
                }
                int idCompared = id.compareTo(id2);
                if (idCompared != 0 || id != 0L) {
                    return idCompared;
                }
                int issuerCompared = compareNullsFirst(issuer, arg0.issuer); // REF283-V5-02: consistent with equals
                return issuerCompared != 0 ? issuerCompared : compareNullsFirst(uid, arg0.uid);
            }
        }
    }


    @JsonProperty("jti")
    @Override
    public String getJTI() {
        return jti;
    }

    @Override
    public Long getTenantId() {
        return tenantId;
    }

    @Override
    public String getTenantName() {
        return tenantName;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public String getUid() {
        return uid;
    }

    /**
     * REF283-V5-02
     */
    @Override
    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    @Override
    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    @Override
    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    @Override
    public int getType() {
        return type;
    }

    public void setType(int type) {
        this.type = type;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public Long getTokenTtlSec() {
        return tokenTtlSec;
    }

    public void setTokenTtlSec(Long tokenTtlSec) {
        this.tokenTtlSec = tokenTtlSec;
    }

    public void addGroup(String group) {
        if (group == null) {
            return;
        }
        if (groups == null) {
            groups = new HashSet<>();
        }
        groups.add(group);
    }

    @Override
    public boolean isInGroup(String group) {
        return groups != null && groups.contains(group);
    }

    public void setGroups(Set<String> groups) {
        this.groups = groups;
    }

    @Override
    public Set<String> getGroups() {
        return groups;
    }

    @Override
    public boolean isInRole(String role) {
        RoleMapping rm = AuthConfig.cfg.getRole(role);
        if (rm == null) {
            return false;
        }

        if (usersRoleMappingEnabled && rm.getUsers().contains(uid)) { // REF283-16.1
            return true;
        }
        return rm.getGroups().stream().anyMatch((group) -> (isInGroup(group)));
    }

    public void setCustomizedFields(Map<String, Object> customizedFields) {
        this.customizedFields = customizedFields;
    }

    public Map<String, Object> getCustomizedFields() {
        return customizedFields;
    }

    @Override
    public <T> T getCustomizedField(String key) {
        if (customizedFields == null || key == null) {
            return null;
        }
        return (T) customizedFields.get(key);
    }

    @Override
    public void setCustomizedField(String key, Object value) {
        if (key == null || value == null) {
            return;
        }
        if (customizedFields == null) {
            customizedFields = new HashMap<>();
        }
        customizedFields.put(key, value);
    }

    @Override
    public <T> T removeCustomizedField(String key) {
        if (customizedFields == null || key == null) {
            return null;
        }
        return (T) customizedFields.remove(key);
    }

    @Override
    public Set<String> customizedFieldKeys() {
        if (customizedFields == null) {
            return null;
        }
        return customizedFields.keySet();
    }

    @Override
    public Set<Map.Entry<String, Object>> customizedFields() {
        if (customizedFields == null) {
            return null;
        }
        return customizedFields.entrySet();
    }

}
