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

import io.netty.handler.codec.http.HttpHeaders;
import org.apache.logging.log4j.Level;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.boot.BootConstants;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestSessionContext {

    public TestSessionContext() {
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
    public void testHeaders() {
        SessionContext r = SessionContext.build(0).response("txt");
        assertNull(r.responseHeaders());
        String k = "k1";
        Integer v = 1;
//        r.addHeader(k, null);
//        r.addHeader(null, v);
//        r.addHeader("", v);
//        r.addHeader("  ", v);
//        r.addHeader(null, null);
//        r.setHeader(k, null);
//        r.setHeader(null, v);
//        r.setHeader("", v);
//        r.setHeader("  ", v);
//        r.setHeader(null, null);
//        
//        
//        r.addHeader(k, v);
//        assertEquals(1, r.responseHeader().size());
//        r.addHeader(k, v);
//        assertEquals(2, r.responseHeader().size());
//        r.responseHeader().entries().forEach(e -> System.out.println(e.getKey() + "=" + e.getValue()));
//        r.setHeader(k, v);
//        r.responseHeader().entries().forEach(e -> System.out.println(e.getKey() + "=" + e.getValue()));
//        assertEquals(1, r.responseHeader().size());
//        r.responseHeader(null);
//        assertNull(r.responseHeader());
//        
//        r.addHeader(k, 2);
//        assertEquals(1, r.responseHeader().size());
//        r.addHeader(k, 3);
//        assertEquals(2, r.responseHeader().size());
//        r.responseHeader().entries().forEach(e -> System.out.println(e.getKey() + "=" + e.getValue()));
//        r.setHeader(k, 4);
//        r.responseHeader().entries().forEach(e -> System.out.println(e.getKey() + "=" + e.getValue()));
//        assertEquals(1, r.responseHeader().size());

        System.out.println("test 1------------");
        r.responseHeader(k, v);
        r.responseHeader(k, v);
        assertEquals(1, r.responseHeaders().size());
        assertEquals(String.valueOf(v), r.responseHeaders().get(k));
        r.responseHeader(k, 2);
        Map<String, Iterable<?>> map = null;
        r.responseHeaders(map);
        assertEquals(1, r.responseHeaders().size());
        assertEquals(String.valueOf(2), r.responseHeaders().get(k));
        HttpHeaders headers = null;
        r.responseHeaders(headers);
        assertNotNull(r.responseHeaders());
        r.responseHeader(k, v);
        r.responseHeader("bb", v);
        r.responseHeader("aa", v);
        System.out.println("h=" + r.responseHeaders());
        assertEquals(r.responseHeaders().size(), 3);
        r.responseHeaders(headers);

        System.out.println("test 2------------");
        String[] vs1 = {"1", "2", "3"};
        r.responseHeader(k, Arrays.asList(vs1));
        String[] vs2 = {"4", "4", "6"};
        r.responseHeader(k, Arrays.asList(vs2));
        r.responseHeaders().entries().forEach(e -> System.out.println(e.getKey() + "=" + e.getValue()));
        assertEquals(r.responseHeaders().size(), 2 + 3);
        System.out.println("r.info=" + r.toString());
        r.responseHeaders(headers);
        assertNotNull(r.responseHeaders());

        System.out.println("test 3------------");
        map = new HashMap();
        String[] vs3 = {"1", "2", "3"};
        map.put(k, Arrays.asList(vs3));
        String[] vs4 = {"4", "4", "6"};
        map.put(k, Arrays.asList(vs4));
        assertEquals(1, map.size());
        r.responseHeaders(map);
        r.responseHeaders(map);
        r.responseHeaders(map);
        r.responseHeaders().entries().forEach(e -> System.out.println(e.getKey() + "=" + e.getValue()));
        assertEquals(2 + 3, r.responseHeaders().size());

        // test set responseHeader
        SessionContext r2 = SessionContext.build(0);
        assertNull(r2.responseHeaders());
        r2.responseHeaders(r.responseHeaders());
        assertNotNull(r2.responseHeaders());
        assertEquals(r.responseHeaders().size(), r2.responseHeaders().size());
        int h1 = r.responseHeaders().hashCode();
        int h2 = r2.responseHeaders().hashCode();
        assertEquals(h1, h2);
        r.responseHeaders().entries().forEach(e -> System.out.println("r." + e.getKey() + "=" + e.getValue()));
        r2.responseHeaders().entries().forEach(e -> System.out.println("r2." + e.getKey() + "=" + e.getValue()));
        // make sure r.responseHeader and r2.responseHeader are not same object
        r.responseHeaders().remove(k);
        assertNotEquals(r.responseHeaders().size(), r2.responseHeaders().size());
        assertNotEquals(r.responseHeaders().hashCode(), r2.responseHeaders().hashCode());
        r.responseHeaders().entries().forEach(e -> System.out.println("r." + e.getKey() + "=" + e.getValue()));
        r2.responseHeaders().entries().forEach(e -> System.out.println("r2." + e.getKey() + "=" + e.getValue()));
    }

//    public static String pdf() {
//        JsonObject jsonObj = new Gson().fromJson("{\"weight\":88}", JsonObject.class);
//        try {
//            String mime = NioHttpUtil.encodeMimeBase64(new File("c:\\temp\\a.pdf"));
//            jsonObj.addProperty("resultCode", 0);
//            jsonObj.addProperty("encodedFile", mime);
//        } catch (IOException ex) {
//            jsonObj.addProperty("resultCode", 2);
//            jsonObj.addProperty("statusMessage", ex.toString());
//        }
//        return jsonObj.toString();
//    }

    private static final String BR = BootConstants.BR;

    @Test
    public void testMemoLogLevel() {
        SessionContext ctx = SessionContext.build(1);
        ctx.memo("key1", "value1");
        ctx.memo("key1", "value2", Level.DEBUG);
        ctx.memo("value3", Level.ERROR);
        StringBuilder sb = new StringBuilder();
        ctx.reportMemo(sb);
        System.out.println(sb);
        assertEquals(sb.toString().trim(), "Memo: " + BR +
                "\t\tkey1: value1" + BR +
                "\t\tkey1: value2" + BR +
                "\t\tvalue3");


        sb = new StringBuilder();
        ctx.reportMemo(sb, Level.DEBUG);
        System.out.println(sb);
        assertEquals(sb.toString().trim(), "Memo: " + BR +
                "\t\tkey1: value1" + BR +
                "\t\tkey1: value2" + BR +
                "\t\tvalue3");


        sb = new StringBuilder();
        ctx.reportMemo(sb, Level.INFO);
        System.out.println(sb);
        assertEquals(sb.toString().trim(), "Memo: " + BR +
                "\t\tkey1: value1" + BR +
                // debug will not show "\t\tkey1: value2" + BR +
                "\t\tvalue3");

    }
}
