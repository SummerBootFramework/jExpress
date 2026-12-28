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
package org.summerboot.jexpress.infra.netty.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.ssl.SslProvider;
import org.apache.commons.lang3.StringUtils;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.infra.netty.util.IoMultiplexer;
import org.summerboot.jexpress.integration.HealthMonitor;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.security.ssl.SslUtil;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.summerboot.jexpress.util.net.CallerAddressRules;
import org.summerboot.jexpress.util.net.GeoIpUtil;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
//@ImportResource(BootConstant.FILE_CFG_NIO)
public class NioConfig extends BootConfig {

    public static void main(String[] args) {
        Properties p = new Properties();
        p.put("nio.server.bindings", "aaa");
        p.put("nio.server.autostart", "bbb");
        p.put("nio.server.ssl.KeyStore", "KeyStore111");
        p.put("nio.server.ssl.KeyStorePwd", "KeyStorePwd222");
        p.put("nio.server.ssl.KeyAlias", "KeyAlias333");
        p.put("nio.server.ssl.KeyPwd", "KeyPwd444");
        p.put("server.DefaultResponseHttpHeaders.X-Frame-Options3", "sameorigin333");
        p.put("server.DefaultResponseHttpHeaders.X-Frame-Options1", "sameorigin111");
        p.put("server.DefaultResponseHttpHeaders.X-Frame-Options2", "sameorigin222");
        p.put("server.DefaultResponseHttpHeaders.X-Frame-Options", "");
        p.put("server.1DefaultResponseHttpHeaders.Access-Control-Max-Age", "3600");
        p.put("server.DefaultResponseHttpHeaders.Access-Control-Max-Age", "3600");
        p = null;
        String t = generateTemplate(NioConfig.class, p);
        System.out.println(t);
    }

    public static final NioConfig cfg = new NioConfig();

    protected final static String ID = "nio.server";

    // REF283-V5-08
    protected static final int DEFAULT_TPE_QUEUE = 1000;
    protected static final int DEFAULT_REJECTED_RETRY_AFTER_SECONDS = 1; // REF284-4: the same as the Retry-After of the throttled logins (AuthConfig)
    protected static final int DEFAULT_HTTP_IDLE_TIMEOUT_SECONDS = 60;
    protected static final int DEFAULT_HTTP_REQUEST_READ_TIMEOUT_SECONDS = 30; // REF283-V6-04
    protected static final int DEFAULT_HTTP_REQUEST_READ_MIN_BYTES_PER_SECOND = 1024; // REF283-V6-04
    protected static final int DEFAULT_RESPONSE_WRITE_TIMEOUT_SECONDS = 30; // REF284-C3
    protected static final int DEFAULT_RESPONSE_WRITE_MIN_BYTES_PER_SECOND = 10240; // REF284-C3
    protected static final int DEFAULT_WRITE_BUFFER_LOW_WATER_MARK = 32 * 1024; // REF284-C3
    protected static final int DEFAULT_WRITE_BUFFER_HIGH_WATER_MARK = 128 * 1024; // REF284-C3
    protected static final int DEFAULT_HTTP_PIPELINING_MAX_QUEUED = 16; // REF284-M3
    protected static final int DEFAULT_MAX_CONNECTIONS = 10000; // REF284-M2
    protected static final int DEFAULT_SSL_HANDSHAKE_TIMEOUT_SECONDS = 10; // REF284-M2: the value that was in effect (the default of Netty), the 30 of the cfg file was never applied
    protected static final int DEFAULT_UPLOAD_MAX_CONCURRENT = 100; // REF284-M8
    protected static final int DEFAULT_UPLOAD_MAX_CONCURRENT_PER_CALLER = 10; // REF284-R3Minor7
    protected static final long DEFAULT_UPLOAD_MAX_ATTRIBUTE_BYTES = 1024 * 1024; // REF284-M8
    protected static final int DEFAULT_HANDLER_EXECUTOR_SIZE = 64; // REF284-M1
    protected static final int DEFAULT_WEBSOCKET_IDLE_TIMEOUT_SECONDS = 120; // REF284-M6
    protected static final int DEFAULT_WEBSOCKET_MAX_CONNECTIONS_PER_USER = 20; // REF284-M6

    protected NioConfig() {
    }

    @Override
    protected void reset() {
        nioEventLoopGroupWorkerSize = BootConstants.CPU_CORE * 2 + 1;
        tpeCore = 0;// REF284-4: 0 = not set (the modes CPU, IO and Mixed use processors x 2 + 1, VirtualThread the limit of BootConfig.DEFAULT_VIRTUAL_THREAD_MAX_SIZE), it was processors x 2 + 1: the limit of the requests of a virtual thread executor
        tpeMax = 0;// how many tasks running at the same time
        jsonParserTimeZone = TimeZone.getDefault();
    }

    @Override
    public void shutdown() {
        if (bizExecutorOwnedByServer) {
            // REF284-M5: the HTTP server drains the requests that are in progress and shuts the pool down when they are answered; a pool that is shut down here, while the server runs, rejects the requests that are
            // still coming on the connections that are open. REF284-R3M1: the shutdown of the process runs this after the servers drained (the RESOURCES phase), it was a hook that ran at the same time as the server
            return;
        }
        shutdownBizExecutor();
    }

    /**
     * REF284-M5: the HTTP server shuts the business executor down itself, after it drained the requests: {@link #shutdown()} does not, while this is set
     */
    public void setBizExecutorOwnedByServer(boolean owned) {
        this.bizExecutorOwnedByServer = owned;
    }

    public void shutdownBizExecutor() {
        shutdownExecutor("tpe", tpe);
    }

    private volatile boolean bizExecutorOwnedByServer;

    //1. NIO Network Listeners
    @ConfigHeader(title = "1. NIO Network Listeners",
            format = "ip1:port1, ip2:port2, ..., ipN:portN",
            example = "192.168.1.10:8311, 127.0.0.1:8311, 0.0.0.0:8311")
    @Config(key = ID + ".bindings", predefinedValue = "0.0.0.0:8211, 0.0.0.0:8311", required = true)
    protected volatile List<InetSocketAddress> bindingAddresses;
    @Config(key = ID + ".autostart", defaultValue = "true")
    protected volatile boolean autoStart = true;
    @Config(key = ID + ".idleEventMonitor.thresholdSeconds", defaultValue = "61", desc = "Idle timeout threshold in seconds before triggering an idle event (AppLifecycleHandler.onIdle(IdleEventMonitor idleEventMonitor)) when no incoming HTTP requests are received.")
    protected volatile int idleThresholdSeconds;

    @Config(key = ID + ".defaultRequiredHealthChecks", format = "Leave blank or comment out | REQUIRE_ALL | @HealthCheck.name1, @HealthCheck.name2, ..., @HealthCheck.nameN",
            desc = "(restart required on change) This configuration can be overridden at code level by @Controller service methods or class with @RequiresHealthCheck annotation:\nLeave blank or comment out (default, ping response 200 OK even if any @HealthCheck fails),\nor REQUIRE_ALL (If any class annotated with @HealthCheck fails the check, ping response 502 Bad Gateway),\nor a list of @HealthCheck.name in CSV format (If any listed @HealthCheck fails the check, ping response 502 Bad Gateway)")
    protected volatile Set<String> defaultRequiredHealthChecks;

    protected volatile HealthMonitor.EmptyHealthCheckPolicy emptyHealthCheckPolicy = HealthMonitor.EmptyHealthCheckPolicy.REQUIRE_NONE;

    @Config(key = ID + ".ping.sync.PauseStatus", defaultValue = "true", desc = "Ping response status is synced with PAUSE status")
    protected volatile boolean pingSyncPauseStatus;
    @Config(key = ID + ".ping.sync.showRootCause", defaultValue = "false",
            desc = "Ping response with the whole error: the descriptions (host names and exception messages of the failed health checks, for a paused service the lock code of the pause), causes and internal info. "
                    + "This may expose internal info to external caller, do not turn it on for a ping URL that clients outside your network can reach. "
                    + "REF283-V6-06: with false (default) the response of a failing health check or a paused service still has, by design, the errorCode, the errorTag (the name of the failed health check) "
                    + "and affectedServices (the routes that need it) for load balancers and operators. The ping URL is answered without a token and without " + ID + ".filter.*: restrict it to the load balancer and the management network")
    protected volatile boolean pingSyncShowRootCause;

    //2. NIO Security
    public static final String KEY_kmf_key = ID + ".ssl.KeyStore";
    protected static final String KEY_kmf_StorePwdKey = ID + ".ssl.KeyStorePwd";
    protected static final String KEY_kmf_AliasKey = ID + ".ssl.KeyAlias";
    protected static final String KEY_kmf_AliasPwdKey = ID + ".ssl.KeyPwd";

    @JsonIgnore
    @ConfigHeader(title = "2.1 NIO Security - TLS")
    @Config(key = KEY_kmf_key, StorePwdKey = KEY_kmf_StorePwdKey, AliasKey = KEY_kmf_AliasKey, AliasPwdKey = KEY_kmf_AliasPwdKey,
            desc = DESC_KMF_SERVER,
            callbackMethodName4Dump = "generateTemplate_keystore")
    protected volatile KeyManagerFactory kmf = null;

