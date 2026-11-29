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

package test.util;

import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.util.net.GeoIpUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Set;

import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class NetworkTest {

    public NetworkTest() {
    }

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

    /*
    dulawoffice.com
	 getHostName: dulawoffice.com
	 getHostString: dulawoffice.com
	 getCanonicalHostName: bras-base-toroon6615w-grc-11-142-126-72-34.dsl.bell.ca
	 getHostAddress: 142.126.72.34
	 getHostName: dulawoffice.com

    google.com
	 getHostName: google.com
	 getHostString: google.com
	 getCanonicalHostName: yyz12s08-in-f14.1e100.net
	 getHostAddress: 142.251.41.46
	 getHostName: google.com

    127.0.0.1
	 getHostName: acroipm.adobe.com
	 getHostString: acroipm.adobe.com
	 getCanonicalHostName: acroipm.adobe.com
	 getHostAddress: 127.0.0.1
	 getHostName: acroipm.adobe.com

    localhost
	 getHostName: localhost
	 getHostString: localhost
	 getCanonicalHostName: acroipm.adobe.com
	 getHostAddress: 127.0.0.1
	 getHostName: localhost
     */
    @Test
    public void testHostname() throws UnknownHostException {
        GeoIpUtil.showAddress("dulawoffice.com", 80);
        GeoIpUtil.showAddress("google.com", 80);
        GeoIpUtil.showAddress("dulawoffice123.com", 80);
        GeoIpUtil.showAddress("127.0.0.1", 80);
        GeoIpUtil.showAddress("localhost", 80);
        GeoIpUtil.showAddress("192.168.1.3", 80);
        GeoIpUtil.showAddress("10.14.0.2", 80);
    }

    @Test
    public void testCallerAddressFilter() throws UnknownHostException {
        String host = "127.0.0.1";
        int port = 8080;
        InetAddress address = InetAddress.getByName(host);
        InetSocketAddress socketAddress = new InetSocketAddress(address, port);

        Set<String> whiteList = null;
        Set<String> blackList = null;
        String result = GeoIpUtil.callerAddressFilter(host, whiteList, blackList);
        assertNull(result);


        // ip regex filter allow ip start with 127.0.0
        String ipRegex0 = "^(?i)localhost$";// (?i) = case insensitive; ^...$ =  exact match
        String ipRegex1 = "^127\\.0\\.0\\.";
        String ipRegex2 = "^192\\.168\\.";
        String ipRegex3 = "aaa";
        String ipRegex4 = "192\\.168\\.";
        String ipRegex5 = "google";

        boolean match = SecurityUtil.matches("localhost", ipRegex0); // true case insensitive + exact match
        assertTrue(match);
        match = SecurityUtil.matches("LOCALHOST", ipRegex0); // true case insensitive + exact match
        assertTrue(match);

        match = SecurityUtil.matches("localhos", ipRegex0); // false exact match
        assertFalse(match);
        match = SecurityUtil.matches("localhost1", ipRegex0); // false exact match
        assertFalse(match);

        match = SecurityUtil.matches("192.168.1.0", ipRegex2); //
        assertTrue(match);
        match = SecurityUtil.matches("192.169.1.0", ipRegex2); //
        assertFalse(match);


        match = SecurityUtil.matches("google.com/192.168.39.139:80", ipRegex2); //
        assertFalse(match);
        match = SecurityUtil.matches("google.com/192.168.39.139:80", ipRegex4); //
        assertTrue(match);
        match = SecurityUtil.matches("google.com/192.168.39.139:80", ipRegex5); //
        assertTrue(match);

        match = SecurityUtil.matches(" ", ipRegex0);
        assertFalse(match);
        match = SecurityUtil.matches(" ", ipRegex1);
        assertFalse(match);
        match = SecurityUtil.matches(" ", ipRegex2);
        assertFalse(match);
        match = SecurityUtil.matches(" ", ipRegex3);
        assertFalse(match);


        host = "127.0.0.1";
        whiteList = Set.of(ipRegex0, ipRegex1, ipRegex2, ipRegex3);
        blackList = null;
        result = GeoIpUtil.callerAddressFilter(host, whiteList, blackList);
        assertNull(result);

        host = "192.168.0.0.1";
        result = GeoIpUtil.callerAddressFilter(host, whiteList, blackList);
        assertNull(result);

        host = "127.0.0.1";
        whiteList = null;
        blackList = Set.of(ipRegex0, ipRegex1, ipRegex2, ipRegex3);
        result = GeoIpUtil.callerAddressFilter(host, whiteList, blackList);
        assertNotNull(result);

        host = "192.168.0.0.1";
        result = GeoIpUtil.callerAddressFilter(host, whiteList, blackList);
        assertNotNull(result);

        host = "google.com/192.168.39.139:80";
        whiteList = Set.of(ipRegex0, ipRegex1, ipRegex2, ipRegex3, ipRegex5, ipRegex4);
        result = GeoIpUtil.callerAddressFilter(host, whiteList, null);
        assertNull(result);
        result = GeoIpUtil.callerAddressFilter(host, null, whiteList);
        assertNotNull(result);

    }

    @Test(expectedExceptions = IllegalArgumentException.class)
    public void testWrongRegex() {
        try {
            SecurityUtil.matches("abc(def", "abc(def");
            assertFalse(true);
        } catch (IllegalArgumentException ex) {
            ex.printStackTrace();
            assertNotNull(ex);
            throw ex; // rethrow to fail the test
        }
    }

    @Test
    public void testWhitelist() {
        final String badRequest1 = "POST/myservice";
        final String badRequest2 = "Extra POST/myservice/";
        String regex = "^POST/myservice/.*";
        List<String> targetPassedList = List.of("POST/myservice/anything", "POST/myservice/", "POST/myservice/anything/");
        List<String> targetFailedList = List.of(badRequest1, badRequest2, "POST/myservice1/", "GET/myservice/anything", "/myservice/anything");
        doTestWhitelist(regex, targetPassedList, targetFailedList);

        regex = "POST/myservice/";
        targetPassedList = List.of(badRequest2, "POST/myservice/anything", "POST/myservice/");
        targetFailedList = List.of(badRequest1, "POST/myservice1/", "GET/myservice/anything", "/myservice/anything");
        doTestWhitelist(regex, targetPassedList, targetFailedList);

        regex = "^DELETE/service2/action1/";
        targetPassedList = List.of("DELETE/service2/action1/");
        targetFailedList = List.of(badRequest1, badRequest2, "DELETE/service2/action2/", "POST/myservice1/", "GET/myservice/anything", "/myservice/anything");
        doTestWhitelist(regex, targetPassedList, targetFailedList);
    }

    protected void doTestWhitelist(String regex, List<String> targetPassedList, List<String> targetFailedList) {
        for (String targetPassed : targetPassedList) {
            boolean matches = SecurityUtil.matches(targetPassed, regex);
            assertTrue(matches, "regex=" + regex + ", target expect Passed but failed: " + targetPassed);
        }

        for (String targetFailed : targetFailedList) {
            boolean matches = SecurityUtil.matches(targetFailed, regex);
            assertFalse(matches, "regex=" + regex + ", target expect Failed but passed: " + targetFailed);
        }
    }
}
