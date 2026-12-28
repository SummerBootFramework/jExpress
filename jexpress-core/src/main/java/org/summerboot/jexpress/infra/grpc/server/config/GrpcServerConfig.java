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
package org.summerboot.jexpress.infra.grpc.server.config;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.grpc.ServerBuilder;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslProvider;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.integration.HealthMonitor;
import org.summerboot.jexpress.security.ssl.SslUtil;
import org.summerboot.jexpress.util.concurrent.BoundedVirtualThreadExecutor;
import org.summerboot.jexpress.util.net.CallerAddressRules;
import org.summerboot.jexpress.util.net.GeoIpUtil;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY)
//@ImportResource(BootConstant.FILE_CFG_GRPC)
public class GrpcServerConfig extends BootConfig {

    public static void main(String[] args) {
        String t = generateTemplate(GrpcServerConfig.class);
        System.out.println(t);
    }

    protected static final String FILENAME_TRUSTSTORE_4SERVER = "truststore_grpc_server.p12";
    protected final static String ID = "gRpc.server";

    protected static final int DEFAULT_TPE_QUEUE = 1000; // REF284-C2: the same as nio.server.BizExecutor.QueueSize (REF283-V5-08)

    // REF284-NM5: the limits of the transport, gRPC has none of them by default (but a handshake time of 120 seconds)
    protected static final long DEFAULT_HANDSHAKE_TIMEOUT_SECONDS = 10; // the same as nio.server.ssl.HandshakeTimeoutSeconds
    protected static final long DEFAULT_MAX_CONNECTION_IDLE_SECONDS = 300;
    protected static final int DEFAULT_MAX_CONCURRENT_CALLS_PER_CONNECTION = 100; // RFC 9113 6.5.2: "no smaller than 100"
    protected static final int DEFAULT_MAX_RST_FRAMES = 1000; // 33 a second: the nghttp2 limit, a client that cancels 6 calls a second on one connection is not unusual
    protected static final int DEFAULT_MAX_RST_WINDOW_SECONDS = 30;

    /**
     * REF284-NC4: the key of the limit of the messages in the report of a call, the report names it when it leaves messages out
     */
    public static final String KEY_LOG_MAX_BODY_CHARS = ID + ".log.maxBodyChars";
    protected static final int DEFAULT_LOG_MAX_BODY_CHARS = 8192; // REF284-NC4
    protected static final int WARN_LOG_MAX_BODY_CHARS = 65536; // REF284-NC4: above it, the calls that run can hold a large part of the heap in log text

    public static final GrpcServerConfig cfg = new GrpcServerConfig();

    protected GrpcServerConfig() {
    }

    @Override
    protected void reset() {
        tpeCore = 0; // REF284-4: 0 = not set, see NioConfig.reset()
        tpeMax = 0;
    }

    //1. gRPC server config
    @ConfigHeader(title = "1. " + ID + " Network Listeners",
            format = "ip1:port1, ip2:port2, ..., ipN:portN",
            example = "192.168.1.10:8424, 127.0.0.1:8424, 0.0.0.0:8424")
    @Config(key = ID + ".bindings", predefinedValue = "0.0.0.0:8424, 0.0.0.0:8425", required = true)
    protected volatile List<InetSocketAddress> bindingAddresses;
    @Config(key = ID + ".autostart", defaultValue = "true")
    protected volatile boolean autoStart;
    @Config(key = ID + ".idleEventMonitor.thresholdSeconds", defaultValue = "59", desc = "Idle timeout threshold in seconds before triggering an idle event (AppLifecycleHandler.onIdle(IdleEventMonitor idleEventMonitor)) when no incoming gRPC requests are received.")
    protected volatile int idleThresholdSeconds;

    @Config(key = ID + ".filter.CallerAddress.option", defaultValue = "HostAddress", desc = "Valid values (select only one) = String, HostString, HostName, AddressString, HostAddress, AddrHostName, CanonicalHostName\n"
            + "REF284-R3Minor4: the text of the address that the host name and the regex: entries of the whitelist and the blacklist are compared with. HostAddress (default) is the plain IP address, e.g. 10.0.0.5\n"
            + "(an IPv6 address in its full form, 2001:db8:0:0:0:0:0:1), String is InetSocketAddress.toString(), e.g. /10.0.0.5:54321. HostName, AddrHostName and CanonicalHostName look the name of the caller up\n"
            + "in the DNS (a host name entry needs one of them). The IP address and the network entries do not depend on it.")
    protected volatile GeoIpUtil.CallerAddressFilterOption callerAddressFilterOption = GeoIpUtil.CallerAddressFilterOption.HostAddress;
    @Config(key = ID + ".filter.CallerAddress.Whitelist", desc = "Caller address whitelist in CSV format, a caller that matches no entry is refused. REF284-R3Minor4: an entry is one of\n"
            + "- an IP address, the address of the connection is that address (an IPv6 address whatever way it is written), example: 127.0.0.1, ::1, 2001:db8::1\n"
            + "- a network in the CIDR notation, example: 10.0.0.0/8, 192.168.1.0/24, 2001:db8::/32\n"
            + "- a host name, the name of the caller is that name whatever the case (the option HostName, AddrHostName or CanonicalHostName), example: api.example.com\n"
            + "- regex:<pattern>, the pattern matches the whole text of the address that the option gives, example: regex:.*\\\\.example\\\\.com\n"
            + "Anything else fails the load (1.2.3.* is written 1.2.3.0/24). A comma separates the entries, a regex can not have one.")
    protected volatile Set<String> callerAddressFilterWhitelist;
    @Config(key = ID + ".filter.CallerAddress.Blacklist", desc = "Caller address blacklist in CSV format, a caller that matches an entry is refused. REF284-R3Minor4: the entries are written as the ones of the whitelist,\n"
            + "example: 10.1.1.40, 203.0.113.0/24, 2001:db8::1, regex:.*\\\\.example\\\\.net (the entry 10.1.1.40 blocks that address, not 10.1.1.41 or 110.1.1.40)")
    protected volatile Set<String> callerAddressFilterBlacklist;
    /**
     * REF284-R3Minor4: the entries of the whitelist and of the blacklist, parsed by {@link #loadCustomizedConfigs}
     */
    @JsonIgnore
    protected volatile CallerAddressRules callerAddressFilterWhitelistRules = CallerAddressRules.NONE;
    @JsonIgnore
    protected volatile CallerAddressRules callerAddressFilterBlacklistRules = CallerAddressRules.NONE;

