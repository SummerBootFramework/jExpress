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
import java.util.concurrent.ThreadPoolExecutor;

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
        //p = null;
        String t = generateTemplate(NioConfig.class, p);
        System.out.println(t);
    }

    public static final NioConfig cfg = new NioConfig();

    protected final static String ID = "nio.server";

    // REF283-V5-08
    protected static final int DEFAULT_TPE_QUEUE = 1000;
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

    protected NioConfig() {
    }

    @Override
    protected void reset() {
        nioEventLoopGroupWorkerSize = BootConstants.CPU_CORE * 2 + 1;
        tpeCore = BootConstants.CPU_CORE * 2 + 1;// how many tasks running at the same time
        tpeMax = BootConstants.CPU_CORE * 2 + 1;// how many tasks running at the same time
        jsonParserTimeZone = TimeZone.getDefault();
    }

    @Override
    public void shutdown() {
        String tn = Thread.currentThread().getName();
        if (tpe != null && !tpe.isShutdown()) {
            System.out.println(tn + ": shutdown tpe");
            tpe.shutdown();
        }
    }

    //1. NIO Network Listeners
    @ConfigHeader(title = "1. NIO Network Listeners",
            format = "ip1:port1, ip2:port2, ..., ipN:portN",
            example = "192.168.1.10:8311, 127.0.0.1:8311, 0.0.0.0:8311")
    @Config(key = ID + ".bindings", predefinedValue = "0.0.0.0:8211, 0.0.0.0:8311", required = true)
    protected volatile List<InetSocketAddress> bindingAddresses;
    @Config(key = ID + ".autostart", defaultValue = "true")
    protected volatile boolean autoStart = true;
    @Config(key = ID + ".idleEventMonitor.threshold.second", defaultValue = "61", desc = "Idle timeout threshold in seconds before triggering an idle event (AppLifecycleHandler.onIdle(IdleEventMonitor idleEventMonitor)) when no incoming HTTP requests are received.")
    protected volatile int idleThresholdSecond;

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
    @Config(key = ID + ".ssl.SessionTimeout.second", defaultValue = "0",
            desc = "TLS session cache lifetime in seconds, limits how long a session can be resumed without a new key exchange.\n"
                    + "0 = use the SSL library default (OPENSSL/BoringSSL: 300, JDK: 86400).")
    protected long tlsSessionTimeoutSeconds = 0;

    @ConfigHeader(title = "2.2 NIO Security - Filter")
    @Config(key = ID + ".filter.CallerAddress.option", defaultValue = "HostAddress", desc = "Filters the caller's network address by type.\n" +
            "Valid values (select only one) = String, HostString, HostName, AddressString, HostAddress, AddrHostName, CanonicalHostName\n" +
            "HostAddress (default) is the plain IP address, e.g. 10.0.0.5. String is InetSocketAddress.toString(), e.g. /10.0.0.5:54321, then a whitelist entry must match all of it (REF283-19.3).")
    protected volatile GeoIpUtil.CallerAddressFilterOption CallerAddressFilterOption = GeoIpUtil.CallerAddressFilterOption.HostAddress;
    @Config(key = ID + ".filter.CallerAddress.Whitelist", desc = "Caller network addr whitelist in CSV format of fixed values or regex patterns that must match the whole address (REF283-19.3), example: 127.0.0.1, 192\\\\.168\\\\.1\\\\..*")
    protected volatile Set<String> callerAddressFilterWhitelist;
    @Config(key = ID + ".filter.CallerAddress.Blacklist", desc = "Caller network addr blacklist in CSV format of fixed values or regex patterns that are found anywhere in the address, example: 10.1.1.40, 192\\\\.168\\\\.2\\\\.")
    protected volatile Set<String> callerAddressFilterBlacklist;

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

    @Config(key = ID + ".socket.SO_KEEPALIVE", defaultValue = "true")
    protected volatile boolean soKeepAlive = true;

    @Config(key = ID + ".socket.TCP_NODELAY", defaultValue = "true")
    protected volatile boolean soTcpNodelay = true;

    @Config(key = ID + ".socket.SO_LINGER", defaultValue = "-1")
    protected volatile int soLinger = -1;

    //3.2 Socket Performance
    @ConfigHeader(title = "3.2 Socket Performance")

    @Config(key = ID + ".ssl.HandshakeTimeout.second", defaultValue = "" + DEFAULT_SSL_HANDSHAKE_TIMEOUT_SECONDS,
            desc = "The time a client has to finish the TLS handshake, a connection that does not is closed, 0 = no limit (not recommended). "
                    + "REF284-M2: this key was read but never applied (the default of Netty, 10 seconds, was in effect whatever it said, the documented default was 30); now it is, and its default is 10")
    protected volatile int sslHandshakeTimeoutSeconds = DEFAULT_SSL_HANDSHAKE_TIMEOUT_SECONDS;

    @Config(key = ID + ".ssl.HandshakeExecutor.Size", defaultValue = "0",
            desc = "REF284-M2: the number of threads that compute the TLS handshakes (the private key signature and the key exchange cost 1 to 5 ms of CPU for each of them): they were computed on the event loop, "
                    + "so a flood of handshakes stopped the connections that were already open. 0 = half of the available processors (at least 1). Restart required on change")
    protected volatile int sslHandshakeExecutorSize = 0;

    @Config(key = ID + ".socket.CONNECT_TIMEOUT.second", defaultValue = "30")
    protected volatile int soConnectionTimeoutSeconds = 30;

    @Config(key = ID + ".socket.SO_BACKLOG", defaultValue = "1024")
    protected volatile int soBacklog = 1024;

    @Config(key = ID + ".socket.SO_RCVBUF", defaultValue = "1048576",
            desc = "cat /proc/sys/net/ipv4/tcp_rmem (max 1024k)")
    protected volatile int soRcvBuf = 1048576;

    @Config(key = ID + ".socket.SO_SNDBUF", defaultValue = "1048576",
            desc = "cat /proc/sys/net/ipv4/tcp_smem (max 1024k)")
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
            desc = "default - 64kb")
    protected volatile int httpObjectAggregatorMaxContentLength = 65536;

    //4.1 Netty api
    @ConfigHeader(title = "4.1 Netty api")

    @Config(key = ID + ".multiplexer", defaultValue = "AVAILABLE")
    protected volatile IoMultiplexer multiplexer = IoMultiplexer.AVAILABLE;

    @Config(key = ID + ".httpServerCodec.MaxInitialLineLength", defaultValue = "8192")
    protected volatile int httpServerCodec_MaxInitialLineLength = 8192;

    @Config(key = ID + ".httpServerCodec.MaxHeaderSize", defaultValue = "8192")
    protected volatile int httpServerCodec_MaxHeaderSize = 8192;

    @Config(key = ID + ".httpServerCodec.MaxChunkSize", defaultValue = "5242880")
    protected volatile int httpServerCodec_MaxChunkSize = 5242880;

    @ConfigHeader(title = "4.2 Netty Performance - NIO and Biz Executor Pool")
    @Config(key = ID + ".EventLoopGroup.Acceptor.useVirtualThread", defaultValue = "false")
    protected volatile boolean nioEventLoopGroupAcceptorUseVirtualThread = false;
    @Config(key = ID + ".EventLoopGroup.AcceptorSize", defaultValue = "0",
            desc = "AcceptorSize 0 = number of bindings")
    protected volatile int nioEventLoopGroupAcceptorSize = 0;

    @Config(key = ID + ".EventLoopGroup.Worker.useVirtualThread", defaultValue = "false")
    protected volatile boolean nioEventLoopGroupWorkerUseVirtualThread = false;
    @Config(key = ID + ".EventLoopGroup.WorkerSize", predefinedValue = "0",
            desc = "WorkerSize 0 = current computer/VM's available processors x 2 + 1")
    protected volatile int nioEventLoopGroupWorkerSize = BootConstants.CPU_CORE * 2 + 1;

    @Config(key = ID + ".BizExecutor.mode", defaultValue = "VirtualThread",
            desc = "valid value = VirtualThread (default for Java 21+), CPU, IO and Mixed (default for old Java)\nuse CPU core + 1 when application is CPU bound\n"
                    + "use CPU core x 2 + 1 when application is I/O bound\n"
                    + "need to find the best value based on your performance test result when nio.server.BizExecutor.mode=Mixed\n"
                    + "VirtualThread: every request is processed in its own virtual thread, at most " + ID + ".BizExecutor.MaxSize of them at the same time (REF284-C2)")
    protected volatile ThreadingMode tpeThreadingMode = ThreadingMode.VirtualThread;

    @Config(key = ID + ".BizExecutor.CoreSize", predefinedValue = "0",
            desc = "CPU, IO and Mixed: CoreSize 0 = current computer/VM's available processors x 2 + 1\n"
                    + "VirtualThread: keep 0 (default), the pool starts a virtual thread for a request and has no core threads, no waiting list and no idle thread (REF284-C2: it kept an idle thread for every request for 60 seconds). "
                    + "A CoreSize above 0 is a classic pool (core threads, a waiting list, MaxSize)")
    protected volatile int tpeCore = BootConstants.CPU_CORE * 2 + 1;// how many tasks running at the same time

    @Config(key = ID + ".BizExecutor.MaxSize", predefinedValue = "0",
            desc = "CPU, IO and Mixed: MaxSize 0 = current computer/VM's available processors x 2 + 1\n"
                    + "VirtualThread (with CoreSize 0): the most requests that are processed at the same time, 0 = " + BootConfig.DEFAULT_VIRTUAL_THREAD_MAX_SIZE + ". A request above the limit is rejected at once with 429 Too Many Requests "
                    + "(REF284-C2: there was no limit). Raise it for a service that keeps thousands of requests open at the same time (long polling, slow downstream calls), and watch the memory that they hold")
    protected volatile int tpeMax = BootConstants.CPU_CORE * 2 + 1;// how many tasks running at the same time

    @Config(key = ID + ".BizExecutor.KeepAliveSec", defaultValue = "60")
    protected volatile int tpeKeepAliveSeconds = 60;

    @Config(key = ID + ".BizExecutor.QueueSize", defaultValue = "" + DEFAULT_TPE_QUEUE,
            desc = "The waiting list size when the pool is full, a request that does not fit in is rejected with 429 Too Many Requests (REF283-V5-08: it was unlimited, Integer.MAX_VALUE, so an overload piled up requests and their bodies in memory). "
                    + "It is not used when " + ID + ".BizExecutor.mode=VirtualThread (default) and " + ID + ".BizExecutor.CoreSize=0, there is no waiting list: a request above " + ID + ".BizExecutor.MaxSize is rejected. 0 or less = no waiting list")
    protected volatile int tpeQueue = DEFAULT_TPE_QUEUE;// waiting list size when the pool is full

    @Config(key = ID + ".BizExecutor.prestartAllCoreThreads", defaultValue = "false")
    protected boolean prestartAllCoreThreads = false;

    @Config(key = ID + ".BizExecutor.allowCoreThreadTimeOut", defaultValue = "false")
    protected boolean allowCoreThreadTimeOut = false;

    //4.2 Netty Performance - NIO and Biz Executor Pool
    protected ThreadPoolExecutor tpe = null;

    @Config(key = ID + ".BizExecutor.bizTimeoutWarnThresholdMs", defaultValue = "5000")
    protected volatile long bizTimeoutWarnThresholdMs = 5000L;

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
                    + "0 = the time is not extended: a request, an upload too, has to be received within the time")
    protected volatile int httpRequestReadMinBytesPerSecond = DEFAULT_HTTP_REQUEST_READ_MIN_BYTES_PER_SECOND;

    @Config(key = ID + ".ResponseWriteTimeoutSeconds", defaultValue = "" + DEFAULT_RESPONSE_WRITE_TIMEOUT_SECONDS,
            desc = "REF284-C3: the time a client has to read what the server writes to it (a response, a chunk of a file, a WebSocket message): a connection whose client has not taken a write after this time is closed. "
                    + "The time is extended by one second for every " + ID + ".ResponseWriteMinBytesPerSecond bytes of the write, so a client that reads at least that fast (a large response) is never cut. "
                    + ID + ".HttpIdleTimeoutSeconds does not close a client that reads a few bytes every few seconds (slow read): it makes progress. 0 = no limit (not recommended). It also applies to WebSocket connections")
    protected volatile int responseWriteTimeoutSeconds = DEFAULT_RESPONSE_WRITE_TIMEOUT_SECONDS;

    @Config(key = ID + ".ResponseWriteMinBytesPerSecond", defaultValue = "" + DEFAULT_RESPONSE_WRITE_MIN_BYTES_PER_SECOND,
            desc = "REF284-C3: the minimum speed of a client that reads, in bytes per second (see " + ID + ".ResponseWriteTimeoutSeconds): the time to take a write is extended by one second for this number of bytes. "
                    + "0 = the time is not extended: a write has to be taken within the time")
    protected volatile int responseWriteMinBytesPerSecond = DEFAULT_RESPONSE_WRITE_MIN_BYTES_PER_SECOND;

    @Config(key = ID + ".HttpPipeliningMaxQueued", defaultValue = "" + DEFAULT_HTTP_PIPELINING_MAX_QUEUED,
            desc = "REF284-M3: a connection is served one request at a time, in the order of the requests (HTTP/1.1 pipelining: a client that sends the next request before it has the response of the previous one). "
                    + "The requests that arrive before the response of the previous one is written wait, this is the most that wait: a client that sends more is closed. 0 = no pipelining: such a client is closed. "
                    + "The connection stops reading while requests wait")
    protected volatile int httpPipeliningMaxQueued = DEFAULT_HTTP_PIPELINING_MAX_QUEUED;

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

        // pre-compile regexes for whitelist and blacklist
        if (callerAddressFilterWhitelist != null) {
            for (String regex : callerAddressFilterWhitelist) {
                SecurityUtil.matches("", regex);
            }
        }
        if (callerAddressFilterBlacklist != null) {
            for (String regex : callerAddressFilterBlacklist) {
                SecurityUtil.matches("", regex);
            }
        }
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
        if (nioEventLoopGroupAcceptorSize < 1) {
            nioEventLoopGroupAcceptorSize = bindingAddresses.size();
        }
        if (nioEventLoopGroupWorkerSize < 1) {
            nioEventLoopGroupWorkerSize = CPU_CORE * 2 + 1;
        }

        tpe = buildThreadPoolExecutor(tpe, "Netty-HTTP.Biz", tpeThreadingMode,
                tpeCore, tpeMax, tpeQueue, tpeKeepAliveSeconds, null,
                prestartAllCoreThreads, allowCoreThreadTimeOut, false);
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
            throw new IllegalArgumentException(ID + ".ssl.HandshakeTimeout.second and " + ID + ".ssl.HandshakeExecutor.Size must not be negative: " + sslHandshakeTimeoutSeconds + ", " + sslHandshakeExecutorSize);
        } else if (sslHandshakeTimeoutSeconds == 0 && isTLSEnabled()) {
            warnAfterLoad("SECURITY WARNING: {}.ssl.HandshakeTimeout.second=0: a client that does not finish the TLS handshake keeps its connection for ever", ID);
        }
        if (tpeQueue == Integer.MAX_VALUE && tpeThreadingMode != ThreadingMode.VirtualThread) {
            warnAfterLoad("SECURITY WARNING: {}.BizExecutor.QueueSize is unlimited: an overload piles up requests in memory instead of rejecting them with 429", ID);
        }
        if (tpeThreadingMode == ThreadingMode.VirtualThread && tpeCore < 1 && tpeMax >= Integer.MAX_VALUE) { // REF284-C2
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

    public ThreadPoolExecutor getBizExecutor() {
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

    public List<InetSocketAddress> getBindingAddresses() {
        return bindingAddresses;
    }

    public boolean isAutoStart() {
        return autoStart;
    }

    public int getIdleThresholdSecond() {
        return idleThresholdSecond;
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
        return CallerAddressFilterOption;
    }

    public Set<String> getCallerAddressFilterWhitelist() {
        return callerAddressFilterWhitelist;
    }

    public Set<String> getCallerAddressFilterBlacklist() {
        return callerAddressFilterBlacklist;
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

    public int getSoConnectionTimeoutSeconds() {
        return soConnectionTimeoutSeconds;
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

    public boolean isNioEventLoopGroupAcceptorUseVirtualThread() {
        return nioEventLoopGroupAcceptorUseVirtualThread;
    }

    public int getNioEventLoopGroupWorkerSize() {
        return nioEventLoopGroupWorkerSize;
    }

    public boolean isNioEventLoopGroupWorkerUseVirtualThread() {
        return nioEventLoopGroupWorkerUseVirtualThread;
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

    public boolean isPrestartAllCoreThreads() {
        return prestartAllCoreThreads;
    }

    public boolean isAllowCoreThreadTimeOut() {
        return allowCoreThreadTimeOut;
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
     * REF284-C3: 0 = the time of a write is not extended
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
}
