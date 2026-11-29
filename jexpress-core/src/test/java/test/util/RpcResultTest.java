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

import io.netty.handler.codec.http.HttpResponseStatus;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.ServiceError;
import org.summerboot.jexpress.api.common.ServiceErrorConvertible;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.api.rpc.RpcResult;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class RpcResultTest {

    public RpcResultTest() {
    }

    //static ObjectMapper objectMapper = new ObjectMapper();


    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}
    @BeforeClass
    public static void setUpClass() throws Exception {
        TimeZone jsonParserTimeZone = TimeZone.getDefault();
        boolean fromJsonFailOnUnknownProperties = true;
        boolean fromJsonCaseInsensitive = false;
        //RpcResult.configure(objectMapper, jsonParserTimeZone, fromJsonFailOnUnknownProperties, fromJsonCaseInsensitive);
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


    class MyHttpResponse implements HttpResponse {

        private final int status;
        private final String body;

        public MyHttpResponse(int status, String body) {
            this.status = status;
            this.body = body;
        }

        @Override
        public int statusCode() {
            return status;
        }

        @Override
        public HttpRequest request() {
            return null;
        }

        @Override
        public Optional previousResponse() {
            return null;
        }

        @Override
        public HttpHeaders headers() {
            return null;
        }

        @Override
        public Object body() {
            return body;
        }

        @Override
        public Optional sslSession() {
            return null;
        }

        @Override
        public URI uri() {
            return null;
        }

        @Override
        public HttpClient.Version version() {
            return null;
        }

    }

    static class Foo {//"<foo><bar>Hello World</bar></foo>"

        protected int a;
        protected String bar;
        protected String[] b = {};
        protected List<String> c;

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

        public void setB(String... b) {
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

    static class SuccessResponse extends Foo {

    }

    static class ErrorResponse extends Foo implements ServiceErrorConvertible {

        @Override
        public List<Err> toServiceErrors(HttpResponseStatus status) {
            List<Err> es = new ArrayList();
            Err e = new Err(a, bar, status.toString(), null);
            es.add(e);
            return es;
        }

        @Override
        public boolean isSingleError() {
            return false;
        }

        @Override
        public Err toServiceError(HttpResponseStatus status) {
            return null;
        }
    }


    @Test
    public void testFromJsonCaseInsensitive() {
        Foo foo = new Foo();
        foo.setA(123);
        foo.setBar("tg456");
        foo.setB("S1", "S2");

        // NOT allow UnknownProperties and Case insensitive
        Foo f2 = testFromJsonCaseInsensitive(foo, true, true);
        assertEquals(f2.getA(), foo.getA());
        assertEquals(f2.getBar(), foo.getBar());
        assertEquals(f2.getB().length, foo.getB().length);
        assertEquals(f2.getB()[0], foo.getB()[0]);
        assertEquals(f2.getB()[1], foo.getB()[1]);
        assertNull(f2.getC());

        // allow UnknownProperties and Case insensitive
        f2 = testFromJsonCaseInsensitive(foo, false, true);
        assertEquals(f2.getA(), foo.getA());
        assertEquals(f2.getBar(), foo.getBar());
        assertEquals(f2.getB().length, foo.getB().length);
        assertEquals(f2.getB()[0], foo.getB()[0]);
        assertEquals(f2.getB()[1], foo.getB()[1]);
        assertNull(f2.getC());

        // allow UnknownProperties but  Case sensitive: all props are unknown
        f2 = testFromJsonCaseInsensitive(foo, false, false);
        assertEquals(f2.getA(), 0);
        assertNull(f2.getBar());
        assertEquals(f2.getB().length, 0);
        assertNull(f2.getC());
    }

    @Test(expectedExceptions = JacksonException.class)
    public void testFromJsonCaseSensitiveFailUnknownProperties() {
        Foo foo = new Foo();
        foo.setA(123);
        foo.setBar("tg456");
        foo.setB("S1", "S2");

        // NOT allow UnknownProperties and Case sensitive: expected to fail as all props are unknown
        testFromJsonCaseInsensitive(foo, true, false);
    }

    private Foo testFromJsonCaseInsensitive(Foo foo, boolean fromJsonFailOnUnknownProperties, boolean fromJsonCaseInsensitive) {
        TimeZone jsonParserTimeZone = TimeZone.getDefault();
        JsonMapper objectMapper = BeanUtil.buildJsonMapper(jsonParserTimeZone, fromJsonFailOnUnknownProperties, fromJsonCaseInsensitive, false, false, true).build();

//        Foo foo = new Foo();
//        foo.setA(123);
//        foo.setBar("tg456");
//        foo.setB("S1", "S2");
        String js = BeanUtil.toJson(foo);
        System.out.println(js);
        String js2 = js.replace("a", "A").replace("bar", "BAR").replace("b", "B").replace("c", "C");
        System.out.println(js2);

        Foo f2 = objectMapper.readValue(js2, Foo.class);
//        assertEquals(f2.getA(), foo.getA());
//        assertEquals(f2.getBar(), foo.getBar());
//        assertEquals(f2.getB().length, foo.getB().length);
//        assertEquals(f2.getB()[0], foo.getB()[0]);
//        assertEquals(f2.getB()[1], foo.getB()[1]);
//        assertNull(f2.getC());

        return f2;
    }

    @Test
    public void testRPCResult_Success() {
        Foo f = new Foo();
        f.setA(123);
        f.setBar("tag456");
        f.setB("b1", "b2");
        HttpResponseStatus status = HttpResponseStatus.OK;
        String body = BeanUtil.toJson(f);
        MyHttpResponse hr = new MyHttpResponse(status.code(), body);
        RpcResult<SuccessResponse> rpcResult = new RpcResult(null, null, hr, true);
        SessionContext context = SessionContext.build(8);

        rpcResult.deserialize(SuccessResponse.class, context);

        SuccessResponse success = rpcResult.successResponse();
        //ErrorResponse error = rpcResult.errorResponse();
        ServiceError se = context.error();
        assertNotNull(success);
        //assertNull(error);
        assertNull(se);

        assertEquals(success.getA(), f.getA());
        assertEquals(success.getBar(), f.getBar());
        assertEquals(success.getB().length, f.getB().length);
        assertEquals(success.getB()[0], f.getB()[0]);
        assertEquals(success.getB()[1], f.getB()[1]);
        assertNull(success.getC());

        assertEquals(context.status(), status);
    }

    @Test
    public void testRPCResult_Error() {
        Foo f = new Foo();
        f.setA(123);
        f.setBar("tag456");
        f.setB("b1", "b2");
        HttpResponseStatus status = HttpResponseStatus.BAD_REQUEST;
        String body = BeanUtil.toJson(f);
        MyHttpResponse hr = new MyHttpResponse(status.code(), body);
        RpcResult<SuccessResponse> rpcResult = new RpcResult(null, null, hr, false);
        SessionContext context = SessionContext.build(8);

        rpcResult.deserialize(SuccessResponse.class, context);

        SuccessResponse success = rpcResult.successResponse();
        ErrorResponse error = rpcResult.deserialize(ErrorResponse.class, context);
        ServiceError se = context.error();
        assertNull(success);
        assertNotNull(error);
        assertNotNull(se);

        assertEquals(error.getA(), f.getA());
        assertEquals(error.getBar(), f.getBar());
        assertEquals(error.getB().length, f.getB().length);
        assertEquals(error.getB()[0], f.getB()[0]);
        assertEquals(error.getB()[1], f.getB()[1]);
        assertNull(error.getC());

        assertEquals(context.status(), HttpResponseStatus.OK);
        assertEquals(se.getErrors().size(), 1);
        Err e = se.getErrors().get(0);
        assertEquals(e.getErrorCode(), "" + f.getA());
        assertEquals(e.getErrorTag(), f.getBar());
        assertEquals(e.getErrorDesc(), status.toString());
        System.out.println(BeanUtil.toJson(se, true, true));
    }

    static String UNKNOWN_PROP_JS = "{\"a1\" : 1, \"bar\" : \"hello world\"}";

    @Test
    public void testRPCResult_SuccessButFaildParsing() {
        HttpResponseStatus status = HttpResponseStatus.OK;
        String body = UNKNOWN_PROP_JS;
        MyHttpResponse hr = new MyHttpResponse(status.code(), body);
        RpcResult<SuccessResponse> rpcResult = new RpcResult(null, null, hr, true);
        SessionContext context = SessionContext.build(8);

        rpcResult.deserialize(SuccessResponse.class, context);

        SuccessResponse success = rpcResult.successResponse();
        //ErrorResponse error = rpcResult.errorResponse();
        ServiceError se = context.error();
        assertNull(success);
        //assertNull(error);
        assertNotNull(se);

        Err e = se.getErrors().get(0);
        assertEquals(se.getErrors().size(), 1);
        assertEquals(context.status(), HttpResponseStatus.BAD_GATEWAY);
        assertEquals(e.getErrorCode(), "" + BootErrorCode.HTTPCLIENT_UNKNOWN_RESPONSE_FORMAT);
        assertNull(e.getErrorTag());

        //assertEquals(e.getCause(), "com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException: Unrecognized field \"a1\" (class test.util.RpcResultTest$SuccessResponse), not marked as ignorable (4 known properties: \"a\", \"b\", \"bar\", \"c\"])\n"
        //        + " at [Source: (String)\"{\"a1\" : 1, \"bar\" : \"hello world\"}\"; line: 1, column: 10] (through reference chain: test.util.RpcResultTest$SuccessResponse[\"a1\"])");
        assertNotNull(e.getCause());

        //assertEquals(e.getErrorDesc(), "Failed to parse RPC JSON response");
        assertEquals(e.getErrorDesc(), "Unknown HTTP client JSON response");
        assertEquals(e.getInternalInfo(), "tools.jackson.databind.exc.UnrecognizedPropertyException: Unrecognized property \"a1\" (class test.util.RpcResultTest$SuccessResponse), not marked as ignorable (4 known properties: \"a\", \"b\", \"bar\", \"c\")\n" +
                " at [Source: REDACTED (`StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION` disabled); byte offset: #UNKNOWN] (through reference chain: test.util.RpcResultTest$SuccessResponse[\"a1\"])");
    }

    @Test
    public void testRPCResult_ErrorButFaildParsing() {
        HttpResponseStatus status = HttpResponseStatus.OK;
        String body = UNKNOWN_PROP_JS;
        MyHttpResponse hr = new MyHttpResponse(status.code(), body);
        RpcResult<SuccessResponse> rpcResult = new RpcResult(null, null, hr, false);
        SessionContext context = SessionContext.build(8);

        rpcResult.deserialize(SuccessResponse.class, context);

        SuccessResponse success = rpcResult.successResponse();
        //ErrorResponse error = rpcResult.errorResponse();
        ServiceError se = context.error();
        assertNull(success);
        //assertNull(error);
        assertNotNull(se);
        assertEquals(se.getErrors().size(), 1);
        assertEquals(se.getErrors().get(0).getErrorCode(), "" + BootErrorCode.HTTPCLIENT_UNKNOWN_RESPONSE_FORMAT);

        /*Err e = se.getErrors().get(0);
        assertEquals(se.getErrors().size(), 1);
        assertEquals(ioc.status(), HttpResponseStatus.BAD_GATEWAY);
        assertEquals(e.getErrorCode(), "" + BootErrorCode.HTTPCLIENT_UNKNOWN_RESPONSE_FORMAT);
        assertNull(e.getErrorTag());

        //assertEquals(e.getCause(), "com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException: Unrecognized field \"a1\" (class test.util.RpcResultTest$ErrorResponse), not marked as ignorable (4 known properties: \"a\", \"b\", \"bar\", \"c\"])\n"
        //        + " at [Source: (String)\"{\"a1\" : 1, \"bar\" : \"hello world\"}\"; line: 1, column: 10] (through reference chain: test.util.RpcResultTest$ErrorResponse[\"a1\"])");
        assertNotNull(e.getCause());

        //assertEquals(e.getErrorDesc(), "Failed to parse RPC JSON response");
        assertEquals(e.getErrorDesc(), "Unknown HTTP client JSON response");
        assertEquals(e.getInternalInfo(), "Failed to parse RPC JSON response: " + UNKNOWN_PROP_JS);*/
    }
}
