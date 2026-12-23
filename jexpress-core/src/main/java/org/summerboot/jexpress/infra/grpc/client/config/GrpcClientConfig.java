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
package org.summerboot.jexpress.infra.grpc.client.config;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.grpc.NameResolverProvider;
import io.grpc.NameResolverRegistry;
import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.netty.channel.EventLoopGroup;
import io.grpc.netty.shaded.io.netty.channel.MultiThreadIoEventLoopGroup;
import io.grpc.netty.shaded.io.netty.channel.epoll.EpollDomainSocketChannel;
import io.grpc.netty.shaded.io.netty.channel.epoll.EpollIoHandler;
import io.grpc.netty.shaded.io.netty.channel.unix.DomainSocketAddress;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContextBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslProvider;
import io.grpc.netty.shaded.io.netty.handler.ssl.SupportedCipherSuiteFilter;
import jakarta.annotation.Nullable;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.boot.lifecycle.app.ShutdownCoordinator;
import org.summerboot.jexpress.infra.grpc.client.BootLoadBalancerProvider;
import org.summerboot.jexpress.infra.grpc.client.GrpcClient;
import org.summerboot.jexpress.security.ssl.SslUtil;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLException;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY)
//@ImportResource(SummerApplication.CFG_GRPCCLIENT)
abstract public class GrpcClientConfig extends BootConfig {

    public static void main(String[] args) {
        class a extends GrpcClientConfig {
        }
        String t = generateTemplate(a.class);
        System.out.println(t);
    }

    protected static final String FILENAME_TRUSTSTORE_4CLIENT = "truststore_grpc_client.p12";

    protected final static String ID = "gRpc.client";

    public enum LoadBalancingPolicy {
        ROUND_ROBIN("round_robin"), PICK_FIRST("pick_first");

        private final String value;

        private LoadBalancingPolicy(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

    }

    public enum DefaultTrustStore {
        JDK, TrustAll
    }

    protected GrpcClientConfig() {
    }

    //1. NIO Network Listeners REF269-4
    @ConfigHeader(title = "1. " + ID + " provider",
            desc = "Scenario 1 (overrideAuthority not needed): In a well-configured environment, each node's DNS name is listed as a Subject Alternative Name (SAN) in the certificate, so TLS verification succeeds without any override.  \n" +
                    "Example: 3-node gRPC cluster, certificate SANs cover every node's individual DNS name:\n" +
                    "  Subject: CN=grpc.mycompany.com\n" +
                    "  Subject Alternative Names:\n" +
                    "    DNS: grpc.cluster.mycompany.com     <- cluster VIP / load balancer, shared DNS name used for TLS verification across all nodes\n" +
                    "    DNS: grpc-node1.mycompany.com       <- node 1\n" +
                    "    DNS: grpc-node2.mycompany.com       <- node 2\n" +
                    "    DNS: grpc-node3.mycompany.com       <- node 3\n\n" +
                    "  cfg> gRpc.client.ssl.overrideAuthority is not required\n" +
                    "\n" +
                    "Scenario 2 (overrideAuthority required): When nodes share a certificate that does not list each node's DNS name individually, set overrideAuthority to a shared SAN so TLS verification succeeds for all nodes.\n" +
                    "Example: N-node gRPC cluster, certificate SANs include a shared cluster DNS name in addition to per-node names:\n" +
                    "  Subject: CN=grpc.mycompany.com\n" +
                    "  Subject Alternative Names:\n" +
                    "    DNS: grpc.cluster.mycompany.com     <- cluster VIP / load balancer, shared DNS name used for TLS verification across all nodes\n" +
                    "    DNS: grpc-node-n.mycompany.com      <- each node's own DNS name (not used for TLS verification)\n\n" +
                    "  cfg> gRpc.client.ssl.overrideAuthority = grpc.cluster.mycompany.com"
    )
    @Config(key = ID + ".LoadBalancing.servers", predefinedValue = "localhost:8424, 127.0.0.1:8425",
            desc = "cluster target",
            format = "server1:port1, server2:port2, ..., serverN:portN",
            example = "grpc-node1.mycompany.com:8424, grpc-node2.mycompany.com:8424, grpc-node3.mycompany.com:8424"
    )
    protected volatile List<InetSocketAddress> loadBalancingServers;
    @Config(key = ID + ".LoadBalancing.scheme", defaultValue = "grpc", desc = "In case you have more than one gRPC clients needs to connect to different gRPC services, you can set this to distinguish them")
    protected volatile String loadBalancingTargetScheme = "grpc";

