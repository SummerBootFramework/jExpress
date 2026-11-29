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

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.apache.commons.lang3.StringEscapeUtils;
import org.summerboot.jexpress.api.auth.LoginVo;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.util.format.FormatterUtil;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.summerboot.jexpress.util.reflect.ReflectionUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class FormatterUtilNGTest {

    public FormatterUtilNGTest() {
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
    public void parseURLTest() {
        //String from = null;//DateTimeFormatter.ISO_ZONED_DATE_TIME.format(LocalDateTime.of(2021, 3, 11, 15, 33, 45));
        //System.out.println(from);
//        String from = "2021-03-11T15:33:45.000-0500";
//        from = "2021-03-11T15:33:45.000-0000";
//        String to = transformUTCDateTimeToLocalDateTime(from);
//        System.out.println(to);tr
        int i = 0;

        System.out.println("--1------------");
        String p = "services/ test /v1;a=1;b=2/aaa/{pa1}///bbb";
        String[] ps = FormatterUtil.parseURL(p);
        for (String s : ps) {
            System.out.println("p1=" + s);
        }
        i = 0;
        assertEquals(ps.length, 6);
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "services");
        assertEquals(ps[i++], "test");
        assertEquals(ps[i++], "v1;a=1;b=2");
        assertEquals(ps[i++], "aaa");
        assertEquals(ps[i++], "{pa1}");
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "bbb");

        System.out.println("--2------------");
        p = "/" + p + "/";
        ps = FormatterUtil.parseURL(p);
        for (String s : ps) {
            System.out.println("p1=" + s);
        }
        i = 0;
        assertEquals(ps.length, 6);
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "services");
        assertEquals(ps[i++], "test");
        assertEquals(ps[i++], "v1;a=1;b=2");
        assertEquals(ps[i++], "aaa");
        assertEquals(ps[i++], "{pa1}");
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "bbb");

        System.out.println("--3------------");
        p = "//" + p + "//";
        ps = FormatterUtil.parseURL(p);
        for (String s : ps) {
            System.out.println("p1=" + s);
        }
        i = 0;
        assertEquals(ps.length, 6);
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "services");
        assertEquals(ps[i++], "test");
        assertEquals(ps[i++], "v1;a=1;b=2");
        assertEquals(ps[i++], "aaa");
        assertEquals(ps[i++], "{pa1}");
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "bbb");

        System.out.println("--4------------");
        p = "///" + p + "///";
        ps = FormatterUtil.parseURL(p);
        for (String s : ps) {
            System.out.println("p1=" + s);
        }
        i = 0;
        assertEquals(ps.length, 6);
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "services");
        assertEquals(ps[i++], "test");
        assertEquals(ps[i++], "v1;a=1;b=2");
        assertEquals(ps[i++], "aaa");
        assertEquals(ps[i++], "{pa1}");
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "bbb");

        System.out.println("--5------------");
        p = "services/ test /v1;a=1;b=2/aaa/{pa1}///bbb";
        ps = FormatterUtil.parseURL(p);
        for (String s : ps) {
            System.out.println("p2=" + s);
        }
        assertEquals(ps.length, 6);
        i = 0;
        assertEquals(ps[i++], "services");
        assertEquals(ps[i++], "test");
        assertEquals(ps[i++], "v1;a=1;b=2");
        assertEquals(ps[i++], "aaa");
        assertEquals(ps[i++], "{pa1}");
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "bbb");

        System.out.println("--------------");
        p = "services/ test /v1;a=1;b=2/aaa/{pa1}///bbb/";
        ps = FormatterUtil.parseURL(p);
        for (String s : ps) {
            System.out.println("p3=" + s);
        }
        assertEquals(ps.length, 6);
        i = 0;
        assertEquals(ps[i++], "services");
        assertEquals(ps[i++], "test");
        assertEquals(ps[i++], "v1;a=1;b=2");
        assertEquals(ps[i++], "aaa");
        assertEquals(ps[i++], "{pa1}");
        //assertEquals(ps[i++], "");
        assertEquals(ps[i++], "bbb");
    }

    @Test
    public void toStringByteBufferTest() {
        List<Long> list = new ArrayList();
        list.add(346L);
        ByteBuffer b = ByteBuffer.allocate(list.size() * 4).order(ByteOrder.BIG_ENDIAN);
        for (long n : list) {
            n = n & FormatterUtil.INT_MASK;
            b.putInt((int) n);
        }
        String bs = FormatterUtil.toString(b, false, false, 8, "    ");
        System.out.println(bs);
        assertEquals(bs, "0x00    0x00    0x01    0x5A    ");
        ByteBuffer l = ByteBuffer.allocate(list.size() * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (long n : list) {
            n = n & FormatterUtil.INT_MASK;
            l.putInt((int) n);
        }
        String ls = FormatterUtil.toString(l, false, false, 8, "    ");
        System.out.println(ls);
        assertEquals(ls, "0x5A    0x01    0x00    0x00    ");

        bs = "0x00  ;  0x00  ,\n  0x01  \t  0x5A  ,  |";
        //bs = "0G";
        byte[] data = FormatterUtil.parseHex(bs);
        ByteBuffer b2 = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN);
        System.out.println(FormatterUtil.toString(b2));
        assertEquals(b2.getInt(), 346);
        System.out.println(FormatterUtil.toString(b2));
        b2.flip();
        System.out.println(FormatterUtil.toString(b2));

        ls = ls.trim().replaceAll("0x", "").replaceAll("    ", "");
        data = FormatterUtil.parseHex(ls);
        ByteBuffer l2 = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        System.out.println(FormatterUtil.toString(l2));
        assertEquals(l2.getInt(), 346);
        System.out.println(FormatterUtil.toString(l2));
        l2.flip();
        System.out.println(FormatterUtil.toString(l2));

        int size = 128;
        byte[] d1 = new byte[size];
        for (int i = 0; i < size; i++) {
            d1[i] = (byte) i;
        }
        ByteBuffer buffer = ByteBuffer.wrap(d1).order(ByteOrder.LITTLE_ENDIAN);
        String s = FormatterUtil.toString(buffer, true, true, 5);
        System.out.println("s.5=\n" + s);
        s = FormatterUtil.toString(buffer);
        System.out.println("s.10=\n" + s);
        s = FormatterUtil.toString(buffer, false, false, 7, "    ");
        byte[] d2 = FormatterUtil.parseHex(s);
        for (int i = 0; i < size; i++) {
            assertEquals(d1[i], d2[i]);
        }
    }

    @Test
    public void testByteBufferFromString() {
        int size = 128;
        byte[] d1 = new byte[size];
        for (int i = 0; i < size; i++) {
            d1[i] = (byte) i;
        }

        ByteBuffer buffer = ByteBuffer.wrap(d1).order(ByteOrder.LITTLE_ENDIAN);
        String s = FormatterUtil.toString(buffer, true, true, 5);
        System.out.println("s.5a=\n" + s);
        ByteBuffer buffer2 = FormatterUtil.getByteBufferFromString(s, 0, d1.length, d1.length, ByteOrder.LITTLE_ENDIAN);
        String s2 = FormatterUtil.toString(buffer2, true, true, 5);
        System.out.println("s.5b=\n" + s2);
        assertEquals(s2, s);

        s = FormatterUtil.toString(buffer);
        System.out.println("s.10=\n" + s);

        s = FormatterUtil.toString(buffer, false, false, 7, "    ");
        byte[] d2 = FormatterUtil.parseHex(s);
        for (int i = 0; i < size; i++) {
            assertEquals(d1[i], d2[i]);
        }

    }

    @Test
    public void testStringToHexPerformance() {
        int load = 100000;
        byte v = 10;
        long start = System.currentTimeMillis();
        for (int i = 0; i < load; i++) {
            String hex = String.format("0x%02X", v);
        }
        long end = System.currentTimeMillis();
        System.out.println("testStringToHexPerformance.String.format=" + (end - start));


        //String hex = String.format("0x%02X", array[i]); //TODO: replace String.format("0x%02X", i) with better performance api
        start = System.currentTimeMillis();
        for (int i = 0; i < load; i++) {
            char[] hexChars = FormatterUtil.toString(v, true);
        }
        end = System.currentTimeMillis();
        System.out.println("testStringToHexPerformance.bute operation=" + (end - start));
    }

    @Test(expectedExceptions = {IllegalArgumentException.class})
    public void toStringByteBufferTest_wrongLength() {
        String bs = "0F F";
        byte[] data = FormatterUtil.parseHex(bs);
    }

    @Test(expectedExceptions = {IllegalArgumentException.class})
    public void toStringByteBufferTest_InvalidHex() {
        String bs = "0G";
        byte[] data = FormatterUtil.parseHex(bs);
    }

    @Test
    public void base64Test() {
        String s = "testresult";
        byte[] sb = s.getBytes();

        String s1m = FormatterUtil.base64MimeEncode(sb);
        String s1b = FormatterUtil.base64Encode(sb);
        //String s2j = jcifs.util.Base64.encode(sb);
        assertEquals(s1m, s1b);
        //assertEquals(s1m, s2j);
        byte[] b = FormatterUtil.base64MimeDecode(s1m);
        for (int i = 0; i < sb.length; i++) {
            assertEquals(sb[i], b[i]);
        }
        String s3 = new String(b);
        assertEquals(s3, s);

        b = FormatterUtil.base64Decode(s1b);
        for (int i = 0; i < sb.length; i++) {
            assertEquals(sb[i], b[i]);
        }
        s3 = new String(b);
        assertEquals(s3, s);

//        b = jcifs.util.Base64.decode(s2j);
//        for (int i = 0; i < sb.length; i++) {
//            assertEquals(sb[i], b[i]);
//        }
//        s3 = new String(b);
//        assertEquals(s3, s);
    }

    /*@Test
    public void errorCodeTypeTest() throws JsonProcessingException {
        Err e0 = new Err(123456, "tag  123 654566   560   s", "java.net.Unknow/HostEx=++ception: abc .com", null);
        String json1 = BeanUtil.toJson(e0);
        System.out.println("error.string1 =" + json1);
        assertEquals(json1, "{\"errorCode\":\"123456\",\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"java.net.Unknow/HostEx=++ception: abc .com\"}");

        Backoffice.cfg.setErrorCodeAsInt(true);
        String json2 = BeanUtil.toJson(e0);
        System.out.println("error.int2 =" + json2);
        assertEquals(json2, "{\"errorCode\":123456,\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"java.net.Unknow/HostEx=++ception: abc .com\"}");

        Backoffice.cfg.setErrorCodeAsInt(false);
        String json3 = BeanUtil.toJson(e0);
        System.out.println("error.int3 =" + json3);
        assertEquals(json3, json1);

        e0 = new Err("abc", "tag  123 654566   560   s", "java.net.Unknow/HostEx=++ception: abc .com", null);
        String json4 = BeanUtil.toJson(e0);
        System.out.println("error.string4 =" + json4);
        assertEquals(json4, "{\"errorCode\":\"abc\",\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"java.net.Unknow/HostEx=++ception: abc .com\"}");

        Backoffice.cfg.setErrorCodeAsInt(true);
        try {
            String json5 = BeanUtil.toJson(e0);
            assertFalse(true, "expecting JsonMappingException");
        } catch (JsonMappingException ex) {
            Throwable cause = ExceptionUtils.getRootCause(ex);
            assertEquals(cause.getClass(), NumberFormatException.class);
        } finally {
            Backoffice.cfg.setErrorCodeAsInt(false);
        }
    }*/
    @Test
    public void protectContentTest() throws JsonProcessingException {

        final String ERROR = "\"cause\" : \"java.net.UnknowHostException: abc .com\",\n"
                + "        \"errorcode\": 123";
        String errorAfter = FormatterUtil.protectContent(ERROR, "java.net.UnknowHostException", ":", null, "xxx");
        System.out.println("error.after1a =" + errorAfter);
        assertEquals(errorAfter, "\"cause\" : \"java.net.UnknowHostException:xxx\",\n"
                + "        \"errorcode\": 123");
        errorAfter = FormatterUtil.protectContent(ERROR, "\"cause\"", ":", "\"", "\"***");
        System.out.println("error.after1c =" + errorAfter);
        assertEquals(errorAfter, "\"cause\":\"***\",\n"
                + "        \"errorcode\": 123");

        Err e0 = new Err(123456, "tag  123 654566   560   s", "java.net.Unknow/HostEx=++ception: abc .com", null);
        BeanUtil.init(TimeZone.getDefault(), false, false, false, true, true, true);
        final String JSONPLAIN0 = BeanUtil.toJson(e0, false, true);
        errorAfter = FormatterUtil.protectContent(JSONPLAIN0, "\"errorDesc\"", ":", "\"", "\"xxx");
        System.out.println("error.after1c =" + errorAfter);

        assertEquals(errorAfter, "{\"errorCode\":\"123456\",\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"xxx\"}");

        Err e1 = new Err(123456, "tag  123 654566   560   s", "java.net.UnknowHostException: abc .com", null);
        final String JSONPLAIN1 = BeanUtil.toJson(e1);

        errorAfter = FormatterUtil.protectContent(JSONPLAIN1, "\"errorDesc\"", ":", "\"", "\"xxx");
        System.out.println("error.after1c =" + errorAfter);
        assertEquals(errorAfter, "{\"errorCode\":\"123456\",\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"xxx\"}");

        errorAfter = FormatterUtil.protectContent(JSONPLAIN1, "java.net.UnknowHostException", ":", null, "xxx");
        System.out.println("error.after1b =" + errorAfter);
        assertEquals(errorAfter, "{\"errorCode\":\"123456\",\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"java.net.UnknowHostException:xxx\"}");

        //assertEquals(ERROR, "\"cause\" : ***\",\n" + "        \"errorcode\": 123");
//        int errorCode=123456;
//        String errorTag = "tag  123 654566   560   s";
//        String errorDesc = "";
//        Throwable ex = null;
        ErrTest e = new ErrTest(123456, "tag  123 654566   560   s", "desc  123 654566   560   s", null);
        ErrTest e2 = new ErrTest(654321, "tag  321 654566   560   s", "desc  321 654566   560   s", null);
        List<ErrTest> es = List.of(e, e2);
        String JSONPLAINList = BeanUtil.toJson(es);
        final String JSONPLAIN = BeanUtil.toJson(e);
        System.out.println("before=" + JSONPLAIN);
        //JSON number
        String jsonENC = FormatterUtil.replaceJsonNumber(JSONPLAINList, "errorCode", "000");
        System.out.println("after1a =" + jsonENC);
        assertEquals(jsonENC, "[{\"errorCode\":000,\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"desc  123 654566   560   s\"},{\"errorCode\":000,\"errorTag\":\"tag  321 654566   560   s\",\"errorDesc\":\"desc  321 654566   560   s\"}]");

        ErrTest e3 = new ErrTest(654321, "tag  321 654566   560   s", "desc  321 654566   560   s", null);
        e3.setEnabled(true);
        List<String> list = List.of("list1", "list2", "list3");
        e3.setList(list);
        e3.setDisabled(false);
        es = List.of(e, e2, e3);
        JSONPLAINList = BeanUtil.toJson(es);
        System.out.println("JSONPLAINList=" + JSONPLAINList);
        jsonENC = FormatterUtil.replaceJsonString(JSONPLAINList, "errorTag", "***");
        System.out.println("JSONPLAINList.after=" + jsonENC);
        assertEquals(jsonENC, "[{\"errorCode\":123456,\"errorTag\":\"***\",\"errorDesc\":\"desc  123 654566   560   s\"},{\"errorCode\":654321,\"errorTag\":\"***\",\"errorDesc\":\"desc  321 654566   560   s\"},{\"errorCode\":654321,\"errorTag\":\"***\",\"errorDesc\":\"desc  321 654566   560   s\",\"enabled\":true,\"list\":[\"list1\",\"list2\",\"list3\"],\"disabled\":false}]");

        jsonENC = FormatterUtil.protectContentNumber(JSONPLAIN, "\"ErrorCode\"", ":", "000");
        System.out.println("after1b =" + jsonENC);
        assertEquals(jsonENC, "{\"ErrorCode\":000,\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"desc  123 654566   560   s\"}");

        jsonENC = FormatterUtil.protectContentNumber(JSONPLAIN.toLowerCase(), "\"errorCode\"", ":", "000");
        System.out.println("after1c =" + jsonENC);
        assertEquals(jsonENC, "{\"errorCode\":000,\"errortag\":\"tag  123 654566   560   s\",\"errordesc\":\"desc  123 654566   560   s\"}");

        jsonENC = FormatterUtil.protectContentNumber(JSONPLAIN.toUpperCase(), "\"errorCode\"", ":", "000");
        System.out.println("after1d =" + jsonENC);
        assertEquals(jsonENC, "{\"errorCode\":000,\"ERRORTAG\":\"TAG  123 654566   560   S\",\"ERRORDESC\":\"DESC  123 654566   560   S\"}");

        //JSON number as string
        jsonENC = FormatterUtil.protectContent(JSONPLAIN, "\"errorCode\"", ":", null, "000");
        System.out.println("after2a =" + jsonENC);
        assertEquals(jsonENC, "{\"errorCode\":000,\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"desc  123 654566   560   s\"}");
        //JSON string in the middle
        jsonENC = FormatterUtil.protectContent(JSONPLAIN, "\"errorTag\"", ":", "\"", "\"xxx");
        System.out.println("after3a =" + jsonENC);
        assertEquals(jsonENC, "{\"errorCode\":123456,\"errorTag\":\"xxx\",\"errorDesc\":\"desc  123 654566   560   s\"}");
        jsonENC = FormatterUtil.protectContent(JSONPLAIN.toLowerCase(), "\"errorTag\"", ":", "\"", "\"xxx");
        System.out.println("after3b =" + jsonENC);
        assertEquals(jsonENC, "{\"errorcode\":123456,\"errorTag\":\"xxx\",\"errordesc\":\"desc  123 654566   560   s\"}");
        jsonENC = FormatterUtil.protectContent(JSONPLAIN.toUpperCase(), "\"errorTag\"", ":", "\"", "\"xxx");
        System.out.println("after3c =" + jsonENC);
        assertEquals(jsonENC, "{\"ERRORCODE\":123456,\"errorTag\":\"xxx\",\"ERRORDESC\":\"DESC  123 654566   560   S\"}");
        //JSON string at the end
        jsonENC = FormatterUtil.protectContent(JSONPLAIN, "\"errorDesc\"", ":", "\"", "\"xxx");
        System.out.println("after4a =" + jsonENC);
        assertEquals(jsonENC, "{\"errorCode\":123456,\"errorTag\":\"tag  123 654566   560   s\",\"errorDesc\":\"xxx\"}");
        jsonENC = FormatterUtil.protectContent(JSONPLAIN.toLowerCase(), "\"errorDesc\"", ":", "\"", "\"xxx");
        System.out.println("after4b =" + jsonENC);
        assertEquals(jsonENC, "{\"errorcode\":123456,\"errortag\":\"tag  123 654566   560   s\",\"errorDesc\":\"xxx\"}");
        jsonENC = FormatterUtil.protectContent(JSONPLAIN.toUpperCase(), "\"errorDesc\"", ":", "\"", "\"xxx");
        System.out.println("after4c =" + jsonENC);
        assertEquals(jsonENC, "{\"ERRORCODE\":123456,\"ERRORTAG\":\"TAG  123 654566   560   S\",\"errorDesc\":\"xxx\"}");

        String header = "defaultHttpHeaders[connection: keep-alive, Auth: bearer aba  sss    , host: 192.168.1.1, errorcode  :  123  , Auth: bearer aba  sss    ]";
        System.out.println("header.before=" + header);
        String headerENC = FormatterUtil.protectContent(header, "Auth: bearer", " ", null, "xxx");
        System.out.println("header.after1a =" + headerENC);
        assertEquals(headerENC, "defaultHttpHeaders[connection: keep-alive, Auth: bearer xxx, host: 192.168.1.1, errorcode  :  123  , Auth: bearer xxx]");

        headerENC = FormatterUtil.protectContent(header, "Auth", ":", null, "xxx");
        System.out.println("header.after1b =" + headerENC);
        assertEquals(headerENC, "defaultHttpHeaders[connection: keep-alive, Auth:xxx, host: 192.168.1.1, errorcode  :  123  , Auth:xxx]");

        //number in the middle
        header = "defaultHttpHeaders[connection: keep-alive, Auth: bearer a b a , host: 192.168.1.1, errorcode  :  123  , Auth: bearer a a a  , errorcode  :  123  ]";
        headerENC = FormatterUtil.protectContentNumber(header, "errorCode", ":", "xxx");
        System.out.println("header.after2a =" + headerENC);
        assertEquals(headerENC, "defaultHttpHeaders[connection: keep-alive, Auth: bearer a b a , host: 192.168.1.1, errorCode:xxx  , Auth: bearer a a a  , errorCode:xxx  ]");

    }

    static class ErrTest {

        @JsonProperty(index = 1)
        private int errorCode;

        @JsonProperty(index = 2)
        private String errorTag;

        @JsonProperty(index = 3)
        private String errorDesc;

        @JsonProperty(index = 4)
        private String cause;

        @JsonProperty(index = 5)
        private Throwable ex;
        @JsonIgnore
        private Object attachedData;

        @JsonProperty(index = 6)
        private Boolean enabled;

        @JsonProperty(index = 7)
        private List<String> list;

        @JsonProperty(index = 8)
        private Boolean disabled;

        public ErrTest(int errorCode, String errorTag, String errorDesc, Throwable ex) {
            this.errorCode = errorCode;
            this.errorTag = errorTag;
            this.errorDesc = errorDesc;
            this.ex = ex;
        }

        public int getErrorCode() {
            return errorCode;
        }

        public void setErrorCode(int errorCode) {
            this.errorCode = errorCode;
        }

        public String getErrorTag() {
            return errorTag;
        }

        public void setErrorTag(String errorTag) {
            this.errorTag = errorTag;
        }

        public String getErrorDesc() {
            return errorDesc;
        }

        public void setErrorDesc(String errorDesc) {
            this.errorDesc = errorDesc;
        }

        public String getCause() {
            return cause;
        }

        public void setCause(String cause) {
            this.cause = cause;
        }

        public Throwable getEx() {
            return ex;
        }

        public void setEx(Throwable ex) {
            this.ex = ex;
        }

        public Object getAttachedData() {
            return attachedData;
        }

        public void setAttachedData(Object attachedData) {
            this.attachedData = attachedData;
        }

        public Boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }

        public List<String> getList() {
            return list;
        }

        public void setList(List<String> list) {
            this.list = list;
        }

        public Boolean getDisabled() {
            return disabled;
        }

        public void setDisabled(Boolean disabled) {
            this.disabled = disabled;
        }

    }

    @Test
    public void splitByLengthTest() {
        //12345678902234567890323456789042
        //34567890523456789062345678907234
        //56789082345678909234567890
        String t = "123456789022345678903234567890423456789052345678906234567890723456789082345678909234567890";
        String[] ts = FormatterUtil.splitByLength(t, 32);
        assertEquals(ts.length, 3);
        assertEquals(ts[0], "12345678902234567890323456789042");
        assertEquals(ts[1], "34567890523456789062345678907234");
        assertEquals(ts[2], "56789082345678909234567890");

        ts = FormatterUtil.splitByLength(t, 10);
        assertEquals(ts.length, 9);
        assertEquals(ts[0], "1234567890");
        assertEquals(ts[1], "2234567890");
        assertEquals(ts[2], "3234567890");
        assertEquals(ts[3], "4234567890");
        assertEquals(ts[4], "5234567890");
        assertEquals(ts[5], "6234567890");
        assertEquals(ts[6], "7234567890");
        assertEquals(ts[7], "8234567890");
        assertEquals(ts[8], "9234567890");
    }

    @Test
    public void jsonArrayTest() throws JsonProcessingException {
        ErrTest e = new ErrTest(123456, "tag  123 654566   560   s", "desc  123 654566   560   s", null);
        e.setList(List.of("a1", "b1"));
        ErrTest e2 = new ErrTest(654321, "tag  321 654566   560   s", "desc  321 654566   560   s", null);
        e2.setList(List.of("a2", "b2"));
        ErrTest e3 = new ErrTest(654321, "tag  321 654566   560   s", BeanUtil.toJson(e2, false, true), null);
        List<ErrTest> es = List.of(e, e3, e2);
        String JSONPLAINList = BeanUtil.toJson(es, true, true);
        System.out.println(JSONPLAINList);

        String key = "errorTag";
        String r = FormatterUtil.replaceJsonString(JSONPLAINList, key, "111");
        System.out.println("\n\n111" + r);
        //assertEquals(r.trim(), _111.trim());
        r = FormatterUtil.replaceJsonString_InString(JSONPLAINList, key, "222");
        System.out.println("\n\n222" + r);
        //assertEquals(r.trim(), _222.trim());

        key = "errorCode";
        r = FormatterUtil.replaceJsonNumber(JSONPLAINList, key, "333");
        System.out.println("\n\n333" + r);
        //assertEquals(r, "");
        r = FormatterUtil.replaceJsonNumber(JSONPLAINList, key + "\\\\", "444");
        System.out.println("\n\n444a" + r);
        String rr = FormatterUtil.replaceJsonNumber_InString(JSONPLAINList, key, "444");
        System.out.println("\n\n444b" + r);
        assertEquals(r, rr);

        key = "list";
        r = FormatterUtil.replaceJsonArray(JSONPLAINList, key, "555");
        System.out.println("\n\n555" + r);
        JSONPLAINList = BeanUtil.toJson(e, true, true);
        r = FormatterUtil.replaceJsonArray(JSONPLAINList, key, "666");
        System.out.println("\n\n666" + r);
    }

    static class ChangePasswordRequest extends LoginVo {

        private String newPassword;

        public String getNewPassword() {
            return newPassword;
        }

        public void setNewPassword(String newPassword) {
            this.newPassword = newPassword;
        }

    }

    @Test
    public void testProtection() throws JsonProcessingException {
        String key = "password";
        String formBody = "j_username=john&j_password=aaas+%E7%9A%84&newPassword=dslie sie";
        String replaceWith = "***";
        String s = FormatterUtil.preplaceFormParam(formBody, key, replaceWith);
        System.out.println(s);
        assertEquals(s, "j_username=john&j_password=***&newpassword=***");

        ChangePasswordRequest req = new ChangePasswordRequest();
        req.setPassword("aaa");
        req.setNewPassword("aaa");
        String json = BeanUtil.toJson(req, true, true);
        json = "{\n"
                + "  \"password\" : \"aa\",\n"
                + "  \"password\" : \"a3\",\n"
                + "  \"newPassword\" : \"aaa\"\n"
                + "}";
        String p = FormatterUtil.replaceJsonString(json, "password", "***");
        System.out.println(p);
        p = FormatterUtil.replaceJsonString(json, "newPassword", "***");
        System.out.println(p);
    }

    static final String _111 = "[ {\n"
            + "  \"errorCode\" : 123456,\n"
            + "  \"errorTag\" : \"111\",\n"
            + "  \"errorDesc\" : \"desc  123 654566   560   s\",\n"
            + "  \"list\" : [ \"a1\", \"b1\" ]\n"
            + "}, {\n"
            + "  \"errorCode\" : 654321,\n"
            + "  \"errorTag\" : \"111\",\n"
            + "  \"errorDesc\" : \"{\\\"errorCode\\\":654321,\\\"errorTag\\\":\\\"tag  321 654566   560   s\\\",\\\"errorDesc\\\":\\\"desc  321 654566   560   s\\\",\\\"list\\\":[\\\"a2\\\",\\\"b2\\\"]}\"\n"
            + "}, {\n"
            + "  \"errorCode\" : 654321,\n"
            + "  \"errorTag\" : \"111\",\n"
            + "  \"errorDesc\" : \"desc  321 654566   560   s\",\n"
            + "  \"list\" : [ \"a2\", \"b2\" ]\n"
            + "} ]";
    static final String _222 = "[ {\n"
            + "  \"errorCode\" : 123456,\n"
            + "  \"errorTag\" : \"tag  123 654566   560   s\",\n"
            + "  \"errorDesc\" : \"desc  123 654566   560   s\",\n"
            + "  \"list\" : [ \"a1\", \"b1\" ]\n"
            + "}, {\n"
            + "  \"errorCode\" : 654321,\n"
            + "  \"errorTag\" : \"tag  321 654566   560   s\",\n"
            + "  \"errorDesc\" : \"{\\\"errorCode\\\":654321,\\\"errorTag\\\":\\\"222\",\\\"errorDesc\\\":\\\"desc  321 654566   560   s\\\",\\\"list\\\":[\\\"a2\\\",\\\"b2\\\"]}\"\n"
            + "}, {\n"
            + "  \"errorCode\" : 654321,\n"
            + "  \"errorTag\" : \"tag  321 654566   560   s\",\n"
            + "  \"errorDesc\" : \"desc  321 654566   560   s\",\n"
            + "  \"list\" : [ \"a2\", \"b2\" ]\n"
            + "} ]";
    static final String _333 = "[ {\n"
            + "  \"errorCode\" : 333,\n"
            + "  \"errorTag\" : \"tag  123 654566   560   s\",\n"
            + "  \"errorDesc\" : \"desc  123 654566   560   s\",\n"
            + "  \"list\" : [ \"a1\", \"b1\" ]\n"
            + "}, {\n"
            + "  \"errorCode\" : 333,\n"
            + "  \"errorTag\" : \"tag  321 654566   560   s\",\n"
            + "  \"errorDesc\" : \"{\\\"errorCode\\\":654321,\\\"errorTag\\\":\\\"tag  321 654566   560   s\\\",\\\"errorDesc\\\":\\\"desc  321 654566   560   s\\\",\\\"list\\\":[\\\"a2\\\",\\\"b2\\\"]}\"\n"
            + "}, {\n"
            + "  \"errorCode\" : 333,\n"
            + "  \"errorTag\" : \"tag  321 654566   560   s\",\n"
            + "  \"errorDesc\" : \"desc  321 654566   560   s\",\n"
            + "  \"list\" : [ \"a2\", \"b2\" ]\n"
            + "} ]";
    static final String _444 = "[ {\n"
            + "  \"errorCode\" : 123456,\n"
            + "  \"errorTag\" : \"tag  123 654566   560   s\",\n"
            + "  \"errorDesc\" : \"desc  123 654566   560   s\",\n"
            + "  \"list\" : [ \"a1\", \"b1\" ]\n"
            + "}, {\n"
            + "  \"errorCode\" : 654321,\n"
            + "  \"errorTag\" : \"tag  321 654566   560   s\",\n"
            + "  \"errorDesc\" : \"{\\\"errorCode\\\":444,\\\"errorTag\\\":\\\"tag  321 654566   560   s\\\",\\\"errorDesc\\\":\\\"desc  321 654566   560   s\\\",\\\"list\\\":[\\\"a2\\\",\\\"b2\\\"]}\"\n"
            + "}, {\n"
            + "  \"errorCode\" : 654321,\n"
            + "  \"errorTag\" : \"tag  321 654566   560   s\",\n"
            + "  \"errorDesc\" : \"desc  321 654566   560   s\",\n"
            + "  \"list\" : [ \"a2\", \"b2\" ]\n"
            + "} ]";

    @Test
    public void testPackageName() {
        String p = ReflectionUtil.getRootPackageName(ReflectionUtil.class, 1);
        assertEquals(p, "org");

        p = ReflectionUtil.getRootPackageName(ReflectionUtil.class, 2);
        assertEquals(p, "org.summerboot");

        p = ReflectionUtil.getRootPackageName(ReflectionUtil.class, 3);
        assertEquals(p, "org.summerboot.jexpress");

        p = ReflectionUtil.getRootPackageName(ReflectionUtil.class, 4);
        assertEquals(p, "org.summerboot.jexpress.util");

        p = ReflectionUtil.getRootPackageName(ReflectionUtil.class, 5);
        assertEquals(p, "org.summerboot.jexpress.util.reflect");

        p = ReflectionUtil.getRootPackageName(ReflectionUtil.class, 6);
        assertEquals(p, "org.summerboot.jexpress.util.reflect");

        p = ReflectionUtil.getRootPackageName(ReflectionUtil.class, 0);
        assertEquals(p, "org.summerboot.jexpress.util.reflect");
    }

    @Test
    public void testCSV() {
        String delimiter = ";";
        String csv = "0 10,44 14 ? 3 WED";
        String[] arr = FormatterUtil.parseDsv(csv, delimiter);
        assertEquals(arr.length, 1);
        assertEquals(arr[0], csv);

        csv = " 0 10,44 14 ? 3 WED  ;  0 0/5 14,18 * * ? ";
        arr = FormatterUtil.parseDsv(csv, delimiter);
        assertEquals(arr.length, 2);
        assertEquals(arr[0], "0 10,44 14 ? 3 WED");
        assertEquals(arr[1], "0 0/5 14,18 * * ?");

        delimiter = "#";
        csv = " 0 10,44 14 ? 3 WED  #  0 0/5 14,18 * * ? ";
        arr = FormatterUtil.parseDsv(csv, delimiter);
        assertEquals(arr.length, 2);
        assertEquals(arr[0], "0 10,44 14 ? 3 WED");
        assertEquals(arr[1], "0 0/5 14,18 * * ?");

        csv = " 0 10,44 14 ? 3 WED  ;  0 0/5 14,18 * * ? ";
        arr = FormatterUtil.parseDsv(csv, delimiter);
        assertEquals(arr.length, 1);
        assertEquals(arr[0], csv.trim());


        //csv = " 11 ,  22 , 33 , 44 , 55 , 66 , 77, 88,99 , 00 ";
        csv = " 11 # 22 # 33 # 44 # 55 # 66 ####  ##  77  #88#99 # 00 #";
        arr = FormatterUtil.parseDsv(csv, "#");
        assertEquals(arr.length, 10);
        assertEquals(arr[0], "11");
        assertEquals(arr[1], "22");
        assertEquals(arr[2], "33");
        assertEquals(arr[3], "44");
        assertEquals(arr[4], "55");
        assertEquals(arr[5], "66");
        assertEquals(arr[6], "77");
        assertEquals(arr[7], "88");
        assertEquals(arr[8], "99");
        assertEquals(arr[9], "00");
        arr = FormatterUtil.parseDsv(csv, "#", false);
        assertEquals(arr.length, 11);
        assertEquals(arr[0], " 11 ");
        assertEquals(arr[1], " 22 ");
        assertEquals(arr[2], " 33 ");
        assertEquals(arr[3], " 44 ");
        assertEquals(arr[4], " 55 ");
        assertEquals(arr[5], " 66 ");
        assertEquals(arr[6], "  ");
        assertEquals(arr[7], "  77  ");
        assertEquals(arr[8], "88");
        assertEquals(arr[9], "99 ");
        assertEquals(arr[10], " 00 ");

        csv = " 11 & 22 & 33 & 44 & 55 & 66 &  &&&&&  77  &88&99 & 00 &";
        arr = FormatterUtil.parseDsv(csv, "&");
        assertEquals(arr.length, 10);
        assertEquals(arr[0], "11");
        assertEquals(arr[1], "22");
        assertEquals(arr[2], "33");
        assertEquals(arr[3], "44");
        assertEquals(arr[4], "55");
        assertEquals(arr[5], "66");
        assertEquals(arr[6], "77");
        assertEquals(arr[7], "88");
        assertEquals(arr[8], "99");
        assertEquals(arr[9], "00");
        arr = FormatterUtil.parseDsv(csv, "&", false);
        assertEquals(arr.length, 11);
        assertEquals(arr[0], " 11 ");
        assertEquals(arr[1], " 22 ");
        assertEquals(arr[2], " 33 ");
        assertEquals(arr[3], " 44 ");
        assertEquals(arr[4], " 55 ");
        assertEquals(arr[5], " 66 ");
        assertEquals(arr[6], "  ");
        assertEquals(arr[7], "  77  ");
        assertEquals(arr[8], "88");
        assertEquals(arr[9], "99 ");
        assertEquals(arr[10], " 00 ");

        csv = " 11 | 22 | 33 | 44 | 55 | 66 |||||  ||  77  |88|99 | 00 |";
        arr = FormatterUtil.parsePsv(csv);
        assertEquals(arr.length, 10);
        assertEquals(arr[0], "11");
        assertEquals(arr[1], "22");
        assertEquals(arr[2], "33");
        assertEquals(arr[3], "44");
        assertEquals(arr[4], "55");
        assertEquals(arr[5], "66");
        assertEquals(arr[6], "77");
        assertEquals(arr[7], "88");
        assertEquals(arr[8], "99");
        assertEquals(arr[9], "00");
        arr = FormatterUtil.parsePsv(csv, false);
        assertEquals(arr.length, 11);
        assertEquals(arr[0], " 11 ");
        assertEquals(arr[1], " 22 ");
        assertEquals(arr[2], " 33 ");
        assertEquals(arr[3], " 44 ");
        assertEquals(arr[4], " 55 ");
        assertEquals(arr[5], " 66 ");
        assertEquals(arr[6], "  ");
        assertEquals(arr[7], "  77  ");
        assertEquals(arr[8], "88");
        assertEquals(arr[9], "99 ");
        assertEquals(arr[10], " 00 ");


        csv = " 11 , 22 , 33 , 44 , 55 , 66 ,,,,  ,  77  ,88,99 , 00 ,";
        arr = FormatterUtil.parseCsv(csv);
        assertEquals(arr.length, 10);
        assertEquals(arr[0], "11");
        assertEquals(arr[1], "22");
        assertEquals(arr[2], "33");
        assertEquals(arr[3], "44");
        assertEquals(arr[4], "55");
        assertEquals(arr[5], "66");
        assertEquals(arr[6], "77");
        assertEquals(arr[7], "88");
        assertEquals(arr[8], "99");
        assertEquals(arr[9], "00");
        arr = FormatterUtil.parseCsv(csv, false);
        assertEquals(arr.length, 11);
        assertEquals(arr[0], " 11 ");
        assertEquals(arr[1], " 22 ");
        assertEquals(arr[2], " 33 ");
        assertEquals(arr[3], " 44 ");
        assertEquals(arr[4], " 55 ");
        assertEquals(arr[5], " 66 ");
        assertEquals(arr[6], "  ");
        assertEquals(arr[7], "  77  ");
        assertEquals(arr[8], "88");
        assertEquals(arr[9], "99 ");
        assertEquals(arr[10], " 00 ");


        csv = " a1:11 , a2  :  22 ,a3 :    33 , a4:44 , a5 : 55 , a6: 66 ,,,,  ,  a7: 77  ,a8:88,a9:99 , a0  :  00 ,";
        Map<String, String> stringMap = FormatterUtil.parseMap(csv);
        assertEquals(stringMap.size(), 10);
        assertEquals(stringMap.get("a1"), "11");
        assertEquals(stringMap.get("a2"), "22");
        assertEquals(stringMap.get("a3"), "33");
        assertEquals(stringMap.get("a4"), "44");
        assertEquals(stringMap.get("a5"), "55");
        assertEquals(stringMap.get("a6"), "66");
        assertEquals(stringMap.get("a7"), "77");
        assertEquals(stringMap.get("a8"), "88");
        assertEquals(stringMap.get("a9"), "99");
        assertEquals(stringMap.get("a0"), "00");
        stringMap = FormatterUtil.parseMap(csv, false);
        assertEquals(stringMap.size(), 10);
        assertEquals(stringMap.get("a1"), "11");
        assertEquals(stringMap.get("a2  "), "  22");
        assertEquals(stringMap.get("a3 "), "    33");
        assertEquals(stringMap.get("a4"), "44");
        assertEquals(stringMap.get("a5 "), " 55");
        assertEquals(stringMap.get("a6"), " 66");
        assertEquals(stringMap.get("a7"), " 77");
        assertEquals(stringMap.get("a8"), "88");
        assertEquals(stringMap.get("a9"), "99");
        assertEquals(stringMap.get("a0  "), "  00");

        csv = " a1:11 , a2  :  22 ,a3 :    33 , a4:44 , a5 : 55 , a6: 66 ,,,,  ,  a7: 77  ,a8:88,a9:99 , a0  :  00 ,";
        Map<String, Integer> integerMapMap = FormatterUtil.parseBindingAddresss(csv);
        assertEquals(integerMapMap.size(), 10);
        assertEquals(integerMapMap.get("a1"), 11);
        assertEquals(integerMapMap.get("a2"), 22);
        assertEquals(integerMapMap.get("a3"), 33);
        assertEquals(integerMapMap.get("a4"), 44);
        assertEquals(integerMapMap.get("a5"), 55);
        assertEquals(integerMapMap.get("a6"), 66);
        assertEquals(integerMapMap.get("a7"), 77);
        assertEquals(integerMapMap.get("a8"), 88);
        assertEquals(integerMapMap.get("a9"), 99);
        assertEquals(integerMapMap.get("a0"), 0);
    }


    @Test
    public void testURL() {
        String url = "/service1//////action1?a=b%20b&c%20c=d%20d&ee=1?23";
        String urlSections[] = FormatterUtil.parseURL(url);
        for (String s : urlSections) {
            System.out.println("\t" + s);
        }
        assertEquals(urlSections.length, 2);
        //assertEquals(urlSections[0], "");
        assertEquals(urlSections[0], "service1");
        assertEquals(urlSections[1], "action1?a=b%20b&c%20c=d%20d&ee=1?23");

        url = "https://localhost:8211/service1/action1?a=b%20b&c%20c=d%20d&ee=1?23&ff&gg=";
        Map<String, String> queryParam = new LinkedHashMap();
        String action = FormatterUtil.parseUrlQueryParam(url, queryParam);
        assertEquals(action, "https://localhost:8211/service1/action1");
        assertEquals(queryParam.size(), 5);
        assertEquals(queryParam.get("a"), "b b");
        assertEquals(queryParam.get("c c"), "d d");
        assertEquals(queryParam.get("ee"), "1?23");
        assertEquals(queryParam.get("ff"), "");
        assertEquals(queryParam.get("gg"), "");

        queryParam.clear();
        action = FormatterUtil.parseUrlQueryParam(url, queryParam);
        assertEquals(action, "https://localhost:8211/service1/action1");
        assertEquals(queryParam.size(), 5);
        assertEquals(queryParam.get("a"), "b b");
        assertEquals(queryParam.get("c c"), "d d");
        assertEquals(queryParam.get("ee"), "1?23");
        assertEquals(queryParam.get("ff"), "");
        assertEquals(queryParam.get("gg"), "");

        queryParam.clear();
        url = "/aa/bb/cc?" + SPECIAL_CHARACTERS_ENCODED_ALL;
        //url = "/aaa/bbb/ccc?key=%20!@#$%^&*()_+-=[]\\{}|;':%22,./%3C%3E?%20%E4%B8%AD%E6%96%87%20";
        action = FormatterUtil.parseUrlQueryParam(url, queryParam);
        assertEquals(action, "/aa/bb/cc");
        assertEquals(queryParam.size(), 2);
        String v1 = queryParam.get("j_username");
        System.out.println("v1=" + v1);
        String v2 = queryParam.get("j" + SPECIAL_CHARACTERS + "password");
        System.out.println("v2=" + v2);
        assertEquals(v1, "john_doe@yahoo.ca");
        assertEquals(v2, SPECIAL_CHARACTERS);// test all special characters    

        queryParam.clear();
        action = FormatterUtil.parseUrlQueryParam(url, queryParam);
        assertEquals(action, "/aa/bb/cc");
        assertEquals(queryParam.size(), 2);
        v1 = queryParam.get("j_username");
        System.out.println("v1=" + v1);
        v2 = queryParam.get("j !@#$%^&*()_+-=[]\\{}|;':\",./<>? 中文 password");
        System.out.println("v2=" + v2);
        assertEquals(v1, "john_doe@yahoo.ca");
        assertEquals(v2, " !@#$%^&*()_+-=[]\\{}|;':\",./<>? 中文 ");// test all special characters


        String httpRequestPath = "/services/appname/v1/aaa/111;m4=0;m1=123 ; m2=456 /bbb/a2;    m3=789  ";
        String[] pathList = FormatterUtil.parseURL(httpRequestPath);
        System.out.println("pathList=" + pathList);
        assertEquals(pathList.length, 7);
        assertEquals(pathList[0], "services");
        assertEquals(pathList[1], "appname");
        assertEquals(pathList[2], "v1");
        assertEquals(pathList[3], "aaa");
        assertEquals(pathList[4], "111;m4=0;m1=123 ; m2=456");
        assertEquals(pathList[5], "bbb");
        assertEquals(pathList[6], "a2;    m3=789");
        pathList = FormatterUtil.parseURL(httpRequestPath, false);
        System.out.println("pathList=" + pathList);
        assertEquals(pathList.length, 7);
        assertEquals(pathList[0], "services");
        assertEquals(pathList[1], "appname");
        assertEquals(pathList[2], "v1");
        assertEquals(pathList[3], "aaa");
        assertEquals(pathList[4], "111;m4=0;m1=123 ; m2=456 ");
        assertEquals(pathList[5], "bbb");
        assertEquals(pathList[6], "a2;    m3=789  ");


        queryParam.clear();
        url = "/aaa/bbb/ccc?key=%20!@#$%^&*()_+-=[]\\{}|;':%22,./%3C%3E?%20%E4%B8%AD%E6%96%87%20";
        action = FormatterUtil.parseUrlQueryParam(url, queryParam);
        assertEquals(action, "/aaa/bbb/ccc");
        assertEquals(queryParam.get("key"), " !@");


        queryParam.clear();
        url = "/jackrabbit/search.jsp?q=%\"<script>alert(1770213717)</script>";
        try {
            action = FormatterUtil.parseUrlQueryParam(url, queryParam);
            assertTrue(false);
        } catch (IllegalArgumentException ex) {
            assertTrue(true);
        }


        queryParam.clear();
        url = "/?action:%{(new java.lang.ProcessBuilder(new java.lang.String[]{'id'})).start()}";
        try {
            action = FormatterUtil.parseUrlQueryParam(url, queryParam);
            assertTrue(false);
        } catch (IllegalArgumentException ex) {
            assertTrue(true);
        }
    }

    public static final String SPECIAL_CHARACTERS = " !@#$%^&*()_+-=[]\\{}|;':\",./<>? 中文 ";
    public static final String SPECIAL_CHARACTERS_ENCODED = "%20!%40%23%24%25%5E%26*()_%2B-%3D%5B%5D%5C%7B%7D%7C%3B'%3A%22%2C.%2F%3C%3E%3F%20%E4%B8%AD%E6%96%87%20";
    public static final String SPECIAL_CHARACTERS_ENCODED2 = "+%21%40%23%24%25%5E%26*%28%29_%2B-%3D%5B%5D%5C%7B%7D%7C%3B%27%3A%22%2C.%2F%3C%3E%3F+%E4%B8%AD%E6%96%87+";
    public static final String SPECIAL_CHARACTERS_ENCODED_ALL = "j_username=john_doe%40yahoo.ca&j" + SPECIAL_CHARACTERS_ENCODED2 + "password=" + SPECIAL_CHARACTERS_ENCODED2;

    @Test
    public void testFormParameters() {
        String body = "key1=abcde&key2=123ab#d;= end&ff&gg=";
        Map<String, String> queryParam = new LinkedHashMap();
        FormatterUtil.parseFormParam(body, queryParam);
        assertEquals(queryParam.size(), 4);
        assertEquals(queryParam.get("key1"), "abcde");
        assertEquals(queryParam.get("key2"), "123ab#d;= end");
        assertEquals(queryParam.get("ff"), "");
        assertEquals(queryParam.get("gg"), "");

        queryParam.clear();
        FormatterUtil.parseFormParam(SPECIAL_CHARACTERS_ENCODED_ALL, queryParam);
        assertEquals(queryParam.size(), 2);
        String v1 = queryParam.get("j_username");
        System.out.println("v1=" + v1);
        String v2 = queryParam.get("j" + SPECIAL_CHARACTERS + "password");
        System.out.println("v2=" + v2);
        assertEquals(v1, "john_doe@yahoo.ca");
        assertEquals(v2, SPECIAL_CHARACTERS);// test all special characters        
    }

    @Test
    public void testURLEncoding() {
        String encoded = URLEncoder.encode(SPECIAL_CHARACTERS, StandardCharsets.UTF_8);
        System.out.println("encoded=" + encoded);
        assertEquals(encoded, SPECIAL_CHARACTERS_ENCODED2);
    }

