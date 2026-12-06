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

import org.bouncycastle.jcajce.SecretKeyWithEncapsulation;
import org.bouncycastle.jcajce.spec.KEMExtractSpec;
import org.bouncycastle.jcajce.spec.KEMGenerateSpec;
import org.bouncycastle.jcajce.spec.MLKEMParameterSpec;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.Key;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;

/**
 * REF283-3.P1, REF283-5:
 * Post-quantum data envelope: ML-KEM (FIPS 203) encapsulates a fresh AES-256 key, AES-256-GCM encrypts the data.
 * <p>
 * Envelope format: MAGIC(4) | VERSION(1) | KEM_ID(1) | KEM_CIPHERTEXT_LEN(4) | KEM_CIPHERTEXT | IV(12) | AES-GCM(ciphertext + 128-bit tag).
 * The header is authenticated as GCM AAD, so the algorithm id cannot be downgraded or altered.
 * <p>
 * Hybrid envelope (ML-KEM + X25519, secure if either one holds): KEM_ID = 0x10 | KemType id, header additionally carries EPK_LEN(2) | EPHEMERAL_X25519_PUBLIC_KEY,
 * the AES key is HKDF-SHA256(ML-KEM secret || X25519 secret, salt = header).
 * <p>
 * Signed envelope (sender authentication): SIGNED_MAGIC(4) | SIG_LEN(4) | SIGNATURE | envelope, signed with ML-DSA, EdDSA or ECDSA (SHA-384).
 * Uses the shared {@link BcProvider} and does not depend on {@link EncryptorUtil} static configuration.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */

public class PqcKemUtil {

    public enum KemType {
        ML_KEM_768((byte) 1, "ML-KEM-768", MLKEMParameterSpec.ml_kem_768),
        ML_KEM_1024((byte) 2, "ML-KEM-1024", MLKEMParameterSpec.ml_kem_1024);

        final byte id;
        final String keyAlgorithm;
        final MLKEMParameterSpec spec;

        KemType(byte id, String keyAlgorithm, MLKEMParameterSpec spec) {
            this.id = id;
            this.keyAlgorithm = keyAlgorithm;
            this.spec = spec;
        }

        static KemType of(byte id) throws GeneralSecurityException {
            for (KemType t : values()) {
                if (t.id == id) {
                    return t;
                }
            }
            throw new GeneralSecurityException("Unsupported KEM id: " + id);
        }

        static KemType of(PublicKey key) throws GeneralSecurityException {
            String name = key.getAlgorithm();
            // keys loaded from X.509/PKCS#8 only report the generic "ML-KEM", the parameter set is in the key itself
            if (key instanceof org.bouncycastle.jcajce.interfaces.MLKEMKey mk && mk.getParameterSpec() != null) {
                name = mk.getParameterSpec().getName();
            }
            for (KemType t : values()) {
                if (t.keyAlgorithm.equalsIgnoreCase(name)) {
                    return t;
                }
            }
            throw new GeneralSecurityException("Not an ML-KEM-768/1024 public key: " + key.getAlgorithm());
        }
    }

    /**
     * Keys loaded through another provider (e.g. the JDK 24+ one) are re-imported into BouncyCastle,
     * so the ML-KEM parameter set is known and the KEM operations accept them.
     */
    private static PublicKey toBc(PublicKey key) throws GeneralSecurityException {
        if (key instanceof org.bouncycastle.jcajce.interfaces.MLKEMKey) {
            return key;
        }
        return KeyFactory.getInstance("ML-KEM", bc()).generatePublic(new X509EncodedKeySpec(key.getEncoded()));
    }

    private static PrivateKey toBc(PrivateKey key) throws GeneralSecurityException {
        if (key instanceof org.bouncycastle.jcajce.interfaces.MLKEMKey) {
            return key;
        }
        return KeyFactory.getInstance("ML-KEM", bc()).generatePrivate(new PKCS8EncodedKeySpec(key.getEncoded()));
    }