    @Config(key = ID + ".LoadBalancing.policy", defaultValue = "ROUND_ROBIN", desc = "available options: ROUND_ROBIN, PICK_FIRST")
    protected volatile LoadBalancingPolicy loadBalancingPolicy;

    protected volatile NameResolverProvider nameResolverProvider;

    @Config(key = ID + ".idleEventMonitor.thresholdSeconds", defaultValue = "60", desc = "Idle timeout threshold in seconds before triggering an idle event (GrpcClient.onIdle(IdleEventMonitor idleEventMonitor)). Developers must manually call GrpcClient.resetIdleTimer(...) upon outgoing gRPC requests to reset the idle timer.")
    protected volatile int idleThresholdSeconds = 60;
    @Config(key = ID + ".idleEventMonitor.name", defaultValue = "GrpcClient")
    protected volatile String idleEventMonitorName = "GrpcClient";

    // 1. gRPC connection
    @Config(key = ID + ".target.url", defaultValue = "grpc:///",
            desc = "non-cluster server target",
            format = "scheme://host:port",
            example = "grpc:///\n"
                    + "grpc://127.0.0.1:8424\n"
                    + "unix:/tmp/grpcsrver.socket"
    )
    protected volatile URI uri;

    @Config(key = ID + ".ssl.Protocols", defaultValue = SslUtil.DEFAULT_PROTOCOLS, desc = DESC_TLS_PROTOCOL)
    protected String[] tlsProtocols = SslUtil.DEFAULT_PROTOCOLS.split(",\\s*");
    @Config(key = ID + ".ssl.ciphers", desc = SslUtil.CIPHER_SUITES_DESC) // REF283-11
    protected List<String> ciphers;
    // REF283-3.P1
    @Config(key = ID + ".ssl.Groups", defaultValue = SslUtil.DEFAULT_TLS_GROUPS, desc = SslUtil.DEFAULT_TLS_GROUPS_DESC)
    protected String[] tlsGroups = SslUtil.DEFAULT_TLS_GROUPS.split(",\\s*");
    @Config(key = ID + ".ssl.Provider", defaultValue = "JDK", desc = "ssl provider: JDK (default), OPENSSL, OPENSSL_REFCNT")
    protected SslProvider sslProvider = SslProvider.JDK;

    // 2. TRC (The Remote Caller) keystore
    protected static final String KEY_kmf_key = ID + ".ssl.KeyStore";
    protected static final String KEY_kmf_StorePwdKey = ID + ".ssl.KeyStorePwd";
    protected static final String KEY_kmf_AliasKey = ID + ".ssl.KeyAlias";
    protected static final String KEY_kmf_AliasPwdKey = ID + ".ssl.KeyPwd";

    @ConfigHeader(title = "2. " + ID + " keystore")
    @Config(key = KEY_kmf_key, StorePwdKey = KEY_kmf_StorePwdKey, AliasKey = KEY_kmf_AliasKey, AliasPwdKey = KEY_kmf_AliasPwdKey,
            desc = DESC_KMF_CLIENT,
            callbackMethodName4Dump = "generateTemplate_keystore")
    @JsonIgnore // REF284-NM4: it was commented out, the dump had the 4.7 KB of the properties of the JSSE provider in it
    protected volatile KeyManagerFactory kmf;

