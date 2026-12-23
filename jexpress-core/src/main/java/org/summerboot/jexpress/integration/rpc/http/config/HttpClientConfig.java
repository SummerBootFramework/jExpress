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
package org.summerboot.jexpress.integration.rpc.http.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.apache.commons.lang3.StringUtils;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.boot.lifecycle.app.ShutdownCoordinator;
import org.summerboot.jexpress.infra.metrics.HttpClientStatusListener;
import org.summerboot.jexpress.security.ssl.SslUtil;
import org.summerboot.jexpress.util.concurrent.BoundedVirtualThreadExecutor;
import org.summerboot.jexpress.util.concurrent.ExecutorStatus;
import org.summerboot.jexpress.util.concurrent.NamedDefaultThreadFactory;
import org.summerboot.jexpress.util.lang.BeanUtil;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.xml.XmlMapper;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
//@ImportResource(SummerApplication.CFG_HTTP)
abstract public class HttpClientConfig extends BootConfig {

    public static void main(String[] args) {
        class a extends HttpClientConfig {
        }
        String t = generateTemplate(a.class);
        System.out.println(t);
    }

    protected static final String FILENAME_TRUSTSTORE_4CLIENT = "truststore_httpclient.p12";
    private static final String PROP_DISABLED_SCHEMES = "jdk.http.auth.tunneling.disabledSchemes";
    private static volatile String appliedDisabledSchemes;

    protected final static String ID = "HttpClient";

    protected enum ProxyAuthenticationType {
        NONE, BASIC, DIGEST, NTLM, KERBEROS
    }

    protected enum ProxyAuthStrategy {
        /**
         * Sets Proxy-Authorization only in the request header
         */
        HEADER,
        /**
         * Sets Authenticator only at the HttpClient level
         */
        AUTHENTICATOR
    }

    protected HttpClientConfig() {
    }

    @Override
    protected void reset() {
        jsonParserTimeZone = TimeZone.getDefault();
        responseCallbackTpeCoreSize = BootConstants.CPU_CORE * 2 + 1;// how many tasks running at the same time
        responseCallbackTpeMaxSize = BootConstants.CPU_CORE * 2 + 1;// how many tasks running at the same time
        proxyAuthStrategy = ProxyAuthStrategy.AUTHENTICATOR;
    }

    @Override
    public void shutdown() {
        shutdownExecutor("tpe", responseCallbackTpe);
        shutdownExecutor("ses", ses);
        for (ExecutorService replaced : List.copyOf(replacedCallbackExecutors)) { // REF284-R3Minor2: the ones that a reload replaced, that a client that it replaced still used
            if (replacedCallbackExecutors.remove(replaced)) {
                shutdownExecutor("tpe replaced by a reload", replaced);
            }
        }
    }

    //3.1 HTTP Client Security
    @ConfigHeader(title = "1. HTTP Client Security")
    @Config(key = ID + ".ssl.protocol", defaultValue = SslUtil.DEFAULT_PROTOCOL, desc = DESC_TLS_PROTOCOL)
    protected volatile String tlsProtocol = SslUtil.DEFAULT_PROTOCOL;

    // REF283-3.P1
    @Config(key = ID + ".ssl.Groups", defaultValue = SslUtil.DEFAULT_TLS_GROUPS, desc = SslUtil.DEFAULT_TLS_GROUPS_DESC)
    protected volatile String[] tlsGroups = SslUtil.DEFAULT_TLS_GROUPS.split(",\\s*");

    // REF283-11
    @Config(key = ID + ".ssl.CipherSuites", desc = SslUtil.CIPHER_SUITES_DESC)
    protected volatile String[] tlsCipherSuites;

    protected static final String KEY_kmf_key = ID + ".ssl.KeyStore";
    protected static final String KEY_kmf_StorePwdKey = ID + ".ssl.KeyStorePwd";
    protected static final String KEY_kmf_AliasKey = ID + ".ssl.KeyAlias";
    protected static final String KEY_kmf_AliasPwdKey = ID + ".ssl.KeyPwd";

    @JsonIgnore
    @Config(key = KEY_kmf_key, StorePwdKey = KEY_kmf_StorePwdKey, AliasKey = KEY_kmf_AliasKey, AliasPwdKey = KEY_kmf_AliasPwdKey,
            desc = DESC_KMF_CLIENT,
            callbackMethodName4Dump = "generateTemplate_keystore")
    protected volatile KeyManagerFactory kmf;

