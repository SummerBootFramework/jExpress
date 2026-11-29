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

import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.integration.ldap.LdapAgent;
import org.summerboot.jexpress.security.auth.config.AuthConfig;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;

import javax.naming.directory.Attributes;
import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestLDAP {

    public TestLDAP() {
    }

    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}
    @BeforeClass
    public static void setUpClass() throws Exception {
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

    //@Test
    public void testConfig() throws Exception {
        AuthConfig authCfg = AuthConfig.cfg;
        authCfg.load(new File(BootConstants.FILE_CFG_AUTH), true);
        System.out.println("cfg=" + authCfg.info());

        String uid = "johndoe@xxx.com";
        try (LdapAgent ldap = new LdapAgent(authCfg.getLdapConfig(), authCfg.getLdapBaseDN(), authCfg.isTypeAD(), null)) {
            String[] dns = ldap.queryPersonDN("mail", uid);
            System.out.println(Arrays.toString(dns));
            String dn = dns[0];
            ldap.authenticate(dn, "mypwd");
            System.out.println("dn=" + dn);
            Set<String> groups = new HashSet();
            List<Attributes> ga = ldap.getUserRoleGroups(dn);
            System.out.println("ga=" + ga.size());
            for (Attributes a : ga) {
                groups.add(ldap.getAttr(a, "cn"));
            }
            System.out.println(groups);
            //groups.contains(ga);

            System.out.println("groups=" + groups);
            //ldap.auth(dn, pwd);

//            dn = ldap.getDN("tzhang");
//            System.out.println("dn=" + dn);
//            try {
//                ldap.auth(dn, pwd + "a");
//                assertTrue(false);
//            } catch (AuthenticationException ex) {
//                assertTrue(true);
//            }
        }
    }

    /*@Test
    public void testEscape() {
        assertEquals("Helloé", LDAPEncoder.escapeDN("Helloé"));// "No special characters to escape"
        assertEquals("\\# Helloé", LDAPEncoder.escapeDN("# Helloé"));//"leading #", 
        assertEquals("\\ Helloé", LDAPEncoder.escapeDN(" Helloé"));//"leading space", 
        assertEquals("Helloé\\ ", LDAPEncoder.escapeDN("Helloé "));//"trailing space",
        assertEquals("\\  \\ ", LDAPEncoder.escapeDN("   "));//"only 3 spaces", 
        //assertEquals("\\ Hello\\\\ \\+ \\, \\\"World\\\" \\;\\ ", LDAPEncoder.escapeDN(" Hello\\ + , \"World\" ; "));//"Christmas Tree DN", 

        assertEquals("Hi This is a test #çà", LDAPEncoder.escapeLDAPSearchFilter("Hi This is a test #çà"));//"No special characters to escape", 
        assertEquals("Hi \\28This\\29 = is \\2a a \\5c test # ç à ô", LDAPEncoder.escapeLDAPSearchFilter("Hi (This) = is * a \\ test # ç à ô"));//"LDAP Christams Tree", 
    }*/
}
