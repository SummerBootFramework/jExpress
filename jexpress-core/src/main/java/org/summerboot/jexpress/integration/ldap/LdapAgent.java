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
package org.summerboot.jexpress.integration.ldap;

import org.apache.commons.lang3.StringUtils;
import org.summerboot.jexpress.api.auth.Authenticator;
import org.summerboot.jexpress.api.auth.User;
import org.summerboot.jexpress.boot.config.DeferredLog;
import org.summerboot.jexpress.boot.lifecycle.auth.AuthenticatorListener;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.security.auth.BootAuthenticator;
import org.summerboot.jexpress.security.auth.config.AuthConfig;

import javax.naming.AuthenticationException;
import javax.naming.Context;
import javax.naming.NameAlreadyBoundException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.BasicAttribute;
import javax.naming.directory.BasicAttributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.ModificationItem;
import javax.naming.directory.SearchControls;
import javax.naming.directory.SearchResult;
import javax.naming.ldap.Control;
import javax.naming.ldap.InitialLdapContext;
import javax.naming.ldap.LdapContext;
import java.io.Closeable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class LdapAgent implements Closeable {

    protected static String escapeDN(String value) {
        return SecurityUtil.escapeDN(value);// let api layer to handle
        //return value;
    }

    protected static String escapeQuery(String value) {
        return SecurityUtil.escapeLDAPSearchFilter(value);// let api layer to handle
        //return value;
    }

    /**
     * REF283-18.1: for a search filter value that is a DN (RFC 4515 escaping loses nothing, a DN with an escaped comma still matches)
     */
    protected static String escapeFilterValue(String value) {
        return SecurityUtil.escapeLDAPFilterValue(value);
    }

    /**
     * REF283-18.1: a name that is looked up in a search filter and then used in a DN must be the same string in both,
     * otherwise the existence check looks for another name than the one that is created
     */
    protected static String escapeDNAndQuery(String value) {
        return escapeQuery(escapeDN(value));
    }

    protected static final DeferredLog log = DeferredLog.of(LdapAgent.class); // REF283-17: used while the configs are loading

    public static String replaceO(String dn, String newO) {
        return dn.replaceFirst("(o=)([^,]*)", "$1" + Matcher.quoteReplacement(escapeDN(newO)));// REF283-18.1
    }

    public static String replaceOU(String dn, String newOU) {
        return dn.replaceFirst("(ou=)([^,]*)", "$1" + Matcher.quoteReplacement(escapeDN(newOU)));// REF283-18.1
    }

    public static LdapAgent build() throws NamingException {
        return new LdapAgent(AuthConfig.cfg.getLdapConfig(), AuthConfig.cfg.getLdapBaseDN(), AuthConfig.cfg.isTypeAD(), AuthConfig.cfg.getLdapSchemaTenantGroupOU());
    }

    public static Properties buildCfg(String host, int port, boolean isSSLEnabled, String ldapSSLConnectionFactoryClassName, String sslProtocol, String bindingUserDN, String bindingPassword) {
        Properties tempCfg = new Properties();
        tempCfg.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
        String providerUrl = isSSLEnabled
                ? "ldaps://" + host + ":" + port
                : "ldap://" + host + ":" + port;
        tempCfg.put(Context.PROVIDER_URL, providerUrl);

        //tempCfg.put(Context.URL_PKG_PREFIXES, "com.sun.jndi.url");
        //tempCfg.put(Context.REFERRAL, "follow");
        //tempCfg.put(LdapContext.CONTROL_FACTORIES, "com.sun.jndi.ldap.ControlFactory");
        if (StringUtils.isNotBlank(bindingUserDN)) {
            tempCfg.put(Context.SECURITY_PRINCIPAL, bindingUserDN);
        }
        if (StringUtils.isNotBlank(bindingPassword)) {
            tempCfg.put(Context.SECURITY_AUTHENTICATION, "simple");//"EXTERNAL" - Principal and credentials will be obtained from the connection
            tempCfg.put(Context.SECURITY_CREDENTIALS, bindingPassword);
        }
        if (isSSLEnabled) {// Specify SSL
            tempCfg.put(Context.SECURITY_PROTOCOL, sslProtocol);
            if (ldapSSLConnectionFactoryClassName != null) {
                tempCfg.put("java.naming.ldap.factory.socket", ldapSSLConnectionFactoryClassName);
            }
        } else {
            log.warn("SECURITY WARNING: LDAP ssl.protocol is blank, {}:{} is accessed with clear-text simple bind: the binding and user passwords are sent unencrypted", host, port); // REF283-16.4
        }
//        tempCfg.put("com.sun.jndi.ldap.read.timeout", "20000");
//        tempCfg.put("com.sun.jndi.ldap.connect.timeout", "15000");
        return tempCfg;
    }

    public static final String DN = "dn";

    protected final Properties cfg;
    protected final String baseDN;
    protected final boolean isAD;
    protected final String tenantGroupName;
    protected final String tenantGroupFilterValue; // REF283-16.4: tenantGroupName escaped for LDAP filters
    protected LdapContext m_ctx = null;//not thread safe
    protected String uidKey;

    public LdapContext getLdapContext() {
        return m_ctx;
    }

    public LdapAgent(Properties cfg, String baseDN, boolean isAD, String tenantGroupName) throws NamingException {
        if (cfg == null || baseDN == null) {
            String ERROR_NO_CFG = "LDAP is not configured at " + (AuthConfig.cfg.getCfgFile() == null ? "any file" : AuthConfig.cfg.getCfgFile().getAbsolutePath())
                    + ". \nOr create your own class, either extends " + BootAuthenticator.class.getSimpleName() + " or implements " + Authenticator.class.getSimpleName()
                    + " then annotated with @Service(binding = " + Authenticator.class.getSimpleName() + ".class)";
            throw new UnsupportedOperationException(ERROR_NO_CFG);
        }
        this.cfg = cfg;
        this.baseDN = baseDN;
        this.isAD = isAD;
        this.tenantGroupName = tenantGroupName;
        this.tenantGroupFilterValue = tenantGroupName == null ? null : escapeQuery(tenantGroupName);
        uidKey = isAD ? "sAMAccountName" : "uid";
        connect();
    }

    public String getUidKey() {
        return uidKey;
    }

    public void setUidKey(String uidKey) {
        this.uidKey = uidKey;
    }

    public String getBaseDN() {
        return baseDN;
    }

    public String getTenantGroupName() {
        return tenantGroupName;
    }

    @Override
    public void close() {
        if (m_ctx != null) {
            log.debug("processing...");
            try {
                m_ctx.close();
            } catch (NamingException ex) {
                log.error("failed to close LDAP ctx", ex);
            } finally {
                m_ctx = null;
            }
            log.debug("success");
        }
    }

    protected void connect() throws NamingException {
        close();
        log.debug(baseDN + ", isAD=" + isAD);
        m_ctx = new InitialLdapContext(cfg, null);
        log.debug("success");
        // Start TLS
//        StartTlsResponse tls = (StartTlsResponse) m_ctx.extendedOperation(new StartTlsRequest());
//        try {
//            SSLSession sess = tls.negotiate();
//        } catch (IOException ex) {
//            ex.printStackTrace();
//        }
    }

    public String getDN(final String username) throws NamingException {
        if (StringUtils.isBlank(username)) {
            return null;
        }
        String[] dn = queryPersonDN(uidKey, username);
        if (dn == null || dn.length < 1) {
            return null;
        }
        return dn[0];
    }

    public String[] queryPersonDN(final String key, final String username) throws NamingException {
        List<Attributes> attrs = queryPerson(key, username);//key =[uid, mail, email, employeeNumber, etc.]
        int size = attrs.size();
        String[] ret = new String[size];
        for (int i = 0; i < size; i++) {
            ret[i] = getAttr(attrs.get(i), DN);
        }
        return ret;
    }

    public List<Attributes> queryPerson(String key, String value) throws NamingException {
        //String sFilter = "(&(objectClass=inetOrgPerson)&(" + key + "=" + value + "))";
        //String sFilter = "(&(objectClass=organizationalPerson)&(" + key + "=" + value + "))";
        key = escapeQuery(key);// CWE-90 False Positive prove
        value = escapeQuery(value);// CWE-90 False Positive prove
        String objectClass = isAD ? "organizationalPerson" : "inetOrgPerson";
        String sFilter = "(&(objectClass=" + objectClass + ")&(" + key + "=" + value + "))";
        return query(sFilter);
    }

    public List<Attributes> getUserRoleGroups(String userDN) throws NamingException {
        userDN = escapeFilterValue(userDN);// CWE-90 False Positive prove, REF283-18.1: RFC 4515 escaping keeps a DN with an escaped comma intact
        String sFilter = isAD
                ? "(&(objectClass=group)(member=" + userDN + "))"
                : "(&(objectClass=groupOfUniqueNames)(uniqueMember=" + userDN + "))";
        //List<Attributes> roles = query("(&(objectClass=groupOfUniqueNames)(ou:dn:=groups)(uniqueMember=" + userDN + "))");
        List<Attributes> roles = query(sFilter);
        //roles.addAll(tenants);
        return roles;
    }

    /**
     * This method expects a pre-validated LDAP filter string.
     *
     * @param filter LDAP filter string, already properly escaped or constructed safely.
     *               veracode.suppress CWE-90 Justification: Filter is pre-escaped before method call.
     */
    public List<Attributes> query(final String filter) throws NamingException {
        if (log.isDebugEnabled()) {
            String logTxt = SecurityUtil.sanitizeCRLF("base=" + baseDN + "\n\t filter=" + filter);
            log.debug(logTxt);
        }
        List<Attributes> ret = new ArrayList<>();
        SearchControls ctrls = new SearchControls();
        ctrls.setSearchScope(SearchControls.SUBTREE_SCOPE);
        NamingEnumeration<SearchResult> results = m_ctx.search(baseDN, filter, ctrls);// CWE-90 False Positive - Util Feature: use with escapeQuery()
        while (results.hasMore()) {
            SearchResult sr = results.next();
            //String dn = sr.getName() + "," + sBase;
            String dn = sr.getNameInNamespace();
            Attributes attr = sr.getAttributes();//m_ctx.getAttributes(dn);
            ret.add(attr);
            attr.put(DN, dn);
        }
        return ret;
    }

    public String getAttr(Attributes attrs, String id) throws NamingException {
        String ret = null;
        if (attrs != null && id != null) {
            Attribute attr = attrs.get(id);
            if (attr != null) {
                //ret = attr.toString().substring(id.length() + 2);
                ret = attr.getAll().next().toString();
            }
        }
        return ret;
    }

    protected List<String>[] parseAddedAndRemoved(List<Attributes> currentGroup, String[] newGroup) throws NamingException {
        List<String> addedList = newGroup == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(newGroup));
        List<String> removedList = new ArrayList<>();
        //List[] ret = {addedList, removedList};
        @SuppressWarnings("unchecked")
        List<String>[] ret = (List<String>[]) new List[2];
        ret[0] = addedList;
        ret[1] = removedList;

        for (Attributes attrs : currentGroup) {
            String currentGroupDN = getAttr(attrs, DN);
            boolean found = false;
            for (String newGroupDn : addedList) {
                if (newGroupDn.equals(currentGroupDN)) {
                    found = true;
                    break;
                }
            }
            if (found) {
                addedList.remove(currentGroupDN);
            } else {
                removedList.add(currentGroupDN);
            }
        }
        return ret;
    }

    /**
     * @param password
     * @param algorithm MD5, SHA-1, SHA-256 or SHA3-256 see
     *                  https://en.wikipedia.org/wiki/SHA-3 (section Comparison of SHA functions)
     * @return
     * @throws NoSuchAlgorithmException
     */
    public static String hashMD5Password(String password, String algorithm) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        digest.update(password.getBytes(StandardCharsets.UTF_8));
        byte[] md5 = digest.digest();
        String md5Password = Base64.getEncoder().encodeToString(md5);
        //return "{MD5}" + md5Password;
        return md5Password;
    }

    protected static final int SALT_LENGTH = 4;

    public static String PASSWORD_ALGORITHM = "SHA3-256";

    public static String generateSSHA(String password) throws NoSuchAlgorithmException {
        return generateSSHA(password, PASSWORD_ALGORITHM);
    }

    /**
     * @param _password
     * @param algorithm MD5, SHA-1, SHA-256 or SHA3-256 see
     *                  https://en.wikipedia.org/wiki/SHA-3 (section Comparison of SHA functions)
     * @return
     * @throws NoSuchAlgorithmException
     */
    public static String generateSSHA(String _password, String algorithm) throws NoSuchAlgorithmException {
        byte[] password = _password.getBytes(StandardCharsets.UTF_8);
        SecureRandom secureRandom = new SecureRandom();
        byte[] salt = new byte[SALT_LENGTH];
        secureRandom.nextBytes(salt);

        MessageDigest crypt = MessageDigest.getInstance(algorithm);
        crypt.reset();
        crypt.update(password);
        crypt.update(salt);
        byte[] hash = crypt.digest();

        byte[] hashPlusSalt = new byte[hash.length + salt.length];
        System.arraycopy(hash, 0, hashPlusSalt, 0, hash.length);
        System.arraycopy(salt, 0, hashPlusSalt, hash.length, salt.length);

        return new StringBuilder().append("{SSHA}")
                .append(Base64.getEncoder().encodeToString(hashPlusSalt))
                .toString();
    }

    public void authenticate(String dn, String currentPassword) throws NamingException {
        if (StringUtils.isBlank(dn) || StringUtils.isEmpty(currentPassword)) { // REF283-16.4: a blank dn or password would be an anonymous/unauthenticated bind, which many servers accept
            throw new AuthenticationException("Blank DN or password is rejected");
        }
        try {
            m_ctx.addToEnvironment(Context.SECURITY_PRINCIPAL, dn);   // user dn
            m_ctx.addToEnvironment(Context.SECURITY_CREDENTIALS, currentPassword); // user password
            m_ctx.reconnect(null);
            Control[] controls = m_ctx.getResponseControls();
            if (controls != null) {
                for (Control control : controls) {
                    log.debug("  Control: " + control.getID() + " | crit: " + control.isCritical() + " | val: '" + new String(control.getEncodedValue()) + "'");
                }
            }
        } finally {
            m_ctx.removeFromEnvironment(Context.SECURITY_PRINCIPAL);   // user dn
            m_ctx.removeFromEnvironment(Context.SECURITY_CREDENTIALS); // user password
        }
    }

    public static final String MASKED_PASSWORD = "******";

    public User authenticateUser(String username, String password, AuthenticatorListener listener) throws NamingException {
        if (StringUtils.isBlank(username) || StringUtils.isEmpty(password)) { // REF283-16.4: never reach the directory with an empty bind
            if (listener != null) {
                listener.onLoginRejected(username, MASKED_PASSWORD);
            }
            return null;
        }
        List<Attributes> userAttrs = queryPerson(uidKey, username);//key =[uid, mail, email, employeeNumber, etc.]
        int size = userAttrs.size();
        String[] ret = new String[size];
        for (int i = 0; i < size; i++) {
            ret[i] = getAttr(userAttrs.get(i), DN);
        }
        String dn = size > 0 ? ret[0] : null;
        if (dn == null) {
            if (listener != null) {
                listener.onLoginUserNotFound(username, MASKED_PASSWORD);
            }
            return null;
        }
        Attributes userAttr = userAttrs.get(0);
        String displayName = getAttr(userAttr, "displayName");
        if (displayName == null) {
            displayName = getAttr(userAttr, "cn");
        }
        if (displayName == null) {
            displayName = username;
        }
        List<Attributes> groupAttrs = getUserRoleGroups(dn);

        try {
            authenticate(dn, password);
        } catch (AuthenticationException ex) {
            if (listener != null) {
                listener.onLoginRejected(username, MASKED_PASSWORD);
            }
            return null;
        }
        User user = new User(0L, username);
        user.setDisplayName(displayName);
        for (Attributes groupAttr : groupAttrs) {
            user.addGroup(getAttr(groupAttr, "cn"));
        }
        return user;
    }

    public void changePassword(String uid, String newPassword, String algorithm) throws NamingException, NoSuchAlgorithmException {
        String dn = getDN(uid);
//        Object pwd = cfg.get(Context.SECURITY_CREDENTIALS);
//        String rootCredential = String.valueOf(pwd);
        BasicAttribute ba = new BasicAttribute("userPassword", generateSSHA(newPassword, algorithm));
        ModificationItem[] mods = new ModificationItem[1];
        mods[0] = new ModificationItem(DirContext.REPLACE_ATTRIBUTE, ba);
        m_ctx.modifyAttributes(dn, mods);
    }

    public static String n2q(String s) {
        return StringUtils.isBlank(s) ? "?" : escapeQuery(s);// CWE-90 False Positive prove
    }

    public String createUser(String uid, String pwd, String algorithm, String company, String org, Map<String, String> profile) throws NamingException, NoSuchAlgorithmException {
        uid = escapeDNAndQuery(uid);// REF283-18.1: the existence check, the DN and the uid attribute must use the same name
        if (uid == null || uid.isEmpty()) {
            throw new NamingException("invalid uid");
        }
        String userDN = this.getDN(uid);
        if (userDN != null) {
            throw new NamingException(uid + " exists");
        }

        org = escapeDN(org);// REF283-18.1: these values build a DN, not a search filter
        company = escapeDN(company);
        userDN =
                new StringBuilder().append("uid=").append(uid)
                        .append(",ou=").append(org)
                        .append(",o=").append(company)
                        .append(",ou=").append(tenantGroupName)
                        .append(",").append(baseDN).toString();
        //System.out.println("createUser=" + userDN);
        BasicAttributes entry = new BasicAttributes();
        //ObjectClass attributes
        Attribute oc = new BasicAttribute("objectClass");
        entry.put(oc);
        oc.add("top");
        oc.add("person");
        oc.add("inetOrgPerson");
        oc.add("organizationalPerson");
        //uid:pwd
        entry.put(new BasicAttribute("uid", uid));
        entry.put(new BasicAttribute("userPassword", generateSSHA(pwd, algorithm)));
        //profile attributes
//        entry.put(new BasicAttribute("cn", name));
//        entry.put(new BasicAttribute("sn", n2q(lastName)));
//        entry.put(new BasicAttribute("givenName", n2q(firstName)));
//        entry.put(new BasicAttribute("mail", email));
        if (profile != null) {
            profile.forEach((key, value) -> {
                key = escapeQuery(key);// CWE-90 False Positive prove
                value = escapeQuery(n2q(value));// CWE-90 False Positive prove
                entry.put(new BasicAttribute(key, value));
            });
        }

        // REF283-18.1: NameAlreadyBoundException is not ignored, the entry that exists now was not created with the given password
        m_ctx.createSubcontext(userDN, entry);
        return userDN;
    }

    public String createEntry(String dn, Set<String> objectClasses, Map<String, String> attributes) throws NamingException {
        BasicAttributes entry = new BasicAttributes();
        //ObjectClass attributes
        Attribute oc = new BasicAttribute("objectClass");
        entry.put(oc);
        objectClasses.forEach((objectClass) -> {
            oc.add(objectClass);
        });
        //profile attributes
        attributes.forEach((key, value) -> {
            key = escapeQuery(key);// CWE-90 False Positive prove
            value = escapeQuery(n2q(value));// CWE-90 False Positive prove
            entry.put(new BasicAttribute(key, value));
        });

        try {
            m_ctx.createSubcontext(dn, entry);
        } catch (NameAlreadyBoundException ex) {
            // ignore
        }
        return dn;
    }

    public int addEntryAttrs(String entryDn, Map<String, String> attributes) throws NamingException {
        if (attributes == null || attributes.isEmpty()) {
            return 0;
        }
        //String dn = getDN(userID);
        if (log.isDebugEnabled()) {
            StringBuilder sb = new StringBuilder();
            sb.append("\n\tentryDn=").append(entryDn);
            attributes.forEach((key, value) -> {
                sb.append("\n\t ").append(key).append("=").append(value);
            });
            log.debug(sb);
        }
        List<ModificationItem> modList = new ArrayList<>();
        attributes.forEach((key, value) -> {
            key = escapeQuery(key);// CWE-90 False Positive prove
            value = escapeQuery(value);// CWE-90 False Positive prove
            if (StringUtils.isBlank(value)) {
                modList.add(new ModificationItem(DirContext.REMOVE_ATTRIBUTE, new BasicAttribute(key, value)));
            } else {
                modList.add(new ModificationItem(DirContext.ADD_ATTRIBUTE, new BasicAttribute(key, value)));
            }
        });
        int size = modList.size();
        if (size > 0) {
            ModificationItem[] mods = new ModificationItem[size];
            m_ctx.modifyAttributes(entryDn, modList.toArray(mods));
        }
        return size;
    }

    public int updateEntryAttrs(String entryDn, Map<String, String> attributes) throws NamingException {
        if (attributes == null || attributes.isEmpty()) {
            return 0;
        }
        //String dn = getDN(userID);
        if (log.isDebugEnabled()) {
            StringBuilder sb = new StringBuilder();
            sb.append("\n\tentryDn=").append(entryDn);
            attributes.forEach((key, value) -> {
                sb.append("\n\t ").append(key).append("=").append(value);
            });
            log.debug(sb);
        }
        List<ModificationItem> modList = new ArrayList<>();
        attributes.forEach((key, value) -> {
            key = escapeQuery(key);// CWE-90 False Positive prove
            value = escapeQuery(value);// CWE-90 False Positive prove
            if (StringUtils.isBlank(value)) {
                modList.add(new ModificationItem(DirContext.REMOVE_ATTRIBUTE, new BasicAttribute(key, value)));
            } else {
                modList.add(new ModificationItem(DirContext.REPLACE_ATTRIBUTE, new BasicAttribute(key, value)));
            }
        });
        int size = modList.size();
        if (size > 0) {
            ModificationItem[] mods = new ModificationItem[size];
            m_ctx.modifyAttributes(entryDn, modList.toArray(mods));
        }
        return size;
    }

    public void deleteUser(String uid) throws NamingException {
        log.debug(uid);
        List<Attributes> attrs = queryPerson("uid", uid);
        for (Attributes arrt : attrs) {
            String userDN = getAttr(arrt, DN);
            //System.out.println("deling="+userDN);
            updateUserGroups(userDN);
            m_ctx.unbind(userDN);
        }
//        String userDN = getDN(uid);
//        if (userDN != null) {
//            updateUserGroups(userDN);
//            m_ctx.unbind(userDN);
//        }
    }

    public void deleteEntry(String dn) throws NamingException {
        log.debug(dn);
        if (dn != null) {
            updateUserGroups(dn);
            m_ctx.unbind(dn);
        }
    }

    public void updateUserGroups(String userDN, String... newGroupDnList) throws NamingException {
        List<String>[] ret = parseAddedAndRemoved(getUserRoleGroups(userDN), newGroupDnList);
        List<String> addedList = ret[0];
        List<String> removedList = ret[1];

        // remove from existing groups
        for (String toBeRemovedGroupDn : removedList) {
            log.debug(userDN + ".remove=" + toBeRemovedGroupDn);
            ModificationItem[] mods = new ModificationItem[1];
            mods[0] = new ModificationItem(DirContext.REMOVE_ATTRIBUTE, new BasicAttribute("uniqueMember", userDN));
//            try {
            m_ctx.modifyAttributes(toBeRemovedGroupDn, mods);
//            } catch (Throwable ex) {
//                throw new NamingException(ex.getMessage() + "\n\tremove: " + userDN + "\n\tfrom: " + toBeRemovedGroupDn, ex);
//            }
        }

        // add to new groups
        for (String groupDN : addedList) {
            log.debug(userDN + ".add=" + groupDN);
            ModificationItem[] mods = new ModificationItem[1];
            mods[0] = new ModificationItem(DirContext.ADD_ATTRIBUTE, new BasicAttribute("uniqueMember", userDN));
//            try {
            m_ctx.modifyAttributes(groupDN, mods);
//            } catch (Throwable ex) {
//                throw new NamingException(ex.getMessage() + "\n\tadd: " + userDN + "\n\tto: " + groupDN, ex);
//            }
        }
    }

    public List<Attributes> queryOrganization(final String o) throws NamingException {
        String sFilter;
        if (StringUtils.isBlank(o)) {
            sFilter = "(&(objectClass=organization)&(ou:dn:=" + tenantGroupFilterValue + "))";
        } else {
            String value = escapeQuery(o);// CWE-90 False Positive prove
            sFilter = "(&(objectClass=organization)&(ou:dn:=" + tenantGroupFilterValue + ")&(o:dn:=" + value + "))";
        }
        return query(sFilter);
    }

    public List<Attributes> queryOrganizationUnit(String o, String ou) throws NamingException {
        //String sFilter = "(&(objectClass=organization)&(" + key + "=" + value + "))";
        o = escapeQuery(o);// CWE-90 False Positive prove
        ou = escapeQuery(ou);// CWE-90 False Positive prove
        String sFilter;
        if (StringUtils.isBlank(ou)) {
            sFilter = "(&(objectClass=organizationalUnit)&(ou:dn:=" + tenantGroupFilterValue + ")&(o:dn:=" + o + "))";
        } else {
            sFilter = "(&(objectClass=organizationalUnit)&(ou:dn:=" + tenantGroupFilterValue + ")&(o:dn:=" + o + ")&(ou:dn:=" + ou + "))";
        }
        return query(sFilter);
    }

    public List<Attributes> queryOrganizationUnitUsers(String o, String ou) throws NamingException {
        o = escapeQuery(o);// CWE-90 False Positive prove
        ou = escapeQuery(ou);// CWE-90 False Positive prove
        String sFilter;
        //sFilter = "(&(objectClass=inetOrgPerson)&(ou:dn:=" + tenantGroupName + ")&(o:dn:=" + dn + "))";
        if (StringUtils.isBlank(ou)) {
            sFilter = "(&(objectClass=inetOrgPerson)&(ou:dn:=" + tenantGroupFilterValue + ")&(o:dn:=" + o + "))";
        } else {
            sFilter = "(&(objectClass=inetOrgPerson)&(ou:dn:=" + tenantGroupFilterValue + ")&(o:dn:=" + o + ")&(ou:dn:=" + ou + "))";
        }
        return query(sFilter);
    }

    public List<String> queryGroupUsers(String cn) throws NamingException {
        cn = escapeQuery(cn);// CWE-90 False Positive prove
        List<String> uids = new ArrayList<>();
        String sFilter = "(&(objectClass=groupOfUniqueNames)&(ou:dn:=groups)(cn=" + cn + "))";
        List<Attributes> groupAttrs = query(sFilter);
        for (Attributes groupAttr : groupAttrs) {
            Attribute a = groupAttr.get("uniqueMember");
            for (int i = 0; i < a.size(); i++) {
                uids.add((String) a.get(i));
            }
        }
        return uids;
    }
}