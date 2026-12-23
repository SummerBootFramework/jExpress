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
package org.summerboot.jexpress.security.auth.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.apache.tika.utils.StringUtils;
import org.bouncycastle.operator.OperatorCreationException;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.integration.ldap.LdapAgent;
import org.summerboot.jexpress.integration.ldap.ssl.LdapSslConnectionFactory1;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.security.auth.LoginThrottle;
import org.summerboot.jexpress.security.auth.RoleMapping;
import org.summerboot.jexpress.security.ssl.SslUtil;
import org.summerboot.jexpress.security.token.jwt.JwtAgent;
import org.summerboot.jexpress.security.token.jwt.JwtAgentFactory;
import org.summerboot.jexpress.security.token.jwt.JwtClaims;
import org.summerboot.jexpress.security.token.jwt.issuer.JwtIssuerConfig;
import org.summerboot.jexpress.security.token.jwt.issuer.MultiIssuerJwtAgent;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
//@ImportResource(BootConstant.FILE_CFG_AUTH)
public class AuthConfig extends BootConfig {

    public static void main(String[] args) {
        String t = generateTemplate(AuthConfig.class);
        System.out.println(t);
    }

    /**
     * REF283-V5-04: the password algorithm of an LdapAgent that is not given one, {@code algorithm.PasswordDigest} of boot.conf (read once at startup)
     */
    public static final String DEFAULT_LDAP_PASSWORD_ALGORITHM = BackOffice.agent.getAlgorithmPasswordDigest();

    // REF284-NM1: the defaults of ldap.connect.timeout.seconds, ldap.read.timeout.seconds and ldap.maxConcurrent (constants: LdapAgent uses them without loading this class)
    public static final int DEFAULT_LDAP_CONNECT_TIMEOUT_SECONDS = 5;
    public static final int DEFAULT_LDAP_READ_TIMEOUT_SECONDS = 10;
    public static final int DEFAULT_LDAP_MAX_CONCURRENT = 200;

    public static final AuthConfig cfg = new AuthConfig();

    private volatile JwtAgent jwtAgent = JwtAgentFactory.create(JwtAgentFactory.DEFAULT);

    protected AuthConfig() {
        reset();
    }

    @Override
    protected void reset() {
        ldapSSLConnectionFactoryClassName = LdapSslConnectionFactory1.class.getName();
    }

    @Override
    public AuthConfig temp() {
        AuthConfig temp = (AuthConfig) super.temp();
        AuthConfig current = cfg;//AuthConfig.instance(AuthConfig.class);
        temp.addDeclareRoles(current.getDeclareRoles());
        return temp;
    }

    //1.1 LDAP settings
    @ConfigHeader(title = "1.1 LDAP connection settings")
    @Config(key = "ldap.type.AD", defaultValue = "false",
            desc = "set it true only when LDAP is implemented by Microsoft Active Directory (AD)\n"
                    + "false when use others like Open LDAP, IBM Tivoli, Apache")
    protected volatile boolean typeAD;

    @Config(key = "ldap.host",
            desc = "LDAP will be disabled when host is not provided")
    protected volatile String ldapHost;

    @Config(key = "ldap.port",
            desc = "LDAP 389, LDAP over SSL 636, AD global 3268, AD global over SSL 3269")
    protected volatile int ldapPort;

    @Config(key = "ldap.baseDN")
    protected volatile String ldapBaseDN;

    @Config(key = "ldap.bindingUserDN")
    protected volatile String bindingUserDN;

    @JsonIgnore
    @Config(key = "ldap.bindingPassword", validate = Config.Validate.Encrypted)
    protected volatile String bindingPassword;

    // REF283-V5-04
    @Config(key = "ldap.PasswordAlgorithm",
            desc = "The scheme of the userPassword that the LdapAgent of LdapAgent.build() writes (createUser/changePassword/generateSSHA), the directory server must support it. "
                    + "Blank (default) = algorithm.PasswordDigest of boot.conf (PBKDF2-SHA256 by default). Valid values: "
                    + "PBKDF2-SHA256 (OpenLDAP pw-pbkdf2 format), PBKDF2-SHA512, SSHA512, SSHA384, SSHA256 (salted SHA-2, one round); "
                    + "legacy and weak (a WARN is logged): SSHA (SHA-1), SMD5 (MD5), and a digest of the JDK such as SHA3-256 (the old default, labelled {SSHA}, which no directory server verifies)")
    protected volatile String passwordAlgorithm;

    @Config(key = "ldap.schema.TenantGroup.ou")
    protected volatile String ldapSchemaTenantGroupOU;

    // REF284-NM1
    @Config(key = "ldap.connect.timeout.seconds", defaultValue = "" + DEFAULT_LDAP_CONNECT_TIMEOUT_SECONDS,
            desc = "REF284-NM1: the time that the connection to the directory server may take (com.sun.jndi.ldap.connect.timeout: the TCP connection, and the answer to the bind of the connection), 0 = no limit (SECURITY WARNING). "
                    + "There was no limit: a directory that did not answer (a firewall that drops the packets, a node that hangs) kept every login that waited for it, with its virtual thread, its permit of the business executor, "
                    + "and a platform thread of the JNDI connection, for ever, and when all the permits were kept the server answered 429 to every request")
    protected volatile int ldapConnectTimeoutSeconds = DEFAULT_LDAP_CONNECT_TIMEOUT_SECONDS;