    @Config(key = ID + ".BizExecutor.mode", defaultValue = "VirtualThread", desc = DESC_EXECUTOR_MODE)
    protected volatile ThreadingMode tpeThreadingMode = ThreadingMode.VirtualThread;

    @Config(key = ID + ".BizExecutor.CoreSize", predefinedValue = "0",
            desc = "When BizExecutor mode is CPU, IO and Mixed: CoreSize 0 = current computer/VM's available processors x 2 + 1\n"
                    + "When BizExecutor mode is VirtualThread: keep 0 (default), it is not used: a virtual thread is started for every call, there are no core threads and no idle thread (REF284-C2: a pool kept an idle thread for every call for 60 seconds, "
                    + "REF284-4: there is no pool). When MaxSize is 0 and CoreSize is above 0, CoreSize is the limit of the calls that are processed at the same time")
    protected volatile int tpeCore = 0; // REF284-4: 0 = not set

    @Config(key = ID + ".BizExecutor.MaxSize", predefinedValue = "" + DEFAULT_VIRTUAL_THREAD_MAX_SIZE,
            desc = "When BizExecutor mode is CPU, IO and Mixed: MaxSize 0 = current computer/VM's available processors x 2 + 1\n"
                    + "When BizExecutor mode is VirtualThread: the most calls that are processed at the same time (the permits of a Semaphore, the larger of CoreSize and MaxSize), 0 = " + BootConfig.DEFAULT_VIRTUAL_THREAD_MAX_SIZE + ". A call above the limit is rejected at once: the client gets the status INTERNAL "
                    + "(RST_STREAM, INTERNAL_ERROR) and grpc-java logs a warning for it, the other calls of the connection are not affected (REF284-C2: there was no limit)")
    protected volatile int tpeMax = DEFAULT_VIRTUAL_THREAD_MAX_SIZE;

    @Config(key = ID + ".BizExecutor.QueueSize", defaultValue = "" + DEFAULT_TPE_QUEUE,
            desc = "Only for CPU, IO and Mixed mode: the waiting list size when the pool is full, a call that does not fit in is rejected (REF284-C2: it was unlimited, Integer.MAX_VALUE, so an overload piled up calls and their messages in memory). "
                    + "0 or less = no waiting list. VirtualThread does not use it (REF284-4: it has no waiting list, a call above " + ID + ".BizExecutor.MaxSize is rejected)")
    protected volatile int tpeQueue = DEFAULT_TPE_QUEUE;

    @Config(key = ID + ".BizExecutor.KeepAliveSeconds", defaultValue = "60", desc = DESC_EXECUTOR_KEEP_ALIVE)
    protected volatile int tpeKeepAliveSeconds = 60;

    @Config(key = ID + ".BizExecutor.TaskTimeoutSeconds", defaultValue = "" + DEFAULT_TASK_TIMEOUT_SECONDS,
            desc = DESC_EXECUTOR_TASK_TIMEOUT + ". The task is what the executor runs for a call: the callbacks of a call are run one after the other, and the callbacks that wait are run by the same task, "
                    + "so a stream whose messages always wait is one long task. A call that ends with an exception after the limit is closed with the status DEADLINE_EXCEEDED")
    protected volatile int tpeTaskTimeoutSeconds = DEFAULT_TASK_TIMEOUT_SECONDS;

    @Config(key = ID + ".BizExecutor.prestartAllCoreThreads", defaultValue = "false", desc = DESC_EXECUTOR_POOL_ONLY)
    protected boolean tpePrestartAllCoreThreads = false;

    @Config(key = ID + ".BizExecutor.allowCoreThreadTimeOut", defaultValue = "false", desc = DESC_EXECUTOR_POOL_ONLY)
    protected boolean tpeAllowCoreThreadTimeOut = false;

    protected ExecutorService tpe = null; // REF284-4: a BoundedVirtualThreadExecutor (VirtualThread), or a ThreadPoolExecutor of platform threads

    //2. TRC (The Remote Callee) keystore
    protected static final String KEY_kmf_key = ID + ".ssl.KeyStore";
    protected static final String KEY_kmf_StorePwdKey = ID + ".ssl.KeyStorePwd";
    protected static final String KEY_kmf_AliasKey = ID + ".ssl.KeyAlias";
    protected static final String KEY_kmf_AliasPwdKey = ID + ".ssl.KeyPwd";

