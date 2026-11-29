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

package test.measure_donnot_guess;

//import static org.testng.Assert.*;

import io.netty.handler.codec.http.QueryStringDecoder;
import org.summerboot.jexpress.api.common.SessionContext;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestNgParseUrl {

    public TestNgParseUrl() {
    }

    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}
    @BeforeClass
    public static void setUpClass() throws Exception {
        System.out.println("\n\n=====================================");
    }

    @AfterClass
    public static void tearDownClass() throws Exception {
        System.out.println("=====================================\n\n");
    }

    @BeforeMethod
    public void setUpMethod() throws Exception {
    }

    @AfterMethod
    public void tearDownMethod() throws Exception {
    }

    //@Test//Measure, don't guess
    public void url() {
        String uri = "/api/v1/hello/100";
        int index = uri.lastIndexOf("/");
        String value = uri.substring(++index);
        System.out.println(value);

        long start = System.currentTimeMillis();
        int repeat = 1000000;
        for (int i = 0; i < repeat; i++) {
            int k = uri.lastIndexOf("/");
            String v = uri.substring(++k);
        }
        long cost = System.currentTimeMillis() - start;
        System.out.println(cost + "ms lastIndexOf->substring");

        start = System.currentTimeMillis();
        for (int i = 0; i < repeat; i++) {
            String v = uri.substring(14);
        }
        cost = System.currentTimeMillis() - start;
        System.out.println(cost + "ms substring");

        start = System.currentTimeMillis();
        for (int i = 0; i < repeat; i++) {
            uri.startsWith("/api/v1/hello/");
        }
        cost = System.currentTimeMillis() - start;
        System.out.println(cost + "ms startsWith");
    }

    @Test
    public void testProtectedUri() {
        Set<String> ProtectedURLs = new HashSet();
        ProtectedURLs.add("/api/v1/osc/");
        ProtectedURLs.add("/api/v1/admin/");
        ProtectedURLs.add("/api/v1/user");
        ProtectedURLs.add("/api/v1/sbs");

        String httpRequestUri = "/api/v12/sbs/adduser";

        for (int k = 0; k < 3; k++) {
            long max = 10000, start = 0, cost = 0;

            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                boolean found = false;
                for (String s : ProtectedURLs) {
                    if (httpRequestUri.startsWith(s)) {
                        found = true;
                        break;
                    }
                }
                //System.out.println("protectedUri.for=" + found);
            }
            cost = System.currentTimeMillis() - start;
            System.out.println(cost + "ms protectedUri.for");

            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                boolean found = false;
                for (Iterator<String> it = ProtectedURLs.iterator(); it.hasNext(); ) {
                    if (httpRequestUri.startsWith(it.next())) {
                        found = true;
                        break;
                    }
                }
                //System.out.println("protectedUri.Iterator=" + found);
            }
            cost = System.currentTimeMillis() - start;
            System.out.println(cost + "ms protectedUri.Iterator");

            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                String protectedUri = ProtectedURLs.stream()
                        .filter(s -> httpRequestUri.startsWith(s))
                        .findAny()
                        .orElse(null);
                //System.out.println("protectedUri.stream=" + protectedUri);
            }
            cost = System.currentTimeMillis() - start;
            System.out.println(cost + "ms protectedUri.stream");

            start = System.currentTimeMillis();
            for (int i = 0; i < max; i++) {
                boolean protectedUri = ProtectedURLs.stream()
                        .anyMatch(s -> httpRequestUri.startsWith(s));
                //System.out.println("protectedUri.anyMatch=" + protectedUri);
            }
            cost = System.currentTimeMillis() - start;
            System.out.println(cost + "ms protectedUri.anyMatch");

        }
    }

    @Test
    public void creatingObjects() {
        int repeat = 1000000;
        long start = System.currentTimeMillis();
        for (int i = 0; i < repeat; i++) {
            SessionContext.build(0).response("");
        }
        long cost = System.currentTimeMillis() - start;
        System.out.println(cost + "ms Response.build");

    }

    @Test
    public void exceptions() {
        long start = System.currentTimeMillis();
        int repeat = 1000000;
        for (int i = 0; i < repeat; i++) {
            String json = "abc";
        }
        long cost = System.currentTimeMillis() - start;
        System.out.println(cost + "ms without try");

        repeat = 1000000;
        for (int i = 0; i < repeat; i++) {
            Object json = new Object();
        }
        cost = System.currentTimeMillis() - start;
        System.out.println(cost + "ms without try - new Object");

        repeat = 1000000;
        for (int i = 0; i < repeat; i++) {
            String json;
            try {
                json = "abc";
            } finally {

            }
        }
        cost = System.currentTimeMillis() - start;
        System.out.println(cost + "ms with try");

        repeat = 1000000;
        for (int i = 0; i < repeat; i++) {
            String json;
            try {
                json = "abc";
            } catch (RuntimeException ex) {

            } finally {

            }
        }
        cost = System.currentTimeMillis() - start;
        System.out.println(cost + "ms with try catch");

        repeat = 1000000;
        for (int i = 0; i < repeat; i++) {
            String json;
            try {
                json = "abc";
                throw new Exception();
            } catch (Exception ex) {
                json = "error";
            } finally {

            }
        }
        cost = System.currentTimeMillis() - start;
        System.out.println(cost + "ms with try throw catch");
    }

    @Test
    public void testParams() {
        String httpRequestUri = "https://localhost/services/v1/test?aa=first&aa=next&bb=22";
        QueryStringDecoder queryStringDecoder = new QueryStringDecoder(httpRequestUri, StandardCharsets.UTF_8);
        Map<String, List<String>> queryParams = queryStringDecoder.parameters();
        List<String> values = queryParams.get("aa");
        assertEquals(2, values.size());
        assertEquals("first", values.get(0));
        assertEquals("next", values.get(1));

        values = queryParams.get("bb");
        assertEquals(1, values.size());
        assertEquals("22", values.get(0));

        values = queryParams.get("cc");
        assertNull(values);
        //assertEquals(0, values.size());

    }
}
