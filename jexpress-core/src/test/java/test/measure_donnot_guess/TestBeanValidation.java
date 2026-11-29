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

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import io.netty.handler.codec.http.HttpResponseStatus;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.Level;
import org.summerboot.jexpress.api.auth.LoginVo;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.BootPoi;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.summerboot.jexpress.util.runtime.ApplicationUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestBeanValidation {

    static class TestDataClassParent {

        @NotNull
        @Valid
        private TestDataClass child;

        @Valid
        private List<TestDataClass> childs;

        @NotNull
        @JsonInclude(JsonInclude.Include.NON_NULL)
        private String b;

        public TestDataClassParent() {
        }

        public TestDataClassParent(TestDataClass child, String b) {
            this.child = child;
            this.b = b;
        }

        @Override
        public String toString() {
            return "MyData{" + "child=" + child + ", b=" + b + '}';
        }

        public TestDataClass getChild() {
            return child;
        }

        public void setChild(TestDataClass a) {
            this.child = a;
        }

        public String getB() {
            return b;
        }

        public void setB(String b) {
            this.b = b;
        }

        public List<TestDataClass> getChilds() {
            return childs;
        }

        public void setChilds(List<TestDataClass> childs) {
            this.childs = childs;
        }

        public void addChild(TestDataClass child) {
            if (this.childs == null) {
                this.childs = List.of(child);
            } else {
                this.childs.add(child);
            }
        }


    }

    static class TestDataClass {

        @NotNull
        @JsonInclude(JsonInclude.Include.NON_NULL)
        private String a;
        @NotNull
        @JsonInclude(JsonInclude.Include.NON_NULL)
        private String b;

        @Valid
        @NotEmpty
        @Pattern(regexp = "[a-zA-Z\\.\\-' ]{1,20}")
        private String c = "cv";

        public TestDataClass() {
        }

        public TestDataClass(String a, String b) {
            this.a = a;
            this.b = b;
        }

        @Override
        public String toString() {
            return "MyData{" + "a=" + a + ", b=" + b + '}';
        }

        public String getA() {
            return a;
        }

        public void setA(String a) {
            this.a = a;
        }

        public String getB() {
            return b;
        }

        public void setB(String b) {
            this.b = b;
        }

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
    public void testBeanValidation() throws JsonProcessingException {
        TestDataClass obj = new TestDataClass("11", "22");
        TestDataClassParent parentObj = new TestDataClassParent(obj, "33");
        String jsonString = BeanUtil.toJson(parentObj);
        System.out.println(jsonString);

        //step1 - json string --> obj
        parentObj = BeanUtil.fromJson(jsonString, TestDataClassParent.class);
        System.out.println(obj);
        //step2 - validation via annotation
        Set<ConstraintViolation<Object>> violations = getValidator().validate(obj);
        System.out.println("violations=" + violations);

        String errorMsg = BeanUtil.getBeanValidationResult(parentObj);
        System.out.println("errorMsg=" + errorMsg);
        assertNull(errorMsg);

        obj = new TestDataClass("11", null);
        parentObj.setChild(obj);
        validTestDataClassParent(parentObj, false);
        parentObj.setChild(null);
        validTestDataClassParent(parentObj, false);
    }

    private String validTestDataClassParent(TestDataClassParent parentObj, boolean isValid) {
        String errorMsg = BeanUtil.getBeanValidationResult(parentObj);
        System.out.println("errorMsg=" + errorMsg);
        if (isValid) {
            assertNull(errorMsg);
        } else {
            assertNotNull(errorMsg);
        }
        return errorMsg;
    }


    @Test
    public void testNotNull() throws JsonProcessingException {
        TestDataClass obj = new TestDataClass("11", null);
        String jsonString = BeanUtil.toJson(obj);//{"a":"11"} or {"a":"11","b":null}
        System.out.println(jsonString);

        //step1 - json string --> obj
        obj = BeanUtil.fromJson(jsonString, TestDataClass.class);
        System.out.println(obj);
        //step2 - validation via annotation
        Set<ConstraintViolation<Object>> violations = getValidator().validate(obj);
        System.out.println("violations=" + violations);

//        Map<String, String> errorMap = BeanUtil.getErrorMessages(obj);
//        System.out.println("errorMap=" + errorMap);
        String errorMsg = BeanUtil.getBeanValidationResult(obj);
        System.out.println("errorMsg=" + errorMsg);
        assertNotNull(errorMsg);
        assertEquals(errorMsg, "TestDataClass Validation Failed: b=null - must not be null; ");

        LoginVo loginVo = new LoginVo(null, null);
        errorMsg = BeanUtil.getBeanValidationResult(loginVo);
        assertNotNull(errorMsg);
        assertTrue(errorMsg.contains("LoginVo Validation Failed: "));
        assertTrue(errorMsg.contains("username=null - must not be null;"));
        assertTrue(errorMsg.contains("password=null - must not be null;"));
        assertTrue(errorMsg.contains("username=null - must not be empty;"));
        assertTrue(errorMsg.contains("password=null - must not be empty;"));

        loginVo = new LoginVo("", "");
        errorMsg = BeanUtil.getBeanValidationResult(loginVo);
        assertNotNull(errorMsg);
        assertTrue(errorMsg.contains("LoginVo Validation Failed: "));
        assertTrue(errorMsg.contains("username= - must not be empty; "));
        assertTrue(errorMsg.contains("password= - must not be empty;"));

        loginVo = new LoginVo(" ", " ");
        errorMsg = BeanUtil.getBeanValidationResult(loginVo);
        assertNull(errorMsg);
    }

    private static Validator getValidator() {
        ValidatorFactory validatorFactory = Validation.buildDefaultValidatorFactory();
        Validator validator = validatorFactory.getValidator();
        return validator;
    }

    @Test
    public void testDuplicateErrorCode() throws IllegalArgumentException, IllegalAccessException, JsonProcessingException {
        Map<Object, Set<String>> duplicated = ApplicationUtil.checkDuplicateFields(BootErrorCode.class, int.class);
        String report = BeanUtil.toJson(duplicated, true, false);
        System.out.println("duplicated.AppErrorCode=" + report);
        assertEquals(duplicated.size(), 0, report);
    }

    @Test
    public void testDuplicatePOI() throws IllegalArgumentException, IllegalAccessException, JsonProcessingException {
        Map<Object, Set<String>> duplicated = ApplicationUtil.checkDuplicateFields(BootPoi.class, String.class);
        String report = BeanUtil.toJson(duplicated, true, false);
        System.out.println("duplicated.ServicePOI=" + report);
        assertEquals(duplicated.size(), 0, report);
    }

    //    @Test
//    public void testDuplicateAppMemo() throws IllegalArgumentException, IllegalAccessException, JsonProcessingException {
//        Map<Object, Set<String>> duplicated = ApplicationUtil.checkDuplicateFields(AppMemo.class, String.class);
//        String report = BeanUtil.toJson(duplicated, true, false);
//        System.out.println("duplicated.AppErrorCode=" + report);
//        assertEquals(duplicated.size(), 0, report);
//    }
    @Test
    public void testData() {
        Throwable rc = ExceptionUtils.getRootCause(null);
        assertNull(rc);

        SessionContext r = SessionContext.build(0);
        // add the 1st error
        nakError(r, HttpResponseStatus.INTERNAL_SERVER_ERROR, BootErrorCode.ACCESS_ERROR_LDAP, "Cancel failed - ECN Error: uid#" + 123, null);
        assertEquals(Level.INFO, r.level());
        assertEquals(HttpResponseStatus.INTERNAL_SERVER_ERROR.code(), r.status().code());
        assertEquals(1, r.error().getErrors().size());
        // add the 2nd error
        String[] sbsError = {"sbs123", "Cancel failed - ECN Error: uid#" + 123};
        nak(r, HttpResponseStatus.BAD_REQUEST, BootErrorCode.ACCESS_ERROR_LDAP, sbsError[0], sbsError[1]);
        assertEquals(Level.INFO, r.level());
        assertEquals(HttpResponseStatus.BAD_REQUEST.code(), r.status().code());
        assertEquals(2, r.error().getErrors().size());
        // verify the 1st error
        Err e = r.error().getErrors().get(0);
        assertEquals(BootErrorCode.ACCESS_ERROR_LDAP, e.getErrorCodeInt());
        assertEquals("Cancel failed - ECN Error: uid#" + 123, e.getErrorDesc());
        // verify the 2nd error
        e = r.error().getErrors().get(1);
        assertEquals(BootErrorCode.ACCESS_ERROR_LDAP, e.getErrorCodeInt());
        assertEquals(sbsError[0], e.getErrorTag());
        assertEquals(sbsError[1], e.getErrorDesc());

        // add the 3rd error
        try {
            try {
                Integer.parseInt("sada");
            } catch (Exception ex) {
                throw new RuntimeException("level-2", ex);
            }
        } catch (Exception ex) {
            rc = ExceptionUtils.getRootCause(ex);
            System.out.println("rc=" + rc);
            String rcm = rc.getMessage();
            System.out.println("rcm=" + rcm);

            nakError(r, HttpResponseStatus.INTERNAL_SERVER_ERROR, BootErrorCode.AUTH_EXPIRED_TOKEN, "Cancel failed - ECN Error: uid#" + 123, ex);

            assertEquals(3, r.error().getErrors().size());
            // verify the 3rd error
            e = r.error().getErrors().get(2);
            assertEquals(BootErrorCode.AUTH_EXPIRED_TOKEN, e.getErrorCodeInt());
            assertEquals(ex.hashCode(), e.getCause().hashCode());
            assertEquals("Cancel failed - ECN Error: uid#" + 123, e.getErrorDesc());
        }
    }

    public static void nakError(SessionContext context, HttpResponseStatus httpResponseStatus, int appErrorCode, String errorMessage, Throwable ex) {
        // 1. convert to JSON
        //var e = new ServiceError(appErrorCode, null, errorMessage, ex);
        var e = new Err(appErrorCode, null, errorMessage, ex);
        // 2. build JSON ioc with same app error code and exception, and Level.ERROR is used as the default log level when exception is not null,
        // the log level will be set to INFO once the exception is null.
        context.status(httpResponseStatus).error(e);
    }

    public static void nak(SessionContext context, HttpResponseStatus httpResponseStatus, int appErrorCode, String appErrorTag, String errorMessage) {
        // 1. convert to JSON
        //var e = new ServiceError(appErrorCode, appErrorTag, errorMessage, null);
        var e = new Err(appErrorCode, appErrorTag, errorMessage, null);
        // 2. build JSON ioc with same app error code, and keep the default INFO log level.
        context.status(httpResponseStatus).error(e);
    }
}