//    @Test
//    public void testMatrixParam() {
//        String pathUri = "/hellosummer1/hello/aaa;color= 1!@#$%^&*()_+-=[]\\{}|;color=':\",./<>? 中文 ; color2 = 2!@#$%^&*()_+-=[]\\{}|;color=':\",./<>? 中文 ";
//        String c1 = FormatterUtil.parseMatrixParam("color", pathUri);
//        String c2 = FormatterUtil.parseMatrixParam("color", pathUri);
//        System.out.println("c1=" + c1);
//        System.out.println("c2=" + c2);
//    }

    @Test
    public void testProtectJson() throws JsonProcessingException {
        SessionContext c = SessionContext.build(0);
        c.error(new Err(1, "tag1", "desc1", null)).error(new Err(2, "tag2", "desc2", null));
        String json = BeanUtil.toJson(c, true, true);

        String protectedJson = dotestProtectJson(json, "json");
        assertTrue(protectedJson.contains("\"txId\" : \"***\","));
        assertTrue(protectedJson.contains("\"hit\" : ***,"));
        assertTrue(protectedJson.contains("\"errors\" : [***]"));


        String sanitized = StringEscapeUtils.escapeJava(json);
        String protectedJson2 = dotestProtectJson(sanitized, "sanitizedJSON");

        assertTrue(protectedJson2.contains("\\\"txId\\\" : \\\"***\\\","));
        assertTrue(protectedJson2.contains("\\\"hit\\\" : ***,"));
        assertTrue(protectedJson2.contains("\\\"errors\\\" : [***]"));


        String xml = BeanUtil.toXML(c).replaceAll(">", ">\n");
        String protectedXML1 = dotestProtectJson(xml, "xml");
        assertTrue(protectedXML1.contains("<errors>***</errors>"));
        assertTrue(protectedXML1.contains("<txId>***</txId>"));
        assertTrue(protectedXML1.contains("<hit>***</hit>"));

        String sanitizedXML = StringEscapeUtils.escapeJava(xml);
        String protectedXML2 = dotestProtectJson(sanitizedXML, "sanitizedXML");
        assertTrue(protectedXML2.contains("<errors>***</errors>"));
        assertTrue(protectedXML2.contains("<txId>***</txId>"));
        assertTrue(protectedXML2.contains("<hit>***</hit>"));

        String key = "password";
        String formBody = "j_username=john&j_password=aaas+%E7%9A%84&newPassword=dslie sie";
        String replaceWith = "***";
        String s = FormatterUtil.replaceDataField(formBody, key, replaceWith);
        System.out.println(s);
        assertEquals(s, "j_username=john&j_password=***&newpassword=***");


        String input = "[key1: value1, key2 : value2, key3: value3]";
        key = "key2";
        s = FormatterUtil.replaceDataField(input, key, replaceWith);
        assertEquals(s, "[key1: value1, key2 : ***, key3: value3]");
    }

    private static String dotestProtectJson(String json, String name) {
        System.out.println("\n" + name + "\nin=\t" + json);
        String protectedJson = FormatterUtil.replaceDataField(json, "txId", "***");
        protectedJson = FormatterUtil.replaceDataField(protectedJson, "hit", "***");
        protectedJson = FormatterUtil.replaceDataField(protectedJson, "errors", "***");
        System.out.println("\n" + name + "\nout=\t" + protectedJson);
        return protectedJson;
    }

}