    protected void generateTemplate_keystore(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_kmf_key, currentValues, FILENAME_KEYSTORE, sb);
        appendCurrentValue(KEY_kmf_StorePwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        appendCurrentValue(KEY_kmf_AliasKey, currentValues, "server3_4096.jexpress.org", sb);
        appendCurrentValue(KEY_kmf_AliasPwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        generateTemplate = true;
    }

    // 3. TRC (The Remote Caller) truststore
    protected static final String KEY_tmf_key = ID + ".ssl.TrustStore";
    protected static final String KEY_tmf_StorePwdKey = ID + ".ssl.TrustStorePwd";
    @ConfigHeader(title = "3. " + ID + " truststore")
    @Config(key = KEY_tmf_key, StorePwdKey = KEY_tmf_StorePwdKey, callbackMethodName4Dump = "generateTemplate_truststore",
            desc = DESC_TMF_CLIENT)
    @JsonIgnore
    protected volatile TrustManagerFactory tmf;

    protected void generateTemplate_truststore(StringBuilder sb, Properties currentValues) {
        appendCurrentValue(KEY_tmf_key, currentValues, FILENAME_TRUSTSTORE_4CLIENT, sb);
        appendCurrentValue(KEY_tmf_StorePwdKey, currentValues, DEFAULT_DEC_VALUE, sb);
        generateTemplate = true;
    }

    // REF269-4
    @Config(key = ID + ".ssl.overrideAuthority"/*, predefinedValue = "server2.4096.jexpress.org"*/,
            desc = "Common use cases in Scenario 2: connecting via IP address, an internal alias, or a cluster VIP where the server certificate is issued for a specific DNS name not listed as a Subject Alternative Name (SAN) of the connection address.")
    protected volatile String overrideAuthority;

    @Config(key = ID + ".ssl.TrustStore.Default", defaultValue = "JDK", desc = "Only used when trust store is not specified, available options: JDK (use JDK truststore), TrustAll (no cert verification and insecure)")
    protected volatile DefaultTrustStore defaultTrustStore = DefaultTrustStore.JDK;

    @JsonIgnore
    protected volatile NettyChannelBuilder channelBuilder;

    // 4. NettyChannelBuilder settings
    @ConfigHeader(title = "4. " + ID + " NettyChannelBuilder Settings",
            desc = "The following settings are for NettyChannelBuilder, which is used to config a gRPC channel")
    @Config(key = ID + ".channel.userAgent", desc = "string: default null")
    protected volatile String userAgent = null;
    @Config(key = ID + ".channel.maxInboundMessageSize", desc = "int: default 4194304 if not set")
    protected volatile Integer maxInboundMessageSize = null;//4194304;
    @Config(key = ID + ".channel.maxHeaderListSize", desc = "int: default 8192 if not set")
    protected volatile Integer maxHeaderListSize = null;//8192;
    @Config(key = ID + ".channel.perRpcBufferLimit", desc = "long: default 1048576L if not set")
    protected volatile Long perRpcBufferLimit = null;//1048576L;
    @Config(key = ID + ".channel.maxHedgedAttempts", desc = "int: default 5 if not set")
    protected volatile Integer maxHedgedAttempts = null;//5;

    @Config(key = ID + ".channel.idleTimeoutSeconds", desc = "long: default 1800 (30 minutes) if not set")
    protected volatile Long idleTimeoutSeconds = null;//TimeUnit.MINUTES.toSeconds(30L);
    @Config(key = ID + ".channel.keepAliveWithoutCalls", desc = "boolean: default false if not set. keepAliveWithoutCalls is used when you are willing to spend client, server, and network resources to have lower latency for very infrequent RPCs")
    protected volatile Boolean keepAliveWithoutCalls = null;//false
    @Config(key = ID + ".channel.keepAliveTimeSeconds", desc = "long: default Long.MAX_VALUE (never) if not set. The interval in seconds between PING frames.")
    protected volatile Long keepAliveTimeSeconds = null;//Long.MAX_VALUE;
    @Config(key = ID + ".channel.keepAliveTimeoutSeconds", desc = "long: default 20 seconds if not set. The timeout in seconds for a PING frame to be acknowledged. If sender does not receive an acknowledgment within this time, it will close the connection.")
    protected volatile Long keepAliveTimeoutSeconds = null;//TimeUnit.SECONDS.toSeconds(20L);

    @Config(key = ID + ".channel.retryEnabled", desc = "boolean: default true if not set")
    protected volatile Boolean retryEnabled = null;// true
    @Config(key = ID + ".channel.maxRetryAttempts", desc = "int: default 5 if not set")
    protected volatile Integer maxRetryAttempts = null;//5;
    @Config(key = ID + ".channel.retryBufferSize", desc = "int: default 16777216L if not set")
    protected volatile Long retryBufferSize = null;//16777216L

    @Override
    protected void preLoad(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) {
        createIfNotExist(FILENAME_KEYSTORE, FILENAME_KEYSTORE);
        createIfNotExist(FILENAME_SRC_TRUSTSTORE, FILENAME_TRUSTSTORE_4CLIENT);
    }

    /**
     * REF284-R3Minor2: the scheme of the load balancing of every config file that uses one, and the file. gRPC takes the provider that was registered first for a scheme: two config files with the same scheme (the
     * default is grpc) sent the calls of both to the servers of one of them, and a reload of that one turned them to the other
     */
    private static final Map<String, String> LOAD_BALANCING_SCHEMES = new ConcurrentHashMap<>();

    /**
     * REF284-R3Minor2: the scheme that this config file uses in {@link #LOAD_BALANCING_SCHEMES}, and the name of the file there
     */
    @JsonIgnore
    private volatile String usedScheme;
    @JsonIgnore
    private volatile String usedSchemeBy;

    /**
     * REF284-R3Minor2: the scheme of the load balancing of this config file, and its provider: another config file can use the scheme (an application that is started again in the same JVM, a test)
     */
    @Override
    public void shutdown() {
        String scheme = usedScheme;
        if (scheme != null) {
            LOAD_BALANCING_SCHEMES.remove(scheme, usedSchemeBy);
            usedScheme = null;
        }
        NameResolverProvider provider = nameResolverProvider;
        if (provider != null) {
            NameResolverRegistry.getDefaultRegistry().deregister(provider);
            nameResolverProvider = null;
        }
    }

    /**
     * REF284-R3Minor2: the name of the shutdown of the event loops of the unix:// channels, in the RESOURCES phase of the shutdown of the process (after the channels, closed in the CLIENTS phase)
     */
    public static final String UDS_EVENT_LOOP_GROUP_SHUTDOWN = "gRPC client unix domain socket EventLoopGroup";

    /**
     * REF284-R3Minor2: builds the event loops of the unix:// channels (epoll, Linux only); a test gives another one
     */
    static Supplier<EventLoopGroup> udsEventLoopGroupFactory = () -> new MultiThreadIoEventLoopGroup(EpollIoHandler.newFactory());

    private static EventLoopGroup udsEventLoopGroup; // guarded by GrpcClientConfig.class

    /**
     * REF284-R3Minor2: the event loops of the unix:// channels of all the gRPC clients of the JVM, created for the first one. It was a group for every load of a config (and every call of
     * {@link #initNettyChannelBuilder}) that nobody shut down: gRPC does not shut down a group that it is given, and each of its 2 x CPU event loops opens 3 file descriptors (epoll, eventfd, timerfd) when it is
     * created
     *
     * @return the group, a new one when the one before was shut down
     */
    protected static synchronized EventLoopGroup udsEventLoopGroup() {
        EventLoopGroup group = udsEventLoopGroup;
        if (group == null || group.isShuttingDown()) {
            group = udsEventLoopGroupFactory.get();
            udsEventLoopGroup = group;
            final EventLoopGroup registered = group;
            ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.RESOURCES, UDS_EVENT_LOOP_GROUP_SHUTDOWN,
                    timeLeftMillis -> registered.shutdownGracefully(0, Math.max(1, timeLeftMillis), TimeUnit.MILLISECONDS).await(Math.max(1, timeLeftMillis)));
        }
        return group;
    }

