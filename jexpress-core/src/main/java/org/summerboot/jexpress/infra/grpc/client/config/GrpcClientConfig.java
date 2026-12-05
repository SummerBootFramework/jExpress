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
import io.grpc.netty.shaded.io.netty.channel.MultiThreadIoEventLoopGroup;
import io.grpc.netty.shaded.io.netty.channel.epoll.EpollDomainSocketChannel;
import io.grpc.netty.shaded.io.netty.channel.epoll.EpollIoHandler;
import io.grpc.netty.shaded.io.netty.channel.unix.DomainSocketAddress;
import io.grpc.netty.shaded.io.netty.handler.ssl.OpenSslContextOption;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContextBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslProvider;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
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
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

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
    @Config(key = ID + ".LoadBalancing.servers", predefinedValue = "0.0.0.0:8424, 0.0.0.0:8425",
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

    @Config(key = ID + ".idleEventMonitor.threshold.second", defaultValue = "60", desc = "Idle timeout threshold in seconds before triggering an idle event (GrpcClient.onIdle(IdleEventMonitor idleEventMonitor)). Developers must manually call GrpcClient.resetIdleTimer(...) upon outgoing gRPC requests to reset the idle timer.")
    protected volatile int idleThresholdSecond = 60;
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
    @Config(key = ID + ".ssl.ciphers")
    protected List<String> ciphers;
    // REF283-3.P1
    @Config(key = ID + ".ssl.Groups", defaultValue = SslUtil.DEFAULT_TLS_GROUPS,
            desc = "TLS key exchange groups in preference order, only applied when ssl.Provider=OPENSSL, the first one is the post-quantum hybrid (ML-KEM).\n"
                    + "If the SSL library does not support the configured groups, a warning is logged and the library default is used.\n"
                    + "Set to empty to always use the library default.")
    protected String[] tlsGroups = SslUtil.DEFAULT_TLS_GROUPS.split(",\\s*");
    @Config(key = ID + ".ssl.Provider", defaultValue = "OPENSSL", desc = "ssl provider: OPENSSL (default), OPENSSL_REFCNT,  JDK")
    protected SslProvider sslProvider = SslProvider.OPENSSL;

    // 2. TRC (The Remote Caller) keystore
    protected static final String KEY_kmf_key = ID + ".ssl.KeyStore";
    protected static final String KEY_kmf_StorePwdKey = ID + ".ssl.KeyStorePwd";
    protected static final String KEY_kmf_AliasKey = ID + ".ssl.KeyAlias";
    protected static final String KEY_kmf_AliasPwdKey = ID + ".ssl.KeyPwd";

    @ConfigHeader(title = "2. " + ID + " keystore")
    @Config(key = KEY_kmf_key, StorePwdKey = KEY_kmf_StorePwdKey, AliasKey = KEY_kmf_AliasKey, AliasPwdKey = KEY_kmf_AliasPwdKey,
            desc = DESC_KMF_CLIENT,
            callbackMethodName4Dump = "generateTemplate_keystore")
    //@JsonIgnore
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

    protected static int priority = 0;

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws IOException {
        if (!isReal) {
            return;
        }
        NameResolverRegistry nameResolverRegistry = NameResolverRegistry.getDefaultRegistry();// Use singleton instance in new API to replace deprecated channelBuilder.nameResolverFactory(new nameResolverRegistry().asFactory());
        if (nameResolverProvider != null) {
            nameResolverRegistry.deregister(nameResolverProvider);
        }
        if (loadBalancingServers != null && !loadBalancingServers.isEmpty()) {
            nameResolverProvider = new BootLoadBalancerProvider(loadBalancingTargetScheme, ++priority, loadBalancingServers);
            nameResolverRegistry.register(nameResolverProvider);
        }
        if (tmf == null && defaultTrustStore == DefaultTrustStore.TrustAll) { // ignore Server Certificate
            // REF283-3.P0
            logger.warn("SECURITY WARNING: {}.ssl.TrustStore.Default=TrustAll disables server certificate verification (MITM risk), use JDK or a truststore in production", ID);
            tmf = io.grpc.netty.shaded.io.netty.handler.ssl.util.InsecureTrustManagerFactory.INSTANCE;
        }
        // REF283-3.P1
        channelBuilder = initNettyChannelBuilder(nameResolverProvider, loadBalancingPolicy.getValue(), uri, kmf, tmf, overrideAuthority, ciphers, sslProvider, tlsGroups, tlsProtocols);

        overrideDefaultConfig(channelBuilder);
        for (GrpcClient listener : listeners) {
            listener.updateChannelBuilder(channelBuilder);
        }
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

    @Override
    public void shutdown() {
    }

    private Set<GrpcClient> listeners = new HashSet<>();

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
        return initNettyChannelBuilder(nameResolverProvider, loadBalancingPolicy.getValue(), uri, keyManagerFactory, trustManagerFactory, overrideAuthority, ciphers, SslProvider.OPENSSL, tlsVersionProtocols);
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
                            .eventLoopGroup(new MultiThreadIoEventLoopGroup(EpollIoHandler.newFactory()))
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
            final SslContextBuilder sslBuilder = GrpcSslContexts
                    .forClient()
                    .sslProvider(sslProvider) // RFE269-1 preferred because it let Netty to handle this config internally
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
            if (ciphers != null) {
                sslBuilder.ciphers(ciphers);
            }
            SslContext sslContext = null;
            if (tlsGroups != null && tlsGroups.length > 0) {
                Logger log = LogManager.getLogger(GrpcClientConfig.class);
                if (sslProvider == SslProvider.OPENSSL || sslProvider == SslProvider.OPENSSL_REFCNT) {
                    try {
                        sslContext = sslBuilder.option(OpenSslContextOption.GROUPS, tlsGroups).build();
                    } catch (Exception ex) {
                        log.warn("TLS key exchange groups " + Arrays.asList(tlsGroups) + " are not supported by the SSL library, fall back to its default groups: " + ex);
                        sslBuilder.option(OpenSslContextOption.GROUPS, null);
                    }
                } else {
                    log.warn("ssl.Groups is ignored because ssl.Provider=" + sslProvider + " (only OPENSSL supports it)");
                }
            }
            if (sslContext == null) {
                sslContext = sslBuilder.build();
            }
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

    public int getIdleThresholdSecond() {
        return idleThresholdSecond;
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

    public static int getPriority() {
        return priority;
    }
}