    protected void generateTemplate_keystore(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_kmf_key, currentValues, FILENAME_KEYSTORE, sb);
        appendCurrentValue(KEY_kmf_StorePwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        appendCurrentValue(KEY_kmf_AliasKey, currentValues, "server3_2048.jexpress.org", sb);
        appendCurrentValue(KEY_kmf_AliasPwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        generateTemplate = true;
    }

    protected static final String KEY_tmf_key = ID + ".ssl.TrustStore";
    protected static final String KEY_tmf_StorePwdKey = ID + ".ssl.TrustStorePwd";
    @Config(key = KEY_tmf_key, StorePwdKey = KEY_tmf_StorePwdKey, callbackMethodName4Dump = "generateTemplate_truststore",
            desc = DESC_TMF_CLIENT)
    @JsonIgnore
    protected volatile TrustManagerFactory tmf;

    protected void generateTemplate_truststore(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_tmf_key, currentValues, FILENAME_TRUSTSTORE_4CLIENT, sb);
        appendCurrentValue(KEY_tmf_StorePwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        generateTemplate = true;
    }

    @Config(key = ID + ".ssl.HostnameVerification", defaultValue = "true")
    protected volatile Boolean hostnameVerification = true;

    @Config(key = ID + ".proxy.host", desc = "The proxy host, if not set, no proxy will be used.")
    protected volatile String proxyHost;

    @Config(key = ID + ".proxy.port", defaultValue = "8080")
    protected volatile int proxyPort = 8080;

    @Config(key = ID + ".proxy.userName")
    protected volatile String proxyUserName;

    @JsonIgnore
    @Config(key = ID + ".proxy.userPwd", validate = Config.Validate.Encrypted)
    protected volatile String proxyUserPwd;

    @Config(key = "jdk.http.auth.tunneling.disabledSchemes", trim = false, defaultValue = "", desc = "The authentication schemes to disable when tunneling HTTPS through an authenticating proxy (JDK property jdk.http.auth.tunneling.disabledSchemes)." +
            "\nDefault is empty, which enables Basic authentication with the proxy." +
            "\nThe JDK itself disables Basic by default since java 8u111; set this property to Basic to restore that behavior (the proxy will then return 407 for Basic credentials)." +
            "\nValid values: Basic, Digest, NTLM, Kerberos (comma separated).")
    protected volatile String proxyAuthTunnelingDisabledSchemes = "";// REF283-2： was "Basic" since 2.7.4, now restored to empty (Basic enabled) to fix regression REF283-2

    @Config(key = ID + ".proxy.authStrategy", defaultValue = "AUTHENTICATOR",
            desc = "valid values: AUTHENTICATOR (default, sets Authenticator only at the HttpClient level), HEADER (deprecated, REF283-16.3: behaves as AUTHENTICATOR, a default Proxy-Authorization header would leak the credentials to the origin server)")
    protected volatile ProxyAuthStrategy proxyAuthStrategy = ProxyAuthStrategy.AUTHENTICATOR;

    @JsonIgnore
    protected volatile String proxyAuthorizationBasicValue;

    //    @Config(key = "http.proxy.useAuthenticator")
//    protected volatile boolean useAuthenticator = false;
    @Config(key = ID + ".redirectOption", defaultValue = "NEVER")
    protected volatile HttpClient.Redirect redirectOption = HttpClient.Redirect.NEVER;

    @Config(key = ID + ".deserialization.CaseInsensitive", defaultValue = "false")
    protected volatile boolean deserializationCaseInsensitive = false;
    @Config(key = ID + ".deserialization.failOnUnknownProperties", defaultValue = "true")
    protected volatile boolean deserializationFailOnUnknownProperties = true;
    @Config(key = ID + ".deserialization.TimeZone", desc = "The ID for a TimeZone, either an abbreviation such as \"UTC\", a full name such as \"America/Toronto\", or a custom ID such as \"GMT-8:00\", or \"system\" as system default timezone.", defaultValue = "system")
    protected TimeZone jsonParserTimeZone = TimeZone.getDefault();

    @JsonIgnore
    protected volatile JsonMapper jsonMapper = BeanUtil.JSONMapper;

    @JsonIgnore
    protected volatile XmlMapper xmlMapper = BeanUtil.XMLMapper;

    //3.2 HTTP Client Performance
    @ConfigHeader(title = "2. HTTP Client Performance")
    @Config(key = "networkaddress.cache.ttl", desc = "The time-to-live for DNS cache entries, default is 30 seconds, min is -1. The JDK reads it once: a change needs a restart")
    protected volatile Integer dnsCacheTtlSeconds = null;
    @Config(key = "networkaddress.cache.negative.ttl", desc = "The time-to-live for negative DNS cache entries, default is 10 seconds, min is -1. The JDK reads it once: a change needs a restart")
    protected volatile Integer dnsCacheNegativeTtlSeconds = null;
    @Config(key = "jdk.httpclient.keepalive.timeout", desc = "Control the lifetime of idle connections in the HTTP/1.1 connection pool, default 30 seconds since JDK 20+. The JDK reads it once: a change needs a restart")
    protected volatile Long keepAliveTimeoutSeconds = null;
    @Config(key = "jdk.httpclient.keepalive.timeout.h2", desc = "Control the lifetime of idle connections in the HTTP/2 connection pool, default 30 seconds since JDK 20+. The JDK reads it once: a change needs a restart")
    protected volatile Long keepAliveH2TimeoutSeconds = null;

    @Config(key = ID + ".connection.timeout.ms", defaultValue = "3000", desc = "The maximum time to wait for only the connection to be established, should be less than http.timeout.ms")
    protected volatile long httpConnectionTimeoutMs = 3000;

    @Config(key = ID + ".request.timeout.ms", defaultValue = "5000", desc = "The maximum time to wait from the beginning of the connection establishment until the server sends data back, this is the end-to-end timeout.")
    protected volatile long httpRequestTimeoutMs = 5000;

    @Config(key = ID + ".request.limiter.max.concurrent", desc = "The maximum number of concurrent requests, no limit by default. Blank or 0 or Integer.MAX_VALUE means no limit. If the number of concurrent requests exceeds this limit, the request will be hold to wait for next available slot. This is to prevent the server from being overwhelmed by too many requests.")
    protected volatile Integer maxAllowedConcurrentRequests = null;
    @JsonIgnore
    protected volatile Semaphore concurrentRequestLimiter;

    @Config(key = ID + ".request.limiter.queuing.timeout.ms", defaultValue = "3000", desc = "The maximum time to wait for a concurrent request slot, default is 3000 ms, no timeout if the value is 0 or blank or Long.MAX_VALUE. If the request cannot get a slot within this time, it will be rejected with an error.")
    protected volatile Long concurrentRequestQueuingTimeoutMs = 3000L;

    @Config(key = ID + ".request.idleEventMonitor.thresholdSeconds", defaultValue = "60", desc = "Idle timeout threshold in seconds before triggering an idle event (HttpRpcClient.onIdle(IdleEventMonitor idleEventMonitor)) when no outgoing HTTP requests are sent.")
    protected volatile int idleThresholdSeconds = 60;
    @Config(key = ID + ".request.idleEventMonitor.name", defaultValue = "HttpClient")
    protected volatile String idleEventMonitorName = "HttpClient";

    @Config(key = ID + ".responseCallback.executor.enabled", defaultValue = "false", desc = "enable/disable the responseCallback.executor, default is false for quick and small response body, enable it when response is slow and large, and the responseCallback is CPU bound")
    protected volatile boolean isResponseCallbackTpeEnabled = false;
    @Config(key = ID + ".responseCallback.executor.mode", defaultValue = "VirtualThread",
            desc = DESC_EXECUTOR_MODE + "\nThe callbacks are not rejected: with VirtualThread the others wait for a permit in their own virtual thread (REF284-4)")
    protected volatile ThreadingMode responseCallbackTpeThreadingMode = ThreadingMode.VirtualThread;

    @Config(key = ID + ".responseCallback.executor.CoreSize", defaultValue = "" + Integer.MAX_VALUE,
            desc = "CoreSize 0 = Integer.MAX_VALUE")
    protected volatile int responseCallbackTpeCoreSize = Integer.MAX_VALUE;// how many tasks running at the same time

    @Config(key = ID + ".responseCallback.executor.MaxSize", defaultValue = "" + Integer.MAX_VALUE,
            desc = "MaxSize 0 = Integer.MAX_VALUE")
    protected volatile int responseCallbackTpeMaxSize = Integer.MAX_VALUE;// how many tasks running at the same time

    @Config(key = ID + ".responseCallback.executor.QueueSize", defaultValue = "" + Integer.MAX_VALUE,
            desc = "The waiting list size when the pool is full")
    protected volatile int responseCallbackTpeQueueSize = Integer.MAX_VALUE;// waiting list size when the pool is full

    @Config(key = ID + ".responseCallback.executor.KeepAliveSeconds", defaultValue = "60", desc = DESC_EXECUTOR_KEEP_ALIVE)
    protected volatile int responseCallbackTpeKeepAliveSeconds = 60;

    @Config(key = ID + ".responseCallback.executor.prestartAllCoreThreads", defaultValue = "false", desc = DESC_EXECUTOR_POOL_ONLY)
    protected boolean responseCallbackTpePrestartAllCoreThreads = false;

    @Config(key = ID + ".responseCallback.executor.allowCoreThreadTimeOut", defaultValue = "false", desc = DESC_EXECUTOR_POOL_ONLY)
    protected boolean responseCallbackTpeAllowCoreThreadTimeOut = false;

    protected ExecutorService responseCallbackTpe; // REF284-4: a BoundedVirtualThreadExecutor (VirtualThread), or a ThreadPoolExecutor of platform threads
    @JsonIgnore
    protected ScheduledExecutorService ses;

    protected static final String HEADER_CLIENT_REQUEST = ID + ".DefaultRequestHeaders.";
    //3.3 HTTP Client Default Headers
    @ConfigHeader(title = "3. HTTP Client Default Headers",
            desc = "put generic HTTP Client request headers here",
            format = HEADER_CLIENT_REQUEST + "<request_header_name>=<request_header_value>",
            example = HEADER_CLIENT_REQUEST + "Accept=application/json\n"
                    + HEADER_CLIENT_REQUEST + "Content-Type=application/json;charset=UTF-8\n"
                    + HEADER_CLIENT_REQUEST + "Accept-Language=en-ca",
            callbackMethodName4Dump = "generateTemplate_RequestHeaders")
    protected final Map<String, String> httpClientDefaultRequestHeaders = new HashMap<>();

    protected void generateTemplate_RequestHeaders(StringBuilder sb, Properties currentValues) {
        if (!appendCurrentValue(HEADER_CLIENT_REQUEST, currentValues, sb)) {
            sb//.append("#").append(HEADER_CLIENT_REQUEST).append("request_header_name=request_header_value" + BootConstants.BR)
                    .append(HEADER_CLIENT_REQUEST).append("Accept=application/json" + BootConstants.BR)
                    .append(HEADER_CLIENT_REQUEST).append("Content-Type=application/json;charset=UTF-8" + BootConstants.BR);
        }
    }

    @JsonIgnore
    protected volatile HttpClient httpClient;

    @JsonIgnore
    protected volatile HttpClient.Builder httpClientBuilder;

    /**
     * REF284-R3Minor2: the clients that a reload (or {@link #updateBuilder}) replaced, they finish the requests that they were given, see {@link #retire(HttpClient)}
     */
    @JsonIgnore
    protected final Set<HttpClient> retiredHttpClients = ConcurrentHashMap.newKeySet();

    /**
     * REF284-R3Minor2: the executors of the callbacks that a reload replaced: one is shut down when no client uses it any more (the JDK aborts a client whose executor rejects a task: its requests fail)
     */
    @JsonIgnore
    protected final Set<ExecutorService> replacedCallbackExecutors = ConcurrentHashMap.newKeySet();

    /**
     * REF284-R3Minor2: how often a client that a reload replaced is looked at, until its minimum time is over
     */
    protected static final long RETIRE_POLL_MILLIS = 200;

    /**
     * REF284-R3Minor2: the properties of the JVM that the first load set ({@code networkaddress.cache.ttl} ...), "" when the file did not have it
     */
    @JsonIgnore
    protected final Map<String, String> appliedJvmProperties = new ConcurrentHashMap<>();

    /**
     * REF284-R3Minor2: sets a property of the JVM at the first load; at a reload, a value that is not the one of the first load is logged (a restart is needed), the property is not set again
     *
     * @param security a property of {@link java.security.Security}, else a system property
     */
    private void applyJvmProperty(boolean security, String name, Number value) {
        final String text = value == null ? "" : value.toString();
        final String applied = appliedJvmProperties.putIfAbsent(name, text);
        if (applied == null) {
            if (!text.isEmpty()) {
                if (security) {
                    java.security.Security.setProperty(name, text);
                } else {
                    System.setProperty(name, text);
                }
            }
        } else if (!applied.equals(text)) {
            warnAfterLoad("{}={}: the JDK reads it once, {} is in use until a restart", name, text.isEmpty() ? "(removed)" : text, applied.isEmpty() ? "the value of the JDK" : applied);
        }
    }

    protected HttpClientStatusListener listener = null;

    public void setStatusListener(HttpClientStatusListener l) {
        listener = l;
    }

    @Override
    protected void preLoad(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) {
        createIfNotExist(FILENAME_KEYSTORE, FILENAME_KEYSTORE);
        createIfNotExist(FILENAME_SRC_TRUSTSTORE, FILENAME_TRUSTSTORE_4CLIENT);
    }

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws Exception {
        // 1. Default HTTP Headers: NIO and HttpClient in same loop
        Set<String> _keys = props.keySet().stream().map(o -> o.toString()).collect(Collectors.toSet());
        List<String> keys = new ArrayList<>(_keys);
        Collections.sort(keys);
//        final List<String> defaultHttpRequestHeaders = new ArrayList();
//        if (serverDefaultResponseHeaders != null) {
//            serverDefaultResponseHeaders.clear();
//        }

        httpClientDefaultRequestHeaders.clear();
        keys.forEach((name) -> {
            if (name.startsWith(HEADER_CLIENT_REQUEST)) {
                String[] names = name.split("\\.");
                String headerName = names[2];
                String headerValue = props.getProperty(name);
                httpClientDefaultRequestHeaders.put(headerName, headerValue);
            }
        });

        if (maxAllowedConcurrentRequests != null && maxAllowedConcurrentRequests > 0 && maxAllowedConcurrentRequests < Integer.MAX_VALUE) {
            concurrentRequestLimiter = new Semaphore(maxAllowedConcurrentRequests);
        } else {
            concurrentRequestLimiter = null;
        }

        if (concurrentRequestQueuingTimeoutMs != null && concurrentRequestQueuingTimeoutMs > 0 && concurrentRequestQueuingTimeoutMs < Long.MAX_VALUE) {
            // do nothing, use the value
        } else {
            concurrentRequestQueuingTimeoutMs = null;
        }

        // REF284-R3Minor2: checked here, set after the check of the whole file on the instance in use only (applyJvmProperty): a file that failed its check, and the check of a reload on a temporary instance,
        // changed them
        if (dnsCacheTtlSeconds != null && dnsCacheTtlSeconds < -1) {
            helper.addError("Invalid networkaddress.cache.ttl configured: " + dnsCacheTtlSeconds + " (must be >= -1)", null);
        }
        if (dnsCacheNegativeTtlSeconds != null && dnsCacheNegativeTtlSeconds < -1) {
            helper.addError("Invalid networkaddress.cache.negative.ttl configured: " + dnsCacheNegativeTtlSeconds + " (must be >= -1)", null);
        }
        if (keepAliveTimeoutSeconds != null && keepAliveTimeoutSeconds < 0) {
            helper.addError("Invalid jdk.httpclient.keepalive.timeout configured: " + keepAliveTimeoutSeconds + " (must be >= 0)", null);
        }
        if (keepAliveH2TimeoutSeconds != null && keepAliveH2TimeoutSeconds < 0) {
            helper.addError("Invalid jdk.httpclient.keepalive.timeout.h2 configured: " + keepAliveH2TimeoutSeconds + " (must be >= 0)", null);
        }

        jsonMapper = BeanUtil.buildJsonMapper(jsonParserTimeZone, deserializationFailOnUnknownProperties, deserializationCaseInsensitive, false, true, true).build();
        xmlMapper = BeanUtil.buildXmlMapper(jsonParserTimeZone, deserializationFailOnUnknownProperties, deserializationCaseInsensitive, false, true, true).build();

        SSLContext sslContext;
        if (StringUtils.isBlank(tlsProtocol)) {
            sslContext = null;
        } else {
            SslUtil.applyHostnameVerification(hostnameVerification); // REF283-13
            KeyManager[] keyManagers = kmf == null ? null : kmf.getKeyManagers();
            final TrustManager[] trustManagers = tmf == null ? null : tmf.getTrustManagers();
            sslContext = SslUtil.buildSSLContext(keyManagers, trustManagers, tlsProtocol);

            // REF283-8: HttpClient ignores SSLParameters.namedGroups, apply ssl.Groups on the SSLContext instead
            // REF283-16.6: also without keystore/truststore (JDK default trust store), otherwise the hardened settings would silently not apply
            if (sslContext == null) {
                sslContext = SSLContext.getInstance(tlsProtocol);
                sslContext.init(null, trustManagers, null); // REF283-10: JDK default CSPRNG, getInstanceStrong() may block
            }
        }

        String error = helper.getError();
        if (error != null) {
            throw new IllegalArgumentException(error);
        }

        // 3.6 build HTTP Client
        if (!isReal) {
            return;
        }
        // REF284-R3Minor2: the JDK reads them once (the cache of the DNS when it is first used, the HTTP client when the first one is built): the first load sets them, a reload that changes one says that a restart
        // is needed. A reload set them again, and nothing changed
        applyJvmProperty(true, "networkaddress.cache.ttl", dnsCacheTtlSeconds);
        applyJvmProperty(true, "networkaddress.cache.negative.ttl", dnsCacheNegativeTtlSeconds);
        applyJvmProperty(false, "jdk.httpclient.keepalive.timeout", keepAliveTimeoutSeconds);
        applyJvmProperty(false, "jdk.httpclient.keepalive.timeout.h2", keepAliveH2TimeoutSeconds);

        ExecutorService old = responseCallbackTpe;
        if (isResponseCallbackTpeEnabled) {
            // REF284-4: the callbacks of the HTTP client are not rejected (its own threads hand them over and must not wait): VirtualThread = one virtual thread for every callback, a Semaphore with the larger of
            // CoreSize and MaxSize permits limits how many of them run at the same time, the others wait for a permit in their own virtual thread
            // REF284-R3Minor2: an executor that this replaces (the mode changed) is not shut down here (false), the client that uses it may have requests in progress, see retire(HttpClient)
            responseCallbackTpe = buildExecutor(old, "HttpClient", responseCallbackTpeThreadingMode,
                    responseCallbackTpeCoreSize, responseCallbackTpeMaxSize, responseCallbackTpeQueueSize, responseCallbackTpeKeepAliveSeconds, null,
                    responseCallbackTpePrestartAllCoreThreads, responseCallbackTpeAllowCoreThreadTimeOut, false, BoundedVirtualThreadExecutor.Overflow.WAIT, false);
        } else {
            responseCallbackTpe = null;
        }
        if (old != null && old != responseCallbackTpe) {
            // REF284-R3Minor2: shut down after the last client that uses it. It was shut down at once (a new mode, the callbacks turned off): the JDK aborted the client, its requests in progress failed
            replacedCallbackExecutors.add(old);
        }
        // 1. save
        ScheduledExecutorService sesold = ses;

        if (proxyAuthTunnelingDisabledSchemes == null) {
            proxyAuthTunnelingDisabledSchemes = "";
        }
        // REF283-16.3: an operator-set -Djdk.http.auth.tunneling.disabledSchemes wins; only a value applied by this class is replaced on reload
        // REF283-16.6: must run before the first use of HttpClient.Builder (e.g. sslParameters()): the JDK reads this property only once, in the static init of its HttpClient Utils class
        String currentSchemes = System.getProperty(PROP_DISABLED_SCHEMES);
        if (currentSchemes == null || currentSchemes.equals(appliedDisabledSchemes)) {
            System.setProperty(PROP_DISABLED_SCHEMES, proxyAuthTunnelingDisabledSchemes);
            appliedDisabledSchemes = proxyAuthTunnelingDisabledSchemes;
        } else {
            warnAfterLoad("{} is set by the operator to '{}', the configured '{}' is ignored", PROP_DISABLED_SCHEMES, currentSchemes, proxyAuthTunnelingDisabledSchemes); // REF283-17
        }

        if (isResponseCallbackTpeEnabled) {
            httpClientBuilder = HttpClient.newBuilder()
                    .executor(responseCallbackTpe)
                    .version(HttpClient.Version.HTTP_2)
                    .followRedirects(redirectOption)
                    .connectTimeout(Duration.ofMillis(httpConnectionTimeoutMs));
        } else {
            httpClientBuilder = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_2)
                    .followRedirects(redirectOption)
                    .connectTimeout(Duration.ofMillis(httpConnectionTimeoutMs));
        }
        if (sslContext != null) {
           /* REF283-8
           httpClientBuilder.sslContext(sslContext);
           // REF283-3.P1
           SSLParameters namedGroupsParameters = SslUtil.buildNamedGroupsParameters(tlsGroups);
           if (namedGroupsParameters != null) {
               httpClientBuilder.sslParameters(namedGroupsParameters);
           }
           */
           /*
           REF283-8： 发现上面的 bug：HttpClientConfig 的 ssl.Groups 一直没有生效。
           • JDK 的 HttpClient 在复制 SSLParameters 时只复制固定字段，namedGroups 被丢掉。JDK 25.0.5 的 Utils.copySSLParameters 源码确认了这点。
           • 第一次的修法（在 SSLContext 创建引擎时设置 groups）仍然不行，因为 HttpClient 之后会用不带 groups 的参数覆盖引擎，把 groups 重置为默认。
           • 最终修法：新增 NamedGroupsSSLEngine，覆盖后仍保留配置的 groups。SslUtil.withNamedGroups(ctx, groups) 用它包装 SSLContext，HttpClientConfig 已改用。
           • Mqtt 和 LDAP 走的是 socket 路径，不受这个 bug 影响。
           */

            SslUtil.logEffectiveGroups("HTTP client", "JDK", tlsGroups); // REF283-6
            // REF283-8: HttpClient ignores SSLParameters.namedGroups, apply ssl.Groups on the SSLContext instead
            // REF283-11: HttpClient copies SSLParameters.cipherSuites (unlike namedGroups), keep only the suites this JDK supports
            String[] cipherSuites = SslUtil.supportedCipherSuites(tlsCipherSuites, sslContext.getSupportedSSLParameters().getCipherSuites());
            javax.net.ssl.SSLParameters tlsParameters = new javax.net.ssl.SSLParameters();
            if (cipherSuites != null) {
                tlsParameters.setCipherSuites(cipherSuites);
            }
            if (tlsProtocol.startsWith("TLSv")) {
                tlsParameters.setProtocols(new String[]{tlsProtocol}); // REF283-16.6: "TLSv1.3" alone would still enable TLSv1.2 in the JDK
            }
            if (cipherSuites != null || tlsParameters.getProtocols() != null) {
                httpClientBuilder.sslParameters(tlsParameters);
            }
            httpClientBuilder.sslContext(SslUtil.withNamedGroups(sslContext, tlsGroups));
        }

        if (StringUtils.isNotBlank(proxyHost)) {
            //1. By default, basic authentication with the proxy is disabled when tunneling through an authenticating proxy since java 8u111.
            httpClientBuilder.proxy(ProxySelector.of(new InetSocketAddress(proxyHost, proxyPort)));
            if (proxyUserName == null) {
                proxyUserName = "";
            }
            if (proxyUserPwd == null) {
                proxyUserPwd = "";
            }
            if (StringUtils.isNotBlank(proxyUserName)) {
                if (proxyAuthStrategy == ProxyAuthStrategy.HEADER) {
                    // REF283-16.3: a default Proxy-Authorization header is also sent to the origin server through a CONNECT tunnel, so it is never used
                    warnAfterLoad("{}.proxy.authStrategy=HEADER is not supported anymore (it leaked the proxy credentials to the origin server), the Authenticator is used", ID); // REF283-17
                }
                proxyAuthorizationBasicValue = null;
                final char[] proxyUserPwdChars = proxyUserPwd.toCharArray();
                final String userName = proxyUserName;
                httpClientBuilder.authenticator(new Authenticator() {
                    @Override
                    protected PasswordAuthentication getPasswordAuthentication() {
                        if (getRequestorType() == Authenticator.RequestorType.PROXY) {
                            return new PasswordAuthentication(userName, proxyUserPwdChars);
                        }
                        return null; // never answer the challenge of an origin server with the proxy credentials
                    }
                });
            }
        } else {
            httpClientBuilder.proxy(ProxySelector.of((InetSocketAddress) Proxy.NO_PROXY.address()));
        }
        HttpClient built = httpClientBuilder.build();
        // REF284-R3Minor2: the client that this replaces is closed when its requests are done. It was never closed (old above is the executor of the callbacks): its thread and its connections stayed until a GC,
        // System.gc() was called for it at every load. Retired before it is replaced: the executor that it uses is never seen unused
        retire(httpClient);
        httpClient = built;
        // 3. register new
        if (isResponseCallbackTpeEnabled) {
            ses = Executors.newSingleThreadScheduledExecutor(NamedDefaultThreadFactory.buildDaemon("HttpClient.QPS_SERVICE")); // REF284-4: the timer of the report is a platform thread of the daemon kind
            ses.scheduleAtFixedRate(() -> {
                ExecutorStatus status = ExecutorStatus.of(responseCallbackTpe); // REF284-4: a thread pool, or a virtual thread executor
                long queue = status.queue();
                long active = status.active();
                if (active > 0 || queue > 0) {
                    long task = status.task();
                    long completed = status.completed();
                    long pool = status.pool();
                    long core = status.core();
                    long max = status.max();
                    long largest = status.largest();
                    if (listener != null) {
                        listener.onHTTPClientAccessReportUpdate(task, completed, queue, active, pool, core, max, largest);
                    }
                    logger.info(() -> "HTTPClient.responseCallbackTpe task=" + task + ", completed=" + completed + ", queue=" + queue + ", active=" + active + ", pool=" + pool + ", core=" + core + ", max=" + max + ", largest=" + largest);
                }
            }, 0, 1, TimeUnit.SECONDS);
        }

        // 4. shutdown old
        if (sesold != null) {
            sesold.shutdown();
        }
        shutdownUnusedCallbackExecutors(); // REF284-R3Minor2: one that no client uses (the replaced client was given another one by updateBuilder)

        // REF283-7, REF284-R3M1: the CLIENTS phase of the shutdown of the process, after the servers drained (it was a hook for every load, that ran while they drained: the calls of their requests were aborted).
        // The name is the one of this config: a reload replaces the registration, the client of the time of the shutdown is closed. REF284-R3Minor2: and the clients that a reload replaced
        ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.CLIENTS, "HttpClient " + getClass().getName(), timeLeftMillis -> closeClients());
    }

    /**
     * REF284-R3Minor2: the CLIENTS phase of the shutdown of the process: the client, and the clients that a reload replaced (they do not wait for their requests any more), at once
     */
    protected void closeClients() {
        for (HttpClient retired : List.copyOf(retiredHttpClients)) {
            if (retiredHttpClients.remove(retired)) {
                retired.shutdownNow();
            }
        }
        HttpClient client = getHttpClient();
        if (client != null) {
            client.shutdownNow();
        }
    }

    /**
     * REF284-R3Minor2: closes a client that a reload (or {@link #updateBuilder}) replaced, when the requests that it was given are done. After {@link #retireMinWait()} it takes no new request
     * ({@link HttpClient#shutdown()}: a request that read the client just before the reload has been sent), its requests and the bodies of their responses go on, until {@link #retireMaxWait()} at the latest
     * ({@link HttpClient#shutdownNow()}). The executor of the callbacks that it used is shut down after it, when no other client uses it. The CLIENTS phase of the shutdown of the process closes it at once.
     *
     * @param replaced the client that is replaced, null: none
     */
    protected void retire(HttpClient replaced) {
        if (replaced == null) {
            return;
        }
        retiredHttpClients.add(replaced);
        Thread.ofVirtual().name("HttpClientRetire." + name()).start(() -> closeWhenDone(replaced));
    }

    private void closeWhenDone(HttpClient replaced) {
        final long start = System.nanoTime();
        boolean forced = false;
        try {
            final long minWait = retireMinWait().toNanos();
            long waited;
            while (retiredHttpClients.contains(replaced) && (waited = System.nanoTime() - start) < minWait) {
                Thread.sleep(Math.max(1, Math.min(RETIRE_POLL_MILLIS, TimeUnit.NANOSECONDS.toMillis(minWait - waited))));
            }
            if (retiredHttpClients.contains(replaced)) {
                replaced.shutdown(); // no new request, the requests in progress go on
                long left = retireMaxWait().toNanos() - (System.nanoTime() - start);
                if (!replaced.awaitTermination(Duration.ofNanos(Math.max(1, left)))) {
                    forced = true;
                    replaced.shutdownNow();
                    replaced.awaitTermination(Duration.ofSeconds(1)); // its requests are failed, through its executor
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            replaced.shutdownNow();
        } finally {
            if (retiredHttpClients.remove(replaced)) { // not closed by the shutdown of the process
                if (forced) {
                    warnAfterLoad("the HTTP client replaced by a reload is closed after {}, some of its requests were not done", retireMaxWait());
                } else {
                    infoAfterLoad("the HTTP client replaced by a reload is closed");
                }
            }
            shutdownUnusedCallbackExecutors();
        }
    }

    /**
     * REF284-R3Minor2: shuts down an executor of the callbacks that a reload replaced, when no client uses it any more
     */
    private void shutdownUnusedCallbackExecutors() {
        for (ExecutorService executor : List.copyOf(replacedCallbackExecutors)) {
            if (!isUsedByAClient(executor) && replacedCallbackExecutors.remove(executor)) {
                executor.shutdown();
            }
        }
    }

    private boolean isUsedByAClient(ExecutorService executor) {
        if (usesExecutor(httpClient, executor)) {
            return true;
        }
        for (HttpClient retired : retiredHttpClients) {
            if (usesExecutor(retired, executor)) {
                return true;
            }
        }
        return false;
    }

    private static boolean usesExecutor(HttpClient client, ExecutorService executor) {
        return client != null && client.executor().orElse(null) == executor;
    }

    /**
     * REF284-R3Minor2: a client that a reload replaced still takes requests for this time: a request that read it just before the reload is sent
     *
     * @return 5 seconds
     */
    protected Duration retireMinWait() {
        return Duration.ofSeconds(5);
    }

    /**
     * REF284-R3Minor2: a client that a reload replaced is closed after this time even when some of its requests, or the bodies of their responses, are not done
     *
     * @return 120 seconds, the default time limit of a task of the business executor ({@code nio.server.BizExecutor.TaskTimeoutSeconds})
     */
    protected Duration retireMaxWait() {
        return Duration.ofSeconds(120);
    }

    // 3. HttpClient
    public HttpClient getHttpClient() {
        return httpClient;
    }

    public HttpClient.Builder getHttpClientBuilder() {
        return httpClientBuilder;
    }

    public HttpClient updateBuilder(HttpClient.Builder builder) {
        HttpClient built = builder.build();
        retire(this.httpClient); // REF284-R3Minor2: the client that it replaced was left open
        this.httpClientBuilder = builder;
        this.httpClient = built;
        return built;
    }

    public Map<String, String> getHttpClientDefaultRequestHeaders() {
        return httpClientDefaultRequestHeaders;
    }

    public String getTlsProtocol() {
        return tlsProtocol;
    }

    public String[] getTlsGroups() {
        return tlsGroups;
    }

    public Boolean isHostnameVerificationEnabled() {
        return hostnameVerification;
    }

    public String[] getTlsCipherSuites() { // REF283-11
        return tlsCipherSuites;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    public int getProxyPort() {
        return proxyPort;
    }

    public String getProxyUserName() {
        return proxyUserName;
    }

    public String getProxyUserPwd() {
        return proxyUserPwd;
    }

    public ProxyAuthStrategy getProxyAuthStrategy() {
        return proxyAuthStrategy;
    }

    public String getProxyAuthorizationBasicValue() {
        return proxyAuthorizationBasicValue;
    }

    public boolean isDeserializationCaseInsensitive() {
        return deserializationCaseInsensitive;
    }

    public boolean isDeserializationFailOnUnknownProperties() {
        return deserializationFailOnUnknownProperties;
    }

    public TimeZone getJsonParserTimeZone() {
        return jsonParserTimeZone;
    }

    public JsonMapper getJsonMapper() {
        return jsonMapper;
    }

    public XmlMapper getXmlMapper() {
        return xmlMapper;
    }

    public Integer getDnsCacheTtlSeconds() {
        return dnsCacheTtlSeconds;
    }

    public Integer getDnsCacheNegativeTtlSeconds() {
        return dnsCacheNegativeTtlSeconds;
    }

    public Long getKeepAliveTimeoutSeconds() {
        return keepAliveTimeoutSeconds;
    }

    public Long getKeepAliveH2TimeoutSeconds() {
        return keepAliveH2TimeoutSeconds;
    }

    public long getHttpConnectionTimeoutMs() {
        return httpConnectionTimeoutMs;
    }

    public long getHttpRequestTimeoutMs() {
        return httpRequestTimeoutMs;
    }

    public int getResponseCallbackTpeCoreSize() {
        return responseCallbackTpeCoreSize;
    }

    public int getResponseCallbackTpeMaxSize() {
        return responseCallbackTpeMaxSize;
    }

    public int getResponseCallbackTpeQueueSize() {
        return responseCallbackTpeQueueSize;
    }

    public String getHttpClientInfo() {
        return String.valueOf(httpClient);
    }

    public String getTpeInfo() {
        return String.valueOf(responseCallbackTpe);
    }

    public KeyManagerFactory getKmf() {
        return kmf;
    }

    public TrustManagerFactory getTmf() {
        return tmf;
    }

    public Boolean getHostnameVerification() {
        return hostnameVerification;
    }

    public HttpClient.Redirect getRedirectOption() {
        return redirectOption;
    }

    public boolean isResponseCallbackTpeEnabled() {
        return isResponseCallbackTpeEnabled;
    }

    public Integer getMaxAllowedConcurrentRequests() {
        return maxAllowedConcurrentRequests;
    }

    public Semaphore getConcurrentRequestLimiter() {
        return concurrentRequestLimiter;
    }

    public Long getConcurrentRequestQueuingTimeoutMs() {
        return concurrentRequestQueuingTimeoutMs;
    }

    public int getIdleThresholdSeconds() {
        return idleThresholdSeconds;
    }

    public String getIdleEventMonitorName() {
        return idleEventMonitorName;
    }

    public ThreadingMode getResponseCallbackTpeThreadingMode() {
        return responseCallbackTpeThreadingMode;
    }

    public int getResponseCallbackTpeKeepAliveSeconds() {
        return responseCallbackTpeKeepAliveSeconds;
    }

    public boolean isResponseCallbackTpePrestartAllCoreThreads() {
        return responseCallbackTpePrestartAllCoreThreads;
    }

    public boolean isResponseCallbackTpeAllowCoreThreadTimeOut() {
        return responseCallbackTpeAllowCoreThreadTimeOut;
    }

    /**
     * REF284-4: the executor of the callbacks: a {@link BoundedVirtualThreadExecutor} for the mode VirtualThread, a {@link java.util.concurrent.ThreadPoolExecutor} for CPU, IO and Mixed (it was a
     * {@code ThreadPoolExecutor} in every mode), null when {@code responseCallback.executor.enabled} is false
     */
    public ExecutorService getResponseCallbackTpe() {
        return responseCallbackTpe;
    }

    public String getProxyAuthTunnelingDisabledSchemes() {
        return proxyAuthTunnelingDisabledSchemes;
    }
}