    /**
     * REF284-R3Minor2: shuts the event loops of the unix:// channels down at once, the next unix:// channel gets new ones (a test)
     */
    static synchronized void shutdownUdsEventLoopGroup() {
        EventLoopGroup group = udsEventLoopGroup;
        udsEventLoopGroup = null;
        if (group != null) {
            group.shutdownGracefully(0, 0, TimeUnit.MILLISECONDS);
        }
    }

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws IOException {
        // REF284-R3Minor2: a scheme of the load balancing that another config file uses fails the load, also the check of the file on a temporary instance before a reload
        final String file = cfgFile == null ? getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(this)) : cfgFile.getAbsolutePath();
        final String scheme = loadBalancingServers == null || loadBalancingServers.isEmpty() || loadBalancingTargetScheme == null ? null : loadBalancingTargetScheme.toLowerCase(Locale.ROOT);
        if (scheme != null) {
            String other = isReal ? LOAD_BALANCING_SCHEMES.putIfAbsent(scheme, file) : LOAD_BALANCING_SCHEMES.get(scheme);
            if (other != null && !other.equals(file)) {
                helper.addError(ID + ".LoadBalancing.scheme=" + loadBalancingTargetScheme + " is used by " + other + " too: every config file of a gRPC client needs a scheme of its own, gRPC would send the calls of "
                        + "both to the servers of one of them", null);
                return;
            }
        }
        if (!isReal) {
            return;
        }
        String previousScheme = usedScheme;
        if (previousScheme != null && !previousScheme.equals(scheme)) {
            LOAD_BALANCING_SCHEMES.remove(previousScheme, usedSchemeBy);
        }
        usedScheme = scheme;
        usedSchemeBy = file;
        NameResolverRegistry nameResolverRegistry = NameResolverRegistry.getDefaultRegistry();// Use singleton instance in new API to replace deprecated channelBuilder.nameResolverFactory(new nameResolverRegistry().asFactory());
        // REF284-R3Minor2: the provider of the servers of this load, none without servers. The field kept the provider of the load before (it is not a @Config field): a reload that removed the servers registered
        // it again (initNettyChannelBuilder), and the channel went on with the servers that were removed, the target url was not used until a restart.
        // The priority is 0 (BootLoadBalancerProvider.priority()): it was a counter of the loads, not used
        NameResolverProvider previous = nameResolverProvider;
        NameResolverProvider next = loadBalancingServers == null || loadBalancingServers.isEmpty() ? null : new BootLoadBalancerProvider(loadBalancingTargetScheme, 0, loadBalancingServers);
        if (previous != null) {
            nameResolverRegistry.deregister(previous);
        }
        if (next != null) {
            nameResolverRegistry.register(next);
        }
        nameResolverProvider = next;
        if (tmf == null && defaultTrustStore == DefaultTrustStore.TrustAll) { // ignore Server Certificate
            // REF283-3.P0
            warnAfterLoad("SECURITY WARNING: {}.ssl.TrustStore.Default=TrustAll disables server certificate verification (MITM risk), use JDK or a truststore in production", ID); // REF283-17
            tmf = io.grpc.netty.shaded.io.netty.handler.ssl.util.InsecureTrustManagerFactory.INSTANCE;
        }
        // REF283-3.P1
        channelBuilder = initNettyChannelBuilder(nameResolverProvider, loadBalancingPolicy.getValue(), uri, kmf, tmf, overrideAuthority, ciphers, sslProvider, tlsGroups, tlsProtocols);