    @Config(key = "ldap.read.timeout.seconds", defaultValue = "" + DEFAULT_LDAP_READ_TIMEOUT_SECONDS,
            desc = "REF284-NM1: the time that the directory server may take to answer a request after the connection is made (a search, the bind of the user; com.sun.jndi.ldap.read.timeout), 0 = no limit (SECURITY WARNING). "
                    + "It is also the time limit that a search asks the directory server to keep (SearchControls.setTimeLimit, in whole seconds). A login makes four requests (bind, two searches, the bind of the user): "
                    + "with the defaults it can take up to " + (DEFAULT_LDAP_CONNECT_TIMEOUT_SECONDS * 2 + DEFAULT_LDAP_READ_TIMEOUT_SECONDS * 3) + " seconds in the worst case, nio.server.BizExecutor.TaskTimeoutSeconds is the limit of the whole request")
    protected volatile int ldapReadTimeoutSeconds = DEFAULT_LDAP_READ_TIMEOUT_SECONDS;

    @Config(key = "ldap.maxConcurrent", defaultValue = "" + DEFAULT_LDAP_MAX_CONCURRENT,
            desc = "REF284-NM1: the most LDAP connections that are open at the same time in this application (the logins, and the code that builds an LdapAgent), 0 = no limit (SECURITY WARNING). "
                    + "Every connection has a platform thread of the JNDI provider that reads from the socket, a directory that does not answer keeps one for every login that waits for it. "
                    + "An LdapAgent above the limit fails at once with a ServiceUnavailableException, a login is answered 503 Service Unavailable with Retry-After: the other requests of the server are not affected")
    protected volatile int ldapMaxConcurrent = DEFAULT_LDAP_MAX_CONCURRENT;

    //1.2 LDAP Client keystore
    protected final static String ID = "ldap";
    protected static final String KEY_kmf_key = ID + ".ssl.KeyStore";
    protected static final String KEY_kmf_StorePwdKey = ID + ".ssl.KeyStorePwd";
    protected static final String KEY_kmf_AliasKey = ID + ".ssl.KeyAlias";
    protected static final String KEY_kmf_AliasPwdKey = ID + ".ssl.KeyPwd";
    @ConfigHeader(title = "1.2 LDAP Client keystore")
    @JsonIgnore
    @Config(key = KEY_kmf_key, StorePwdKey = KEY_kmf_StorePwdKey,
            AliasKey = KEY_kmf_AliasKey, AliasPwdKey = KEY_kmf_AliasPwdKey,
            desc = DESC_KMF_CLIENT, callbackMethodName4Dump = "generateTemplate_keystore")
    protected volatile KeyManagerFactory kmf;

