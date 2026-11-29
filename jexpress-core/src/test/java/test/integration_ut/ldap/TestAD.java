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

package test.integration_ut.ldap;

import org.summerboot.jexpress.api.auth.User;
import org.summerboot.jexpress.integration.ldap.LdapAgent;
import org.summerboot.jexpress.security.auth.config.AuthConfig;

import javax.naming.AuthenticationException;
import javax.naming.NamingException;
import javax.naming.directory.Attributes;
import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestAD {

    public TestAD() {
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

    public static void main(String[] args) throws Exception {

        File cfgFile = new File("src/test/resources/config/cfg_auth_AD.properties").getAbsoluteFile();
        AuthConfig authCfg = AuthConfig.cfg;
        authCfg.load(cfgFile, true);
        System.out.println("cfg=" + authCfg.info());
        String uid = "tzhang";
        String bindPwd = "cz2019DB";
        User user = authUser(authCfg, uid, bindPwd);
        System.out.println("tzhang.AD=" + user);

//        System.setProperty("javax.net.ssl.keyStore", "src/test/resources/config/ldap.keystore");
//        System.setProperty("javax.net.ssl.keyStorePassword", "admin123");        
//        System.setProperty("javax.net.ssl.trustStore", "src/test/resources/config/ldap.truststore");
//        System.setProperty("javax.net.ssl.trustStorePassword", BootConstant.DEFAULT_ADMIN_MM);
        cfgFile = new File("src/test/resources/config/cfg_auth_AD_ssl.properties").getAbsoluteFile();
        authCfg.load(cfgFile, true);
        System.out.println("cfg=" + authCfg.info());
        user = authUser(authCfg, uid, bindPwd);
        System.out.println("tzhang.AD_SSL=" + user);

        cfgFile = new File("src/test/resources/config/cfg_auth_LDAP.properties").getAbsoluteFile();
        authCfg.load(cfgFile, true);
        System.out.println("cfg=" + authCfg.info());
        uid = "tzhang";
        bindPwd = "cz2019DB";
        user = authUser(authCfg, uid, bindPwd);
        System.out.println("tzhang.LDAP=" + user);

        cfgFile = new File("src/test/resources/config/cfg_auth_LDAP_ssl.properties").getAbsoluteFile();
        authCfg.load(cfgFile, true);
        System.out.println("cfg=" + authCfg.info());
        uid = "MRISAdmin";
        bindPwd = "Redhat";
        user = authUser(authCfg, uid, bindPwd);
        System.out.println("MRISAdmin.LDAP.ssl=" + user);
    }

    private static User authUser(AuthConfig cfg, String uid, String password) throws NamingException, IOException {
        User user = null;
        try (LdapAgent ldap = new LdapAgent(cfg.getLdapConfig(), cfg.getLdapBaseDN(), cfg.isTypeAD(), null)) {
            String dn = ldap.getDN(uid);
            if (dn == null) {
                return null;
            }
            List<Attributes> ga = ldap.getUserRoleGroups(dn);
            ldap.authenticate(dn, password);
            user = new User(null, uid);
            for (Attributes a : ga) {
                user.addGroup(ldap.getAttr(a, "cn"));
            }
        } catch (AuthenticationException ex) {
            //ex.printStackTrace();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
        return user;
    }
}
