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

package test.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.summerboot.jexpress.api.auth.LoginVo;
import org.summerboot.jexpress.api.auth.User;
import org.summerboot.jexpress.security.EncryptorUtil;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.util.format.FormatterUtil;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.testng.annotations.Test;

import javax.crypto.SecretKey;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.ProviderException;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestSecurity {

    public TestSecurity() {
    }

    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}
    @org.testng.annotations.BeforeClass
    public static void setUpClass() throws Exception {
    }

    @org.testng.annotations.AfterClass
    public static void tearDownClass() throws Exception {
    }

    @org.testng.annotations.BeforeMethod
    public void setUpMethod() throws Exception {
    }

    @org.testng.annotations.AfterMethod
    public void tearDownMethod() throws Exception {
    }

    @Test
    public void auth() throws GeneralSecurityException {
        String adminPwd = "changeit";
        EncryptorUtil.setMasterPassword(adminPwd);
        //SecurityUtil.SCERET_KEY = new SecretKeySpec(SecurityUtil.buildSecretKey(rootPwd), "AES");

        String plainPwd = "123456789";
        String encryptedPwd = EncryptorUtil.encrypt(plainPwd, false);
        String decryptedPwd = EncryptorUtil.decrypt(encryptedPwd, false);
        assertEquals(plainPwd, decryptedPwd);
    }

    @Test
    public void md5Test() throws Exception {
        String text = "abcdefg";
        byte[] md5 = EncryptorUtil.md5(text.getBytes(StandardCharsets.UTF_8), EncryptorUtil.ALGORITHM_MESSAGEDIGEST);
        String ms = EncryptorUtil.md5ToString(md5);
        System.out.println("MD5.SHA = " + ms);
        md5 = EncryptorUtil.md5(text.getBytes(StandardCharsets.UTF_8), EncryptorUtil.ALGORITHM_MESSAGEDIGEST);
        ms = EncryptorUtil.md5ToString(md5);
        System.out.println("MD5.SHA = " + ms);

        md5 = EncryptorUtil.md5(text.getBytes(StandardCharsets.UTF_8), "MD5");
        String ms2 = EncryptorUtil.md5ToString(md5);
        System.out.println("MD5.MD5 = " + ms2);
        md5 = EncryptorUtil.md5(text.getBytes(StandardCharsets.UTF_8), "MD5");
        ms2 = EncryptorUtil.md5ToString(md5);
        System.out.println("MD5.MD5 = " + ms2);
    }

    @Test
    public void symmetricTest() throws Exception {
        String data = "abcdefg";
        SecretKey key = EncryptorUtil.generateSymmetricKey();
        byte[] iv = EncryptorUtil.randomBytes(12);
        byte[] encrypted = EncryptorUtil.encrypt(key, iv, data.getBytes());
        byte[] decrypted = EncryptorUtil.decrypt(key, iv, encrypted);
        String txt = new String(decrypted);
        System.out.println("symmetricTest=" + txt);
        assertEquals(txt, data);

    }

    @Test
    public void asymmetricEncryptionTest() throws Exception {
        File keystoreFile = new File("src/test/resources/config/server.keystore");
        char[] keyStorePwd = "admin123".toCharArray();
        String alias = "fosvmra04t";
        char[] privateKeyPwd = "admin123".toCharArray();
        KeyPair keypair = EncryptorUtil.loadKeyPair(EncryptorUtil.KeyFileType.JKS, keystoreFile, keyStorePwd, alias, privateKeyPwd);

        byte[] plainBytes = String.valueOf(System.currentTimeMillis()).getBytes();
        //encrypte with private key
        byte[] encryptedBytes = EncryptorUtil.encrypt(keypair.getPrivate(), plainBytes);
        //Files.write(Paths.get(keystoreFile.getAbsolutePath() + ".enc"), encryptedBytes);
        byte[] decryptedBytes = EncryptorUtil.decrypt(keypair.getPublic(), encryptedBytes);
        assertEquals(plainBytes.length, decryptedBytes.length);
        for (int i = 0; i < plainBytes.length; i++) {
            assertEquals(plainBytes[i], decryptedBytes[i], "asymmetricEncryptionTest1 byte[" + i + "] not same");
        }
        //encrypte with public key
        encryptedBytes = EncryptorUtil.encrypt(keypair.getPublic(), plainBytes);
        decryptedBytes = EncryptorUtil.decrypt(keypair.getPrivate(), encryptedBytes);
        assertEquals(plainBytes.length, decryptedBytes.length);
        for (int i = 0; i < plainBytes.length; i++) {
            assertEquals(plainBytes[i], decryptedBytes[i], "asymmetricEncryptionTest2 byte[" + i + "] not same");
        }
    }

    @Test
    public void encryptFileTest() throws Exception {
        File keystoreFile = new File("src/test/resources/config/server.keystore");
        char[] keyStorePwd = "admin123".toCharArray();
        String alias = "fosvmra02t";
        char[] privateKeyPwd = "admin123".toCharArray();
        KeyPair keypair = EncryptorUtil.loadKeyPair(EncryptorUtil.KeyFileType.JKS, keystoreFile, keyStorePwd, alias, privateKeyPwd);
        SecretKey sessionKey = EncryptorUtil.generateSymmetricKey();
        Key publicKey = keypair.getPublic();
        Key privateKey = keypair.getPrivate();

        String info = "encryptFileTest";
        encryptFile(null, null, sessionKey, info + " test1");
        encryptFile(publicKey, privateKey, null, info + " test2");
        encryptFile(privateKey, publicKey, null, info + " test3");
        encryptFile(publicKey, privateKey, sessionKey, info + " test4");
        encryptFile(privateKey, publicKey, sessionKey, info + " test5");
    }

    @Test
    public void encryptDataTest() throws Exception {
        File keystoreFile = new File("src/test/resources/config/server.keystore");
        char[] keyStorePwd = "admin123".toCharArray();
        String alias = "fosvmra02t";
        char[] privateKeyPwd = "admin123".toCharArray();
        KeyPair keypair = EncryptorUtil.loadKeyPair(EncryptorUtil.KeyFileType.JKS, keystoreFile, keyStorePwd, alias, privateKeyPwd);
        SecretKey sessionKey = EncryptorUtil.generateSymmetricKey();
        Key publicKey = keypair.getPublic();
        Key privateKey = keypair.getPrivate();

        String info = "encryptDataTest";
        encryptData(null, null, sessionKey, info + " test1");
        encryptData(publicKey, privateKey, null, info + " test2");
        encryptData(privateKey, publicKey, null, info + " test3");
        encryptData(publicKey, privateKey, sessionKey, info + " test4");
        encryptData(privateKey, publicKey, sessionKey, info + " test5");
    }

    @Test
    public void encryptFileDecryptDataTest() throws Exception {
        File keystoreFile = new File("src/test/resources/config/server.keystore");
        char[] keyStorePwd = "admin123".toCharArray();
        String alias = "fosvmra02t";
        char[] privateKeyPwd = "admin123".toCharArray();
        KeyPair keypair = EncryptorUtil.loadKeyPair(EncryptorUtil.KeyFileType.JKS, keystoreFile, keyStorePwd, alias, privateKeyPwd);
        SecretKey sessionKey = EncryptorUtil.generateSymmetricKey();
        Key publicKey = keypair.getPublic();
        Key privateKey = keypair.getPrivate();

        String info = "encryptFileDecryptDataTest";
        encryptFileDecryptData(null, null, sessionKey, info + " test1");
        encryptFileDecryptData(publicKey, privateKey, null, info + " test2");
        encryptFileDecryptData(privateKey, publicKey, null, info + " test3");
        encryptFileDecryptData(publicKey, privateKey, sessionKey, info + " test4");
        encryptFileDecryptData(privateKey, publicKey, sessionKey, info + " test5");
    }

    @Test
    public void encryptDataDecryptFileTest() throws Exception {
        File keystoreFile = new File("src/test/resources/config/server.keystore");
        char[] keyStorePwd = "admin123".toCharArray();
        String alias = "fosvmra02t";
        char[] privateKeyPwd = "admin123".toCharArray();
        KeyPair keypair = EncryptorUtil.loadKeyPair(EncryptorUtil.KeyFileType.JKS, keystoreFile, keyStorePwd, alias, privateKeyPwd);
        SecretKey sessionKey = EncryptorUtil.generateSymmetricKey();
        Key publicKey = keypair.getPublic();
        Key privateKey = keypair.getPrivate();

        String info = "encryptDataDecryptFileTest";
        encryptDataDecryptFile(null, null, sessionKey, info + " test1");
        encryptDataDecryptFile(publicKey, privateKey, null, info + " test2");
        encryptDataDecryptFile(privateKey, publicKey, null, info + " test3");
        encryptDataDecryptFile(publicKey, privateKey, sessionKey, info + " test4");
        encryptDataDecryptFile(privateKey, publicKey, sessionKey, info + " test5");
    }

    private void encryptFile(Key publicKey, Key privateKey, SecretKey sessionKey, String info) throws Exception {
        for (Key[] digitalSignatureKeys : getDigitalSignatureKeysList(publicKey, privateKey, true)) {
            File keystoreFile = new File("src/test/resources/config/server.keystore");
            EncryptorUtil.encrypt(publicKey, sessionKey, keystoreFile.getAbsolutePath(), keystoreFile.getAbsolutePath() + ".enc", digitalSignatureKeys[0]);
            EncryptorUtil.decrypt(privateKey, sessionKey, keystoreFile.getAbsolutePath() + ".enc", keystoreFile.getAbsolutePath() + ".dec.keystore", digitalSignatureKeys[1], null);
            byte[] plainBytes = Files.readAllBytes(keystoreFile.toPath());
            byte[] decryptedBytes = Files.readAllBytes(Paths.get(keystoreFile.getAbsolutePath() + ".dec.keystore"));
            assertEquals(plainBytes.length, decryptedBytes.length);
            for (int i = 0; i < plainBytes.length; i++) {
                assertEquals(plainBytes[i], decryptedBytes[i], info + " byte[" + i + "] not same");
            }
            Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".enc"));
            Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".dec.keystore"));
        }
        for (Key[] digitalSignatureKeys : getDigitalSignatureKeysList(publicKey, privateKey, false)) {
            File keystoreFile = new File("src/test/resources/config/server.keystore");
            EncryptorUtil.encrypt(publicKey, sessionKey, keystoreFile.getAbsolutePath(), keystoreFile.getAbsolutePath() + ".enc", digitalSignatureKeys[0]);
            try {
                EncryptorUtil.decrypt(privateKey, sessionKey, keystoreFile.getAbsolutePath() + ".enc", keystoreFile.getAbsolutePath() + ".dec.keystore", digitalSignatureKeys[1], null);
                assertTrue(false, info + "Digital Signature verification should failed");
            } catch (ProviderException ex) {
                assertTrue(true);
            } finally {
                Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".enc"));
                Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".dec.keystore"));
            }
        }
    }

    private void encryptData(Key publicKey, Key privateKey, SecretKey sessionKey, String info) throws Exception {
        for (Key[] digitalSignatureKeys : getDigitalSignatureKeysList(publicKey, privateKey, true)) {
            File keystoreFile = new File("src/test/resources/config/server.keystore");
            byte[] plainBytes = Files.readAllBytes(keystoreFile.toPath());
            //plainBytes = String.valueOf(System.currentTimeMillis()).getBytes();
            byte[] encryptedBytes = EncryptorUtil.encrypt(publicKey, sessionKey, plainBytes, digitalSignatureKeys[0]);
            encryptedBytes = EncryptorUtil.encrypt(publicKey, sessionKey, encryptedBytes, digitalSignatureKeys[0]);
            encryptedBytes = EncryptorUtil.encrypt(publicKey, sessionKey, encryptedBytes, digitalSignatureKeys[0]);
            byte[] decryptedBytes = EncryptorUtil.decrypt(privateKey, sessionKey, encryptedBytes, digitalSignatureKeys[1], null);
            decryptedBytes = EncryptorUtil.decrypt(privateKey, sessionKey, decryptedBytes, digitalSignatureKeys[1], null);
            decryptedBytes = EncryptorUtil.decrypt(privateKey, sessionKey, decryptedBytes, digitalSignatureKeys[1], null);
            assertEquals(plainBytes.length, decryptedBytes.length);
            for (int i = 0; i < plainBytes.length; i++) {
                assertEquals(plainBytes[i], decryptedBytes[i], info + " byte[" + i + "] not same");
            }
        }
        for (Key[] digitalSignatureKeys : getDigitalSignatureKeysList(publicKey, privateKey, false)) {
            File keystoreFile = new File("src/test/resources/config/server.keystore");
            byte[] plainBytes = Files.readAllBytes(keystoreFile.toPath());
            //plainBytes = String.valueOf(System.currentTimeMillis()).getBytes();
            byte[] encryptedBytes = EncryptorUtil.encrypt(publicKey, sessionKey, plainBytes, digitalSignatureKeys[0]);
            encryptedBytes = EncryptorUtil.encrypt(publicKey, sessionKey, encryptedBytes, digitalSignatureKeys[0]);
            encryptedBytes = EncryptorUtil.encrypt(publicKey, sessionKey, encryptedBytes, digitalSignatureKeys[0]);
            try {
                byte[] decryptedBytes = EncryptorUtil.decrypt(privateKey, sessionKey, encryptedBytes, digitalSignatureKeys[1], null);
                assertTrue(false, info + "Digital Signature verification should failed");
            } catch (ProviderException ex) {
                assertTrue(true);
            }
        }
    }

    private void encryptDataDecryptFile(Key publicKey, Key privateKey, SecretKey sessionKey, String info) throws Exception {
        for (Key[] digitalSignatureKeys : getDigitalSignatureKeysList(publicKey, privateKey, true)) {
            File keystoreFile = new File("src/test/resources/config/server.keystore");
            byte[] plainBytes = Files.readAllBytes(keystoreFile.toPath());
            //plainBytes = String.valueOf(System.currentTimeMillis()).getBytes();

            byte[] encryptedBytes = EncryptorUtil.encrypt(publicKey, sessionKey, plainBytes, digitalSignatureKeys[0]);
            Files.write(Paths.get(keystoreFile.getAbsolutePath() + ".enc"), encryptedBytes);
            EncryptorUtil.decrypt(privateKey, sessionKey, keystoreFile.getAbsolutePath() + ".enc", keystoreFile.getAbsolutePath() + ".dec.keystore", digitalSignatureKeys[1], null);
            byte[] decryptedBytes = Files.readAllBytes(Paths.get(keystoreFile.getAbsolutePath() + ".dec.keystore"));
            assertEquals(plainBytes.length, decryptedBytes.length);
            for (int i = 0; i < plainBytes.length; i++) {
                assertEquals(plainBytes[i], decryptedBytes[i], info + " byte[" + i + "] not same");
            }
            Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".enc"));
            Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".dec.keystore"));
        }

        for (Key[] digitalSignatureKeys : getDigitalSignatureKeysList(publicKey, privateKey, false)) {
            File keystoreFile = new File("src/test/resources/config/server.keystore");
            byte[] plainBytes = Files.readAllBytes(keystoreFile.toPath());
            //plainBytes = String.valueOf(System.currentTimeMillis()).getBytes();

            byte[] encryptedBytes = EncryptorUtil.encrypt(publicKey, sessionKey, plainBytes, digitalSignatureKeys[0]);
            Files.write(Paths.get(keystoreFile.getAbsolutePath() + ".enc"), encryptedBytes);
            try {
                EncryptorUtil.decrypt(privateKey, sessionKey, keystoreFile.getAbsolutePath() + ".enc", keystoreFile.getAbsolutePath() + ".dec.keystore", digitalSignatureKeys[1], null);
                assertTrue(false, info + "Digital Signature verification should failed");
            } catch (ProviderException ex) {
                assertTrue(true);
            } finally {
                Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".enc"));
                Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".dec.keystore"));
            }
        }
    }

    private void encryptFileDecryptData(Key publicKey, Key privateKey, SecretKey sessionKey, String info) throws Exception {
        for (Key[] digitalSignatureKeys : getDigitalSignatureKeysList(publicKey, privateKey, true)) {
            File keystoreFile = new File("src/test/resources/config/server.keystore");
            byte[] plainBytes = Files.readAllBytes(keystoreFile.toPath());
            EncryptorUtil.encrypt(publicKey, sessionKey, keystoreFile.getAbsolutePath(), keystoreFile.getAbsolutePath() + ".enc", digitalSignatureKeys[0], "MD5");

            byte[] encryptedBytes = Files.readAllBytes(Paths.get(keystoreFile.getAbsolutePath() + ".enc"));
            byte[] decryptedBytes = EncryptorUtil.decrypt(privateKey, sessionKey, encryptedBytes, digitalSignatureKeys[1], null, "MD5");
            assertEquals(plainBytes.length, decryptedBytes.length);
            for (int i = 0; i < plainBytes.length; i++) {
                assertEquals(plainBytes[i], decryptedBytes[i], info + " byte[" + i + "] not same");
            }
            Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".enc"));
        }
        for (Key[] digitalSignatureKeys : getDigitalSignatureKeysList(publicKey, privateKey, false)) {
            File keystoreFile = new File("src/test/resources/config/server.keystore");
            byte[] plainBytes = Files.readAllBytes(keystoreFile.toPath());
            EncryptorUtil.encrypt(publicKey, sessionKey, keystoreFile.getAbsolutePath(), keystoreFile.getAbsolutePath() + ".enc", digitalSignatureKeys[0]);

            byte[] encryptedBytes = Files.readAllBytes(Paths.get(keystoreFile.getAbsolutePath() + ".enc"));
            try {
                byte[] decryptedBytes = EncryptorUtil.decrypt(privateKey, sessionKey, encryptedBytes, digitalSignatureKeys[1], null);
                assertTrue(false, info + "Digital Signature verification should failed");
            } catch (ProviderException ex) {
                assertTrue(true);
            } finally {
                Files.deleteIfExists(Paths.get(keystoreFile.getAbsolutePath() + ".enc"));
            }
        }
    }

    private List<Key[]> getDigitalSignatureKeysList(Key publicKey, Key privateKey, boolean isHappyPath) {
        List<Key[]> ret = new ArrayList();
        if (isHappyPath) {
            Key[] ks1 = {null, null};
            ret.add(ks1);
            Key[] ks2 = {publicKey, privateKey};
            ret.add(ks2);
            Key[] ks3 = {privateKey, publicKey};
            ret.add(ks3);
        } else {
            if (publicKey != null) {
                Key[] ks4 = {publicKey, publicKey};
                ret.add(ks4);
            }
            if (privateKey != null) {
                Key[] ks5 = {privateKey, privateKey};
                ret.add(ks5);
            }
        }
        return ret;
    }

    @Test
    public void loadPublicKeyTest() throws Exception {
        File permFile = new File("src/test/resources/keys/public.key");
        PublicKey p = EncryptorUtil.loadPublicKey(EncryptorUtil.KeyFileType.PKCS8, permFile);
        System.out.println("p=" + p);
        assertNotNull(p);
    }

    @Test
    public void loadPrivateKey_PKCS8_Test() throws Exception {
        File permFile = new File("src/test/resources/keys/private_1.key");
        PrivateKey k = EncryptorUtil.loadPrivateKey(permFile);
        System.out.println("k=" + k);
        assertNotNull(k);
        char[] pwd = null;
        k = EncryptorUtil.loadPrivateKey(permFile, pwd);
        System.out.println("k=" + k);
        assertNotNull(k);
    }

    @Test
    public void loadEncryptedPrivateKey_PKCS8_Test() throws Exception {
        File permFile = new File("src/test/resources/keys/private_1.key.enc.pkcs8");
        char[] pwd = "admin123".toCharArray();
        PrivateKey k = EncryptorUtil.loadPrivateKey(permFile, pwd);
        System.out.println("k=" + k);
        assertNotNull(k);
    }

    @Test(expectedExceptions = GeneralSecurityException.class)
    public void loadEncryptedPrivateKey_PKCS8_WrongPwdTest() throws Exception {
        File permFile = new File("src/test/resources/keys/private_1.key.enc.pkcs8");
        char[] pwd = "wrongpassword".toCharArray();
        PrivateKey k = EncryptorUtil.loadPrivateKey(permFile, pwd);
    }

    @Test
    public void testencrypt() throws GeneralSecurityException {
        testProtectLine("abcdefg");
        testProtectLine("AD)rLFSb(qX~X~3)C[xL)");
        testProtectLine("dd)DEC(abcde)");
        testProtectLine("dd)ENC(abcde))");
    }

    private void testProtectLine(final String plain) throws GeneralSecurityException {
        final String enc1 = EncryptorUtil.encrypt(plain, false);
        final String enc2 = EncryptorUtil.encrypt(plain, false);
        assertNotEquals(enc1, enc2);

        final String wrapped = "DEC(" + plain + ")";
        String encrypted = EncryptorUtil.encrypt(wrapped, true);
        System.out.println("\n\nencrypted=" + encrypted);
        String decrypted = EncryptorUtil.decrypt(encrypted, false);
        System.out.println("decrypted=" + decrypted);
        System.out.println("    plain=" + plain);
        assertEquals(decrypted, plain);

        final String linePlain = "aaa=" + wrapped;
        String lineEncrypted = FormatterUtil.updateProtectedLine(linePlain, true);
        System.out.println("\n\nlineEncrypted=" + lineEncrypted);
        String lineDecrypted = FormatterUtil.updateProtectedLine(lineEncrypted, false);
        System.out.println("lineDecrypted=" + lineDecrypted);
        System.out.println("    linePlain=" + linePlain);
        //assertEquals(lineEncrypted, "aaa=ENC(" + enc + ")");
        assertEquals(lineDecrypted, linePlain);

        lineEncrypted = FormatterUtil.updateProtectedLine(linePlain, true);
        System.out.println("\n\nlineEncrypted=" + lineEncrypted);
        lineDecrypted = FormatterUtil.updateProtectedLine(lineEncrypted, false);
        System.out.println("lineDecrypted=" + lineDecrypted);
        System.out.println("    linePlain=" + linePlain);
        //assertEquals(lineEncrypted, "aaa=ENC(" + enc + ")");
        assertEquals(lineDecrypted, linePlain);

        lineEncrypted = FormatterUtil.updateProtectedLine("adfas", true);
        assertNull(lineEncrypted);
        lineDecrypted = FormatterUtil.updateProtectedLine("adfas", false);
        assertNull(lineDecrypted);
    }

    @Test
    public void testInjectionIssue() {
        byte[] userInputData = new byte[128];
        for (int i = 0; i < 128; i++) {// byte i=127, then i++ =-128
            userInputData[i] = (byte) i;
        }
        String userInput = new String(userInputData);
        System.out.println("userInput=" + userInput);
        String substitute = "";
        Pattern pattern = SecurityUtil.PATTERN_UNPRINTABLE;
        String cleared = pattern.matcher(userInput).replaceAll(substitute);
        System.out.println("cleared=" + cleared);

        byte[] expectedData = new byte[128 - 33];
        for (byte i = 32; i < 127; i++) {
            expectedData[i - 32] = i;
        }
        String expectedString = new String(expectedData);
        assertEquals(cleared, expectedString);

        userInput = expectedString + "\r\n\t";
        pattern = SecurityUtil.PATTERN_UNPRINTABLE_CRLFTAB;
        cleared = pattern.matcher(userInput).replaceAll(substitute);
        System.out.println("cleared=" + cleared);
        assertEquals(cleared, userInput);
    }

    @Test
    public void testLoginVo() throws JsonProcessingException {
        String username = "!@#$%^&*()_+-=[]\\{}|;':\",./<>?";
        String password = " !@#$%^&*()_+-=[]\\{}|;':\",./<>? ";
        LoginVo vo = new LoginVo(username, password);
        String json = BeanUtil.toJson(vo, true, true);
        System.out.println("json=" + json);
        LoginVo vo2 = BeanUtil.fromJson(json, LoginVo.class);
        assertEquals(vo.getUsername(), vo2.getUsername());
        assertEquals(vo.getPassword(), vo2.getPassword());
    }

    @Test
    public void testCallerSerialization() throws JsonProcessingException {
        User user = new User(1L, "tenantName", 2L, "uid");
        user.addGroup("group1");
        user.addGroup("group2");
        user.setCustomizedField("key1", "value1");
        user.setCustomizedField("key2", "value2");
        user.setCustomizedField("key3", "value3");
        String json = BeanUtil.toJson(user, true, false);
        System.out.println("json=" + json);
        User user2 = BeanUtil.fromJson(json, User.class);
        assertEquals(user.getTenantId(), user2.getTenantId());
        assertEquals(user.getTenantName(), user2.getTenantName());
        assertEquals(user.getId(), user2.getId());
        assertEquals(user.getUid(), user2.getUid());
        assertEquals(user.getDisplayName(), user2.getDisplayName());
        assertEquals(user.getType(), user2.getType());
        assertEquals(user.isEnabled(), user2.isEnabled());
        assertEquals(user.getTokenTtlSec(), user2.getTokenTtlSec());
        assertEquals(user.getGroups().size(), user2.getGroups().size());
        assertEquals(user.getCustomizedFields().size(), user2.customizedFields().size());
        assertNull(user2.getPassword());
    }


    @Test
    public void testEscape4Filename() throws IOException {
        Map<String, String> testCases = new LinkedHashMap<>();
        testCases.put("/myapps/MockService/mock_response/../../../../../../../etc/passwd_GET.properties", "/myapps/MockService/mock_response/etc/passwd_GET.properties");
        testCases.put("config/settings.properties", "config/settings.properties");
        testCases.put("../../../etc/passwd", "etc/passwd");
        testCases.put("/../../../../../../../../../../../../windows/win.ini", "/windows/win.ini");
        testCases.put("..\\..\\..\\windows\\system32\\config", "windows/system32/config");
        testCases.put("C:/absolute/path/file.txt", "C:/absolute/path/file.txt");
        testCases.put("C:/absolute/path/.././file.txt", "C:/absolute/path/file.txt");
        testCases.put("normal_file.txt", "normal_file.txt");
        testCases.put("folder/subfolder/file.txt", "folder/subfolder/file.txt");
        testCases.put("../../folder/../file.txt", "folder/file.txt");
        testCases.put("..", "");
        testCases.put("", "");
        testCases.put("/", "/");
        testCases.put("file?with?question.txt", "file_with_question.txt");
        testCases.put("/.%2e/.%2e/.%2e/.%2e/windows/win.ini", "/windows/win.ini");
        testCases.put("%2e%2e%2f%2e%2e%2fetc%2fpasswd", "etc/passwd");
        testCases.put("././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././../../../../../../../../", "");
        testCases.put("/setup/setup-/../../log.jsp", "/setup/setup-/log.jsp");
        testCases.put("/jackrabbit/search.jsp?q=%\"<script>alert(1770213717)</script>", "/jackrabbit/search.jsp_q_%");
        testCases.put("/jackrabbit/search.jsp?q=%\"<script>alert(1770213718)</script>\"", "/jackrabbit/search.jsp_q_%");
        testCases.put("/jackrabbit/search.jsp?q=%'<script>alert(1770213719)</script>'", "/jackrabbit/search.jsp_q_%");
        testCases.put("<script>alert('XSS')</script>file.txt", "file.txt");
        testCases.put("file<iframe>.txt", "file.txt");
        testCases.put("javascript:alert(1)", "alert_1_");
        testCases.put("file'onclick=alert(1).txt", "file_alert_1_.txt");

        /*
        GET /.%2e/.%2e/.%2e/.%2e/windows/win.ini
/apps/MockService/mock_response/../../../../windows/win.ini_GET.properties

GET /index.jsp
GET /web-console/ServerInfo.jsp

GET ././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././../../../../../../../../
/apps/MockService/mock_response././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././././../../../../../../../../_GET.properties

GET /setup/setup-/../../log.jsp
/apps/MockService/mock_response/setup/setup-/../../log.jsp_GET.properties

GET /jackrabbit/search.jsp
java.lang.IllegalArgumentException: invalid hex byte '"<' at index 26 of '/jackrabbit/search.jsp?q=%"<script>alert(1770213717)</script>'

GET /
java.lang.IllegalArgumentException: invalid hex byte '{(' at index 10 of '/?action:%{(new java.lang.ProcessBuilder(new java.lang.String[]{'id'})).start()}'

GET /../../../../../../../etc/passwd
/apps/MockService/mock_response/../../../../../../../etc/passwd_GET.properties


GET /../../../../../../../../../../../../windows/win.ini
/apps/MockService/mock_response/../../../../../../../../../../../../windows/win.ini_GET.properties
         */
        for (String testCase : testCases.keySet()) {
            String escaped = SecurityUtil.escape4Filename(testCase);
            File file = new File(escaped);
            System.out.println("Original: " + testCase + " => Escaped: " + escaped);
            assertEquals(escaped, testCases.get(testCase));

            System.out.println("file.p=" + file.getPath() + "\n\t file.a=" + file.getAbsolutePath() + "\n\t file.c=" + file.getCanonicalPath());
            assertEquals(file.getAbsolutePath().toLowerCase(), file.getCanonicalPath().toLowerCase());
        }
    }

    @Test
    public void testURLDecoder() {

    }
}
