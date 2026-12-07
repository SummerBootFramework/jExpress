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
package org.summerboot.jexpress.security.ssl;

import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.netty.handler.ssl.ClientAuth;
import io.grpc.netty.shaded.io.netty.handler.ssl.OpenSslContextOption;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContextBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslProvider;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.security.EncryptorUtil;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Arrays;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class SslUtil {

    protected static final Logger log = LogManager.getLogger(SslUtil.class);


    public static final String DEFAULT_PROTOCOL = "TLSv1.3";
    //public static final String DEFAULT_PROTOCOLS = "TLSv1.2, TLSv1.3";
    public static final String DEFAULT_PROTOCOLS = DEFAULT_PROTOCOL; // REF283-5: TLSv1.2 removed: it cannot negotiate the post-quantum hybrid key exchange (ML-KEM)

    /**
     * REF283-3.P1: Builds SSL parameters with the specified key exchange groups.`
     * Key exchange groups in preference order: the post-quantum hybrid first, then classical fallbacks.
     * Groups unknown to the SSL library are ignored, the handshake only fails if none is supported.
     */
    public static final String DEFAULT_TLS_GROUPS = "X25519MLKEM768, X25519, secp256r1, secp384r1";

    // REF283-3.P1:
    public static final String DEFAULT_TLS_GROUPS_DESC = "TLS key exchange groups (CSV) in preference order, the first one is the post-quantum hybrid (ML-KEM), then classical fallbacks.\n"
            + "The HTTP server and gRPC components apply it with both ssl.Provider=JDK (default) and OPENSSL; HTTP, MQTT and LDAP clients apply it through the JDK TLS stack, where X25519MLKEM768 requires JDK 25.0.5+ (older JDKs ignore it and the startup log warns).\n"
            + "Groups unknown to the SSL library are ignored and logged as warnings, the handshake only fails if none is supported; "
            + "if the SSL library rejects the whole list, a warning is logged and the library default is used.\n"
            + "To strictly allow the post-quantum hybrid key exchange only (reject all non-post-quantum peers), set it to X25519MLKEM768. Set to empty to always use the library/JDK default.";

    /**
     * REF283-3.P1: Builds SSL parameters with the specified key exchange groups.
     *
     * @param groups key exchange groups in preference order
     * @return SSLParameters carrying only the named groups, or null if groups is null or empty (use the JDK default)
     */
    public static SSLParameters buildNamedGroupsParameters(String... groups) {
        if (groups == null || groups.length == 0) {
            return null;
        }
        SSLParameters params = new SSLParameters();
        params.setNamedGroups(groups);
        return params;
    }


    // Create all-trusting host name verifier

    /**
     * @deprecated REF283-3.P0 INSECURE: disables hostname verification (enables MITM), do not use in production
     */
    /*@Deprecated
    public static final HostnameVerifier IGNORE_HOST_NAME_VERIFIER = (String hostname, SSLSession session) -> true;
    public static final HostnameVerifier hostnameVerifier = (String hostname, SSLSession session) -> {
        HostnameVerifier hv = HttpsURLConnection.getDefaultHostnameVerifier();
        return hv.verify(hostname, session);// REF283-3.P0
    };*/


    enum Caller {
        client, server
    }

    protected static final X509Certificate[] TRUSTED_CERTIFICATE = new X509Certificate[0];

    //A trust manager that does not validate certificate chains.
    /**
     * @deprecated REF283-3.P0 INSECURE: accepts any certificate (enables MITM), do not use in production
     */
    @Deprecated
    public static final TrustManager[] InsecureTrustManager = new TrustManager[]{
            new X509TrustManager() {

                @Override
                public java.security.cert.X509Certificate[] getAcceptedIssuers() {
                    return TRUSTED_CERTIFICATE;
                }

                @Override
                public void checkClientTrusted(X509Certificate[] certs, String authType) {
                    //checkTrusted(Caller.client, certs, authType);
                }

                @Override
                public void checkServerTrusted(X509Certificate[] certs, String authType) {
                    //checkTrusted(Caller.server, certs, authType);
                }

//            protected void checkTrusted(Caller caller, X509Certificate[] certs, String authType) {
//                System.out.println(caller + ".authType=" + authType);
//                for (X509Certificate cer : certs) {
//                    System.out.println(caller + ".cer=" + cer.getSubjectDN());
//                }
//            }
            }
    };

    /**
     * REF283-5, REF283-6
     * Two-level key check (never blocks):
     * WARN for weak keys (RSA below 3072 bits or EC below 384 bits, minimum for CNSA / long-term use);
     * INFO for every other classical key (RSA, EC, EdDSA of any size): it is quantum-vulnerable by design, plan the migration to ML-DSA (FIPS 204)
     * or composite certificates once the TLS stack supports them. Post-quantum keys are not reported.
     */
    protected static void warnQuantumVulnerableKeys(KeyStore keyStore, String keyStorePath) {
        try {
            for (String alias : java.util.Collections.list(keyStore.aliases())) {
                if (!keyStore.isKeyEntry(alias) || !(keyStore.getCertificate(alias) instanceof X509Certificate cert)) {
                    continue;
                }
                java.security.PublicKey pk = cert.getPublicKey();
                int bits;
                boolean weak;
                if (pk instanceof java.security.interfaces.RSAKey rsa) {
                    bits = rsa.getModulus().bitLength();
                    weak = bits < 3072;
                } else if (pk instanceof java.security.interfaces.ECKey ec) {
                    bits = ec.getParams().getOrder().bitLength();
                    weak = bits < 384;
                } else if (pk instanceof java.security.interfaces.EdECKey) {
                    bits = 0;
                    weak = false;
                } else {
                    continue;
                }
                String strength = pk.getAlgorithm() + (bits > 0 ? "-" + bits : "");
                if (weak) {
                    log.warn("Key alias '" + alias + "' in " + keyStorePath + " uses " + strength
                            + " (weak and quantum-vulnerable, minimum recommended RSA-3072 / EC P-384), plan migration to post-quantum signature (ML-DSA)");
                } else {
                    log.info("Key alias '" + alias + "' in " + keyStorePath + " uses " + strength
                            + " (classical, quantum-vulnerable regardless of key size), plan migration to post-quantum signature (ML-DSA) when the TLS stack supports it");
                }
            }
        } catch (Exception ex) {
            log.debug("skip key strength check: " + ex);
        }
    }


    public static KeyManagerFactory buildKeyManagerFactory(String keyStorePath, char[] keyStorePwd, String keyAlias, char[] keyPwd) throws GeneralSecurityException, IOException {
        if (StringUtils.isBlank(keyStorePath)) {
            return null;
        }
        KeyManagerFactory kmf = null;
        try (InputStream keystoreIn = new FileInputStream(keyStorePath.trim());) {
            KeyStore originalKeyStore = EncryptorUtil.getKeystoreInstance();
            originalKeyStore.load(keystoreIn, keyStorePwd);
            // If keyAlias is not specified, use the first alias in the keystore
            if (StringUtils.isNotBlank(keyAlias)) {
                // Check if the specified key alias exists in the keystore if keyAlias is specified
                if (!originalKeyStore.containsAlias(keyAlias)) {
                    throw new IllegalArgumentException("Key alias '" + keyAlias + "' not found in keystore: " + keyStorePath);
                }
                // check if the alias is a private key entry
                PrivateKey targetPrivateKey = null;
                Certificate[] targetCertChain = null;
                if (originalKeyStore.isKeyEntry(keyAlias)) {
                    targetPrivateKey = (PrivateKey) originalKeyStore.getKey(keyAlias, keyPwd);
                    targetCertChain = originalKeyStore.getCertificateChain(keyAlias);
                    if (targetPrivateKey == null || targetCertChain == null || targetCertChain.length == 0) {
                        throw new IllegalStateException("Failed to retrieve private key or certificate chain for alias: " + keyAlias + "' in keystore: " + keyStorePath);
                    }
                } else {
                    throw new IllegalArgumentException("Alias '" + keyAlias + "' is not a key entry in keystore: " + keyStorePath);
                }
                // Create a new KeyStore instance to hold the single entry
                KeyStore singleEntryKeyStore = EncryptorUtil.getKeystoreInstance();
                singleEntryKeyStore.load(null, null); // init a new empty keystore with no password
                // Set the target private key and certificate chain into the new keystore
                singleEntryKeyStore.setKeyEntry(
                        keyAlias, // Keep the original alias
                        targetPrivateKey,
                        keyPwd, // eep the original key password
                        targetCertChain
                );
                originalKeyStore = singleEntryKeyStore; // Use the new keystore with only the specified key entry
            }
            // REF283-5: warn for quantum-vulnerable keys (RSA < 3072 bits, EC < 384 bits)
            warnQuantumVulnerableKeys(originalKeyStore, keyStorePath);
            kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());// // REF283-5

            kmf.init(originalKeyStore, keyStorePwd);
        } finally {
            // earse password from RAM
            if (keyStorePwd != null) {
                for (int i = 0; i < keyStorePwd.length; i++) {
                    keyStorePwd[i] = 0;
                }
            }
            if (keyPwd != null) {
                for (int i = 0; i < keyPwd.length; i++) {
                    keyPwd[i] = 0;
                }
            }
        }
        return kmf;
    }

    public static KeyManager[] buildKeyManagers(String keyStorePath, char[] keyStorePwd, String keyAlias, char[] keyPwd) throws GeneralSecurityException, IOException {
        if (StringUtils.isBlank(keyStorePath)) {
            return null;
        }
        KeyManagerFactory kmf = buildKeyManagerFactory(keyStorePath, keyStorePwd, keyAlias, keyPwd);

        return kmf == null ? null : kmf.getKeyManagers();
    }

    public static TrustManagerFactory buildTrustManagerFactory(String trustStorePath, char[] trustStorePwd) throws GeneralSecurityException, IOException {
        if (StringUtils.isBlank(trustStorePath)) {
            return null;
        }
        TrustManagerFactory tf = null;
        try (InputStream truststoreIn = new FileInputStream(trustStorePath);) {
            KeyStore tks = EncryptorUtil.getKeystoreInstance();
            tks.load(truststoreIn, trustStorePwd);
            tf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()); // REF283-5 PKIX: validates chain, validity, constrains
            tf.init(tks);
            //trustManagers = tf.getTrustManagers();
        } finally {
            // earse password from RAM
            if (trustStorePwd != null) {
                for (int i = 0; i < trustStorePwd.length; i++) {
                    trustStorePwd[i] = 0;
                }
            }
        }

        return tf;
    }

    public static TrustManager[] buildTrustManagers(String trustStorePath, char[] trustStorePwd) throws GeneralSecurityException, IOException {
        TrustManagerFactory tmf = buildTrustManagerFactory(trustStorePath, trustStorePwd);
        return tmf == null ? null : tmf.getTrustManagers();
    }

    public static SSLContext buildSSLContext(String keyStorePath, char[] keyStorePwd, String keyAlias, char[] keyPwd, String protocol, String trustStorePath, char[] trustStorePwd) throws GeneralSecurityException, IOException {
        KeyManager[] kms = buildKeyManagers(keyStorePath, keyStorePwd, keyAlias, keyPwd);
        TrustManager[] tms = buildTrustManagers(trustStorePath, trustStorePwd);
        return buildSSLContext(kms, tms, protocol);
    }

    public static SSLContext buildSSLContext(KeyManager[] kms, TrustManager[] tms, String protocol) throws GeneralSecurityException, IOException {
        if (kms == null) {
            return null;
        }
        //protocol = StringUtils.isBlank(protocol)?DEFAULT_PROTOCOL:protocol;
        // Initialize the SSLContext to work with TLS
        SSLContext ret = SSLContext.getInstance(protocol);
        // Initialize the SSLContext to work with key and trust managers.
        ret.init(kms, tms, SecureRandom.getInstanceStrong());
        return ret;
    }


    /**
     * REF283-5: Fail fast instead of silently downgrading when OPENSSL is requested but netty-tcnative is not loadable.
     *
     * @return the requested provider (null/JDK pass through)
     * @throws IllegalStateException if OPENSSL/OPENSSL_REFCNT is requested but unavailable
     */
    public static io.netty.handler.ssl.SslProvider checkProvider(io.netty.handler.ssl.SslProvider requested) {
        if (requested == io.netty.handler.ssl.SslProvider.OPENSSL || requested == io.netty.handler.ssl.SslProvider.OPENSSL_REFCNT) {
            if (!io.netty.handler.ssl.OpenSsl.isAvailable()) {
                throw new IllegalStateException("ssl.Provider=" + requested + " but OpenSSL (netty-tcnative) is not available: " + io.netty.handler.ssl.OpenSsl.unavailabilityCause() + ". Add netty-tcnative-boringssl-static or set ssl.Provider=JDK");
            }
            log.info(() -> "NIO OpenSSL provider: " + io.netty.handler.ssl.OpenSsl.versionString());
        }
        return requested;
    }

    /**
     * REF283-5: same as {@link #checkProvider(io.netty.handler.ssl.SslProvider)} for the gRPC shaded Netty.
     */
    public static SslProvider checkGrpcProvider(SslProvider requested) {
        if (requested == SslProvider.OPENSSL || requested == SslProvider.OPENSSL_REFCNT) {
            if (!io.grpc.netty.shaded.io.netty.handler.ssl.OpenSsl.isAvailable()) {
                throw new IllegalStateException("ssl.Provider=" + requested + " but OpenSSL (grpc-netty-shaded) is not available: " + io.grpc.netty.shaded.io.netty.handler.ssl.OpenSsl.unavailabilityCause() + ". Set ssl.Provider=JDK");
            }
            log.info(() -> "gRPC OpenSSL provider (shaded): " + io.grpc.netty.shaded.io.netty.handler.ssl.OpenSsl.versionString());
        }
        return requested;
    }

    /**
     * REF283-5: logs the negotiated TLS parameters once the handshake completes (the negotiated key exchange group is not exposed by the Java/Netty API).
     */
    public static void logNegotiated(String component, Object provider, javax.net.ssl.SSLSession session, Object peer) {
        log.info(() -> component + " TLS handshake with " + peer + ": provider=" + provider + ", protocol=" + session.getProtocol() + ", cipher=" + session.getCipherSuite());
    }

    /**
     * REF283-5: java.net.http.HttpClient drops SSLParameters.namedGroups (Utils.copySSLParameters copies only a fixed field list),
     * so the groups must be applied where the engine is created.
     *
     * @return a context that applies the groups to every SSLEngine/SSLSocket it creates, or the delegate itself if groups is null or empty
     */
    public static SSLContext withNamedGroups(SSLContext delegate, String... groups) {
        if (delegate == null || groups == null || groups.length == 0 || groups[0].isEmpty()) {
            return delegate;
        }
        return new SSLContext(new NamedGroupsSpi(delegate, groups.clone()), delegate.getProvider(), delegate.getProtocol()) {
        };
    }

    private static class NamedGroupsSpi extends javax.net.ssl.SSLContextSpi {
        private final SSLContext delegate;
        private final String[] groups;
        private volatile boolean warned;

        NamedGroupsSpi(SSLContext delegate, String[] groups) {
            this.delegate = delegate;
            this.groups = groups;
        }

        private javax.net.ssl.SSLEngine apply(javax.net.ssl.SSLEngine engine) {
            try {
                return new NamedGroupsSSLEngine(engine, groups);
            } catch (RuntimeException ex) {
                if (!warned) {
                    warned = true;
                    log.warn("TLS key exchange groups " + Arrays.asList(groups) + " are rejected by the JDK, use its default groups: " + ex);
                }
                return engine;
            }
        }

        @Override
        protected void engineInit(KeyManager[] km, TrustManager[] tm, SecureRandom sr) {
            throw new UnsupportedOperationException("already initialized");
        }

        @Override
        protected javax.net.ssl.SSLSocketFactory engineGetSocketFactory() {
            return new SslConnectionFactory(delegate.getSocketFactory(), groups);
        }

        @Override
        protected javax.net.ssl.SSLServerSocketFactory engineGetServerSocketFactory() {
            return delegate.getServerSocketFactory();
        }

        @Override
        protected javax.net.ssl.SSLEngine engineCreateSSLEngine() {
            return apply(delegate.createSSLEngine());
        }

        @Override
        protected javax.net.ssl.SSLEngine engineCreateSSLEngine(String host, int port) {
            return apply(delegate.createSSLEngine(host, port));
        }

        @Override
        protected javax.net.ssl.SSLSessionContext engineGetServerSessionContext() {
            return delegate.getServerSessionContext();
        }

        @Override
        protected javax.net.ssl.SSLSessionContext engineGetClientSessionContext() {
            return delegate.getClientSessionContext();
        }

        @Override
        protected SSLParameters engineGetDefaultSSLParameters() {
            return delegate.getDefaultSSLParameters();
        }

        @Override
        protected SSLParameters engineGetSupportedSSLParameters() {
            return delegate.getSupportedSSLParameters();
        }
    }

    // REF283-5
    public static SslContext buildGrpcSslContext(KeyManagerFactory kmf, TrustManagerFactory tmf, String[] tlsProtocols, String[] tlsGroups, SslProvider sslProvider) throws SSLException {
        checkGrpcProvider(sslProvider);
        SslContextBuilder sslBuilder = sslProvider == null
                ? GrpcSslContexts.configure(SslContextBuilder.forServer(kmf))
                : GrpcSslContexts.configure(SslContextBuilder.forServer(kmf), sslProvider); // ALPN config must match the provider, JDK != OPENSSL

        if (sslProvider != null) {
            sslBuilder.sslProvider(sslProvider);
        }
        if (tmf != null) {
            sslBuilder.trustManager(tmf).clientAuth(ClientAuth.REQUIRE);
        } else {
            sslBuilder.clientAuth(ClientAuth.NONE);
        }
        if (tlsProtocols != null && tlsProtocols.length > 0 && !tlsProtocols[0].isEmpty()) {
            sslBuilder.protocols(tlsProtocols);
        }

        // REF283-6
        return buildGrpcContext(sslBuilder, sslProvider, "gRPC server", tlsGroups);
    }

    private static final String HYBRID_GROUP = "X25519MLKEM768";
    private static final java.util.Set<String> LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile java.util.List<String> jdkSupportedGroups;

    /**
     * REF283-6: named groups supported by the running JDK TLS stack (probed once).
     */
    public static java.util.List<String> jdkSupportedGroups() {
        java.util.List<String> ret = jdkSupportedGroups;
        if (ret == null) {
            try {
                SSLContext ctx = SSLContext.getInstance("TLSv1.3");
                ctx.init(null, null, null);
                String[] groups = ctx.getSupportedSSLParameters().getNamedGroups();
                ret = groups == null ? java.util.List.of() : java.util.List.of(groups);
            } catch (GeneralSecurityException | RuntimeException ex) {
                log.warn("Unable to probe the JDK TLS named groups: " + ex);
                ret = java.util.List.of();
            }
            jdkSupportedGroups = ret;
        }
        return ret;
    }

    /**
     * REF283-6: logs (once per component) which key exchange groups are really effective with the JDK TLS stack
     * and warns when the post-quantum hybrid group is not usable, e.g. on a JDK without X25519MLKEM768 (older than 25.0.5).
     *
     * @param component  e.g. "HTTP server"
     * @param provider   ssl provider name for the log
     * @param configured ssl.Groups, null or empty means the JDK default
     */
    public static void logEffectiveGroups(String component, Object provider, String... configured) {
        logEffectiveGroups(component, provider, BackOffice.agent.isRequirePostQuantumGroup(), configured);
    }

    /**
     * @param strict true: throw IllegalStateException when the hybrid group is not effective
     */
    public static void logEffectiveGroups(String component, Object provider, boolean strict, String... configured) {
        boolean jdkDefault = configured == null || configured.length == 0 || configured[0].isEmpty();
        java.util.List<String> supported = jdkSupportedGroups();
        java.util.List<String> effective = new java.util.ArrayList<>();
        for (String g : jdkDefault ? supported : Arrays.asList(configured)) {
            if (supported.stream().anyMatch(s -> s.equalsIgnoreCase(g)) && effective.stream().noneMatch(s -> s.equalsIgnoreCase(g))) {
                effective.add(g);
            }
        }
        boolean hybridSupported = supported.stream().anyMatch(HYBRID_GROUP::equalsIgnoreCase);
        boolean hybridEffective = effective.stream().anyMatch(HYBRID_GROUP::equalsIgnoreCase);
        String msg = component + " TLS key exchange groups (provider=" + provider + ", JDK " + Runtime.version().feature() + "): "
                + (jdkDefault ? "ssl.Groups is empty, JDK default " : "configured " + Arrays.asList(configured) + ", ") + "effective " + effective;
        String key = msg + hybridEffective;
        if (strict && !hybridEffective) {
            throw new IllegalStateException(msg + " - " + HYBRID_GROUP + " is not effective but etc/boot.conf (tls.RequirePostQuantumGroup=true)"
                    + (hybridSupported ? " (enable it in ssl.Groups)" : " (requires JDK 25.0.5+)"));
        }
        if (!LOGGED.add(key)) {
            return;
        }
        if (effective.isEmpty()) {
            log.warn(msg + " - none of them is supported by this JDK, TLS handshakes will fail");
        } else if (hybridEffective) {
            log.info(msg + " - post-quantum hybrid " + HYBRID_GROUP + " is " + (effective.size() == 1 ? "REQUIRED (strict)" : "preferred, classical fallback allowed"));
        } else if (!hybridSupported) {
            log.warn(msg + " - this JDK does not support " + HYBRID_GROUP + " (requires JDK 25.0.5+), key exchange is classical only and vulnerable to harvest-now-decrypt-later");
        } else {
            log.warn(msg + " - " + HYBRID_GROUP + " is supported by this JDK but not enabled by ssl.Groups, key exchange is classical only");
        }
    }

    /**
     * REF283-6: builds the gRPC SslContext and applies ssl.Groups for every provider:
     * OPENSSL through the context option, JDK through every SSLEngine it creates.
     *
     * @param sslProvider null means the gRPC default (OpenSSL when available)
     */
    public static SslContext buildGrpcContext(SslContextBuilder sslBuilder, SslProvider sslProvider, String component, String[] tlsGroups) throws SSLException {
        boolean hasGroups = tlsGroups != null && tlsGroups.length > 0 && !tlsGroups[0].isEmpty();
        boolean openssl = sslProvider == null || sslProvider == SslProvider.OPENSSL || sslProvider == SslProvider.OPENSSL_REFCNT;
        if (!openssl) {
            SslContext ctx = sslBuilder.build();
            logEffectiveGroups(component, sslProvider, tlsGroups);
            return hasGroups ? withGrpcNamedGroups(ctx, tlsGroups) : ctx;
        }
        if (hasGroups) {
            try {
                SslContext ctx = sslBuilder.option(OpenSslContextOption.GROUPS, tlsGroups).build();
                log.info(component + " TLS key exchange groups (provider=" + sslProvider + "): " + Arrays.asList(tlsGroups));
                return ctx;
            } catch (Exception ex) {
                log.warn(component + " TLS key exchange groups " + Arrays.asList(tlsGroups) + " are not supported by the SSL library, fall back to its default groups: " + ex);
                sslBuilder.option(OpenSslContextOption.GROUPS, null);
            }
        }
        return sslBuilder.build();
    }

    /**
     * REF283-6: applies the named groups to every SSLEngine created by a gRPC (shaded Netty) JDK-provider SslContext.
     */
    public static SslContext withGrpcNamedGroups(SslContext delegate, String... groups) {
        final String[] copy = groups.clone();
        return new io.grpc.netty.shaded.io.netty.handler.ssl.DelegatingSslContext(delegate) {
            private volatile boolean warned;

            @Override
            protected void initEngine(javax.net.ssl.SSLEngine engine) {
                try {
                    SSLParameters params = engine.getSSLParameters();
                    params.setNamedGroups(copy);
                    engine.setSSLParameters(params);
                } catch (RuntimeException ex) {
                    if (!warned) {
                        warned = true;
                        log.warn("TLS key exchange groups " + Arrays.asList(copy) + " are rejected by the JDK, use its default groups: " + ex);
                    }
                }
            }
        };
    }


}