    @ConfigHeader(title = "2. " + ID + " keystore")
    @Config(key = KEY_kmf_key, StorePwdKey = KEY_kmf_StorePwdKey, AliasKey = KEY_kmf_AliasKey, AliasPwdKey = KEY_kmf_AliasPwdKey,
            desc = "Path to key store file. Use SSL/TLS when keystore is provided, otherwise use plain socket",
            callbackMethodName4Dump = "generateTemplate_keystore")
    @JsonIgnore // REF284-NM4: it was commented out, the dump had the 4.7 KB of the properties of the JSSE provider in it
    protected volatile KeyManagerFactory kmf;

    protected void generateTemplate_keystore(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_kmf_key, currentValues, FILENAME_KEYSTORE, sb);
        appendCurrentValue(KEY_kmf_StorePwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        appendCurrentValue(KEY_kmf_AliasKey, currentValues, "server2_4096.jexpress.org", sb);
        appendCurrentValue(KEY_kmf_AliasPwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        generateTemplate = true;
    }

    //3. TRC (The Remote Callee) truststore    
    protected static final String KEY_tmf_key = ID + ".ssl.TrustStore";
    protected static final String KEY_tmf_StorePwdKey = ID + ".ssl.TrustStorePwd";
    @ConfigHeader(title = "3. " + ID + " truststore")
    @Config(key = KEY_tmf_key, StorePwdKey = KEY_tmf_StorePwdKey, callbackMethodName4Dump = "generateTemplate_truststore",
            desc = DESC_TMF_SERVER)
    @JsonIgnore
    protected volatile TrustManagerFactory tmf;

    // REF283-3.P1
    @Config(key = ID + ".ssl.Protocols", defaultValue = SslUtil.DEFAULT_PROTOCOLS, desc = DESC_TLS_PROTOCOL)
    protected String[] tlsProtocols = SslUtil.DEFAULT_PROTOCOLS.split(",\\s*");
    // REF283-3.P1
    @Config(key = ID + ".ssl.Groups", defaultValue = SslUtil.DEFAULT_TLS_GROUPS, desc = SslUtil.DEFAULT_TLS_GROUPS_DESC)
    protected String[] tlsGroups = SslUtil.DEFAULT_TLS_GROUPS.split(",\\s*");

    // REF283-11
    @Config(key = ID + ".ssl.CipherSuites", desc = SslUtil.CIPHER_SUITES_DESC)
    protected String[] tlsCipherSuites;
    // REF283-3.P1
    @Config(key = ID + ".ssl.Provider", defaultValue = "JDK", desc = "ssl provider: JDK (default), OPENSSL, OPENSSL_REFCNT")
    protected SslProvider sslProvider = SslProvider.JDK;

    // 4. NettyChannelBuilder settings
    @ConfigHeader(title = "4. " + ID + " ServerBuilder Settings",
            desc = "The following settings are for ServerBuilder, which is used to config a gRPC channel")
    // Enforcement Policy:
    @Config(key = ID + ".channel.permitKeepAliveTimeSeconds", desc = "Enforcement Policy: default 300 (5 minutes) if not set. The minimum allowed interval for a client to send keepalive PINGs. If a client sets its keepAliveTime to less than 5 minutes, the server will flag it as a Ping Flood (attack) and forcefully drop the connection by sending a GOAWAY frame with the error code ENHANCE_YOUR_CALM")
    protected volatile Long permitKeepAliveTimeSeconds = null;// 300L;
    @Config(key = ID + ".channel.permitKeepAliveWithoutCalls", desc = "Enforcement Policy: default (not allowed) false if not set. Determines whether a client is allowed to send keepalive PINGs when there are no active RPC requests on the TCP connection. Since it defaults to false, if a client sends keepalive heartbeats during a completely idle period, the server will penalize it by tearing down the connection.")
    protected volatile Boolean permitKeepAliveWithoutCalls = null;// false;

    // Server Keepalive:
    @Config(key = ID + ".channel.keepAliveTimeSeconds", desc = "Server Keepalive: default 7200 (2 hours) if not set. The idle duration after which the server will actively send an HTTP/2 PING frame to the client if no traffic has been read from the connection for a full 2 hours. This is used to verify whether the client is still alive")
    protected volatile Long keepAliveTimeSeconds = null;// 7200L;
    @Config(key = ID + ".channel.keepAliveTimeoutSeconds", desc = "Server Keepalive: default 20 if not set. The maximum time the server waits for a client to reply with an ACK after sending a heartbeat PING. If no response is received within 20 seconds, the server assumes the client is unreachable due to network failure and terminates the TCP connection.")
    protected volatile Long keepAliveTimeoutSeconds = null;// 20L;

    // Connection Management:
    @Config(key = ID + ".channel.handshakeTimeoutSeconds", defaultValue = "" + DEFAULT_HANDSHAKE_TIMEOUT_SECONDS,
            desc = "Connection Management: the time that a new connection has for the TLS handshake and the HTTP/2 negotiation, a connection that does not finish in time is closed. "
                    + "REF284-NM5: it was not set, so the 120 seconds (2 minutes) of gRPC applied: a client that connects and does not handshake held a connection for 2 minutes, "
                    + "the default is the one of nio.server.ssl.HandshakeTimeoutSeconds. Must be positive, blank = the gRPC default of 120 seconds. Restart required on change")
    protected volatile Long handshakeTimeoutSeconds = DEFAULT_HANDSHAKE_TIMEOUT_SECONDS;
    @Config(key = ID + ".channel.maxConnectionIdleSeconds", defaultValue = "" + DEFAULT_MAX_CONNECTION_IDLE_SECONDS,
            desc = "Connection Management: the time that a connection may have no call in progress (counted from the end of its last call, or from its start), then the server closes it with a GOAWAY: "
                    + "a client connects again when it needs the connection. REF284-NM5: it was not set, so a connection that never made a call, or a client that made one call and stayed, was never closed. "
                    + "0 or blank = never (not recommended: a client that connects and does nothing keeps a connection for ever). Restart required on change")
    protected volatile Long maxConnectionIdleSeconds = DEFAULT_MAX_CONNECTION_IDLE_SECONDS;
    @Config(key = ID + ".channel.maxConnectionAgeSeconds", desc = "Connection Management: default Long.MAX_VALUE nanoseconds (292 years) if not set. The absolute maximum lifespan (age) allowed for a TCP connection. If configured (e.g., to 30 minutes), the server will gracefully close the connection via GOAWAY once that time expires—regardless of how much business traffic is flowing—forcing the client to reconnect and trigger fresh load balancing at the F5 level.")
    protected volatile Long maxConnectionAgeSeconds = null;// Long.MAX_VALUE;
    @Config(key = ID + ".channel.maxConnectionAgeGraceSeconds", desc = "Connection Management: default Long.MAX_VALUE nanoseconds (292 years) if not set. Works in tandem with maxConnectionAge. When a connection reaches its age limit and the server sends a GOAWAY, this parameter defines the grace period during which remaining active RPCs are allowed to finish. Once this buffer time expires, any uncompleted requests are forcefully terminated.")
    protected volatile Long maxConnectionAgeGraceSeconds = null;// Long.MAX_VALUE;

    // Call Limits of a connection (REF284-NM5):
    @Config(key = ID + ".channel.maxConcurrentCallsPerConnection", defaultValue = "" + DEFAULT_MAX_CONCURRENT_CALLS_PER_CONNECTION,
            desc = "Call Limits: the most calls that one connection may have in progress at the same time (the HTTP/2 setting MAX_CONCURRENT_STREAMS: a client waits for a free place, it does not fail). "
                    + "REF284-NM5: there was no limit, so one connection could open as many calls as the server has places for (" + ID + ".BizExecutor.MaxSize) and take all of them: "
                    + "with this limit the places are taken by at least MaxSize / this value connections. A proxy that serves many clients through a few connections needs more. "
                    + "0 = no limit (not recommended). Restart required on change")
    protected volatile int maxConcurrentCallsPerConnection = DEFAULT_MAX_CONCURRENT_CALLS_PER_CONNECTION;
    @Config(key = ID + ".channel.maxRstFrames", defaultValue = "" + DEFAULT_MAX_RST_FRAMES,
            desc = "Call Limits: the most RST_STREAM frames that one connection may send in " + ID + ".channel.maxRstWindowSeconds, a connection that sends more is closed. "
                    + "REF284-NM5: HTTP/2 rapid reset (CVE-2023-44487), HEADERS and RST_STREAM again and again cost the client nothing, and every call goes through the interceptors and the executor, there was no limit. "
                    + "A client sends RST_STREAM when it cancels a call (its deadline is over, it cancels), so a value that is too low closes the connection of a client that cancels often, and the calls that are on it: "
                    + "raise it for a proxy that serves many clients through a few connections. 0 = no limit (not recommended). Restart required on change")
    protected volatile int maxRstFrames = DEFAULT_MAX_RST_FRAMES;
    @Config(key = ID + ".channel.maxRstWindowSeconds", defaultValue = "" + DEFAULT_MAX_RST_WINDOW_SECONDS,
            desc = "Call Limits: the length of the time window of " + ID + ".channel.maxRstFrames, in seconds, positive. Restart required on change")
    protected volatile int maxRstWindowSeconds = DEFAULT_MAX_RST_WINDOW_SECONDS;

    // Size Protection:
    @Config(key = ID + ".channel.maxInboundMessageBytes", desc = "Size Protection: default 4,194,304 Bytes (4MB) if not set. The maximum payload size of a single gRPC message that the server is permitted to receive. This acts as a safeguard to prevent malicious or accidental oversized payloads from causing Out-Of-Memory (OOM) errors in the server's JVM.")
    protected volatile Integer maxInboundMessageBytes = null;// 4,194,304;
    @Config(key = ID + ".channel.maxInboundMetadataBytes", desc = "Size Protection: default 8,192 Bytes (8KB) if not set. The maximum cumulative size allowed for HTTP/2 headers (gRPC Metadata) (corresponds to the HTTP/2 SETTINGS_MAX_HEADER_LIST_SIZE restriction). If a client attaches massive authorization tokens or highly complex metadata exceeding 8 KiB, the server will reject the request.")
    protected volatile Integer maxInboundMetadataBytes = null;// 8,192;

    @ConfigHeader(title = "5. " + ID + " health check policy")
    @Config(key = ID + ".defaultRequiredHealthChecks", format = "Leave blank or comment out | REQUIRE_ALL | @HealthCheck.name1, @HealthCheck.name2, ..., @HealthCheck.nameN",
            desc = "This configuration can be overridden at code level by gRPC BindableService methods with @RequiresHealthCheck annotation:\nLeave blank or comment out (default, and accept request even if any @HealthCheck fails),\nor REQUIRE_ALL (if any class annotated with @HealthCheck fails the check, the request is rejected and a 9 FAILED_PRECONDITION error is returned),\nor a list of @HealthCheck.name in CSV format (if any listed @HealthCheck fails the check, the request is rejected and a 9 FAILED_PRECONDITION error is returned)")
    protected volatile String[] defaultRequiredHealthChecks;

    protected volatile HealthMonitor.EmptyHealthCheckPolicy emptyHealthCheckPolicy = HealthMonitor.EmptyHealthCheckPolicy.REQUIRE_NONE;

    @ConfigHeader(title = "6. " + ID + " call report",
            desc = "GrpcServerCallListener writes a report when a call ends (the logger is at INFO): its headers, and its request and response messages")
    @Config(key = KEY_LOG_MAX_BODY_CHARS, defaultValue = "" + DEFAULT_LOG_MAX_BODY_CHARS,
            desc = "The most characters of text that the request messages of a call, and the response message of a call, may take in the report. REF284-NC4: a call kept the text of every request message until it ended, without a limit, "
                    + "so a client streaming call that does not end, or a few large messages, used up the memory of the server. A message is logged whole or it is not logged: a message that does not fit is left out, and so is every message after it, "
                    + "the report says how many messages and bytes were left out. A call with several response messages (server or bidirectional streaming) logs the last one. "
                    + "The size in the report is the size of the protobuf messages in bytes, not the characters of their text. 0 = no message is logged, they are still counted. "
                    + "The memory that the calls that run can take is the number of them (" + ID + ".BizExecutor.MaxSize) x 2 x this value. The size of a single message that the server accepts is " + ID + ".channel.maxInboundMessageBytes")
    protected volatile int logMaxBodyChars = DEFAULT_LOG_MAX_BODY_CHARS;

    protected void generateTemplate_truststore(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_tmf_key, currentValues, FILENAME_TRUSTSTORE_4SERVER, sb, true);
        appendCurrentValue(KEY_tmf_StorePwdKey, currentValues, DEFAULT_DEC_VALUE, sb, true);
        generateTemplate = true;
    }

