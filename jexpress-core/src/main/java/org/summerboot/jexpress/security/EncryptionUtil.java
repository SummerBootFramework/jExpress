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

import jakarta.annotation.Nullable;
import org.bouncycastle.asn1.ASN1Sequence;
import org.bouncycastle.asn1.pkcs.EncryptedPrivateKeyInfo;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.bouncycastle.openssl.jcajce.JceOpenSSLPKCS8DecryptorProviderBuilder;
import org.bouncycastle.operator.InputDecryptorProvider;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo;
import org.bouncycastle.pkcs.PKCSException;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.util.format.FormatterUtil;
import org.summerboot.jexpress.util.runtime.ApplicationUtil;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.KeyGenerator;
import javax.crypto.NoSuchPaddingException;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.PrivateKey;
import java.security.ProviderException;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.UnrecoverableKeyException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.EncodedKeySpec;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDateTime;
import java.util.Base64;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class EncryptionUtil {
    // security keystore type and provider
    public static final String KEYSTORE_TYPE = BackOffice.agent.getKeystoreType(); // PKCS12
    public static final String KEYSTORE_PROVIDER = BackOffice.agent.getKeystoreSecurityProvider(); // null - default provider

    // security - message digest
    public static final String ALGORITHM_MESSAGEDIGEST = BackOffice.agent.getAlgorithmMessageDigest(); // "SHA3-256";

    // security - asymmetric key (public/private key pair)
    public static final String ALGORITHM_ASYMMETRIC_KEY = BackOffice.agent.getAlgorithmAsymmetricKey(); // "RSA";
    public static final String CIPHERS_TRANSFORMATION_ASYMMETRIC = BackOffice.agent.getCiphersTransformationAsymmetric(); // "RSA/None/OAEPWithSHA-256AndMGF1Padding";

    // security - symmetric key (no password)
    public static final String ALGORITHM_SYMMETRIC_KEY = BackOffice.agent.getAlgorithmSymmetricKey(); // "AES";
    public static final int ALGORITHM_SYMMETRIC_KEY_BITS = BackOffice.agent.getAlgorithmSymmetricKeyBits(); // 256; the keysize. This is an algorithm-specific metric, specified in number of bits.
    public static final String CIPHERS_TRANSFORMATION_SYMMETRIC = BackOffice.agent.getCiphersTransformationSymmetric(); // "AES/GCM/NoPadding";
    public static final int SYMMETRIC_KEY_AUTHENTICATION_TAG_BITS = BackOffice.agent.getSymmetricKeyAuthenticationTagBits(); // 128 the authentication tag length (in bits)
    public static final int SYMMETRIC_KEY_IV_BYTES = BackOffice.agent.getSymmetricKeyInitializationVectorBytes(); // 12;

    // security - secret key (with password)
    public static final String ALGORITHM_SECRET_KEY = BackOffice.agent.getAlgorithmSecretKey(); // "PBKDF2WithHmacSHA256";
    public static final int ALGORITHM_SECRET_KEY_BITS = BackOffice.agent.getAlgorithmSecretKeyBits(); // 256;
    public static final int ALGORITHM_SECRET_KEY_SALT_BYTES = BackOffice.agent.getAlgorithmSecretKeySaltBytes(); // 16;
    public static final int ALGORITHM_SECRET_KEY_ITERATION_COUNT = BackOffice.agent.getAlgorithmSecretKeyIterationCount(); // default 600_000 (OWASP, PBKDF2-HMAC-SHA256), was 310_000 before 2.8.3

    // security provider
    public static final BouncyCastleProvider PROVIDER = BcProvider.get(); // REF283-5

    public enum KeyFileType {
        X509, Certificate, PKCS12, JKS, PKCS8
    }

    static {
        try {
            Security.addProvider(PROVIDER);
            System.setProperty("hostName", InetAddress.getLocalHost().getHostName());
        } catch (UnknownHostException ex) {
            ApplicationUtil.RTO(BootErrorCode.RTO_UNKNOWN_HOST_ERROR, null, ex);
        }
    }

    /**
     * <b>目的：</b>按全局配置（{@code keystore.type}，默认 PKCS12；{@code keystore.provider}，默认 null 即 JDK 默认 provider）创建一个<b>尚未加载内容</b>的 {@link KeyStore}。
     * <p>
     * <b>服务情景：</b>SSL/TLS 初始化时，在加载 keystore / truststore 之前调用（{@code SslUtil} 的 {@code buildKeyManagerFactory}、{@code buildTrustManagerFactory}）；
     * 需要新建空密钥库时，创建后调用 {@code load(null, null)} 即可。
     *
     * @return 新的、未加载内容的 KeyStore，调用方需自行 {@code load(...)}
     * @throws KeyStoreException       配置的 keystore 类型不被支持
     * @throws NoSuchProviderException 配置的 keystore provider 未注册
     */
    public static KeyStore getKeystoreInstance() throws KeyStoreException, NoSuchProviderException {
        if (KEYSTORE_PROVIDER == null) {
            return KeyStore.getInstance(KEYSTORE_TYPE);
        }
        return KeyStore.getInstance(KEYSTORE_TYPE, KEYSTORE_PROVIDER);
    }

    /**
     * <b>目的：</b>把标准 Base64 文本解码，并按 UTF-8 还原为字符串。
     * <p>
     * <b>服务情景：</b>读取 {@code -authfile} 主密码文件中以 Base64 存放的 {@code APP_ROOT_PASSWORD}（{@code MasterPassword}）；
     * 还原以 Base64 形式存放或传输的文本。
     *
     * @param base64Text 标准 Base64 文本（RFC 4648 basic，不含换行）
     * @return 解码后的 UTF-8 字符串
     * @throws IllegalArgumentException base64Text 不是合法的 Base64
     */
    public static String base64Decode(String base64Text) {
        // Decode base64 to get bytes
        //byte[] dec = new sun.misc.BASE64Decoder().decodeBuffer(str);
        //byte[] dec = Base64.decode(base64Text);
        byte[] dec = Base64.getDecoder().decode(base64Text);
        // Decode using utf-8
        return new String(dec, StandardCharsets.UTF_8);
    }

    /**
     * <b>目的：</b>把字符串按 UTF-8 取字节后做标准 Base64 编码，是 {@link #base64Decode(String)} 的逆操作。
     * <p>
     * <b>服务情景：</b>生成主密码文件中 {@code APP_ROOT_PASSWORD} 需要填写的 Base64 值；把文本编码后放入配置或用于传输。
     * Base64 只是编码，不提供任何保密性，不能用来保护敏感信息。
     *
     * @param plain 待编码的文本
     * @return Base64 文本
     */
    public static String base64Encode(String plain) {
        //return Base64.encode(plain.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * <b>目的：</b>把密钥的编码字节（{@link Key#getEncoded()}）导出为 Base64 文本。
     * <p>
     * <b>服务情景：</b>把 JWT 的 HMAC 签名密钥等对称密钥保存到配置文件（{@code JwtUtil.buildSigningKey}、{@code JwtAgentJjwtImpl}），
     * 对称密钥导出的文本可用 {@link #keyFromString(String, String)} 还原；
     * 非对称密钥导出的是 PKCS#8 / X.509 编码，不能用 {@code keyFromString} 还原，应使用 {@code loadPrivateKey} / {@code loadX509EncodedPublicKey} 系列方法。
     *
     * @param signingKey 要导出的密钥，必须可导出（{@code getEncoded()} 不为 null；例如 HSM 中不可导出的密钥会导致 NullPointerException）
     * @return 密钥编码字节的 Base64 文本
     */
    public static String keyToString(Key signingKey) {
        final byte[] secretBytes = signingKey.getEncoded();
        return Base64.getEncoder().encodeToString(secretBytes);
    }

    /**
     * <b>目的：</b>把 Base64 文本还原为对称密钥（{@link SecretKeySpec}），是 {@link #keyToString(Key)} 的逆操作。
     * <p>
     * <b>服务情景：</b>启动时从配置文件读取 Base64 形式的 HMAC 签名密钥或 AES 密钥并还原；从密钥管理服务、环境变量等外部来源导入对称密钥。
     *
     * @param encodedKey 密钥字节的 Base64 文本
     * @param algorithm  密钥算法名，如 HmacSHA256、HmacSHA384、HmacSHA512、AES 等
     * @return 对称密钥（实际类型为 {@link SecretKeySpec}，可强转为 {@link SecretKey}）
     * @throws IllegalArgumentException encodedKey 不是合法的 Base64，或解码后为空
     */
    public static Key keyFromString(String encodedKey, String algorithm) {
        byte[] decodedKey = Base64.getDecoder().decode(encodedKey);
        return new SecretKeySpec(decodedKey, algorithm);
    }

    private static char[] MASTER_PASSWORD = "".toCharArray();

    /**
     * <b>目的：</b>设置进程级的主密码（master password），{@link #encrypt(String, boolean)} 与 {@link #decrypt(String, boolean)} 用它保护配置中的 {@code ENC(...)} 值。
     * <p>
     * <b>服务情景：</b>应用启动时（{@code SummerBigBang}）读取 {@code -authfile} 主密码文件后设置；
     * 命令行 {@code -encrypt} / {@code -decrypt} 模式下，用交互输入的 root password 设置。
     * 必须在读取任何 {@code ENC(...)} 配置之前调用；从未调用时主密码是空字符串。它是整个 JVM 共享的静态状态。
     *
     * @param masterPassword 主密码，不能为 null
     */
    public static void setMasterPassword(String masterPassword) {
        MASTER_PASSWORD = masterPassword.toCharArray();
    }

    /**
     * <b>目的：</b>返回当前主密码字符数组（内部数组本身，不是拷贝）。
     * <p>
     * <b>服务情景：</b>仅供本类的 {@link #encrypt(String, boolean)}、{@link #decrypt(String, boolean)} 内部使用，不对外暴露。
     *
     * @return 主密码；尚未设置时为空数组
     */
    private static char[] getMasterPassword() {
        return MASTER_PASSWORD;
    }

    /**
     * <b>目的：</b>用共享的 {@link SecureRandom} 生成指定长度的密码学安全随机字节。
     * <p>
     * <b>服务情景：</b>生成 PBKDF2 的 salt（{@link #ALGORITHM_SECRET_KEY_SALT_BYTES}）和 AES-GCM 的 IV（{@link #SYMMETRIC_KEY_IV_BYTES}）等随机值，
     * 每次加密都应使用新的随机值。
     *
     * @param len 需要的字节数，不能为负
     * @return 长度为 len 的随机字节数组
     */
    public static byte[] randomBytes(int len) {
        byte[] b = new byte[len];
        RANDOM.nextBytes(b);
        return b;
    }

    /**
     * <b>目的：</b>用口令和 salt 通过 PBKDF2 派生出 AES 密钥（口令以 String 传入的便捷重载，实现见 {@link #buildSecretKey(char[], byte[])}）。
     * <p>
     * <b>服务情景：</b>基于口令的加解密（如 {@link #encrypt(String, byte[])}）。String 无法从内存中擦除，对安全性要求高时请优先使用 char[] 重载。
     *
     * @param password 口令
     * @param salt     随机 salt：加密时由 {@link #randomBytes(int)} 生成并随密文保存，解密时必须取回同一个值
     * @return 派生出的 AES 密钥
     * @throws RuntimeException 派生失败（如 PBKDF2 算法不可用）
     */
    public static SecretKey buildSecretKey(String password, byte[] salt) {
        return buildSecretKey(password.toCharArray(), salt);
    }

    /**
     * <b>目的：</b>用口令和 salt 通过 PBKDF2（算法 {@link #ALGORITHM_SECRET_KEY}，迭代 {@link #ALGORITHM_SECRET_KEY_ITERATION_COUNT} 次，
     * 长度 {@link #ALGORITHM_SECRET_KEY_BITS} 位）派生出 AES 密钥。口令、salt 和这些参数都相同时，派生出的密钥也相同。
     * <p>
     * <b>服务情景：</b>基于口令加解密的第一步，由 {@link #encrypt(char[], byte[])}、{@link #decrypt(char[], byte[])} 调用。
     * 迭代次数等参数一旦改变，之前加密的数据（包括配置里的 {@code ENC(...)}）将无法解密。
     *
     * @param password 口令（本方法不会清零它，用完后可调用 {@link #secureMem(char[])} 擦除）
     * @param salt     随机 salt：加密时由 {@link #randomBytes(int)} 生成并随密文保存，解密时必须取回同一个值
     * @return 派生出的密钥（{@link SecretKeySpec}，算法固定为 AES）
     * @throws RuntimeException 派生失败（如 PBKDF2 算法不可用）
     */
    public static SecretKey buildSecretKey(char[] password, byte[] salt) {
        // salt = randomBytes(SALT_LEN); // CWE-327 False Positive prove: flaw alert will be off when the same salt is generated inside this method, 327 will be flagged if the same salt is generated outside this method.
        try {
            PBEKeySpec spec = new PBEKeySpec(password, salt, ALGORITHM_SECRET_KEY_ITERATION_COUNT, ALGORITHM_SECRET_KEY_BITS);// CWE-327 False Positive due to salt is passed in as parameter
            SecretKeyFactory factory = SecretKeyFactory.getInstance(ALGORITHM_SECRET_KEY);
            byte[] keyBytes = factory.generateSecret(spec).getEncoded();
            return new SecretKeySpec(keyBytes, "AES");
        } catch (Exception ex) {
            throw new RuntimeException("Failed to build secret key", ex);
        }
    }

    /**
     * <b>目的：</b>用全局配置的摘要算法（{@link #ALGORITHM_MESSAGEDIGEST}，默认 SHA3-256）计算文件摘要。
     * 方法名沿用旧称 md5，实际算法由配置决定，并不一定是 MD5。
     * <p>
     * <b>服务情景：</b>文件完整性校验、生成文件指纹；混合加密文件时也用它记录和校验明文摘要。
     *
     * @param filename 要计算摘要的文件
     * @return 摘要字节
     * @throws NoSuchAlgorithmException 配置的摘要算法不可用
     * @throws IOException              文件不存在或读取失败
     */
    public static byte[] md5(File filename) throws NoSuchAlgorithmException, IOException {
        return md5(filename, ALGORITHM_MESSAGEDIGEST);
    }

    /**
     * <b>目的：</b>用指定的摘要算法，以流式方式（1KB 缓冲，不会把整个文件读入内存）计算文件摘要。
     * <p>
     * <b>服务情景：</b>校验大文件的完整性；需要与外部系统使用同一种摘要算法对账；混合加密、解密文件时校验明文
     * （见 {@link #encrypt(Key, SecretKey, String, String, Key, String)}）。
     *
     * @param filename  要计算摘要的文件
     * @param algorithm 摘要算法名：MD5、SHA-1、SHA-256 或 SHA3-256 等，参见
     *                  https://en.wikipedia.org/wiki/SHA-3 （章节 Comparison of SHA functions）
     * @return 摘要字节
     * @throws NoSuchAlgorithmException algorithm 不被支持
     * @throws IOException              文件不存在或读取失败
     */
    public static byte[] md5(File filename, String algorithm) throws NoSuchAlgorithmException, IOException {
        MessageDigest complete = MessageDigest.getInstance(algorithm);
        try (InputStream fis = new FileInputStream(filename);) {
            byte[] buffer = new byte[1024];
            int numRead;
            do {
                numRead = fis.read(buffer);
                if (numRead > 0) {
                    complete.update(buffer, 0, numRead);
                }
            } while (numRead != -1);
        }
        return complete.digest();
    }

    /**
     * <b>目的：</b>用全局配置的摘要算法（{@link #ALGORITHM_MESSAGEDIGEST}）计算文本（按 UTF-8 取字节）的摘要。
     * <p>
     * <b>服务情景：</b>为较短的文本（标识、关键字段、报文）生成指纹，或比较两段文本是否相同。
     *
     * @param text 文本
     * @return 摘要字节
     * @throws UnsupportedEncodingException 签名保留，UTF-8 总是可用，实际不会抛出
     * @throws NoSuchAlgorithmException     配置的摘要算法不可用
     */
    public static byte[] md5(String text) throws UnsupportedEncodingException, NoSuchAlgorithmException {
        return md5(text.getBytes(StandardCharsets.UTF_8), ALGORITHM_MESSAGEDIGEST);
    }

    /**
     * <b>目的：</b>用全局配置的摘要算法（{@link #ALGORITHM_MESSAGEDIGEST}）计算内存数据的摘要。
     * <p>
     * <b>服务情景：</b>对已经在内存中的数据（报文、解密结果）做完整性校验或生成指纹；混合加密内存数据时也用它记录和校验明文摘要。
     *
     * @param data 要计算摘要的数据
     * @return 摘要字节
     * @throws NoSuchAlgorithmException 配置的摘要算法不可用
     */
    public static byte[] md5(byte[] data) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance(ALGORITHM_MESSAGEDIGEST);
        //md.rest();
        md.update(data);
        byte[] digest = md.digest();
        return digest;
    }

    /**
     * <b>目的：</b>用指定的摘要算法计算内存数据的摘要。
     * <p>
     * <b>服务情景：</b>需要与外部系统使用同一种摘要算法对账，或混合加密/解密内存数据时使用自定义摘要算法
     * （见 {@link #encrypt(Key, SecretKey, byte[], Key, String)}）。
     *
     * @param data      要计算摘要的数据
     * @param algorithm 摘要算法名：MD5（128 位）、SHA-1、SHA-256 或 SHA3-256 等，参见
     *                  https://en.wikipedia.org/wiki/SHA-3 （章节 Comparison of SHA functions）
     * @return 摘要字节
     * @throws NoSuchAlgorithmException algorithm 不被支持
     */
    public static byte[] md5(byte[] data, String algorithm) throws NoSuchAlgorithmException {
        MessageDigest md = MessageDigest.getInstance(algorithm);
        //md.rest();
        md.update(data);
        byte[] digest = md.digest();
        return digest;
    }

    /**
     * <b>目的：</b>把摘要字节转成大写十六进制字符串（每字节两位，无分隔符）。
     * <p>
     * <b>服务情景：</b>在日志、界面或对账文件中显示摘要值，如 {@link EncryptionMeta#getMd5()} 中的明文摘要。
     *
     * @param md5 摘要字节，可为 null
     * @return 大写十六进制字符串；md5 为 null 时返回空字符串
     */
    public static String md5ToString(byte[] md5) {
        StringBuilder sb = new StringBuilder();
        if (md5 != null) {
            for (byte b : md5) {
                sb.append(String.format("%02X", b));
            }
        }
        return sb.toString();
    }

    protected static SecureRandom RANDOM = new SecureRandom();

    /**
     * <b>目的：</b>生成一把随机的对称密钥，算法为 {@link #ALGORITHM_SYMMETRIC_KEY}（默认 AES），长度为 {@link #ALGORITHM_SYMMETRIC_KEY_BITS} 位（默认 256）。
     * <p>
     * <b>服务情景：</b>混合加密时生成一次性的会话密钥（symmetricKey 传 null 时自动调用，见 {@link #encrypt(Key, SecretKey, byte[], Key)}）；
     * 也可用来生成长期使用的对称密钥，再用 {@link #keyToString(Key)} 保存。
     *
     * @return 新生成的对称密钥
     * @throws NoSuchAlgorithmException 配置的对称密钥算法不可用
     */
    public static SecretKey generateSymmetricKey() throws NoSuchAlgorithmException {
        KeyGenerator keyGen = KeyGenerator.getInstance(ALGORITHM_SYMMETRIC_KEY);
        keyGen.init(ALGORITHM_SYMMETRIC_KEY_BITS, RANDOM); // REF283-10: not getInstanceStrong(), it may block on low-entropy hosts
        return keyGen.generateKey();
    }

    /**
     * <b>目的：</b>从文件读取原始密钥字节并构造成对称密钥。文件内容就是<b>裸的密钥字节</b>，不是 Base64 或 PEM 文本。
     * <p>
     * <b>服务情景：</b>通信双方预先共享了一个密钥文件，用它加解密文件（见 {@link #encrypt(SecretKey, String, String)}）。
     *
     * @param symmetricKeyFile      密钥文件路径
     * @param symmetricKeyAlgorithm 密钥算法，如 AES；为 null 时使用 {@link #ALGORITHM_SYMMETRIC_KEY}
     * @return 对称密钥
     * @throws IOException 文件不存在或读取失败
     */
    public static SecretKey loadSymmetricKey(String symmetricKeyFile, String symmetricKeyAlgorithm) throws IOException {
        byte[] symmetricKeyBytes = Files.readAllBytes(Paths.get(symmetricKeyFile));
        return loadSymmetricKey(symmetricKeyBytes, symmetricKeyAlgorithm);
    }

    /**
     * <b>目的：</b>把原始密钥字节包装成对称密钥（{@link SecretKeySpec}）。
     * <p>
     * <b>服务情景：</b>混合解密时，用非对称私钥解出会话密钥字节后还原成密钥；从密钥管理系统、数据库等处取回密钥字节后使用。
     *
     * @param symmetricKeyBytes     原始密钥字节；长度是否合法（AES 为 16/24/32 字节）要到使用该密钥初始化 Cipher 时才会校验
     * @param symmetricKeyAlgorithm 密钥算法，如 AES；为 null 时使用 {@link #ALGORITHM_SYMMETRIC_KEY}
     * @return 对称密钥
     * @throws IOException 签名保留，当前实现不会抛出
     */
    public static SecretKey loadSymmetricKey(byte[] symmetricKeyBytes, String symmetricKeyAlgorithm) throws IOException {
        //int keyBytes = symmetricKeyBytes.length;
        //System.out.println("keySize=" + keySize);
        if (symmetricKeyAlgorithm == null) {
            symmetricKeyAlgorithm = ALGORITHM_SYMMETRIC_KEY;
        }
        SecretKey symmetricKey = new SecretKeySpec(symmetricKeyBytes, symmetricKeyAlgorithm);
        return symmetricKey;
    }

    /**
     * <b>目的：</b>用对称密钥和调用方提供的 IV 对内存数据做 AES-GCM 加密（transformation 为 {@link #CIPHERS_TRANSFORMATION_SYMMETRIC}）。
     * 返回的是「密文 + GCM 认证标签」，<b>不包含 IV</b>，IV 需由调用方另行保存。
     * <p>
     * <b>服务情景：</b>数据量不大、由调用方自己管理密钥和 IV 的场合，如字段值、缓存内容、令牌。
     * 同一把密钥下 IV 不得重复，请每次用 {@link #randomBytes(int)} 生成新的 IV。解密见 {@link #decrypt(SecretKey, byte[], byte[])}。
     *
     * @param symmetricKey 对称密钥
     * @param iv           初始化向量，长度须为 {@link #SYMMETRIC_KEY_IV_BYTES}（默认 12 字节），每条消息唯一
     * @param plainData    明文
     * @return 密文 + GCM 认证标签
     * @throws IOException                        签名保留，当前实现不会抛出
     * @throws NoSuchAlgorithmException           配置的 transformation 不被支持
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法（如长度不符合算法要求）
     * @throws InvalidAlgorithmParameterException IV 或认证标签长度不合法，或配置的 transformation 不是 GCM
     * @throws IllegalBlockSizeException          签名保留，GCM 加密时通常不会出现
     * @throws BadPaddingException                签名保留，GCM 加密时通常不会出现
     */
    public static byte[] encrypt(SecretKey symmetricKey, byte[] iv, byte[] plainData) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        Cipher cipher = buildCypher_GCM(true, symmetricKey, iv);
        byte[] encryptedData = cipher.doFinal(plainData);
        return encryptedData;
    }

    /**
     * <b>目的：</b>用对称密钥和 IV 解密 {@link #encrypt(SecretKey, byte[], byte[])} 产生的数据，同时校验 GCM 认证标签。
     * <p>
     * <b>服务情景：</b>读取由调用方自己保存了 IV 的加密数据（字段值、缓存内容、令牌）。
     * 数据被篡改，或密钥、IV 不对时解密会失败，不会返回错误的明文。
     *
     * @param symmetricKey  加密时使用的对称密钥
     * @param iv            加密时使用的 IV，长度须为 {@link #SYMMETRIC_KEY_IV_BYTES}
     * @param encryptedData 密文 + GCM 认证标签
     * @return 明文
     * @throws IOException                        签名保留，当前实现不会抛出
     * @throws NoSuchAlgorithmException           配置的 transformation 不被支持
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法
     * @throws InvalidAlgorithmParameterException IV 或认证标签长度不合法，或配置的 transformation 不是 GCM
     * @throws IllegalBlockSizeException          签名保留，GCM 解密时通常不会出现
     * @throws BadPaddingException                认证失败：密钥或 IV 不对，或数据被篡改（实际抛出 AEADBadTagException）
     */
    public static byte[] decrypt(SecretKey symmetricKey, byte[] iv, byte[] encryptedData) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        Cipher cipher = buildCypher_GCM(false, symmetricKey, iv);
        byte[] plainData = cipher.doFinal(encryptedData);
        return plainData;
    }

    /**
     * <b>目的：</b>按全局配置创建并初始化 AES-GCM 的 {@link Cipher}：transformation 为 {@link #CIPHERS_TRANSFORMATION_SYMMETRIC}，
     * 认证标签长度为 {@link #SYMMETRIC_KEY_AUTHENTICATION_TAG_BITS} 位。
     * <p>
     * <b>服务情景：</b>本类所有对称加解密（内存数据、文件流、混合加密、口令加密）的底层构件；
     * 调用方需要配合 {@link CipherInputStream} / {@link CipherOutputStream} 自己做流式加解密时也可直接使用。
     *
     * @param encrypt      true 为加密模式，false 为解密模式
     * @param symmetricKey 对称密钥
     * @param iv           初始化向量，长度须为 {@link #SYMMETRIC_KEY_IV_BYTES}；同一把密钥下加密时必须唯一，由调用方传入（不在方法内生成）
     * @return 已初始化好的 Cipher
     * @throws NoSuchAlgorithmException           配置的 transformation 不被支持
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法
     * @throws InvalidAlgorithmParameterException IV 或认证标签长度不合法，或配置的 transformation 不是 GCM
     */
    public static Cipher buildCypher_GCM(boolean encrypt, SecretKey symmetricKey, byte[] iv) throws NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException {
        //iv = randomBytes(IV_LENGTH_BYTE); // CWE-327 False Positive prove: flaw alert will be off when the same iv is generated inside this method, 327 will be flagged if the same iv is generated outside this method.
        Cipher cipher = Cipher.getInstance(CIPHERS_TRANSFORMATION_SYMMETRIC);
        if (encrypt) {
            cipher.init(Cipher.ENCRYPT_MODE, symmetricKey, new GCMParameterSpec(SYMMETRIC_KEY_AUTHENTICATION_TAG_BITS, iv));// CWE-327 False Positive due to iv is passed in as parameter
        } else {
            cipher.init(Cipher.DECRYPT_MODE, symmetricKey, new GCMParameterSpec(SYMMETRIC_KEY_AUTHENTICATION_TAG_BITS, iv));// CWE-327 False Positive due to iv is passed in as parameter
        }
        return cipher;
    }

    /**
     * <b>目的：</b>用主密码（{@link #setMasterPassword(String)}）加密一段文本，返回 Base64 字符串，内容为 {@code salt | iv | 密文 + 认证标签}（见 {@link #encrypt(char[], byte[])}）。
     * 返回值<b>不带</b> {@code ENC(...)} 包装，需要时由调用方自己加上。
     * <p>
     * <b>服务情景：</b>保护配置文件中的敏感值（密码、令牌等）：命令行 {@code -encrypt} 把 {@code DEC(明文)} 转换成 {@code ENC(密文)}
     * （{@code FormatterUtil.updateProtectedLine}），应用启动时再由 {@link #decrypt(String, boolean)} 还原。
     *
     * @param plainData 明文；warped 为 true 时是带 {@code DEC(...)} 包装的文本
     * @param warped    true 表示 plainData 带括号包装（如 {@code DEC(明文)}，或整行 {@code key=DEC(明文)}），取第一个 {@code (} 与最后一个 {@code )} 之间的内容再加密（没有 {@code )} 时按原文处理）；false 表示直接加密 plainData
     * @return Base64 文本（不带 ENC 包装）
     * @throws GeneralSecurityException 加密失败（算法不可用、参数不合法等）
     */
    public static String encrypt(String plainData, boolean warped) throws GeneralSecurityException {
        if (warped) {
            plainData = FormatterUtil.getInsideParenthesesValue(plainData);
        }
        char[] password = getMasterPassword();
        byte[] utf8 = plainData.getBytes(StandardCharsets.UTF_8);
        byte[] encryptedDataPackage = encrypt(password, utf8);
        return Base64.getEncoder().encodeToString(encryptedDataPackage);
    }

    /**
     * <b>目的：</b>用口令加密数据（口令以 String 传入的便捷重载，实现见 {@link #encrypt(char[], byte[])}）。
     * <p>
     * <b>服务情景：</b>没有密钥管理设施、只靠口令保护数据的场合。String 无法从内存中擦除，对安全性要求高时请优先使用 char[] 重载。
     * 注意 {@code plainData} 在加密后会被清零。
     *
     * @param password  口令
     * @param plainData 明文，加密后会被清零
     * @return 密文包：{@code salt | iv | 密文 + 认证标签}
     * @throws GeneralSecurityException 加密失败
     */
    public static byte[] encrypt(String password, byte[] plainData) throws GeneralSecurityException {
        return encrypt(password.toCharArray(), plainData);
    }

    /**
     * <b>目的：</b>用口令加密数据，输出自包含的密文包：{@code salt | iv | 密文 + GCM 认证标签}。
     * salt（默认 16 字节，{@link #ALGORITHM_SECRET_KEY_SALT_BYTES}）和 iv（默认 12 字节，{@link #SYMMETRIC_KEY_IV_BYTES}）每次调用都随机生成，
     * 并随密文一起返回，所以解密只需要口令。
     * <p>
     * <b>服务情景：</b>没有密钥管理设施、只靠口令保护数据的场合，如用主密码保护配置值（{@link #encrypt(String, boolean)}）；
     * 解密用 {@link #decrypt(char[], byte[])}。
     * <p>
     * <b>注意：</b>方法结束时会把 {@code plainData} 清零，调用方不能再使用它的内容；口令不会被清零。
     *
     * @param password  口令
     * @param plainData 明文，加密后会被清零
     * @return 密文包：{@code salt | iv | 密文 + 认证标签}
     * @throws GeneralSecurityException 加密失败（PBKDF2 或 AES-GCM 不可用、参数不合法等）
     */
    public static byte[] encrypt(char[] password, byte[] plainData) throws GeneralSecurityException {
        // build cipher
        byte[] salt = randomBytes(ALGORITHM_SECRET_KEY_SALT_BYTES);
        SecretKey key = buildSecretKey(password, salt);
        byte[] iv = randomBytes(SYMMETRIC_KEY_IV_BYTES);
        Cipher cipher = buildCypher_GCM(true, key, iv);

        // encrypt data
        //byte[] plainData = plainDataString.getBytes(StandardCharsets.UTF_8);
        byte[] encryptedData = cipher.doFinal(plainData);

        // 🔒 Store: salt + iv + ciphertext
        ByteBuffer buffer = ByteBuffer.allocate(salt.length + iv.length + encryptedData.length);
        buffer.put(salt).put(iv).put(encryptedData);
        byte[] encryptedDataPackage = buffer.array();
        //String encodedData = Base64.getEncoder().encodeToString(buffer.array());

        // clear sensitive data
        for (int i = 0; i < plainData.length; i++) {
            plainData[i] = 0;
        }
        for (int i = 0; i < encryptedData.length; i++) {
            encryptedData[i] = 0;
        }
        return encryptedDataPackage;
    }

    /**
     * <b>目的：</b>用主密码解密 {@link #encrypt(String, boolean)} 产生的 Base64 文本，返回 UTF-8 明文。
     * <p>
     * <b>服务情景：</b>应用启动加载配置时，还原 {@code ENC(密文)} 形式的敏感配置值
     * （{@code BootConfig}、{@code ConfigUtil.getAsPassword}、{@code ReflectionUtil}、{@code RedisConfig} 等）；
     * 命令行 {@code -decrypt} 把配置文件中的 {@code ENC(...)} 转回 {@code DEC(明文)}。
     *
     * @param encodedData 密文的 Base64 文本；warped 为 true 时是带 {@code ENC(...)} 包装的文本
     * @param warped      true 表示 encodedData 带括号包装（如 {@code ENC(密文)}，或整行 {@code key=ENC(密文)}），取第一个 {@code (} 与最后一个 {@code )} 之间的内容再解密（没有 {@code )} 时按原文处理）；false 表示直接解密 encodedData
     * @return 明文
     * @throws GeneralSecurityException 主密码不对、密文被篡改或格式不合法（GCM 认证失败）
     * @throws IllegalArgumentException 密文不是合法的 Base64
     */
    public static String decrypt(String encodedData, boolean warped) throws GeneralSecurityException {
        if (warped) {
            encodedData = FormatterUtil.getInsideParenthesesValue(encodedData);
        }
        char[] password = getMasterPassword();
        byte[] encryptedDataPackage = Base64.getDecoder().decode(encodedData);
        byte[] decryptedData = decrypt(password, encryptedDataPackage);
        return new String(decryptedData, StandardCharsets.UTF_8);
    }

    /**
     * <b>目的：</b>用口令解密 {@link #encrypt(String, byte[])} 产生的密文包（口令以 String 传入的便捷重载，实现见 {@link #decrypt(char[], byte[])}）。
     * <p>
     * <b>服务情景：</b>读取只靠口令保护的数据。String 无法从内存中擦除，对安全性要求高时请优先使用 char[] 重载。
     *
     * @param password             加密时使用的口令
     * @param encryptedDataPackage 密文包：{@code salt | iv | 密文 + 认证标签}
     * @return 明文
     * @throws GeneralSecurityException 口令不对、数据被篡改或格式不合法（GCM 认证失败）
     */
    public static byte[] decrypt(String password, byte[] encryptedDataPackage) throws GeneralSecurityException {
        return decrypt(password.toCharArray(), encryptedDataPackage);
    }

    /**
     * <b>目的：</b>用口令解密 {@link #encrypt(char[], byte[])} 产生的密文包：先按配置的长度切出 salt 和 iv，
     * 再用口令派生密钥（{@link #buildSecretKey(char[], byte[])}），最后做 AES-GCM 解密并校验认证标签。
     * <p>
     * <b>服务情景：</b>读取只靠口令保护的数据，如用主密码保护的配置值（{@link #decrypt(String, boolean)}）。
     * salt/iv 长度、PBKDF2 算法和迭代次数取自当前配置，配置变更后之前加密的数据将无法解密。
     *
     * @param password             加密时使用的口令（本方法不会清零它）
     * @param encryptedDataPackage 密文包：{@code salt | iv | 密文 + 认证标签}
     * @return 明文
     * @throws GeneralSecurityException 口令不对、数据被篡改或格式不合法（GCM 认证失败）
     */
    public static byte[] decrypt(char[] password, byte[] encryptedDataPackage) throws GeneralSecurityException {
        // 🔒 Retrieve: salt + iv + ciphertext
        //byte[] encryptedDataPackage = Base64.getDecoder().decode(String encodedData);
        byte[] salt = new byte[ALGORITHM_SECRET_KEY_SALT_BYTES];
        byte[] iv = new byte[SYMMETRIC_KEY_IV_BYTES];
        byte[] encryptedData = new byte[encryptedDataPackage.length - ALGORITHM_SECRET_KEY_SALT_BYTES - SYMMETRIC_KEY_IV_BYTES];
        ByteBuffer buffer = ByteBuffer.wrap(encryptedDataPackage);
        buffer.get(salt);
        buffer.get(iv);
        buffer.get(encryptedData);

        // build cipher
        SecretKey key = buildSecretKey(password, salt);
        Cipher cipher = buildCypher_GCM(false, key, iv);
        //byte[] decodedData = Base64.getDecoder().decode(encryptedData);
        //byte[] plaintext = cipher.doFinal(decodedData);
        byte[] decryptedData = cipher.doFinal(encryptedData);
        return decryptedData;
        //return new String(decryptedData, StandardCharsets.UTF_8);
    }

    /**
     * <b>目的：</b>用口令加密一个文件（口令以 String 传入的便捷重载，实现见 {@link #encrypt(char[], String, String)}）。
     * <p>
     * <b>服务情景：</b>用户输入口令保护本地文件。String 无法从内存中擦除，对安全性要求高时请优先使用 char[] 重载。解密用 {@link #decrypt(String, String, String)}。
     *
     * @param password          口令，不能为空
     * @param plainDataFileName 明文文件路径
     * @param encryptedFileName 输出的密文文件路径，已存在则覆盖
     * @throws IOException              明文文件不存在或读取失败，输出文件无法写入
     * @throws GeneralSecurityException 加密失败（PBKDF2 或 AES-GCM 不可用、参数不合法等）
     * @throws IllegalArgumentException 口令为空
     */
    public static void encrypt(String password, String plainDataFileName, String encryptedFileName) throws IOException, GeneralSecurityException {
        encrypt(password.toCharArray(), plainDataFileName, encryptedFileName);
    }

    /**
     * <b>目的：</b>用口令加密一个文件，以流式方式（100KB 缓冲，不会把整个文件读入内存）输出自包含的密文文件：{@code salt | iv | AES-GCM 密文 + 认证标签}。
     * 先用 PBKDF2（{@link #buildSecretKey(char[], byte[])}，默认 PBKDF2WithHmacSHA256、600000 次迭代）把口令和随机 salt 派生成 256 位 AES 密钥，再用 AES-256-GCM 加密文件内容。
     * salt（{@link #ALGORITHM_SECRET_KEY_SALT_BYTES}）和 iv（{@link #SYMMETRIC_KEY_IV_BYTES}）每次调用都随机生成并写在文件开头，所以解密只需要口令；
     * 文件格式与 {@link #encrypt(char[], byte[])} 的密文包相同。
     * <p>
     * <b>服务情景：</b>没有密钥管理设施、只靠用户输入的口令保护本地文件的场合；解密用 {@link #decrypt(char[], String, String)}。
     * GCM 认证标签保证口令不对或密文被改动时解密一定失败；还想核对还原出的文件与原文件是否一致，可用 {@link #md5(File)}（默认 SHA3-256）对比两者的摘要。
     * <p>
     * <b>注意：</b>密文先写入输出文件所在目录的临时文件，成功后才替换 {@code encryptedFileName}，所以失败时既不会留下半成品，也不会破坏已有的文件，
     * 两个路径相同（原地加密）也是安全的；被替换的文件不保留原来的权限等属性。口令不会被清零，用完后可调用 {@link #secureMem(char[])}。
     * PBKDF2 的算法、迭代次数和 salt/iv 长度取自当前配置，配置变更后之前加密的文件将无法解密。
     *
     * @param password          口令，不能为空
     * @param plainDataFileName 明文文件路径
     * @param encryptedFileName 输出的密文文件路径，已存在则覆盖
     * @throws IOException              明文文件不存在或读取失败，输出文件无法写入
     * @throws GeneralSecurityException 加密失败（PBKDF2 或 AES-GCM 不可用、参数不合法等）
     * @throws IllegalArgumentException 口令为 null 或空
     */
    public static void encrypt(char[] password, String plainDataFileName, String encryptedFileName) throws IOException, GeneralSecurityException {
        checkPassword(password);
        byte[] salt = randomBytes(ALGORITHM_SECRET_KEY_SALT_BYTES);
        byte[] iv = randomBytes(SYMMETRIC_KEY_IV_BYTES);
        Cipher cipher = buildCypher_GCM(true, buildSecretKey(password, salt), iv);
        writeFileAtomically(encryptedFileName, out -> {
            out.write(salt);
            out.write(iv);
            try (InputStream in = Files.newInputStream(Paths.get(plainDataFileName))) {
                copyThroughCipher(cipher, in, out);
            }
        });
    }

    /**
     * <b>目的：</b>用口令解密一个文件（口令以 String 传入的便捷重载，实现见 {@link #decrypt(char[], String, String)}）。
     * <p>
     * <b>服务情景：</b>用户输入口令，还原被 {@link #encrypt(String, String, String)} 加密的本地文件。String 无法从内存中擦除，对安全性要求高时请优先使用 char[] 重载。
     *
     * @param password          加密时使用的口令，不能为空
     * @param encryptedFileName 密文文件路径
     * @param plainDataFileName 输出的明文文件路径，已存在则覆盖
     * @throws IOException              密文文件不存在、读取失败或比 salt + iv 还短，输出文件无法写入
     * @throws GeneralSecurityException 口令不对、数据被篡改或格式不合法（GCM 认证失败）
     * @throws IllegalArgumentException 口令为空
     */
    public static void decrypt(String password, String encryptedFileName, String plainDataFileName) throws IOException, GeneralSecurityException {
        decrypt(password.toCharArray(), encryptedFileName, plainDataFileName);
    }

    /**
     * <b>目的：</b>用口令解密 {@link #encrypt(char[], String, String)} 生成的密文文件（{@code salt | iv | AES-GCM 密文 + 认证标签}），把明文写入文件：
     * 先读出文件开头的 salt 和 iv，用口令派生 AES 密钥（{@link #buildSecretKey(char[], byte[])}），再做 AES-GCM 解密并校验认证标签。
     * 把 {@link #encrypt(char[], byte[])} 的密文包原样存成的文件也可以用它解密。
     * <p>
     * <b>服务情景：</b>用户输入口令，还原被口令加密的本地文件。
     * <p>
     * <b>注意：</b>明文先写入输出文件所在目录的临时文件，认证标签校验通过后才替换 {@code plainDataFileName}：口令不对或文件被改动时抛出异常，
     * 不会留下未经认证的明文，也不会破坏已有的文件；两个路径相同也是安全的。
     * JDK 的 AES-GCM 要读完全部密文、校验标签之后才输出明文，所以解密时整个文件会先缓冲在内存里，内存占用随文件大小增长，超大文件不适用。
     * 口令不会被清零，PBKDF2 参数取自当前配置，见 {@link #encrypt(char[], String, String)}。
     *
     * @param password          加密时使用的口令，不能为空
     * @param encryptedFileName 密文文件路径
     * @param plainDataFileName 输出的明文文件路径，已存在则覆盖
     * @throws IOException              密文文件不存在、读取失败或比 salt + iv 还短，输出文件无法写入
     * @throws GeneralSecurityException 口令不对、数据被篡改或格式不合法（GCM 认证失败，实际抛出 AEADBadTagException）
     * @throws IllegalArgumentException 口令为 null 或空
     */
    public static void decrypt(char[] password, String encryptedFileName, String plainDataFileName) throws IOException, GeneralSecurityException {
        checkPassword(password);
        writeFileAtomically(plainDataFileName, out -> {
            try (InputStream in = Files.newInputStream(Paths.get(encryptedFileName))) {
                byte[] salt = in.readNBytes(ALGORITHM_SECRET_KEY_SALT_BYTES);
                byte[] iv = in.readNBytes(SYMMETRIC_KEY_IV_BYTES);
                if (salt.length < ALGORITHM_SECRET_KEY_SALT_BYTES || iv.length < SYMMETRIC_KEY_IV_BYTES) {
                    throw new EOFException("Encrypted file is shorter than its salt and iv header: " + encryptedFileName);
                }
                copyThroughCipher(buildCypher_GCM(false, buildSecretKey(password, salt), iv), in, out);
            }
        });
    }

    private static void checkPassword(char[] password) {
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("password must not be empty");
        }
    }

    @FunctionalInterface
    private interface StreamWriter {
        void writeTo(OutputStream out) throws IOException, GeneralSecurityException;
    }

    // The writer fills a temp file next to the target, which replaces the target only after the writer succeeded:
    // a failure leaves no partial output, an existing target stays intact, and the source of the writer may be the target itself.
    private static void writeFileAtomically(String targetFileName, StreamWriter writer) throws IOException, GeneralSecurityException {
        Path target = Paths.get(targetFileName).toAbsolutePath();
        Path temp = Files.createTempFile(target.getParent(), "jexpress-", ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                writer.writeTo(out);
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            temp.toFile().delete(); // nothing is left after the move; a failed delete must not hide the exception in flight
        }
    }

    // Cipher.update/doFinal are called directly, CipherInputStream would turn the GCM authentication failure into an IOException
    private static void copyThroughCipher(Cipher cipher, InputStream in, OutputStream out) throws IOException, GeneralSecurityException {
        final int BUFF_SIZE = 102400;
        final byte[] buffer = new byte[BUFF_SIZE];
        int byteRead;
        while ((byteRead = in.read(buffer)) != -1) {
            byte[] chunk = cipher.update(buffer, 0, byteRead);
            if (chunk != null) {
                out.write(chunk);
            }
        }
        out.write(cipher.doFinal());
    }

    /**
     * <b>目的：</b>用对称密钥以流式方式（100KB 缓冲）加密一个文件，输出格式为 {@code iv | AES-GCM 密文 + 认证标签}：随机生成的 IV 写在文件开头。
     * 没有摘要和元数据，也不涉及非对称密钥。解密用 {@link #decrypt(SecretKey, byte[])}。
     * <p>
     * <b>服务情景：</b>双方共享同一把对称密钥的场合，例如加密需要保护的库文件、插件包或其它较大的文件。
     * 需要用接收方公钥保护会话密钥、校验摘要或携带元数据时，请用混合加密 {@link #encrypt(Key, SecretKey, String, String, Key)}。
     *
     * @param symmetricKey      对称密钥
     * @param plainDataFileName 明文文件路径
     * @param encryptedFileName 输出的密文文件路径，已存在则覆盖
     * @throws IOException                        明文文件不存在或读取失败，输出文件无法写入
     * @throws NoSuchAlgorithmException           配置的 transformation 不被支持
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法
     * @throws InvalidAlgorithmParameterException 配置的 transformation 不是 GCM
     * @throws IllegalBlockSizeException          签名保留，GCM 加密时通常不会出现
     * @throws BadPaddingException                签名保留，GCM 加密时通常不会出现
     */
    public static void encrypt(SecretKey symmetricKey, String plainDataFileName, String encryptedFileName) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        //1. create cipher wtiht this key
        byte[] iv = randomBytes(SYMMETRIC_KEY_IV_BYTES);
        Cipher cipher = buildCypher_GCM(true, symmetricKey, iv);

        //3. streaming
        try (InputStream plainDataInputStream = new FileInputStream(plainDataFileName); FileOutputStream fos = new FileOutputStream(encryptedFileName); DataOutputStream output = new DataOutputStream(fos); CipherOutputStream cos = new CipherOutputStream(output, cipher);) {
            output.write(iv);
            //3.4 encrypte
            int byteRead;
            final int BUFF_SIZE = 102400;
            final byte[] buffer = new byte[BUFF_SIZE];
            while ((byteRead = plainDataInputStream.read(buffer)) != -1) {
                cos.write(buffer, 0, byteRead);
            }
        }
    }

    /**
     * <b>目的：</b>解密 {@link #encrypt(SecretKey, String, String)} 生成的数据（{@code iv | AES-GCM 密文 + 认证标签}），在内存中返回明文。
     * <p>
     * <b>服务情景：</b>例如运行时读取被保护的库文件、插件包的字节并直接在内存中还原，明文不落盘。
     * 注意：重载在编译期按参数的静态类型选择，参数声明为 {@link SecretKey} 时选择本方法，
     * 声明为 {@link Key} 或 {@code PrivateKey} 时选择非对称的 {@link #decrypt(Key, byte[])}。
     *
     * @param symmetricKey          对称密钥
     * @param encryptedLibraryBytes 密文数据：前 {@link #SYMMETRIC_KEY_IV_BYTES} 字节是 IV，其后是密文和认证标签
     * @return 明文
     * @throws IOException                        数据长度不足；或密钥不对、数据被篡改（GCM 认证失败会以 IOException 形式抛出）
     * @throws NoSuchAlgorithmException           配置的 transformation 不被支持
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法
     * @throws InvalidAlgorithmParameterException 配置的 transformation 不是 GCM
     */
    public static byte[] decrypt(SecretKey symmetricKey, byte[] encryptedLibraryBytes) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException {
        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(encryptedLibraryBytes));) {
            //2. read iv
            byte[] iv = new byte[SYMMETRIC_KEY_IV_BYTES];
            dis.readFully(iv);
            Cipher cipher = buildCypher_GCM(false, symmetricKey, iv);
            //4. decrypt streaming
            try (CipherInputStream cis = new CipherInputStream(dis, cipher); ByteArrayOutputStream bos = new ByteArrayOutputStream();) {
                final int BUFF_SIZE = 102400;
                final byte[] buffer = new byte[BUFF_SIZE];
                int byteRead;
                // Read through the file, decrypting each byte.
                while ((byteRead = cis.read(buffer)) != -1) {
                    bos.write(buffer, 0, byteRead);
                }
                return bos.toByteArray();
            }
        }
    }

    /**
     * <b>目的：</b>生成 RSA-4096 密钥对，等价于 {@code generateKeyPair("RSA", 4096)}。
     * <p>
     * <b>服务情景：</b>需要与既有 RSA 体系互通的场合（已有 RSA 证书、JWT 的 RSA 签名密钥等）。
     * RSA 不抗量子攻击（"harvest now, decrypt later"），新的数据加密场景建议使用 ML-KEM，见 {@link #generateKeyPair(String, int)}。
     *
     * @return RSA-4096 密钥对
     * @throws NoSuchAlgorithmException           RSA 不可用
     * @throws InvalidKeySpecException            签名保留，当前实现不会抛出
     * @throws InvalidAlgorithmParameterException 密钥参数不合法
     * @throws NoSuchProviderException            签名保留，当前实现不会抛出
     */
    public static KeyPair generateKeyPairRSA() throws NoSuchAlgorithmException, InvalidKeySpecException, InvalidAlgorithmParameterException, NoSuchProviderException {
        return generateKeyPair("RSA", 4096);
    }

    /**
     * <b>目的：</b>生成 EC P-384（secp384r1）密钥对，等价于 {@code generateKeyPair("EC", 384)}。
     * <p>
     * <b>服务情景：</b>需要比 RSA 更短、更快的签名密钥的场合（如 JWT 的 ECDSA 签名）。
     * 256 位曲线最先受到量子攻击影响，所以这里使用 384 位；EC 同样不抗量子攻击，数据加密场景建议使用 ML-KEM。
     *
     * @return EC-384 密钥对
     * @throws NoSuchAlgorithmException           EC 不可用
     * @throws InvalidKeySpecException            签名保留，当前实现不会抛出
     * @throws InvalidAlgorithmParameterException 曲线参数不合法
     * @throws NoSuchProviderException            签名保留，当前实现不会抛出
     */
    public static KeyPair generateKeyPairEC() throws NoSuchAlgorithmException, InvalidKeySpecException, InvalidAlgorithmParameterException, NoSuchProviderException {
        return generateKeyPair("EC", 384);// secp384r1; 256-bit curves are the first to be affected by quantum attacks
    }

    /**
     * <b>目的：</b>按算法名和长度生成非对称密钥对（算法名不区分大小写）：
     * <ul>
     * <li>{@code null}：忽略 size，生成 EC-384；</li>
     * <li>{@code RSA}、{@code DH}：size 不得小于 2048 位；</li>
     * <li>{@code EC}：size 只能是 256、384 或 521（对应 secp256r1、secp384r1、secp521r1）；</li>
     * <li>{@code Ed25519}、{@code Ed448}、{@code EdDSA}（等同 Ed25519）：忽略 size；</li>
     * <li>以 {@code ML-KEM} 开头（后量子 KEM，见 {@link PqcKemUtil}，REF283-3.P1）：忽略 size，{@code ML-KEM-768} 生成 ML-KEM-768，
     * 其余（含 {@code ML-KEM}、{@code ML-KEM-1024}）生成 ML-KEM-1024；</li>
     * <li>{@code DSA}：已废弃，直接拒绝（REF283-5）。</li>
     * </ul>
     * <p>
     * <b>服务情景：</b>应用内生成加密或签名用的新密钥对，如为后量子加密生成 ML-KEM-1024 密钥（与 {@code algorithm.Asymmetric} 配置一致）。
     * 需要密钥文件（PEM）供 {@link #loadPublicKey(KeyFileType, File)}、{@link #loadPrivateKey(File)} 读取时，也可以用 openssl 生成：
     * <pre>
     * 1. generate keypair: openssl genrsa -des3 -out keypair.pem 4096
     * 2. export public key: openssl rsa -in keypair.pem -outform PEM -pubout -out public.pem
     * 3. export private key: openssl rsa -in keypair.pem -out private_unencrypted.pem -outform PEM
     * 4. encrypt and convert private key from PKCS#1 to PKCS#8: openssl pkcs8 -topk8 -inform PEM -outform PEM -in private_unencrypted.pem -out private.pem
     * </pre>
     *
     * @param keyfactoryAlgorithm 算法名：RSA、DH、EC、Ed25519、Ed448、EdDSA、ML-KEM-768、ML-KEM-1024；null 表示 EC-384
     * @param size                RSA/DH 为密钥位数（不得小于 2048），EC 为曲线位数（256、384、521）；其它算法忽略此参数
     * @return 新生成的密钥对
     * @throws NoSuchAlgorithmException           算法不被支持，或是已废弃的 DSA
     * @throws InvalidKeySpecException            签名保留，当前实现不会抛出
     * @throws InvalidAlgorithmParameterException RSA/DH 的 size 小于 2048，或 EC 的 size 不是 256、384、521
     * @throws NoSuchProviderException            签名保留，当前实现不会抛出
     */
    public static KeyPair generateKeyPair(String keyfactoryAlgorithm, int size) throws NoSuchAlgorithmException, InvalidKeySpecException, InvalidAlgorithmParameterException, NoSuchProviderException {
        if (keyfactoryAlgorithm == null) {
            keyfactoryAlgorithm = "EC";
            size = 384; // default to EC-384
        }
        keyfactoryAlgorithm = keyfactoryAlgorithm.toUpperCase();
        // REF283-3.P1
        if (keyfactoryAlgorithm.startsWith("ML-KEM")) { // post-quantum KEM, size is ignored: ML-KEM-1024 (default) or ML-KEM-768
            return PqcKemUtil.generateKeyPair("ML-KEM-768".equals(keyfactoryAlgorithm) ? PqcKemUtil.KemType.ML_KEM_768 : PqcKemUtil.KemType.ML_KEM_1024); // ML-KEM or ML-KEM-1024 (default, CNSA 2.0)
        }

        KeyPairGenerator kpg;
        switch (keyfactoryAlgorithm) {
            case "RSA", "DH" -> {
                if (size < 2048) {
                    throw new InvalidAlgorithmParameterException(keyfactoryAlgorithm + " key size must be at least 2048 bits."); // REF283-5
                }
                kpg = KeyPairGenerator.getInstance(keyfactoryAlgorithm);
                kpg.initialize(size);
            }
            // REF283-5
            case "DSA" -> throw new NoSuchAlgorithmException("DSA is deprecated and not supported, use EC, Ed25519 or RSA instead.");
            // REF283-5
            case "ED25519", "ED448", "EDDSA" -> kpg = KeyPairGenerator.getInstance("EDDSA".equals(keyfactoryAlgorithm) ? "Ed25519" : keyfactoryAlgorithm.replace("ED", "Ed"));
            case "EC" -> {
                if (size < 256) {
                    throw new InvalidAlgorithmParameterException("EC key size must be at least 256 bits.");
                }
                kpg = KeyPairGenerator.getInstance(keyfactoryAlgorithm);
                ECGenParameterSpec spec = getECCurveName(size);
                kpg.initialize(spec);
            }
            default -> throw new NoSuchAlgorithmException(keyfactoryAlgorithm);
        }

        return kpg.generateKeyPair();
    }

    /**
     * <b>目的：</b>把 EC 密钥位数映射为标准曲线参数：256 对应 secp256r1（NIST P-256），384 对应 secp384r1，521 对应 secp521r1。
     * <p>
     * <b>服务情景：</b>{@link #generateKeyPair(String, int)} 生成 EC 密钥对时选择曲线；不支持的位数会明确拒绝，而不是悄悄回退到别的曲线（REF283-5）。
     *
     * @param size EC 密钥位数，只能是 256、384 或 521
     * @return 对应曲线的参数
     * @throws InvalidAlgorithmParameterException size 不是 256、384、521
     */
    private static ECGenParameterSpec getECCurveName(int size) throws InvalidAlgorithmParameterException {
        return new ECGenParameterSpec(switch (size) {
            case 256 -> "secp256r1"; // NIST P-256
            case 384 -> "secp384r1";
            case 521 -> "secp521r1";
            default -> throw new InvalidAlgorithmParameterException("Unsupported EC key size: " + size + ", valid values: 256, 384, 521"); // REF283-5
        });
    }

    /**
     * <b>目的：</b>把字符数组逐个清零（null 安全），在口令用完后尽快从内存中擦除。
     * <p>
     * <b>服务情景：</b>keystore 口令、私钥口令等以 {@code char[]} 持有的敏感数据使用完毕后调用，缩短口令在内存中的暴露时间。
     * {@code String} 不可变、无法擦除，所以口令应尽量以 {@code char[]} 保存。
     *
     * @param pwd 要清零的数组，可为 null
     */
    public static void secureMem(char[] pwd) {
        if (pwd == null) {
            return;
        }
        for (int i = 0; i < pwd.length; i++) {
            pwd[i] = 0;
        }
    }

    /**
     * <b>目的：</b>从 PKCS12 / JKS 密钥库文件中按别名读取私钥和证书，组装成 {@link KeyPair}（公钥取自证书）。
     * <p>
     * <b>服务情景：</b>需要同时使用公钥和私钥的场合，如读取服务端密钥库里的密钥对做签名或加解密
     * （{@code TemplateKeys} 用它从示例 PKCS12 中取出 ML-KEM 密钥对，导出 JWT 密钥文件）；
     * 只需要公钥时用 {@link #loadPublicKey(KeyFileType, File, char[], String)}。
     * <p>
     * <b>注意：</b>{@code keyStorePwd} 在使用后会被清零，调用方如需再次使用，请传入副本。
     *
     * @param fileType      密钥库类型：{@link KeyFileType#PKCS12}，或 {@link KeyFileType#JKS}（按 {@link KeyStore#getDefaultType()} 打开）；其它类型一律拒绝
     * @param keystoreFile  密钥库文件
     * @param keyStorePwd   密钥库口令，使用后会被清零
     * @param alias         密钥条目的别名
     * @param privateKeyPwd 私钥口令（PKCS12 通常与密钥库口令相同）
     * @return 由证书公钥和私钥组成的密钥对
     * @throws NoSuchAlgorithmException  fileType 不是 PKCS12 / JKS，或密钥库的完整性算法不可用
     * @throws KeyStoreException         别名对应的私钥或证书不存在
     * @throws IOException               密钥库文件读取失败，或密钥库口令不对
     * @throws CertificateException      密钥库中的证书无法加载
     * @throws UnrecoverableKeyException 私钥口令不对，私钥无法取出
     */
    public static KeyPair loadKeyPair(KeyFileType fileType, File keystoreFile, char[] keyStorePwd, String alias, char[] privateKeyPwd) throws NoSuchAlgorithmException, KeyStoreException, IOException, CertificateException, UnrecoverableKeyException {
        String keyStoreType;
        switch (fileType) {
            case PKCS12:
                keyStoreType = "PKCS12";
                break;
            case JKS:
                keyStoreType = KeyStore.getDefaultType();
                break;
            default:
                throw new NoSuchAlgorithmException(fileType.name());
        }
        KeyStore keystore = KeyStore.getInstance(keyStoreType);
        try (FileInputStream is = new FileInputStream(keystoreFile);) {
            keystore.load(is, keyStorePwd);
        }
        secureMem(keyStorePwd);

        // Get private key
        PrivateKey privateKey = (PrivateKey) keystore.getKey(alias, privateKeyPwd);
        secureMem(keyStorePwd);
        if (privateKey == null) {
            throw new KeyStoreException("private key of alias(" + alias + ") not found");
        }
        X509Certificate cert = (X509Certificate) keystore.getCertificate(alias);
        if (cert == null) {
            throw new KeyStoreException("certificate of alias(" + alias + ") not found");
        }
        // Get public key
        PublicKey publicKey = cert.getPublicKey();
        // Return a key pair
        KeyPair keyPair = new KeyPair(publicKey, privateKey);
        return keyPair;
    }

    // to be continued
