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


import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jcajce.spec.MLDSAParameterSpec;
import org.bouncycastle.jcajce.spec.MLKEMParameterSpec;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PKCS8Generator;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.openssl.jcajce.JcaPKCS8Generator;
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8EncryptorBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.summerboot.jexpress.util.runtime.ApplicationUtil;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.Set;


/**
 * REF283-19.6: the key material of the template folder is not shipped any more. When the first start needs one of these files, it is generated here with a
 * new key pair, so no two deployments share a private key, and no private key is published with jExpress.
 * <p>
 * The aliases and the password ({@link #PASSWORD}) are the same as before, so the generated cfg files work without any change:
 * <ul>
 * <li>keystore.p12: private keys and self-signed certificates of server1_2048, server1_4096, server2_2048, server2_4096, server3_2048 and server3_4096 (.jexpress.org)</li>
 * <li>truststore.p12: the certificates of the keystore.p12 in the same folder, truststore_empty.p12 only the ones of server1</li>
 * <li>jwt_private.key (encrypted PKCS#8) and jwt_public.key: new RSA 4096 key pair</li>
 * <li>keystore_ml-kem-1024.p12, truststore_ml-kem-1024.p12, jwt_private_ml-kem-1024.key, jwt_public_ml-kem-1024.key: new ML-KEM-1024 key, issued by a new ML-DSA-87 CA</li>
 * </ul>
 * A trust store or the other file of a key pair is derived from the key store or key file in the same folder, which is generated first if it does not exist.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public final class TemplateKeys {


    /**
     * test.p12.password of application-test.properties in the template folder, the file {@code GrpcTestHelper} reads too (default changeit)
     *
     * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
     */
    public static final String PASSWORD = readPassword();


    public static final String KEYSTORE = "keystore.p12";
    public static final String TRUSTSTORE = "truststore.p12";
    public static final String TRUSTSTORE_SERVER1_ONLY = "truststore_empty.p12";
    public static final String JWT_PRIVATE = "jwt_private.key";
    public static final String JWT_PUBLIC = "jwt_public.key";


    public static final String KEYSTORE_ML_KEM = "keystore_ml-kem-1024.p12";
    public static final String TRUSTSTORE_ML_KEM = "truststore_ml-kem-1024.p12";
    public static final String JWT_PRIVATE_ML_KEM = "jwt_private_ml-kem-1024.key";
    public static final String JWT_PUBLIC_ML_KEM = "jwt_public_ml-kem-1024.key";
    public static final String ML_KEM_ALIAS = "server1_ml-kem-1024.jexpress.org";
    public static final String ML_KEM_CA_ALIAS = "mlkem-ca.jexpress.org";


    private static final Set<String> TEMPLATES = Set.of(KEYSTORE, TRUSTSTORE, TRUSTSTORE_SERVER1_ONLY, JWT_PRIVATE, JWT_PUBLIC,
            KEYSTORE_ML_KEM, TRUSTSTORE_ML_KEM, JWT_PRIVATE_ML_KEM, JWT_PUBLIC_ML_KEM);
    private static final long VALID_DAYS = 3650L;
    private static final SecureRandom RANDOM = new SecureRandom();


    private TemplateKeys() {
    }

    private static String readPassword() {
        Properties properties = ApplicationUtil.getPropertiesFromResource("application-test.properties", TemplateKeys.class.getClassLoader());
        String password = properties.getProperty("test.p12.password");
        if (password == null || password.isEmpty()) {
            throw new IllegalStateException("test.p12.password is missing in application-test.properties");
        }
        return password;
    }


    /**
     * @return true if the template file is generated here, instead of being copied from the template folder
     */
    public static boolean isKeyTemplate(String srcFileName) {
        return TEMPLATES.contains(srcFileName);
    }


    /**
     * Generates the file the template stands for. It does nothing if the target exists.
     *
     * @param target      the file to create
     * @param srcFileName the name of the template, one of the file names of this class
     */
    public static synchronized Path create(Path target, String srcFileName) throws Exception {
        target = target.toAbsolutePath();
        if (Files.exists(target)) {
            return target;
        }
        if (!isKeyTemplate(srcFileName)) {
            throw new IllegalArgumentException("not a key template: " + srcFileName);
        }
        Files.createDirectories(target.getParent());
        switch (srcFileName) {
            case KEYSTORE -> writeStore(target, rsaKeyStore());
            case TRUSTSTORE -> writeStore(target, trustStoreOf(siblingOf(target, KEYSTORE), null));
            case TRUSTSTORE_SERVER1_ONLY -> writeStore(target, trustStoreOf(siblingOf(target, KEYSTORE), "server1_"));
            case JWT_PRIVATE, JWT_PUBLIC -> createRsaJwtKey(target, srcFileName);
            case KEYSTORE_ML_KEM -> writeStore(target, mlKemKeyStore());
            case TRUSTSTORE_ML_KEM -> writeStore(target, mlKemTrustStore(siblingOf(target, KEYSTORE_ML_KEM)));
            default -> createMlKemJwtKey(target, srcFileName);
        }
        restrictToOwner(target);
        return target;
    }


    private static Path siblingOf(Path target, String name) throws Exception {
        Path sibling = target.resolveSibling(name);
        if (!Files.exists(sibling)) {
            create(sibling, name);
        }
        return sibling;
    }


    // ---- RSA TLS ----


    private static KeyStore rsaKeyStore() throws Exception {
        KeyStore ks = newKeyStore();
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        for (int n = 1; n <= 3; n++) {
            for (int bits : new int[]{2048, 4096}) {
                generator.initialize(bits);
                KeyPair kp = generator.generateKeyPair();
                String alias = "server" + n + "_" + bits + ".jexpress.org";
                ks.setKeyEntry(alias, kp.getPrivate(), PASSWORD.toCharArray(), new Certificate[]{rsaCertificate(kp, alias, "server" + n + "." + bits)});
            }
        }
        return ks;
    }


    private static X509Certificate rsaCertificate(KeyPair kp, String alias, String host) throws Exception {
        X500Name name = new X500Name("EMAILADDRESS=admin@jexpress.org, CN=" + alias + ", OU=jExpress.org, O=summerboot.org, L=Toronto, ST=Ontario, C=CA");
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(name, serial(), notBefore(), notAfter(), name, kp.getPublic());
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature | KeyUsage.keyEncipherment));
        builder.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(new KeyPurposeId[]{KeyPurposeId.id_kp_serverAuth, KeyPurposeId.id_kp_clientAuth}));
        builder.addExtension(Extension.subjectAlternativeName, false, new GeneralNames(new GeneralName[]{
                new GeneralName(GeneralName.dNSName, host + ".jexpress.org"),
                new GeneralName(GeneralName.dNSName, host + ".summerboot.org"),
                new GeneralName(GeneralName.dNSName, "localhost"),
                new GeneralName(GeneralName.iPAddress, "127.0.0.1")}));
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(kp.getPrivate());
        return new JcaX509CertificateConverter().getCertificate(builder.build(signer));
    }


    private static KeyStore trustStoreOf(Path keyStoreFile, String aliasPrefix) throws Exception {
        KeyStore source = loadStore(keyStoreFile);
        KeyStore trust = newKeyStore();
        for (String alias : Collections.list(source.aliases())) {
            if (aliasPrefix == null || alias.startsWith(aliasPrefix)) {
                trust.setCertificateEntry(alias, source.getCertificate(alias));
            }
        }
        return trust;
    }


    // ---- JWT RSA ----


    private static void createRsaJwtKey(Path target, String srcFileName) throws Exception {
        Path privateFile = target.resolveSibling(JWT_PRIVATE);
        Path publicFile = target.resolveSibling(JWT_PUBLIC);
        boolean wantPrivate = JWT_PRIVATE.equals(srcFileName);
        if (!wantPrivate && Files.exists(privateFile)) {// the key pair is already there, only its public key is missing
            PrivateKey privateKey = EncryptorUtil.loadPrivateKey(privateFile.toFile(), PASSWORD.toCharArray());
            if (!(privateKey instanceof RSAPrivateCrtKey rsa)) {
                throw new IllegalStateException(privateFile + " is not an RSA key, cannot derive " + target);
            }
            PublicKey publicKey = KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(rsa.getModulus(), rsa.getPublicExponent()));
            writePublicKey(target, publicKey);
            return;
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(4096);
        KeyPair kp = generator.generateKeyPair();
        if (wantPrivate) {
            writePrivateKey(target, kp.getPrivate());
            if (!Files.exists(publicFile)) {
                writePublicKey(publicFile, kp.getPublic());
                restrictToOwner(publicFile);
            }
        } else {// neither exists: the pair is created together, so they match
            writePublicKey(target, kp.getPublic());
            writePrivateKey(privateFile, kp.getPrivate());
            restrictToOwner(privateFile);
        }
    }


    // ---- ML-KEM ----


    private static KeyStore mlKemKeyStore() throws Exception {
        Provider bc = new BouncyCastleProvider();
        KeyPairGenerator kemGenerator = KeyPairGenerator.getInstance("ML-KEM", bc);
        kemGenerator.initialize(MLKEMParameterSpec.ml_kem_1024);
        KeyPair kem = kemGenerator.generateKeyPair();


        // ML-KEM cannot sign, so its certificate is issued by a new ML-DSA-87 CA
        KeyPairGenerator caGenerator = KeyPairGenerator.getInstance("ML-DSA", bc);
        caGenerator.initialize(MLDSAParameterSpec.ml_dsa_87);
        KeyPair ca = caGenerator.generateKeyPair();


        ContentSigner signer = new JcaContentSignerBuilder("ML-DSA-87").setProvider(bc).build(ca.getPrivate());
        X500Name caName = new X500Name("CN=" + ML_KEM_CA_ALIAS);
        JcaX509CertificateConverter converter = new JcaX509CertificateConverter().setProvider(bc);
        X509Certificate caCert = converter.getCertificate(new JcaX509v3CertificateBuilder(caName, serial(), notBefore(), notAfter(), caName, ca.getPublic()).build(signer));
        X509Certificate kemCert = converter.getCertificate(new JcaX509v3CertificateBuilder(caName, serial(), notBefore(), notAfter(),
                new X500Name("CN=" + ML_KEM_ALIAS), kem.getPublic()).build(signer));


        KeyStore ks = newKeyStore();
        ks.setKeyEntry(ML_KEM_ALIAS, kem.getPrivate(), PASSWORD.toCharArray(), new Certificate[]{kemCert, caCert});
        return ks;
    }


    private static KeyStore mlKemTrustStore(Path keyStoreFile) throws Exception {
        Certificate[] chain = loadStore(keyStoreFile).getCertificateChain(ML_KEM_ALIAS);
        KeyStore trust = newKeyStore();
        trust.setCertificateEntry(ML_KEM_CA_ALIAS, chain[1]);
        trust.setCertificateEntry(ML_KEM_ALIAS, chain[0]);
        return trust;
    }


    private static void createMlKemJwtKey(Path target, String srcFileName) throws Exception {
        char[] password = PASSWORD.toCharArray();
        KeyPair kp = EncryptorUtil.loadKeyPair(EncryptorUtil.KeyFileType.PKCS12, siblingOf(target, KEYSTORE_ML_KEM).toFile(), password, ML_KEM_ALIAS, PASSWORD.toCharArray());
        if (JWT_PRIVATE_ML_KEM.equals(srcFileName)) {
            writePrivateKey(target, kp.getPrivate());
        } else {
            writePublicKey(target, kp.getPublic());
        }
    }


    // ---- files ----


    private static KeyStore newKeyStore() throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        return ks;
    }


    private static KeyStore loadStore(Path file) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(file)) {
            ks.load(in, PASSWORD.toCharArray());
        }
        return ks;
    }


    private static void writeStore(Path target, KeyStore ks) throws Exception {
        try (OutputStream out = Files.newOutputStream(target)) {
            ks.store(out, PASSWORD.toCharArray());
        }
    }


    private static void writePublicKey(Path target, PublicKey publicKey) throws IOException {
        try (Writer out = Files.newBufferedWriter(target); JcaPEMWriter pem = new JcaPEMWriter(out)) {
            pem.writeObject(publicKey);
        }
    }


    private static void writePrivateKey(Path target, PrivateKey privateKey) throws Exception {
        var encryptor = new JceOpenSSLPKCS8EncryptorBuilder(PKCS8Generator.AES_256_CBC).setPassword(PASSWORD.toCharArray()).setProvider(new BouncyCastleProvider()).build();
        try (Writer out = Files.newBufferedWriter(target); JcaPEMWriter pem = new JcaPEMWriter(out)) {
            pem.writeObject(new JcaPKCS8Generator(privateKey, encryptor));
        }
    }


    /**
     * best effort, the file system may not support it
     */
    private static void restrictToOwner(Path file) {
        File f = file.toFile();
        f.setReadable(false, false);
        f.setWritable(false, false);
        f.setReadable(true, true);
        f.setWritable(true, true);
    }


    private static BigInteger serial() {
        return new BigInteger(127, RANDOM).add(BigInteger.ONE);
    }


    private static Date notBefore() {
        return new Date(System.currentTimeMillis() - 86_400_000L);
    }


    private static Date notAfter() {
        return new Date(System.currentTimeMillis() + VALID_DAYS * 86_400_000L);
    }


    /**
     * @return the names of the files generated here
     */
    public static List<String> templateNames() {
        return List.copyOf(TEMPLATES);
    }
}