    protected void generateTemplate_keystore(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_kmf_key, currentValues, "", sb, true);
        appendCurrentValue(KEY_kmf_StorePwdKey, currentValues, "DEC(" + DESC_PLAINPWD + ")", sb, true);
        appendCurrentValue(KEY_kmf_AliasKey, currentValues, "", sb, true);
        appendCurrentValue(KEY_kmf_AliasPwdKey, currentValues, "DEC(" + DESC_PLAINPWD + ")", sb, true);
        generateTemplate = true;
    }

    @Config(key = "ldap.ssl.protocol", defaultValue = SslUtil.DEFAULT_PROTOCOL, desc = DESC_TLS_PROTOCOL)
    protected volatile String ldapTLSProtocol = SslUtil.DEFAULT_PROTOCOL;

    @Config(key = "ldap.ssl.Groups", defaultValue = SslUtil.DEFAULT_TLS_GROUPS, desc = SslUtil.DEFAULT_TLS_GROUPS_DESC)
    protected volatile String[] ldapTLSGroups = SslUtil.DEFAULT_TLS_GROUPS.split(",\\s*"); // REF283-5

    // REF283-11
    @Config(key = "ldap.ssl.CipherSuites", desc = SslUtil.CIPHER_SUITES_DESC)
    protected volatile String[] ldapTLSCipherSuites;

    @Config(key = "ldap.SSLConnectionFactoryClass")
    protected volatile String ldapSSLConnectionFactoryClassName;

    //1.3 LDAP Client truststore
    protected static final String KEY_tmf_key = ID + ".ssl.TrustStore";
    protected static final String KEY_tmf_StorePwdKey = ID + ".ssl.TrustStorePwd";
    @ConfigHeader(title = "1.3 LDAP Client truststore")
    @Config(key = KEY_tmf_key, StorePwdKey = KEY_tmf_StorePwdKey,
            desc = DESC_TMF_CLIENT, callbackMethodName4Dump = "generateTemplate_truststore")
    @JsonIgnore
    protected volatile TrustManagerFactory tmf;

    protected void generateTemplate_truststore(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_tmf_key, currentValues, "", sb, true);
        appendCurrentValue(KEY_tmf_StorePwdKey, currentValues, "DEC(" + DESC_PLAINPWD + ")", sb, true);
        generateTemplate = true;
    }

    protected volatile Properties ldapConfig;

    // 1.4 Login protection, REF283-V5-03
    @ConfigHeader(title = "1.4 Login protection (brute-force throttling)",
            desc = "REF283-V5-03: the failed logins are counted per user name + address and per address (the TCP peer, an IPv6 peer by its /64 prefix: behind a reverse proxy it is the address of the proxy), a counter that reaches its limit within the window "
                    + "locks its key, the login is answered with 429 Too Many Requests and Retry-After, without asking the directory. The lock doubles for every following lock of the same key up to the maximum. "
                    + "REF283-V6-02: spellings of a user name that the directory reads as one name (case, full-width letters, zero width characters, the characters that are removed from the search filter) share one counter. "
                    + "The counters are kept in the memory of this node.")
    @Config(key = "login.throttle.maxFailures.perUser", defaultValue = "5",
            desc = "failed logins of one user name from one address within the window that lock them, 0 = off. The logins of that user name and address that are still running count like failures (REF283-V6-01): "
                    + "no more than this number of parallel logins is let through, the others get 429 with Retry-After: 1")
    protected volatile int loginMaxFailuresPerUser = 5;

    @Config(key = "login.throttle.maxFailures.perAddress", defaultValue = "100",
            desc = "failed logins from one address within the window that lock it (password spraying over many user names), 0 = off. The logins from that address that are still running count like failures (REF283-V6-01). "
                    + "Raise it or set 0 when all the clients come through one reverse proxy")
    protected volatile int loginMaxFailuresPerAddress = 100;

    @Config(key = "login.throttle.window.seconds", defaultValue = "300", desc = "the time in which the failed logins are counted")
    protected volatile int loginThrottleWindowSeconds = 300;

    @Config(key = "login.throttle.lock.seconds", defaultValue = "60", desc = "the first lock time, it doubles for every following lock of the same key")
    protected volatile int loginThrottleLockSeconds = 60;

    @Config(key = "login.throttle.lock.max.seconds", defaultValue = "900", desc = "the maximum lock time")
    protected volatile int loginThrottleLockMaxSeconds = 900;

    @Config(key = "login.throttle.maxEntries", defaultValue = "10000",
            desc = "REF283-V6-02: the number of the keys (user name + address, address) that the throttle keeps in memory. When the table is full the keys that were not used for the longest time are dropped (a lock only when nothing else is left): "
                    + "a flood of failed logins from many addresses pushes the counters of other clients out of the table, a node that warns that the table is full needs a larger one")
    protected volatile int loginThrottleMaxEntries = 10_000;

    @Config(key = "login.failure.minDuration.milliseconds", defaultValue = "300",
            desc = "A failed login is answered after at least this time, so the time does not tell a wrong password from an unknown user name (the directory answers the second one faster), 0 = off. "
                    + "It holds a thread of the business executor for that time, which is cheap with the default VirtualThread mode")
    protected volatile int loginFailureMinDurationMs = 300;

    @JsonIgnore
    protected volatile LoginThrottle loginThrottle = new LoginThrottle(5, 100, 300_000L, 60_000L, 900_000L, 10_000);

    //2. JWT
    protected static final String KEY_privateKeyFile = "jwt.asymmetric.SigningKeyFile";
    protected static final String KEY_privateKeyPwd = "jwt.asymmetric.SigningKeyPwd";
    protected static final String KEY_publicKeyFile = "jwt.asymmetric.ParsingKeyFile";

    protected static final String JWT_PRIVATE_KEY_FILE = "jwt_private.key";
    protected static final String JWT_PUBLIC_KEY_FILE = "jwt_public.key";
    protected static final String JWT_ISSUERS_SAMPLE_FILE = "jwt_issuers.json.sample";

    @ConfigHeader(title = "2. JWT",
            desc = "REF284-1: the lifetime, aud, groups and filter keys are named by role:\n"
                    + "jwt.sign.*: the tokens issued by this service\n"
                    + "jwt.self.parse.*: the tokens of this service itself (no iss, or iss equal to jwt.issuer)\n"
                    + "jwt.all.parse.*: every token that is parsed, also those of other issuers",
            example = "To generate the keypair manually:\n"
                    + "step1. generate keypair: openssl genrsa -des3 -out keypair.pem 4096 \n"
                    + "step2. export public key: openssl rsa -in keypair.pem -outform PEM -pubout -out " + JWT_PUBLIC_KEY_FILE + "\n"
                    + "step3. export private key: openssl rsa -in keypair.pem -out private_unencrypted.pem -outform PEM " + "\n"
                    + "step4. encrypt and convert private key from PKCS#1 to PKCS#8: openssl pkcs8 -topk8 -inform PEM -outform PEM -in private_unencrypted.pem -out " + JWT_PRIVATE_KEY_FILE + "\n"
                    + "In case need to re-encrypt: openssl pkcs8 -topk8 -v2 aes256 -in " + JWT_PRIVATE_KEY_FILE + " -out new.key")
    @Config(key = KEY_privateKeyFile,
            // REF283-5
            desc = "Path to an encrypted private key file in PKCS#8 format: RSA with minimal 3072 key size (2048 is quantum-vulnerable and weak), or post-quantum ML-DSA-44/65/87 (FIPS 204, JWS alg ML-DSA-65 etc.).\n"
                    + "For ML-DSA keys generate them with OpenSSL 3.5+: openssl genpkey -algorithm ML-DSA-65. The key algorithm is detected automatically from the key file, algorithm.Asymmetric is only the fallback.",
            callbackMethodName4Dump = "generateTemplate_privateKeyFile")
    protected volatile File privateKeyFile;

    protected void generateTemplate_privateKeyFile(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_privateKeyFile, currentValues, JWT_PRIVATE_KEY_FILE, sb);
        generateTemplate = true;
    }

    @JsonIgnore
    @Config(key = KEY_privateKeyPwd, validate = Config.Validate.Encrypted,
            desc = "The password for the private key above",
            callbackMethodName4Dump = "generateTemplate_privateKeyPwd")
    protected volatile String privateKeyPwd;

    protected void generateTemplate_privateKeyPwd(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_privateKeyPwd, currentValues, DEFAULT_DEC_VALUE, sb);
    }

    @Config(key = KEY_publicKeyFile,
            desc = "Path to the public key file corresponding to this private key: a \"-----BEGIN PUBLIC KEY-----\" PEM, or an X.509 certificate (PEM or DER). The algorithm is detected automatically.",
            callbackMethodName4Dump = "generateTemplate_publicKeyFile")
    protected volatile File publicKeyFile;

    protected void generateTemplate_publicKeyFile(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_publicKeyFile, currentValues, JWT_PUBLIC_KEY_FILE, sb);
    }

    // REF283-9
    @Config(key = "jwt.impl", defaultValue = "jjwt",
            desc = "JWT library, selected at startup: jjwt, nimbus (HMAC/RSA/EC/ML-DSA), or the fully qualified class name of a org.summerboot.jexpress.security.token.jwt.JwtAgent implementation with a public no-arg constructor\n" +
                    "see: https://github.com/SummerBootFramework/jExpress/blob/main/docs/adr/0002-jwt-agent-multi-issuer.md")
    protected volatile String jwtImpl;
    // REF283-9
    @Config(key = "jwt.issuers.file",
            desc = "Optional JSON file listing other trusted token issuers (channels), see https://github.com/SummerBootFramework/jExpress/blob/main/docs/adr/0002-jwt-multi-issuer.md\n"
                    + "When it is not set, the sample file " + JWT_ISSUERS_SAMPLE_FILE + " is generated next to this file if it does not exist, copy and edit it, then set this key.",
            example = "https://github.com/SummerBootFramework/jExpress/blob/main/docs/adr/0002-jwt-issuers-sample.md")
    protected volatile File jwtIssuersFile;

    @JsonIgnore
    @Config(key = "jwt.symmetric.key", validate = Config.Validate.Encrypted,
            desc = "HMAC-SHA key for bothe signing and parsing, it will be ignored when asymmetric one is specified.\n"
                    + "Use this command to generate this key: java -jar <app>.jar -jwt <HS256, HS384, HS512>")
    protected volatile String symmetricKey;

    // REF284-1
    @Config(key = "jwt.sign.ttl.minutes", defaultValue = "1440")
    protected volatile int jwtTTLMinutes;

    // REF283-9
    @Config(key = "jwt.issuer", desc = "the iss written into every token issued by this service, and required in every token with iss (a token without it is rejected). Default is the value of @Version of the Main class.")
    protected volatile String jwtIssuer;

    // REF283-18.6, REF284-1
    @Config(key = "jwt.sign.audience", format = "aud1, aud2", example = "web-portal, mobile-app",
            desc = "REF283-18.6: the aud (CSV, every recipient of the token) written into every token issued by this service. Default is the value of jwt.issuer. An override of Authenticator.toJwt must keep the aud. "
                    + "It is also the aud that the tokens without iss or with iss equal to jwt.issuer must contain (at least one of them, a token without it is rejected) unless jwt.self.parse.audience is set.")
    protected volatile Set<String> jwtSignAudience;

    // REF284-1
    @Config(key = "jwt.self.parse.audience", format = "aud1, aud2", example = "auth-service",
            desc = "REF284-1: the aud (CSV) that this service accepts: a token without iss or with iss equal to jwt.issuer must contain at least one of them, otherwise it is rejected "
                    + "(the aud of the other issuers is set per channel in jwt.issuers.file). Default is the value of jwt.sign.audience: set it only when this service is addressed by another aud than the one it writes into its tokens, "
                    + "e.g. it issues tokens for other services. A warning is logged at startup if jwt.sign.audience has none of them, because then this service rejects the tokens it issues itself.")
    protected volatile Set<String> jwtSelfParseAudience;
    // REF283-14
    @Config(key = "jwt.groupsClaim", defaultValue = "groups",
            desc = "REF283-14: the JWT claim that carries the groups of the caller: written into the tokens issued by this service, and the default groupsClaim of every issuer channel in jwt.issuers.file. "
                    + "It must not be blank or aud (aud identifies the recipient), otherwise the default groups is used. The aud of another issuer is never used as groups.")
    protected volatile String jwtGroupsClaim = JwtIssuerConfig.DEFAULT_GROUPS_CLAIM;

    // REF283-14, REF284-1
    @Config(key = "jwt.self.parse.copyAudToGroupsClaim", defaultValue = "false",
            desc = "REF283-14: temporary switch for the groups of this service's own tokens. true: fromJwt also reads the groups from aud "
                    + "(tokens issued before REF283-14 have the groups only in aud). New tokens never carry the groups in aud. Set it to true only until those old tokens have expired, false (default): aud is never used as groups.")
    protected volatile boolean jwtCopyAudToGroupsClaim = false;

    // REF284-1
    @Config(key = JwtClaims.CONFIG_KEY, defaultValue = "21600",
            desc = "Maximum lifetime (exp - iat) in minutes of every JWT that is accepted, including tokens of other issuers. A token without exp, or living longer than this, is rejected with an "
                    + "invalid token error. Default 21600 = 15 days. 0 disables the check (not recommended).")
    protected volatile int jwtAcceptedMaxTtlMinutes;

    // REF284-1, REF284-2, REF284-3
    @Config(key = "jwt.all.parse.filter.by", desc = "filter JWT by attribute key name: " +
            // REF283-9
            JwtClaims.ID + ", " + JwtClaims.ISSUER + ", " + JwtClaims.SUBJECT + ", " + JwtClaims.AUDIENCE + ", " + JwtClaims.ISSUED_AT + ", " + JwtClaims.EXPIRATION + ", " + JwtClaims.NOT_BEFORE +
            ", and customized fields (the claims). REF284-2: a parameter of the JOSE header is selected with the prefix header., e.g. header.kid, header.typ, header.alg. "
            + "A token without the attribute, or with an empty list, is filtered as the text null. REF284-3: a list (aud, groups) is checked value by value, in any order: the whitelist needs one whitelisted value, "
            + "the blacklist blocks the token when one value is blacklisted. REF284-1: it applies to every token that is accepted when a request is authenticated (HTTP, gRPC, WebSocket), the own tokens and those of other issuers. "
            + "Blank = no filter (the whitelist and the blacklist are ignored)", example = "jwt.all.parse.filter.by={header.kid, header.typ, header.alg, iss, sub, aud, groups, iat, exp, nbf, customClaim1, customClaim2}")
    protected volatile String jwtFilterKey;
    @Config(key = "jwt.all.parse.filter.Whitelist", desc = "Whitelist in CSV format, a regex must match the whole attribute value (REF283-19.3), a list needs one such value (REF284-3)", format = "fixedvalue1, fixedvalue2, regex1, regex2", example = "abcd.1234.efg, .*1234.*")
    protected volatile Set<String> jwtFilterWhitelist;
    @Config(key = "jwt.all.parse.filter.Blacklist", desc = "Blacklist in CSV format, a regex is found anywhere in the attribute value, one such value in a list blocks the token (REF284-3)", format = "fixedvalue1, fixedvalue2, regex1, regex2", example = "abcd.1234.efg, .*1234.*")
    protected volatile Set<String> jwtFilterBlacklist;

    @Config(key = "OneTimeToken.ttl.seconds", defaultValue = "10", desc = "WebSocket One-Time Token TTL in seconds")
    protected volatile int ottTtlSeconds;

    //3. Role mapping
    @ConfigHeader(title = "3. Role mapping",
            desc = "Map the role (defined as @RolesAllowed({\"AppAdmin\"})) with user group (no matter the group is defined in LDAP or DB)",
            format = "roles.<role name>.groups=csv list of groups\n"
                    + "roles.<role name>.users=csv list of users",
            example = "the following example maps one group(AppAdmin_Group) and two users(johndoe, janejoe) to a role(AppAdmin)\n"
                    + "roles.AppAdmin.groups=AppAdmin_Group\n"
                    + "roles.AppAdmin.users=johndoe, janejoe",
            callbackMethodName4Dump = "generateTemplate_DumpRoleMapping")
    protected Map<String, RoleMapping> roles = new HashMap<>();

    /**
     * called by @ConfigHeader.callbackMethodName4Dump value
     *
     * @param sb
     */
    protected void generateTemplate_DumpRoleMapping(StringBuilder sb, Properties currentValues) {

        for (String role : declareRoles) {
            if (!appendCurrentValue("roles." + role + ".groups", currentValues, sb)) {
                sb.append("roles.").append(role).append(".groups=<LDAP.").append(role).append("GroupName>" + BootConstants.BR);
            }
            if (!appendCurrentValue("roles." + role + ".users", currentValues, sb)) {
                sb.append("#roles.").append(role).append(".users=<LDAP.").append(role).append("UserName>" + BootConstants.BR);
            }
        }
    }

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws IOException, OperatorCreationException, GeneralSecurityException {
        // 0. REF283-V5-04: ldap.PasswordAlgorithm is the password algorithm of LdapAgent.build(), blank = algorithm.PasswordDigest of boot.conf
        boolean inherited = StringUtils.isBlank(passwordAlgorithm);
        String effectivePasswordAlgorithm = inherited ? DEFAULT_LDAP_PASSWORD_ALGORITHM : passwordAlgorithm.trim();
        if (!inherited) {
            passwordAlgorithm = effectivePasswordAlgorithm;
        }
        if (LdapAgent.isLegacyPasswordAlgorithm(effectivePasswordAlgorithm)) {
            warnAfterLoad("SECURITY WARNING: {}={} is a fast or non-standard hash, use PBKDF2-SHA256", inherited ? "algorithm.PasswordDigest" : "ldap.PasswordAlgorithm", effectivePasswordAlgorithm);
        }

        // 0.1 REF283-V5-03: login throttling
        if (loginMaxFailuresPerUser < 0 || loginMaxFailuresPerAddress < 0 || loginThrottleWindowSeconds < 1 || loginThrottleLockSeconds < 1 || loginThrottleLockMaxSeconds < loginThrottleLockSeconds || loginThrottleMaxEntries < 1 || loginFailureMinDurationMs < 0) {
            helper.addError("Invalid login.throttle.* / login.failure.*: the limits and login.failure.minDuration.milliseconds must not be negative, login.throttle.window.seconds, login.throttle.lock.seconds and login.throttle.maxEntries must be positive, "
                    + "login.throttle.lock.max.seconds must not be less than login.throttle.lock.seconds", null);
        } else {
            loginThrottle = new LoginThrottle(loginMaxFailuresPerUser, loginMaxFailuresPerAddress, loginThrottleWindowSeconds * 1000L, loginThrottleLockSeconds * 1000L, loginThrottleLockMaxSeconds * 1000L, loginThrottleMaxEntries);
            if (!loginThrottle.isEnabled()) {
                warnAfterLoad("SECURITY WARNING: login.throttle.maxFailures.perUser and login.throttle.maxFailures.perAddress are 0, the login is open to brute-force attacks");
            }
        }
        // 1. LDAP Client keystore
        if (ldapConnectTimeoutSeconds < 0 || ldapReadTimeoutSeconds < 0 || ldapMaxConcurrent < 0) { // REF284-NM1
            helper.addError("Invalid ldap.connect.timeout.seconds / ldap.read.timeout.seconds / ldap.maxConcurrent: they must not be negative (0 = no limit): "
                    + ldapConnectTimeoutSeconds + ", " + ldapReadTimeoutSeconds + ", " + ldapMaxConcurrent, null);
        } else if (ldapHost != null) {
            if (ldapConnectTimeoutSeconds == 0 || ldapReadTimeoutSeconds == 0) {
                warnAfterLoad("SECURITY WARNING: ldap.connect.timeout.seconds={} and ldap.read.timeout.seconds={}: 0 is no limit, a directory server that does not answer keeps every login that waits for it for ever", ldapConnectTimeoutSeconds, ldapReadTimeoutSeconds);
            }
            if (ldapMaxConcurrent == 0) {
                warnAfterLoad("SECURITY WARNING: ldap.maxConcurrent=0: the number of the LDAP connections is unlimited, a directory server that does not answer keeps one (and its thread) for every login that waits for it");
            }
        }
        if (ldapHost != null) {
            // 1.1 LDAP Client keystore
            boolean isSSLEnabled = !StringUtils.isBlank(ldapTLSProtocol);
            if (isSSLEnabled) {
                //LdapSslConnectionFactory1.init(kmf == null ? null : kmf.getKeyManagers(), tmf == null ? null : tmf.getTrustManagers(), ldapTLSProtocol);
                //ldapSSLConnectionFactoryClassName = LdapSslConnectionFactory1.class.getName();
                String key = "ldap.SSLConnectionFactoryClass";
                SslUtil.logEffectiveGroups("LDAP client", "JDK", ldapTLSGroups);
                try {
                    Class<?> sslFactoryClass = Class.forName(ldapSSLConnectionFactoryClassName);
                    try { // REF283-11: init(kmf, tmf, protocol, cipherSuites, groups), then the older signatures of custom factories
                        Method method = sslFactoryClass.getMethod("init", KeyManagerFactory.class, TrustManagerFactory.class, String.class, String[].class, String[].class);
                        method.invoke(null, kmf, tmf, ldapTLSProtocol, ldapTLSCipherSuites, ldapTLSGroups);
                    } catch (NoSuchMethodException noCipherSuites) {
                        try {
                            Method method = sslFactoryClass.getMethod("init", KeyManagerFactory.class, TrustManagerFactory.class, String.class, String[].class);
                            method.invoke(null, kmf, tmf, ldapTLSProtocol, ldapTLSGroups);
                        } catch (NoSuchMethodException legacy) { // custom factory without ssl.Groups support
                            Method method = sslFactoryClass.getMethod("init", KeyManagerFactory.class, TrustManagerFactory.class, String.class);
                            method.invoke(null, kmf, tmf, ldapTLSProtocol);
                        }
                    }
                } catch (ClassNotFoundException ex) {
                    helper.addError("invalid \"" + key + ", error=" + ex, ex);
                } catch (NoSuchMethodException ex) {
                    helper.addError("invalid \"" + key + "missing method: public static void init(KeyManagerFactory kmf, TrustManagerFactory tmf, String protocol[, String[] cipherSuites], String[] groups), error=" + ex, ex);
                } catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException ex) {
                    helper.addError("invalid \"" + key + "failed to invoke method: public static void init(KeyManagerFactory kmf, TrustManagerFactory tmf, String protocol[, String[] cipherSuites], String[] groups), error=" + ex, ex);
                }
            }
            //1.2 LDAP info
            ldapConfig = LdapAgent.buildCfg(ldapHost, ldapPort, isSSLEnabled, ldapSSLConnectionFactoryClassName, ldapTLSProtocol, bindingUserDN, bindingPassword, ldapConnectTimeoutSeconds, ldapReadTimeoutSeconds);
        }

        // 2. --- JWT ---
        if (privateKeyFile != null) {
            createIfNotExist(JWT_PRIVATE_KEY_FILE, JWT_PRIVATE_KEY_FILE);
        }
        if (publicKeyFile != null) {
            createIfNotExist(JWT_PUBLIC_KEY_FILE, JWT_PUBLIC_KEY_FILE);
        }
        if (jwtIssuersFile == null) {
            createIfNotExist(JWT_ISSUERS_SAMPLE_FILE, JWT_ISSUERS_SAMPLE_FILE);
        }

        if (jwtIssuer == null || jwtIssuer.isBlank()) {
            jwtIssuer = BackOffice.agent.getVersion();
        }

        // REF283-9: JWT: added Nimbus JOSE + JWT support (HMAC/RSA/EC/ML-DSA) via `jwt.impl=nimbus` and `com.nimbusds:nimbus-jose-jwt` on the classpath. The default is still `jjwt`.
        if (jwtAcceptedMaxTtlMinutes < 0) {
            helper.addError(JwtClaims.CONFIG_KEY + " must not be negative: " + jwtAcceptedMaxTtlMinutes, null);
        } else if (jwtAcceptedMaxTtlMinutes == 0) {
            warnAfterLoad("SECURITY WARNING: {}=0 disables the JWT lifetime check, tokens without exp or with a very distant exp are accepted", JwtClaims.CONFIG_KEY); // REF283-17
        }
        JwtAgent agent = JwtAgentFactory.create(jwtImpl)
                .init(symmetricKey, privateKeyFile, privateKeyPwd, publicKeyFile, Duration.ofMinutes(jwtAcceptedMaxTtlMinutes));
        Set<String> signAudience = getJwtSignAudience();
        if (signAudience.isEmpty()) {
            helper.addError("REF283-18.6: jwt.sign.audience or jwt.issuer is required, the tokens issued by this service must carry an aud", null);
        }
        Set<String> selfParseAudience = getJwtSelfParseAudience();
        if (!signAudience.isEmpty() && Collections.disjoint(signAudience, selfParseAudience)) { // REF284-1
            warnAfterLoad("REF284-1: jwt.sign.audience {} has none of the accepted aud {} (jwt.self.parse.audience), this service rejects the tokens that it issues itself", signAudience, selfParseAudience);
        }
        jwtAgent = MultiIssuerJwtAgent.create(agent, jwtIssuer, selfParseAudience, jwtIssuersFile, getJwtGroupsClaim());
        // pre-compile regexes for whitelist and blacklist
        if (jwtFilterWhitelist != null) {
            for (String regex : jwtFilterWhitelist) {
                SecurityUtil.matches("", regex);
            }
        }
        if (jwtFilterBlacklist != null) {
            for (String regex : jwtFilterBlacklist) {
                SecurityUtil.matches("", regex);
            }
        }

        // 3. Cache TTL
        //jwtTTL = TimeUnit.MINUTES.toMillis(jwtTTLMinutes);
        //userTTL = TimeUnit.MINUTES.toMillis(userTTL);
        // 4. Role mapping
        Set<Object> keys = props.keySet();
        Map<String, RoleMapping> rolesTemp = new HashMap<>();
        keys.forEach((key) -> {
            String name = key.toString();
            if (name.startsWith("roles.")) {
                String[] names = name.split("\\.");
                if (names.length != 3) { // REF283-16.12c
                    helper.addError("Invalid role mapping key (expect roles.<role>.<" + java.util.Arrays.toString(RoleMapping.Type.values()) + ">): " + key, null);
                    return;
                }
                String roleName = names[1];
                if (!declareRoles.contains(roleName)) {
                    helper.addError("Undefined role: (\"" + roleName + "\") is not defined in any @Controller @RolesAllowed(" + declareRoles + ") - line: " + key + "=" + props.getProperty(key.toString()), null);
                }
                RoleMapping.Type type;
                try {
                    type = RoleMapping.Type.valueOf(names[2]);
                } catch (IllegalArgumentException ex) {
                    helper.addError("Invalid role mapping type \"" + names[2] + "\" in " + key + ", expect " + java.util.Arrays.toString(RoleMapping.Type.values()), null);
                    return;
                }
                RoleMapping rm = rolesTemp.get(roleName);
                if (rm == null) {
                    rm = new RoleMapping(roleName);
                    rolesTemp.put(roleName, rm);
                }
                rm.add(type, props.getProperty(key.toString()));
            }
        });
        roles = Map.copyOf(rolesTemp);

        String error = helper.getError();
        if (error != null) {
            throw new IllegalArgumentException(error);
        }
    }

    public String getLdapHost() {
        return ldapHost;
    }

    public int getLdapPort() {
        return ldapPort;
    }

    public String getLdapBaseDN() {
        return ldapBaseDN;
    }

    public String getBindingUserDN() {
        return bindingUserDN;
    }

    public String getLdapSchemaTenantGroupOU() {
        return ldapSchemaTenantGroupOU;
    }

    /**
     * REF284-NM1
     */
    public int getLdapConnectTimeoutSeconds() {
        return ldapConnectTimeoutSeconds;
    }

    /**
     * REF284-NM1
     */
    public int getLdapReadTimeoutSeconds() {
        return ldapReadTimeoutSeconds;
    }

    /**
     * REF284-NM1: the most LDAP connections that are open at the same time, 0 = no limit
     */
    public int getLdapMaxConcurrent() {
        return ldapMaxConcurrent;
    }

    public String getPasswordAlgorithm() {
        return passwordAlgorithm;
    }

    /**
     * REF283-V5-03
     */
    public LoginThrottle getLoginThrottle() {
        return loginThrottle;
    }

    /**
     * REF283-V5-03
     */
    public int getLoginFailureMinDurationMs() {
        return loginFailureMinDurationMs;
    }

    public String getLdapSSLConnectionFactoryClassName() {
        return ldapSSLConnectionFactoryClassName;
    }

    public String getLdapTLSProtocol() {
        return ldapTLSProtocol;
    }

    public String[] getLdapTLSGroups() {
        return ldapTLSGroups;
    }

    public String[] getLdapTLSCipherSuites() { // REF283-11
        return ldapTLSCipherSuites;
    }

    public boolean isTypeAD() {
        return typeAD;
    }

    @JsonIgnore
    public Properties getLdapConfig() {
        return ldapConfig;
    }

    public String getJwtIssuer() {
        return jwtIssuer;
    }

    /**
     * REF283-18.6, REF284-1: the aud written into every token issued by this service ({@code BootAuthenticator.toJwt})
     *
     * @return jwt.sign.audience, or jwt.issuer if it is blank, empty if both are blank. Never null, in natural order
     */
    public Set<String> getJwtSignAudience() {
        Set<String> signed = normalizeAudience(jwtSignAudience);
        if (!signed.isEmpty()) {
            return signed;
        }
        return jwtIssuer == null || jwtIssuer.isBlank() ? Set.of() : Set.of(jwtIssuer.trim());
    }

    /**
     * REF284-1: the aud that a token without iss or with iss equal to jwt.issuer must contain at least one of ({@code MultiIssuerJwtAgent.parse}), it is not the aud of the tokens this service issues
     *
     * @return jwt.self.parse.audience, or {@link #getJwtSignAudience()} if it is blank. Never null, in natural order
     */
    public Set<String> getJwtSelfParseAudience() {
        Set<String> accepted = normalizeAudience(jwtSelfParseAudience);
        return accepted.isEmpty() ? getJwtSignAudience() : accepted;
    }

    private static Set<String> normalizeAudience(Set<String> configured) {
        if (configured == null || configured.isEmpty()) {
            return Set.of();
        }
        Set<String> ret = new TreeSet<>();
        for (String aud : configured) {
            if (aud != null && !aud.isBlank()) {
                ret.add(aud.trim());
            }
        }
        return Collections.unmodifiableSet(ret);
    }

    public File getJwtIssuersFile() {
        return jwtIssuersFile;
    }

    public int getJwtAcceptedMaxTtlMinutes() {
        return jwtAcceptedMaxTtlMinutes;
    }

    public String getJwtImpl() {
        return jwtImpl;
    }

    /**
     * REF283-14
     */
    public String getJwtGroupsClaim() {
        String claim = jwtGroupsClaim == null ? "" : jwtGroupsClaim.trim();
        return claim.isEmpty() || JwtClaims.AUDIENCE.equals(claim) ? JwtIssuerConfig.DEFAULT_GROUPS_CLAIM : claim;
    }

    /**
     * REF283-14
     */
    public boolean isJwtCopyAudToGroupsClaim() {
        return jwtCopyAudToGroupsClaim;
    }

    /**
     * @return the agent built from this config, an unconfigured jjwt one until the config is loaded
     */
    @JsonIgnore
    public JwtAgent getJwtAgent() {
        return jwtAgent;
    }

    public int getJwtTTLMinutes() {
        return jwtTTLMinutes;
    }

    public String getJwtFilterKey() {
        return jwtFilterKey;
    }

    public Set<String> getJwtFilterWhitelist() {
        return jwtFilterWhitelist;
    }

    public Set<String> getJwtFilterBlacklist() {
        return jwtFilterBlacklist;
    }

    public int getOttTtlSeconds() {
        return ottTtlSeconds;
    }

    public RoleMapping getRole(String role) {
        return roles.get(role);
    }

    public Map<String, RoleMapping> getRoles() {
        return roles;
    }

    @JsonIgnore
    public String getBindingPassword() {
        return bindingPassword;
    }

    @JsonIgnore
    public KeyManagerFactory getKmf() {
        return kmf;
    }

    @JsonIgnore
    public TrustManagerFactory getTmf() {
        return tmf;
    }

    @JsonIgnore
    public File getPrivateKeyFile() {
        return privateKeyFile;
    }

    @JsonIgnore
    public String getPrivateKeyPwd() {
        return privateKeyPwd;
    }

    @JsonIgnore
    public File getPublicKeyFile() {
        return publicKeyFile;
    }

    @JsonIgnore
    public String getSymmetricKey() {
        return symmetricKey;
    }

    //@Deprecated - should use annotation jakarta.annotation.security.DeclareRoles
//    public Set<String> getRoleNames() {
//        return Set.copyOf(roles.keySet());
//    }
    protected final Set<String> declareRoles = new TreeSet<>();

    public void addDeclareRoles(Set<String> scannedDeclareRoles) {
        this.declareRoles.addAll(Set.copyOf(scannedDeclareRoles));
    }

    public Set<String> getDeclareRoles() {
        return Set.copyOf(declareRoles);
    }

}
