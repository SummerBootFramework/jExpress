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

import org.summerboot.jexpress.annotation.validation.LimitNonNullGroup;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.TimeZone;

import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestBeanValidation {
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


    @Test
    public void test_1Group_Limit1() {
        // 1. error: all null
        ContactRequest request = new ContactRequest(null, null, null);
        String error = isValid(request);
        System.out.println(error);
        assertNotNull(error);

        // 2. error: all not null
        request = new ContactRequest("test@example.com", "123456", "wechat123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);

        // 3. error: two not null
        request = new ContactRequest(null, "123456", "wechat123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 3. error: two not null
        request = new ContactRequest("test@example.com", null, "wechat123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 3. error: two not null
        request = new ContactRequest("test@example.com", "123456", null);
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);

        // 4. happy: one not null
        request = new ContactRequest("test@example.com", null, null);
        error = isValid(request);
        assertNull(error);
        // 4. happy: one not null
        request = new ContactRequest(null, "123456", null);
        error = isValid(request);
        assertNull(error);
        // 4. happy: one not null
        request = new ContactRequest(null, null, "wechat123");
        error = isValid(request);
        assertNull(error);
    }


    @Test
    public void test_1Group_Limit2() {
        // 1. error: all null
        ContactRequest2 request = new ContactRequest2(null, null, null);
        String error = isValid(request);
        System.out.println(error);
        assertNotNull(error);

        // 2. error: all not null
        request = new ContactRequest2("test@example.com", "123456", "wechat123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);

        // 3. happy: two not null
        request = new ContactRequest2(null, "123456", "wechat123");
        error = isValid(request);
        System.out.println(error);
        assertNull(error);
        // 3. happy: two not null
        request = new ContactRequest2("test@example.com", null, "wechat123");
        error = isValid(request);
        System.out.println(error);
        assertNull(error);
        // 3. happy: two not null
        request = new ContactRequest2("test@example.com", "123456", null);
        error = isValid(request);
        System.out.println(error);
        assertNull(error);

        // 4. error: one not null
        request = new ContactRequest2("test@example.com", null, null);
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 4. error: one not null
        request = new ContactRequest2(null, "123456", null);
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 4. error: one not null
        request = new ContactRequest2(null, null, "wechat123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
    }


    @Test
    public void test_2Groups_Limit1() {
        // 1. error: all null
        ContactRequest3 request = new ContactRequest3(null, null, null, null);
        String error = isValid(request);
        System.out.println(error);
        assertNotNull(error);

        // 2. error: all not null
        request = new ContactRequest3("test@example.com", "123456", "wechat123", "qq123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);


        // 3. error: all not null and all null per group
        request = new ContactRequest3("test@example.com", "123456", null, null);
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 3. error: all not null and all null per group
        request = new ContactRequest3(null, null, "wechat123", "qq123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);

        // 3. happy: group 1: one not null
        request = new ContactRequest3(null, "123456", null, "qq123");
        error = isValid(request);
        System.out.println(error);
        assertNull(error);
        // 3.  happy: group 1: one not null
        request = new ContactRequest3("test@example.com", null, null, "qq123");
        error = isValid(request);
        System.out.println(error);
        assertNull(error);
        // 3.  happy: group 1: one not null
        request = new ContactRequest3(null, "123456", "wechat123", null);
        error = isValid(request);
        System.out.println(error);
        assertNull(error);
        // 3.  happy: group 1: one not null
        request = new ContactRequest3("test@example.com", null, "wechat123", null);
        error = isValid(request);
        System.out.println(error);
        assertNull(error);


        // 4. error: one not null
        request = new ContactRequest3("test@example.com", null, null, null);
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 4. error: one not null
        request = new ContactRequest3("test@example.com", null, "wechat123", "qq123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);

        // 4. error: one not null
        request = new ContactRequest3(null, "123456", null, null);
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 4. error: one not null
        request = new ContactRequest3(null, "123456", "wechat123", "qq123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);

        // 4. error: one not null
        request = new ContactRequest3(null, null, "wechat123", null);
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 4. error: one not null
        request = new ContactRequest3("test@example.com", "123456", "wechat123", null);
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 4. error: one not null
        request = new ContactRequest3(null, null, null, "qq123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 4. error: one not null
        request = new ContactRequest3("test@example.com", "123456", null, "qq123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);


        // 4. error: one not null
        request = new ContactRequest3(null, null, "wechat123", null);
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
        // 4. error: one not null
        request = new ContactRequest3(null, null, null, "qq123");
        error = isValid(request);
        System.out.println(error);
        assertNotNull(error);
    }


    private String isValid(Object request) {
        return BeanUtil.getBeanValidationResult(request);
    }


}

@LimitNonNullGroup(fields = {"email", "phone", "wechatId"}, message = "Only one contact method may be provided")
class ContactRequest {
    private String email;
    private String phone;
    private String wechatId;

    // Constructors
    public ContactRequest(String email, String phone, String wechatId) {
        this.email = email;
        this.phone = phone;
        this.wechatId = wechatId;
    }

    // Getters & Setters
    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getWechatId() {
        return wechatId;
    }

    public void setWechatId(String wechatId) {
        this.wechatId = wechatId;
    }
}

@LimitNonNullGroup(limit = 2, fields = {"email", "phone", "wechatId"}, message = "Only two contact method may be provided")
class ContactRequest2 {
    private String email;
    private String phone;
    private String wechatId;

    // Constructors
    public ContactRequest2(String email, String phone, String wechatId) {
        this.email = email;
        this.phone = phone;
        this.wechatId = wechatId;
    }

    // Getters & Setters
    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getWechatId() {
        return wechatId;
    }

    public void setWechatId(String wechatId) {
        this.wechatId = wechatId;
    }
}


@LimitNonNullGroup(fields = {"email", "phone"}, message = "Only one contact1 method may be provided")
@LimitNonNullGroup(fields = {"wechatId", "qqId"}, message = "Only one contact2 method may be provided")
class ContactRequest3 {
    private String email;
    private String phone;
    private String wechatId;
    private String qqId;

    public ContactRequest3(String email, String phone, String wechatId, String qqId) {
        this.email = email;
        this.phone = phone;
        this.wechatId = wechatId;
        this.qqId = qqId;
    }

    // Getters & Setters
    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getWechatId() {
        return wechatId;
    }

    public void setWechatId(String wechatId) {
        this.wechatId = wechatId;
    }

    public String getQqId() {
        return qqId;
    }

    public void setQqId(String qqId) {
        this.qqId = qqId;
    }
}