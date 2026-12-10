/*
 *
 *  * Copyright 2005-2026 Du Law Office - jExpress, The Summer Boot Framework Project
 *  *
 *  * Licensed under the Apache License, Version 2.0 (the "License");
 *  * you may not use this file except in compliance with the License.
 *  * You may obtain a copy of the License at
 *  *
 *  *     https://apache.org
 *  *
 *  * Unless required by applicable law or agreed to in writing, software
 *  * distributed under the License is distributed on an "AS IS" BASIS,
 *  * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  * See the License for the specific language governing permissions and
 *  * limitations under the License.
 *  *
 *
 */
package org.summerboot.jexpress.integration.ldap.ssl;


import org.summerboot.jexpress.security.ssl.SslConnectionFactory;
import org.summerboot.jexpress.security.ssl.SslUtil;

import javax.net.SocketFactory;
import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class LdapSslConnectionFactory5 extends SocketFactory {

    protected static final AtomicReference<LdapSslConnectionFactory5> defaultFactory = new AtomicReference<>();

    protected final SSLSocketFactory sf;
    public static String TLS_PROTOCOL = SslUtil.DEFAULT_PROTOCOL;
    protected static KeyManager[] KMS;
    protected static TrustManager[] TMS;
    protected static String[] TLS_GROUPS = SslUtil.DEFAULT_TLS_GROUPS.split(",\\s*"); // REF283-5
    protected static String[] TLS_CIPHER_SUITES; // REF283-11

    public static void init(KeyManagerFactory kmf, TrustManagerFactory tmf, String protocol) {
        init(kmf, tmf, protocol, TLS_GROUPS); // REF283-5
    }

    public static void init(KeyManagerFactory kmf, TrustManagerFactory tmf, String protocol, String[] groups) {
        init(kmf, tmf, protocol, null, groups); // REF283-11
    }

    // REF283-11
    public static void init(KeyManagerFactory kmf, TrustManagerFactory tmf, String protocol, String[] cipherSuites, String[] groups) {
        TLS_CIPHER_SUITES = cipherSuites;
        TLS_GROUPS = groups;
        KMS = kmf == null ? null : kmf.getKeyManagers();
        TMS = tmf == null ? null : tmf.getTrustManagers();
        if (protocol != null) {
            TLS_PROTOCOL = protocol;
        }
    }

    public LdapSslConnectionFactory5() {
        try {
            SSLContext sslCtx = SslUtil.buildSSLContext(KMS, TMS, TLS_PROTOCOL);
            sf = new SslConnectionFactory(sslCtx.getSocketFactory(), TLS_CIPHER_SUITES, TLS_GROUPS); // REF283-5, REF283-11
        } catch (IOException | GeneralSecurityException ex) {
            throw new RuntimeException(ex);
        }
    }

    public static SocketFactory getDefault() {
        final LdapSslConnectionFactory5 value = defaultFactory.get();
        if (value == null) {
            defaultFactory.compareAndSet(null, new LdapSslConnectionFactory5());
            return defaultFactory.get();
        }
        return value;
    }

    @Override
    public Socket createSocket(final String host, final int port) throws IOException {
        return sf.createSocket(host, port);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        return sf.createSocket(host, port, localHost, localPort);
    }

    @Override
    public Socket createSocket(final InetAddress host, int port) throws IOException {
        return sf.createSocket(host, port);
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
        return sf.createSocket(address, port, localAddress, localPort);
    }
}
