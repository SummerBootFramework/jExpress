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

import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import test.measure_donnot_guess.domainmock.ClientRequest;
import test.measure_donnot_guess.domainmock.RPCRequest;
import test.measure_donnot_guess.domainmock.RPCResponseError;
import test.measure_donnot_guess.domainmock.RPCResponseGeneric;
import test.measure_donnot_guess.domainmock.RPCResponseSueecss;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TimeZone;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.testng.Assert.assertEquals;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestJSON_ThreadSafe {

    public TestJSON_ThreadSafe() {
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

    static final ObjectMapper JacksonMapper = BeanUtil.buildJsonMapper(TimeZone.getDefault(), false, false, false, false, true).build();

    static String RPCResponseGeneric_RPCResponseSueecss;
    static String RPCResponseGeneric_RPCResponseError;


    static {//SBSDelegateImpl.JacksonMapper
        try {
            RPCResponseGeneric_RPCResponseSueecss = Files.readString(Path.of("src/test/resources/json/RPCResponseGeneric_RPCResponseSueecss.json"));
            RPCResponseGeneric_RPCResponseError = Files.readString(Path.of("src/test/resources/json/RPCResponseGeneric_RPCResponseError.json"));
        } catch (IOException ex) {
            ex.printStackTrace();
        }

    }

    static ThreadLocal<ObjectMapper> THREAD_LOCAL = ThreadLocal.withInitial(new Supplier<ObjectMapper>() {
        @Override
        public ObjectMapper get() {
            return BeanUtil.buildJsonMapper(TimeZone.getDefault(), false, false, false, false, true).build();
        }
    });

    @Test
    public void testJacksonRead_ok() throws IOException {
        int index = 1;
        String sbsResponseJsonBody = Files.readString(Path.of("src/test/resources/json/RPCResponseSueecss.json"));
        RPCResponseSueecss rpr = JacksonMapper.readValue(sbsResponseJsonBody, RPCResponseSueecss.class);
        System.out.println(index + "_Sueecss.body=" + rpr.getBody());
        assertEquals(rpr.getBody(), "this is a success body");

        sbsResponseJsonBody = RPCResponseGeneric_RPCResponseSueecss;
        JavaType expectedResponseType = JacksonMapper.getTypeFactory().constructParametricType(RPCResponseGeneric.class, RPCResponseSueecss.class);
        RPCResponseGeneric<RPCResponseSueecss> resp1 = JacksonMapper.readValue(sbsResponseJsonBody, expectedResponseType);
        String body = resp1.getResponseBody().getBody();
        System.out.println(index + "_Generic._Sueecss.body=" + body);
        assertEquals(body, "this is a success body");

        sbsResponseJsonBody = Files.readString(Path.of("src/test/resources/json/RPCResponseError.json"));
        RPCResponseError rpr2 = JacksonMapper.readValue(sbsResponseJsonBody, RPCResponseError.class);
        int errorCode = rpr2.getErrorCode();
        System.out.println(index + "_Generic.Err.code=" + errorCode);
        assertEquals(errorCode, 500);
        assertEquals(rpr2.getErrorMessage(), "this is an error");

        sbsResponseJsonBody = RPCResponseGeneric_RPCResponseError;
        expectedResponseType = JacksonMapper.getTypeFactory().constructParametricType(RPCResponseGeneric.class, RPCResponseError.class);
        RPCResponseGeneric<RPCResponseError> resp2 = JacksonMapper.readValue(sbsResponseJsonBody, expectedResponseType);
        errorCode = resp2.getResponseBody().getErrorCode();
        System.out.println(index + "_Generic.Err.code=" + errorCode);
        assertEquals(errorCode, 500);
        assertEquals(resp2.getResponseBody().getErrorMessage(), "this is an error");
    }

    enum ThreadingMode {
        Static, ThreadLocal, New, Util
    }

    @Test
    public void testThreadSafe() throws InterruptedException {
        int groupSize = 10000;
        long start;

        start = System.currentTimeMillis();
        testThreadSafeEx(ThreadingMode.ThreadLocal, groupSize);
        long costThreadLocal = System.currentTimeMillis() - start;

        start = System.currentTimeMillis();
        testThreadSafeEx(ThreadingMode.Static, groupSize);
        long costStatic = System.currentTimeMillis() - start;

        start = System.currentTimeMillis();
        testThreadSafeEx(ThreadingMode.Util, groupSize);
        long costUtil = System.currentTimeMillis() - start;


        start = System.currentTimeMillis();
        testThreadSafeEx(ThreadingMode.New, groupSize);
        long costNew = System.currentTimeMillis() - start;

        System.out.println("costThreadLocal=" + costThreadLocal);
        System.out.println("costStatic=" + costStatic);
        System.out.println("costUtil=" + costUtil);
        System.out.println("costNew=" + costNew);
    }

    protected void testThreadSafeEx(ThreadingMode threadingMode, int groupSize) throws InterruptedException {
        System.out.println("testSingleton");
        ExecutorService service = Executors.newCachedThreadPool();
        final CyclicBarrier cb = new CyclicBarrier(groupSize, () -> {
            System.out.println("\n\nEveryone is here, let's go ..." + System.currentTimeMillis() + "\n");
        });

        final AtomicLong tid = new AtomicLong(0);
        for (int i = 1; i <= groupSize; i++) {
            service.execute(() -> {
                ObjectMapper mapper;
                switch (threadingMode) {
                    case Static:
                        mapper = JacksonMapper;
                        break;
                    case ThreadLocal:
                        mapper = THREAD_LOCAL.get();
                        break;
                    case Util:
                        mapper = null;
                        break;
                    default:
                        mapper = BeanUtil.buildJsonMapper(TimeZone.getDefault(), false, false, false, false, true).build();
                        break;
                }

                long index = tid.incrementAndGet();
                String id = "value" + index;//Thread.currentThread().getName();
                try {
                    // 0. wait at the starting line
                    Thread.sleep((long) (Math.random() * 5000));
                    log(id + " reached starting line and is waiting. There are currently " + (cb.getNumberWaiting() + 1) + " threads waiting..." + System.currentTimeMillis());
                    cb.await();

                    // 1. go!
                    log(id + " go#1 " + System.currentTimeMillis());
//                    ClientRequest req1 = new ClientRequest();
//                    req1.setValue(id);
//                    //req1.setEntryMode(ClientRequest.EntryMode.COUPON);
//                    req1.setMode(RPCRequest.ConvertableEnum.MODE2);
//                    req1.setClientId(index);
//                    TicketReference cn = new TicketReference(12345, 87654321, 99);
//                    req1.setTicketReference(cn);
//                    String json = mapper.writeValueAsString(req1);
                    String json = "{\"mode\":\"MODE2\",\"clientID\": " + index + " ,\"value\":\"" + id + "\",\"reference\":\"aaa\"}";
                    log(id + " reached DWA#1 and is waiting. There are currently " + (cb.getNumberWaiting() + 1) + " threads waiting..." + System.currentTimeMillis());

                    // 2. go!
                    log(id + " go#2 " + System.currentTimeMillis());
                    cb.await();
                    ClientRequest req2 = mapper == null
                            ? BeanUtil.fromJson(json, ClientRequest.class)
                            : mapper.readValue(json, ClientRequest.class);
                    assertEquals(req2.getValue(), id);
                    assertEquals(req2.getMode(), RPCRequest.ConvertableEnum.MODE2);
                    assertEquals(req2.getClientId(), index);
                    assertEquals(req2.getRef(), "aaa");
                    log(id + " reached DWA#2 and is waiting. There are currently " + (cb.getNumberWaiting() + 1) + " threads waiting..." + System.currentTimeMillis());
                    String jsonBack = mapper == null
                            ? BeanUtil.toJson(req2, false, true)
                            : mapper.writeValueAsString(req2);
                    String jsonExpected = "{\"mode\":\"MODE2_Converted\",\"clientID\":" + index + ",\"value\":\"" + id + "\",\"reference\":\"aaa\"}";
                    JSONAssert.assertEquals(jsonBack, jsonExpected, JSONCompareMode.NON_EXTENSIBLE);

                    // 3. go!
                    log(id + " go#3 " + System.currentTimeMillis());
                    cb.await();
                    ClientRequest req3 = mapper == null
                            ? BeanUtil.fromJson(json, ClientRequest.class)
                            : mapper.readerFor(ClientRequest.class).readValue(json);
                    assertEquals(req3.getValue(), id);
                    assertEquals(req3.getMode(), RPCRequest.ConvertableEnum.MODE2);
                    assertEquals(req3.getClientId(), index);
                    assertEquals(req3.getRef(), "aaa");
                    log(id + " reached FIN and is waiting. There are currently " + (cb.getNumberWaiting() + 1) + " threads waiting..." + System.currentTimeMillis());

                    if (mapper != null) {
                        String sbsResponseJsonBody;
                        JavaType expectedResponseType;
                        boolean isSuccess = index % 2 == 0;
                        if (isSuccess) {
                            sbsResponseJsonBody = RPCResponseGeneric_RPCResponseSueecss;
                            cb.await();
                            expectedResponseType = mapper.getTypeFactory().constructParametricType(RPCResponseGeneric.class, RPCResponseSueecss.class);
                            RPCResponseGeneric<RPCResponseSueecss> resp1 = mapper.readValue(sbsResponseJsonBody, expectedResponseType);
                            String body = resp1.getResponseBody().getBody();
                            log(index + "_Generic._Sueecss.body=" + body);
                            assertEquals(body, "this is a success body");
                        } else {
                            sbsResponseJsonBody = RPCResponseGeneric_RPCResponseError;
                            cb.await();
                            expectedResponseType = mapper.getTypeFactory().constructParametricType(RPCResponseGeneric.class, RPCResponseError.class);
                            RPCResponseGeneric<RPCResponseError> resp2 = mapper.readValue(sbsResponseJsonBody, expectedResponseType);
                            int errorCode = resp2.getResponseBody().getErrorCode();
                            log(index + "_Generic.Err.code=" + errorCode);
                            assertEquals(errorCode, 500);
                            assertEquals(resp2.getResponseBody().getErrorMessage(), "this is an error");
                        }
                    }
                } catch (InterruptedException | BrokenBarrierException e) {
                    e.printStackTrace();
                }
            });
        }
        service.shutdown();
        while (!service.isTerminated()) {
            TimeUnit.SECONDS.sleep(1);
        }
    }

    private void log(String msg) {
        //System.out.println(msg);
    }

    @Test
    public void testPerformanceSbsLoginRequest() throws InterruptedException {
        Class objclass = Err.class;
        Function<String, Object> createDomainObject = (String jsonField) -> new Err(1, "123456789", "123456789", new RuntimeException("test1"));

        BuildJsonRequestUtil.compareGson_Jackson(objclass, false, createDomainObject);
        //JsonTestUtil.compareGson_Jackson(objclass, true, createDomainObject);
    }
}
