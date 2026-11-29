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

package test.jax_rs;

import io.netty.handler.codec.http.HttpMethod;
import jakarta.annotation.security.RolesAllowed;
import jakarta.ws.rs.MatrixParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import org.summerboot.jexpress.api.common.ServiceRequest;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.webserver.jaxrs.JaxRsRequestProcessor;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class RequestProcessorTest {

    public RequestProcessorTest() {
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

    String path = "/services/appname/v1/validate";
    Pattern regexPattern = Pattern.compile(path);
    boolean usingPattern = true;

    @Test
    public void comparePerofrmance() throws NoSuchMethodException {
        int repeat = 1000000;
        long start, end;
        assertTrue(matches1("/services/appname/v1/validate"));
        assertTrue(matches2("/services/appname/v1/validate"));
        Method m = getClass().getMethod("mockMethod", String.class, String.class, String.class, int.class);
        Set<Annotation> as = Set.of(m.getAnnotations());
        Set<Class> s = new HashSet<>();
        for (Annotation a : as) {
            s.add(a.getClass());
        }
        Set<Class> fs = Set.copyOf(s);


        boolean hasRoel = false;
        for (int k = 0; k < 10; k++) {
            System.out.println("----------------------");
            //Pattern
            start = System.nanoTime();
            for (int i = 0; i < repeat; i++) {
                matches2("/services/appname/v1/validate");
            }
            end = System.nanoTime();
            System.out.println("cost.Pattern=" + (end - start));
            //equals
            start = System.nanoTime();
            for (int i = 0; i < repeat; i++) {
                matches0("/services/appname/v1/validate");
            }
            end = System.nanoTime();
            System.out.println("cost.equals=" + (end - start));
            //equalsIgnoreCase
            start = System.nanoTime();
            for (int i = 0; i < repeat; i++) {
                matches1("/services/appname/v1/validate");
            }
            end = System.nanoTime();
            System.out.println("cost.equalsIgnoreCase=" + (end - start));
            //boolean
            start = System.nanoTime();
            if (usingPattern) {
            }
            end = System.nanoTime();
            System.out.println("cost.boolean=" + (end - start));
            //check null
            start = System.nanoTime();
            if (regexPattern == null) {
            }
            end = System.nanoTime();
            System.out.println("cost.regexPattern=" + (end - start));

            //check method.reflection
            start = System.nanoTime();
            hasRoel = m.getAnnotation(RolesAllowed.class) != null;
            end = System.nanoTime();
            System.out.println("method.reflection=" + (end - start));
            //check set.contains
            start = System.nanoTime();
            hasRoel = fs.contains(RolesAllowed.class);
            end = System.nanoTime();
            System.out.println("set.contains=" + (end - start));
        }
    }

    private boolean matches0(String path) {
        return this.path.equals(path);
    }

    private boolean matches1(String path) {
        return this.path.equalsIgnoreCase(path);
    }

    private boolean matches2(String path) {
        return regexPattern.matcher(path).matches();
    }

    @Test
    public void testMatrixParamUrl() {
        String regex = "\\/services\\/appname\\/v1(;.+=.*)*\\/aaa(\\/.*)?\\/bbb(\\/.*(;.+=.*)*)?";
        regex = "/services/appname/v1(;.+=.*)*/aaa(/.*)?/bbb(/.*(;.+=.*)*)?";
        System.out.println("regex=" + regex);
        /*
        regex = \/services\/appname\/v1(;.+=.*)*\/aaa\/.*\/bbb(\/.*(;.+=.*)*)?
         */
        Pattern p = Pattern.compile(regex);
        String path;
        path = "/services/appname/v1;a=1;b=2/aaa/bbb";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1;a=1;b=2/aaa/{pa1}/bbb";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1;a=1;b=2/aaa/{pa1}/bbb/";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1;a==1;b=2/aaa/{pa1}/bbb/{pa2}";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1;a=1;b=德国/aaa/{pa1}/bbb/{pa2}";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1;a=1;b=2/aaa2/{pa1}/bbb/{pa2}";
        assertFalse(p.matcher(path).matches());
        path = "/services/appname/v1;a==1;b=2/aaa/{pa1}/xxx/xbbb/{pa2}";
        assertFalse(p.matcher(path).matches());
        path = "/services/appname/v1; a  =  123  ;b=;c=345/aaa/{pa1}/bbb/2020;color=red";
        assertTrue(p.matcher(path).matches());
        //String a=value.
        String MATRIX_REGEX_POSTFIX = "\\s*=\\s*(.*?)[;|/]";
        String MATRIX_REGEX_POSTFIX_END = "=(.*?)$";
        //"=(.*?)[;|\\/]";
        //.*?$
        Pattern fp = Pattern.compile("a" + MATRIX_REGEX_POSTFIX);
        Matcher fm = fp.matcher(path);
        String v = null;
        if (fm.find()) {
            v = fm.group(1);
            System.out.println("a=" + v);
        }
        assertEquals(v.trim(), "123");
        fp = Pattern.compile(";b" + MATRIX_REGEX_POSTFIX);
        fm = fp.matcher(path);
        if (fm.find()) {
            v = fm.group(1);
            System.out.println("b=" + v);
        }
        assertEquals(v, "");
        fp = Pattern.compile(";c" + MATRIX_REGEX_POSTFIX);
        fm = fp.matcher(path);
        if (fm.find()) {
            v = fm.group(1);
            System.out.println("c=" + v);
        }
        assertEquals(v, "345");
        //end1
        fp = Pattern.compile(";color" + MATRIX_REGEX_POSTFIX);
        fm = fp.matcher(path);
        assertFalse(fm.find());
        //end2
        fp = Pattern.compile(";color" + MATRIX_REGEX_POSTFIX_END);
        fm = fp.matcher(path);
        if (fm.find()) {
            v = fm.group(1);
            System.out.println("color=" + v);
        }
        assertEquals(v, "red");

        path = "/services/appname/v1;/aaa/{pa1}/bbb/{pa2}";
        assertFalse(p.matcher(path).matches());
        path = "/services/appname/v1;a=/aaa/{pa1}/bbb/{pa2}";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1;a=;/aaa/{pa1}/bbb/{pa2}";
        assertTrue(p.matcher(path).matches());

        //  /services/v1/xml/{sset}/{year}/{foo2}
        regex = "\\/services(;.+=.*)*\\/appname(;.+=.*)*\\/v1(;.+=.*)*\\/xml(;.+=.*)*(\\/.*)?(\\/.*)?(\\/.*)?";
        p = Pattern.compile(regex);
        path = "/services;key1=v1/appname;key2=v2/v1;a=;/xml";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1/xml";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1/xml/2021/2,1,3/2021/bb";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1/xml/2021/2,1,3/2021/bb/";
        assertTrue(p.matcher(path).matches());
        path = "/services/appname/v1/xml/2021/2,1,3/2021/bb/v/b";
        assertTrue(p.matcher(path).matches());
    }

    @Test
    public void testParseRequest() throws NoSuchMethodException {
        final String path1 = "/services/appname/v1/aaa/{pa1}/bbb/{pa2}";
        final String path2 = "/services/appname/v1/aaa/{pa1: [0-9]*}/bbb/{pa2:[a-zA-Z][a-zA-Z_0-9]}";
        testParseRequestEx(path1, false);
        testParseRequestEx(path2, true);
    }

    @PUT
    @Path("da")
    @RolesAllowed({"role1", "role2"})
    public void mockMethod(@MatrixParam("m1") String semicolonEnding, @MatrixParam("m2") String noSemicolonEnding, @MatrixParam("m3") String atTheEndOfURL
            , @MatrixParam("m4") int m4value) {

    }

    private void testParseRequestEx(String path, boolean isRegexMatch) throws NoSuchMethodException {
        //final String path = "/services/appname/v1/aaa/{pa1}/bbb/{pa2}";
        Method m = getClass().getMethod("mockMethod", String.class, String.class, String.class, int.class);
        final Set<String> declareRoles = new HashSet();
        final JaxRsRequestProcessor processor = new JaxRsRequestProcessor(this, m, HttpMethod.POST, path, declareRoles);
        ServiceRequest sr;

        int hit = 1;
        SessionContext context = SessionContext.build(hit++);
        // 1. match cases
        String r = "/services/appname/v1/aaa/111;m4=88;m5=99;m1=123 ; m2=456 /bbb/a2;    m3=789  ";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertEquals(sr.getPathParam("pa2"), "a2");
        assertEquals(sr.getMatrixParam("m1"), "123");
        assertEquals(sr.getMatrixParam("m2"), "456");
        assertEquals(sr.getMatrixParam("m3"), "789");
        assertEquals(sr.getMatrixParam("m4"), "88");
        assertNull(sr.getMatrixParam("m5"));// public void mockMethod(no m5 param)
        assertNull(sr.getPathParam("bbb"));

        r = "/services/appname/v1/aaa/111/bbb";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertNull(sr.getPathParam("pa2"));
        assertNull(sr.getPathParam("bbb"));

        if (isRegexMatch) {
            r = "/services/appname/v1/aaa/111/bbb/a23";
            sr = processor.buildServiceRequest(null, null, r, null, null, context);
            assertTrue(processor.matches(r));
            assertEquals(sr.getPathParam("pa1"), "111");
            assertNull(sr.getPathParam("pa2"));
            assertNull(sr.getPathParam("bbb"));
            assertEquals(context.error().getErrors().get(0).getErrorDesc(), "Value (a23) does not match parameter (pa2)'s pattern ([a-zA-Z][a-zA-Z_0-9]) in declared URL: /services/appname/v1/aaa/{pa1: [0-9]*}/bbb/{pa2:[a-zA-Z][a-zA-Z_0-9]}");
            assertEquals(context.error().getErrors().size(), 1);

            r = "/services/appname/v1/aaa/w111/bbb/a2";
            sr = processor.buildServiceRequest(null, null, r, null, null, context);
            assertTrue(processor.matches(r));
            assertNull(sr.getPathParam("pa1"));//w111 not match {pa1: [0-9]
            assertEquals(sr.getPathParam("pa2"), "a2");
            assertNull(sr.getPathParam("bbb"));
        }

        r = "/services/appname/v1/aaa/111/bbb/a2/";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertEquals(sr.getPathParam("pa2"), "a2");
        assertNull(sr.getPathParam("bbb"));

        r = "/services/appname/v1/aaa/111/bbb/a2/  ";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertEquals(sr.getPathParam("pa2"), "a2");
        assertNull(sr.getPathParam("bbb"));

        r = "/services/appname/v1/aaa/ 111 /bbb/ a2 ";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertEquals(sr.getPathParam("pa2"), "a2");
        assertNull(sr.getPathParam("bbb"));

        r = "/services/appname/v1/aaa/bbb/";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertFalse(processor.matches(r));

        context = SessionContext.build(hit++);
        r = "/services/appname/v1/aaa//bbb";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), isRegexMatch ? null : "bbb");
        assertNull(sr.getPathParam("pa2"));
        assertNull(sr.getPathParam("bbb"));

        context = SessionContext.build(hit++);
        r = "/services/appname/v1/aaa//bbb/";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), isRegexMatch ? null : "bbb");
        assertNull(sr.getPathParam("pa2"));
        assertNull(sr.getPathParam("bbb"));

        context = SessionContext.build(hit++);
        r = "/services/appname/v1/aaa/ /bbb/  ";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), isRegexMatch ? null : "bbb");
        assertNull(sr.getPathParam("pa2"));
        assertNull(sr.getPathParam("bbb"));

        r = "/services/appname/v1/aaa/111/bbb/a2/ccc";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertEquals(sr.getPathParam("pa2"), "a2");
        assertNull(sr.getPathParam("bbb"));

        r = "/services/appname/v1/aaa/111/bbb/";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertNull(sr.getPathParam("pa2"));
        assertNull(sr.getPathParam("bbb"));

        // 2. not match cases
        r = "/services/appname/v1/aaa/111/bbb";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertTrue(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertNull(sr.getPathParam("pa2"));

        r = "/services/appname/v1/aaa/111/bbc/a2";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertFalse(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertEquals(sr.getPathParam("pa2"), "a2");// because get by name's location index

        r = "/services/appname/v2/aaa/111/bbc/a2";
        sr = processor.buildServiceRequest(null, null, r, null, null, context);
        assertFalse(processor.matches(r));
        assertEquals(sr.getPathParam("pa1"), "111");
        assertEquals(sr.getPathParam("pa2"), "a2");// because get by name's location index
    }
}
