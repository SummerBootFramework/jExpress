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
package org.summerboot.jexpress.infra.netty.handler;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.util.concurrent.LogRateLimiter;
import org.summerboot.jexpress.util.net.GeoIpUtil;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * REF284-M2: the first handler of every connection, before the TLS handshake: it closes a connection that the server does not want, at once, before any of the work that the connection costs is done (the
 * handshake, the decoding of the request, a thread of the business executor).
 * <ol>
 *     <li>the caller address filter ({@code nio.server.filter.CallerAddress.*}): an address that is blocked was only refused after the handshake, the decoding and the dispatch of its request. The filter
 *     is applied here only for the address options that do not need a DNS lookup (a lookup would block the event loop), the others are still applied to the request;</li>
 *     <li>{@code nio.server.MaxConnections}: the number of the connections of the server (all its bindings) at the same time;</li>
 *     <li>{@code nio.server.MaxConnectionsPerAddress}: the number of the connections of one client address (an IPv6 client counts by its /64 network, it can use any address of it).</li>
 * </ol>
 * The limits are read from the configuration for every connection (a change of the configuration applies to the next one). A connection that is closed here never reaches the other handlers (they are
 * removed first, so that their counters do not see a connection that they were never told about). The handler is added to the pipeline once for all the connections ({@code @Sharable}), it removes itself
 * from the pipeline of a connection that it has accepted. The log of the connections that are refused is one line per second, with the number of those that it holds back.
 */
@ChannelHandler.Sharable
public class ConnectionGuardHandler extends ChannelInboundHandlerAdapter {

    public static final String NAME = "connection-guard";

    protected static final Logger log = LogManager.getLogger(ConnectionGuardHandler.class.getName());

    private final Supplier<NioConfig> config;
    private final AtomicInteger total = new AtomicInteger();
    private final ConcurrentHashMap<String, Integer> perAddress = new ConcurrentHashMap<>();
    private final AtomicLong refused = new AtomicLong();
    private final LogRateLimiter logLimiter = new LogRateLimiter(1, TimeUnit.SECONDS);

    /**
     * @param config where the limits and the filter are read from, for every connection
     */
    public ConnectionGuardHandler(Supplier<NioConfig> config) {
        this.config = config;
    }

    /**
     * @return the connections of the server that are open now
     */
    public int connections() {
        return total.get();
    }

    /**
     * @return the connections of one address (see {@link #addressKey}) that are open now
     */
    public int connections(SocketAddress address) {
        String key = addressKey(address);
        return key == null ? 0 : perAddress.getOrDefault(key, 0);
    }

    /**
     * @return how many connections were refused since the start
     */
    public long refused() {
        return refused.get();
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        Channel channel = ctx.channel();
        SocketAddress remote = channel.remoteAddress();
        NioConfig cfg = config.get();
        String reason = filter(cfg, remote);
        String key = null;
        if (reason == null) {
            if (!acquireTotal(cfg.getMaxConnections())) {
                reason = "the limit of " + cfg.getMaxConnections() + " connections (nio.server.MaxConnections) is reached";
            } else {
                int maxPerAddress = cfg.getMaxConnectionsPerAddress();
                if (maxPerAddress > 0) {
                    key = addressKey(remote);
                    if (key != null && !acquireAddress(key, maxPerAddress)) {
                        total.decrementAndGet();
                        key = null;
                        reason = "the limit of " + maxPerAddress + " connections for one address (nio.server.MaxConnectionsPerAddress) is reached";
                    }
                }
            }
        }
        if (reason != null) {
            refuse(ctx, remote, reason);
            return;
        }
        final String addressKey = key;
        channel.closeFuture().addListener(f -> release(addressKey));
        ctx.pipeline().remove(this); // nothing more to do for this connection
        ctx.fireChannelActive();
    }

    /**
     * @return the reason why the address is blocked, null = it is not
     */
    protected String filter(NioConfig cfg, SocketAddress remote) {
        Set<String> whitelist = cfg.getCallerAddressFilterWhitelist();
        Set<String> blacklist = cfg.getCallerAddressFilterBlacklist();
        if ((whitelist == null || whitelist.isEmpty()) && (blacklist == null || blacklist.isEmpty())) {
            return null;
        }
        GeoIpUtil.CallerAddressFilterOption option = cfg.getCallerAddressFilterOption();
        if (option == null) {
            option = GeoIpUtil.CallerAddressFilterOption.HostAddress;
        }
        switch (option) {
            case HostName, AddrHostName, CanonicalHostName -> {
                return null; // a reverse DNS lookup blocks the event loop: the address is filtered when the request is processed
            }
            default -> {
                return GeoIpUtil.callerAddressFilter(remote, whitelist, blacklist, option);
            }
        }
    }

    private boolean acquireTotal(int max) {
        if (max <= 0) {
            total.incrementAndGet();
            return true;
        }
        for (; ; ) {
            int n = total.get();
            if (n >= max) {
                return false;
            }
            if (total.compareAndSet(n, n + 1)) {
                return true;
            }
        }
    }

    private boolean acquireAddress(String key, int max) {
        boolean[] acquired = {false};
        perAddress.compute(key, (k, n) -> {
            int current = n == null ? 0 : n;
            if (current >= max) {
                return n;
            }
            acquired[0] = true;
            return current + 1;
        });
        return acquired[0];
    }

    private void release(String key) {
        total.decrementAndGet();
        if (key != null) {
            perAddress.computeIfPresent(key, (k, n) -> n <= 1 ? null : n - 1);
        }
    }

    private void refuse(ChannelHandlerContext ctx, SocketAddress remote, String reason) {
        refused.incrementAndGet();
        long held = logLimiter.tryAcquire();
        if (held >= 0) {
            log.warn(() -> "Connection from " + remote + " is refused: " + reason + (held > 0 ? " (" + held + " more refused since the last report)" : ""));
        }
        ChannelPipeline pipeline = ctx.pipeline();
        ChannelHandler last;
        while ((last = pipeline.last()) != null && last != this) {
            pipeline.removeLast(); // the handlers behind this one were not told that the connection is active, they must not be told that it is closed
        }
        ctx.close();
    }

    /**
     * @return what the connections of an address are counted by: the address, for IPv6 the /64 network of it
     */
    protected static String addressKey(SocketAddress remote) {
        if (remote instanceof InetSocketAddress socketAddress && socketAddress.getAddress() != null) {
            byte[] address = socketAddress.getAddress().getAddress();
            if (address.length == 16) {
                return "v6:" + HexFormat.of().formatHex(address, 0, 8);
            }
            return socketAddress.getAddress().getHostAddress();
        }
        return remote == null ? null : remote.toString();
    }
}