    private static Provider bc() {
        return BcProvider.provider();
    }

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] MAGIC = "JXPQ".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] SIGNED_MAGIC = "JXPS".getBytes(StandardCharsets.US_ASCII);
    private static final byte VERSION = 1;
    private static final byte HYBRID_FLAG = 0x10;
    private static final int HEADER_FIXED_LEN = MAGIC.length + 1 + 1 + 4;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int AES_KEY_BITS = 256;
    private static final int MAX_SIGNATURE_BYTES = 8192; // ML-DSA-87 signature is 4627 bytes
    private static final byte[] HKDF_INFO = "JXPQ-HYBRID-v1".getBytes(StandardCharsets.US_ASCII);

    /**
     * @return ML-KEM-1024 key pair (default, CNSA 2.0)
     */
    public static KeyPair generateKeyPair() throws NoSuchAlgorithmException, InvalidAlgorithmParameterException {
        return generateKeyPair(KemType.ML_KEM_1024);
    }

    public static KeyPair generateKeyPair(KemType type) throws NoSuchAlgorithmException, InvalidAlgorithmParameterException {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("ML-KEM", bc());
        kpg.initialize(type.spec, RANDOM);
        return kpg.generateKeyPair();
    }

    public static KeyPair generateX25519KeyPair() throws NoSuchAlgorithmException {
        return KeyPairGenerator.getInstance("X25519").generateKeyPair();
    }

    public static byte[] encrypt(PublicKey publicKey, byte[] plainData) throws GeneralSecurityException {
        publicKey = toBc(publicKey);
        KemType type = KemType.of(publicKey);
        KeyGenerator kg = KeyGenerator.getInstance("ML-KEM", bc());
        kg.init(new KEMGenerateSpec(publicKey, "AES", AES_KEY_BITS), RANDOM);
        SecretKeyWithEncapsulation sk = (SecretKeyWithEncapsulation) kg.generateKey();
        byte[] kemCiphertext = sk.getEncapsulation();

        byte[] header = ByteBuffer.allocate(HEADER_FIXED_LEN + kemCiphertext.length)
                .put(MAGIC).put(VERSION).put(type.id).putInt(kemCiphertext.length).put(kemCiphertext).array();
        return seal(sk.getEncoded(), header, plainData);
    }

    public static byte[] decrypt(PrivateKey privateKey, byte[] envelope) throws GeneralSecurityException {
        if (envelope == null || envelope.length < HEADER_FIXED_LEN + IV_BYTES + TAG_BITS / 8) {
            throw new GeneralSecurityException("Invalid envelope");
        }
        ByteBuffer buf = ByteBuffer.wrap(envelope);
        byte[] magic = new byte[MAGIC.length];
        buf.get(magic);
        if (!Arrays.equals(magic, MAGIC) || buf.get() != VERSION) {
            throw new GeneralSecurityException("Unsupported envelope format");
        }
        KemType.of(buf.get());
        int kemLen = buf.getInt();
        if (kemLen <= 0 || kemLen > buf.remaining() - IV_BYTES - TAG_BITS / 8) {
            throw new GeneralSecurityException("Invalid envelope");
        }
        byte[] kemCiphertext = new byte[kemLen];
        buf.get(kemCiphertext);
        int headerLen = HEADER_FIXED_LEN + kemLen;
        byte[] iv = new byte[IV_BYTES];
        buf.get(iv);
        byte[] encrypted = new byte[buf.remaining()];
        buf.get(encrypted);

        KeyGenerator kg = KeyGenerator.getInstance("ML-KEM", bc());
        kg.init(new KEMExtractSpec(toBc(privateKey), kemCiphertext, "AES", AES_KEY_BITS));
        SecretKey sk = kg.generateKey();
        return aesGcm(Cipher.DECRYPT_MODE, sk.getEncoded(), iv, Arrays.copyOf(envelope, headerLen), encrypted);
    }

    /**
     * Hybrid encryption: the data stays confidential unless both ML-KEM and X25519 are broken.
     */
    public static byte[] encryptHybrid(PublicKey mlKemPublicKey, PublicKey x25519PublicKey, byte[] plainData) throws GeneralSecurityException {
        mlKemPublicKey = toBc(mlKemPublicKey);
        KemType type = KemType.of(mlKemPublicKey);
        KeyGenerator kg = KeyGenerator.getInstance("ML-KEM", bc());
        kg.init(new KEMGenerateSpec(mlKemPublicKey, "AES", AES_KEY_BITS), RANDOM);
        SecretKeyWithEncapsulation sk = (SecretKeyWithEncapsulation) kg.generateKey();
        byte[] kemCiphertext = sk.getEncapsulation();

        KeyPair ephemeral = generateX25519KeyPair();
        byte[] ecSecret = x25519(ephemeral.getPrivate(), x25519PublicKey);
        byte[] epk = ephemeral.getPublic().getEncoded();

        byte[] header = ByteBuffer.allocate(HEADER_FIXED_LEN + kemCiphertext.length + 2 + epk.length)
                .put(MAGIC).put(VERSION).put((byte) (HYBRID_FLAG | type.id)).putInt(kemCiphertext.length).put(kemCiphertext)
                .putShort((short) epk.length).put(epk).array();
        return seal(hybridKey(sk.getEncoded(), ecSecret, header), header, plainData);
    }

    public static byte[] decryptHybrid(PrivateKey mlKemPrivateKey, PrivateKey x25519PrivateKey, byte[] envelope) throws GeneralSecurityException {
        if (envelope == null || envelope.length < HEADER_FIXED_LEN + 2 + IV_BYTES + TAG_BITS / 8) {
            throw new GeneralSecurityException("Invalid envelope");
        }
        ByteBuffer buf = ByteBuffer.wrap(envelope);
        byte[] magic = new byte[MAGIC.length];
        buf.get(magic);
        if (!Arrays.equals(magic, MAGIC) || buf.get() != VERSION) {
            throw new GeneralSecurityException("Unsupported envelope format");
        }
        byte kemId = buf.get();
        if ((kemId & HYBRID_FLAG) == 0) {
            throw new GeneralSecurityException("Not a hybrid envelope");
        }
        KemType.of((byte) (kemId & ~HYBRID_FLAG));
        int kemLen = buf.getInt();
        if (kemLen <= 0 || kemLen > buf.remaining() - 2 - IV_BYTES - TAG_BITS / 8) {
            throw new GeneralSecurityException("Invalid envelope");
        }
        byte[] kemCiphertext = new byte[kemLen];
        buf.get(kemCiphertext);
        int epkLen = buf.getShort() & 0xFFFF;
        if (epkLen <= 0 || epkLen > buf.remaining() - IV_BYTES - TAG_BITS / 8) {
            throw new GeneralSecurityException("Invalid envelope");
        }
        byte[] epk = new byte[epkLen];
        buf.get(epk);
        int headerLen = HEADER_FIXED_LEN + kemLen + 2 + epkLen;
        byte[] iv = new byte[IV_BYTES];
        buf.get(iv);
        byte[] encrypted = new byte[buf.remaining()];
        buf.get(encrypted);

        KeyGenerator kg = KeyGenerator.getInstance("ML-KEM", bc());
        kg.init(new KEMExtractSpec(toBc(mlKemPrivateKey), kemCiphertext, "AES", AES_KEY_BITS));
        byte[] pqSecret = kg.generateKey().getEncoded();
        PublicKey ephemeralPublic = KeyFactory.getInstance("X25519").generatePublic(new X509EncodedKeySpec(epk));
        byte[] ecSecret = x25519(x25519PrivateKey, ephemeralPublic);
        byte[] header = Arrays.copyOf(envelope, headerLen);
        return aesGcm(Cipher.DECRYPT_MODE, hybridKey(pqSecret, ecSecret, header), iv, header, encrypted);
    }

    /**
     * Sender authentication: signs the envelope (which already binds the header and ciphertext).
     *
     * @param senderSigningKey ML-DSA, EdDSA or EC private key
     */
    public static byte[] sign(PrivateKey senderSigningKey, byte[] envelope) throws GeneralSecurityException {
        Signature signature = newSignature(senderSigningKey);
        signature.initSign(toBcDsa(senderSigningKey), RANDOM);
        signature.update(envelope);
        byte[] sig = signature.sign();
        return ByteBuffer.allocate(SIGNED_MAGIC.length + 4 + sig.length + envelope.length)
                .put(SIGNED_MAGIC).putInt(sig.length).put(sig).put(envelope).array();
    }


    /**
     * @return the verified inner envelope
     * @throws GeneralSecurityException if the signature is invalid
     */
    public static byte[] verify(PublicKey senderVerifyKey, byte[] signedEnvelope) throws GeneralSecurityException {
        if (signedEnvelope == null || signedEnvelope.length < SIGNED_MAGIC.length + 4) {
            throw new GeneralSecurityException("Invalid signed envelope");
        }
        ByteBuffer buf = ByteBuffer.wrap(signedEnvelope);
        byte[] magic = new byte[SIGNED_MAGIC.length];
        buf.get(magic);
        int sigLen = buf.getInt();
        if (!Arrays.equals(magic, SIGNED_MAGIC) || sigLen <= 0 || sigLen > MAX_SIGNATURE_BYTES || sigLen >= buf.remaining()) {
            throw new GeneralSecurityException("Invalid signed envelope");
        }
        byte[] sig = new byte[sigLen];
        buf.get(sig);
        byte[] envelope = new byte[buf.remaining()];
        buf.get(envelope);
        Signature signature = newSignature(senderVerifyKey);
        signature.initVerify(toBcDsa(senderVerifyKey));
        signature.update(envelope);
        if (!signature.verify(sig)) {
            throw new GeneralSecurityException("Invalid signature");
        }
        return envelope;
    }

    public static byte[] encryptAndSign(PublicKey recipientPublicKey, PrivateKey senderSigningKey, byte[] plainData) throws GeneralSecurityException {
        return sign(senderSigningKey, encrypt(recipientPublicKey, plainData));
    }

    public static byte[] decryptAndVerify(PrivateKey recipientPrivateKey, PublicKey senderVerifyKey, byte[] signedEnvelope) throws GeneralSecurityException {
        return decrypt(recipientPrivateKey, verify(senderVerifyKey, signedEnvelope)); // verify first, so forged envelopes never reach the KEM
    }


    private static PrivateKey toBcDsa(PrivateKey key) throws GeneralSecurityException {
        if (key.getAlgorithm() == null || !key.getAlgorithm().toUpperCase().startsWith("ML-DSA")
                || key instanceof org.bouncycastle.jcajce.interfaces.MLDSAKey) {
            return key;
        }
        return KeyFactory.getInstance("ML-DSA", bc()).generatePrivate(new PKCS8EncodedKeySpec(key.getEncoded()));
    }

    private static PublicKey toBcDsa(PublicKey key) throws GeneralSecurityException {
        if (key.getAlgorithm() == null || !key.getAlgorithm().toUpperCase().startsWith("ML-DSA")
                || key instanceof org.bouncycastle.jcajce.interfaces.MLDSAKey) {
            return key;
        }
        return KeyFactory.getInstance("ML-DSA", bc()).generatePublic(new X509EncodedKeySpec(key.getEncoded()));
    }

    private static Signature newSignature(Key key) throws GeneralSecurityException {
        String alg = key.getAlgorithm() == null ? "" : key.getAlgorithm().toUpperCase();
        if (alg.startsWith("ML-DSA")) {
            return Signature.getInstance("ML-DSA", bc());
        } else if (alg.equals("EDDSA") || alg.equals("ED25519") || alg.equals("ED448")) {
            return Signature.getInstance("EdDSA");
        } else if (alg.equals("EC") || alg.equals("ECDSA")) {
            return Signature.getInstance("SHA384withECDSA");
        }
        throw new GeneralSecurityException("Unsupported signing key algorithm: " + key.getAlgorithm() + ", use ML-DSA, EdDSA or EC");
    }

    private static byte[] x25519(PrivateKey privateKey, PublicKey publicKey) throws GeneralSecurityException {
        KeyAgreement ka = KeyAgreement.getInstance("X25519");
        ka.init(privateKey);
        ka.doPhase(publicKey, true);
        return ka.generateSecret();
    }

    /**
     * HKDF-SHA256 (RFC 5869) over both shared secrets, the header is the salt so the key is bound to the whole header.
     */
    private static byte[] hybridKey(byte[] pqSecret, byte[] ecSecret, byte[] header) throws GeneralSecurityException {
        byte[] ikm = ByteBuffer.allocate(pqSecret.length + ecSecret.length).put(pqSecret).put(ecSecret).array();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(header, "HmacSHA256"));
        byte[] prk = mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        mac.update(HKDF_INFO);
        mac.update((byte) 1);
        return mac.doFinal();
    }

    private static byte[] seal(byte[] aesKey, byte[] header, byte[] plainData) throws GeneralSecurityException {
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(iv);
        byte[] encrypted = aesGcm(Cipher.ENCRYPT_MODE, aesKey, iv, header, plainData);
        return ByteBuffer.allocate(header.length + iv.length + encrypted.length).put(header).put(iv).put(encrypted).array();
    }

    private static byte[] aesGcm(int mode, byte[] key, byte[] iv, byte[] aad, byte[] data) throws GeneralSecurityException {
        SecretKeySpec aesKey = new SecretKeySpec(key, "AES");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, aesKey, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(aad);
        return cipher.doFinal(data);
    }
}