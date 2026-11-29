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

package test.config;

import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.boot.config.JExpressConfig;
import org.summerboot.jexpress.security.EncryptorUtil;
import org.summerboot.jexpress.security.auth.config.AuthConfig;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import test.TestConstant;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class ConfigTest {

    public ConfigTest() {
    }

    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}
    @BeforeClass
    public static void setUpClass() throws Exception {
        EncryptorUtil.setMasterPassword(TestConstant.DEFAULT_ADMIN_MM);
    }

    @AfterClass
    public static void tearDownClass() throws Exception {
    }

    @BeforeMethod
    public void setUpMethod() throws Exception {
    }

    @AfterMethod
    public void tearDownMethod() throws Exception {
    }

    @Test
    public void testHashSetContainsNull() {
        Set s = new HashSet();
        boolean r = s.contains(null);
        System.out.println(r);
        assertFalse(r);
    }

    @Test
    public void testHttpCfg() throws IOException {
        MyHttpClientConfig cfg = MyHttpClientConfig.cfg;
        File cfgFile_src = new File("src/test/resources/config/cfg_http_dev.properties");
        cfg.load(cfgFile_src, true);
        cfg.load(cfgFile_src, true);
        System.out.println(cfg);
    }

    @Test
    public void testSave() throws Exception {
        File cfgFile_src = new File("src/test/resources/config/cfg_all.properties");
        File cfgFile_decrypted = new File("src/test/resources/config/cfg_decrypted.properties");
        File cfgFile_encrypted = new File("src/test/resources/config/cfg_encrypted.properties");
        cfgFile_decrypted.delete();
        cfgFile_encrypted.delete();
        ConfigUtil.updatePasswords(cfgFile_src, cfgFile_src, true);
        ConfigUtil.updatePasswords(cfgFile_src, cfgFile_decrypted, false);
        ConfigUtil.updatePasswords(cfgFile_decrypted, cfgFile_encrypted, true);

        System.out.println(cfgFile_encrypted.getAbsolutePath());
        MockConfig cfg = MockConfig.cfg;
        JExpressConfig temp = cfg.temp();
        assertNotNull(temp);
        assertEquals(temp.getClass(), MockConfig.class);
        String error = null;
        try {
            cfg.load(cfgFile_encrypted, true);
        } catch (Exception ex) {
            error = ex.toString();
        }
        System.out.println("error=" + error);

        Map<String, String> updatedCfgs = new HashMap();
        updatedCfgs.put("java.string", "this is a new string");
        cfg.updateConfigFile(updatedCfgs);
        cfgFile_decrypted.delete();
        cfgFile_encrypted.delete();
    }

    @Test
    public void testConfigDump() {
        String t = BootConfig.generateTemplate(MockConfig2.class);
        System.out.println(t);
        String BR = BootConstants.BR;
        String expected = "#a1=a1" + BR
                + "#a2=a2b" + BR
                + "#a3=" + BR
                + "#a4=a4" + BR
                + "#i1=0" + BR
                + "#a5=DEC(" + BootConfig.DESC_PLAINPWD + ")" + BR;
        assertEquals(t, expected);
    }

    @Test
    public void testAuthConfigCustomizedValue() {
        AuthConfig cfg = AuthConfig.cfg;
        Set<String> scannedDeclareRoles = new HashSet<>(Arrays.asList("r3", "r2", "r1"));
        cfg.addDeclareRoles(scannedDeclareRoles);

        String t = BootConfig.generateTemplate(AuthConfig.class);
        System.out.println(t);
    }

    @Test
    public void testMockConfigDump() {
        String t = BootConfig.generateTemplate(MockConfig.class);
        System.out.println(t);
    }

    @Test
    public void testConfig() throws Exception {
        File cfgFile_src = new File("src/test/resources/config/cfg_all.properties");
        File cfgFile_decrypted = new File("src/test/resources/config/cfg_decrypted.properties");
        File cfgFile_encrypted = new File("src/test/resources/config/cfg_encrypted.properties");
        cfgFile_decrypted.delete();
        cfgFile_encrypted.delete();
        ConfigUtil.updatePasswords(cfgFile_src, cfgFile_src, true);
        ConfigUtil.updatePasswords(cfgFile_src, cfgFile_decrypted, false);
        ConfigUtil.updatePasswords(cfgFile_decrypted, cfgFile_encrypted, true);

        System.out.println(cfgFile_encrypted.getAbsolutePath());
        MockConfig cfg = MockConfig.cfg;
        //assertEquals(cfg.getDefault_char(), '8');
        assertEquals(cfg.getDefault_char(), 0);
        JExpressConfig temp = cfg.temp();
        assertNotNull(temp);
        assertEquals(temp.getClass(), MockConfig.class);
        String error = null;
        try {
            cfg.load(cfgFile_encrypted, true);
        } catch (Exception ex) {
            ex.printStackTrace();
            error = ex.toString();
        }
        System.out.println("error=" + error);
        assertEquals(cfg.getZoneId().getId(), "America/Toronto");

        // missing required
        assertNull(cfg.getRequired());
        assertTrue(error.contains("missing \"required.missing\""));

        assertTrue(cfg.isDefault_boolean());
        assertEquals(cfg.getDefault_byte(), 8);
        assertEquals(cfg.getDefault_char(), '8');
        assertEquals(cfg.getDefault_char(), 56);
        assertEquals(cfg.getDefault_short(), 88);
        assertEquals(cfg.getDefault_int(), 888);
        assertEquals(cfg.getDefault_long(), 8888);
        assertEquals(cfg.getDefault_float(), 88.88f);
        assertEquals(cfg.getDefault_double(), 888.888d);
        assertEquals(cfg.getDefault_String(), "888");

        //Immutable Map 
        Map<String, Integer> ba = cfg.getBindingAddresses();
        assertEquals(ba.size(), 2);
        int v = ba.get("0.0.0.0");
        assertEquals(v, 80);
        v = ba.get("127.0.0.1");
        assertEquals(v, 443);
        assertNull(ba.get("192.168.1.17"));
        try {
            ba.put("aa", 3);
            assertFalse(true);
        } catch (UnsupportedOperationException ex) {
        }

        //Immutable Set
        assertEquals(cfg.getSetString().size(), 2);
        assertTrue(cfg.getSetString().contains("set.string1"));
        assertTrue(cfg.getSetString().contains("set.string2中文"));
        assertEquals(cfg.getSetInt().size(), 3);
        assertTrue(cfg.getSetInt().contains(11));
        assertTrue(cfg.getSetInt().contains(12));
        assertTrue(cfg.getSetInt().contains(13));
        assertNull(cfg.getSetIntErr());
        assertTrue(error.contains("invalid \"set.intErr\" - "));
        assertEquals(cfg.getSetEmail().size(), 2);
        assertTrue(cfg.getSetEmail().contains("johndoe@dulawoffice.com"));
        assertTrue(cfg.getSetEmail().contains("janedoe@dulawoffice.com"));
        try {
            cfg.getSetString().add("aaa");
            assertFalse(true);
        } catch (UnsupportedOperationException ex) {
        }
        //Immutable List 
        assertEquals(cfg.getListString().size(), 2);
        assertEquals(cfg.getListString().get(0), "list.string1");
        assertEquals(cfg.getListString().get(1), "list.string2");
        assertEquals(cfg.getListInt().size(), 3);
        try {
            cfg.getListInt().add(0);
            assertFalse(true);
        } catch (UnsupportedOperationException ex) {
        }
        int i = cfg.getListInt().get(0);
        assertEquals(i, 23);
        i = cfg.getListInt().get(1);
        assertEquals(i, 22);
        i = cfg.getListInt().get(2);
        assertEquals(i, 21);
        assertNull(cfg.getListIntErr());
        assertTrue(error.contains("invalid \"list.intErr\" - "));
        //array
        assertEquals(cfg.getArrayString().length, 3);
        assertEquals(cfg.getArrayString()[0], "array.string1");
        assertEquals(cfg.getArrayString()[1], TestConstant.DEFAULT_ADMIN_MM);
        assertEquals(cfg.getArrayString()[2], "array.string3");
        assertNull(cfg.getArrayStringAsEmail());
        assertTrue(error.contains("invalid \"array.string\" - class [Ljava.lang.String;, error=java.lang.IllegalArgumentException: invalid email address format"));
        Integer[] ai = cfg.getArrayInteger();
        assertEquals(ai[0] - 11, 0);
        assertEquals(ai[1] - 22, 0);
        assertEquals(ai[2] - 33, 0);
        int[] a = cfg.getArrayInt();
        assertEquals(a[0] - 4, 0);
        assertEquals(a[1] - 5, 0);
        assertEquals(a[2] - 6, 0);
        assertNull(cfg.getArrayIntErr());
        assertTrue(error.contains("invalid \"array.intErr\" - "));

        //string
        assertEquals(cfg.getJavaString(), "this is a string");
        assertEquals(cfg.getJavaPassword(), TestConstant.DEFAULT_ADMIN_MM);
        assertNull(cfg.getPasswordWrong());
        assertTrue(error.contains("invalid \"java.passwordWrong\" - require encrypted format, missing warpper: ENC(encrypted value)"));
        assertEquals(cfg.getJavabyte(), 8);
        assertTrue(cfg.isJavabooleanTrue());
        assertFalse(cfg.isJavabooleanFalse());
        assertTrue(cfg.getJavaBooleanTrue());
        assertFalse(cfg.getJavaBooleanFalse());
        assertNull(cfg.getJavaBooleanNull());
        Byte by = 88;
        assertEquals(cfg.getJavaByte(), by);
        assertEquals(cfg.getJavachar(), 88);
        assertEquals(cfg.getJavashort(), 16);
        Short st = 1616;
        assertEquals(cfg.getJavaShort(), st);
        assertEquals(cfg.getJavaInt(), 32);
        assertEquals(cfg.getJavaInteger(), 3232);
        assertEquals(cfg.getJavalong(), 64);
        Long ln = 6464L;
        assertEquals(cfg.getJavaLong(), ln);
        assertEquals(Float.compare(cfg.getJavafloat(), 32.1F), 0);
        assertEquals(Float.compare(cfg.getJavaFloat(), 32.32F), 0);

        assertEquals(Double.compare(cfg.getJavadouble(), 64.1D), 0);
        assertEquals(Double.compare(cfg.getJavaDouble(), 64.64D), 0);
        assertEquals(cfg.getJavaBigDecimal(), BigDecimal.valueOf(512.512));
        assertEquals(cfg.getUri(), new URI("grpc://10.112.1.23:4444"));
        assertNull(cfg.getUriErr());
        assertTrue(error.contains("invalid \"java.uriErr\" - "));
        assertEquals(cfg.getUrl(), URI.create("ftp://url/v2").toURL());
        assertNull(cfg.getUrlErr());
        assertTrue(error.contains("invalid \"java.urlErr\" - "));
        assertEquals(cfg.getPath().toString(), "P:\\dir\\path.txt");
        assertEquals(cfg.getFile().toString(), "F:\\dir\\file.txt");
        assertTrue(error.contains("invalid \"java.FileErr\" - "));
        assertNull(cfg.getFileErr());
        assertEquals(cfg.getEnumOk(), MockConfig.Type.e2);
        assertNull(cfg.getEnumError());
        assertTrue(error.contains("invalid \"java.enumError\" - "));
        assertEquals(cfg.getRedirectOption(), HttpClient.Redirect.ALWAYS);

        assertNotNull(cfg.getKmf());
        assertNull(cfg.getKmfWrongStorePwd());
        final String root = new File("").getAbsolutePath();//"C:\\workspace\\framework\\SummerBoot\\jExpress";
        if ("BC".equals(EncryptorUtil.KEYSTORE_PROVIDER)) {
            assertTrue(error.contains("Failed to load \"" + root + "\\src\\test\\resources\\config\\keystore.p12\") - java.io.IOException: PKCS12 key store mac invalid - wrong password or corrupted file."));
        } else {
            assertTrue(error.contains("Failed to load \"" + root + "\\src\\test\\resources\\config\\keystore.p12\") - java.io.IOException: keystore password was incorrect"));
        }
        assertNull(cfg.getKmfWrongKeyPwd());
        assertTrue(error.contains("Failed to load \"" + root + "\\src\\test\\resources\\config\\keystore.p12\") - java.security.UnrecoverableKeyException: Get Key failed"));
        assertNull(cfg.getKmfNull());

        assertNotNull(cfg.getTmf());
        assertNull(cfg.getTmfWrongStorePwd());
        assertNull(cfg.getTmfNull());
        if ("BC".equals(EncryptorUtil.KEYSTORE_PROVIDER)) {
            assertTrue(error.contains("Failed to load \"" + root + "\\src\\test\\resources\\config\\truststore_grpc_server.p12\") - java.io.IOException: PKCS12 key store mac invalid - wrong password or corrupted file."));
        } else {
            assertTrue(error.contains("Failed to load \"" + root + "\\src\\test\\resources\\config\\truststore_grpc_server.p12\") - java.io.IOException: keystore password was incorrect"));
        }

        OffsetDateTime ots = cfg.getOffsetDateTime();//2022-10-22T12:48:49.3497928-04:00 = 1666457329349
        long TSL = 1666457329349L;
        assertEquals(ots.toInstant().toEpochMilli(), TSL);
        LocalDateTime lts = cfg.getLocalDateTime();
        assertEquals(lts.toInstant(ZoneOffset.ofHours(-4)).toEpochMilli(), TSL);

        assertTrue(error.contains("missing \"noCfgValue.case1\""));
        assertNull(cfg.getDefaultType2());
        assertEquals(cfg.getDefaultType3(), MockConfig.Type.e2);
        assertEquals(cfg.getDefaultType4(), MockConfig.Type.e2);
        assertEquals(cfg.getDefaultType5(), MockConfig.Type.e2);

        assertFalse(cfg.isEmptyBoolean());
        assertEquals(cfg.getEmptyInt(), 0);
    }

    //@Test
    public void testT() {
        File cfgFile_src = new File("src/test/resources/config/cfg_T.properties");
        MockConfig_T cfg = MockConfig_T.cfg;
        try {
            cfg.load(cfgFile_src, true);
        } catch (Exception ex) {
            ex.printStackTrace();
        }
//        System.out.println(cfg.getSetEmail());
//        System.out.println(cfg.getBindingAddresses());
    }
}
