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
package org.summerboot.jexpress.security.ssl;


import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.security.GeneralSecurityException;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */

public class SslConnectionFactory extends SSLSocketFactory {
    protected final SSLSocketFactory sf;
    protected final SSLParameters namedGroupsParameters; // REF283-3.P1
    protected final String[] cipherSuites; // REF283-11: null means the JDK default

    /**
     * Creates an SslConnectionFactory with the specified KeyManagerFactory and TrustManagerFactory.
     *
     * @param kmf
     * @param tmf
     * @param protocol default TLSv1.3 if null
     */
    public SslConnectionFactory(KeyManagerFactory kmf, TrustManagerFactory tmf, String protocol) throws GeneralSecurityException, IOException {
        this(kmf == null ? null : kmf.getKeyManagers(),
                tmf == null ? null : tmf.getTrustManagers(),
                protocol);
    }

    /**
     * Creates an SslConnectionFactory with the specified KeyManagers and TrustManagers.
     *
     * @param kms
     * @param tms
     * @param protocol
     * @throws GeneralSecurityException
     * @throws IOException
     */
    public SslConnectionFactory(KeyManager[] kms, TrustManager[] tms, String protocol) throws GeneralSecurityException, IOException {
        this(kms, tms, protocol, (String[]) null); // REF283-3.P1
    }

    /**
     * @param groups TLS key exchange groups in preference order, JDK default if null or empty
     */
    public SslConnectionFactory(KeyManager[] kms, TrustManager[] tms, String protocol, String... groups) throws GeneralSecurityException, IOException {
        this(kms, tms, protocol, null, true, groups); // REF283-16.12h: hardened cipher suites by default, like the 5-arg one
    }

    /**
     * REF283-11
     *
     * @param cipherSuites ssl.CipherSuites, null or empty means SecurityUtil.CIPHER_SUITES
     * @param groups       TLS key exchange groups in preference order, JDK default if null or empty
     */
    public SslConnectionFactory(KeyManager[] kms, TrustManager[] tms, String protocol, String[] cipherSuites, String[] groups) throws GeneralSecurityException, IOException {
        this(kms, tms, protocol, cipherSuites, true, groups); // REF283-11
    }

    // REF283-11
    private SslConnectionFactory(KeyManager[] kms, TrustManager[] tms, String protocol, String[] cipherSuites, boolean applyCipherSuites, String[] groups) throws GeneralSecurityException, IOException {
        SSLContext sslCtx = SslUtil.buildSSLContext(kms, tms, protocol == null ? SslUtil.DEFAULT_PROTOCOL : protocol);
        sf = sslCtx.getSocketFactory();
        namedGroupsParameters = SslUtil.buildNamedGroupsParameters(groups); // REF283-3.P1
        this.cipherSuites = applyCipherSuites ? SslUtil.supportedCipherSuites(cipherSuites, sf.getSupportedCipherSuites()) : null; // REF283-11
    }


    /**
     * REF283-5: Creates an SslConnectionFactory with the specified SSLSocketFactory.
     *
     * @param sf
     */
    public SslConnectionFactory(SSLSocketFactory sf) {
        this(sf, (String[]) null);
    }

    /**
     * REF283-5: Creates an SslConnectionFactory with the specified SSLSocketFactory and TLS key exchange groups.
     *
     * @param groups TLS key exchange groups in preference order, JDK default if null or empty
     */
    public SslConnectionFactory(SSLSocketFactory sf, String... groups) {
        this.sf = sf;
        this.namedGroupsParameters = SslUtil.buildNamedGroupsParameters(groups);
        this.cipherSuites = null; // REF283-11
    }

    /**
     * REF283-11: Creates an SslConnectionFactory with the specified SSLSocketFactory, TLS cipher suites and key exchange groups.
     *
     * @param cipherSuites ssl.CipherSuites, null or empty means SecurityUtil.CIPHER_SUITES
     * @param groups       TLS key exchange groups in preference order, JDK default if null or empty
     */
    public SslConnectionFactory(SSLSocketFactory sf, String[] cipherSuites, String[] groups) {
        this.sf = sf;
        this.namedGroupsParameters = SslUtil.buildNamedGroupsParameters(groups);
        this.cipherSuites = SslUtil.supportedCipherSuites(cipherSuites, sf.getSupportedCipherSuites()); // REF283-11
    }

    public SSLSocketFactory getSSLSocketFactory() {
        return sf;
    }

    // REF283-3.P1, REF283-11
    protected Socket applyNamedGroups(Socket socket) {
        if ((namedGroupsParameters != null || cipherSuites != null) && socket instanceof SSLSocket sslSocket) {
            SSLParameters params = sslSocket.getSSLParameters();
            if (namedGroupsParameters != null) {
                params.setNamedGroups(namedGroupsParameters.getNamedGroups());
            }
            if (cipherSuites != null) { // REF283-11
                params.setCipherSuites(cipherSuites);
            }
            sslSocket.setSSLParameters(params);
        }
        return socket;
    }

    @Override
    public Socket createSocket() throws IOException {
        return applyNamedGroups(sf.createSocket());
    }

    @Override
    public Socket createSocket(final String host, final int port) throws IOException {
        return applyNamedGroups(sf.createSocket(host, port));
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        return applyNamedGroups(sf.createSocket(host, port, localHost, localPort));
    }

    @Override
    public Socket createSocket(final InetAddress host, int port) throws IOException {
        return applyNamedGroups(sf.createSocket(host, port));
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
        return applyNamedGroups(sf.createSocket(address, port, localAddress, localPort));
    }

    @Override
    public String[] getDefaultCipherSuites() {
        return sf.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return sf.getSupportedCipherSuites();
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return applyNamedGroups(sf.createSocket(s, host, port, autoClose));
    }
}