        overrideDefaultConfig(channelBuilder);
        updateListeners(channelBuilder);
    }

    public void overrideDefaultConfig(NettyChannelBuilder nettyChannelBuilder) {
        if (userAgent != null) {
            nettyChannelBuilder.userAgent(userAgent);
        }
        if (maxInboundMessageSize != null) {
            nettyChannelBuilder.maxInboundMessageSize(maxInboundMessageSize);
        }
        if (maxHeaderListSize != null) {
            nettyChannelBuilder.maxInboundMetadataSize(maxHeaderListSize);
        }
        if (perRpcBufferLimit != null) {
            nettyChannelBuilder.perRpcBufferLimit(perRpcBufferLimit);
        }
        if (maxHedgedAttempts != null) {
            nettyChannelBuilder.maxHedgedAttempts(maxHedgedAttempts);
        }

        // channel timeout
        if (idleTimeoutSeconds != null) {
            nettyChannelBuilder.idleTimeout(idleTimeoutSeconds, TimeUnit.SECONDS);
        }
        if (keepAliveWithoutCalls != null) {
            nettyChannelBuilder.keepAliveWithoutCalls(keepAliveWithoutCalls);
        }
        if (keepAliveTimeSeconds != null) {
            nettyChannelBuilder.keepAliveTime(keepAliveTimeSeconds, TimeUnit.SECONDS);
        }
        if (keepAliveTimeoutSeconds != null) {
            nettyChannelBuilder.keepAliveTimeout(keepAliveTimeoutSeconds, TimeUnit.SECONDS);
        }

        // channel retry
        if (retryEnabled != null) {
            if (retryEnabled) {
                nettyChannelBuilder.enableRetry();
                if (maxRetryAttempts != null) {
                    nettyChannelBuilder.maxRetryAttempts(maxRetryAttempts);
                }
                if (retryBufferSize != null) {
                    nettyChannelBuilder.retryBufferSize(retryBufferSize);
                }
            } else {
                nettyChannelBuilder.disableRetry();
            }
        }

        //nettyChannelBuilder.flowControlWindow(NettyChannelBuilder.DEFAULT_FLOW_CONTROL_WINDOW);
        //nettyChannelBuilder.initialFlowControlWindow(NettyChannelBuilder.DEFAULT_FLOW_CONTROL_WINDOW);
    }