    protected void generateTemplate_keystore(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_kmf_key, currentValues, FILENAME_KEYSTORE, sb);
        appendCurrentValue(KEY_kmf_StorePwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        appendCurrentValue(KEY_kmf_AliasKey, currentValues, "server1_2048.jexpress.org", sb);
        appendCurrentValue(KEY_kmf_AliasPwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        generateTemplate = true;
    }

    protected static final String KEY_tmf_key = ID + ".ssl.TrustStore";
    protected static final String KEY_tmf_StorePwdKey = ID + ".ssl.TrustStorePwd";
    @Config(key = KEY_tmf_key, StorePwdKey = KEY_tmf_StorePwdKey, //callbackMethodName4Dump = "generateTemplate_truststore",
            desc = DESC_TMF_SERVER)
    @JsonIgnore
    protected volatile TrustManagerFactory tmf = null;

    //    protected void generateTemplate_truststore(StringBuilder sb) {
//        sb.append(KEY_tmf_key + "="+FILENAME_TRUSTSTORE_4SERVER + BootConstant.BR);
//        sb.append(KEY_tmf_StorePwdKey + DEFAULT_DEC_VALUE);
//        generateTemplate = true;
//    }
    @Config(key = ID + ".ssl.VerifyCertificateHost", defaultValue = "true")
    protected volatile boolean verifyCertificateHost = true;

    @Config(key = ID + ".ssl.Provider", defaultValue = "JDK", desc = "ssl provider: JDK (default since JCK 25.0.5+), OPENSSL (JDK 21 and earlier), OPENSSL_REFCNT (OPENSSL requires netty-tcnative)")
    protected volatile SslProvider sslProvider = SslProvider.JDK;

    // REF283-3.P1
    @Config(key = ID + ".ssl.Protocols", defaultValue = SslUtil.DEFAULT_PROTOCOLS, desc = DESC_TLS_PROTOCOL)
    protected String[] tlsProtocols = SslUtil.DEFAULT_PROTOCOLS.split(",\\s*");

    @Config(key = ID + ".ssl.CipherSuites", // REF283-11
            desc = SslUtil.CIPHER_SUITES_DESC)
    protected String[] tlsCipherSuites;

    // REF283-3.P1
    @Config(key = ID + ".ssl.Groups", defaultValue = "X25519MLKEM768, X25519, secp256r1, secp384r1", desc = SslUtil.DEFAULT_TLS_GROUPS_DESC)
    protected String[] tlsGroups = {"X25519MLKEM768", "X25519", "secp256r1", "secp384r1"};

    // REF283-3.P1
    @Config(key = ID + ".ssl.SessionTimeoutSeconds", defaultValue = "0",
            desc = "TLS session cache lifetime in seconds, limits how long a session can be resumed without a new key exchange.\n"
                    + "0 = use the SSL library default (OPENSSL/BoringSSL: 300, JDK: 86400). REF284-minor2: must not be negative")
    protected long tlsSessionTimeoutSeconds = 0;

    @ConfigHeader(title = "2.2 NIO Security - Filter")
    @Config(key = ID + ".filter.CallerAddress.option", defaultValue = "HostAddress", desc = "Filters the caller's network address by type.\n" +
            "Valid values (select only one) = String, HostString, HostName, AddressString, HostAddress, AddrHostName, CanonicalHostName\n" +
            "REF284-R3Minor4: the text of the address that the host name and the regex: entries of the whitelist and the blacklist are compared with. HostAddress (default) is the plain IP address, e.g. 10.0.0.5\n" +
            "(an IPv6 address in its full form, 2001:db8:0:0:0:0:0:1), String is InetSocketAddress.toString(), e.g. /10.0.0.5:54321. HostName, AddrHostName and CanonicalHostName look the name of the caller up\n" +
            "in the DNS (a host name entry needs one of them), they are applied when the request is processed. The IP address and the network entries do not depend on it.")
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

    @Config(key = ID + ".filter.Request.Whitelist", desc = "Http Request whitelist in CSV format", format = "CSV of regex patterns that must match the whole Method+Path (REF283-19.3)", example = "POST/myservice1/.* , GET/service1/action1/ , (GET|POST)/service1/action2")
    protected volatile Set<String> requestFilterWhitelist;
    @Config(key = ID + ".filter.Request.Blacklist", desc = "Http Request blacklist in CSV format", format = "CSV of regex patterns that are found anywhere in Method+Path", example = "^POST/myservice2/.* , ^DELETE/service2/action1/ , /service2/action2")
    protected volatile Set<String> requestFilterBlacklist;

    //2.3 connections
    @ConfigHeader(title = "2.3 NIO Security - Connections")
    @Config(key = ID + ".MaxConnections", defaultValue = "" + DEFAULT_MAX_CONNECTIONS,
            desc = "REF284-M2: the most connections that this server has open at the same time (all the bindings together), a connection above the limit is closed at once, before the TLS handshake, "
                    + "0 = unlimited (not recommended: every connection holds a file descriptor and memory, an attacker that opens connections without sending anything uses them all up). "
                    + "Keep it below the open file limit of the process (ulimit -n)")
    protected volatile int maxConnections = DEFAULT_MAX_CONNECTIONS;

    @Config(key = ID + ".MaxConnectionsPerAddress", defaultValue = "0",
            desc = "REF284-M2: the most connections that one client address (an IPv6 client counts by its /64 network) may have open at the same time, 0 = unlimited (default). "
                    + "Set it when clients reach this server directly, so that one address can not use up " + ID + ".MaxConnections. "
                    + "Leave 0 when all the connections come from a few addresses: behind a load balancer or a reverse proxy the address of every client is the address of the proxy, behind a NAT many clients share one")
    protected volatile int maxConnectionsPerAddress = 0;

    //3.1 Socket api
    @ConfigHeader(title = "3.1 Socket api")
    @Config(key = ID + ".socket.SO_REUSEADDR", defaultValue = "true")
    protected volatile boolean soReuseAddr = true;

    @Config(key = ID + ".socket.SO_REUSEPORT", defaultValue = "false",
            desc = "REF284-minor5: Linux (epoll) only, the other transports ignore it. false (default): one process listens on an address and port, a second instance that is started on it stops with an address in use error. "
                    + "true: several processes can listen on the same address and port, the kernel spreads the new connections between them, so a new version can start before the old one stops (all of them need it, and run as the same user). "
                    + "Mind that with true a second instance, started by mistake, takes its share of the traffic without a word")
    protected volatile boolean soReusePort = false;

    @Config(key = ID + ".socket.SO_KEEPALIVE", defaultValue = "true")
    protected volatile boolean soKeepAlive = true;

    @Config(key = ID + ".socket.TCP_NODELAY", defaultValue = "true")
    protected volatile boolean soTcpNodelay = true;

    @Config(key = ID + ".socket.SO_LINGER", defaultValue = "-1")
    protected volatile int soLinger = -1;

    //3.2 Socket Performance
    @ConfigHeader(title = "3.2 Socket Performance")

    @Config(key = ID + ".ssl.HandshakeTimeoutSeconds", defaultValue = "" + DEFAULT_SSL_HANDSHAKE_TIMEOUT_SECONDS,
            desc = "The time a client has to finish the TLS handshake, a connection that does not is closed, 0 = no limit (not recommended). "
                    + "REF284-M2: this key was read but never applied (the default of Netty, 10 seconds, was in effect whatever it said, the documented default was 30); now it is, and its default is 10")
    protected volatile int sslHandshakeTimeoutSeconds = DEFAULT_SSL_HANDSHAKE_TIMEOUT_SECONDS;

    @Config(key = ID + ".ssl.HandshakeExecutor.Size", defaultValue = "0",
            desc = "REF284-M2: the number of threads that compute the TLS handshakes (the private key signature and the key exchange cost 1 to 5 ms of CPU for each of them): they were computed on the event loop, "
                    + "so a flood of handshakes stopped the connections that were already open. 0 = half of the available processors (at least 1). Restart required on change")
    protected volatile int sslHandshakeExecutorSize = 0;

    @Config(key = ID + ".socket.SO_BACKLOG", defaultValue = "1024",
            desc = "The connections that wait to be accepted (the operating system caps it, on Linux with net.core.somaxconn). REF284-minor2: must not be negative")
    protected volatile int soBacklog = 1024;

    @Config(key = ID + ".socket.SO_RCVBUF", defaultValue = "1048576",
            desc = "cat /proc/sys/net/ipv4/tcp_rmem (max 1024k). REF284-minor2: must be positive")
    protected volatile int soRcvBuf = 1048576;

    @Config(key = ID + ".socket.SO_SNDBUF", defaultValue = "1048576",
            desc = "cat /proc/sys/net/ipv4/tcp_smem (max 1024k). REF284-minor2: must be positive")
    protected volatile int soSndBuf = 1048576;

    @Config(key = ID + ".socket.WRITE_BUFFER_LOW_WATER_MARK", defaultValue = "" + DEFAULT_WRITE_BUFFER_LOW_WATER_MARK,
            desc = "REF284-C3: Channel.isWritable() turns true again when what a connection still has to write falls below this number of bytes (see " + ID + ".socket.WRITE_BUFFER_HIGH_WATER_MARK)")
    protected volatile int soWriteBufferLowWaterMark = DEFAULT_WRITE_BUFFER_LOW_WATER_MARK;

    @Config(key = ID + ".socket.WRITE_BUFFER_HIGH_WATER_MARK", defaultValue = "" + DEFAULT_WRITE_BUFFER_HIGH_WATER_MARK,
            desc = "REF284-C3: Channel.isWritable() turns false when what a connection still has to write is above this number of bytes, the client does not read as fast as the server writes. "
                    + "The framework stops a large file or stream while the channel is not writable; a handler that pushes messages (WebSocket) must check Channel.isWritable() before it writes, "
                    + "a message that is written to a client that does not read stays in the memory of the server")
    protected volatile int soWriteBufferHighWaterMark = DEFAULT_WRITE_BUFFER_HIGH_WATER_MARK;

    @Config(key = ID + ".HttpObjectAggregator.maxContentLength", defaultValue = "65536",
            desc = "The largest request body in bytes, default - 64kb: a larger request is answered with 413 (Request Entity Too Large). 0 = no request body is accepted. "
                    + "REF284-minor2: must not be negative, a value that Netty rejects fails the load of the cfg file, it used to fail every connection")
    protected volatile int httpObjectAggregatorMaxContentLength = 65536;

    //4.1 Netty api
    @ConfigHeader(title = "4.1 Netty api")

    @Config(key = ID + ".multiplexer", defaultValue = "AVAILABLE")
    protected volatile IoMultiplexer multiplexer = IoMultiplexer.AVAILABLE;

    @Config(key = ID + ".httpServerCodec.MaxInitialLineLength", defaultValue = "8192",
            desc = "The longest request line (method, URI and version) in bytes, a longer one is rejected. REF284-minor2: must be positive, the load of the cfg file fails otherwise (the server used to start, and close every connection)")
    protected volatile int httpServerCodec_MaxInitialLineLength = 8192;

    @Config(key = ID + ".httpServerCodec.MaxHeaderSize", defaultValue = "8192",
            desc = "The largest size of all the request headers together in bytes, a larger one is rejected. REF284-minor2: must be positive")
    protected volatile int httpServerCodec_MaxHeaderSize = 8192;

    @Config(key = ID + ".httpServerCodec.MaxChunkSize", defaultValue = "5242880",
            desc = "The largest chunk of a request body that the HTTP codec hands over in bytes (the request body that is accepted is limited by " + ID + ".HttpObjectAggregator.maxContentLength). REF284-minor2: must be positive")
    protected volatile int httpServerCodec_MaxChunkSize = 5242880;

    @ConfigHeader(title = "4.2 Netty Performance - NIO and Biz Executor Pool")
    @Config(key = ID + ".EventLoopGroup.AcceptorSize", defaultValue = "0",
            desc = "AcceptorSize 0 = number of bindings. The acceptor threads are always platform threads (REF284-4). REF284-minor2: must not be negative")
    protected volatile int nioEventLoopGroupAcceptorSize = 0;

    @Config(key = ID + ".EventLoopGroup.WorkerSize", predefinedValue = "0",
            desc = "WorkerSize 0 = current computer/VM's available processors x 2 + 1. The worker (I/O event loop) threads are always platform threads (REF284-4). REF284-minor2: must not be negative")
    protected volatile int nioEventLoopGroupWorkerSize = BootConstants.CPU_CORE * 2 + 1;

    @Config(key = ID + ".BizExecutor.mode", defaultValue = "VirtualThread", desc = DESC_EXECUTOR_MODE)
    protected volatile ThreadingMode tpeThreadingMode = ThreadingMode.VirtualThread;

    @Config(key = ID + ".BizExecutor.CoreSize", predefinedValue = "0",
            desc = "When BizExecutor mode is CPU, IO and Mixed: CoreSize 0 = current computer/VM's available processors x 2 + 1\n"
                    + "When BizExecutor mode is VirtualThread: keep 0 (default), it is not used: a virtual thread is started for every request, there are no core threads and no idle thread (REF284-C2: a pool kept an idle thread for every request for 60 seconds, "
                    + "REF284-4: there is no pool). When MaxSize is 0 and CoreSize is above 0, CoreSize is the limit of the requests that are processed at the same time")
    protected volatile int tpeCore = 0;// REF284-4: 0 = not set

    @Config(key = ID + ".BizExecutor.MaxSize", predefinedValue = "" + DEFAULT_VIRTUAL_THREAD_MAX_SIZE,
            desc = "When BizExecutor mode is CPU, IO and Mixed: MaxSize 0 = current computer/VM's available processors x 2 + 1\n"
                    + "When BizExecutor mode is VirtualThread: the most requests that are processed at the same time (the permits of a Semaphore, the larger of CoreSize and MaxSize),\n0 = " + DEFAULT_VIRTUAL_THREAD_MAX_SIZE + ". A request above the limit is rejected at once with 429 Too Many Requests "
                    + "(REF284-C2: there was no limit).\nRaise it for a service that keeps thousands of requests open at the same time (long polling, slow downstream calls), and watch the memory that they hold")
    protected volatile int tpeMax = DEFAULT_VIRTUAL_THREAD_MAX_SIZE;// how many tasks running at the same time

    @Config(key = ID + ".BizExecutor.QueueSize", defaultValue = "" + DEFAULT_TPE_QUEUE,
            desc = "Only for CPU, IO and Mixed mode: the waiting list size when the pool is full, a request that does not fit in is rejected with 429 Too Many Requests (REF283-V5-08: it was unlimited, Integer.MAX_VALUE, so an overload piled up requests and their bodies in memory). "
                    + "0 or less = no waiting list. VirtualThread does not use it (REF284-4: it has no waiting list, a request above " + ID + ".BizExecutor.MaxSize is rejected)")
    protected volatile int tpeQueue = DEFAULT_TPE_QUEUE;// waiting list size when the pool is full

    @Config(key = ID + ".BizExecutor.KeepAliveSeconds", defaultValue = "60", desc = DESC_EXECUTOR_KEEP_ALIVE)
    protected volatile int tpeKeepAliveSeconds = 60;

    @Config(key = ID + ".BizExecutor.prestartAllCoreThreads", defaultValue = "false", desc = DESC_EXECUTOR_POOL_ONLY)
    protected boolean tpePrestartAllCoreThreads = false;

    @Config(key = ID + ".BizExecutor.allowCoreThreadTimeOut", defaultValue = "false", desc = DESC_EXECUTOR_POOL_ONLY)
    protected boolean tpeAllowCoreThreadTimeOut = false;

    @Config(key = ID + ".BizExecutor.RejectedRetryAfterSeconds", defaultValue = "" + DEFAULT_REJECTED_RETRY_AFTER_SECONDS,
            desc = "REF284-4: the Retry-After header (seconds) of the 429 Too Many Requests answer to a request that the business executor rejects because it is at its limit (VirtualThread: " + ID + ".BizExecutor.MaxSize, "
                    + "the other modes: the pool and its waiting list are full). 0 or less = no Retry-After header")
    protected volatile int tpeRejectedRetryAfterSeconds = DEFAULT_REJECTED_RETRY_AFTER_SECONDS;

    @Config(key = ID + ".BizExecutor.RejectedCloseConnection", defaultValue = "false",
            desc = "REF284-4: true = overload protection, the connection is closed after the 429 answer: the client has to reconnect, so it also has to pass " + ID + ".MaxConnections and the TLS handshake again, "
                    + "false = a keep-alive connection stays open after the 429 answer (a reconnect costs the overloaded server more than the 429 does). A connection that is not keep-alive is always closed")
    protected volatile boolean tpeRejectedCloseConnection = false;

    //4.2 Netty Performance - NIO and Biz Executor Pool
    protected ExecutorService tpe = null; // REF284-4: a BoundedVirtualThreadExecutor (VirtualThread), or a ThreadPoolExecutor of platform threads

    @Config(key = ID + ".BizExecutor.bizTimeoutWarnThresholdMs", defaultValue = "5000")
    protected volatile long bizTimeoutWarnThresholdMs = 5000L;

    @Config(key = ID + ".BizExecutor.TaskTimeoutSeconds", defaultValue = "" + DEFAULT_TASK_TIMEOUT_SECONDS,
            desc = DESC_EXECUTOR_TASK_TIMEOUT + ". The task is the processing of a request: a request that ends with an exception after the limit is answered 504 Gateway Timeout (the log of it is a warning, "
                    + "and no alert is e-mailed for every one of them). " + ID + ".BizExecutor.bizTimeoutWarnThresholdMs only raises the level of the log of a slow request, it does not interrupt anything")
    protected volatile int tpeTaskTimeoutSeconds = DEFAULT_TASK_TIMEOUT_SECONDS;

    //4.3 Netty Channel Handler
    @ConfigHeader(title = "4.3 Netty Channel Handler")
    @Config(key = ID + ".HttpIdleTimeoutSeconds", defaultValue = "" + DEFAULT_HTTP_IDLE_TIMEOUT_SECONDS,
            desc = "REF283-V5-08: a connection that has had no read, no write and no request in progress for this time (an idle keep-alive connection, a client that connects and sends nothing, or one that stops reading the response) is closed, 0 = never (not recommended). "
                    + "A request that is being processed, and a response that is being sent, keep the connection open. It does not apply to WebSocket connections.")
    protected volatile int httpIdleTimeoutSeconds = DEFAULT_HTTP_IDLE_TIMEOUT_SECONDS;

    @Config(key = ID + ".HttpRequestReadTimeoutSeconds", defaultValue = "" + DEFAULT_HTTP_REQUEST_READ_TIMEOUT_SECONDS,
            desc = "REF283-V6-04: the time a client has to send a request, counted from the first byte of it to the end of it (the header and the body). A client that sends a byte every few seconds (slowloris) is not idle, "
                    + "and kept its connection for ever; it is closed now. The time is extended by one second for every " + ID + ".HttpRequestReadMinBytesPerSecond bytes that arrive, so a client that sends at least that fast "
                    + "(a large upload) is never cut. 0 = no limit (not recommended). It does not apply to WebSocket connections.")
    protected volatile int httpRequestReadTimeoutSeconds = DEFAULT_HTTP_REQUEST_READ_TIMEOUT_SECONDS;

    @Config(key = ID + ".HttpRequestReadMinBytesPerSecond", defaultValue = "" + DEFAULT_HTTP_REQUEST_READ_MIN_BYTES_PER_SECOND,
            desc = "REF283-V6-04: the minimum speed of a client that sends a request, in bytes per second (see " + ID + ".HttpRequestReadTimeoutSeconds): the time to receive a request is extended by one second for this number of bytes. "
                    + "REF284-R3Minor7: the bytes of the head of a request, then the content of its body (the chunk sizes, the chunk extensions and the trailers of a chunked body do not count). "
                    + "0 = the time is not extended: a request, an upload too, has to be received within the time")
    protected volatile int httpRequestReadMinBytesPerSecond = DEFAULT_HTTP_REQUEST_READ_MIN_BYTES_PER_SECOND;

    @Config(key = ID + ".ResponseWriteTimeoutSeconds", defaultValue = "" + DEFAULT_RESPONSE_WRITE_TIMEOUT_SECONDS,
            desc = "REF284-C3: the time a client has to start reading what the server writes to it (a response, a chunk of a file, a WebSocket message): while the server has something that the client has not taken, the client has this time "
                    + "first (once, it is the grace period), then it has to take at least " + ID + ".ResponseWriteMinBytesPerSecond bytes for every second, a client that reads slower than that is closed, one that reads nothing after this time. "
                    + ID + ".HttpIdleTimeoutSeconds does not close a client that reads a few bytes every few seconds (slow read): it makes progress. 0 = no limit (not recommended). It also applies to WebSocket connections")
    protected volatile int responseWriteTimeoutSeconds = DEFAULT_RESPONSE_WRITE_TIMEOUT_SECONDS;

    @Config(key = ID + ".ResponseWriteMinBytesPerSecond", defaultValue = "" + DEFAULT_RESPONSE_WRITE_MIN_BYTES_PER_SECOND,
            desc = "REF284-C3: the minimum speed of a client that reads, in bytes per second (see " + ID + ".ResponseWriteTimeoutSeconds): the client has to take what the server wrote to it, from the moment that it did not take a write at once, "
                    + "by the time + bytes / this speed, otherwise the connection is closed. It does not depend on the size of the response: a client that reads at least this fast is never cut, however large the response is. "
                    + "A large write is written in pieces of 8 to 64 KB to see the progress of the client. "
                    + "0 = no minimum speed: every write has to be taken within the time (a client that reads a large response slowly is cut)")
    protected volatile int responseWriteMinBytesPerSecond = DEFAULT_RESPONSE_WRITE_MIN_BYTES_PER_SECOND;

    @Config(key = ID + ".HttpPipeliningMaxQueued", defaultValue = "" + DEFAULT_HTTP_PIPELINING_MAX_QUEUED,
            desc = "REF284-M3: a connection is served one request at a time, in the order of the requests (HTTP/1.1 pipelining: a client that sends the next request before it has the response of the previous one). "
                    + "The requests that arrive before the response of the previous one is written wait, this is the most that wait: a client that sends more is closed. 0 = no pipelining: such a client is closed. "
                    + "The connection stops reading while requests wait")
    protected volatile int httpPipeliningMaxQueued = DEFAULT_HTTP_PIPELINING_MAX_QUEUED;

    @Config(key = ID + ".HandlerExecutor.Size", defaultValue = "" + DEFAULT_HANDLER_EXECUTOR_SIZE,
            desc = "REF284-M1: the number of single-thread executors (virtual threads when " + ID + ".BizExecutor.mode=VirtualThread) on which the handlers that the application registers with "
                    + "@Service(type = ChannelHandlerType.FileUpload) and ChannelHandlerType.Business run, so that what they do (the disk, a database, a virus scan, a directory service) does not stop the other connections of the event loop. "
                    + "All the handlers of a connection run on the same one, in order. 0 = they run on the event loop of the channel (before REF284-M1 they all did, a handler that blocks then stops every connection of its event loop). "
                    + "A call that blocks still delays the connections that share its executor, so the more of them, the fewer connections are delayed. A connection whose executor is far behind is not read until it has caught up. Restart required on change")
    protected volatile int handlerExecutorSize = DEFAULT_HANDLER_EXECUTOR_SIZE;

    @Config(key = ID + ".ReaderIdleSeconds", defaultValue = "0",
            desc = "rec Idle enabled only when value > 0: a connection that did not receive any byte for this time is closed, even when its request is still being processed. It is meant for the heartbeat of non-HTTP socket clients, use "
                    + ID + ".HttpIdleTimeoutSeconds for HTTP")
    protected volatile int readerIdleSeconds = 0;

    @Config(key = ID + ".WriterIdleSeconds", defaultValue = "0",
            desc = "Sent Idle enabled only when value > 0. Keep 0 for HTTP and WebSocket: the heartbeat of this handler is the raw text 'ping', which is only meant for non-HTTP socket clients")
    protected volatile int writerIdleSeconds = 0;

    @Config(key = ID + ".health.InspectionIntervalSeconds", defaultValue = "5")
    protected volatile int healthInspectionIntervalSeconds = 5;

    @Config(key = ID + ".WebSocket.Compress", defaultValue = "true")
    protected volatile boolean webSocketCompress = true;

    @Config(key = ID + ".WebSocket.Compress.maxAllocation", defaultValue = "0",
            desc = "The maximum number of bytes allowed to be allocated when a single WebSocket data frame is decompressed (permessage-deflate), a larger frame closes the connection. "
                    + "REF283-V5-07: 0 (default) = the same as " + ID + ".WebSocket.maxFrameSize (it was unlimited, so a small compressed frame could inflate to gigabytes), use a larger value if your frames inflate more than that")
    protected volatile int maxCompressAllocation = 0;

    @Config(key = ID + ".WebSocket.AllowExtensions", defaultValue = "true")
    protected volatile boolean webSocketAllowExtensions = true;

    @Config(key = ID + ".WebSocket.maxFrameSize", defaultValue = "5242880")
    protected volatile int webSocketMaxFrameSize = 5242880;

    @Config(key = ID + ".WebSocket.AllowMaskMismatch", defaultValue = "false")
    protected volatile boolean webSocketAllowMaskMismatch = false;
    @Config(key = ID + ".WebSocket.CheckStartsWith", defaultValue = "true")
    protected volatile boolean webSocketCheckStartsWith = true;
    @Config(key = ID + ".WebSocket.DropPongFrames", defaultValue = "true")
    protected volatile boolean webSocketDropPongFrames = true;
    @Config(key = ID + ".WebSocket.HandshakeTimeoutMs", defaultValue = "10000")
    protected volatile long webSocketHandshakeTimeoutMs = 10000L;//io.netty.handler.codec.http.websocketx.WebSocketServerProtocolConfig.DEFAULT_HANDSHAKE_TIMEOUT_MILLIS;
    @Config(key = ID + ".WebSocket.STOMP.subprotocol", defaultValue = "v10.stomp, v11.stomp, v12.stomp")
    protected volatile String webSocketStompSubprotocol = "v10.stomp, v11.stomp, v12.stomp";

    @Config(key = ID + ".WebSocket.IdleTimeoutSeconds", defaultValue = "" + DEFAULT_WEBSOCKET_IDLE_TIMEOUT_SECONDS,
            desc = "REF284-M6: a WebSocket connection that has received nothing (no message, no Pong) for this time is closed (status 1001). The server sends a Ping when it has written nothing for half of this time, "
                    + "and a WebSocket peer answers it with a Pong by itself (browsers and the libraries do). It used to be that nothing closed a WebSocket whose peer was gone without a close until the TCP keep-alive of the "
                    + "kernel did (2 hours by default). 0 = never (not recommended)")
    protected volatile int webSocketIdleTimeoutSeconds = DEFAULT_WEBSOCKET_IDLE_TIMEOUT_SECONDS;

    @Config(key = ID + ".WebSocket.MaxLifetimeSeconds", defaultValue = "0",
            desc = "REF284-M6: the longest time a WebSocket connection stays open, then it is closed (status 1001) and the client connects again with a new one-time token, so what the caller may do is checked again: "
                    + "the WebSocket of a caller that logged out, or whose token was revoked or expired, is not open for ever. 0 = no limit (default)")
    protected volatile int webSocketMaxLifetimeSeconds = 0;

    @Config(key = ID + ".WebSocket.MaxConnectionsPerUser", defaultValue = "" + DEFAULT_WEBSOCKET_MAX_CONNECTIONS_PER_USER,
            desc = "REF284-M6: the most WebSocket connections that one caller may have open at the same time, a handshake above it is answered 429 (its one-time token is used up). A logged-in user could get one-time tokens "
                    + "and open connections until the server ran out of file descriptors. 0 = unlimited. A caller that has no id and no uid is not counted")
    protected volatile int webSocketMaxConnectionsPerUser = DEFAULT_WEBSOCKET_MAX_CONNECTIONS_PER_USER;

    // 4.4. Request/Response
    @ConfigHeader(title = "4.4. Request/Response ")
    @Config(key = ID + ".JAX-RS.deserialization.CaseInsensitive", defaultValue = "false")
    protected volatile boolean deserializationCaseInsensitive = false;
    @Config(key = ID + ".JAX-RS.deserialization.failOnUnknownProperties", defaultValue = "true")
    protected volatile boolean deserializationFailOnUnknownProperties = true;

    @Config(key = ID + ".JAX-RS.deserialization.autoBeanValidation", defaultValue = "true")
    protected volatile boolean deserializationAutoBeanValidation = true;

    @Config(key = ID + ".JAX-RS.serialization.IgnoreNull", defaultValue = "true")
    protected volatile boolean serializationIgnoreNull = true;
    @Config(key = ID + ".JAX-RS.serialization.IgnoreEmptyArray", defaultValue = "false")
    protected volatile boolean serializationIgnoreEmptyArray = false;
    @Config(key = ID + ".JAX-RS.serialization.Pretty", defaultValue = "false")
    protected volatile boolean serializationPretty = false;
    @Config(key = ID + ".JAX-RS.serialization.showRefInServiceError", defaultValue = "true")
    protected volatile boolean showRefInServiceError = true;

    @Config(key = ID + ".JAX-RS.jsonParser.TimeZone", desc = "The ID for a TimeZone, either an abbreviation such as \"UTC\", a full name such as \"America/Toronto\", or a custom ID such as \"GMT-8:00\", or \"system\" as system default timezone.", defaultValue = "system")
    protected TimeZone jsonParserTimeZone = TimeZone.getDefault();

    @Config(key = ID + ".default.response.Charset", desc = "Accept-Charset header is deprecated and no longer used by modern browsers,\nservers often default to a widely compatible encoding UTF-8 (for English/French only, like Canada set it to ISO-8859-1) or the resource's default encoding for better user experience.", defaultValue = "UTF-8")
    protected Charset defaultResponseCharset = StandardCharsets.UTF_8;

    // REF284-R3M1: 4.5 Graceful shutdown (nio.server.Shutdown.DelaySeconds, nio.server.Shutdown.TimeoutSeconds) is in boot.conf now, for every server of the process: shutdown.DelaySeconds, shutdown.TimeoutSeconds

    //5. IO Communication logging filter
    @ConfigHeader(title = "5. IO Communication logging filter")
    @Config(key = ID + ".verbose.filter.usertype", defaultValue = "ignore",
            desc = "5.1 caller filter\n"
                    + "valid value = id, uid, group, role, ignore")
    protected volatile VerboseTargetUserType filterUserType = VerboseTargetUserType.ignore;

    public enum VerboseTargetUserType {
        id, uid, group, role, ignore
    }

    protected static final String KEY_FILTER_USERTYPE_RANGE = ID + ".verbose.filter.usertype.range";
    @Config(key = KEY_FILTER_USERTYPE_RANGE,
            desc = "user range (when type=CallerId): N1 - N2 or N1, N2, ... , Nn\n"
                    + "user range (when type=CallerName): johndoe, janedoe")
    protected volatile String filterUserVaue;
    protected volatile Set<String> filterCallerNameSet;
    protected volatile Set<Long> filterCallerIdSet;
    protected volatile long filterCallerIdFrom;
    protected volatile long filterCallerIdTo;

    //5.2 error code filter
    public enum VerboseTargetCodeType {
        HttpStatusCode, ApplicationErrorCode, all, ignore
    }

    @Config(key = ID + ".verbose.filter.codetype", defaultValue = "all",
            desc = "valid value = HttpStatusCode, ApplicationErrorCode, all, ignore")
    protected volatile VerboseTargetCodeType filterCodeType = VerboseTargetCodeType.all;
    protected static final String KEY_FILTER_CODETYPE_RANGE = ID + ".verbose.filter.codetype.range";
    @Config(key = KEY_FILTER_CODETYPE_RANGE,
            desc = "5.2 error code filter\n"
                    + "code range: N1 - N2 or N1, N2, ... , Nn")
    protected volatile String filterCodeVaue;
    protected volatile Set<Long> filterCodeSet;
    protected volatile long filterCodeRangeFrom;
    protected volatile long filterCodeRangeTo;
    //5.3 verbose aspect
    @Config(key = ID + ".verbose.aspect.ReqHeader", defaultValue = "true")
    protected volatile boolean verboseReqHeader = true;
    @Config(key = ID + ".verbose.aspect.ReqContent", defaultValue = "true")
    protected volatile boolean verboseReqContent = true;
    @Config(key = ID + ".verbose.aspect.RespHeader", defaultValue = "true")
    protected volatile boolean verboseRespHeader = true;
    @Config(key = ID + ".verbose.aspect.RespContent", defaultValue = "true")
    protected volatile boolean verboseRespContent = true;

    //6. POI filter
    @ConfigHeader(title = "6. POI logging filter")
    @Config(key = ID + ".verbose.ServiceTimePOI.type", defaultValue = "all",
            desc = "valid value = filter, all, ignore")
    protected volatile VerboseTargetPOIType filterPOIType = VerboseTargetPOIType.all;

    public enum VerboseTargetPOIType {
        filter, all, ignore
    }

    @Config(key = ID + ".verbose.ServiceTimePOI.filter", defaultValue = "auth.begin, auth.end, db.begin, db.end",
            desc = "CSV format")
    protected volatile Set<String> filterPOISet;

    protected static final String HEADER_SERVER_RESPONSE = ID + ".DefaultResponseHttpHeaders.";

    //7. Web Server Mode
    @ConfigHeader(title = "7. Web Server Mode")
    @Config(key = ID + ".webserver.docroot", defaultValue = "docroot")
    protected volatile String docroot = "docroot";

    @Config(key = ID + ".webserver.docroot.errorPageFolderName", defaultValue = "errorpages")
    protected volatile String errorPageFolderName = "errorpages";

    @Config(key = ID + ".webserver.welcomePage", defaultValue = "index.html")
    protected volatile String welcomePage = "index.html";

    @Config(key = ID + ".webserver.tempupload", defaultValue = "temp/upload")
    protected volatile String tempUpload = "temp/upload";

    @Config(key = ID + ".webserver.upload.MaxConcurrent", defaultValue = "" + DEFAULT_UPLOAD_MAX_CONCURRENT,
            desc = "REF284-M8: the most uploads (multipart requests of a BootHttpFileUploadHandler) that are in progress at the same time, all the connections together. Every one of them holds a file in "
                    + ID + ".webserver.tempupload, of up to the size that the application allows for the caller, so this is also the most disk that the uploads can take. An upload above the limit is answered 429. 0 = unlimited")
    protected volatile int uploadMaxConcurrent = DEFAULT_UPLOAD_MAX_CONCURRENT;

    @Config(key = ID + ".webserver.upload.MaxConcurrentPerCaller", defaultValue = "" + DEFAULT_UPLOAD_MAX_CONCURRENT_PER_CALLER,
            desc = "REF284-R3Minor7: the most uploads in progress of one caller (its tenant and its uid, the caller that BootHttpFileUploadHandler.authenticate gives), within " + ID
                    + ".webserver.upload.MaxConcurrent: one caller can not take all the places (an upload keeps its place as long as it sends, however slowly). An upload above the limit is answered 429. 0 = unlimited")
    protected volatile int uploadMaxConcurrentPerCaller = DEFAULT_UPLOAD_MAX_CONCURRENT_PER_CALLER;

    @Config(key = ID + ".webserver.upload.MaxAttributeBytes", defaultValue = "" + DEFAULT_UPLOAD_MAX_ATTRIBUTE_BYTES,
            desc = "REF284-M8: the largest value of a form field of an upload (a part of the multipart request that is not the file), in bytes: a larger one is answered 413 at once. "
                    + "Only the file was measured, and the values of the form fields are read into the memory of the server, up to the size that the caller may upload. 0 = unlimited")
    protected volatile long uploadMaxAttributeBytes = DEFAULT_UPLOAD_MAX_ATTRIBUTE_BYTES;

    protected volatile boolean downloadMode;
    protected volatile File rootFolder;

    //8. Default NIO Response HTTP Headers
    @ConfigHeader(title = "8. Default Server Response HTTP Headers",
            desc = "put generic HTTP response headers here",
            format = HEADER_SERVER_RESPONSE + "<response_header_name>=<response_header_value>",
            example = HEADER_SERVER_RESPONSE + "Access-Control-Allow-Origin=https://www.summerboot.org\n"
                    + HEADER_SERVER_RESPONSE + "Access-Control-Allow-Headers=X-Requested-With, Content-Type, Origin, Authorization\n"
                    + HEADER_SERVER_RESPONSE + "Access-Control-Allow-Methods=PUT,GET,POST,DELETE,OPTIONS,PATCH\n"
                    + HEADER_SERVER_RESPONSE + "Access-Control-Allow-Credentials=false\n"
                    + HEADER_SERVER_RESPONSE + "Access-Control-Allow-Credentials=false\n"
                    + HEADER_SERVER_RESPONSE + "Access-Control-Max-Age=3600\n"
                    + HEADER_SERVER_RESPONSE + "Content-Security-Policy=default-src 'self';script-src 'self' www.google-analytics.com www.google.com www.gstatic. js.stripe.com ajax.cloudflare.com;style-src 'self' 'unsafe-inline' cdnjs.cloudflare.com;img-src 'self' www.google-analytics.com stats.g.doubleclick.net www.gstatic.com;font-src 'self' cdnjs.cloudflare.com fonts.gstatic.com;base-uri 'self';child-src www.google.com js.stripe.com;form-action 'self';frame-ancestors 'none';report-uri=\"https://www.summerboot.org/report-uri\"\n"
                    + HEADER_SERVER_RESPONSE + "X-XSS-Protection=1; mode=block\n"
                    + HEADER_SERVER_RESPONSE + "Strict-Transport-Security=max-age=31536000;includeSubDomains;preload\n"
                    + HEADER_SERVER_RESPONSE + "X-Frame-Options=sameorigin\n"
                    + HEADER_SERVER_RESPONSE + "Expect-CT=max-age=86400, enforce, report-uri=\"https://www.summerboot.org/report-uri\"\n"
                    + HEADER_SERVER_RESPONSE + "X-Content-Type-Options=nosniff\n"
                    + HEADER_SERVER_RESPONSE + "Feature-Policy=autoplay 'none';camera 'none' ",
            callbackMethodName4Dump = "generateTemplate_ResponseHeaders")
    protected HttpHeaders serverDefaultResponseHeaders;

    protected void generateTemplate_ResponseHeaders(StringBuilder sb, Properties currentValues) {
        if (!appendCurrentValue(HEADER_SERVER_RESPONSE, currentValues, sb)) {
            sb.append("#").append(HEADER_SERVER_RESPONSE).append("response_header_name=response_header_value" + BootConstants.BR);
        }
        generateTemplate = true;
    }

    public HttpHeaders getServerDefaultResponseHeaders() {
        return serverDefaultResponseHeaders;
    }

    /**
     * REF283-19.1: the header name is everything after the prefix. It used to be the third dot-separated part of the key, which is always
     * "DefaultResponseHttpHeaders" (the prefix has two dots), so no configured header (CSP, HSTS, X-Frame-Options, CORS, ...) was sent under its own name.
     * A blank name or value is skipped.
     */
    protected static HttpHeaders parseDefaultResponseHeaders(Properties props) {
        HttpHeaders headers = new DefaultHttpHeaders();
        for (String key : props.stringPropertyNames()) {
            if (!key.startsWith(HEADER_SERVER_RESPONSE)) {
                continue;
            }
            String headerName = key.substring(HEADER_SERVER_RESPONSE.length()).trim();
            String headerValue = props.getProperty(key);
            if (headerName.isEmpty() || StringUtils.isBlank(headerValue)) {
                continue;
            }
            headers.set(headerName, headerValue.trim());
        }
        return headers;
    }

    protected String docrootDir;
    protected String tempUploadDir;

    @Override
    protected void preLoad(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) {
        createIfNotExist(FILENAME_KEYSTORE, FILENAME_KEYSTORE);
        //createIfNotExist(FILENAME_TRUSTSTORE_4SERVER);
    }

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws Exception {
        if (isTLSEnabled() && kmf == null) {
            throw new IllegalStateException("NioConfig with TLS is enabled by assigning TLS protocols, but " + KEY_kmf_key + " for TLS/SSL configuration is not properly configured");
        }

        // REF284-R3Minor4: the entries of the caller address filter are parsed here, once: an IP address, a network, a host name or regex:<pattern> (it must match the whole address). They were texts that were
        // all compared as they are and as a regex, found anywhere in the address in the blacklist: the entry 1.2.3.4 blocked 11.2.3.4
        loadCallerAddressRules(isReal);
        if (requestFilterWhitelist != null) {
            for (String regex : requestFilterWhitelist) {
                SecurityUtil.matches("", regex);
            }
        }
        if (requestFilterBlacklist != null) {
            for (String regex : requestFilterBlacklist) {
                SecurityUtil.matches("", regex);
            }
        }

        if (defaultRequiredHealthChecks == null || defaultRequiredHealthChecks.isEmpty()) {
            emptyHealthCheckPolicy = HealthMonitor.EmptyHealthCheckPolicy.REQUIRE_NONE;
        } else {
            if (defaultRequiredHealthChecks.size() == 1) {
                String requiredHealthCheck = defaultRequiredHealthChecks.iterator().next();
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

        // 7. Web Server Mode
        rootFolder = cfgFile.getParentFile().getParentFile();
        docrootDir = null;
        docrootDir = rootFolder.getCanonicalPath() + File.separator + docroot;
        downloadMode = StringUtils.isBlank(welcomePage);
        tempUploadDir = null;
        tempUploadDir = rootFolder.getCanonicalPath() + File.separator + tempUpload;

        //8. Default NIO Response HTTP Headers
        serverDefaultResponseHeaders = parseDefaultResponseHeaders(props);

        //4.2 Netty Performance
        if (nioEventLoopGroupAcceptorSize < 0 || nioEventLoopGroupWorkerSize < 0) { // REF284-minor2: checked before the zeros are replaced by the defaults
            throw new IllegalArgumentException(ID + ".EventLoopGroup.AcceptorSize and " + ID + ".EventLoopGroup.WorkerSize must not be negative (0 = the default): " + nioEventLoopGroupAcceptorSize + ", " + nioEventLoopGroupWorkerSize);
        }
        if (nioEventLoopGroupAcceptorSize < 1) {
            nioEventLoopGroupAcceptorSize = bindingAddresses.size();
        }
        if (nioEventLoopGroupWorkerSize < 1) {
            nioEventLoopGroupWorkerSize = CPU_CORE * 2 + 1;
        }

        tpe = buildExecutor(tpe, "Netty-HTTP.Biz", tpeThreadingMode, // REF284-4
                tpeCore, tpeMax, tpeQueue, tpeKeepAliveSeconds, null,
                tpePrestartAllCoreThreads, tpeAllowCoreThreadTimeOut, false);
        applyTaskTimeout(tpe, ID + ".BizExecutor.TaskTimeoutSeconds", tpeTaskTimeoutSeconds, tpeThreadingMode); // REF284-NM1
        // REF283-V5-08
        if (httpIdleTimeoutSeconds < 0) {
            throw new IllegalArgumentException(ID + ".HttpIdleTimeoutSeconds must not be negative: " + httpIdleTimeoutSeconds);
        } else if (httpIdleTimeoutSeconds == 0) {
            warnAfterLoad("SECURITY WARNING: {}.HttpIdleTimeoutSeconds=0: an idle or stalled connection is never closed", ID);
        }
        // REF283-V6-04
        if (httpRequestReadTimeoutSeconds < 0 || httpRequestReadMinBytesPerSecond < 0) {
            throw new IllegalArgumentException(ID + ".HttpRequestReadTimeoutSeconds and " + ID + ".HttpRequestReadMinBytesPerSecond must not be negative: " + httpRequestReadTimeoutSeconds + ", " + httpRequestReadMinBytesPerSecond);
        } else if (httpRequestReadTimeoutSeconds == 0) {
            warnAfterLoad("SECURITY WARNING: {}.HttpRequestReadTimeoutSeconds=0: a client that sends a request very slowly (slowloris) keeps its connection for ever", ID);
        }
        // REF284-C3
        if (responseWriteTimeoutSeconds < 0 || responseWriteMinBytesPerSecond < 0) {
            throw new IllegalArgumentException(ID + ".ResponseWriteTimeoutSeconds and " + ID + ".ResponseWriteMinBytesPerSecond must not be negative: " + responseWriteTimeoutSeconds + ", " + responseWriteMinBytesPerSecond);
        } else if (responseWriteTimeoutSeconds == 0) {
            warnAfterLoad("SECURITY WARNING: {}.ResponseWriteTimeoutSeconds=0: a client that reads a response very slowly (slow read) keeps it, and its connection, in the memory of the server for ever", ID);
        }
        if (soWriteBufferLowWaterMark < 1 || soWriteBufferHighWaterMark < soWriteBufferLowWaterMark) {
            throw new IllegalArgumentException(ID + ".socket.WRITE_BUFFER_LOW_WATER_MARK must be positive and not above " + ID + ".socket.WRITE_BUFFER_HIGH_WATER_MARK: " + soWriteBufferLowWaterMark + ", " + soWriteBufferHighWaterMark);
        }
        // REF284-minor2: a value that Netty rejects fails the load, with the name of the key. It used to start the server and fail every connection (an exception in initChannel: the codec and the aggregator are built for each connection),
        // or, for a socket option, to log a warning for every connection that it is set on
        if (httpServerCodec_MaxInitialLineLength < 1 || httpServerCodec_MaxHeaderSize < 1 || httpServerCodec_MaxChunkSize < 1) {
            throw new IllegalArgumentException(ID + ".httpServerCodec.MaxInitialLineLength, " + ID + ".httpServerCodec.MaxHeaderSize and " + ID + ".httpServerCodec.MaxChunkSize must be positive: "
                    + httpServerCodec_MaxInitialLineLength + ", " + httpServerCodec_MaxHeaderSize + ", " + httpServerCodec_MaxChunkSize);
        }
        if (httpObjectAggregatorMaxContentLength < 0) {
            throw new IllegalArgumentException(ID + ".HttpObjectAggregator.maxContentLength must not be negative: " + httpObjectAggregatorMaxContentLength);
        }
        if (soBacklog < 0 || soRcvBuf < 1 || soSndBuf < 1) {
            throw new IllegalArgumentException(ID + ".socket.SO_BACKLOG must not be negative, " + ID + ".socket.SO_RCVBUF and " + ID + ".socket.SO_SNDBUF must be positive: " + soBacklog + ", " + soRcvBuf + ", " + soSndBuf);
        }
        if (tlsSessionTimeoutSeconds < 0) {
            throw new IllegalArgumentException(ID + ".ssl.SessionTimeoutSeconds must not be negative (0 = the default of the SSL library): " + tlsSessionTimeoutSeconds);
        }
        // REF284-M3
        if (httpPipeliningMaxQueued < 0) {
            throw new IllegalArgumentException(ID + ".HttpPipeliningMaxQueued must not be negative: " + httpPipeliningMaxQueued);
        }
        // REF284-M2
        if (maxConnections < 0 || maxConnectionsPerAddress < 0) {
            throw new IllegalArgumentException(ID + ".MaxConnections and " + ID + ".MaxConnectionsPerAddress must not be negative: " + maxConnections + ", " + maxConnectionsPerAddress);
        } else if (maxConnections == 0) {
            warnAfterLoad("SECURITY WARNING: {}.MaxConnections=0: the number of connections is unlimited, a client that opens connections without sending anything uses up the file descriptors and the memory of the server", ID);
        }
        if (sslHandshakeTimeoutSeconds < 0 || sslHandshakeExecutorSize < 0) {
            throw new IllegalArgumentException(ID + ".ssl.HandshakeTimeoutSeconds and " + ID + ".ssl.HandshakeExecutor.Size must not be negative: " + sslHandshakeTimeoutSeconds + ", " + sslHandshakeExecutorSize);
        } else if (sslHandshakeTimeoutSeconds == 0 && isTLSEnabled()) {
            warnAfterLoad("SECURITY WARNING: {}.ssl.HandshakeTimeoutSeconds=0: a client that does not finish the TLS handshake keeps its connection for ever", ID);
        }
        // REF284-M1, REF284-M8
        if (handlerExecutorSize < 0) {
            throw new IllegalArgumentException(ID + ".HandlerExecutor.Size must not be negative: " + handlerExecutorSize);
        }
        // REF284-M6
        if (webSocketIdleTimeoutSeconds < 0 || webSocketMaxLifetimeSeconds < 0 || webSocketMaxConnectionsPerUser < 0) {
            throw new IllegalArgumentException(ID + ".WebSocket.IdleTimeoutSeconds, " + ID + ".WebSocket.MaxLifetimeSeconds and " + ID + ".WebSocket.MaxConnectionsPerUser must not be negative: "
                    + webSocketIdleTimeoutSeconds + ", " + webSocketMaxLifetimeSeconds + ", " + webSocketMaxConnectionsPerUser);
        } else if (webSocketIdleTimeoutSeconds == 0) {
            warnAfterLoad("SECURITY WARNING: {}.WebSocket.IdleTimeoutSeconds=0: a WebSocket whose peer is gone without a close is never closed by the server", ID);
        }
        if (uploadMaxConcurrent < 0 || uploadMaxAttributeBytes < 0 || uploadMaxConcurrentPerCaller < 0) {
            throw new IllegalArgumentException(ID + ".webserver.upload.MaxConcurrent, " + ID + ".webserver.upload.MaxAttributeBytes and " + ID + ".webserver.upload.MaxConcurrentPerCaller must not be negative: "
                    + uploadMaxConcurrent + ", " + uploadMaxAttributeBytes + ", " + uploadMaxConcurrentPerCaller);
        } else if (uploadMaxConcurrent == 0) {
            warnAfterLoad("SECURITY WARNING: {}.webserver.upload.MaxConcurrent=0: the number of uploads in progress is unlimited, each of them holds a file on the disk, of up to the size that the application allows", ID);
        }
        if (tpeQueue == Integer.MAX_VALUE && tpeThreadingMode != ThreadingMode.VirtualThread) {
            warnAfterLoad("SECURITY WARNING: {}.BizExecutor.QueueSize is unlimited: an overload piles up requests in memory instead of rejecting them with 429", ID);
        }
        if (tpeThreadingMode == ThreadingMode.VirtualThread && virtualThreadLimit(tpeCore, tpeMax) >= Integer.MAX_VALUE) { // REF284-C2, REF284-4
            warnAfterLoad("SECURITY WARNING: {}.BizExecutor.MaxSize is unlimited: an overload starts a virtual thread (and holds a request, its body and its response) for every request instead of rejecting them with 429", ID);
        }
        BeanUtil.init(jsonParserTimeZone, deserializationFailOnUnknownProperties, deserializationCaseInsensitive, serializationPretty, serializationIgnoreEmptyArray, serializationIgnoreNull, showRefInServiceError);

        //5.1 caller filter
        switch (filterUserType) {
            case id:
                filterCallerIdSet = new HashSet<>();
                Long[] a = helper.getAsRangeLong(props, KEY_FILTER_USERTYPE_RANGE, filterCallerIdSet);
                if (a != null) {
                    filterCallerIdFrom = a[0];
                    filterCallerIdTo = a[1];
                    filterCallerIdSet = null;
                }
                break;
            case uid:
            case group:
            case role:
                String[] na = helper.getAsCSV(props, KEY_FILTER_USERTYPE_RANGE, null);
                filterCallerNameSet = new HashSet<>();
                filterCallerNameSet.addAll(Arrays.asList(na));
                break;
        }

        //5.2 error code filter
        switch (filterCodeType) {
            case HttpStatusCode:
            case ApplicationErrorCode:
                filterCodeSet = new HashSet<>();
                Long[] a = helper.getAsRangeLong(props, KEY_FILTER_CODETYPE_RANGE, filterCodeSet);
                if (a != null) {
                    filterCodeRangeFrom = a[0];
                    filterCodeRangeTo = a[1];
                    filterCodeSet = null;
                }
                break;
        }
    }

    public boolean isTLSEnabled() {
        return tlsProtocols != null && tlsProtocols.length > 0;
    }

    /**
     * REF284-4: the executor of the requests: a {@link org.summerboot.jexpress.util.concurrent.BoundedVirtualThreadExecutor} for the mode VirtualThread, a {@link java.util.concurrent.ThreadPoolExecutor} for CPU, IO and
     * Mixed. It was a {@code ThreadPoolExecutor} in every mode: the numbers of it are {@link org.summerboot.jexpress.util.concurrent.ExecutorStatus#of}.
     */
    public ExecutorService getBizExecutor() {
        return tpe;
    }

    public boolean isWebSocketCompress() {
        return webSocketCompress;
    }

    /**
     * REF283-V5-07: the limit of the decompressed size of a WebSocket frame, never unlimited (0 or less = the max frame size)
     */
    public int getMaxCompressAllocation() {
        return maxCompressAllocation > 0 ? maxCompressAllocation : webSocketMaxFrameSize;
    }

    public boolean isWebSocketAllowExtensions() {
        return webSocketAllowExtensions;
    }

    public int getWebSocketMaxFrameSize() {
        return webSocketMaxFrameSize;
    }

    public boolean isWebSocketAllowMaskMismatch() {
        return webSocketAllowMaskMismatch;
    }

    public boolean isWebSocketCheckStartsWith() {
        return webSocketCheckStartsWith;
    }

    public boolean isWebSocketDropPongFrames() {
        return webSocketDropPongFrames;
    }

    public long getWebSocketHandshakeTimeoutMs() {
        return webSocketHandshakeTimeoutMs;
    }

    public String getWebSocketStompSubprotocol() {
        return webSocketStompSubprotocol;
    }

    /**
     * REF284-M6: no message for this time closes a WebSocket connection, 0 = never
     */
    public int getWebSocketIdleTimeoutSeconds() {
        return webSocketIdleTimeoutSeconds;
    }

    /**
     * REF284-M6: the longest age of a WebSocket connection, 0 = no limit
     */
    public int getWebSocketMaxLifetimeSeconds() {
        return webSocketMaxLifetimeSeconds;
    }

    /**
     * REF284-M6: the most WebSocket connections of one caller, 0 = unlimited
     */
    public int getWebSocketMaxConnectionsPerUser() {
        return webSocketMaxConnectionsPerUser;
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

    public Set<String> getDefaultRequiredHealthChecks() {
        return defaultRequiredHealthChecks;
    }

    public HealthMonitor.EmptyHealthCheckPolicy getEmptyHealthCheckPolicy() {
        return emptyHealthCheckPolicy;
    }

    public boolean isPingSyncPauseStatus() {
        return pingSyncPauseStatus;
    }

    public boolean isPingSyncShowRootCause() {
        return pingSyncShowRootCause;
    }

    public KeyManagerFactory getKmf() {
        return kmf;
    }

    public TrustManagerFactory getTmf() {
        return tmf;
    }

    public boolean isVerifyCertificateHost() {
        return verifyCertificateHost;
    }

    public SslProvider getSslProvider() {
        return sslProvider;
    }

    public String[] getTlsProtocols() {
        return tlsProtocols;
    }

    public String[] getTlsCipherSuites() {
        return tlsCipherSuites;
    }

    public String[] getTlsGroups() {
        return tlsGroups;
    }

    public long getTlsSessionTimeoutSeconds() {
        return tlsSessionTimeoutSeconds;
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
     * @return the entries of {@code nio.server.filter.CallerAddress.Whitelist}, {@link CallerAddressRules#NONE} when there is none
     */
    public CallerAddressRules getCallerAddressFilterWhitelistRules() {
        return callerAddressFilterWhitelistRules;
    }

    /**
     * REF284-R3Minor4
     *
     * @return the entries of {@code nio.server.filter.CallerAddress.Blacklist}, {@link CallerAddressRules#NONE} when there is none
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

    public Set<String> getRequestFilterWhitelist() {
        return requestFilterWhitelist;
    }

    public Set<String> getRequestFilterBlacklist() {
        return requestFilterBlacklist;
    }

    public boolean isSoReuseAddr() {
        return soReuseAddr;
    }

    /**
     * REF284-minor5: false (default), a second instance can not listen on the address and port of the first one
     */
    public boolean isSoReusePort() {
        return soReusePort;
    }

    public boolean isSoKeepAlive() {
        return soKeepAlive;
    }

    public boolean isSoTcpNodelay() {
        return soTcpNodelay;
    }

    public int getSoLinger() {
        return soLinger;
    }

    public int getSslHandshakeTimeoutSeconds() {
        return sslHandshakeTimeoutSeconds;
    }

    /**
     * REF284-M2: 0 = half of the available processors
     */
    public int getSslHandshakeExecutorSize() {
        return sslHandshakeExecutorSize;
    }

    /**
     * REF284-M2: 0 = unlimited
     */
    public int getMaxConnections() {
        return maxConnections;
    }

    /**
     * REF284-M2: 0 = unlimited
     */
    public int getMaxConnectionsPerAddress() {
        return maxConnectionsPerAddress;
    }

    /**
     * REF284-C3
     */
    public int getSoWriteBufferLowWaterMark() {
        return soWriteBufferLowWaterMark;
    }

    /**
     * REF284-C3
     */
    public int getSoWriteBufferHighWaterMark() {
        return soWriteBufferHighWaterMark;
    }

    public int getSoBacklog() {
        return soBacklog;
    }

    public int getSoRcvBuf() {
        return soRcvBuf;
    }

    public int getSoSndBuf() {
        return soSndBuf;
    }

    public int getHttpObjectAggregatorMaxContentLength() {
        return httpObjectAggregatorMaxContentLength;
    }

    public IoMultiplexer getMultiplexer() {
        return multiplexer;
    }

    public int getHttpServerCodec_MaxInitialLineLength() {
        return httpServerCodec_MaxInitialLineLength;
    }

    public int getHttpServerCodec_MaxHeaderSize() {
        return httpServerCodec_MaxHeaderSize;
    }

    public int getHttpServerCodec_MaxChunkSize() {
        return httpServerCodec_MaxChunkSize;
    }

    public int getNioEventLoopGroupAcceptorSize() {
        return nioEventLoopGroupAcceptorSize;
    }

    public int getNioEventLoopGroupWorkerSize() {
        return nioEventLoopGroupWorkerSize;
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
     * REF284-NM1: the longest time that a request may be processed (VirtualThread only), 0 = no limit
     */
    public int getTpeTaskTimeoutSeconds() {
        return tpeTaskTimeoutSeconds;
    }

    /**
     * REF284-4: the Retry-After (seconds) of the 429 answer of a request that the business executor rejected, 0 or less = none
     */
    public int getTpeRejectedRetryAfterSeconds() {
        return tpeRejectedRetryAfterSeconds;
    }

    /**
     * REF284-4: true = the connection is closed after the 429 answer of a request that the business executor rejected
     */
    public boolean isTpeRejectedCloseConnection() {
        return tpeRejectedCloseConnection;
    }

    public boolean isTpePrestartAllCoreThreads() {
        return tpePrestartAllCoreThreads;
    }

    public boolean isTpeAllowCoreThreadTimeOut() {
        return tpeAllowCoreThreadTimeOut;
    }

    public long getBizTimeoutWarnThresholdMs() {
        return bizTimeoutWarnThresholdMs;
    }

    public int getReaderIdleSeconds() {
        return readerIdleSeconds;
    }

    /**
     * REF283-V5-08
     */
    public int getHttpIdleTimeoutSeconds() {
        return httpIdleTimeoutSeconds;
    }

    public int getHttpRequestReadTimeoutSeconds() { // REF283-V6-04
        return httpRequestReadTimeoutSeconds;
    }

    public int getHttpRequestReadMinBytesPerSecond() { // REF283-V6-04
        return httpRequestReadMinBytesPerSecond;
    }

    /**
     * REF284-C3: 0 = no limit
     */
    public int getResponseWriteTimeoutSeconds() {
        return responseWriteTimeoutSeconds;
    }

    /**
     * REF284-C3: 0 = no minimum speed, a write has to be taken within {@link #getResponseWriteTimeoutSeconds()}
     */
    public int getResponseWriteMinBytesPerSecond() {
        return responseWriteMinBytesPerSecond;
    }

    /**
     * REF284-M3: 0 = no pipelining
     */
    public int getHttpPipeliningMaxQueued() {
        return httpPipeliningMaxQueued;
    }

    /**
     * REF284-M1: the number of executors for the handlers of the application, 0 = the event loop
     */
    public int getHandlerExecutorSize() {
        return handlerExecutorSize;
    }

    public int getWriterIdleSeconds() {
        return writerIdleSeconds;
    }

    public int getHealthInspectionIntervalSeconds() {
        return healthInspectionIntervalSeconds;
    }

    public boolean isDeserializationCaseInsensitive() {
        return deserializationCaseInsensitive;
    }

    public boolean isDeserializationFailOnUnknownProperties() {
        return deserializationFailOnUnknownProperties;
    }

    public boolean isDeserializationAutoBeanValidation() {
        return deserializationAutoBeanValidation;
    }

    public TimeZone getJsonParserTimeZone() {
        return jsonParserTimeZone;
    }

    public Charset getDefaultResponseCharset() {
        return defaultResponseCharset;
    }

    public boolean isSerializationIgnoreNull() {
        return serializationIgnoreNull;
    }

    public boolean isSerializationPretty() {
        return serializationPretty;
    }

    public boolean isShowRefInServiceError() {
        return showRefInServiceError;
    }

    public VerboseTargetUserType getFilterUserType() {
        return filterUserType;
    }

    public Set<String> getFilterCallerNameSet() {
        return filterCallerNameSet;
    }

    public Set<Long> getFilterCallerIdSet() {
        return filterCallerIdSet;
    }

    public long getFilterCallerIdFrom() {
        return filterCallerIdFrom;
    }

    public long getFilterCallerIdTo() {
        return filterCallerIdTo;
    }

    public VerboseTargetCodeType getFilterCodeType() {
        return filterCodeType;
    }

    public Set<Long> getFilterCodeSet() {
        return filterCodeSet;
    }

    public long getFilterCodeRangeFrom() {
        return filterCodeRangeFrom;
    }

    public long getFilterCodeRangeTo() {
        return filterCodeRangeTo;
    }

    public boolean isVerboseReqHeader() {
        return verboseReqHeader;
    }

    public boolean isVerboseReqContent() {
        return verboseReqContent;
    }

    public boolean isVerboseRespHeader() {
        return verboseRespHeader;
    }

    public boolean isVerboseRespContent() {
        return verboseRespContent;
    }

    public VerboseTargetPOIType getFilterPOIType() {
        return filterPOIType;
    }

    public Set<String> getFilterPOISet() {
        return filterPOISet;
    }

    public File getRootFolder() {
        return rootFolder;
    }

    public String getDocrootDir() {
        return docrootDir;
    }

    public String getErrorPageFolderName() {
        return errorPageFolderName;
    }

    public String getWelcomePage() {
        return welcomePage;
    }

    public boolean isDownloadMode() {
        return downloadMode;
    }

    public String getTempUploadDir() {
        return tempUploadDir;
    }

    /**
     * REF284-M8: the most uploads in progress at the same time, 0 = unlimited
     */
    public int getUploadMaxConcurrent() {
        return uploadMaxConcurrent;
    }

    /**
     * REF284-R3Minor7: the most uploads in progress of one caller, 0 = unlimited
     */
    public int getUploadMaxConcurrentPerCaller() {
        return uploadMaxConcurrentPerCaller;
    }

    /**
     * REF284-M8: the largest value of a form field of an upload, in bytes, 0 = unlimited
     */
    public long getUploadMaxAttributeBytes() {
        return uploadMaxAttributeBytes;
    }
}

