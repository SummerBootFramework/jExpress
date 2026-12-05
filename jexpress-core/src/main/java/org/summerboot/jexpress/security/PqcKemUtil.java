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
import org.bouncycastle.jce.provider.BouncyCastleProvider;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * REF283-3.P1:
 * Post-quantum data envelope: ML-KEM (FIPS 203) encapsulates a fresh AES-256 key, AES-256-GCM encrypts the data.
 * <p>
 * Envelope format: MAGIC(4) | VERSION(1) | KEM_ID(1) | KEM_CIPHERTEXT_LEN(4) | KEM_CIPHERTEXT | IV(12) | AES-GCM(ciphertext + 128-bit tag).
 * The header is authenticated as GCM AAD, so the algorithm id cannot be downgraded or altered.
 * Self-contained: does not depend on the global provider list nor on {@link EncryptorUtil} static configuration.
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
            for (KemType t : values()) {
                if (t.keyAlgorithm.equalsIgnoreCase(key.getAlgorithm())) {
                    return t;
                }
            }
            throw new GeneralSecurityException("Not an ML-KEM-768/1024 public key: " + key.getAlgorithm());
        }
    }

    private static final BouncyCastleProvider BC = new BouncyCastleProvider();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] MAGIC = "JXPQ".getBytes(StandardCharsets.US_ASCII);
    private static final byte VERSION = 1;
    private static final int HEADER_FIXED_LEN = MAGIC.length + 1 + 1 + 4;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int AES_KEY_BITS = 256;

    public static KeyPair generateKeyPair(KemType type) throws NoSuchAlgorithmException, InvalidAlgorithmParameterException {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("ML-KEM", BC);
        kpg.initialize(type.spec, RANDOM);
        return kpg.generateKeyPair();
    }

    public static byte[] encrypt(PublicKey publicKey, byte[] plainData) throws GeneralSecurityException {
        KemType type = KemType.of(publicKey);
        KeyGenerator kg = KeyGenerator.getInstance("ML-KEM", BC);
        kg.init(new KEMGenerateSpec(publicKey, "AES", AES_KEY_BITS), RANDOM);
        SecretKeyWithEncapsulation sk = (SecretKeyWithEncapsulation) kg.generateKey();
        byte[] kemCiphertext = sk.getEncapsulation();

        byte[] header = ByteBuffer.allocate(HEADER_FIXED_LEN + kemCiphertext.length)
                .put(MAGIC).put(VERSION).put(type.id).putInt(kemCiphertext.length).put(kemCiphertext).array();
        byte[] iv = new byte[IV_BYTES];
        RANDOM.nextBytes(iv);
        byte[] encrypted = aesGcm(Cipher.ENCRYPT_MODE, sk, iv, header, plainData);
        return ByteBuffer.allocate(header.length + iv.length + encrypted.length).put(header).put(iv).put(encrypted).array();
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

        KeyGenerator kg = KeyGenerator.getInstance("ML-KEM", BC);
        kg.init(new KEMExtractSpec(privateKey, kemCiphertext, "AES", AES_KEY_BITS));
        SecretKey sk = kg.generateKey();
        return aesGcm(Cipher.DECRYPT_MODE, sk, iv, Arrays.copyOf(envelope, headerLen), encrypted);
    }

    private static byte[] aesGcm(int mode, SecretKey kemKey, byte[] iv, byte[] aad, byte[] data) throws GeneralSecurityException {
        SecretKeySpec aesKey = new SecretKeySpec(kemKey.getEncoded(), "AES");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, aesKey, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(aad);
        return cipher.doFinal(data);
    }
}