    /**
     * REF284-R3Minor2: the clients that a reload tells, weak (a client that the application dropped is not kept for ever) and safe for the threads (a client is created while a reload tells the others). It was a
     * HashSet: the clients stayed, and one created during a reload failed it with a ConcurrentModificationException
     */
    @JsonIgnore
    private final Set<GrpcClient> listeners = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    public void addConfigUpdateListener(GrpcClient listener) {
        if (listener == null) {
            return;
        }
        listeners.add(listener);
    }

    public void removeConfigUpdateListener(GrpcClient listener) {
        if (listener == null) {
            return;
        }
        listeners.remove(listener);
    }

    /**
     * REF284-R3Minor2: tells the clients the new settings, each on its own: a client that fails (its stubs can not be built) is logged, the others get them. The exception left the reload, the clients after it kept
     * the old settings
     */
    protected void updateListeners(NettyChannelBuilder newChannelBuilder) {
        List<GrpcClient> clients;
        synchronized (listeners) {
            clients = new ArrayList<>(listeners);
        }
        for (GrpcClient client : clients) {
            try {
                client.updateChannelBuilder(newChannelBuilder);
            } catch (RuntimeException ex) {
                warnAfterLoad("a gRPC client of {} failed to connect with the new settings: {}", name(), ex.toString());
            }
        }
    }