    @Override
    protected void preLoad(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) {
        createIfNotExist(FILENAME_KEYSTORE, FILENAME_KEYSTORE);
        createIfNotExist(FILENAME_SRC_TRUSTSTORE, FILENAME_TRUSTSTORE_4SERVER);
    }

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws IOException {
        if (logMaxBodyChars < 0) { // REF284-NC4
            throw new IllegalArgumentException(KEY_LOG_MAX_BODY_CHARS + " must not be negative (0 = no message is logged): " + logMaxBodyChars);
        }
        if (logMaxBodyChars > WARN_LOG_MAX_BODY_CHARS) {
            warnAfterLoad("SECURITY WARNING: {}={}: every call that runs keeps up to this many characters of its request messages, and of its response message, in memory until it ends: an overload, or a client streaming call, piles them up", KEY_LOG_MAX_BODY_CHARS, logMaxBodyChars);
        }

        validateTransportLimits(); // REF284-NM5

        // REF284-R3Minor4: the entries of the caller address filter are parsed here, once (see NioConfig)
        loadCallerAddressRules(isReal);

        // REF284-4: the executor is held by the gRPC server (isSingleton): a change of the mode needs a restart, the limit is changed in place
        tpe = buildExecutor(tpe, "Netty-gRPC.Biz", tpeThreadingMode,
                tpeCore, tpeMax, tpeQueue, tpeKeepAliveSeconds, null,
                tpePrestartAllCoreThreads, tpeAllowCoreThreadTimeOut, true);
        applyTaskTimeout(tpe, ID + ".BizExecutor.TaskTimeoutSeconds", tpeTaskTimeoutSeconds, tpeThreadingMode); // REF284-NM1
        if ((tpeThreadingMode == ThreadingMode.VirtualThread) != (tpe instanceof BoundedVirtualThreadExecutor)) {
            warnAfterLoad("{}.BizExecutor.mode={} is not applied while the server runs, the executor of the gRPC server is not replaced: restart to apply it", ID, tpeThreadingMode);
        }
        if (tpeQueue == Integer.MAX_VALUE && tpeThreadingMode != ThreadingMode.VirtualThread) { // REF284-C2
            warnAfterLoad("SECURITY WARNING: {}.BizExecutor.QueueSize is unlimited: an overload piles up calls in memory instead of rejecting them", ID);
        }
        if (tpeThreadingMode == ThreadingMode.VirtualThread && virtualThreadLimit(tpeCore, tpeMax) >= Integer.MAX_VALUE) { // REF284-4
            warnAfterLoad("SECURITY WARNING: {}.BizExecutor.MaxSize is unlimited: an overload starts a virtual thread (and holds a call and its messages) for every call instead of rejecting them", ID);
        }

        if (defaultRequiredHealthChecks == null) {
            emptyHealthCheckPolicy = HealthMonitor.EmptyHealthCheckPolicy.REQUIRE_NONE;
        } else {
            if (defaultRequiredHealthChecks.length == 1) {
                String requiredHealthCheck = defaultRequiredHealthChecks[0];
                /*if (requiredHealthCheck.equalsIgnoreCase(HealthMonitor.EmptyHealthCheckPolicy.REQUIRE_NONE.name())) {
                    emptyHealthCheckPolicy = HealthMonitor.EmptyHealthCheckPolicy.REQUIRE_NONE;
                    defaultRequiredHealthChecks = null;
                } else */
                if (requiredHealthCheck.equalsIgnoreCase(HealthMonitor.EmptyHealthCheckPolicy.REQUIRE_ALL.name())) {
                    emptyHealthCheckPolicy = HealthMonitor.EmptyHealthCheckPolicy.REQUIRE_ALL;
                    defaultRequiredHealthChecks = null;
                }
            }
        }
    }

