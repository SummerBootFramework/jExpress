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

import com.fasterxml.jackson.core.JsonProcessingException;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.summerboot.jexpress.util.time.TimeUtil.TimeDto;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

import static org.testng.Assert.assertEquals;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestJSON_ISO8601DateTime {

    public TestJSON_ISO8601DateTime() {
    }

    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}
    @BeforeClass
    public static void setUpClass() throws Exception {
        BeanUtil.init(TimeZone.getTimeZone("UTC"), true, false, false, true, true, true);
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
    public void testISO8601() throws JsonProcessingException {
        DateTimeFormatter DTF = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        System.out.println("LocalDateTime.now=" + LocalDateTime.now());
        System.out.println("LocalDateTime.now.format=" + DTF.format(LocalDateTime.now()));
        System.out.println("OffsetDateTime.now=" + OffsetDateTime.now());
        System.out.println("OffsetDateTime.now.format=" + DTF.format(OffsetDateTime.now()));
        System.out.println("Timestamp.now=" + Timestamp.valueOf(LocalDateTime.now()));

        String json = "{\"timestamp\":\"1923-04-30T15:34:56Z\",\"localDateTime\":\"1923-04-30T15:34:56Z\",\"offsetDateTime\":\"1923-04-30T15:34:56Z\"}";
        testISO8601(json);

        json = "{\"timestamp\":\"1923-04-30T15:34:56.001+00:00\",\"localDateTime\":\"1923-04-30T15:34:56.002Z\",\"offsetDateTime\":\"1923-04-30T15:34:56.003+00:00\"}";
        testISO8601(json);
    }

    @Test
    public void testXMLWithLocalDate() throws JsonProcessingException {
        List<LocalDateTime> ret = new ArrayList();
        ret.add(LocalDateTime.MIN);
        ret.add(LocalDateTime.now());
        ret.add(LocalDateTime.MAX);
        String xml = BeanUtil.toXML(ret);
        System.out.println("xml=" + xml);
    }

    private void testISO8601(String json) throws JsonProcessingException {
        TimeDto d = BeanUtil.fromJson(json, TimeDto.class);

        LocalDateTime ldt = d.getLocalDateTime();
        System.out.println("LocalDateTime=" + ldt);
        assertEquals(ldt.getYear(), 1923);
        assertEquals(ldt.getMonthValue(), 4);
        assertEquals(ldt.getDayOfMonth(), 30);
        assertEquals(ldt.getHour(), 15);
        assertEquals(ldt.getMinute(), 34);
        assertEquals(ldt.getSecond(), 56);

        Timestamp ts = d.getTimestamp();
        System.out.println("Timestamp=" + ts);

        OffsetDateTime odt = d.getOffsetDateTime();
        System.out.println("OffsetDateTime=" + odt);
        assertEquals(odt.getYear(), 1923);
        assertEquals(odt.getMonthValue(), 4);
        assertEquals(odt.getDayOfMonth(), 30);
        assertEquals(odt.getHour(), 15);
        assertEquals(odt.getMinute(), 34);
        assertEquals(odt.getSecond(), 56);

        String j = BeanUtil.toJson(d);
        System.out.println("json=" + j);
    }

    @Test
    public void testTimeZone() throws JsonProcessingException {
        String json = "{\"timestamp\":\"1923-04-30T15:34:56.001+00:00\",\"localDateTime\":\"1923-04-30T15:34:56.002Z\",\"offsetDateTime\":\"1923-04-30T15:34:56.003-10:00\"}";
        TimeDto d = BeanUtil.fromJson(json, TimeDto.class);

        LocalDateTime ldt = d.getLocalDateTime();
        System.out.println("LocalDateTime=" + ldt);//1923-04-30T15:34:56.002
        assertEquals(ldt.getYear(), 1923);
        assertEquals(ldt.getMonthValue(), 4);
        assertEquals(ldt.getDayOfMonth(), 30);
        assertEquals(ldt.getHour(), 15);
        assertEquals(ldt.getMinute(), 34);
        assertEquals(ldt.getSecond(), 56);

        Timestamp ts = d.getTimestamp();
        System.out.println("Timestamp=" + ts);//1923-04-30 11:34:56.001

        OffsetDateTime odt = d.getOffsetDateTime();
        System.out.println("OffsetDateTime=" + odt);//1923-05-01T01:34:56.003Z
        assertEquals(odt.getYear(), 1923);
        assertEquals(odt.getMonthValue(), 5);
        assertEquals(odt.getDayOfMonth(), 1);
        assertEquals(odt.getHour(), 1);
        assertEquals(odt.getMinute(), 34);
        assertEquals(odt.getSecond(), 56);
    }

    @Test
    public void testDST() throws JsonProcessingException {
        long epochTsInDST = 1667658485503L; //  2022-11-05T10:28:05.503-04:00
        String expectedInDSTJson_UTC = "{\"zoneId\":\"America/Toronto\",\"epochTs\":1667658485503,\"timestamp\":\"2022-11-05T14:28:05.503Z\",\"localDateTime\":\"2022-11-05T10:28:05.503\",\"offsetDateTime\":\"2022-11-05T14:28:05.503Z\",\"zonedDateTime\":\"2022-11-05T14:28:05.503Z\"}";
        String expectedInDSTJson_Toronto = "{\"zoneId\":\"America/Toronto\",\"epochTs\":1667658485503,\"timestamp\":\"2022-11-05T10:28:05.503-04:00\",\"localDateTime\":\"2022-11-05T10:28:05.503\",\"offsetDateTime\":\"2022-11-05T10:28:05.503-04:00\",\"zonedDateTime\":\"2022-11-05T10:28:05.503-04:00\"}";
        long epochTsOutDST = epochTsInDST + 86400 * 1000; // 2022-11-06T09:28:05.503-05:00
        String expectedOutDSTJson_UTC = "{\"zoneId\":\"America/Toronto\",\"epochTs\":1667744885503,\"timestamp\":\"2022-11-06T14:28:05.503Z\",\"localDateTime\":\"2022-11-06T09:28:05.503\",\"offsetDateTime\":\"2022-11-06T14:28:05.503Z\",\"zonedDateTime\":\"2022-11-06T14:28:05.503Z\"}";
        String expectedOutDSTJson_Toronto = "{\"zoneId\":\"America/Toronto\",\"epochTs\":1667744885503,\"timestamp\":\"2022-11-06T09:28:05.503-05:00\",\"localDateTime\":\"2022-11-06T09:28:05.503\",\"offsetDateTime\":\"2022-11-06T09:28:05.503-05:00\",\"zonedDateTime\":\"2022-11-06T09:28:05.503-05:00\"}";

        TimeDto inDST = new TimeDto(epochTsInDST, "America/Toronto");
        String inDSTJson = BeanUtil.toJson(inDST, false, true);
        System.out.println(inDSTJson);
        assertEquals(inDSTJson, expectedInDSTJson_UTC);

        TimeDto outDST = new TimeDto(epochTsOutDST, "America/Toronto");
        String outDSTJson = BeanUtil.toJson(outDST, false, true);
        System.out.println(outDSTJson);
        assertEquals(outDSTJson, expectedOutDSTJson_UTC);

        ZonedDateTime zonedDateTime1 = ZonedDateTime.parse("2022-11-05T10:28:05.503-04:00", DateTimeFormatter.ISO_ZONED_DATE_TIME);
        System.out.println(zonedDateTime1);
        assertEquals(zonedDateTime1.toInstant().toEpochMilli(), epochTsInDST);
        ZonedDateTime zonedDateTime2 = ZonedDateTime.parse("2022-11-06T09:28:05.503-05:00", DateTimeFormatter.ISO_ZONED_DATE_TIME);
        System.out.println(zonedDateTime2);
        assertEquals(zonedDateTime2.toInstant().toEpochMilli(), epochTsOutDST);

        TimeZone toronto = TimeZone.getTimeZone("America/Toronto");
        TimeZone sysDefault = TimeZone.getDefault();
        BeanUtil.JSONMapper = BeanUtil.buildJsonMapper(toronto, false, false, false, false, true).build();
        inDSTJson = BeanUtil.toJson(inDST, false, true);
        System.out.println(inDSTJson);
        assertEquals(inDSTJson, expectedInDSTJson_Toronto);

        outDSTJson = BeanUtil.toJson(outDST, false, true);
        System.out.println(outDSTJson);
        assertEquals(outDSTJson, expectedOutDSTJson_Toronto);

        /*
{
   "zoneId":"America/Toronto",
   "epochTs":1667658485503,
   "timestamp":"2022-11-05T14:28:05.503+00:00",
   "localDateTime":"2022-11-05T10:28:05.503",
   "offsetDateTime":"2022-11-05T10:28:05.503-04:00",
   "zonedDateTime":"2022-11-05T10:28:05.503-04:00"
}
{
   "zoneId":"America/Toronto",
   "epochTs":1667744885503,
   "timestamp":"2022-11-06T14:28:05.503+00:00",
   "localDateTime":"2022-11-06T09:28:05.503",
   "offsetDateTime":"2022-11-06T09:28:05.503-05:00",
   "zonedDateTime":"2022-11-06T09:28:05.503-05:00"
}
         */
    }
}
