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
package org.summerboot.jexpress.integration.ldap;

import org.apache.commons.lang3.StringUtils;
import org.summerboot.jexpress.api.auth.Authenticator;
import org.summerboot.jexpress.api.auth.User;
import org.summerboot.jexpress.boot.config.DeferredLog;
import org.summerboot.jexpress.boot.lifecycle.auth.AuthenticatorListener;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.security.auth.BootAuthenticator;
import org.summerboot.jexpress.security.auth.config.AuthConfig;
import org.summerboot.jexpress.util.concurrent.ConcurrencyLimiter;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.naming.AuthenticationException;
import javax.naming.Context;
import javax.naming.NameAlreadyBoundException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.ServiceUnavailableException;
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
import java.security.spec.InvalidKeySpecException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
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

    // REF284-NM1: the properties of the JNDI LDAP provider (milliseconds)
    static final String JNDI_CONNECT_TIMEOUT = "com.sun.jndi.ldap.connect.timeout";
    static final String JNDI_READ_TIMEOUT = "com.sun.jndi.ldap.read.timeout";

    /**
     * REF284-NM1: the most entries that the lookup of the user of a login asks the directory server for. A login name matches one entry; the first of them is the user. A directory that has more of them is
     * not right, the login fails (SizeLimitExceededException) instead of reading them all into memory
     */
    static final int LOGIN_MATCH_LIMIT = 10;

    // REF284-NM1: the open connections of all the agents (ldap.maxConcurrent). Every connection of the JNDI provider has a thread of its own (a platform thread, not a virtual one) that reads from its socket: a
    // directory server that does not answer would keep one of them for every login that waits for it
    private static final ConcurrencyLimiter CONNECTIONS = new ConcurrencyLimiter("LdapAgent", AuthConfig.DEFAULT_LDAP_MAX_CONCURRENT);

    /**
     * @return the connections that are open (the tests: they are all given back)
     */
    static int openConnections() {
        return CONNECTIONS.getInUse();
    }

    public static String replaceO(String dn, String newO) {
        return dn.replaceFirst("(o=)([^,]*)", "$1" + Matcher.quoteReplacement(escapeDN(newO)));// REF283-18.1
    }

    public static String replaceOU(String dn, String newOU) {
        return dn.replaceFirst("(ou=)([^,]*)", "$1" + Matcher.quoteReplacement(escapeDN(newOU)));// REF283-18.1
    }

    public static LdapAgent build() throws NamingException {
        return build(AuthConfig.cfg);
    }

    public static LdapAgent build(AuthConfig cfg) throws NamingException {
        return new LdapAgent(cfg.getLdapConfig(), cfg.getLdapBaseDN(), cfg.isTypeAD(), cfg.getLdapSchemaTenantGroupOU(), cfg.getPasswordAlgorithm());
    }

    public static LdapAgent build(Properties properties, String baseDN, boolean isAD, String tenantGroupName, String passwordAlgorithm) throws NamingException {
        return new LdapAgent(properties, baseDN, isAD, tenantGroupName, passwordAlgorithm);
    }

    public static Properties buildCfg(String host, int port, boolean isSSLEnabled, String ldapSSLConnectionFactoryClassName, String sslProtocol, String bindingUserDN, String bindingPassword) {
        return buildCfg(host, port, isSSLEnabled, ldapSSLConnectionFactoryClassName, sslProtocol, bindingUserDN, bindingPassword, AuthConfig.DEFAULT_LDAP_CONNECT_TIMEOUT_SECONDS, AuthConfig.DEFAULT_LDAP_READ_TIMEOUT_SECONDS);
    }

    /**
     * @param connectTimeoutSeconds REF284-NM1: {@code com.sun.jndi.ldap.connect.timeout}: the time that the TCP connection and the answer to the bind of the connection may take, 0 = no limit
     * @param readTimeoutSeconds    REF284-NM1: {@code com.sun.jndi.ldap.read.timeout}: the time that the answer to a request may take once the connection is made, 0 = no limit. It is also the time limit of a search
     */
    public static Properties buildCfg(String host, int port, boolean isSSLEnabled, String ldapSSLConnectionFactoryClassName, String sslProtocol, String bindingUserDN, String bindingPassword, int connectTimeoutSeconds, int readTimeoutSeconds) {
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
        if (connectTimeoutSeconds > 0) { // REF284-NM1: without them a directory server that does not answer blocks the caller for ever
            tempCfg.put(JNDI_CONNECT_TIMEOUT, String.valueOf(TimeUnit.SECONDS.toMillis(connectTimeoutSeconds)));
        }
        if (readTimeoutSeconds > 0) {
            tempCfg.put(JNDI_READ_TIMEOUT, String.valueOf(TimeUnit.SECONDS.toMillis(readTimeoutSeconds)));
        }
        return tempCfg;
    }

    public static final String DN = "dn";

    protected final Properties cfg;
    protected final String baseDN;
    protected final boolean isAD;
    protected final String tenantGroupName;
    protected final String tenantGroupFilterValue; // REF283-16.4: tenantGroupName escaped for LDAP filters
    protected final String algorithmPasswordDigest; // the scheme of the userPassword that this agent writes, see generatePasswordHash
    protected LdapContext m_ctx = null;//not thread safe
    protected String uidKey;
    private boolean connectionPermit; // REF284-NM1: this agent holds one of the permits of CONNECTIONS

    public LdapContext getLdapContext() {
        return m_ctx;
    }

    /**
     * Not Threadsafe
     *
     * @param algorithmPasswordDigest the scheme of the userPassword that this agent writes: {@link #generateSSHA(String)}, and {@link #createUser} and {@link #changePassword} when they are not given one,
     *                                see {@link #generatePasswordHash(String, String, int)} for the values. Null or blank = {@link AuthConfig#DEFAULT_LDAP_PASSWORD_ALGORITHM}
     */
    public LdapAgent(Properties cfg, String baseDN, boolean isAD, String tenantGroupName, String algorithmPasswordDigest) throws NamingException {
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
        this.algorithmPasswordDigest = StringUtils.isBlank(algorithmPasswordDigest) ? AuthConfig.DEFAULT_LDAP_PASSWORD_ALGORITHM : algorithmPasswordDigest.trim();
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

    public String getAlgorithmPasswordDigest() {
        return algorithmPasswordDigest;
    }

    @Override
    public void close() {
        try {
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
        } finally {
            releaseConnection();
        }
    }

    private void releaseConnection() {
        if (connectionPermit) {
            connectionPermit = false;
            CONNECTIONS.release();
        }
    }

    /**
     * @throws ServiceUnavailableException REF284-NM1: ldap.maxConcurrent connections are open
     */
    protected void connect() throws NamingException {
        close();
        log.debug(baseDN + ", isAD=" + isAD);
        // REF284-NM1: the limit of the open connections, a connection above it fails at once. The limit of the configuration is read here: a reload applies to the next connection
        int max = AuthConfig.cfg.getLdapMaxConcurrent();
        CONNECTIONS.setLimit(max < 1 ? Integer.MAX_VALUE : max);
        if (!CONNECTIONS.tryAcquire()) {
            throw new ServiceUnavailableException("LDAP is busy: " + CONNECTIONS.getLimit() + " connections are open (ldap.maxConcurrent), try again later");
        }
        connectionPermit = true;
        try {
            m_ctx = new InitialLdapContext(cfg, null);
        } catch (NamingException | RuntimeException ex) {
            releaseConnection(); // the connection was not made: the permit goes back
            throw ex;
        }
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
        return queryPerson(key, value, 0);
    }

    /**
     * @param countLimit REF284-NM1: the most entries that the directory server is asked for, 0 = no limit. More entries than that is a SizeLimitExceededException
     */
    public List<Attributes> queryPerson(String key, String value, long countLimit) throws NamingException {
        //String sFilter = "(&(objectClass=inetOrgPerson)&(" + key + "=" + value + "))";
        //String sFilter = "(&(objectClass=organizationalPerson)&(" + key + "=" + value + "))";
        key = escapeQuery(key);// CWE-90 False Positive prove
        value = escapeQuery(value);// CWE-90 False Positive prove
        String objectClass = isAD ? "organizationalPerson" : "inetOrgPerson";
        String sFilter = "(&(objectClass=" + objectClass + ")&(" + key + "=" + value + "))";
        return query(sFilter, countLimit);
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
        return query(filter, 0);
    }

    /**
     * @param filter     LDAP filter string, already properly escaped or constructed safely.
     * @param countLimit REF284-NM1: the most entries that the directory server is asked for, 0 = no limit. More entries than that is a SizeLimitExceededException
     */
    public List<Attributes> query(final String filter, final long countLimit) throws NamingException {
        if (log.isDebugEnabled()) {
            String logTxt = SecurityUtil.sanitizeCRLF("base=" + baseDN + "\n\t filter=" + filter);
            log.debug(logTxt);
        }
        List<Attributes> ret = new ArrayList<>();
        SearchControls ctrls = new SearchControls();
        ctrls.setSearchScope(SearchControls.SUBTREE_SCOPE);
        ctrls.setTimeLimit(searchTimeLimitMillis()); // REF284-NM1: the directory server stops a search that takes longer than this
        ctrls.setCountLimit(countLimit);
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

    /**
     * REF284-NM1: the time that a search may take, asked of the directory server: the read timeout of the connection ({@code com.sun.jndi.ldap.read.timeout}, the JNDI provider sends whole seconds), 0 = none
     */
    protected int searchTimeLimitMillis() {
        Object timeout = cfg == null ? null : cfg.get(JNDI_READ_TIMEOUT);
        if (timeout == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(timeout.toString().trim()));
        } catch (NumberFormatException ex) {
            return 0;
        }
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
     * @return the Base64 of the plain digest: no salt and a single round, a leaked value is cracked in seconds
     * @throws NoSuchAlgorithmException
     * @deprecated REF283-V5-04: not a safe way to store a password, use {@link #generateSSHA(String, String)} (PBKDF2-SHA256 by default)
     */
    @Deprecated
    public static String hashMD5Password(String password, String algorithm) throws NoSuchAlgorithmException {
        warnOnce("hashMD5Password", "SECURITY WARNING: LdapAgent.hashMD5Password stores an unsalted, single-round digest: use LdapAgent.generateSSHA(password, \"PBKDF2-SHA256\")"); // REF283-V5-04
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        digest.update(password.getBytes(StandardCharsets.UTF_8));
        byte[] md5 = digest.digest();
        String md5Password = Base64.getEncoder().encodeToString(md5);
        //return "{MD5}" + md5Password;
        return md5Password;
    }

    /**
     * REF283-V5-04: the salt of the salted digest schemes (SSHA...), it was 4 bytes
     */
    protected static final int SALT_LENGTH = 16;

    /**
     * REF283-V5-04: PBKDF2 (OpenLDAP pw-pbkdf2 format): a 16 byte random salt, and the iterations of the OWASP recommendation
     */
    protected static final int PBKDF2_SALT_LENGTH = 16;
    protected static final int PBKDF2_SHA256_ITERATIONS = 600_000;
    protected static final int PBKDF2_SHA512_ITERATIONS = 210_000;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private static void warnOnce(String key, String message) {
        if (WARNED.add(key)) {
            log.warn(message);
        }
    }

    /**
     * REF283-V5-04
     *
     * @param algorithm the value of {@code ldap.PasswordAlgorithm} or {@code algorithm.PasswordDigest}
     * @return true if the value is neither PBKDF2 nor a salted SHA-2 scheme: a fast hash that is cracked quickly (SHA-1, MD5), or a digest that no directory server knows as a scheme (SHA3-256...)
     */
    public static boolean isLegacyPasswordAlgorithm(String algorithm) {
        if (algorithm == null || algorithm.isBlank()) {
            return false;
        }
        return switch (algorithm.trim().toUpperCase(Locale.ROOT)) {
            case "PBKDF2-SHA256", "PBKDF2-SHA512", "SSHA256", "SHA-256", "SHA256", "SSHA384", "SHA-384", "SHA384", "SSHA512", "SHA-512", "SHA512" -> false;
            default -> true;
        };
    }

    /**
     * Hash a password with the password algorithm of this agent, see {@link #generateSSHA(String, String)}.
     */
    public String generateSSHA(String password) throws NoSuchAlgorithmException {
        return generateSSHA(password, algorithmPasswordDigest);
    }

    /**
     * Hash a password for the {@code userPassword} attribute. REF283-V5-04: the result is labelled with the scheme that it really is
     * (it used to be {@code {SSHA}} for every algorithm, so a directory server could not verify the SHA-256 and SHA3-256 ones).
     *
     * @param _password
     * @param algorithmPasswordDigest <ul>
     *                                <li>{@code PBKDF2-SHA256} (default) and {@code PBKDF2-SHA512}: {@code {PBKDF2-SHA256}iterationssalthash}, the format of the OpenLDAP pw-pbkdf2 module (salt and hash are Base64 with '+' replaced by '.', without padding)</li>
     *                                <li>{@code SSHA512}, {@code SSHA384}, {@code SSHA256} (also SHA-512, SHA-384, SHA-256): salted SHA-2, one round, the scheme names of 389-DS, OpenDJ and OpenLDAP pw-sha2</li>
     *                                <li>legacy, a WARN is logged: {@code SSHA} (SHA-1), {@code SMD5} (MD5), and any other digest of the JDK (SHA3-256 was the default), which is written as {@code {SSHA}} and is not a scheme of any directory server</li>
     *                                </ul>
     *                                null or blank = {@link AuthConfig#DEFAULT_LDAP_PASSWORD_ALGORITHM} (an agent uses its own password algorithm with {@link #generateSSHA(String)})
     * @return
     * @throws NoSuchAlgorithmException
     */
    public static String generateSSHA(String _password, String algorithmPasswordDigest) throws NoSuchAlgorithmException {
        return generatePasswordHash(_password, algorithmPasswordDigest, 0);
    }

    /**
     * @param pbkdf2Iterations REF283-V5-04: the iterations of PBKDF2, 0 = the default of the algorithm (PBKDF2-SHA256 {@value #PBKDF2_SHA256_ITERATIONS}, PBKDF2-SHA512 {@value #PBKDF2_SHA512_ITERATIONS})
     * @see #generateSSHA(String, String)
     */
    public static String generatePasswordHash(String _password, String algorithm, int pbkdf2Iterations) throws NoSuchAlgorithmException {
        if (_password == null || _password.isEmpty()) {
            throw new IllegalArgumentException("password is required");
        }
        String name = StringUtils.isBlank(algorithm) ? AuthConfig.DEFAULT_LDAP_PASSWORD_ALGORITHM : algorithm.trim();
        switch (name.toUpperCase(Locale.ROOT)) {
            case "PBKDF2-SHA256":
                return pbkdf2(_password, "PBKDF2WithHmacSHA256", "{PBKDF2-SHA256}", 32, pbkdf2Iterations > 0 ? pbkdf2Iterations : PBKDF2_SHA256_ITERATIONS);
            case "PBKDF2-SHA512":
                return pbkdf2(_password, "PBKDF2WithHmacSHA512", "{PBKDF2-SHA512}", 64, pbkdf2Iterations > 0 ? pbkdf2Iterations : PBKDF2_SHA512_ITERATIONS);
            case "SSHA512", "SHA-512", "SHA512":
                return saltedDigest(_password, "SHA-512", "{SSHA512}");
            case "SSHA384", "SHA-384", "SHA384":
                return saltedDigest(_password, "SHA-384", "{SSHA384}");
            case "SSHA256", "SHA-256", "SHA256":
                return saltedDigest(_password, "SHA-256", "{SSHA256}");
            case "SSHA", "SHA-1", "SHA1":
                warnOnce("SSHA", "SECURITY WARNING: LDAP password algorithm " + name + " (salted SHA-1) is weak, use PBKDF2-SHA256");
                return saltedDigest(_password, "SHA-1", "{SSHA}");
            case "SMD5", "MD5":
                warnOnce("SMD5", "SECURITY WARNING: LDAP password algorithm " + name + " (salted MD5) is broken, use PBKDF2-SHA256");
                return saltedDigest(_password, "MD5", "{SMD5}");
            default: // legacy: the digest that the JDK knows is salted and labelled {SSHA} as it always was
                warnOnce(name, "SECURITY WARNING: LDAP password algorithm " + name + " is a single-round digest labelled {SSHA}, which is not a password scheme of a directory server: use PBKDF2-SHA256");
                return saltedDigest(_password, name, "{SSHA}");
        }
    }

    private static String saltedDigest(String password, String digestAlgorithm, String label) throws NoSuchAlgorithmException {
        byte[] salt = new byte[SALT_LENGTH];
        SECURE_RANDOM.nextBytes(salt);

        MessageDigest crypt = MessageDigest.getInstance(digestAlgorithm);
        crypt.reset();
        crypt.update(password.getBytes(StandardCharsets.UTF_8));
        crypt.update(salt);
        byte[] hash = crypt.digest();

        byte[] hashPlusSalt = new byte[hash.length + salt.length];
        System.arraycopy(hash, 0, hashPlusSalt, 0, hash.length);
        System.arraycopy(salt, 0, hashPlusSalt, hash.length, salt.length);

        return label + Base64.getEncoder().encodeToString(hashPlusSalt);
    }

    private static String pbkdf2(String password, String jcaAlgorithm, String label, int hashBytes, int iterations) throws NoSuchAlgorithmException {
        byte[] salt = new byte[PBKDF2_SALT_LENGTH];
        SECURE_RANDOM.nextBytes(salt);
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, hashBytes * 8);
        try {
            byte[] hash = SecretKeyFactory.getInstance(jcaAlgorithm).generateSecret(spec).getEncoded();
            return label + iterations + "$" + ab64(salt) + "$" + ab64(hash);
        } catch (InvalidKeySpecException ex) {
            throw new IllegalArgumentException("invalid PBKDF2 parameters: " + ex.getMessage(), ex);
        } finally {
            spec.clearPassword();
        }
    }

    /**
     * the "adapted" Base64 of the OpenLDAP pw-pbkdf2 module: '+' is replaced by '.', no padding
     */
    private static String ab64(byte[] bytes) {
        return Base64.getEncoder().withoutPadding().encodeToString(bytes).replace('+', '.');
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
        List<Attributes> userAttrs = queryPerson(uidKey, username, LOGIN_MATCH_LIMIT);//key =[uid, mail, email, employeeNumber, etc.]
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
        // REF283-V5-03: keep the groups before the bind: authenticate() leaves the connection bound as the user and removes the credentials of the binding account from the environment,
        // a search after it would run as the user. The time difference to an unknown user name is hidden by login.failure.minDuration.milliseconds (BootAuthenticator.padFailedLogin).
        List<Attributes> groupAttrs = getUserRoleGroups(dn);

        try {
            authenticate(dn, password);
        } catch (AuthenticationException ex) {
            if (listener != null) {
                listener.onLoginRejected(username, MASKED_PASSWORD);
            }
            return null;
        }
        User user = new User(0L, loginName(userAttr, uidKey, username)); // REF283-V6-02
        user.setDisplayName(displayName);
        for (Attributes groupAttr : groupAttrs) {
            user.addGroup(getAttr(groupAttr, "cn"));
        }
        return user;
    }

    /**
     * REF283-V6-02: the name of the caller is the value that the directory has for the attribute that the user logs in with, not the string that was typed: {@code ALICE}, {@code a(lice} and {@code ali*ce}
     * are one account, and one identity in the token and in the role mapping. The directory matched the typed name with the rules of the attribute: the value of the attribute that is the same name
     * ({@link SecurityUtil#normalizeLoginName(String)}) is taken, the typed name is kept when there is no such value (the attribute is not returned, or the directory matched the name by another rule).
     */
    protected static String loginName(Attributes userAttr, String attrName, String typedName) throws NamingException {
        Attribute attr = userAttr == null || attrName == null ? null : userAttr.get(attrName);
        if (attr != null) {
            String typedKey = SecurityUtil.normalizeLoginName(typedName);
            NamingEnumeration<?> values = attr.getAll();
            try {
                while (values.hasMore()) {
                    Object value = values.next();
                    if (value instanceof String s && !s.isBlank() && typedKey.equals(SecurityUtil.normalizeLoginName(s))) {
                        return s;
                    }
                }
            } finally {
                values.close();
            }
        }
        return typedName;
    }

    /**
     * @param algorithm the scheme of the new userPassword, null or blank = the password algorithm of this agent
     */
    public void changePassword(String uid, String newPassword, String algorithm) throws NamingException, NoSuchAlgorithmException {
        String dn = getDN(uid);
//        Object pwd = cfg.get(Context.SECURITY_CREDENTIALS);
//        String rootCredential = String.valueOf(pwd);
        BasicAttribute ba = new BasicAttribute("userPassword", hashPassword(newPassword, algorithm));
        ModificationItem[] mods = new ModificationItem[1];
        mods[0] = new ModificationItem(DirContext.REPLACE_ATTRIBUTE, ba);
        m_ctx.modifyAttributes(dn, mods);
    }

    private String hashPassword(String password, String algorithm) throws NoSuchAlgorithmException {
        return StringUtils.isBlank(algorithm) ? generateSSHA(password) : generateSSHA(password, algorithm);
    }

    public static String n2q(String s) {
        return StringUtils.isBlank(s) ? "?" : escapeQuery(s);// CWE-90 False Positive prove
    }

    /**
     * @param algorithm the scheme of the userPassword, null or blank = the password algorithm of this agent
     */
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
        entry.put(new BasicAttribute("userPassword", hashPassword(pwd, algorithm)));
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
