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

package test.nio;

import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.File;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestURL {

    public TestURL() {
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

    @Test
    public void testURIa() {
        File f = new File("..//..//a.txt");
        System.out.println(f.toPath().normalize());
        System.out.println(NioConfig.cfg.getDocrootDir());
        System.out.println(f.getAbsoluteFile().toPath().normalize());
        String[] uris = {/*"etc/passwd",
            "/etc/passwd%00",*/
                "http://TARGET/scripts/..%255c..%%35cwinnt/system32/cmd.exe?/c+dir+c:\\",
                "../etc/passwd",
                "../../../etc/passwd",
                "../../../../etc/passwd",
                "../../../../boot/grub/grub.conf",
                "../../../../../var/log",
                "../../../../../etc/apache2/httpd.conf",
                "..\\..\\..\\../c/boot.ini",
                "..\\../..\\../boot.ini",
                "../../../../../../etc/shadow&=%3C%3C%3C%3C%3C",
                "..%2F..%2F..%2F..%2F..%2F..%2Fetc%2Fpasswd",
                "%2E%2E%2F%2E%2E%2F%2E%2E%2Fetc%2Fpasswd",
                "..%5c..%5c..%5c..%5c..%5c..%5cc/boot.ini",
                "%5c..%5c..%5c..%5c..%5c..%5cc/boot.ini",
                "http://www.example.com/../../../etc/shadow",
                "http://www.example.com/..%2f..%2f..%2fetc%2fshadow",
                "/%c0%af%c0%af/%c0%af%c0%af/%c0%af%c0%af/etc/passwd",
                "/%c0%ae%c0%ae/%c0%ae%c0%ae/%c0%ae%c0%ae/etc/passwd"
        };
//        for (String uri : uris) {
//            assertFalse(NioHttpUtil.sanitizeUri(uri), uri);
//        }
    }
}