    /**
     * REF284-NM5: a value that gRPC would refuse at the start of the server (it throws when the builder is configured) is a failure of the load, and a limit that is off is a warning
     */
    protected void validateTransportLimits() {
        final String keyCalls = ID + ".channel.maxConcurrentCallsPerConnection";
        final String keyRst = ID + ".channel.maxRstFrames";
        final String keyRstWindow = ID + ".channel.maxRstWindowSeconds";
        final String keyHandshake = ID + ".channel.handshakeTimeoutSeconds";
        final String keyIdle = ID + ".channel.maxConnectionIdleSeconds";
        if (maxConcurrentCallsPerConnection < 0) {
            throw new IllegalArgumentException(keyCalls + " must not be negative (0 = no limit): " + maxConcurrentCallsPerConnection);
        } else if (maxConcurrentCallsPerConnection == 0) {
            warnAfterLoad("SECURITY WARNING: {}=0: a connection can have as many calls in progress as the server has places for ({}.BizExecutor.MaxSize), one connection can take all of them", keyCalls, ID);
        }
        if (maxRstFrames < 0) {
            throw new IllegalArgumentException(keyRst + " must not be negative (0 = no limit): " + maxRstFrames);
        } else if (maxRstFrames == 0) {
            warnAfterLoad("SECURITY WARNING: {}=0: a client can send RST_STREAM frames at any rate (HTTP/2 rapid reset): every call that it starts and resets goes through the interceptors and the executor", keyRst);
        } else if (maxRstWindowSeconds <= 0) {
            throw new IllegalArgumentException(keyRstWindow + " must be positive: " + maxRstWindowSeconds);
        }
        if (handshakeTimeoutSeconds != null && handshakeTimeoutSeconds <= 0) {
            throw new IllegalArgumentException(keyHandshake + " must be positive (blank = the gRPC default of 120 seconds): " + handshakeTimeoutSeconds);
        }
        if (maxConnectionIdleSeconds != null && maxConnectionIdleSeconds < 0) {
            throw new IllegalArgumentException(keyIdle + " must not be negative (0 or blank = never): " + maxConnectionIdleSeconds);
        } else if (maxConnectionIdleSeconds == null || maxConnectionIdleSeconds == 0) {
            warnAfterLoad("SECURITY WARNING: {} is not set: a connection that has no call is never closed, a client that connects and does nothing keeps its connection for ever", keyIdle);
        }
    }