    /**
     * @param nameResolverProvider for client side load balancing
     * @param loadBalancingPolicy
     * @param uri                  The URI format should be one of grpc://host:port,
     *                             grpcs://host:port, or unix:///path/to/uds.sock
     * @param keyManagerFactory    The Remote Caller identity
     * @param trustManagerFactory  The Remote Caller trusted identities
     * @param overrideAuthority
     * @param ciphers
     * @param tlsVersionProtocols  "TLSv1.2", "TLSv1.3"
     * @return
     * @throws javax.net.ssl.SSLException
     */
    public static NettyChannelBuilder initNettyChannelBuilder(NameResolverProvider nameResolverProvider, LoadBalancingPolicy loadBalancingPolicy, URI uri, @Nullable KeyManagerFactory keyManagerFactory, @Nullable TrustManagerFactory trustManagerFactory,
                                                              @Nullable String overrideAuthority, @Nullable Iterable<String> ciphers, @Nullable String... tlsVersionProtocols) throws SSLException {
        return initNettyChannelBuilder(nameResolverProvider, loadBalancingPolicy.getValue(), uri, keyManagerFactory, trustManagerFactory, overrideAuthority, ciphers, SslProvider.JDK, tlsVersionProtocols);
    }

    // REF283-3.P1
    public static NettyChannelBuilder initNettyChannelBuilder(NameResolverProvider nameResolverProvider, String loadBalancingPolicy, URI uri, @Nullable KeyManagerFactory keyManagerFactory, @Nullable TrustManagerFactory trustManagerFactory,
                                                              @Nullable String overrideAuthority, @Nullable Iterable<String> ciphers, @Nullable SslProvider sslProvider, @Nullable String... tlsProtocols) throws SSLException {
        return initNettyChannelBuilder(nameResolverProvider, loadBalancingPolicy, uri, keyManagerFactory, trustManagerFactory, overrideAuthority, ciphers, sslProvider, (String[]) null, tlsProtocols);
    }

    /**
     * REF283-3.P1
     *
     * @param tlsGroups TLS key exchange groups in preference order, library default if null or empty
     */
    public static NettyChannelBuilder initNettyChannelBuilder(NameResolverProvider nameResolverProvider, String loadBalancingPolicy, URI uri, @Nullable KeyManagerFactory keyManagerFactory, @Nullable TrustManagerFactory trustManagerFactory,
                                                              @Nullable String overrideAuthority, @Nullable Iterable<String> ciphers, @Nullable SslProvider sslProvider, @Nullable String[] tlsGroups, @Nullable String... tlsProtocols) throws SSLException {
        final NettyChannelBuilder channelBuilder;
        if (nameResolverProvider != null) {// use client side load balancing
            // register
            NameResolverRegistry nameResolverRegistry = NameResolverRegistry.getDefaultRegistry();// Use singleton instance in new API to replace deprecated channelBuilder.nameResolverFactory(new nameResolverRegistry().asFactory());
            nameResolverRegistry.register(nameResolverProvider);
            // init
            String target = nameResolverProvider.getDefaultScheme() + ":///"; // build target as URI
            channelBuilder = NettyChannelBuilder.forTarget(target)
                    .defaultLoadBalancingPolicy(loadBalancingPolicy);
        } else {
            switch (uri.getScheme()) {
                case "unix": //https://github.com/grpc/grpc-java/issues/1539
                    channelBuilder = NettyChannelBuilder.forAddress(new DomainSocketAddress(uri.getPath()))
                            .eventLoopGroup(udsEventLoopGroup()) // REF284-R3Minor2: it was a new group for every call, that nobody shut down
                            .channelType(EpollDomainSocketChannel.class);
                    break;
                default:
                    String host = uri.getHost();
                    int port = uri.getPort();
                    if (host == null) {
                        throw new IllegalArgumentException("The URI format should contains host information, like <scheme>://[host:port]/[service], like grpc:///, grpc://host:port, grpcs://host:port, or unix:///path/to/uds.sock. gRpc.client.LoadBalancing.servers should be provided when host/port are not provided.");
                    }
                    channelBuilder = NettyChannelBuilder.forAddress(host, port);
                    break;
            }
        }

        if (tlsProtocols == null || tlsProtocols.length == 0 || tlsProtocols[0] == null || tlsProtocols[0].isEmpty()) {
            channelBuilder.usePlaintext();
        } else {
            final SslContextBuilder sslBuilder = (sslProvider == null ? GrpcSslContexts.forClient() : GrpcSslContexts.configure(SslContextBuilder.forClient(), sslProvider)) // REF283-5： ALPN config must match the provider, JDK != OPENSSL
                    .sslProvider(SslUtil.checkGrpcProvider(sslProvider)) // REF283-5： RFE269-1 preferred because it let Netty to handle this config internally
                    .keyManager(keyManagerFactory)
                    .trustManager(trustManagerFactory);
            if (overrideAuthority != null) {
                channelBuilder.overrideAuthority(overrideAuthority);
            }

            // set sslProvider in a way also works but not preferred, better let Netty to handle this config internally.
            //RFE269-1 GrpcSslContexts.configure(sslBuilder, sslProvider).sslContextProvider(null);
            if (tlsProtocols != null) {
                sslBuilder.protocols(tlsProtocols);
            }
            // REF283-11: ssl.ciphers (kept for compatibility), SecurityUtil.CIPHER_SUITES when not specified
            java.util.List<String> configuredCiphers = new java.util.ArrayList<>();
            if (ciphers != null) {
                ciphers.forEach(configuredCiphers::add);
            }
            sslBuilder.ciphers(Arrays.asList(SslUtil.effectiveCipherSuites(configuredCiphers.toArray(String[]::new))), SupportedCipherSuiteFilter.INSTANCE);
            // REF283-6
            SslContext sslContext = SslUtil.buildGrpcContext(sslBuilder, sslProvider, "gRPC client", tlsGroups);
            channelBuilder.sslContext(sslContext).useTransportSecurity();
        }
        return channelBuilder;
    }

