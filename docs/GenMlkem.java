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


import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jcajce.spec.MLDSAParameterSpec;
import org.bouncycastle.jcajce.spec.MLKEMParameterSpec;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PKCS8Generator;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.openssl.jcajce.JcaPKCS8Generator;
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8EncryptorBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.FileOutputStream;
import java.io.FileWriter;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.Provider;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Date;

/**
 * Generates the ML-KEM-1024 sample files used with algorithm.Asymmetric=ML-KEM-1024 (all passwords: changeit):
 * keystore_ml-kem-1024.p12, truststore_ml-kem-1024.p12, jwt_public_ml-kem-1024.key, jwt_private_ml-kem-1024.key
 * <p>
 * Needs BouncyCastle 1.87 (bcprov, bcpkix, bcutil) and JDK 21+, no compilation required (OpenSSL < 3.5 has no ML-KEM):
 * java -cp "bcprov-jdk18on-1.87.jar;bcpkix-jdk18on-1.87.jar;bcutil-jdk18on-1.87.jar" docs/GenMlKem.java <output dir>
 * Use ':' instead of ';' as the classpath separator on Linux/macOS.
 *
 */
public class GenMlKem {

    /*
    PowerShell(Windows):
cd c:\workspace\jExpress
$m = "$env:USERPROFILE\.m2\repository\org\bouncycastle"
$cp = "$m\bcprov-jdk18on\1.87\bcprov-jdk18on-1.87.jar;$m\bcpkix-jdk18on\1.87\bcpkix-jdk18on-1.87.jar;$m\bcutil-jdk18on\1.87\bcutil-jdk18on-1.87.jar"
java -cp $cp docs\GenMlKem.java jexpress-core\src\main\resources\org\summerboot\jexpress\template
     */
    public static void main(String[] args) throws Exception {
        String dir = args.length > 0 ? args[0] : ".";
        char[] pwd = "changeit".toCharArray();
        Provider bc = new BouncyCastleProvider();

        KeyPairGenerator kg = KeyPairGenerator.getInstance("ML-KEM", bc);
        kg.initialize(MLKEMParameterSpec.ml_kem_1024);
        KeyPair kem = kg.generateKeyPair();

        // ML-KEM cannot sign, so its certificate is issued by a throw-away ML-DSA-87 CA
        KeyPairGenerator dg = KeyPairGenerator.getInstance("ML-DSA", bc);
        dg.initialize(MLDSAParameterSpec.ml_dsa_87);
        KeyPair ca = dg.generateKeyPair();

        Date from = new Date(System.currentTimeMillis() - 86400000L);
        Date to = new Date(System.currentTimeMillis() + 3650L * 86400000L);
        var signer = new JcaContentSignerBuilder("ML-DSA-87").setProvider(bc).build(ca.getPrivate());
        X500Name caName = new X500Name("CN=mlkem-ca.jexpress.org");
        X509Certificate caCert = new JcaX509CertificateConverter().setProvider(bc).getCertificate(
                new JcaX509v3CertificateBuilder(caName, BigInteger.ONE, from, to, caName, ca.getPublic()).build(signer));
        X509Certificate kemCert = new JcaX509CertificateConverter().setProvider(bc).getCertificate(
                new JcaX509v3CertificateBuilder(caName, BigInteger.TWO, from, to,
                        new X500Name("CN=server1_ml-kem-1024.jexpress.org"), kem.getPublic()).build(signer));

        String alias = "server1_ml-kem-1024.jexpress.org";
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry(alias, kem.getPrivate(), pwd, new Certificate[]{kemCert, caCert});
        try (FileOutputStream o = new FileOutputStream(dir + "/keystore_ml-kem-1024.p12")) {
            ks.store(o, pwd);
        }
        KeyStore ts = KeyStore.getInstance("PKCS12");
        ts.load(null, null);
        ts.setCertificateEntry("mlkem-ca.jexpress.org", caCert);
        ts.setCertificateEntry(alias, kemCert);
        try (FileOutputStream o = new FileOutputStream(dir + "/truststore_ml-kem-1024.p12")) {
            ts.store(o, pwd);
        }

        try (JcaPEMWriter w = new JcaPEMWriter(new FileWriter(dir + "/jwt_public_ml-kem-1024.key"))) {
            w.writeObject(kem.getPublic());
        }
        var enc = new JceOpenSSLPKCS8EncryptorBuilder(PKCS8Generator.AES_256_CBC).setPassword(pwd).setProvider(bc).build();
        try (JcaPEMWriter w = new JcaPEMWriter(new FileWriter(dir + "/jwt_private_ml-kem-1024.key"))) {
            w.writeObject(new JcaPKCS8Generator(kem.getPrivate(), enc));
        }
        System.out.println("Generated into " + dir);
    }
}