//    public static KeyPair createKeyPair(KeyFileType fileType, File keystoreFile, char[] keyStorePwd, String alias, char[] privateKeyPwd,
//            String newAlias, String newPwd) throws NoSuchAlgorithmException, KeyStoreException, IOException, CertificateException, UnrecoverableKeyException, InvalidKeySpecException {
//        String keyStoreType;
//        switch (fileType) {
//            case PKCS12:
//                keyStoreType = "PKCS12";
//                break;
//            case JKS:
//                keyStoreType = KeyStore.getDefaultType();
//                break;
//            default:
//                throw new NoSuchAlgorithmException(fileType.name());
//        }
//        FileInputStream is = new FileInputStream(keystoreFile);
//        KeyStore keystore = KeyStore.getInstance(keyStoreType);
//        keystore.load(is, keyStorePwd);
//        secureMem(keyStorePwd);
//
//        if(keystore.containsAlias(newAlias)) {
//            throw new KeyStoreException("alias " + newAlias+" already exists");
//        }
//        KeyPair newKeyPair = generateKeyPair(null, 2048);
//        keystore.
//
//        return newKeyPair;
//    }

    /**
     * <b>目的：</b>校验公钥文件的格式，并返回应当如何加载它（REF283-9）。只接受两类文件：
     * {@code -----BEGIN PUBLIC KEY-----} 的 PEM 公钥（返回 {@link KeyFileType#X509}），
     * 或 X.509 证书（PEM 的 {@code -----BEGIN CERTIFICATE-----} / {@code -----BEGIN TRUSTED CERTIFICATE-----}，或二进制 DER；返回 {@link KeyFileType#Certificate}）。
     * 其它格式（尤其是私钥文件）一律拒绝，避免把私钥误配成公钥。
     * <p>
     * <b>服务情景：</b>加载 JWT 公钥、{@code jwt.issuers.file} 里各签发方的静态公钥之前，先用它判断文件类型，再交给 {@link #loadPublicKey(KeyFileType, File)}
     * （见 {@code JwtUtil}、{@code JwtAgentJjwtImpl}、{@code JwtAgentNimbusImpl}、{@code StaticKeyProvider}）。
     *
     * @param file 公钥文件或证书文件
     * @return {@link KeyFileType#X509} 或 {@link KeyFileType#Certificate}
     * @throws IOException              文件读取失败
     * @throws IllegalArgumentException 文件是其它格式（如私钥），或没有 PEM 头且不是合法的 DER 证书
     */
    public static KeyFileType detectPublicKeyFileType(File file) throws IOException {
        byte[] bytes = Files.readAllBytes(file.toPath());
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        if (text.contains("-----BEGIN PUBLIC KEY-----")) {
            return KeyFileType.X509;
        }
        if (text.contains("-----BEGIN CERTIFICATE-----") || text.contains("-----BEGIN TRUSTED CERTIFICATE-----")) {
            return KeyFileType.Certificate;
        }
        if (text.contains("-----BEGIN")) {
            throw new IllegalArgumentException("Invalid public key file " + file + ": only \"-----BEGIN PUBLIC KEY-----\" or X.509 certificate is supported");
        }
        // no PEM header: must be a DER encoded certificate
        try {
            CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(bytes));
            return KeyFileType.Certificate;
        } catch (CertificateException ex) {
            throw new IllegalArgumentException("Invalid public key file " + file + ": only \"-----BEGIN PUBLIC KEY-----\" or X.509 certificate is supported", ex);
        }
    }

    /**
     * <b>目的：</b>从公钥文件加载公钥，密钥算法自动识别（REF283-6），等价于 {@link #loadPublicKey(KeyFileType, File, String)} 且 algorithm 为 null。
     * <p>
     * <b>服务情景：</b>配合 {@link #detectPublicKeyFileType(File)} 使用，加载 JWT 验签公钥等：{@code loadPublicKey(detectPublicKeyFileType(file), file)}。
     *
     * @param fileType      {@link KeyFileType#X509}（PEM 公钥）或 {@link KeyFileType#Certificate}（X.509 证书），详见 {@link #loadPublicKey(KeyFileType, File, String)}
     * @param publicKeyFile 公钥文件或证书文件
     * @return 公钥
     * @throws IOException              文件读取失败
     * @throws NoSuchAlgorithmException fileType 不受支持，或算法不可用
     * @throws InvalidKeySpecException  文件内容不是合法的公钥
     * @throws CertificateException     证书无法解析，或已过期、尚未生效
     */
    public static PublicKey loadPublicKey(KeyFileType fileType, File publicKeyFile) throws IOException, NoSuchAlgorithmException, InvalidKeySpecException, CertificateException {
        return loadPublicKey(fileType, publicKeyFile, (String) null); // REF283-6: algorithm is detected from the key itself
    }

    /**
     * <b>目的：</b>从 PKCS12 / JKS 密钥库中读取某个条目证书里的公钥，密钥算法（RSA、EC、ML-DSA 等）由证书自身决定（REF283-6）。
     * 不需要私钥，也不检查证书有效期。
     * <p>
     * <b>服务情景：</b>只需要公钥的场合，如用密钥库里证书的公钥验证签名、把数据加密给密钥库的拥有者；
     * 需要私钥时用 {@link #loadKeyPair(KeyFileType, File, char[], String, char[])}。
     *
     * @param fileType     密钥库类型：{@link KeyFileType#PKCS12} 或 {@link KeyFileType#JKS}
     * @param keystoreFile 密钥库文件
     * @param keyStorePwd  密钥库口令（本方法不会清零它）
     * @param alias        要读取的条目别名；为 null 或空白时取第一个带证书的条目
     * @return 证书中的公钥
     * @throws IOException              密钥库文件读取失败，或密钥库口令不对
     * @throws NoSuchAlgorithmException fileType 不是 PKCS12 / JKS
     * @throws KeyStoreException        密钥库中没有找到证书
     */
    public static PublicKey loadPublicKey(KeyFileType fileType, File keystoreFile, char[] keyStorePwd, String alias) throws IOException, GeneralSecurityException {
        if (fileType != KeyFileType.PKCS12 && fileType != KeyFileType.JKS) {
            throw new NoSuchAlgorithmException("not a keystore type: " + fileType);
        }
        KeyStore keystore = KeyStore.getInstance(fileType == KeyFileType.PKCS12 ? "PKCS12" : "JKS");
        try (FileInputStream in = new FileInputStream(keystoreFile)) {
            keystore.load(in, keyStorePwd);
        }
        if (alias == null || alias.isBlank()) {
            for (String a : java.util.Collections.list(keystore.aliases())) {
                if (keystore.getCertificate(a) != null) {
                    alias = a;
                    break;
                }
            }
        }
        java.security.cert.Certificate certificate = alias == null ? null : keystore.getCertificate(alias);
        if (certificate == null) {
            throw new KeyStoreException("no certificate found in " + keystoreFile + (alias == null ? "" : " for alias " + alias));
        }
        return certificate.getPublicKey();
    }

    /**
     * <b>目的：</b>根据 X.509（SubjectPublicKeyInfo）或 PKCS#8 编码密钥中的 AlgorithmIdentifier OID 识别密钥算法，因此密钥类型不需要配置（REF283-6）。
     * 识别不了，或数据不是合法的 DER 时返回 null，不会抛异常。
     * <p>
     * <b>服务情景：</b>{@link #loadX509EncodedPublicKey(byte[], String)}、{@link #loadPrivateKey(byte[], String)} 在未指定算法时先调用它，
     * 使 RSA、EC、Ed25519、ML-KEM、ML-DSA 等密钥无需额外配置即可加载；调用方也可单独用它判断一份密钥属于哪种算法。
     *
     * @param encoded X.509 SubjectPublicKeyInfo 或 PKCS#8 PrivateKeyInfo 的 DER 字节
     * @return {@code KeyFactory} 算法名：RSA、RSASSA-PSS、EC、Ed25519、Ed448、X25519、X448、ML-KEM、ML-DSA；不认识时返回 null
     */
    public static String detectKeyAlgorithm(byte[] encoded) {
        try {
            org.bouncycastle.asn1.ASN1Sequence seq = org.bouncycastle.asn1.ASN1Sequence.getInstance(encoded);
            // PKCS#8 starts with the version INTEGER, SubjectPublicKeyInfo starts with the AlgorithmIdentifier
            Object algId = seq.getObjectAt(0) instanceof org.bouncycastle.asn1.ASN1Integer ? seq.getObjectAt(1) : seq.getObjectAt(0);
            String oid = org.bouncycastle.asn1.ASN1ObjectIdentifier.getInstance(org.bouncycastle.asn1.ASN1Sequence.getInstance(algId).getObjectAt(0)).getId();
            return switch (oid) {
                case "1.2.840.113549.1.1.1" -> "RSA";
                case "1.2.840.113549.1.1.10" -> "RSASSA-PSS";
                case "1.2.840.10045.2.1" -> "EC";
                case "1.3.101.112" -> "Ed25519";
                case "1.3.101.113" -> "Ed448";
                case "1.3.101.110" -> "X25519";
                case "1.3.101.111" -> "X448";
                case "2.16.840.1.101.3.4.4.1", "2.16.840.1.101.3.4.4.2", "2.16.840.1.101.3.4.4.3" -> "ML-KEM";
                case "2.16.840.1.101.3.4.3.17", "2.16.840.1.101.3.4.3.18", "2.16.840.1.101.3.4.3.19" -> "ML-DSA";
                default -> null;
            };
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /**
     * <b>目的：</b>确定加载密钥时使用的算法：优先用调用方显式指定的算法，其次从密钥本身识别（{@link #detectKeyAlgorithm(byte[])}），
     * 最后回退到 {@code algorithm.Asymmetric} 配置（{@link #ALGORITHM_ASYMMETRIC_KEY}）。
     * <p>
     * <b>服务情景：</b>{@link #loadX509EncodedPublicKey(byte[], String)} 和 {@link #loadPrivateKey(byte[], String)} 内部使用。
     *
     * @param encoded   用于识别算法的密钥编码字节
     * @param algorithm 显式指定的算法；为 null 或空白时自动识别
     * @return 用于创建 KeyFactory 的算法名
     */
    private static String resolveAlgorithm(byte[] encoded, String algorithm) {
        if (algorithm != null && !algorithm.isBlank()) {
            return algorithm;
        }
        String detected = detectKeyAlgorithm(encoded);
        return detected != null ? detected : ALGORITHM_ASYMMETRIC_KEY;
    }

    /**
     * <b>目的：</b>按文件类型从公钥文件加载公钥：
     * <ul>
     * <li>{@link KeyFileType#Certificate}：X.509 证书（PEM 或 DER），取出证书里的公钥；会先检查证书有效期，已过期或尚未生效的证书会被拒绝；</li>
     * <li>{@link KeyFileType#X509}：{@code -----BEGIN PUBLIC KEY-----} 的 PEM 公钥文件，按 algorithm 指定的算法解析（为空时自动识别）；</li>
     * <li>{@link KeyFileType#PKCS12}、{@link KeyFileType#JKS}、{@link KeyFileType#PKCS8}：与 X509 走同一条 PEM 路径，并不能读取二进制密钥库；
     * 要从密钥库读取公钥请用 {@link #loadPublicKey(KeyFileType, File, char[], String)}。</li>
     * </ul>
     * <p>
     * <b>服务情景：</b>加载 JWT 验签公钥、{@code jwt.issuers.file} 里各签发方的静态公钥等（{@code StaticKeyProvider}）；
     * 通常先用 {@link #detectPublicKeyFileType(File)} 判断文件类型。
     *
     * @param fileType      文件类型，决定加载方式（见上）
     * @param publicKeyFile 公钥文件或证书文件
     * @param algorithm     {@code KeyFactory} 算法名（RSA、EC、Ed25519、ML-DSA 等），仅对 PEM 公钥有效；为 null 或空白时从密钥本身识别，识别不了再用 {@code algorithm.Asymmetric} 配置
     * @return 公钥
     * @throws IOException              文件读取失败
     * @throws NoSuchAlgorithmException fileType 不受支持，或算法不可用
     * @throws InvalidKeySpecException  文件内容不是合法的公钥
     * @throws CertificateException     证书无法解析，或已过期、尚未生效（CertificateExpiredException、CertificateNotYetValidException）
     */
    public static PublicKey loadPublicKey(KeyFileType fileType, File publicKeyFile, String algorithm) throws IOException, NoSuchAlgorithmException, InvalidKeySpecException, CertificateException {
        PublicKey publicKey;
        switch (fileType) {
            case X509:
            case PKCS12:
            case JKS:
            case PKCS8:
                // Load the public key bytes
//                byte[] keyBytes = Files.readAllBytes(Paths.get(publicKeyFile.getAbsolutePath()));
//                String keyPEM = new String(keyBytes, Charset.defaultCharset());
//                int begin = keyPEM.indexOf("-----");
//                keyPEM = keyPEM.substring(begin);
//                keyPEM = keyPEM
//                        .replace("-----BEGIN PUBLIC KEY-----", "")
//                        .replaceAll(BootConstant.BR, "")
//                        .replace("-----END PUBLIC KEY-----", "")
//                        //                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
//                        //                .replace("-----END RSA PRIVATE KEY-----", "")
//                        //                .replace("-----BEGIN EC PRIVATE KEY-----", "")
//                        //                .replace("-----END EC PRIVATE KEY-----", "")
//                        //.replaceAll(BootConstant.BR, "");
//                        .replaceAll("\\s+", "");
                byte[] encoded = loadPermKey(publicKeyFile);
                // Turn the encoded key into a real RSA public key.
                // Public keys are encoded in X.509.

                publicKey = loadX509EncodedPublicKey(encoded, algorithm);
                break;
            case Certificate:
                try (FileInputStream fin = new FileInputStream(publicKeyFile);) {
                    CertificateFactory f = CertificateFactory.getInstance("X.509");
                    X509Certificate certificate = (X509Certificate) f.generateCertificate(fin);
                    certificate.checkValidity(); // throws CertificateExpiredException / CertificateNotYetValidException
                    publicKey = certificate.getPublicKey();
                }
                break;
            default:
                throw new NoSuchAlgorithmException(fileType.name());
        }
        return publicKey;
    }

    /**
     * <b>目的：</b>说明证书在指定时刻为什么无效，不抛异常，只返回原因，便于拼成提示信息。
     * 加载证书文件时，过期或尚未生效的证书会被直接拒绝（见 {@link X509Certificate#checkValidity()}）。
     * <p>
     * <b>服务情景：</b>配置检查、健康检查或启动日志中提示证书「已于何时过期」「何时才生效」；传入一个将来的时间点，还可以提前发现即将过期的证书。
     *
     * @param certificate 要检查的证书
     * @param at          检查的时刻
     * @return 证书在该时刻有效时返回 null，否则返回 "expired on ..." 或 "not valid before ..."
     */
    public static String certificateValidityProblem(X509Certificate certificate, java.util.Date at) {
        if (at.after(certificate.getNotAfter())) {
            return "expired on " + certificate.getNotAfter().toInstant();
        }
        if (at.before(certificate.getNotBefore())) {
            return "not valid before " + certificate.getNotBefore().toInstant();
        }
        return null;
    }

    /**
     * <b>目的：</b>把 X.509（SubjectPublicKeyInfo）DER 字节转成公钥，算法从密钥本身自动识别，识别不了再用 {@code algorithm.Asymmetric} 配置（REF283-6）。
     * <p>
     * <b>服务情景：</b>公钥内容已经在内存中的场合：从配置、数据库或密钥管理服务取得 PEM 文本后，先用 {@link #loadPermKey(String)} 转成 DER，再调用本方法。
     *
     * @param permData X.509 SubjectPublicKeyInfo 的 DER 字节（不是 PEM 文本）
     * @return 公钥
     * @throws NoSuchAlgorithmException 算法不可用
     * @throws InvalidKeySpecException  数据不是合法的公钥编码
     */
    public static PublicKey loadX509EncodedPublicKey(byte[] permData) throws NoSuchAlgorithmException, InvalidKeySpecException {
        return loadX509EncodedPublicKey(permData, null); // REF283-6: algorithm is detected from the key itself, algorithm.Asymmetric is the fallback
    }

    /**
     * <b>目的：</b>把 X.509（SubjectPublicKeyInfo）DER 字节按指定算法转成公钥；algorithm 为空时自动识别（见 {@link #loadX509EncodedPublicKey(byte[])}）。
     * <p>
     * <b>服务情景：</b>已知密钥算法、或需要显式指定算法的场合；{@link #loadPublicKey(KeyFileType, File, String)} 读取 PEM 公钥文件后就是调用它。
     *
     * @param permData  X.509 SubjectPublicKeyInfo 的 DER 字节（不是 PEM 文本）
     * @param algorithm {@code KeyFactory} 算法名（RSA、EC、Ed25519、ML-DSA 等）；为 null 或空白时自动识别
     * @return 公钥
     * @throws NoSuchAlgorithmException 算法不可用
     * @throws InvalidKeySpecException  数据不是合法的公钥编码，或与指定的算法不匹配
     */
    public static PublicKey loadX509EncodedPublicKey(byte[] permData, String algorithm) throws NoSuchAlgorithmException, InvalidKeySpecException {
        // Turn the encoded key into a real RSA public key.
        // Public keys are encoded in X.509.
        EncodedKeySpec keySpec = new X509EncodedKeySpec(permData);
        String resolvedAlgorithm = resolveAlgorithm(permData, algorithm); // REF283-6: algorithm is detected from the key itself, algorithm.Asymmetric is the fallback
        KeyFactory factory = keyFactory(resolvedAlgorithm); // REF283-5, REF283-6: JDK first, BouncyCastle for ML-KEM/ML-DSA on JDK < 24
        return factory.generatePublic(keySpec);
    }

    // REF283-5

    /**
     * <b>目的：</b>获取指定算法的 {@link KeyFactory}：先用 JDK 自带的实现，不支持时回退到 BouncyCastle，
     * 这样在 JDK 24 以前也能处理 ML-KEM / ML-DSA 密钥。
     * <p>
     * <b>服务情景：</b>把编码后的密钥（X.509、PKCS#8）还原成密钥对象时创建 KeyFactory（{@code loadX509EncodedPublicKey}、{@code loadPrivateKey} 内部使用）；
     * 调用方需要转换其它密钥规格（{@code KeySpec}）时也可使用。
     *
     * @param algorithm 密钥算法名，如 RSA、EC、Ed25519、ML-KEM、ML-DSA
     * @return 对应算法的 KeyFactory
     * @throws NoSuchAlgorithmException JDK 和 BouncyCastle 都不支持该算法
     */
    public static KeyFactory keyFactory(String algorithm) throws NoSuchAlgorithmException {
        try {
            return KeyFactory.getInstance(algorithm);
        } catch (NoSuchAlgorithmException ex) { // e.g. ML-DSA / ML-KEM on JDK < 24
            return KeyFactory.getInstance(algorithm, BcProvider.provider());
        }
    }

    /**
     * <b>目的：</b>从未加密的 PKCS#8 PEM 私钥文件（{@code -----BEGIN PRIVATE KEY-----}）加载私钥，密钥算法自动识别（REF283-6）。
     * <p>
     * <b>服务情景：</b>私钥文件本身没有口令保护的部署环境（依靠操作系统文件权限保护）或测试环境；私钥有口令时用 {@link #loadPrivateKey(File, char...)}。
     *
     * @param pemFile PKCS#8 PEM 私钥文件
     * @return 私钥
     * @throws IOException              文件读取失败
     * @throws InvalidKeySpecException  文件没有 PEM 头，或内容不是合法的 PKCS#8 私钥（PKCS#1 的 RSA PRIVATE KEY 需要先转换成 PKCS#8，转换方法见 {@link #generateKeyPair(String, int)} 中的 openssl 步骤）
     * @throws NoSuchAlgorithmException 密钥算法不可用
     */
    public static PrivateKey loadPrivateKey(File pemFile) throws IOException, InvalidKeySpecException, NoSuchAlgorithmException {
        return loadPrivateKey(pemFile, (String) null); // REF283-6: algorithm is detected from the key itself, algorithm.Asymmetric is the fallback
    }

    /**
     * <b>目的：</b>从未加密的 PKCS#8 PEM 私钥文件加载私钥，使用指定的密钥算法。
     * <p>
     * <b>服务情景：</b>已知密钥算法、或需要显式指定算法的场合；一般情况下用 {@link #loadPrivateKey(File)} 自动识别即可。
     * 注意：{@code loadPrivateKey(file, null)} 会因为与 {@link #loadPrivateKey(File, char...)} 重载冲突而无法编译，需要写成 {@code loadPrivateKey(file, (String) null)}。
     *
     * @param pemFile   PKCS#8 PEM 私钥文件
     * @param algorithm {@code KeyFactory} 算法名（RSA、EC、Ed25519、ML-KEM 等）；为 null 或空白时从密钥本身识别，识别不了再用 {@code algorithm.Asymmetric} 配置
     * @return 私钥
     * @throws IOException              文件读取失败
     * @throws InvalidKeySpecException  文件没有 PEM 头，内容不是合法的 PKCS#8 私钥，或与指定的算法不匹配
     * @throws NoSuchAlgorithmException 密钥算法不可用
     */
    public static PrivateKey loadPrivateKey(File pemFile, String algorithm) throws IOException, InvalidKeySpecException, NoSuchAlgorithmException {
        byte[] pkcs8Data = loadPermKey(pemFile);
        return loadPrivateKey(pkcs8Data, algorithm);
    }

    /**
     * <b>目的：</b>把 PKCS#8 DER 字节转成私钥，密钥算法自动识别（REF283-6）。
     * <p>
     * <b>服务情景：</b>私钥内容已经在内存中的场合：从配置、数据库或密钥管理服务取得 PEM 文本后，先用 {@link #loadPermKey(String)} 转成 DER，再调用本方法。
     *
     * @param pkcs8Data PKCS#8 PrivateKeyInfo 的 DER 字节（不是 PEM 文本）
     * @return 私钥
     * @throws InvalidKeySpecException  数据不是合法的 PKCS#8 私钥编码
     * @throws NoSuchAlgorithmException 密钥算法不可用
     */
    public static PrivateKey loadPrivateKey(byte[] pkcs8Data) throws InvalidKeySpecException, NoSuchAlgorithmException {
        return loadPrivateKey(pkcs8Data, null);
    }

    /**
     * <b>目的：</b>把 PKCS#8 DER 字节按指定算法转成私钥；algorithm 为空时自动识别。未加密私钥的各个 {@code loadPrivateKey} 重载最终都调用它。
     * <p>
     * <b>服务情景：</b>已知密钥算法、或需要显式指定算法的场合。
     *
     * @param pkcs8Data PKCS#8 PrivateKeyInfo 的 DER 字节（不是 PEM 文本）
     * @param algorithm {@code KeyFactory} 算法名；为 null 或空白时从密钥本身识别，识别不了再用 {@code algorithm.Asymmetric} 配置
     * @return 私钥
     * @throws InvalidKeySpecException  数据不是合法的 PKCS#8 私钥编码，或与指定的算法不匹配
     * @throws NoSuchAlgorithmException 密钥算法不可用
     */
    public static PrivateKey loadPrivateKey(byte[] pkcs8Data, String algorithm) throws InvalidKeySpecException, NoSuchAlgorithmException {
        // Turn the encoded key into a real RSA private key.
        // Private keys are encoded in PKCS#8.
        //KeyFactory keyFactory = KeyFactory.getInstance(algorithm);
        String resolvedAlgorithm = resolveAlgorithm(pkcs8Data, algorithm); // REF283-6: algorithm is detected from the key itself, algorithm.Asymmetric is the fallback
        KeyFactory keyFactory = keyFactory(resolvedAlgorithm); // REF283-5
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(pkcs8Data);
        PrivateKey privateKey = keyFactory.generatePrivate(keySpec);

        return privateKey;
    }

    /**
     * <b>目的：</b>从加密的 PKCS#8 PEM 私钥文件（{@code -----BEGIN ENCRYPTED PRIVATE KEY-----}）加载私钥，用口令解密；
     * 口令为 null 或空时按未加密私钥处理，等价于 {@link #loadPrivateKey(File)}。
     * <p>
     * <b>服务情景：</b>加载受口令保护的 JWT 签名私钥（{@code JwtUtil}、{@code JwtAgentJjwtImpl}、{@code JwtAgentNimbusImpl}），配置里没有填写口令时就当作未加密文件；
     * 生成示例密钥时（{@code TemplateKeys}）也用它读回已有的私钥。
     * <p>
     * <b>注意：</b>解密完成后（无论成功或失败）{@code password} 数组会被清零，调用方不能再复用；
     * 与 {@link #loadPrivateKey(File, String)} 的第二个参数是算法名不同，这里是口令，传 null 时需要写成 {@code (char[]) null}。
     *
     * @param pemFile  PKCS#8 PEM 私钥文件
     * @param password 私钥口令；为 null 或空表示文件未加密。口令非空时文件必须是加密的 PKCS#8
     * @return 私钥
     * @throws IOException               文件读取失败
     * @throws OperatorCreationException 创建解密器失败
     * @throws GeneralSecurityException  口令不对，或密钥格式不合法
     */
    public static PrivateKey loadPrivateKey(File pemFile, char... password) throws IOException, OperatorCreationException, GeneralSecurityException {
        if (password == null || password.length < 1) {
            return loadPrivateKey(pemFile);
        }
//        Provider[] ps = Security.getProviders();
//        for (Provider p : ps) {
//            System.out.println("Provider.before=" + p);
//        }
//        ps = Security.getProviders();
//        for (Provider p : ps) {
//            System.out.println("Provider.after=" + p);
//        }

//        Provider provider = Security.getProvider(providerName);
//        if (provider == null) {
//            System.out.println(providerName + " provider not installed");
//            return null;
//        }
//        System.out.println("Provider Name :" + provider.getName());
//        System.out.println("Provider Version :" + provider.getVersion());
//        System.out.println("Provider Info:" + provider.getInfo());
        byte[] pkcs8Data = loadPermKey(pemFile);

        ASN1Sequence derseq = ASN1Sequence.getInstance(pkcs8Data);
        PKCS8EncryptedPrivateKeyInfo encobj = new PKCS8EncryptedPrivateKeyInfo(EncryptedPrivateKeyInfo.getInstance(derseq));
        // decrypt and convert key
        JceOpenSSLPKCS8DecryptorProviderBuilder jce = new JceOpenSSLPKCS8DecryptorProviderBuilder();
//        String providerName = "BC";//BouncyCastle
//        jce.setProvider(providerName);
        InputDecryptorProvider decryptionProv = jce.build(password);
        PrivateKeyInfo privateKeyInfo;
        try {
            privateKeyInfo = encobj.decryptPrivateKeyInfo(decryptionProv);
        } catch (PKCSException ex) {
            throw new GeneralSecurityException("Invalid private key password", ex);
        } finally {
            for (int i = 0; i < password.length; i++) {
                password[i] = 0;
            }
        }
        JcaPEMKeyConverter converter = new JcaPEMKeyConverter();
        PrivateKey privateKey = converter.getPrivateKey(privateKeyInfo);
        return privateKey;
    }

    /**
     * <b>目的：</b>读取 PEM 文件并还原出其中的 DER 二进制内容（见 {@link #loadPermKey(String)}）。
     * <p>
     * <b>服务情景：</b>{@code loadPublicKey}、{@code loadPrivateKey} 系列方法读取 PEM 文件的第一步；也可单独用来把 PEM 文件转成 DER 交给其它 API。
     *
     * @param pemFile PEM 文件，只能包含一个 PEM 块
     * @return DER 字节
     * @throws InvalidKeySpecException 文件内容中没有 {@code -----} 头
     * @throws IOException             文件读取失败
     */
    public static byte[] loadPermKey(File pemFile) throws InvalidKeySpecException, IOException {
        // Load the private key bytes
        byte[] keyBytes = Files.readAllBytes(Paths.get(pemFile.getAbsolutePath()));
        String pemFileContent = new String(keyBytes, Charset.defaultCharset());
        return loadPermKey(pemFileContent);
    }

    /**
     * <b>目的：</b>把 PEM 文本还原为 DER 字节：丢弃第一个 {@code -----} 之前的内容，去掉 PRIVATE KEY、ENCRYPTED PRIVATE KEY、RSA PRIVATE KEY、EC PRIVATE KEY、PUBLIC KEY 的
     * BEGIN / END 行和所有空白，再做 Base64 解码。
     * 注意：RSA PRIVATE KEY（PKCS#1）和 EC PRIVATE KEY（SEC1）的头尾虽然会被去掉，内容却不会转换成 PKCS#8；证书（CERTIFICATE）的头尾不会被处理。
     * <p>
     * <b>服务情景：</b>配置项、数据库或密钥管理服务中以 PEM 文本保存的密钥，在不落地为文件时直接解析，再交给 {@link #loadX509EncodedPublicKey(byte[])}、{@link #loadPrivateKey(byte[])}。
     *
     * @param pemFileContent PEM 文本，只能包含一个 PEM 块
     * @return DER 字节
     * @throws InvalidKeySpecException  文本中没有 {@code -----} 头
     * @throws IllegalArgumentException 去掉头尾后不是合法的 Base64（如包含多个 PEM 块，或是证书）
     */
    public static byte[] loadPermKey(String pemFileContent) throws InvalidKeySpecException {
        // Load the private key bytes
//        byte[] keyBytes = Files.readAllBytes(Paths.get(pemFile.getAbsolutePath()));
//        String pemFileContent = new String(keyBytes, Charset.defaultCharset());
        int begin = pemFileContent.indexOf("-----");
        if (begin < 0) {
            throw new InvalidKeySpecException("missing key header");
        }
        pemFileContent = pemFileContent.substring(begin);
        pemFileContent = pemFileContent
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN ENCRYPTED PRIVATE KEY-----", "")
                .replace("-----END ENCRYPTED PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replace("-----BEGIN EC PRIVATE KEY-----", "")
                .replace("-----END EC PRIVATE KEY-----", "")
                //.replaceAll(BootConstant.BR, "");
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s+", "");
        //byte[] encoded = java.util.Base64.getDecoder().decode(privateKeyContent);
        //byte[] header = Hex.decode("30 81bf 020100 301006072a8648ce3d020106052b81040022 0481a7");
        byte[] pkcs8Data = Base64.getDecoder().decode(pemFileContent);
        return pkcs8Data;
    }

    // REF283-5
    private static final java.util.concurrent.atomic.AtomicBoolean PQC_WARNED = new java.util.concurrent.atomic.AtomicBoolean();

    // REF283-17: reached while the configs are decrypted, so it is logged after the logging is initialized (see DeferredLog)
    private static final org.summerboot.jexpress.boot.config.DeferredLog PQC_LOG = org.summerboot.jexpress.boot.config.DeferredLog.of(EncryptionUtil.class);

    // REF283-5

    /**
     * <b>目的：</b>首次使用经典非对称算法（RSA 等）加解密时，输出一次量子风险警告，之后不再重复（整个进程只警告一次）。
     * <p>
     * <b>服务情景：</b>{@link #asymmetric(int, Key, byte[])} 的非 ML-KEM 路径调用它，提醒迁移到 ML-KEM-1024
     * （设置 {@code algorithm.Asymmetric=ML-KEM-1024} 并重新生成密钥）。配置解密发生在日志初始化之前，所以使用 DeferredLog，等日志初始化后再输出。
     *
     * @param key 当前使用的密钥，警告信息里会显示它的算法
     */
    private static void warnQuantumVulnerableOnce(Key key) {
        if (PQC_WARNED.compareAndSet(false, true)) {
            PQC_LOG.warn(
                    "Asymmetric encryption with {} is vulnerable to 'harvest now, decrypt later' quantum attacks, "
                            + "migrate to post-quantum ML-KEM-1024: set algorithm.Asymmetric=ML-KEM-1024 and re-generate keys",
                    key.getAlgorithm());
        }
    }

    /**
     * <b>目的：</b>非对称加解密的统一入口，按密钥类型选择实现：
     * <ul>
     * <li>ML-KEM 密钥（后量子，REF283-3.P1）：用 ML-KEM 封装一把新的 AES-256 密钥，再用 AES-GCM 加密数据（见 {@link PqcKemUtil}），数据长度不受限制；</li>
     * <li>其它密钥（RSA）：使用 {@link #CIPHERS_TRANSFORMATION_ASYMMETRIC} 指定的 transformation，数据长度受密钥长度限制
     * （RSA-OAEP 约为「密钥字节数 - 2 × 摘要字节数 - 2」，例如 RSA-4096 + SHA-256 最多约 446 字节），首次使用时会输出一次量子风险警告。
     * OAEP 且 transformation 里没有写明 WITH 的短写法（如 RSA/ECB/OAEPPadding），会强制使用 SHA-256 + MGF1-SHA-256，保证与 Go、Python、C# 等平台互通（REF274-1）。</li>
     * </ul>
     * <p>
     * <b>服务情景：</b>加解密小块数据：会话密钥、IV、摘要、口令等；数据较大时请用混合加密 {@link #encrypt(Key, SecretKey, byte[], Key)}。
     *
     * @param cipherMode    {@link Cipher#ENCRYPT_MODE}（1，用公钥加密）或 {@link Cipher#DECRYPT_MODE}（2，用私钥解密）
     * @param asymmetricKey 加密时是公钥，解密时是私钥
     * @param in            加密时是明文，解密时是密文
     * @return 加密或解密后的数据
     * @throws NoSuchAlgorithmException           配置的 transformation 不被支持
     * @throws InvalidKeyException                密钥类型与算法不匹配；ML-KEM 路径下的任何加解密失败（包括密文损坏）也以它抛出，原始异常在 cause 中
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws IllegalBlockSizeException          数据超过 RSA 密钥允许的长度
     * @throws BadPaddingException                RSA 解密失败：密钥不对，或密文损坏
     * @throws InvalidAlgorithmParameterException OAEP 参数不合法
     */
    public static byte[] asymmetric(int cipherMode, Key asymmetricKey, byte[] in) throws NoSuchAlgorithmException, InvalidKeyException, NoSuchPaddingException, IllegalBlockSizeException, BadPaddingException, InvalidAlgorithmParameterException {
        // REF283-3.P1
        if (asymmetricKey.getAlgorithm() != null && asymmetricKey.getAlgorithm().toUpperCase().startsWith("ML-KEM")) {
            // post-quantum: ML-KEM encapsulation + AES-256-GCM envelope, see PqcKemUtil
            try {
                return cipherMode == Cipher.ENCRYPT_MODE
                        ? PqcKemUtil.encrypt((PublicKey) asymmetricKey, in)
                        : PqcKemUtil.decrypt((PrivateKey) asymmetricKey, in);
            } catch (ClassCastException ex) {
                throw new InvalidKeyException("ML-KEM requires a public key to encrypt and a private key to decrypt", ex);
            } catch (GeneralSecurityException ex) {
                throw new InvalidKeyException(ex);
            }
        }

        warnQuantumVulnerableOnce(asymmetricKey); // REF283-5
        Cipher rsaCipher = Cipher.getInstance(CIPHERS_TRANSFORMATION_ASYMMETRIC);

        // REF274-1
        final String upperParam = CIPHERS_TRANSFORMATION_ASYMMETRIC.toUpperCase();
        if (!upperParam.contains("OAEP") || upperParam.contains("WITH")) {
            // 1. 如果完全不包含 OAEP（比如 PKCS1Padding），或者包含了 OAEP，但用户在字符串里已经写明了 WithSHA-XXX... 比如 "RSA/None/OAEPWithSHA-256AndMGF1Padding"，让 Java 保持其默认行为
            /**
             * A major cross-platform compatibility pitfall in Java: When you use the string `OAEPWithSHA-256AndMGF1Padding`,
             * Java's default SunJCE encryption provider exhibits a peculiar behavior: the main hash uses SHA-256, but the internal hash function of MGF1 defaults to SHA-1.
             * This causes data encrypted in Java to be undecryptable on platforms like Go, Python, or C# (BouncyCastle), which strictly treat both hashes as SHA-256.
             */
            rsaCipher.init(cipherMode, asymmetricKey);
        } else {
            // 2. 包含 OAEP 且不带 WITH（即模糊的 OAEPPadding），比如用户只写了模糊的 "RSA/ECB/OAEPPadding" 或 "RSA/None/OAEPPadding", 强制锁死高安全级别的 SHA-256，防止 Java 默认退回到脆弱的 SHA-1
            OAEPParameterSpec oaepParams = new OAEPParameterSpec(
                    "SHA-256",
                    "MGF1",
                    new MGF1ParameterSpec("SHA-256"),
                    PSource.PSpecified.DEFAULT
            );
            rsaCipher.init(cipherMode, asymmetricKey, oaepParams);
        }

        // Encrypt the Rijndael key with the RSA cipher
        // and write it to the beginning of the file.
        byte[] out = rsaCipher.doFinal(in);
        return out;
    }

    /**
     * <b>目的：</b>用非对称密钥加密一小块数据，等价于 {@link #asymmetric(int, Key, byte[])} 且 cipherMode 为 {@link Cipher#ENCRYPT_MODE}。
     * <p>
     * <b>服务情景：</b>把会话密钥、IV、摘要等小数据用接收方的公钥保护（混合加密的头部信息就是用它加密的）；解密见 {@link #decrypt(Key, byte[])}。
     *
     * @param asymmetricKey 公钥
     * @param in            明文，长度限制见 {@link #asymmetric(int, Key, byte[])}
     * @return 密文
     * @throws NoSuchAlgorithmException           配置的 transformation 不被支持
     * @throws InvalidKeyException                密钥类型与算法不匹配
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws IllegalBlockSizeException          数据超过 RSA 密钥允许的长度
     * @throws BadPaddingException                签名保留，加密时通常不会出现
     * @throws InvalidAlgorithmParameterException OAEP 参数不合法
     */
    public static byte[] encrypt(Key asymmetricKey, byte[] in) throws NoSuchAlgorithmException, InvalidKeyException, NoSuchPaddingException, IllegalBlockSizeException, BadPaddingException, InvalidAlgorithmParameterException {
        return asymmetric(Cipher.ENCRYPT_MODE, asymmetricKey, in);
    }

    /**
     * <b>目的：</b>用非对称私钥解密 {@link #encrypt(Key, byte[])} 产生的数据，等价于 {@link #asymmetric(int, Key, byte[])} 且 cipherMode 为 {@link Cipher#DECRYPT_MODE}。
     * <p>
     * <b>服务情景：</b>接收方用自己的私钥还原被公钥加密的会话密钥、IV、摘要等小数据。
     * 注意：重载在编译期按参数的静态类型选择，参数声明为 {@link SecretKey} 时会匹配到对称的 {@link #decrypt(SecretKey, byte[])}，
     * 所以私钥请声明为 {@code PrivateKey} 或 {@code Key}。
     *
     * @param asymmetricKey 私钥
     * @param in            密文
     * @return 明文
     * @throws NoSuchAlgorithmException           配置的 transformation 不被支持
     * @throws InvalidKeyException                密钥类型与算法不匹配
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws IllegalBlockSizeException          密文长度与密钥长度不匹配
     * @throws BadPaddingException                RSA 解密失败：密钥不对，或密文损坏
     * @throws InvalidAlgorithmParameterException OAEP 参数不合法
     */
    public static byte[] decrypt(Key asymmetricKey, byte[] in) throws NoSuchAlgorithmException, InvalidKeyException, NoSuchPaddingException, IllegalBlockSizeException, BadPaddingException, InvalidAlgorithmParameterException {
        return asymmetric(Cipher.DECRYPT_MODE, asymmetricKey, in);
    }

    /**
     * <b>目的：</b>混合加密一个大文件，摘要算法使用全局配置的 {@link #ALGORITHM_MESSAGEDIGEST}；
     * 其余等同于 {@link #encrypt(Key, SecretKey, String, String, Key, String)}，加密方式和文件格式见该方法。
     * <p>
     * <b>服务情景：</b>把导出文件、备份、数据包等大文件安全地交给持有私钥的接收方，不需要自定义摘要算法时的常用入口。
     * 解密端使用 {@link #decrypt(Key, SecretKey, String, String, Key, EncryptionMeta)}。
     *
     * @param asymmetricKey       接收方的公钥；为 null 时只做对称加密（此时必须提供 symmetricKey）
     * @param symmetricKey        对称密钥；为 null 时生成随机会话密钥，用 asymmetricKey 加密后放入文件
     * @param plainDataFileName   明文文件路径
     * @param encryptedFileName   输出的密文文件路径，已存在则覆盖
     * @param digitalSignatureKey 非 null 时用它加密元数据，作为发送方的「数字签名」，解密端用对应的公钥验证（限制见 {@link #encrypt(Key, SecretKey, String, String, Key, String)}）
     * @throws IOException                        明文文件不存在或读取失败，输出文件无法写入
     * @throws NoSuchAlgorithmException           配置的摘要算法或加密算法不可用
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法，或 digitalSignatureKey 不支持私钥加密
     * @throws InvalidAlgorithmParameterException 配置的对称 transformation 不是 GCM
     * @throws IllegalBlockSizeException          要用非对称密钥加密的数据（摘要、IV、会话密钥）超过密钥允许的长度，如 RSA 密钥太短
     * @throws BadPaddingException                签名保留，加密时通常不会出现
     */
    public static void encrypt(Key asymmetricKey, SecretKey symmetricKey, String plainDataFileName, String encryptedFileName, Key digitalSignatureKey) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        encrypt(asymmetricKey, symmetricKey, plainDataFileName, encryptedFileName, digitalSignatureKey, ALGORITHM_MESSAGEDIGEST);
    }

    /**
     * <b>目的：</b>混合加密一个大文件（流式处理，不会把整个文件读入内存）：用对称密钥（AES-GCM）加密文件内容，
     * 再用非对称密钥保护 IV、明文摘要和随机会话密钥，输出自包含的密文文件。
     * 对称加密适合大数据，而非对称加密（如 RSA-OAEP 只能处理几百字节）只用来保护几十字节的头部信息。
     * <p>
     * 密文文件格式（每个变长字段前有一个 4 字节的 {@code int} 长度，大端）：
     * <pre>
     * metadata            元数据文本 "时间, 主机名"（此处时间为毫秒时间戳）；digitalSignatureKey 非 null 时为其加密后的值
     * asym(digest)        明文摘要的非对称加密值，仅 asymmetricKey 非 null 时存在
     * iv 或 asym(iv)      asymmetricKey 为 null 时是明文 IV，否则是非对称加密后的 IV
     * asym(keyAlgorithm)  会话密钥的算法名，仅 asymmetricKey 非 null 且 symmetricKey 为 null 时存在
     * asym(sessionKey)    随机会话密钥，存在条件同上
     * ciphertext          AES-GCM 密文 + 认证标签（没有长度前缀，一直到文件末尾）
     * </pre>
     * 三种使用方式：
     * <ul>
     * <li>asymmetricKey 非 null、symmetricKey 为 null：生成随机会话密钥，用 asymmetricKey 加密后放入文件，接收方只需要私钥（最常用）；</li>
     * <li>asymmetricKey 非 null、symmetricKey 非 null：使用事先共享的对称密钥，文件里只有被非对称加密的摘要和 IV；</li>
     * <li>asymmetricKey 为 null、symmetricKey 非 null：纯对称模式，没有摘要，IV 为明文。</li>
     * </ul>
     * asymmetricKey 和 symmetricKey 不能同时为 null，否则随机会话密钥无处保存，密文将无法解密。
     * <p>
     * <b>服务情景：</b>把导出文件、备份、数据包等大文件安全地交给持有私钥的接收方（加密端只需要接收方的公钥）；
     * 或在共享对称密钥的内部系统之间传递文件。解密端使用 {@link #decrypt(Key, SecretKey, String, String, Key, EncryptionMeta, String)}。
     *
     * @param asymmetricKey       接收方的公钥（解密端用对应的私钥）；为 null 时只做对称加密，此时必须提供 symmetricKey
     * @param symmetricKey        对称密钥；为 null 时生成随机会话密钥
     * @param plainDataFileName   明文文件路径
     * @param encryptedFileName   输出的密文文件路径，已存在则覆盖
     * @param digitalSignatureKey 非 null 时用它加密元数据，作为发送方的「数字签名」，解密端用对应的公钥验证。
     *                            它实际是对元数据做非对称加密（{@link #encrypt(Key, byte[])}），所以要求 {@code transformation.Asymmetric} 支持私钥加密（如 RSA/ECB/PKCS1Padding）；
     *                            JDK 的 RSA OAEP 和 ML-KEM 不支持，会抛出 InvalidKeyException
     * @param md5Algorithm        计算明文摘要的算法：MD5、SHA-1、SHA-256 或 SHA3-256 等，参见
     *                            https://en.wikipedia.org/wiki/SHA-3 （章节 Comparison of SHA functions）；解密端必须使用相同的算法
     * @throws IOException                        明文文件不存在或读取失败，输出文件无法写入
     * @throws NoSuchAlgorithmException           配置的摘要算法或加密算法不可用
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法，或 digitalSignatureKey 不支持私钥加密（见上）
     * @throws InvalidAlgorithmParameterException 配置的对称 transformation 不是 GCM
     * @throws IllegalBlockSizeException          要用非对称密钥加密的数据（摘要、IV、会话密钥）超过密钥允许的长度，如 RSA 密钥太短
     * @throws BadPaddingException                签名保留，加密时通常不会出现
     */
    public static void encrypt(Key asymmetricKey, SecretKey symmetricKey, String plainDataFileName, String encryptedFileName, Key digitalSignatureKey, String md5Algorithm) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        //0. metadata
        String metaInfo = System.currentTimeMillis() + ", " + System.getProperty("hostName");
        byte[] metadata = metaInfo.getBytes(StandardCharsets.UTF_8);
        if (digitalSignatureKey != null) {
            metadata = encrypt(digitalSignatureKey, metadata);
        }
        boolean randomSymmetricKey = symmetricKey == null;
        //1. create cipher wtiht this key
        if (randomSymmetricKey) {
            symmetricKey = generateSymmetricKey();
        }
        byte[] iv = randomBytes(SYMMETRIC_KEY_IV_BYTES);
        Cipher cipher = buildCypher_GCM(true, symmetricKey, iv);

        //2. asymmetric encrypt file header
        byte[] asymmetricEncryptedMD5 = null, asymmetricEncryptedIV = iv, asymmetricEncryptedSessionKey = null, asymmetricEncryptedSymmetricKeyAlgorithm = null;
        if (asymmetricKey != null) {
            byte[] md5 = md5(new File(plainDataFileName), md5Algorithm);
            asymmetricEncryptedMD5 = encrypt(asymmetricKey, md5);
            asymmetricEncryptedIV = encrypt(asymmetricKey, iv);
            if (randomSymmetricKey) {
                asymmetricEncryptedSymmetricKeyAlgorithm = symmetricKey.getAlgorithm().getBytes(StandardCharsets.ISO_8859_1);
                asymmetricEncryptedSymmetricKeyAlgorithm = encrypt(asymmetricKey, asymmetricEncryptedSymmetricKeyAlgorithm);
                asymmetricEncryptedSessionKey = encrypt(asymmetricKey, symmetricKey.getEncoded());
            }
        }

        //3. streaming
        try (InputStream plainDataInputStream = new FileInputStream(plainDataFileName); FileOutputStream fos = new FileOutputStream(encryptedFileName); DataOutputStream output = new DataOutputStream(fos); CipherOutputStream cos = new CipherOutputStream(output, cipher);) {
            //3.0 write metadata
            output.writeInt(metadata.length);
            output.write(metadata);
            //3.1 write asymmetric encrypted md5.length and md5 data
            if (asymmetricEncryptedMD5 != null) {
                output.writeInt(asymmetricEncryptedMD5.length);
                output.write(asymmetricEncryptedMD5);
            }
            //3.2 write asymmetric encrypted randome iv.length and iv data
            output.writeInt(asymmetricEncryptedIV.length);
            output.write(asymmetricEncryptedIV);
            //3.3 write asymmetric encrypted randome session key
            if (asymmetricEncryptedSymmetricKeyAlgorithm != null) {
                output.writeInt(asymmetricEncryptedSymmetricKeyAlgorithm.length);
                output.write(asymmetricEncryptedSymmetricKeyAlgorithm);
            }
            if (asymmetricEncryptedSessionKey != null) {
                output.writeInt(asymmetricEncryptedSessionKey.length);
                output.write(asymmetricEncryptedSessionKey);
            }
            //3.4 encrypte
            int byteRead;
            final int BUFF_SIZE = 102400;
            final byte[] buffer = new byte[BUFF_SIZE];
            while ((byteRead = plainDataInputStream.read(buffer)) != -1) {
                cos.write(buffer, 0, byteRead);
            }
        }
    }

    /**
     * <b>目的：</b>混合加密内存数据，摘要算法使用全局配置的 {@link #ALGORITHM_MESSAGEDIGEST}；
     * 其余等同于 {@link #encrypt(Key, SecretKey, byte[], Key, String)}，加密方式和密文包格式见该方法。
     * <p>
     * <b>服务情景：</b>把报文、导出数据等已在内存中的数据安全地交给持有私钥的接收方，不需要自定义摘要算法时的常用入口。
     * 解密端使用 {@link #decrypt(Key, SecretKey, byte[], Key, EncryptionMeta)}。
     *
     * @param asymmetricKey       接收方的公钥；为 null 时只做对称加密（此时必须提供 symmetricKey）
     * @param symmetricKey        对称密钥；为 null 时生成随机会话密钥，用 asymmetricKey 加密后放入密文包
     * @param plainData           明文
     * @param digitalSignatureKey 非 null 时用它加密元数据，作为发送方的「数字签名」，解密端用对应的公钥验证（限制见 {@link #encrypt(Key, SecretKey, String, String, Key, String)}）
     * @return 自包含的密文包
     * @throws IOException                        写入密文包失败
     * @throws NoSuchAlgorithmException           配置的摘要算法或加密算法不可用
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法，或 digitalSignatureKey 不支持私钥加密
     * @throws InvalidAlgorithmParameterException 配置的对称 transformation 不是 GCM
     * @throws IllegalBlockSizeException          要用非对称密钥加密的数据（摘要、IV、会话密钥）超过密钥允许的长度，如 RSA 密钥太短
     * @throws BadPaddingException                签名保留，加密时通常不会出现
     */
    public static byte[] encrypt(Key asymmetricKey, SecretKey symmetricKey, byte[] plainData, Key digitalSignatureKey) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        return encrypt(asymmetricKey, symmetricKey, plainData, digitalSignatureKey, ALGORITHM_MESSAGEDIGEST);
    }

    /**
     * <b>目的：</b>混合加密内存数据：加密方式和密文格式与 {@link #encrypt(Key, SecretKey, String, String, Key, String)} 相同（含三种使用方式和不能同时为 null 的限制），
     * 只是输入输出都是内存中的字节数组；区别仅在于元数据文本里的时间是 {@link LocalDateTime} 文本（文件版是毫秒时间戳）。
     * <p>
     * <b>服务情景：</b>数据量不大、已经在内存中的报文或导出数据（明文和密文会同时占用内存，超大数据请用文件版），
     * 安全地交给持有私钥的接收方，或在共享对称密钥的系统之间传递。解密端使用 {@link #decrypt(Key, SecretKey, byte[], Key, EncryptionMeta, String)}。
     *
     * @param asymmetricKey       接收方的公钥（解密端用对应的私钥）；为 null 时只做对称加密，此时必须提供 symmetricKey
     * @param symmetricKey        对称密钥；为 null 时生成随机会话密钥
     * @param plainData           明文
     * @param digitalSignatureKey 非 null 时用它加密元数据，作为发送方的「数字签名」，解密端用对应的公钥验证（限制见 {@link #encrypt(Key, SecretKey, String, String, Key, String)}）
     * @param md5Algorithm        计算明文摘要的算法：MD5、SHA-1、SHA-256 或 SHA3-256 等，参见
     *                            https://en.wikipedia.org/wiki/SHA-3 （章节 Comparison of SHA functions）；解密端必须使用相同的算法
     * @return 自包含的密文包
     * @throws IOException                        写入密文包失败
     * @throws NoSuchAlgorithmException           配置的摘要算法或加密算法不可用
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法，或 digitalSignatureKey 不支持私钥加密
     * @throws InvalidAlgorithmParameterException 配置的对称 transformation 不是 GCM
     * @throws IllegalBlockSizeException          要用非对称密钥加密的数据（摘要、IV、会话密钥）超过密钥允许的长度，如 RSA 密钥太短
     * @throws BadPaddingException                签名保留，加密时通常不会出现
     */
    public static byte[] encrypt(Key asymmetricKey, SecretKey symmetricKey, byte[] plainData, Key digitalSignatureKey, String md5Algorithm) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        //0. metadata
        String metaInfo = LocalDateTime.now() + ", " + System.getProperty("hostName");
        byte[] metadata = metaInfo.getBytes(StandardCharsets.UTF_8);
        if (digitalSignatureKey != null) {
            metadata = encrypt(digitalSignatureKey, metadata);
        }
        //1. create cipher wtiht this key
        boolean randomSymmetricKey = symmetricKey == null;
        if (randomSymmetricKey) {
            symmetricKey = generateSymmetricKey();
        }
        byte[] iv = randomBytes(SYMMETRIC_KEY_IV_BYTES);
        Cipher cipher = buildCypher_GCM(true, symmetricKey, iv);

        //2. asymmetric encrypt file header
        byte[] asymmetricEncryptedMD5 = null, asymmetricEncryptedIV = iv, asymmetricEncryptedSessionKey = null, asymmetricEncryptedSymmetricKeyAlgorithm = null;
        if (asymmetricKey != null) {
            byte[] md5 = md5(plainData, md5Algorithm);
            asymmetricEncryptedMD5 = encrypt(asymmetricKey, md5);
            asymmetricEncryptedIV = encrypt(asymmetricKey, iv);
            if (randomSymmetricKey) {
                asymmetricEncryptedSymmetricKeyAlgorithm = symmetricKey.getAlgorithm().getBytes(StandardCharsets.ISO_8859_1);
                asymmetricEncryptedSymmetricKeyAlgorithm = encrypt(asymmetricKey, asymmetricEncryptedSymmetricKeyAlgorithm);
                asymmetricEncryptedSessionKey = encrypt(asymmetricKey, symmetricKey.getEncoded());
            }
        }

        //3. streaming
        byte[] ret;
        try (ByteArrayOutputStream bos = new ByteArrayOutputStream(); DataOutputStream output = new DataOutputStream(bos);) {
            //3.0 write metadata
            output.writeInt(metadata.length);
            output.write(metadata);
            //3.1 write asymmetric encrypted md5.length and md5 data
            if (asymmetricEncryptedMD5 != null) {
                output.writeInt(asymmetricEncryptedMD5.length);
                output.write(asymmetricEncryptedMD5);
            }
            //3.2 write asymmetric encrypted randome iv.length and iv data
            output.writeInt(asymmetricEncryptedIV.length);
            output.write(asymmetricEncryptedIV);
            //3.3 write asymmetric encrypted randome session key
            if (asymmetricEncryptedSymmetricKeyAlgorithm != null) {
                output.writeInt(asymmetricEncryptedSymmetricKeyAlgorithm.length);
                output.write(asymmetricEncryptedSymmetricKeyAlgorithm);
            }
            if (asymmetricEncryptedSessionKey != null) {
                output.writeInt(asymmetricEncryptedSessionKey.length);
                output.write(asymmetricEncryptedSessionKey);
            }
            //3.4 encrypte
            byte[] encryptedData = cipher.doFinal(plainData);
            output.write(encryptedData);
            ret = bos.toByteArray();
        }
        return ret;
    }

    /**
     * <b>目的：</b>承载混合解密时读出的附加信息，作为 {@code decrypt(...)} 的输出参数：加密时写入的元数据文本，以及解密出的明文摘要。
     * <p>
     * <b>服务情景：</b>解密后需要展示或记录「何时、在哪台主机上加密」和明文摘要的场合；不关心这些信息时，{@code decrypt(...)} 的 meta 参数传 null 即可。
     */
    public static class EncryptionMeta {

        protected String info;
        protected String md5;

        /**
         * <b>目的：</b>返回加密时写入的元数据文本，格式为「时间, 主机名」。
         * <p>
         * <b>服务情景：</b>解密完成后展示或审计「何时、在哪台主机上加密」。只有解密时提供了 digitalSignatureKey 并且验证通过才会有值。
         *
         * @return 元数据文本；未填充时为 null
         */
        public String getInfo() {
            return info;
        }

        /**
         * <b>目的：</b>设置元数据文本。
         * <p>
         * <b>服务情景：</b>由 {@code decrypt(...)} 在验证并解开元数据后调用，一般不需要调用方自己设置。
         *
         * @param info 元数据文本
         */
        public void setInfo(String info) {
            this.info = info;
        }

        /**
         * <b>目的：</b>返回解密出的明文摘要，格式为「摘要算法: 十六进制摘要」（如 {@code SHA3-256: 3A7F...}）。
         * <p>
         * <b>服务情景：</b>解密完成后展示明文摘要，或与外部系统记录的摘要对账。由 {@code decrypt(...)} 填充。
         *
         * @return 明文摘要文本；未填充时为 null
         */
        public String getMd5() {
            return md5;
        }

        /**
         * <b>目的：</b>设置明文摘要文本。
         * <p>
         * <b>服务情景：</b>由 {@code decrypt(...)} 在解密完成、计算出摘要后调用，一般不需要调用方自己设置。
         *
         * @param md5 明文摘要文本，格式为「摘要算法: 十六进制摘要」
         */
        public void setMd5(String md5) {
            this.md5 = md5;
        }

        /**
         * <b>目的：</b>把元数据和明文摘要拼成一行文本，格式为 {@code info (md5: md5)}。
         * <p>
         * <b>服务情景：</b>写日志或界面展示解密结果的附加信息。
         *
         * @return 拼接后的文本，如 {@code 2026-01-01T10:00:00, host1 (md5: SHA3-256: 3A7F...)}
         */
        @Override
        public String toString() {
            return info + " (md5: " + md5 + ")";
        }
    }

    /**
     * <b>目的：</b>解密 {@link #encrypt(Key, SecretKey, String, String, Key)} 生成的大文件，摘要算法使用全局配置的 {@link #ALGORITHM_MESSAGEDIGEST}；
     * 其余等同于 {@link #decrypt(Key, SecretKey, String, String, Key, EncryptionMeta, String)}，使用要求和注意事项见该方法。
     * <p>
     * <b>服务情景：</b>接收方收到混合加密的大文件后，用自己的私钥还原明文文件，并读取元数据和摘要用于审计或展示。
     *
     * @param asymmetricKey       接收方的私钥；加密时是否使用了 asymmetricKey，这里必须保持一致
     * @param symmetricKey        对称密钥；为 null 时使用文件里被 asymmetricKey 加密的随机会话密钥（要求加密时 symmetricKey 也为 null）
     * @param encryptedFileName   密文文件路径
     * @param plainDataFileName   输出的明文文件路径，已存在则覆盖
     * @param digitalSignatureKey 非 null 时用发送方的公钥解开并验证元数据，验证失败抛 ProviderException；为 null 时跳过验证
     * @param meta                输出参数，可为 null：解密后回填元数据文本（仅 digitalSignatureKey 非 null 时）和明文摘要
     * @throws IOException                        密文文件不存在、格式损坏，密钥不对或数据被篡改（GCM 认证失败以 IOException 形式抛出），或摘要校验失败
     * @throws NoSuchAlgorithmException           配置的摘要算法或加密算法不可用
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法
     * @throws InvalidAlgorithmParameterException 配置的对称 transformation 不是 GCM
     * @throws IllegalBlockSizeException          头部信息（摘要、IV、会话密钥）的密文长度与 asymmetricKey 不匹配
     * @throws BadPaddingException                头部信息（摘要、IV、会话密钥）无法用 asymmetricKey 解开：私钥不对，或数据损坏
     * @throws ProviderException                  数字签名验证失败：元数据无法用 digitalSignatureKey 解开
     */
    public static void decrypt(Key asymmetricKey, SecretKey symmetricKey, String encryptedFileName, String plainDataFileName, Key digitalSignatureKey, @Nullable EncryptionMeta meta) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        decrypt(asymmetricKey, symmetricKey, encryptedFileName, plainDataFileName, digitalSignatureKey, meta, ALGORITHM_MESSAGEDIGEST);
    }

    /**
     * <b>目的：</b>解密混合加密的大文件（流式处理）：读出文件头，用 asymmetricKey 解开摘要、IV 和会话密钥，流式解密正文写入明文文件，
     * 再重新计算明文摘要，与文件头里的摘要比较（常量时间比较）。文件格式见 {@link #encrypt(Key, SecretKey, String, String, Key, String)}。
     * <p>
     * <b>服务情景：</b>接收方收到混合加密的大文件后，用自己的私钥还原明文文件，并读取元数据和摘要用于审计或展示。
     * <p>
     * <b>注意：</b>摘要校验失败时明文文件已经写出，不会被自动删除，调用方应自行处理；
     * asymmetricKey 为 null（纯对称模式）时文件里没有摘要，不做摘要比较，但仍会计算摘要并回填到 meta。
     *
     * @param asymmetricKey       接收方的私钥；加密时是否使用了 asymmetricKey，这里必须保持一致（加密时为 null，这里也必须为 null，并且必须提供 symmetricKey）
     * @param symmetricKey        对称密钥；为 null 时使用文件里被 asymmetricKey 加密的随机会话密钥（要求加密时 symmetricKey 也为 null）
     * @param encryptedFileName   密文文件路径
     * @param plainDataFileName   输出的明文文件路径，已存在则覆盖
     * @param digitalSignatureKey 非 null 时用发送方的公钥解开并验证元数据，验证失败抛 ProviderException；为 null 时跳过验证
     * @param meta                输出参数，可为 null：解密后回填元数据文本（仅 digitalSignatureKey 非 null 时）和明文摘要（格式「算法: 十六进制」）
     * @param md5Algorithm        计算明文摘要的算法：MD5、SHA-1、SHA-256 或 SHA3-256 等，参见
     *                            https://en.wikipedia.org/wiki/SHA-3 （章节 Comparison of SHA functions）；必须与加密时使用的算法一致
     * @throws IOException                        密文文件不存在、格式损坏，密钥不对或数据被篡改（GCM 认证失败以 IOException 形式抛出），或摘要校验失败（"MD5 verification failed"）
     * @throws NoSuchAlgorithmException           配置的摘要算法或加密算法不可用
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法
     * @throws InvalidAlgorithmParameterException 配置的对称 transformation 不是 GCM
     * @throws IllegalBlockSizeException          头部信息（摘要、IV、会话密钥）的密文长度与 asymmetricKey 不匹配
     * @throws BadPaddingException                头部信息（摘要、IV、会话密钥）无法用 asymmetricKey 解开：私钥不对，或数据损坏
     * @throws ProviderException                  数字签名验证失败：元数据无法用 digitalSignatureKey 解开
     */
    public static void decrypt(Key asymmetricKey, SecretKey symmetricKey, String encryptedFileName, String plainDataFileName, Key digitalSignatureKey, @Nullable EncryptionMeta meta, String md5Algorithm) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        try (DataInputStream dis = new DataInputStream(new FileInputStream(encryptedFileName));) {
            //0. metadata
            byte[] metadata = readHeaderBlock(dis, "metadata");
            if (digitalSignatureKey != null) {
                try {
                    metadata = decrypt(digitalSignatureKey, metadata);
                    if (meta != null) {
                        meta.setInfo(new String(metadata, StandardCharsets.UTF_8));
                    }
                } catch (Exception ex) {
                    throw new ProviderException("Digital Signature verification failed", ex);
                }
//                String metaInfo = new String(metadata, StandardCharsets.UTF_8);
//                System.out.println(metaInfo);
            }
            //1. read md5
            byte[] decryptedMD5 = null;
            if (asymmetricKey != null) {
                byte[] encryptedMD5 = readHeaderBlock(dis, "digest");
                decryptedMD5 = decrypt(asymmetricKey, encryptedMD5);
            }
            //2. read iv
            byte[] asymmetricEncryptedIV = readHeaderBlock(dis, "IV");
            byte[] iv;
            if (asymmetricKey == null) {
                iv = asymmetricEncryptedIV;
            } else {
                //3. read session key
                iv = decrypt(asymmetricKey, asymmetricEncryptedIV);
                if (symmetricKey == null) {//decrypt with asymmetric encrypted random session
                    byte[] asymmetricEncryptedSymmetricKeyAlgorithm = readHeaderBlock(dis, "key algorithm");
                    byte[] symmetricKeyAlgorithm = decrypt(asymmetricKey, asymmetricEncryptedSymmetricKeyAlgorithm);
                    String keyAlgorithm = new String(symmetricKeyAlgorithm, StandardCharsets.ISO_8859_1);
                    byte[] asymmetricEncryptedSessionKey = readHeaderBlock(dis, "session key");
                    byte[] sessionKey = decrypt(asymmetricKey, asymmetricEncryptedSessionKey);
                    symmetricKey = loadSymmetricKey(sessionKey, keyAlgorithm);
                }
            }
            Cipher cipher = buildCypher_GCM(false, symmetricKey, iv);
            //4. decrypt streaming
            try (CipherInputStream cis = new CipherInputStream(dis, cipher); FileOutputStream fos = new FileOutputStream(plainDataFileName);) {
                final int BUFF_SIZE = 102400;
                final byte[] buffer = new byte[BUFF_SIZE];
                int byteRead;
                // Read through the file, decrypting each byte.
                while ((byteRead = cis.read(buffer)) != -1) {
                    fos.write(buffer, 0, byteRead);
                }
            }
            byte[] md5 = md5(new File(plainDataFileName), md5Algorithm);
            if (meta != null) {
                meta.setMd5(md5Algorithm + ": " + md5ToString(md5));
            }
            if (decryptedMD5 != null) {
                boolean isMatch = md5 != null && MessageDigest.isEqual(md5, decryptedMD5);
                if (!isMatch) {
                    throw new IOException("MD5 verification failed");
                }
            }
        }
    }

    /**
     * <b>目的：</b>解密 {@link #encrypt(Key, SecretKey, byte[], Key)} 生成的内存密文包，摘要算法使用全局配置的 {@link #ALGORITHM_MESSAGEDIGEST}；
     * 其余等同于 {@link #decrypt(Key, SecretKey, byte[], Key, EncryptionMeta, String)}，使用要求和注意事项见该方法。
     * <p>
     * <b>服务情景：</b>接收方收到混合加密的报文或数据包后，用自己的私钥在内存中还原明文，并读取元数据和摘要用于审计或展示。
     *
     * @param asymmetricKey       接收方的私钥；加密时是否使用了 asymmetricKey，这里必须保持一致
     * @param symmetricKey        对称密钥；为 null 时使用密文包里被 asymmetricKey 加密的随机会话密钥（要求加密时 symmetricKey 也为 null）
     * @param encryptedData       密文包
     * @param digitalSignatureKey 非 null 时用发送方的公钥解开并验证元数据，验证失败抛 ProviderException；为 null 时跳过验证
     * @param meta                输出参数，可为 null：解密后回填元数据文本（仅 digitalSignatureKey 非 null 时）和明文摘要
     * @return 明文
     * @throws IOException                        密文包格式损坏，密钥不对或数据被篡改（GCM 认证失败以 IOException 形式抛出），或摘要校验失败
     * @throws NoSuchAlgorithmException           配置的摘要算法或加密算法不可用
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法
     * @throws InvalidAlgorithmParameterException 配置的对称 transformation 不是 GCM
     * @throws IllegalBlockSizeException          头部信息（摘要、IV、会话密钥）的密文长度与 asymmetricKey 不匹配
     * @throws BadPaddingException                头部信息（摘要、IV、会话密钥）无法用 asymmetricKey 解开：私钥不对，或数据损坏
     * @throws ProviderException                  数字签名验证失败：元数据无法用 digitalSignatureKey 解开
     */
    public static byte[] decrypt(Key asymmetricKey, SecretKey symmetricKey, byte[] encryptedData, Key digitalSignatureKey, @Nullable EncryptionMeta meta) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        return decrypt(asymmetricKey, symmetricKey, encryptedData, digitalSignatureKey, meta, ALGORITHM_MESSAGEDIGEST);
    }

    /**
     * <b>目的：</b>解密混合加密的内存密文包：读出头部，用 asymmetricKey 解开摘要、IV 和会话密钥，解密正文，
     * 再重新计算明文摘要，与头部里的摘要比较（常量时间比较）。密文包格式见 {@link #encrypt(Key, SecretKey, String, String, Key, String)}。
     * <p>
     * <b>服务情景：</b>接收方收到混合加密的报文或数据包后，用自己的私钥在内存中还原明文，并读取元数据和摘要用于审计或展示。
     * asymmetricKey 为 null（纯对称模式）时密文包里没有摘要，不做摘要比较，但仍会计算摘要并回填到 meta。
     *
     * @param asymmetricKey       接收方的私钥；加密时是否使用了 asymmetricKey，这里必须保持一致（加密时为 null，这里也必须为 null，并且必须提供 symmetricKey）
     * @param symmetricKey        对称密钥；为 null 时使用密文包里被 asymmetricKey 加密的随机会话密钥（要求加密时 symmetricKey 也为 null）
     * @param encryptedData       密文包
     * @param digitalSignatureKey 非 null 时用发送方的公钥解开并验证元数据，验证失败抛 ProviderException；为 null 时跳过验证
     * @param meta                输出参数，可为 null：解密后回填元数据文本（仅 digitalSignatureKey 非 null 时）和明文摘要（格式「算法: 十六进制」）
     * @param md5Algorithm        计算明文摘要的算法：MD5、SHA-1、SHA-256 或 SHA3-256 等，参见
     *                            https://en.wikipedia.org/wiki/SHA-3 （章节 Comparison of SHA functions）；必须与加密时使用的算法一致
     * @return 明文
     * @throws IOException                        密文包格式损坏，密钥不对或数据被篡改（GCM 认证失败以 IOException 形式抛出），或摘要校验失败（"MD5 verification failed"）
     * @throws NoSuchAlgorithmException           配置的摘要算法或加密算法不可用
     * @throws NoSuchPaddingException             配置的 transformation 中的填充方式不被支持
     * @throws InvalidKeyException                密钥不合法
     * @throws InvalidAlgorithmParameterException 配置的对称 transformation 不是 GCM
     * @throws IllegalBlockSizeException          头部信息（摘要、IV、会话密钥）的密文长度与 asymmetricKey 不匹配
     * @throws BadPaddingException                头部信息（摘要、IV、会话密钥）无法用 asymmetricKey 解开：私钥不对，或数据损坏
     * @throws ProviderException                  数字签名验证失败：元数据无法用 digitalSignatureKey 解开
     */
    public static byte[] decrypt(Key asymmetricKey, SecretKey symmetricKey, byte[] encryptedData, Key digitalSignatureKey, @Nullable EncryptionMeta meta, String md5Algorithm) throws IOException, NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        byte[] ret;
        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(encryptedData));) {
            //0. metadata
            byte[] metadata = readHeaderBlock(dis, "metadata");
            if (digitalSignatureKey != null) {
                try {
                    metadata = decrypt(digitalSignatureKey, metadata);
                    if (meta != null) {
                        meta.setInfo(new String(metadata, StandardCharsets.UTF_8));
                    }
                } catch (Exception ex) {
                    throw new ProviderException("Digital Signature verification failed", ex);
                }
//                String metaInfo = new String(metadata, StandardCharsets.UTF_8);
//                System.out.println(metaInfo);
            }
            //1. read md5
            byte[] decryptedMD5 = null;
            if (asymmetricKey != null) {
                byte[] encryptedMD5 = readHeaderBlock(dis, "digest");
                decryptedMD5 = decrypt(asymmetricKey, encryptedMD5);
            }
            //2. read iv
            byte[] asymmetricEncryptedIV = readHeaderBlock(dis, "IV");
            byte[] iv;
            if (asymmetricKey == null) {
                iv = asymmetricEncryptedIV;
            } else {
                //3. read session key
                iv = decrypt(asymmetricKey, asymmetricEncryptedIV);
                if (symmetricKey == null) {//decrypt with asymmetric encrypted random session
                    byte[] asymmetricEncryptedSymmetricKeyAlgorithm = readHeaderBlock(dis, "key algorithm");
                    byte[] symmetricKeyAlgorithm = decrypt(asymmetricKey, asymmetricEncryptedSymmetricKeyAlgorithm);
                    String keyAlgorithm = new String(symmetricKeyAlgorithm, StandardCharsets.ISO_8859_1);
                    byte[] asymmetricEncryptedSessionKey = readHeaderBlock(dis, "session key");
                    byte[] sessionKey = decrypt(asymmetricKey, asymmetricEncryptedSessionKey);
                    symmetricKey = loadSymmetricKey(sessionKey, keyAlgorithm);
                }
            }
            Cipher cipher = buildCypher_GCM(false, symmetricKey, iv);
            //4. decrypt streaming
            try (CipherInputStream cis = new CipherInputStream(dis, cipher); ByteArrayOutputStream bos = new ByteArrayOutputStream();) {
                final int BUFF_SIZE = 102400;
                final byte[] buffer = new byte[BUFF_SIZE];
                int byteRead;
                // Read through the file, decrypting each byte.
                while ((byteRead = cis.read(buffer)) != -1) {
                    bos.write(buffer, 0, byteRead);
                }
                ret = bos.toByteArray();
            }

            byte[] md5 = md5(ret, md5Algorithm);
            if (meta != null) {
                meta.setMd5(md5Algorithm + ": " + md5ToString(md5));
            }
            if (decryptedMD5 != null) {
                boolean isMatch = md5 != null && MessageDigest.isEqual(md5, decryptedMD5);
                if (!isMatch) {
                    throw new IOException("MD5 verification failed");
                }
            }
        }
        return ret;
    }

    /**
     * REF284-Minor5: the most bytes that a block of the header of a hybrid ciphertext may have. A block is the metadata text ("time, host"), or what an asymmetric key made of a digest, an IV, the name of a key
     * algorithm or a session key (an RSA-16384 block is 2 KiB, an ML-KEM-1024 one is less than 2 KiB): 64 KiB is far above all of them.
     */
    private static final int MAX_HEADER_BLOCK_BYTES = 64 * 1024;

    /**
     * REF284-Minor5: reads a block of the header of a hybrid ciphertext: its length (4 bytes, big-endian), then its bytes. The length is a part of the data that is being decrypted, it is not trusted: it was given to
     * {@code new byte[dis.readInt()]}, so 8 bytes of input that declare 1.8 GiB were an {@code OutOfMemoryError} (an {@code Error}: the {@code catch (Exception)} of the caller does not catch it), and a negative
     * length was a {@code NegativeArraySizeException}.
     *
     * @param what the block, for the message
     * @throws IOException the length is negative or over {@link #MAX_HEADER_BLOCK_BYTES} (a corrupt ciphertext), or the data ends before the block does (EOFException)
     */
    private static byte[] readHeaderBlock(DataInputStream dis, String what) throws IOException {
        int length = dis.readInt();
        if (length < 0 || length > MAX_HEADER_BLOCK_BYTES) {
            throw new IOException("corrupt ciphertext: the length of the " + what + " is " + length + " bytes, a block of the header has at most " + MAX_HEADER_BLOCK_BYTES);
        }
        byte[] block = new byte[length];
        dis.readFully(block);
        return block;
    }
}