    public List<InetSocketAddress> getLoadBalancingServers() {
        return loadBalancingServers;
    }

    public LoadBalancingPolicy getLoadBalancingPolicy() {
        return loadBalancingPolicy;
    }

    public NameResolverProvider getNameResolverProvider() {
        return nameResolverProvider;
    }

    public int getIdleThresholdSeconds() {
        return idleThresholdSeconds;
    }

    public String getIdleEventMonitorName() {
        return idleEventMonitorName;
    }

    public URI getUri() {
        return uri;
    }

    public String[] getTlsProtocols() {
        return tlsProtocols;
    }

    public List getCiphers() {
        return ciphers;
    }

    public SslProvider getSslProvider() {
        return sslProvider;
    }

    public KeyManagerFactory getKmf() {
        return kmf;
    }

    public TrustManagerFactory getTmf() {
        return tmf;
    }

    public String getOverrideAuthority() {
        return overrideAuthority;
    }

    public DefaultTrustStore getDefaultTrustStore() {
        return defaultTrustStore;
    }

    public NettyChannelBuilder getChannelBuilder() {
        return channelBuilder;
    }

    public String getLoadBalancingTargetScheme() {
        return loadBalancingTargetScheme;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public Integer getMaxInboundMessageSize() {
        return maxInboundMessageSize;
    }

    public Integer getMaxHeaderListSize() {
        return maxHeaderListSize;
    }

    public Long getPerRpcBufferLimit() {
        return perRpcBufferLimit;
    }

    public Integer getMaxHedgedAttempts() {
        return maxHedgedAttempts;
    }

    public Long getIdleTimeoutSeconds() {
        return idleTimeoutSeconds;
    }

    public Boolean getKeepAliveWithoutCalls() {
        return keepAliveWithoutCalls;
    }

    public Long getKeepAliveTimeSeconds() {
        return keepAliveTimeSeconds;
    }

    public Long getKeepAliveTimeoutSeconds() {
        return keepAliveTimeoutSeconds;
    }

    public Boolean getRetryEnabled() {
        return retryEnabled;
    }

    public Integer getMaxRetryAttempts() {
        return maxRetryAttempts;
    }

    public Long getRetryBufferSize() {
        return retryBufferSize;
    }
}
