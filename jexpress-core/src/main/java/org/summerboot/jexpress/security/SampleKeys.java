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
package org.summerboot.jexpress.security;

import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.summerboot.jexpress.boot.config.DeferredLog;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/**
 * REF283-19.6: the key stores, trust stores and JWT public keys in the template folder (keystore*.p12, truststore*.p12, jwt_public*.key) are copied to the
 * config folder at the first start and are enabled by the generated cfg files. Their private keys are published with jExpress (and the password is changeit),
 * so a service that keeps using them can be impersonated, or its JWTs forged, by anyone.
 * This class recognizes these keys by the public key (the key bits of the SubjectPublicKeyInfo, whatever the file format, password or alias is),
 * read from the template folder itself, so it never has to be updated when the samples are regenerated.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public final class SampleKeys {
    private static final DeferredLog log = DeferredLog.of(SampleKeys.class);

    static final String TEMPLATE_FOLDER = "/org/summerboot/jexpress/template/";
    /**
     * the key and trust stores of the template folder, all with the password changeit
     */
    static final List<String> SAMPLE_KEYSTORES = List.of("keystore.p12", "keystore_ml-kem-1024.p12", "truststore.p12", "truststore_ml-kem-1024.p12", "truststore_empty.p12");
    /**
     * the public keys of the template folder (the private ones are the encrypted jwt_private*.key)
     */
    static final List<String> SAMPLE_PUBLIC_KEY_FILES = List.of("jwt_public.key", "jwt_public_ml-kem-1024.key");
    private static final char[] SAMPLE_PASSWORD = "changeit".toCharArray();

    private static volatile Set<String> fingerprints;

    private SampleKeys() {
    }

    /**
     * @return the fingerprints (SHA-256, hex) of the public keys of the sample key stores, trust stores and public key files
     */
    static Set<String> fingerprints() {
        Set<String> result = fingerprints;
        if (result == null) {
            synchronized (SampleKeys.class) {
                result = fingerprints;
                if (result == null) {
                    result = loadFingerprints();
                    fingerprints = result;
                }
            }
        }
        return result;
    }

    private static Set<String> loadFingerprints() {
        Set<String> set = new HashSet<>();
        for (String name : SAMPLE_KEYSTORES) {
            try (InputStream in = SampleKeys.class.getResourceAsStream(TEMPLATE_FOLDER + name)) {
                if (in == null) {
                    continue;
                }
                KeyStore keyStore = KeyStore.getInstance("PKCS12");// the samples are PKCS12 whatever keystore.type is configured
                keyStore.load(in, SAMPLE_PASSWORD.clone());
                for (String alias : Collections.list(keyStore.aliases())) {
                    Certificate[] chain = keyStore.getCertificateChain(alias);
                    if (chain == null) {
                        chain = new Certificate[]{keyStore.getCertificate(alias)};
                    }
                    for (Certificate certificate : chain) {
                        if (certificate != null) {
                            set.add(fingerprint(certificate));
                        }
                    }
                }
            } catch (Exception ex) {
                log.debug("sample key store " + name + " is skipped: " + ex);// e.g. an algorithm that this JDK does not support
            }
        }
        for (String name : SAMPLE_PUBLIC_KEY_FILES) {
            try (InputStream in = SampleKeys.class.getResourceAsStream(TEMPLATE_FOLDER + name)) {
                if (in != null) {
                    set.add(fingerprintOfPublicKeyFile(in.readAllBytes()));
                }
            } catch (Exception ex) {
                log.debug("sample public key " + name + " is skipped: " + ex);
            }
        }
        return Set.copyOf(set);
    }

    /**
     * @return SHA-256 (hex) of the key bits of the SubjectPublicKeyInfo, so the AlgorithmIdentifier encoding of the file does not matter
     */
    private static String fingerprint(SubjectPublicKeyInfo spki) throws java.security.GeneralSecurityException {
        byte[] keyBits = spki.getPublicKeyData().getBytes();
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(keyBits));
    }

    static String fingerprint(Certificate certificate) throws java.security.GeneralSecurityException, java.security.cert.CertificateEncodingException {
        return fingerprint(org.bouncycastle.asn1.x509.Certificate.getInstance(certificate.getEncoded()).getSubjectPublicKeyInfo());
    }

    /**
     * @param bytes a "-----BEGIN PUBLIC KEY-----" PEM, or an X.509 certificate (PEM or DER)
     */
    static String fingerprintOfPublicKeyFile(byte[] bytes) throws java.security.GeneralSecurityException {
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        final String begin = "-----BEGIN PUBLIC KEY-----";
        final String end = "-----END PUBLIC KEY-----";
        int from = text.indexOf(begin);
        int to = text.indexOf(end);
        if (from >= 0 && to > from) {
            byte[] spki = Base64.getMimeDecoder().decode(text.substring(from + begin.length(), to).replaceAll("\\s", ""));
            return fingerprint(SubjectPublicKeyInfo.getInstance(spki));
        }
        return fingerprint(CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(bytes)));
    }

    /**
     * @return true if the file is a public key file (PEM public key, or X.509 certificate) of the sample, false if it is not or cannot be read
     * (the loading of the key reports that)
     */
    public static boolean isSamplePublicKeyFile(File file) {
        if (file == null) {
            return false;
        }
        try {
            return fingerprints().contains(fingerprintOfPublicKeyFile(Files.readAllBytes(file.toPath())));
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * @param alias the entry to check, every entry (key entries and trusted certificates) if blank
     * @return the aliases of the entries whose certificate (the first of the chain of a key entry) holds a sample key
     */
    public static List<String> findInKeyStore(KeyStore keyStore, String alias) throws KeyStoreException, java.security.GeneralSecurityException {
        Set<String> samples = fingerprints();
        List<String> found = new ArrayList<>();
        if (samples.isEmpty()) {
            return found;
        }
        List<String> aliases = alias == null || alias.isBlank() ? Collections.list(keyStore.aliases()) : List.of(alias);
        for (String a : aliases) {
            Certificate certificate = keyStore.getCertificate(a);
            if (certificate != null && samples.contains(fingerprint(certificate))) {
                found.add(a);
            }
        }
        return found;
    }

    /**
     * @param password the password of the store, wiped after the use
     * @return the aliases of the entries that hold a sample key, empty if there is none or the store cannot be read (the loading of the store reports that)
     */
    public static List<String> findInKeyStoreFile(String path, char[] password, String alias) {
        try (InputStream in = new FileInputStream(path)) {
            KeyStore keyStore = EncryptionUtil.getKeystoreInstance();
            keyStore.load(in, password);
            return findInKeyStore(keyStore, alias);
        } catch (Exception ex) {
            log.debug("sample key check of " + path + " is skipped: " + ex);
            return List.of();
        } finally {
            if (password != null) {
                Arrays.fill(password, '\0');
            }
        }
    }

    /**
     * @param configKey the config key that points to the key, e.g. nio.server.ssl.KeyStore
     * @param file      the key file
     * @param what      what it is, e.g. "uses the sample key of alias [server1_2048.jexpress.org]"
     * @param risk      what anyone can do with the published private key
     */
    public static String message(String configKey, String file, String what, String risk) {
        return configKey + " (" + file + ") " + what + ", a sample that comes with jExpress. Its private key is published, so " + risk
                + ". Use your own key and certificate. For development only, set security.allowSampleKeys=true in boot.conf";
    }
}