    public void overrideDefaultConfig(ServerBuilder serverBuilder) {
        if (permitKeepAliveTimeSeconds != null) {
            // 300 秒 (5分钟): 允许客户端发送心跳 PING 的最快频率（最小间隔时间）。如果客户端设置的 keepAliveTime 小于 5 分钟，服务端会判定为 Ping Flood（洪水攻击）并强制切断连接，返回 GOAWAY (错误码：ENHANCE_YOUR_CALM)。
            serverBuilder.permitKeepAliveTime(permitKeepAliveTimeSeconds, TimeUnit.SECONDS);
        }
        if (permitKeepAliveWithoutCalls != null) {
            // false (不允许): 当 TCP 连接上没有活动的业务 RPC 请求时，是否允许客户端发送保活 PING。由于默认是 false，如果客户端在完全空闲时开启了保活心跳，也会被服务端惩罚断开
            serverBuilder.permitKeepAliveWithoutCalls(permitKeepAliveWithoutCalls);
        }
        if (keepAliveTimeSeconds != null) {
            //  7200 秒 (2小时): 服务端在连接完全没有读取到任何流量长达 2 小时后，会主动向客户端发送一个 HTTP/2 PING 报文，用来确认客户端是否还活着
            serverBuilder.keepAliveTime(keepAliveTimeSeconds, TimeUnit.SECONDS);
        }
        if (keepAliveTimeoutSeconds != null) {
            //  20 秒: 服务端主动发出去 PING 报文后，等待客户端回复 ACK 的最大时间。如果 20 秒内没有收到回应，服务端会认为由于网络故障客户端已失联，直接关闭 TCP 连接
            serverBuilder.keepAliveTimeout(keepAliveTimeoutSeconds, TimeUnit.SECONDS);
        }
        if (handshakeTimeoutSeconds != null) {
            // 120 秒 (2分钟): 新的 TCP 连接建立后，允许进行 TLS 握手及 HTTP/2 协议协商（Negotiation）的最长时间。如果由于网络慢或者握手阻塞超过 2 分钟，服务端会强行杀掉该新连接
            serverBuilder.handshakeTimeout(handshakeTimeoutSeconds, TimeUnit.SECONDS);
        }
        if (maxConnectionIdleSeconds != null && maxConnectionIdleSeconds > 0) { // REF284-NM5: 0 = never
            // REF284-NM5: 300 秒: 连接上没有进行中的 RPC 的最长时间（从最后一次 RPC 结束或连接建立算起），到时服务端发 GOAWAY 优雅关闭，客户端需要时重新连接。默认不设置时无限大，只连接不发请求的连接永不关闭
            serverBuilder.maxConnectionIdle(maxConnectionIdleSeconds, TimeUnit.SECONDS);
        }
        if (maxConnectionAgeSeconds != null) {
            // Long.MAX_VALUE 纳秒: 允许一个 TCP 连接存活的绝对最大寿命（绝对年龄）。如果设置了它（例如 30 分钟），那么无论连接有多频繁的业务流量，到时间服务端也会发 GOAWAY 优雅断链，以此迫使客户端去 F5 重新做负载均衡
            serverBuilder.maxConnectionAge(maxConnectionAgeSeconds, TimeUnit.SECONDS);
        }
        if (maxConnectionAgeGraceSeconds != null) {
            // Long.MAX_VALUE 纳秒: 配合 maxConnectionAge 使用。当连接生命周期到期，服务端发送 GOAWAY 后，允许正在运行中的残留 RPC 请求继续执行的“宽限缓冲时间”。缓冲期过后，任何未完结的请求都会被强行掐断
            serverBuilder.maxConnectionAgeGrace(maxConnectionAgeGraceSeconds, TimeUnit.SECONDS);
        }
        if (maxInboundMessageBytes != null) {
            // 4,194,304 字节 (4 MiB): 服务端允许接收的单个 gRPC 消息体的最大长度。用于防止恶意超大报文撑爆服务端 JVM 内存（OOM）`
            serverBuilder.maxInboundMessageSize(maxInboundMessageBytes);
        }
        if (maxInboundMetadataBytes != null) {
            // 8,192 字节 (8 KiB): 服务端允许接收的 HTTP/2 头部（Headers / gRPC Metadata）的累计最大大小（对应 HTTP/2 的 SETTINGS_MAX_HEADER_LIST_SIZE 限制）。如果客户端带了极其庞大的权限 Token 或复杂元数据，超过 8 KiB 会被拒绝
            serverBuilder.maxInboundMetadataSize(maxInboundMetadataBytes);
        }
        overrideNettyConfig(serverBuilder);
    }

