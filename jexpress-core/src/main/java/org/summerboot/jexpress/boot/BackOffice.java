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
package org.summerboot.jexpress.boot;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Level;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.boot.lifecycle.app.ShutdownCoordinator;
import org.summerboot.jexpress.util.concurrent.BoundedVirtualThreadExecutor;
import org.summerboot.jexpress.util.reflect.ReflectionUtil;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class BackOffice extends BootConfig {

    public static void main(String[] args) {
        String t = generateTemplate(BackOffice.class, "\n");
        System.out.println(t);
    }

    protected static final int DEFAULT_SHUTDOWN_TIMEOUT_SECONDS = 30; // REF284-R3M1, it was the one of NioConfig (REF284-M5)

    public static final BackOffice agent = new BackOffice();

    boolean isDebugMode = false;

    protected BackOffice() {
        loadBalancingPingEndpoints = new HashSet<>();
    }

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws Exception {
        if (tpeCore < 1) {
            tpeCore = CPU_CORE + 1;
        }
        if (tpeMax < 1) {
            tpeMax = CPU_CORE + 1;
        }

        if (StringUtils.isBlank(lineSeparator) || lineSeparator.equalsIgnoreCase("system") || lineSeparator.equalsIgnoreCase("default") || lineSeparator.equalsIgnoreCase("SystemDefault")) {
            lineSeparator = System.lineSeparator();
        } else if (lineSeparator.equalsIgnoreCase("Linux") || lineSeparator.equalsIgnoreCase("Unix") || lineSeparator.equalsIgnoreCase("Mac") || lineSeparator.equalsIgnoreCase("LF")) {
            lineSeparator = "\n";
        } else if (lineSeparator.equalsIgnoreCase("Windows") || lineSeparator.equalsIgnoreCase("Win") || lineSeparator.equalsIgnoreCase("CRLF ")) {
            lineSeparator = "\r\n";
        } else if (lineSeparator.equalsIgnoreCase("CR") || lineSeparator.equalsIgnoreCase("ClassicMac")) {
            lineSeparator = "\r";
        } else {
            throw new IllegalArgumentException("efault.lineSeparator=" + lineSeparator + ", available values: system, Linux, Windows");
        }

        // REF284-4: the tasks of the application are not rejected (the waiting list was unbounded, the policy of a full pool DiscardPolicy): VirtualThread = one virtual thread for every task, a Semaphore with the larger of
        // core and max permits (32 by default) limits how many of them run at the same time, the others wait for a permit in their own virtual thread
        // REF284-logging: this runs in the static initializer of SummerSingularity, before the logging is initialized: what is built here must not create a Log4j Logger (use DeferredLog)
        tpe = buildExecutor(tpe, "BackOffice", tpeThreadingMode,
                tpeCore, tpeMax, tpeQueue, tpeKeepAliveSeconds, new ThreadPoolExecutor.DiscardPolicy(),
                tpePrestartAllCoreThreads, tpeAllowCoreThreadTimeOut, false, BoundedVirtualThreadExecutor.Overflow.WAIT);

        // REF284-5: not in shutdown(): BootConfig.load(file, false) calls shutdown() when it is done, and the agent is loaded that way when the application starts (SummerSingularity)
        // REF284-R3M1: the EXECUTORS phase of the shutdown of the process, after the servers drained and the application was told (it was a hook of its own, at the same time as the servers): what is queued (an
        // e-mail) is done, within the time of the phase. The agent, not this instance: the instance that checks a file has the same name, it replaces the registration with the same task
        ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.EXECUTORS, "BackOffice.executor", timeLeftMillis -> {
            ExecutorService executor = agent.tpe;
            if (executor != null) {
                executor.shutdown();
                executor.awaitTermination(timeLeftMillis, TimeUnit.MILLISECONDS);
            }
        });
        if (shutdownDelaySeconds < 0 || shutdownTimeoutSeconds < 0) {
            helper.addError("shutdown.DelaySeconds and shutdown.TimeoutSeconds must not be negative: " + shutdownDelaySeconds + ", " + shutdownTimeoutSeconds, null);
        }
        jboListenerLogLevel = Level.getLevel(jboListenerLogLevelString);
        if (sensitiveHeaders == null || sensitiveHeaders.isEmpty()) { // REF283-18.2
            warnAfterLoad("SECURITY WARNING: logging.http.sensitiveHeaders is empty, the values of the headers (token, cookie, API key) are written to the access log as they are");
        }
        checkLegacyCrypto(helper);
    }

    //private static final org.apache.logging.log4j.Logger LEGACY_LOG = org.apache.logging.log4j.LogManager.getLogger(BackOffice.class);

    /**
     * REF283-6: lists configured legacy/weak algorithms (not a quantum issue, but part of the same crypto hygiene).
     */
    public java.util.List<String> findLegacyCrypto() {
        java.util.List<String> ret = new java.util.ArrayList<>();
        String digest = algorithmMessageDigest == null ? "" : algorithmMessageDigest.toUpperCase();
        if (digest.equals("MD5") || digest.equals("SHA-1") || digest.equals("SHA1")) {
            ret.add("algorithm.Messagedigest=" + algorithmMessageDigest + " (broken hash)");
        }
        String sym = algorithmSymmetricKey == null ? "" : algorithmSymmetricKey.toUpperCase();
        if (sym.equals("DES") || sym.equals("DESEDE") || sym.equals("BLOWFISH") || sym.equals("ARCFOUR") || sym.equals("RC2") || sym.equals("HMACMD5") || sym.equals("HMACSHA1")) {
            ret.add("algorithm.Symmetric=" + algorithmSymmetricKey + " (weak or deprecated)");
        }
        String st = ciphersTransformationSymmetric == null ? "" : ciphersTransformationSymmetric.toUpperCase();
        if (st.contains("/ECB/") || st.contains("/CBC/") || st.startsWith("DES") || st.startsWith("BLOWFISH") || st.startsWith("RC2") || st.startsWith("ARCFOUR")) {
            ret.add("transformation.Symmetric=" + ciphersTransformationSymmetric + " (unauthenticated or weak mode, use AES/GCM/NoPadding)");
        }
        String at = ciphersTransformationAsymmetric == null ? "" : ciphersTransformationAsymmetric.toUpperCase();
        if (at.contains("PKCS1PADDING") || at.contains("SHA-1")) {
            ret.add("transformation.Asymmetric=" + ciphersTransformationAsymmetric + " (PKCS#1 v1.5 or SHA-1 based padding)");
        }
        String sk = algorithmSecretKey == null ? "" : algorithmSecretKey.toUpperCase();
        if (sk.endsWith("HMACSHA1")) {
            ret.add("algorithm.SecretKey=" + algorithmSecretKey + " (SHA-1 based KDF)");
        }
        return ret;
    }

    private void checkLegacyCrypto(ConfigUtil helper) {
        java.util.List<String> legacy = findLegacyCrypto();
        for (String s : legacy) {
            logger.warn("SECURITY WARNING: legacy crypto setting " + s);
        }
        if (rejectLegacyCrypto && !legacy.isEmpty()) {
            helper.addError("algorithm.RejectLegacy=true but legacy crypto is configured: " + legacy, null);
        }
    }

    public static void execute(Runnable task) {
        if (agent.tpe == null || agent.tpe.isShutdown()) {
            throw new IllegalStateException("BackOffice.tpe is down:" + agent.tpe);
        }
        agent.tpe.execute(task);
    }

    protected ExecutorService tpe; // REF284-4: a BoundedVirtualThreadExecutor (VirtualThread), or a ThreadPoolExecutor of platform threads
    private Set<String> loadBalancingPingEndpoints;
    private String version;
    private String versionShort;

    public Set<String> getLoadBalancingPingEndpoints() {
        return loadBalancingPingEndpoints;
    }

    public void addLoadBalancingPingEndpoint(String loadBalancingPingEndpoint) {
        loadBalancingPingEndpoints.add(loadBalancingPingEndpoint);
    }

    public String getVersion() {
        return version;
    }

    void setVersion(String version) {
        this.version = version;
    }

    public String getVersionShort() {
        return versionShort;
    }

    void setVersionShort(String versionShort) {
        this.versionShort = versionShort;
    }

    void setRootPackageNames(Set<String> rootPackageNames) {
        this.rootPackageNames = Set.copyOf(rootPackageNames);
    }

    private static String listBootErrorCode() {
        String ret = "";
        String BR = agent.lineSeparator;
        try {
            Map<String, Integer> results = new HashMap();
            ReflectionUtil.loadFields(BootErrorCode.class, int.class, results, false);
            Map<String, Object> sorted = results
                    .entrySet()
                    .stream()
                    .sorted(Map.Entry.comparingByValue())
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (e1, e2) -> e1, LinkedHashMap::new));
            StringBuilder sb = new StringBuilder().append("## Default Error Codes:").append(BR);
            sorted.forEach((value, key) -> sb.append("## ").append(key).append(": ").append(value).append(BR));
            ret = sb.toString();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
        return ret;
    }

    // 1 Override error code
    @ConfigHeader(title = "1. Override default error codes with application defined ones", desc = "To verify: java -jar <app>.jar -list SystemErrorCode [-dmain <domain>]",
            callbackMethodName4Dump = "generateTemplate_ErrorCodeList")
    @Config(key = "errorcode.base", desc = "Base offset for all error codes above, except OK always = 0", defaultValue = "0")
    private volatile int bootErrorCodeBase = 0;
    @Config(key = "errorcode.override", format = "CSV of <default error code + errorcode.base>:<new error code>", example = "1:1001, 20:1020, 40:1040, 50:1050")
    private volatile Map<Integer, Integer> bootErrorCodeMapping;

    protected void generateTemplate_ErrorCodeList(StringBuilder sb, Properties currentValues) {
        sb.append(listBootErrorCode()).append(lineSeparator);
    }

    public Map<Integer, Integer> getBootErrorCodeMapping() {
        return bootErrorCodeMapping;
    }

    @ConfigHeader(title = "2. Application Packages", desc = "Only for those applications which have more than one root package names",
            format = "CSV of string",
            example = "com.package1, com.package2")
    @Config(key = "rootpackage.names", useInstanceDefaultValue = false)
    private Set<String> rootPackageNames;

    @ConfigHeader(title = "3. Default Settings")
    @Config(key = "log.traceWithSystemOut", defaultValue = "false", desc = "enable trace with system out before logger enabled")
    private boolean traceWithSystemOut = false;

    @Config(key = "type.errorCodeAsInt", defaultValue = "false")
    private boolean errorCodeAsInt = false;

    /**
     * REF283-1: Which constructor Jackson uses when a class has BOTH a default constructor and a public multi-arg constructor
     * (javac {@code -parameters} enabled or maven-compiler-plugin {@code  <arg>-parameters</arg>} enabled).
     * <ul>
     * <li>{@code true}: Jackson 2 behavior, the default constructor + setters is used (field initializers are kept).</li>
     * <li>{@code false}: Jackson 3 default behavior, the multi-arg constructor is picked by parameter names
     * (missing JSON properties become null/0, field initializers are lost).</li>
     * </ul>
     * A constructor annotated with {@code @JsonCreator} is always honored regardless of this setting.
     */
    @Config(key = "jackson.deserialization.preferDefaultConstructor", defaultValue = "true",
            desc = "true: Jackson 2 behavior, a class with a default constructor is deserialized by the default constructor + setters even if it also has a public multi-arg constructor; false: Jackson 3 behavior, the multi-arg constructor is picked by parameter names (requires javac -parameters), missing properties become null/0 and field initializers are lost. Records and classes without a default constructor are not affected")
    private boolean preferDefaultConstructor = true;

    @Config(key = "jwt.Aud.AsCSV", defaultValue = "true", desc = "Parse JWT Audience value as CSV for JWT backward compatibility")
    private boolean jwtAudAsCSV = true;

    @Config(key = "jwt.verify-on-receipt", defaultValue = "true", desc = "Determines whether the server verifies the JWT immediately upon receipt, even if it is not used in subsequent processing. Defaults to true to adhere to fail-fast and defense-in-depth principles, and should only be set to false when running as a mock server.")
    private boolean verifyJwtOnReceipt = true;

    @Config(key = "default.lineSeparator", defaultValue = "LF", desc = "available values: system (based on OS), LF (default), CRLF, CR, Linux (same as LF), Mac (same as LF), Windows (same as CRLF), ClassicMac (same as CR)")
    private String lineSeparator = "\n";

    @Config(key = "default.ConfigChangeMonitor.Throttle.Milliseconds", defaultValue = "100",
            desc = "REF284-NM3: the time in milliseconds that a config file has to be quiet (nobody writes it) before it is reloaded, the command line option -monitorInterval sets it too. "
                    + "A file that is written in several steps (an editor, cp and kubectl cp truncate it and then write it) is reloaded once, with what it has in the end. "
                    + "It was reloaded at once, empty or not complete, and the events that followed were dropped, so the service kept the wrong settings until the next change")
    private long CfgChangeMonitorThrottleMilliseconds = 100;

    @Config(key = "default.web.resource.ttl.sec", defaultValue = "3600")
    private long webResourceCacheTtlSec = 3600;

    // REF283-V5-01
    @Config(key = "default.web.resource.cache.maxEntries", defaultValue = "10000",
            desc = "REF283-V5-01: maximum number of web resource files (found under the docroot) that are cached, when it is full a new file is served without being cached. 0 = unlimited (not recommended)")
    private int webResourceCacheMaxEntries = 10000;

    @Config(key = "reflection.package.level", defaultValue = "2")
    private int reflectionPackageLevel = 2;

    @Config(key = "timeout.alert.milliseconds", defaultValue = "10000")
    private long processTimeoutMilliseconds = 10000;

    @Config(key = "cache.ping.ttl.milliseconds", defaultValue = "1000")
    private long cachePingTtlMilliseconds = 1000;

    @Config(key = "cache.ping.verify.milliseconds", defaultValue = "2500")
    private long cachePingVerifyMilliseconds = 2500;

    private static final String ALERT_MSG_TIMEOUT = "Note: This is a known issue in Linux systems where the/dev/random runs out of \"entropy\" and it causes the system to blockthreads. \n\tTo verify: cat /dev/random or install rng-tools and/or haveged.\n\tOr add a JVM argument to the runner: -Djava.security.egd=file:/dev/./urandom";
    @Config(key = "timeout.alert.message", defaultValue = ALERT_MSG_TIMEOUT)
    private String processTimeoutAlertMessage = ALERT_MSG_TIMEOUT;

    private static final String ALERT_MSG_PORT_IN_USE = "In order to check which application is listening on a port, you can use the following command from the command line:\n"
            + "\n"
            + "For Microsoft Windows:\n"
            + "    netstat -ano | find \"80\" | find \"LISTEN\"\n"
            + "    tasklist /fi \"PID eq <pid>\"\n"
            + "     \n"
            + "For Linux:\n"
            + "    netstat -anpe | grep \"80\" | grep \"LISTEN\" \n";
    @Config(key = "portinuse.alert.message", defaultValue = ALERT_MSG_PORT_IN_USE)
    private String portInUseAlertMessage = ALERT_MSG_PORT_IN_USE;

    @Config(key = "backoffice.executor.mode", defaultValue = "VirtualThread",
            desc = DESC_EXECUTOR_MODE + "\nThe tasks of the application are not rejected: with VirtualThread the others wait for a permit in their own virtual thread (REF284-4)")
    protected volatile ThreadingMode tpeThreadingMode = ThreadingMode.VirtualThread;

    @Config(key = "backoffice.executor.CoreSize", defaultValue = "32",
            desc = "0 = current computer/VM's available processors + 1")
    private int tpeCore = 32;

    @Config(key = "backoffice.executor.MaxSize", defaultValue = "32",
            desc = "0 = current computer/VM's available processors + 1")
    private int tpeMax = 32;

    @Config(key = "backoffice.executor.QueueSize", defaultValue = "" + Integer.MAX_VALUE)
    private int tpeQueue = Integer.MAX_VALUE;

    @Config(key = "backoffice.executor.KeepAliveSeconds", defaultValue = "60", desc = DESC_EXECUTOR_KEEP_ALIVE)
    private int tpeKeepAliveSeconds = 60;

    @Config(key = "backoffice.executor.prestartAllCoreThreads", defaultValue = "false", desc = DESC_EXECUTOR_POOL_ONLY)
    private boolean tpePrestartAllCoreThreads = false;

    @Config(key = "backoffice.executor.allowCoreThreadTimeOut", defaultValue = "false", desc = DESC_EXECUTOR_POOL_ONLY)
    private boolean tpeAllowCoreThreadTimeOut = false;

    @Config(key = "backoffice.IdleMonotor.Config0.Reload.IntervalSec", defaultValue = "30")
    private int idleConfig0ReloadIntervalSec = 30;

    @ConfigHeader(title = "3.1 Graceful shutdown")
    @Config(key = "shutdown.DelaySeconds", defaultValue = "0",
            desc = "REF284-R3M1: when the JVM is asked to stop (SIGTERM, Ctrl+C), the servers (HTTP and gRPC) first answer their ping with 503 (gRPC: UNAVAILABLE) and end the HTTP connections with the answers, the scheduler fires "
                    + "no new job, and the servers keep serving for this time, so that a load balancer takes the instance out (set it to a little more than the health check interval of the load balancer, e.g. 5). "
                    + "Then they stop listening. 0 = at once (default)")
    protected volatile int shutdownDelaySeconds = 0;

    @Config(key = "shutdown.TimeoutSeconds", defaultValue = "" + DEFAULT_SHUTDOWN_TIMEOUT_SECONDS,
            desc = "REF284-R3M1: the most time that the servers wait, after they stopped listening, for the requests and the gRPC calls in progress, and the scheduler for the jobs that run, all of them at the same time. "
                    + "What is not done by then is cut (a gRPC call is cancelled). Then the application is told (AppLifecycleListener.onApplicationStop), the executors, the clients of the other services and what the "
                    + "configurations hold (JPA, Redis ...) are released, and Log4j last: the JVM does not exit before. 0 = no waiting. In Kubernetes keep terminationGracePeriodSeconds above "
                    + "DelaySeconds + TimeoutSeconds + 15")
    protected volatile int shutdownTimeoutSeconds = DEFAULT_SHUTDOWN_TIMEOUT_SECONDS;

    @ConfigHeader(title = "4.1 Default Path/File Naming")
    @Config(key = "naming.file.defaultMasterPasswordFile", defaultValue = "master.password")
    private String defaultMasterPasswordFile = "master.password";

    @Config(key = "naming.folder.domainPrefix", defaultValue = "standalone")
    private String domainFolderPrefix = "standalone";

    @Config(key = "naming.folder.config", defaultValue = "configuration")
    private String configFolderName = "configuration";

    @Config(key = "naming.folder.log", defaultValue = "log")
    private String logFolderName = "log";

    @Config(key = "naming.folder.plugin", defaultValue = "plugin")
    private String pluginFolderName = "plugin";

    @Config(key = "naming.file.AuthConfig", defaultValue = "cfg_auth.properties")
    private String authConfigFileName = "cfg_auth.properties";

    @Config(key = "naming.file.SMTPConfig", defaultValue = "cfg_smtp.properties")
    private String smtpConfigFileName = "cfg_smtp.properties";

    @Config(key = "naming.file.NIOConfig", defaultValue = "cfg_nio.properties")
    private String nioConfigFileName = "cfg_nio.properties";

    @Config(key = "naming.file.gRPCConfig", defaultValue = "cfg_grpc.properties")
    private String grpcConfigFileName = "cfg_grpc.properties";

    @Config(key = "naming.file.pause", defaultValue = "pause")
    private String pauseFileName = "pause";

    @Config(key = "naming.responseHeader.X-Reference", defaultValue = "X-Reference", desc = "Response Header: Server generated transaction id")
    private String responseHeaderRefName = "X-Reference";

    @Config(key = "naming.responseHeader.X-ServerTs", defaultValue = "X-ServerTs", desc = "Response Header: Server response timestamp")
    private String responseHeaderServerTsName = "X-ServerTs";

    @Config(key = "HealthMonitor.PauseLockCode.viaFile", defaultValue = "PauseLockCode.file")
    private String pauseLockCodeViaFile = "PauseLockCode.file";

    @Config(key = "HealthMonitor.PauseLockCode.viaWeb", defaultValue = "PauseLockCode.api")
    private String pauseLockCodeViaApi = "PauseLockCode.api";

    @ConfigHeader(title = "4.2 Default Log4j2.xml Variables Naming")
    @Config(key = "naming.log4j2.xml.var.logId", defaultValue = "logId")
    private String log4j2LogId = "logId";
    @Config(key = "naming.log4j2.xml.var.hitIndex", defaultValue = "hitIndex")
    private String log4j2HitIndex = "hitIndex";

    @Config(key = "naming.log4j2.xml.var.logPath", defaultValue = "logPath")
    private String log4j2LogFilePath = "logPath";

    @Config(key = "naming.log4j2.xml.var.appName", defaultValue = "appName")
    private String log4j2LogFileName = "appName";

    @Config(key = "naming.log4j2.xml.var.serverName", defaultValue = "serverName")
    private String log4j2ServerName = "serverName";

    @Config(key = "naming.log4j2.xml.var.appPackageName", defaultValue = "appPackageName")
    private String log4j2AppPackageName = "appPackageName";

    @Config(key = "naming.log4j2.jboListenerLogLevel", defaultValue = "DEBUG")
    private String jboListenerLogLevelString = Level.DEBUG.toString();
    private Level jboListenerLogLevel = Level.DEBUG;

    @Config(key = "naming.logging.protectedContentReplaceWith", defaultValue = "***")
    private String protectedContentReplaceWith = "***";

    @ConfigHeader(title = "4.3 Default CLI Naming")
    @Config(key = "naming.cli.usage", defaultValue = "?")
    private String cliName_usage = "?";

    @Config(key = "naming.cli.version", defaultValue = "version")
    private String cliName_version = "version";

    @Config(key = "naming.cli.domain", defaultValue = "domain")
    private String cliName_domain = "domain";

    @Config(key = "naming.cli.cfgdir", defaultValue = "cfgdir")
    private String cliName_cfgdir = "cfgdir";

    @Config(key = "naming.cli.monitorInterval", defaultValue = "monitorInterval")
    private String cliName_monitorInterval = "monitorInterval";

    @Config(key = "naming.cli.i18n", defaultValue = "i18n")
    private String cliName_i18n = "i18n";

    @Config(key = "naming.cli.use", defaultValue = "use")
    private String cliName_useAlternative = "use";//To specify which implementation will be used via @Component.checkImplTagUsed

    @Config(key = "naming.cli.cfgdemo", defaultValue = "cfgdemo")
    private String cliName_cfgdemo = "cfgdemo";

    @Config(key = "naming.cli.list", defaultValue = "list")
    private String cliName_list = "list";

    @Config(key = "naming.cli.authfile", defaultValue = "authfile")
    private String cliName_authfile = "authfile";

    @Config(key = "naming.cli.jwt", defaultValue = "jwt")
    private String cliName_jwt = "jwt";

    @Config(key = "naming.cli.encrypt", defaultValue = "encrypt")
    private String cliName_encrypt = "encrypt";

    @Config(key = "naming.cli.decrypt", defaultValue = "decrypt")
    private String cliName_decrypt = "decrypt";

    @Config(key = "naming.cli.format", defaultValue = "format")
    private String cliName_formatCfgFile = "format";

    @Config(key = "naming.cli.psv", defaultValue = "psv")
    private String cliName_psv = "psv";

    @Config(key = "naming.cli.debug", defaultValue = "debug")
    private String cliName_debugMode = "debug";

    @Config(key = "naming.memo.delimiter", defaultValue = ": ", trim = false)
    private String memoDelimiter = ": ";

    @ConfigHeader(title = "5.1 Security Settings: keystore type and provider")
    @Config(key = "keystore.type", defaultValue = "PKCS12",
            desc = "keystore type for SSL/TLS, valid values: PKCS12 (default), PKCS11, JCEKS , JKS, BCFKS")
    private String keystoreType = "PKCS12";
    @Config(key = "keystore.provider",
            desc = "keystore provider for SSL/TLS, valid values: null=JDK default, BC (BouncyCastle), SunJSSE, BCFIPS, etc."
                    + "\nBC will not verify the key password, so it is not recommended for production use."
                    + "\nBCFIPS is a FIPS compliant provider, which is required by some government applications.")
    private String keystoreSecurityProvider = null;

    @ConfigHeader(title = "5.2 Security Settings: message digest")
    @Config(key = "algorithm.MessageDigest", defaultValue = "SHA3-256",
            desc = "SHA3-224, SHA3-256 (default), SHA3-384, SHA3-512, SHA-256, SHA-384, SHA-512, etc. "
                    + "\nMD5 and SHA-1 is a broken or risky cryptographic algorithm, see https://en.wikipedia.org/wiki/SHA-3 (section Comparison of SHA functions)")
    private String algorithmMessageDigest = "SHA3-256";

    @Config(key = "algorithm.PasswordDigest", defaultValue = "PBKDF2-SHA256",
            desc = "Default password digest algorithm: the scheme of the LDAP userPassword that an LdapAgent writes (createUser/changePassword/generateSSHA) when it is not given its own, the directory server must support it. "
                    + "The password algorithm of LdapAgent.build() is ldap.PasswordAlgorithm of the auth cfg file, it comes from here when that is blank."
                    + "\nValid values: PBKDF2-SHA256 (default, OpenLDAP pw-pbkdf2 format), PBKDF2-SHA512, SSHA512, SSHA384, SSHA256 (salted SHA-2, one round). "
                    + "SSHA (SHA-1), SMD5 (MD5) and a digest of the JDK such as SHA3-256 (labelled {SSHA}, which no directory server verifies) are legacy and weak, a WARN is logged. Read once at startup.")
    private String algorithmPasswordDigest = "PBKDF2-SHA256";

    @ConfigHeader(title = "5.3 Security Settings: asymmetric key (public/private key pair)")
    @Config(key = "algorithm.Asymmetric", defaultValue = "ML-KEM-1024",
            // REF283-5, REF283-6
            desc = "Asymmetric key algorithm used to generate keys and encrypt/decrypt by default, valid values: ML-KEM-1024 (default, post-quantum, CNSA 2.0) / ML-KEM-768, ML-DSA (post-quantum JWT signature), RSA (quantum-vulnerable), EC, Ed25519, Ed448. DSA is not supported."
                    + "\n When loading existing key files (JWT private/public key) the algorithm is detected from the key itself, this value is only the fallback."
                    + "\n Set RSA explicitly to keep using existing RSA key pairs for encryption; transformation.Asymmetric only applies to RSA.")
    private String algorithmAsymmetricKey = "ML-KEM-1024";

    @Config(key = "transformation.Asymmetric", defaultValue = "RSA/ECB/OAEPPadding",
            // REF283-5
            desc = "Asymmetric cipher transformation, valid values: RSA/None/OAEPPadding (default, identical to RSA/ECB/OAEPPadding), RSA/ECB/OAEPPadding, RSA/None/OAEPWithSHA-256AndMGF1Padding, RSA/ECB/PKCS1Padding, RSA/ECB/OAEPWithSHA-1AndMGF1Padding, RSA/ECB/OAEPWithSHA-256AndMGF1Padding (RSA transformations only; for ML-KEM the transformation is ignored)"
                    + "\n PKCS1Padding is weak. ECB is weak with symmetric only (AES/ECB/***), but not with asymmetric (RSA/ECB/***)."
                    + "\n STRONGLY RECOMMENDED: Prioritize the short transformation string \"RSA/ECB/OAEPPadding\". The SDK automatically reinforces this mode with the highest security specification (Dual SHA-256) and ensures perfect cross-platform compatibility for decryption in multi-language backends such as Go, Python, and C#."
                    + "\n NOT RECOMMENDED: Avoid using long transformation strings that explicitly contain WITH (e.g., \"RSA/None/OAEPWithSHA-256AndMGF1Padding\"). This triggers Java's legacy underlying behavior, which silently falls back to the outdated SHA-1 for the internal MGF1 hash.")
    private String ciphersTransformationAsymmetric = "RSA/None/OAEPPadding"; // REF274-1

    @ConfigHeader(title = "5.4 Security Settings: symmetric key (no password)")
    @Config(key = "algorithm.Symmetric", defaultValue = "AES",
            desc = "Symmetric key algorithm, valid values: AES (default), DES, DESede, Blowfish, ARCFOUR, ChaCha20, HmacMD5, HmacSHA1, HmacSHA224, HmacSHA256, HmacSHA384, HmacSHA512, HmacSHA512/224, HmacSHA512/256, HmacSHA3-224, HmacSHA3-256, HmacSHA3-384, HmacSHA3-512, RC2, etc.")
    private String algorithmSymmetricKey = "AES";
    @Config(key = "length.SymmetricKey.Bits", defaultValue = "256",
            desc = "key size in bits for symmetric key generation, algorithms may have different key size requirements.")
    private int algorithmSymmetricKeyBits = 256;
    @Config(key = "transformation.Symmetric", defaultValue = "AES/GCM/NoPadding",
            desc = "Symmetric cipher transformation, valid values: AES/GCM/NoPadding (default, for modern applications), AES/CBC/PKCS5Padding (more compatible with older systems), AES/CBC/NoPadding, AES/CTR/NoPadding, AES/CFB/NoPadding, DES/CBC/PKCS5Padding, DESede/CBC/PKCS5Padding, Blowfish/CBC/PKCS5Padding, etc."
                    + "\ndo not use AES/CBC, and AES/GCM/PKCS5Padding is no longer supported in Java17 - https://docs.oracle.com/en/java/javase/17/docs/api/java.base/javax/crypto/Cipher.html")
    private String ciphersTransformationSymmetric = "AES/GCM/NoPadding";

    @Config(key = "length.SymmetricKey.AuthenticationTag.Bits", defaultValue = "128",
            desc = "AuthenticationTag size in bits for symmetric key generation, algorithms may have different AuthenticationTag size requirements.")
    private int symmetricKeyAuthenticationTagBits = 128;
    @Config(key = "length.symmetricKey.InitializationVector.Bytes", defaultValue = "12",
            desc = "IV size in bits for symmetric key generation, algorithms may have different IV size requirements.")
    private int symmetricKeyInitializationVectorBytes = 12;

    @ConfigHeader(title = "5.5 Security Settings: secret key (with password)")
    @Config(key = "algorithm.SecretKey", defaultValue = "PBKDF2WithHmacSHA256",
            desc = "Symmetric key factory generation algorithm, valid values: PBKDF2WithHmacSHA256 (default), PBKDF2WithHmacSHA512, PBKDF2WithHmacSHA1, etc.")
    private String algorithmSecretKey = "PBKDF2WithHmacSHA256";
    @Config(key = "length.algorithm.SecretKey.Bits", defaultValue = "256",
            desc = "key size in bits for symmetric key generation, algorithms may have different key size requirements.")
    private int algorithmSecretKeyBits = 256;
    @Config(key = "length.algorithm.SecretKey.Salt.Bits", defaultValue = "16",
            desc = "salt size in bytes for symmetric key generation, algorithms may have different salt size requirements.")
    private int algorithmSecretKeySaltBytes = 16;
    @Config(key = "count.algorithm.SecretKey.iteration", defaultValue = "600000",
            desc = "for symmetric key generation, algorithms may have different iteration requirements."
                    + "\nDefault 600000 must stay unchanged to decrypt existing ENC(...) values; changing it requires re-encrypting them. OWASP currently recommends 600000 for PBKDF2-HMAC-SHA256.")
    private int algorithmSecretKeyIterationCount = 600_000;

    @Config(key = "algorithm.RejectLegacy", defaultValue = "false",
            desc = "true: refuse to start when a legacy or weak algorithm is configured in section 5 (MD5/SHA-1 digest, DES/3DES/Blowfish/RC4/RC2, ECB/CBC modes, RSA PKCS1Padding or SHA-1 OAEP, PBKDF2WithHmacSHA1). false (default): only log a warning.")
    private boolean rejectLegacyCrypto = false;

    @ConfigHeader(title = "5.6 Security Settings: post-quantum TLS")
    @Config(key = "tls.RequirePostQuantumGroup", defaultValue = "false",
            desc = "true: refuse to start when the post-quantum hybrid group X25519MLKEM768 is not effective in a TLS component that uses the JDK TLS stack "
                    + "(HTTP/gRPC server with ssl.Provider=JDK, HTTP/MQTT/LDAP clients), e.g. on a JDK older than 25.0.5 or when ssl.Groups excludes it. "
                    + "false (default): only log a warning. Not checked for the OPENSSL provider, whose supported groups depend on the native library.")
    private boolean requirePostQuantumGroup = false;

    // REF283-18.2
    @ConfigHeader(title = "5.7 Security Settings: logging and data protection")
    @Config(key = "logging.http.sensitiveHeaders", defaultValue = "Authorization, Proxy-Authorization, Cookie, Set-Cookie, X-API-KEY, X-AuthToken",
            desc = "names of the HTTP request/response headers (case-insensitive) whose values are replaced with naming.logging.protectedContentReplaceWith in the access log, "
                    + "even when verbose request/response header logging is enabled, also for the response headers of the HTTP RPC calls (X-AuthToken carries the JWT of the login response). "
                    + "Empty: no header value is masked and a warning is logged. Not applied in debug mode.")
    private Set<String> sensitiveHeaders = Set.of("Authorization", "Proxy-Authorization", "Cookie", "Set-Cookie", "X-API-KEY", "X-AuthToken");

    // REF283-18.4
    @Config(key = "url.allowEncodedPercentInPath", defaultValue = "false",
            desc = "false (default): a request path that still contains '%' after one URL decoding (double encoding such as %252e, invalid escape, or a literal '%' sent as %25) is rejected with 400, "
                    + "like the StrictHttpFirewall of Spring Security. true: a literal '%' (sent as %25) is accepted in the path; it stays literal, the path is never decoded again.")
    private boolean allowEncodedPercentInPath = false;

    // REF283-V5-D1
    @ConfigHeader(title = "5.8 Security Settings: authorization of @Controller methods")
    @Config(key = "security.defaultDeny", defaultValue = "false",
            desc = "false (default): a @Controller method that has none of @RolesAllowed, @PermitAll, @DenyAll and @Anonymous (on the method or on its class) is public, no token is needed. "
                    + "true: such a method is denied like @DenyAll (401 without a valid token, 403 with one); mark it with @Anonymous (no authentication) or @RolesAllowed / @PermitAll to open it on purpose. "
                    + "The login, logout and one-time token methods of BootController are marked @Anonymous, an application that overrides them has to mark the override too. "
                    + "Read at startup. Either way the methods without any of these annotations are listed in a warning at startup.")
    private boolean securityDefaultDeny = false;

    public int getBootErrorCodeBase() {
        return bootErrorCodeBase;
    }

    public Set<String> getRootPackageNames() {
        return rootPackageNames;
    }

    public boolean isTraceWithSystemOut() {
        return traceWithSystemOut;
    }

    public boolean isErrorCodeAsInt() {
        return errorCodeAsInt;
    }

    public boolean isPreferDefaultConstructor() {
        return preferDefaultConstructor;
    }

    public boolean isJwtAudAsCSV() {
        return jwtAudAsCSV;
    }

    public boolean shouldVerifyJwtOnReceipt() {
        return verifyJwtOnReceipt;
    }

    public String getLineSeparator() {
        return lineSeparator;
    }

    public long getCfgChangeMonitorThrottleMilliseconds() {
        return CfgChangeMonitorThrottleMilliseconds;
    }

    public long getWebResourceCacheTtlSec() {
        return webResourceCacheTtlSec;
    }

    /**
     * REF283-V5-01
     */
    public int getWebResourceCacheMaxEntries() {
        return webResourceCacheMaxEntries;
    }

    public int getReflectionPackageLevel() {
        return reflectionPackageLevel;
    }

    public long getProcessTimeoutMilliseconds() {
        return processTimeoutMilliseconds;
    }

    /**
     * REF284-R3M1: the time that the servers keep serving, answering 503 / UNAVAILABLE to their ping, before they stop listening
     */
    public int getShutdownDelaySeconds() {
        return shutdownDelaySeconds;
    }

    /**
     * REF284-R3M1: the most time that the servers wait for the requests and the calls in progress when the process shuts down, 0 = they do not wait
     */
    public int getShutdownTimeoutSeconds() {
        return shutdownTimeoutSeconds;
    }

    public long getCachePingTtlMilliseconds() {
        return cachePingTtlMilliseconds;
    }

    public long getCachePingVerifyMilliseconds() {
        return cachePingVerifyMilliseconds;
    }

    public String getProcessTimeoutAlertMessage() {
        return processTimeoutAlertMessage;
    }

    public String getPortInUseAlertMessage() {
        return portInUseAlertMessage;
    }

    public int getIdleConfig0ReloadIntervalSec() {
        return idleConfig0ReloadIntervalSec;
    }

    public String getDefaultMasterPasswordFile() {
        return defaultMasterPasswordFile;
    }

    public String getDomainFolderPrefix() {
        return domainFolderPrefix;
    }

    public String getConfigFolderName() {
        return configFolderName;
    }

    public String getLogFolderName() {
        return logFolderName;
    }

    public String getPluginFolderName() {
        return pluginFolderName;
    }

    public String getAuthConfigFileName() {
        return authConfigFileName;
    }

    public String getSmtpConfigFileName() {
        return smtpConfigFileName;
    }

    public String getNioConfigFileName() {
        return nioConfigFileName;
    }

    public String getGrpcConfigFileName() {
        return grpcConfigFileName;
    }

    public String getPauseFileName() {
        return pauseFileName;
    }

    public String getResponseHeaderRefName() {
        return responseHeaderRefName;
    }

    public String getResponseHeaderServerTsName() {
        return responseHeaderServerTsName;
    }

    public String getPauseLockCodeViaFile() {
        return pauseLockCodeViaFile;
    }

    public String getPauseLockCodeViaApi() {
        return pauseLockCodeViaApi;
    }

    public String getLog4J2LogId() {
        return log4j2LogId;
    }

    public String getLog4j2HitIndex() {
        return log4j2HitIndex;
    }

    public String getLog4j2LogFilePath() {
        return log4j2LogFilePath;
    }

    public String getLog4j2LogFileName() {
        return log4j2LogFileName;
    }

    public String getLog4j2ServerName() {
        return log4j2ServerName;
    }

    public String getLog4j2AppPackageName() {
        return log4j2AppPackageName;
    }

    public String getCliName_usage() {
        return cliName_usage;
    }

    public String getCliName_version() {
        return cliName_version;
    }

    public String getCliName_domain() {
        return cliName_domain;
    }

    public String getCliName_cfgdir() {
        return cliName_cfgdir;
    }

    public String getCliName_monitorInterval() {
        return cliName_monitorInterval;
    }

    public String getCliName_i18n() {
        return cliName_i18n;
    }

    public String getCliName_useAlternative() {
        return cliName_useAlternative;
    }

    public String getCliName_cfgdemo() {
        return cliName_cfgdemo;
    }

    public String getCliName_list() {
        return cliName_list;
    }

    public String getCliName_authfile() {
        return cliName_authfile;
    }

    public String getCliName_jwt() {
        return cliName_jwt;
    }

    public String getCliName_encrypt() {
        return cliName_encrypt;
    }

    public String getCliName_decrypt() {
        return cliName_decrypt;
    }

    public String getCliName_formatCfgFile() {
        return cliName_formatCfgFile;
    }

    public String getCliName_psv() {
        return cliName_psv;
    }

    public String getCliName_debugMode() {
        return cliName_debugMode;
    }

    public String getMemoDelimiter() {
        return memoDelimiter;
    }

    public Level getJobListenerLogLevel() {
        return jboListenerLogLevel;
    }

    public String getProtectedContentReplaceWith() {
        return protectedContentReplaceWith;
    }

    public String getKeystoreType() {
        return keystoreType;
    }

    public String getKeystoreSecurityProvider() {
        return keystoreSecurityProvider;
    }

    public String getAlgorithmMessageDigest() {
        return algorithmMessageDigest;
    }

    public String getAlgorithmPasswordDigest() {
        return algorithmPasswordDigest;
    }

    public String getAlgorithmAsymmetricKey() {
        return algorithmAsymmetricKey;
    }

    public String getCiphersTransformationAsymmetric() {
        return ciphersTransformationAsymmetric;
    }

    public String getAlgorithmSymmetricKey() {
        return algorithmSymmetricKey;
    }

    public int getAlgorithmSymmetricKeyBits() {
        return algorithmSymmetricKeyBits;
    }

    public String getCiphersTransformationSymmetric() {
        return ciphersTransformationSymmetric;
    }

    public int getSymmetricKeyAuthenticationTagBits() {
        return symmetricKeyAuthenticationTagBits;
    }

    public int getSymmetricKeyInitializationVectorBytes() {
        return symmetricKeyInitializationVectorBytes;
    }

    public String getAlgorithmSecretKey() {
        return algorithmSecretKey;
    }

    public int getAlgorithmSecretKeyBits() {
        return algorithmSecretKeyBits;
    }

    public int getAlgorithmSecretKeySaltBytes() {
        return algorithmSecretKeySaltBytes;
    }

    public int getAlgorithmSecretKeyIterationCount() {
        return algorithmSecretKeyIterationCount;
    }

    public boolean isRejectLegacyCrypto() {
        return rejectLegacyCrypto;
    }

    public boolean isRequirePostQuantumGroup() {
        return requirePostQuantumGroup;
    }

    public Set<String> getSensitiveHeaders() {
        return sensitiveHeaders == null ? Set.of() : sensitiveHeaders;// an empty logging.http.sensitiveHeaders is loaded as null
    }

    public boolean isAllowEncodedPercentInPath() {
        return allowEncodedPercentInPath;
    }

    public boolean isSecurityDefaultDeny() {
        return securityDefaultDeny;
    }
}
