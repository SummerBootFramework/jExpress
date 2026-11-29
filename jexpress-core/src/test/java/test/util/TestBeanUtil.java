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

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.skyscreamer.jsonassert.JSONAssert;
import org.summerboot.jexpress.api.auth.Caller;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.ServiceError;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import tools.jackson.databind.jsontype.PolymorphicTypeValidator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestBeanUtil {

    public TestBeanUtil() {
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
        BeanUtil.init(TimeZone.getDefault(), true, false, false, true, true, true);
    }

    @AfterMethod
    public void tearDownMethod() throws Exception {
        BeanUtil.init(TimeZone.getDefault(), false, false, false, true, true, true);
    }

    public static class Foo {//"<foo><bar>Hello World</bar></foo>"

        @JsonProperty(index = 1)
        protected int a;

        @JsonProperty(index = 2)
        protected String bar;

        @JsonProperty(index = 3)
        protected String[] b = {};

        @JsonProperty(index = 4)
        protected List<String> c = new ArrayList();

        public String getBar() {
            return bar;
        }

        public void setBar(String bar) {
            this.bar = bar;
        }

        public int getA() {
            return a;
        }

        public void setA(int a) {
            this.a = a;
        }

        public String[] getB() {
            return b;
        }

        public void setB(String[] b) {
            this.b = b;
        }

        public List<String> getC() {
            return c;
        }

        public void setC(List<String> c) {
            this.c = c;
        }

        public void addC(String s) {
            c.add(s);
        }
    }

    @JsonIgnoreProperties("a1")
    //@JsonIgnoreProperties(ignoreUnknown = true) 
    public static class Foo1 extends Foo {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Foo2 extends Foo {
    }

    static String RIGHT_JS = "{\"a\" : 8, \"bar\" : \"hello world\"}";
    static String UNKNOWN_PROP_JS = "{\"a1\" : 1, \"bar\" : \"hello world\"}";

    @Test
    public void testFromJson_partialJSON() {
        Foo f = BeanUtil.fromJson(RIGHT_JS, Foo.class);
        System.out.println("f.bar=" + f.bar);
        System.out.println("f.a=" + f.a);
        System.out.println("f.b=" + f.b);
        System.out.println("f.c=" + f.c);
    }

    @Test
    public void testFromJson_wrongJSON() {
        BeanUtil.init(TimeZone.getDefault(), false, false, false, true, true, true);
        Foo f = new Foo();
        f.bar = "hello world";
        System.out.println("foo=" + BeanUtil.toJson(f, true, false));
        f = BeanUtil.fromJson(UNKNOWN_PROP_JS, Foo.class);
        //assertFalse(true, "should have thrown an exception");
//        System.out.println("f.bar=" + f.bar);
//        System.out.println("f.a=" + f.a);
    }

    @Test(expectedExceptions = UnrecognizedPropertyException.class)
    public void testFromJson_wrongJSON_F() {
        BeanUtil.init(TimeZone.getDefault(), true, false, false, true, true, true);
        Foo f = new Foo();
        f.bar = "hello world";
        System.out.println("foo=" + BeanUtil.toJson(f, true, false));
        f = BeanUtil.fromJson(UNKNOWN_PROP_JS, Foo.class);
        //assertFalse(true, "should have thrown an exception");
//        System.out.println("f.bar=" + f.bar);
//        System.out.println("f.a=" + f.a);
    }

    @Test(expectedExceptions = StreamReadException.class)
    public void testFromJson_ignoreAny_notJSON() {
        Foo2 f = BeanUtil.fromJson("blahblah", Foo2.class);
        System.out.println("f22.bar=" + f.bar);
        System.out.println("f22.a=" + f.a);
        System.out.println("f22.b=" + f.b);
        System.out.println("f22.c=" + f.c);
    }

    @Test
    public void testFromJson_ignoreAny_differentJSON_danger_ignoreAny_will_return_nonNullObj_but_EmptyObj() {
        Foo2 f = BeanUtil.fromJson("{\"a1\" : 0, \"b1\" : \"hello world\"}", Foo2.class);
        System.out.println("f22.bar=" + f.bar);
        System.out.println("f22.a=" + f.a);
        System.out.println("f22.b=" + f.b);
        System.out.println("f22.c=" + f.c);
    }

    @Test
    public void testIgnoreCase() {
        Foo f = BeanUtil.fromJson(RIGHT_JS, Foo.class);
        assertEquals(f.a, 8);
        assertEquals(f.bar, "hello world");

        try {
            f = BeanUtil.fromJson(RIGHT_JS.toUpperCase(), Foo.class);
            assertTrue(false, "expecting JsonProcessingException for case sensitive");
        } catch (RuntimeException ex) {
            assertTrue(true);
        }

        BeanUtil.init(TimeZone.getDefault(), true, true, false, true, true, true);
        f = BeanUtil.fromJson(RIGHT_JS.toUpperCase(), Foo.class);
        assertEquals(f.a, 8);
        assertEquals(f.bar, "hello world".toUpperCase());
        BeanUtil.init(TimeZone.getDefault(), true, false, false, true, true, true);
    }

    @Test
    public void testFromJson_ignoreAny_wrongJSON() {
        Foo2 f = BeanUtil.fromJson(UNKNOWN_PROP_JS, Foo2.class);
        System.out.println("f21.bar=" + f.bar);
        System.out.println("f21.a=" + f.a);
        System.out.println("f21.b=" + f.b);
        System.out.println("f21.c=" + f.c);
    }

    @Test
    public void testFromJson_ignoreField_wrongJSON() {
        Foo1 f = BeanUtil.fromJson(UNKNOWN_PROP_JS, Foo1.class);
        System.out.println("f1.bar=" + f.bar);
        System.out.println("f1.a=" + f.a);
        System.out.println("f1.b=" + f.b);
        System.out.println("f1.c=" + f.c);
    }

    @Test
    public void testNullField() {
        BeanUtil.init(TimeZone.getDefault(), true, true, false, false, true, true);
        Foo f = new Foo();
        String j1 = BeanUtil.toJson(f, false, true);
        String j2 = BeanUtil.toJson(f, false, false);
        System.out.println("ignore null: " + j1);
        System.out.println("with null: " + j2);
        assertEquals(j1, "{\"a\":0,\"b\":[],\"c\":[]}");
        assertEquals(j2, "{\"a\":0,\"bar\":null,\"b\":[],\"c\":[]}");

        f.setA(1);
        f.addC("c1");
        j1 = BeanUtil.toJson(f, false, true);
        j2 = BeanUtil.toJson(f, false, false);
        System.out.println("ignore null 2: " + j1);
        System.out.println("with null 2: " + j2);
        assertEquals(j1, "{\"a\":1,\"b\":[],\"c\":[\"c1\"]}");
        assertEquals(j2, "{\"a\":1,\"bar\":null,\"b\":[],\"c\":[\"c1\"]}");
    }

    //    @Test
//    public void testCRLFInjection() {
//        String injection = "twenty-one%0a%0aINFO:+User+logged+out%3dbadguy";
//        String out = Encode.forXmlContent(injection);
//        System.out.println(out);
//    }
    @Test
    public void a() {
        String[] emptyArray = {};

        String[] ret = BeanUtil.arrayMergeAndRemoveDuplicated(null, null);
        assertNull(ret);

        ret = BeanUtil.arrayMergeAndRemoveDuplicated(null, emptyArray);
        assertNotNull(ret);
        assertEquals(ret.length, 0);

        ret = BeanUtil.arrayMergeAndRemoveDuplicated(emptyArray, null);
        assertNotNull(ret);
        assertEquals(ret.length, 0);

        ret = BeanUtil.arrayMergeAndRemoveDuplicated(emptyArray, emptyArray);
        assertNotNull(ret);
        assertEquals(ret.length, 0);

        String[] a = {"a", "c"};
        String[] b = {"b", "c"};
        ret = BeanUtil.arrayMergeAndRemoveDuplicated(a, b);
        assertNotNull(ret);
        assertEquals(ret.length, 3);
        assertEquals(ret[0], "a");
        assertEquals(ret[1], "c");
        assertEquals(ret[2], "b");

        // int[]
        int[] emptyArray2 = {};

        int[] ret2 = BeanUtil.arrayMergeAndRemoveDuplicated(null, null);
        assertNull(ret2);

        ret2 = BeanUtil.arrayMergeAndRemoveDuplicated(null, emptyArray2);
        assertNotNull(ret2);
        assertEquals(ret2.length, 0);

        ret2 = BeanUtil.arrayMergeAndRemoveDuplicated(emptyArray2, null);
        assertNotNull(ret2);
        assertEquals(ret2.length, 0);

        ret2 = BeanUtil.arrayMergeAndRemoveDuplicated(emptyArray2, emptyArray2);
        assertNotNull(ret2);
        assertEquals(ret2.length, 0);

        int[] a1 = {11, 33};
        int[] b1 = {22, 33};
        int[] ret1 = BeanUtil.arrayMergeAndRemoveDuplicated(a1, b1);
        assertNotNull(ret1);
        assertEquals(ret1.length, 3);
        assertEquals(ret1[0], 11);
        assertEquals(ret1[1], 33);
        assertEquals(ret1[2], 22);
    }

    @Test
    public void testRef() {
        BeanUtil.init(TimeZone.getTimeZone("UTC"), true, false, false, true, true, true);
        ServiceError se = new ServiceError("ref1");
        se.addError(1, "tag1", "desc1", new RuntimeException("my exp"), "internal1");
        String json1 = BeanUtil.toJson(se);
        System.out.println("json1=" + json1);
        String xml1 = BeanUtil.toXML(se);
        System.out.println("xml1=" + xml1);
        assertEquals(json1, "{\"ref\":\"ref1\",\"errors\":[{\"errorCode\":\"1\",\"errorTag\":\"tag1\",\"errorDesc\":\"desc1\"}]}");
        assertEquals(xml1, "<ServiceError><ref>ref1</ref><errors><errors><errorCode>1</errorCode><errorTag>tag1</errorTag><errorDesc>desc1</errorDesc></errors></errors></ServiceError>");

        BeanUtil.init(TimeZone.getTimeZone("UTC"), true, false, false, true, true, false);
        String json2 = BeanUtil.toJson(se);
        System.out.println("json2=" + json2);
        String xml2 = BeanUtil.toXML(se);
        System.out.println("xml2=" + xml2);
        assertEquals(json2, "{\"errors\":[{\"errorCode\":\"1\",\"errorTag\":\"tag1\",\"errorDesc\":\"desc1\"}]}");
        assertEquals(xml2, "<ServiceError><errors><errors><errorCode>1</errorCode><errorTag>tag1</errorTag><errorDesc>desc1</errorDesc></errors></errors></ServiceError>");

        BeanUtil.init(TimeZone.getTimeZone("UTC"), true, false, false, true, true, true);

        String report = se.toStringWithStackTrace();
        System.out.println("report=" + report);
        assertTrue(report.contains("{\"errorCode\":\"1\", \"errorTag\":\"tag1\", \"errorDesc\":\"desc1\", \"internalInfo\":\"internal1\", \"cause\":\"java.lang.RuntimeException: my exp\"}"));
    }

    @Test
    public void testServiceErrorDeserializable() {
        ServiceError se = new ServiceError();
        se.addError(1, "errorTag", "errorDesc", new RuntimeException("myex"), "internalInfo");
        String json = BeanUtil.toJson(se);
        System.out.println("json.se=" + json);
        ServiceError se2 = BeanUtil.fromJson(json, ServiceError.class);
        assertNotNull(se2);
        Err e1 = se.getErrors().get(0);
        Err e2 = se2.getErrors().get(0);
        assertEquals(e2.getErrorCode(), "1");
        assertEquals(e2.getErrorTag(), "errorTag");
        assertEquals(e2.getErrorDesc(), "errorDesc");


        MyObj mo = BeanUtil.fromJson(json, MyObj.class);
        System.out.println(mo);
        json = BeanUtil.toJson(mo);
        System.out.println("json.mo=" + json);
        e2 = mo.getErrors().get(0);
        assertEquals(e2.getErrorCode(), "1");
        assertEquals(e2.getErrorTag(), "errorTag");
        assertEquals(e2.getErrorDesc(), "errorDesc");
    }

    @Test
    public void testNull() {
        MyObj obj = null;
        String json = BeanUtil.JSONMapperIncludeNull.writeValueAsString(obj);
        System.out.println("null json=" + json);
        assertEquals(json, "null");
        String xml = BeanUtil.XMLMapper.writeValueAsString(obj);
        System.out.println("null xml=" + xml);
        assertEquals(xml, "<null xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:nil=\"true\"/>");
    }

    @Test
    public void testXMLRead() {
        RequestDto dto1 = new RequestDto();
        dto1.setCreditCardNumber("一二三白い渚のアダージョ");
        List<String> shoppingList = new ArrayList<>();
        dto1.setShoppingList(shoppingList);
        shoppingList.add("汽车");
        shoppingList.add("飞机");
        String xml1 = BeanUtil.toXML(dto1, true);
        System.out.println("xml1=" + xml1);
        RequestDto dto2 = BeanUtil.fromXML(xml1, RequestDto.class);
        assertNotNull(dto2);
        assertEquals(dto1.getCreditCardNumber(), dto2.getCreditCardNumber());
        assertEquals(dto1.getShoppingList(), dto2.getShoppingList());
        assertEquals(dto1.getShoppingList().size(), dto2.getShoppingList().size());
        assertEquals(dto1.getShoppingList().get(0), dto2.getShoppingList().get(0));
        assertEquals(dto1.getShoppingList().get(1), dto2.getShoppingList().get(1));
    }

    @Test
    public void testErr() {
        // 0. init test data
        String expected = """
                {
                  "errorCode" : "111"
                }
                """;
        Err e = new Err(111, null, null, null);

        // 1. check serialization
        String json = BeanUtil.toJson(e, true, true);
        System.out.println(json);
        JSONAssert.assertEquals(json, expected, true);

        // 2. check deserialization
        Err e2 = BeanUtil.fromJson(Err.class, json);
        Assert.assertEquals(e2.getErrorCode(), "111");

        // 3. check serialization again
        String json2 = BeanUtil.toJson(e2, true, true);
        System.out.println(json2);
        JSONAssert.assertEquals(json2, expected, true);
    }

    @Test
    public void testErr2() {

        Err e3 = new Err();
        String json3 = BeanUtil.toJson(e3, true);
        System.out.println("json3=" + json3);
        RequestDto dto = new RequestDto();
        dto.setCreditCardNumber("aaa");
        dto.setShoppingList(List.of("s1", "s2", "s3"));

        RequestDto dto1 = new RequestDto();
        dto1.setCreditCardNumber("bbb");
        dto1.setShoppingList(List.of("s4", "s5", "s6"));

        e3.setErrorCode("333");
        e3.setErrorDesc("desc3");
        e3.setErrorTag("tag3");
        e3.setCause(new RuntimeException("my cause"));

        e3.adAdditionalField("dto", dto);
        e3.adAdditionalField("dto1", dto1);

        //e3.adAdditionalField("req", Request.build());
        json3 = BeanUtil.toJson(e3, true);
        System.out.println("json3=" + json3);
        String expected3 = """
                {
                  "errorCode" : "333",
                  "errorTag" : "tag3",
                  "errorDesc" : "desc3",
                  "dto" : {
                    "creditCardNumber" : "aaa",
                    "shoppingList" : [ "s1", "s2", "s3" ]
                  },
                  "dto1" : {
                    "creditCardNumber" : "bbb",
                    "shoppingList" : [ "s4", "s5", "s6" ]
                  }
                }
                """;
        JSONAssert.assertEquals(expected3, json3, true);
        //assertEquals(json3, expected3);

        PolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType(Object.class) // 显式允许 Object 的子类
                .build();

        JsonMapper mapper = JsonMapper.builder()
                .polymorphicTypeValidator(ptv) // 只配置验证器，不开启全局 Typing
                .build();

        BeanUtil.JSONMapperIncludeNull = mapper;

        Err expectedErr3 = BeanUtil.fromJson(Err.class, json3);
        assertEquals(expectedErr3.getErrorCode(), "333");
        assertEquals(expectedErr3.getErrorTag(), "tag3");

        Object obj2 = expectedErr3.getAdditionalField("dto");
        //RequestDto dto2 = BeanUtil.JSONMapperIncludeNull.convertValue(obj2, RequestDto.class);
        // assertEquals(dto2.getCreditCardNumber(), "aaa");
        /*RequestDto dto2 = expectedErr3.getAdditionalField("dto");
        assertEquals(dto2.getCreditCardNumber(), "aaa");

        RequestDto dto3 = expectedErr3.getAdditionalField("dto1");
        assertEquals(expectedErr3.getErrorCode(), "bbb");*/
    }

    @Test
    public void testAdditionalField() {
        // 0. init test data
        String expected = """
                {
                  "errorCode" : "111",
                  "fieldName1" : "abc"
                }
                """;
        Err e = new Err(111, null, null, null);
        e.adAdditionalField("fieldName1", "abc");

        // 1. check serialization
        String json = BeanUtil.toJson(e, true, true);
        System.out.println(json);
        JSONAssert.assertEquals(json, expected, true);

        // 2. check deserialization
        Err e2 = BeanUtil.fromJson(Err.class, json);
        Assert.assertEquals(e2.getErrorCode(), "111");
        Object obj2 = e2.getAdditionalField("fieldName1");
        Assert.assertEquals(e2.getAdditionalField("fieldName1"), "abc");

        // 3. check serialization again
        String json2 = BeanUtil.toJson(e2, true, true);
        System.out.println(json2);
        JSONAssert.assertEquals(json2, expected, true);
    }

    @Test
    public void testCaller() {

        Caller caller = new org.summerboot.jexpress.api.auth.User("jti", 1L, "Tenant Name", 1L, "user123");
        String json = BeanUtil.toJson(caller, false, true);
        System.out.println(json);
        User caller2 = BeanUtil.fromJson(json, User.class);
        String json2 = BeanUtil.toJson(caller2, false, true);
        System.out.println(json2);
    }

    /*@Test
    public void testAdditionalField2() {
        ObjectMapper mapper = JsonMapper.builder()
                .activateDefaultTyping(
                        LaissezFaireSubTypeValidator.instance,
                        DefaultTyping.NON_FINAL
                )
                .build();

// 1. 序列化
        User user = new User();
        user.addOtherField("field1", Request.build());
        user.addOtherField("field2", Response.build());
        String json = mapper.writeValueAsString(user);

// 2. 反序列化
        User deserializedUser = mapper.readValue(json, User.class);

// 3. 验证结果
        Object f1 = deserializedUser.getOtherFields().get("field1");
        if (f1 instanceof Request) {
            System.out.println("成功还原 Request 对象");
        } else {
            System.out.println("Request=" + f1.getClass());
        }
    }*/
}

class MyObj {
    //@Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, description = "The optional error list")
    protected List<Err> errors;

    public List<Err> getErrors() {
        return errors;
    }

    public MyObj setErrors(List<Err> errors) {
        this.errors = errors;
        return this;
    }
}

@JsonTypeInfo(use = JsonTypeInfo.Id.CLASS, include = JsonTypeInfo.As.PROPERTY, property = "@class")
class RequestDto extends BaseEntity {

    @NotNull
    private String creditCardNumber;

    @Valid
    @NotEmpty
    private List<String> shoppingList;

    public String getCreditCardNumber() {
        return creditCardNumber;
    }

    public void setCreditCardNumber(String creditCardNumber) {
        this.creditCardNumber = creditCardNumber;
    }

    public List<String> getShoppingList() {
        return shoppingList;
    }

    public void setShoppingList(List<String> shoppingList) {
        this.shoppingList = shoppingList;
    }
}


// 在基类或相关类上添加，让 Jackson 在序列化时带上类名
@JsonTypeInfo(use = JsonTypeInfo.Id.CLASS, include = JsonTypeInfo.As.PROPERTY, property = "@class")
class BaseEntity {
} // 假设 Request 和 Response 继承自它，或者直接在类上加

@JsonTypeInfo(use = JsonTypeInfo.Id.CLASS, include = JsonTypeInfo.As.PROPERTY, property = "@class")
class Request extends BaseEntity {
    public String reqId = "req123";

    public static Request build() {
        return new Request();
    }
}

@JsonTypeInfo(use = JsonTypeInfo.Id.CLASS, include = JsonTypeInfo.As.PROPERTY, property = "@class")
class Response extends BaseEntity {
    public String resStatus = "ok";

    public static Response build() {
        return new Response();
    }
}

class User {
    private Map<String, Object> otherFields = new HashMap<>();

    @JsonAnySetter
    public void addOtherField(String key, Object value) {
        otherFields.put(key, value);
    }

    @JsonAnyGetter
    public Map<String, Object> getOtherFields() {
        return otherFields;
    }
}