    /**
     * REF284-NM5: the limits of the calls of a connection are options of the Netty builder, not of {@link ServerBuilder}
     */
    protected void overrideNettyConfig(ServerBuilder serverBuilder) {
        if (maxConcurrentCallsPerConnection <= 0 && maxRstFrames <= 0) {
            return;
        }
        if (!(serverBuilder instanceof NettyServerBuilder nettyServerBuilder)) {
            // a loud failure: the limits would be missing without a sign
            org.apache.logging.log4j.Logger log = logger != null ? logger : org.apache.logging.log4j.LogManager.getLogger(GrpcServerConfig.class);
            log.warn("SECURITY WARNING: the gRPC server builder is {}, not the Netty builder of grpc-netty-shaded: {} and {} are not applied", serverBuilder.getClass().getName(),
                    ID + ".channel.maxConcurrentCallsPerConnection", ID + ".channel.maxRstFrames");
            return;
        }
        if (maxConcurrentCallsPerConnection > 0) {
            // 100: 一个连接上同时进行中的 RPC 数（HTTP/2 SETTINGS_MAX_CONCURRENT_STREAMS），超过时客户端等待空位。默认无限：一个连接就能占满服务端全部业务许可
            nettyServerBuilder.maxConcurrentCallsPerConnection(maxConcurrentCallsPerConnection);
        }
        if (maxRstFrames > 0) {
            // 1000 / 30 秒: 一个连接在时间窗口内收到的 RST_STREAM 帧数，超过则关闭该连接（HTTP/2 rapid reset，CVE-2023-44487）。默认不限制
            nettyServerBuilder.maxRstFramesPerWindow(maxRstFrames, maxRstWindowSeconds);
        }
    }

    @Override
    public void shutdown() {
        shutdownExecutor("tpe", tpe);
    }

    public List<InetSocketAddress> getBindingAddresses() {
        return bindingAddresses;
    }

    public boolean isAutoStart() {
        return autoStart;
    }

    public int getIdleThresholdSeconds() {
        return idleThresholdSeconds;
    }

    public GeoIpUtil.CallerAddressFilterOption getCallerAddressFilterOption() {
        return callerAddressFilterOption;
    }

    public Set<String> getCallerAddressFilterWhitelist() {
        return callerAddressFilterWhitelist;
    }

    public Set<String> getCallerAddressFilterBlacklist() {
        return callerAddressFilterBlacklist;
    }

    /**
     * REF284-R3Minor4
     *
     * @return the entries of {@code gRpc.server.filter.CallerAddress.Whitelist}, {@link CallerAddressRules#NONE} when there is none
     */
    public CallerAddressRules getCallerAddressFilterWhitelistRules() {
        return callerAddressFilterWhitelistRules;
    }

    /**
     * REF284-R3Minor4
     *
     * @return the entries of {@code gRpc.server.filter.CallerAddress.Blacklist}, {@link CallerAddressRules#NONE} when there is none
     */
    public CallerAddressRules getCallerAddressFilterBlacklistRules() {
        return callerAddressFilterBlacklistRules;
    }

