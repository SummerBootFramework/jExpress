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

package test.integration_ut.httpclient;

import io.netty.handler.codec.http.HttpResponseStatus;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.integration.rpc.http.HttpClientUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.util.HashMap;
import java.util.Map;

import static org.testng.Assert.assertEquals;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class HttpClientTest {

    public HttpClientTest() {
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

    public static void main(String[] args) throws IOException, GeneralSecurityException {
        File cfgFile = new File("src/test/resources/config/cfg_http.properties");
        ConfigUtil.updatePasswords(cfgFile, cfgFile, true);
        TestHttpClientConfig cfg = TestHttpClientConfig.cfg;
        cfg.load(cfgFile, true);
        System.out.println("httpClientCfg = " + cfg.info());

        testClientCertificate();
    }

    //@Test
    public static void testClientCertificate() {
        URI uri = URI.create("https://localhost:8211/hellosummer2/hello/123");
        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(uri);
        //.timeout(Duration.ofMillis(500));
        HttpRequest req = reqBuilder.build();
        try {
            HttpResponse sbsResponse = TestHttpClientConfig.cfg.getHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
            System.out.println("done testClientCertificate: " + sbsResponse.body());
        } catch (Exception ex) {
            System.out.println("error testClientCertificate: " + ex + ",\n\t rootCause=" + ExceptionUtils.getRootCause(ex));
        }
    }

    @Test
    public void testConvertFormDataToString() {
        String clientId = "client_id1";
        String clientSceret = "client_secret1";
        String grantType = "grant_type1";
        String scope = "scope1";

        Map<Object, Object> data = new HashMap<>();
        data.put("client_id", clientId);
        data.put("client_secret", clientSceret);
        data.put("grant_type", grantType);
        data.put("resource", scope);
        String requestBody = HttpClientUtil.convertFormDataToString(data);
        System.out.println("requestBody=" + requestBody);

        String expected = "grant_type=grant_type1&resource=scope1&client_secret=client_secret1&client_id=client_id1";
        assertEquals(requestBody, expected);
    }

    @Test
    public void testHttpResponseStatus() {
        HttpResponseStatus status = HttpResponseStatus.valueOf(200);
        assertEquals(status, HttpResponseStatus.OK);

        status = HttpResponseStatus.valueOf(208);
        assertEquals(status.code(), 208);
    }
}