    /**
     * REF284-R3Minor4: parses the entries of the caller address filter, the configuration is refused when one is not valid
     */
    private void loadCallerAddressRules(boolean isReal) {
        final String whitelistKey = ID + ".filter.CallerAddress.Whitelist";
        final String blacklistKey = ID + ".filter.CallerAddress.Blacklist";
        final String optionKey = ID + ".filter.CallerAddress.option";
        CallerAddressRules whitelistRules = CallerAddressRules.parse(whitelistKey, callerAddressFilterWhitelist);
        CallerAddressRules blacklistRules = CallerAddressRules.parse(blacklistKey, callerAddressFilterBlacklist);
        whitelistRules.requireLookup(whitelistKey, optionKey, callerAddressFilterOption);
        blacklistRules.requireLookup(blacklistKey, optionKey, callerAddressFilterOption);
        callerAddressFilterWhitelistRules = whitelistRules;
        callerAddressFilterBlacklistRules = blacklistRules;
        if (isReal) {
            logCallerAddressRules(whitelistKey, whitelistRules);
            logCallerAddressRules(blacklistKey, blacklistRules);
        }
    }

    private void logCallerAddressRules(String key, CallerAddressRules rules) {
        if (!rules.isEmpty()) {
            infoAfterLoad("{}: {}", key, rules.summary());
            debugAfterLoad(key + ": " + rules);
        }
    }

    public ThreadingMode getTpeThreadingMode() {
        return tpeThreadingMode;
    }

    public int getTpeCore() {
        return tpeCore;
    }

    public int getTpeMax() {
        return tpeMax;
    }

    public int getTpeQueue() {
        return tpeQueue;
    }

    public int getTpeKeepAliveSeconds() {
        return tpeKeepAliveSeconds;
    }

    /**
     * REF284-NM1: the longest time that a task of the executor of the calls may run (VirtualThread only), 0 = no limit
     */
    public int getTpeTaskTimeoutSeconds() {
        return tpeTaskTimeoutSeconds;
    }

    /**
     * REF284-4: the executor of the calls: a {@link BoundedVirtualThreadExecutor} for the mode VirtualThread, a {@link java.util.concurrent.ThreadPoolExecutor} for CPU, IO and Mixed (it was a
     * {@code ThreadPoolExecutor} in every mode). The same name as {@code NioConfig.getBizExecutor()}
     */
    public ExecutorService getBizExecutor() {
        return tpe;
    }

    public KeyManagerFactory getKmf() {
        return kmf;
    }

    public TrustManagerFactory getTmf() {
        return tmf;
    }

    public String[] getTlsProtocols() {
        return tlsProtocols;
    }

    public String[] getTlsGroups() {
        return tlsGroups;
    }

    public String[] getTlsCipherSuites() { // REF283-11
        return tlsCipherSuites;
    }

    public SslProvider getSslProvider() {
        return sslProvider;
    }

    public boolean isTpePrestartAllCoreThreads() {
        return tpePrestartAllCoreThreads;
    }

    public boolean isTpeAllowCoreThreadTimeOut() {
        return tpeAllowCoreThreadTimeOut;
    }

    public String[] getDefaultRequiredHealthChecks() {
        return defaultRequiredHealthChecks;
    }

    public HealthMonitor.EmptyHealthCheckPolicy getEmptyHealthCheckPolicy() {
        return emptyHealthCheckPolicy;
    }

    public Long getPermitKeepAliveTimeSeconds() {
        return permitKeepAliveTimeSeconds;
    }

    public Boolean getPermitKeepAliveWithoutCalls() {
        return permitKeepAliveWithoutCalls;
    }

    public Long getKeepAliveTimeSeconds() {
        return keepAliveTimeSeconds;
    }

    public Long getKeepAliveTimeoutSeconds() {
        return keepAliveTimeoutSeconds;
    }

    public Long getHandshakeTimeoutSeconds() {
        return handshakeTimeoutSeconds;
    }

    public Long getMaxConnectionIdleSeconds() {
        return maxConnectionIdleSeconds;
    }

    public Long getMaxConnectionAgeSeconds() {
        return maxConnectionAgeSeconds;
    }

    public Long getMaxConnectionAgeGraceSeconds() {
        return maxConnectionAgeGraceSeconds;
    }

    /**
     * REF284-NM5
     *
     * @return the most calls that a connection may have in progress, 0 = no limit
     */
    public int getMaxConcurrentCallsPerConnection() {
        return maxConcurrentCallsPerConnection;
    }

    /**
     * REF284-NM5
     *
     * @return the most RST_STREAM frames that a connection may send in {@link #getMaxRstWindowSeconds()}, 0 = no limit
     */
    public int getMaxRstFrames() {
        return maxRstFrames;
    }

    public int getMaxRstWindowSeconds() {
        return maxRstWindowSeconds;
    }

    public Integer getMaxInboundMessageBytes() {
        return maxInboundMessageBytes;
    }

    public Integer getMaxInboundMetadataBytes() {
        return maxInboundMetadataBytes;
    }

    /**
     * REF284-NC4
     *
     * @return the most characters of text of the request messages, and of the response message, that the report of a call takes, 0 = none
     */
    public int getLogMaxBodyChars() {
        return logMaxBodyChars;
    }
}
