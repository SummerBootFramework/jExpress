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

import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.impl.StdSchedulerFactory;
import org.summerboot.jexpress.integration.scheduling.quartz.BootJobListener;
import org.summerboot.jexpress.integration.scheduling.quartz.GuiceJobFactory;
import org.summerboot.jexpress.integration.scheduling.quartz.QuartzUtil;
import org.summerboot.jexpress.util.time.TimeUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import test.integration_ut.quartz.QuartzSampleJob;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.Calendar;
import java.util.Date;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TimeUtilTest {

    public TimeUtilTest() {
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
    public void getSecondsSinceMidnightTest() {
        Calendar c = Calendar.getInstance();
        System.out.println(c);
        long ss = TimeUtil.getSecondsSinceMidnight(c);
        long st = TimeUtil.getSecondsTillMidnight(c);
        System.out.println("ss=" + ss + ",st=" + st + ", t=" + (ss + st));
        assertEquals(ss + st, 86400);
    }

    @Test
    public void seconds2YMDHMSTest() {
        seconds2YMDHMSTestEx(4, 5, 6, 7);
        for (int day = 0; day < 3; day++) {
            for (int hour = 0; hour < 24; hour++) {
                for (int min = 0; min < 60; min++) {
                    for (int sec = 0; sec < 60; sec++) {
                        long totalSeconds = seconds2YMDHMSTestEx(day, hour, min, sec);
                        System.out.println(totalSeconds + " = " + TimeUtil.seconds2DHMSString(totalSeconds));
                    }
                }
            }
        }
    }

    private long seconds2YMDHMSTestEx(int day, int hour, int min, int sec) {
        long totalSeconds = day * 86400 + hour * 3600 + min * 60 + sec;
        int[] ymdhms = TimeUtil.seconds2DHMS(totalSeconds);
        assertEquals(ymdhms[0], sec);
        assertEquals(ymdhms[1], min);
        assertEquals(ymdhms[2], hour);
        assertEquals(ymdhms[3], day);
        return totalSeconds;
    }

    @Test
    public void toLocalDateTimeTest() {
        long utcTs = 1649428800719L;
        System.out.println("utcTs=" + utcTs);
        ZoneId zoneId = ZoneId.of("America/Toronto");
        LocalDateTime lt = TimeUtil.toLocalDateTime(utcTs, zoneId);
        System.out.println("lt.Toronto=" + lt);
        assertEquals(lt.toString(), "2022-04-08T10:40:00.719");
        zoneId = ZoneId.of("Asia/Tokyo");
        lt = TimeUtil.toLocalDateTime(utcTs, zoneId);
        System.out.println("lt.Tokyo  =" + lt);
        assertEquals(lt.toString(), "2022-04-08T23:40:00.719");
    }

    @Test
    public void testISO8601_OffsetDateTime() {
        long t = System.currentTimeMillis();
        System.out.println("now = " + t);
        OffsetDateTime dt = OffsetDateTime.now();

        //1a.use OffsetDateTime.toString()
        String ts = dt.toString();
        //1b. verify
        System.out.println("\n toString()");
        System.out.println(ts + " = " + dt.toInstant().toEpochMilli());
        OffsetDateTime dt2 = OffsetDateTime.parse(ts, DateTimeFormatter.ISO_DATE_TIME);
        System.out.println(dt2 + " = " + dt2.toInstant().toEpochMilli());
        assertEquals(dt.toInstant().toEpochMilli(), dt2.toInstant().toEpochMilli());

        //2a.0use OffsetDateTime.format(DateTimeFormatter.ISO_DATE_TIME)
        ts = dt.format(DateTimeFormatter.ISO_DATE_TIME);
        //2b.verify
        System.out.println("\n format(DateTimeFormatter.ISO_DATE_TIME)");
        System.out.println(ts + " = " + dt.toInstant().toEpochMilli());
        dt2 = OffsetDateTime.parse(ts, DateTimeFormatter.ISO_DATE_TIME);
        System.out.println(dt2 + " = " + dt2.toInstant().toEpochMilli());
        assertEquals(dt.toInstant().toEpochMilli(), dt2.toInstant().toEpochMilli());

        //3a.0use OffsetDateTime.format(DateTimeFormatter.ISO_ZONED_DATE_TIME)
        ts = dt.format(DateTimeFormatter.ISO_ZONED_DATE_TIME);
        //3b.verify
        System.out.println("\n format(DateTimeFormatter.ISO_ZONED_DATE_TIME)");
        System.out.println(ts + " = " + dt.toInstant().toEpochMilli());
        dt2 = OffsetDateTime.parse(ts, DateTimeFormatter.ISO_ZONED_DATE_TIME);
        System.out.println(dt2 + " = " + dt2.toInstant().toEpochMilli());
        assertEquals(dt.toInstant().toEpochMilli(), dt2.toInstant().toEpochMilli());

        //4a.0use customized
        DateTimeFormatter my = TimeUtil.ISO_ZONED_DATE_TIME3;
        ts = dt.format(my);
        //3b.verify
        System.out.println("\n customized");
        System.out.println(ts + " = " + dt.toInstant().toEpochMilli());
        dt2 = OffsetDateTime.parse(ts, my);
        System.out.println(dt2 + " = " + dt2.toInstant().toEpochMilli());
        assertEquals(dt.toInstant().toEpochMilli(), dt2.toInstant().toEpochMilli());

        dt2 = OffsetDateTime.parse(ts, DateTimeFormatter.ISO_DATE_TIME);
        System.out.println(dt2 + " = " + dt2.toInstant().toEpochMilli());
        assertEquals(dt.toInstant().toEpochMilli(), dt2.toInstant().toEpochMilli());

        //4. no ms
        System.out.println("\n no ms");
        ts = "2022-10-22T12:44:01-04:00";
        dt2 = OffsetDateTime.parse(ts, DateTimeFormatter.ISO_DATE_TIME);
        System.out.println(dt2.format(DateTimeFormatter.ISO_DATE_TIME) + " = " + dt2.toInstant().toEpochMilli());

        //5. no s
        System.out.println("\n no m");
        ts = "2022-10-22T12:44-04:00";
        dt2 = OffsetDateTime.parse(ts, DateTimeFormatter.ISO_DATE_TIME);
        System.out.println(dt2.format(DateTimeFormatter.ISO_DATE_TIME) + " = " + dt2.toInstant().toEpochMilli());

        ts = "2022-10-22T12:44";
        LocalDateTime dt3 = LocalDateTime.parse(ts, DateTimeFormatter.ISO_DATE_TIME);
        System.out.println(dt3.format(DateTimeFormatter.ISO_DATE_TIME) + " = " + dt3.toInstant(ZoneOffset.MAX).toEpochMilli());

        //summary
        ts = "2022-10-22T12:48:49.3497928";//
        long tsl = 1666457329349L;
        dt3 = LocalDateTime.parse(ts, DateTimeFormatter.ISO_DATE_TIME);
        assertEquals(dt3.toInstant(ZoneOffset.ofHours(-4)).toEpochMilli(), tsl);
        dt2 = OffsetDateTime.parse(ts + "-04:00", DateTimeFormatter.ISO_ZONED_DATE_TIME);
        assertEquals(dt2.toInstant().toEpochMilli(), tsl);

        dt2 = OffsetDateTime.parse(ts + "+00:00", DateTimeFormatter.ISO_ZONED_DATE_TIME);
        String s2 = dt2.format(DateTimeFormatter.ISO_ZONED_DATE_TIME);
        System.out.println("UTC=" + s2);
        dt2 = OffsetDateTime.parse(s2, DateTimeFormatter.ISO_ZONED_DATE_TIME);
        String s1 = dt2.format(DateTimeFormatter.ISO_ZONED_DATE_TIME);
        assertEquals(s1, s2);
        OffsetDateTime.parse(ts + "z", DateTimeFormatter.ISO_ZONED_DATE_TIME);
        OffsetDateTime.parse(ts + "Z", DateTimeFormatter.ISO_ZONED_DATE_TIME);
        OffsetDateTime.parse(ts + "+00", DateTimeFormatter.ISO_ZONED_DATE_TIME);
        OffsetDateTime.parse(ts + "-04", DateTimeFormatter.ISO_ZONED_DATE_TIME);

        //JDK BUG TODO: dt = OffsetDateTime.parse(ts + "-0400", DateTimeFormatter.ISO_ZONED_DATE_TIME);
        //assertEquals(dt.toInstant().toEpochMilli(), tsl);
    }

    @Test
    public void testLocalDate_2_OffsetDateTime() {
        testLocalDate_2_OffsetDateTime("1978-11-12", 0);
        testLocalDate_2_OffsetDateTime("2022-08-12", -1);
    }

    private void testLocalDate_2_OffsetDateTime(String date, int DST) {
        LocalDateTime lcdc = LocalDateTime.parse(date + "T05:00:00");
        long utcTsFromLocal = lcdc.toInstant(ZoneOffset.UTC).toEpochMilli();
        OffsetDateTime ocdc = OffsetDateTime.parse(date + "T00:00:00-05:00");
        long utcTsFromOffset = ocdc.toInstant().toEpochMilli();
        System.out.println("utcTsFromOffset=" + utcTsFromOffset);
        assertEquals(utcTsFromLocal, utcTsFromOffset);

        LocalDate ld = LocalDate.parse(date);
        OffsetDateTime od = TimeUtil.toOffsetDateTime(ld, ZoneId.of("America/Toronto"));
        System.out.println("ld=" + ld);
        System.out.println("od=" + od);
        long odTs = od.toInstant().toEpochMilli();
        System.out.println("od.ts=" + odTs);

        ZonedDateTime zd = TimeUtil.toZonedDateTime(ld, ZoneId.of("America/Toronto"));
        System.out.println("zd=" + zd);
        long zdTs = zd.toInstant().toEpochMilli();
        System.out.println("zd.ts=" + zdTs);
        assertEquals(odTs, zdTs);

        int dst = DST * 3600 * 1000;
        assertEquals(odTs, utcTsFromLocal + dst);
        assertEquals(zdTs, utcTsFromLocal + dst);
    }

    @Test
    public void testToOffsetDateTime() {
        long epochTs = System.currentTimeMillis();
        OffsetDateTime ot = TimeUtil.toOffsetDateTime(epochTs, null);
        System.out.println(epochTs + "=" + ot);

        epochTs = 1673280592181L;
        ot = TimeUtil.toOffsetDateTime(epochTs, ZoneOffset.ofHours(-5));
        String otString = ot.toString();
        System.out.println(epochTs + "=" + otString);
        assertEquals(otString, "2023-01-09T11:09:52.181-05:00");

        epochTs = 0;
        ot = TimeUtil.toOffsetDateTime(epochTs, ZoneOffset.UTC);
        otString = ot.toString();
        System.out.println(epochTs + "=" + otString);
        assertEquals(otString, "1970-01-01T00:00Z");

        epochTs = Long.MAX_VALUE;
        ot = TimeUtil.toOffsetDateTime(epochTs, ZoneOffset.UTC);
        otString = ot.toString();
        System.out.println(epochTs + "=" + otString);
        assertEquals(otString, "+292278994-08-17T07:12:55.807Z");

        epochTs = Long.MIN_VALUE;
        ot = TimeUtil.toOffsetDateTime(epochTs, ZoneOffset.UTC);
        otString = ot.toString();
        System.out.println(epochTs + "=" + otString);
        assertEquals(otString, "-292275055-05-16T16:47:04.192Z");
    }

    @Test
    public void testDSTChange() {
        long epochTsOutDST = 1678582800L * 1000;//2023-03-11T20:00-05:00

        ZoneId zoneId = ZoneId.systemDefault();
        checkDST(epochTsOutDST, zoneId);

        long epochTsInDST = epochTsOutDST + 86400 * 1000;// add 86400 seconds (24 hours)
        checkDST(epochTsInDST, zoneId);
    }

    private static void checkDST(long epochTs, ZoneId zoneId) {
        System.out.println("\nZoneId.systemDefault = " + zoneId);

        Instant instant = Instant.ofEpochMilli(epochTs);
        System.out.println("Instant = " + instant);

        ZoneRules zoneRules = zoneId.getRules();
        System.out.println("Instant.ZoneRules = " + zoneRules);

        Duration dcuration = zoneRules.getDaylightSavings(instant);
        System.out.println("Instant.ZoneRules.Duration = " + dcuration + ", sec=" + dcuration.getSeconds());
        boolean isDaylightSavings = zoneRules.isDaylightSavings(instant);
        System.out.println("Instant.ZoneRules.isDaylightSavings = " + isDaylightSavings);

        OffsetDateTime ot = TimeUtil.toOffsetDateTime(epochTs, zoneId);
        System.out.println("OffsetDateTime = " + ot);

    }

    @Test
    public void testAddDateTimeWithDST() {
        TimeZone timeZone = TimeZone.getTimeZone("America/New_York");
        TimeZone.setDefault(timeZone);
        ZoneId zoneId = ZoneId.systemDefault();
        assertEquals(zoneId.getId(), "America/New_York");

        BuildFutrueTime implEpcohDST = new BuildFutrueTimeImpl_EpochWithDST();
        testBuildFutrueTime(implEpcohDST);

//        BuildFutrueTime implOffsetDateTime = new BuildFutrueTimeImpl_OffsetDateTimePlus();
//        testBuildFutrueTime(implOffsetDateTime);
//
//        BuildFutrueTime implEpcoh = new BuildFutrueTimeImpl_EpochPlus();
//        testBuildFutrueTime(implEpcoh);
    }

    static long START_DATETIME_EPOCH_MIDNIGHT = OffsetDateTime.parse("1978-11-12T00:00:00-05:00").toEpochSecond();

    private void testBuildFutrueTime(BuildFutrueTime impl) {
        int _day = 16190;
        int hour = 14;
        int minute = 0;
        int second = 0;

        int day = _day;
        OffsetDateTime odt = impl.buildFutrueTime(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//March 11, 2023 - before DST
        assertEquals(odt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-03-11T14:00:00-05:00");
        LocalDateTime ldt = impl.buildFutrueTime2(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//March 11, 2023 - before DST
        System.out.println(ldt.format(DateTimeFormatter.ISO_DATE_TIME));
        assertEquals(ldt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-03-11T14:00:00");

        day = _day + 1;
        hour = 1;
        odt = impl.buildFutrueTime(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//1am March 12, 2023 - before DST
        assertEquals(odt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-03-12T01:00:00-05:00");
        ldt = impl.buildFutrueTime2(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//March 11, 2023 - before DST
        assertEquals(ldt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-03-12T01:00:00");

        hour = 2;
        odt = impl.buildFutrueTime(START_DATETIME_EPOCH_MIDNIGHT, day, hour, 4, second);//2:04am March 12, 2023 - in DST NOT EXIST
        assertEquals(odt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-03-12T03:04:00-04:00");
        hour = 3;
        odt = impl.buildFutrueTime(START_DATETIME_EPOCH_MIDNIGHT, day, hour, 4, second);//3:04am March 12, 2023 - before DST
        assertEquals(odt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-03-12T03:04:00-04:00");

        hour = 14;
        odt = impl.buildFutrueTime(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//March 12, 2023 - in DST
        assertEquals(odt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-03-12T14:00:00-04:00");
        ldt = impl.buildFutrueTime2(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//March 11, 2023 - before DST
        assertEquals(ldt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-03-12T14:00:00");

        day = _day + 238;
        odt = impl.buildFutrueTime(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//Nov 04, 2023 - in DST
        assertEquals(odt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-11-04T14:00:00-04:00");
        ldt = impl.buildFutrueTime2(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//March 11, 2023 - before DST
        assertEquals(ldt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-11-04T14:00:00");

        day = _day + 239;
        odt = impl.buildFutrueTime(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//Nov 05, 2023 - off DST
        assertEquals(odt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-11-05T14:00:00-05:00");
        ldt = impl.buildFutrueTime2(START_DATETIME_EPOCH_MIDNIGHT, day, hour, minute, second);//March 11, 2023 - before DST
        System.out.println(ldt.format(DateTimeFormatter.ISO_DATE_TIME));
        assertEquals(ldt.format(DateTimeFormatter.ISO_DATE_TIME), "2023-11-05T14:00:00");
    }

    interface BuildFutrueTime {

        OffsetDateTime buildFutrueTime(long startEpochSec, int day, int hour, int min, int sec);

        LocalDateTime buildFutrueTime2(long startEpochSec, int day, int hour, int min, int sec);
    }

    class BuildFutrueTimeImpl_EpochWithDST implements BuildFutrueTime {

        @Override
        public OffsetDateTime buildFutrueTime(long startEpochSec, int day, int hour, int min, int sec) {
            return TimeUtil.toZonedDateTime(ZoneId.systemDefault(), startEpochSec, day, hour, min, sec).toOffsetDateTime();
        }

        @Override
        public LocalDateTime buildFutrueTime2(long startEpochSec, int day, int hour, int min, int sec) {
            return TimeUtil.toZonedDateTime(ZoneId.systemDefault(), startEpochSec, day, hour, min, sec).toLocalDateTime();
        }
    }

    @Test
    public void testDailyJob() throws SchedulerException, InterruptedException {
        long durationMinutes = 30;
        int a = TimeUtil.toDurationHours(durationMinutes);
        assertEquals(a, 1);

        durationMinutes = 29;
        a = TimeUtil.toDurationHours(durationMinutes);
        assertEquals(a, 1);

        durationMinutes = 31;
        a = TimeUtil.toDurationHours(durationMinutes);
        assertEquals(a, 1);

        durationMinutes = 59;
        a = TimeUtil.toDurationHours(durationMinutes);
        assertEquals(a, 1);

        durationMinutes = 60;
        a = TimeUtil.toDurationHours(durationMinutes);
        assertEquals(a, 1);

        durationMinutes = 61;
        a = TimeUtil.toDurationHours(durationMinutes);
        assertEquals(a, 2);

        durationMinutes = 120;
        a = TimeUtil.toDurationHours(durationMinutes);
        assertEquals(a, 2);

        durationMinutes = 121;
        a = TimeUtil.toDurationHours(durationMinutes);
        assertEquals(a, 3);

        /*
        America/Toronto: 0 5 3 ? 3 1#2
	transition.isFuture=true
	transition.getInstant=2024-03-10T07:00:00Z
	transition.getDateTimeBefore=2024-03-10T02:00
	transition.getDateTimeAfter=2024-03-10T03:00
	transition.dstStartHour=2am
	transition.getDuration=60minutes
	transition.getOffsetBefore=-05:00
	transition.getOffsetAfter=-04:00
	transition.isGap=true
	transition.isOverlap=false
         */
        String s = TimeUtil.getAnnualCompensationForDSTGapCronExpression(ZoneId.of("America/Toronto"), 2, 5);
        assertEquals(s, "0 5 3 ? 3 1#2");

        /*
        Europe/London: 
	transition.getDateTimeBefore=2023-03-26T01:00
	transition.getDateTimeAfter=2023-03-26T02:00
	transition.dstStartHour=1am
	transition.getDuration=60minutes
	transition.getOffsetBefore=Z
	transition.getOffsetAfter=+01:00
	transition.isGap=true
	transition.isOverlap=false
         */
        s = TimeUtil.getAnnualCompensationForDSTGapCronExpression(ZoneId.of("Europe/London"), 1, 5);
        assertEquals(s, "0 5 2 ? 3 1L");

        /*
        Antarctica/Troll: 
	transition.getDateTimeBefore=2023-03-26T01:00
	transition.getDateTimeAfter=2023-03-26T03:00
	transition.dstStartHour=1am
	transition.getDuration=120minutes
	transition.getOffsetBefore=Z
	transition.getOffsetAfter=+02:00
	transition.isGap=true
	transition.isOverlap=false
         */
        s = TimeUtil.getAnnualCompensationForDSTGapCronExpression(ZoneId.of("Antarctica/Troll"), 1, 5);
        assertEquals(s, "0 5 3 ? 3 1L");

        s = TimeUtil.getAnnualCompensationForDSTGapCronExpression(ZoneId.of("Israel"), 2, 5);
        //assertEquals(s, "0 5 3 ? 3 1L-2");// TODO: pending cron syntax supports Friday before last Sunday in March at 2:00 
        assertNull(s);

        ZonedDateTime now = ZonedDateTime.now();
        for (String id : ZoneId.getAvailableZoneIds()) {
            ZoneOffsetTransition[] transitions = TimeUtil.getDSTChangeInfo(ZoneId.of(id), now);
            TimeUtil.print(transitions[0]);
        }

    }

    @Test
    public void testSwitch() {
        final int[] daysOfMonth = {1};
        final int[] dayOfWeek = {1};
        final int[] daysOfWeek = {1, 2};
        Integer hour = -1;
        Integer minute = -1;
        Integer second = -1;
        Long fixedRate = null;
        Long fixedDelay = null;
        testArgs(daysOfMonth, true, dayOfWeek, true, false, hour, false, minute, false, second, false, fixedRate, false, fixedDelay, false);
        testArgs(daysOfMonth, true, null, false, false, hour, false, minute, false, second, false, fixedRate, false, fixedDelay, false);
        testArgs(null, false, daysOfWeek, false, true, hour, false, minute, false, second, false, fixedRate, false, fixedDelay, false);

        testArgs(null, false, null, false, false, hour, false, minute, false, second, false, fixedRate, false, fixedDelay, false);

        hour = 0;
        testArgs(null, false, null, false, false, hour, true, minute, false, second, false, fixedRate, false, fixedDelay, false);

        hour = -1;
        minute = 0;
        testArgs(null, false, null, false, false, hour, false, minute, true, second, false, fixedRate, false, fixedDelay, false);

        hour = -1;
        minute = -1;
        second = 0;
        testArgs(null, false, null, false, false, hour, false, minute, false, second, true, fixedRate, false, fixedDelay, false);

        second = -1;
        fixedRate = 1L;
        fixedDelay = 1L;
        testArgs(null, false, null, false, false, hour, false, minute, false, second, false, fixedRate, true, fixedDelay, true);
    }

    private void testArgs(final int[] daysOfMonth, boolean isM, final int[] daysOfWeek, boolean isW, boolean isWs, final Integer hour, boolean isD, final Integer minute, boolean isH, final Integer second, boolean isMin,
                          final Long fixedRate, boolean isFR, final Long fixedDelay, final boolean isFD) {
        //boolean isCronJobs = cronExpressions != null && cronExpressions.length > 0;

        boolean isMonthlyJob = daysOfMonth != null && daysOfMonth.length > 0;
        boolean isWeeklyJob = daysOfWeek != null && daysOfWeek.length == 1;
        boolean isWeeklyJobs = daysOfWeek != null && daysOfWeek.length > 1;
        boolean isNotByDay = !isMonthlyJob && !isWeeklyJob && !isWeeklyJobs;

        boolean isDailyJob = isNotByDay && hour != null && hour >= 0;
        boolean isHourlyJob = isNotByDay && !isDailyJob && minute != null && minute >= 0;
        boolean isMinutelyJob = isNotByDay && !isDailyJob && !isHourlyJob && second != null && second >= 0;
        boolean isFixedRateJob = fixedRate != null && fixedRate > 0;
        boolean isFixedDelayJob = fixedDelay != null && fixedDelay > 0;

        assertEquals(isMonthlyJob, isM, "isMonthlyJob");
        assertEquals(isWeeklyJob, isW, "isWeeklyJob");
        assertEquals(isWeeklyJobs, isWs, "isWeeklyJobs");

        assertEquals(isDailyJob, isD, "isDailyJob");
        assertEquals(isHourlyJob, isH, "isHourlyJob");
        assertEquals(isMinutelyJob, isMin, "isMinutelyJob");

        assertEquals(isFixedRateJob, isFR, "isFixedRateJob");
        assertEquals(isFixedDelayJob, isFD, "isFixedDelayJob");
    }

    public static void main(String[] args) throws SchedulerException {
        Scheduler scheduler = new StdSchedulerFactory().getScheduler();
        scheduler.setJobFactory(new GuiceJobFactory(null));
        scheduler.getListenerManager().addJobListener(new BootJobListener());

        int triggers = QuartzUtil.addQuartzJob(scheduler, QuartzSampleJob.class);
        StringBuilder sb = new StringBuilder();
        sb.append("Scheduled jobs next fire time by ").append(triggers).append(" triggers: ").append(new Date());
        QuartzUtil.getNextFireTimes(scheduler, sb);
        System.out.println(sb);

        scheduler.start();
    }

    @Test
    public void testTruncatedExponentialBackoffSlots() {
        for (int i = -2; i < 10; i++) {
            double q = TimeUtil.truncatedExponentialBackoffSlots(i, 5);
            System.out.println(q);
        }
    }

    @Test
    public void testDateTimeFormatter() {
        String ts = "2024-06-30T08:45:52";
        String zone = "America/Toronto";
        Map<String, String> offsetTS1 = buildOffsetDateTimeTestData(ts, "");
        Map<String, String> offsetTS2 = buildOffsetDateTimeTestData(ts, zone);
        Map<String, String> zonedTS2 = buildZonedDateTimeTestData();

        Instant now = Instant.now();
        ZoneId zoneId = ZoneId.of(zone);
        ZonedDateTime zdt = ZonedDateTime.ofInstant(now, zoneId);
        System.out.println("ZonedDateTime=" + zdt);// ZonedDateTime=2024-08-02T11:49:39.527993800-04:00[America/Toronto]

        int error = testDateTimeFormatterEx("OffsetDateTime.parse offset data by offset formatter", offsetTS1, 1, TimeUtil.ISO8601_OFFSET_DATE_TIME);
        assertEquals(error, 0);

        error = testDateTimeFormatterEx("OffsetDateTime.parse offset data by zoned formatter", offsetTS1, 1, TimeUtil.ISO8601_ZONED_DATE_TIME);
        assertEquals(error, 0);

        error = testDateTimeFormatterEx("OffsetDateTime.parse zone data by zoned formatter, it will ignore the zone info", offsetTS2, 1, TimeUtil.ISO8601_ZONED_DATE_TIME);
        assertEquals(error, 0);

        error = testDateTimeFormatterEx("ZonedDateTime.parse zone data by zoned formatter, it will convert offset ts part to correct zoned time", zonedTS2, 2, TimeUtil.ISO8601_ZONED_DATE_TIME);
        assertEquals(error, 0);
    }

    private int testDateTimeFormatterEx(String testcaseName, Map<String, String> data, int option, DateTimeFormatter formatter) {
        StringBuilder sb = new StringBuilder();
        int error = 0;
        sb.append("\n\n").append(testcaseName).append("\n").append(formatter);

        for (String offsetDateTimeStr : data.keySet()) {
            sb.append("\n\t").append(offsetDateTimeStr).append("=");
            String expectedValue = data.get(offsetDateTimeStr);
            try {
                String parsedValue;
                if (option == 1) {
                    OffsetDateTime ofdt = OffsetDateTime.parse(offsetDateTimeStr, formatter);
                    parsedValue = ofdt.toString();
                } else {
                    ZonedDateTime ofdt = ZonedDateTime.parse(offsetDateTimeStr, formatter);
                    parsedValue = ofdt.toString();
                }
                if (parsedValue.equals(expectedValue)) {
                    sb.append(parsedValue);
                } else {
                    error++;
                    sb.append("Expected: ").append(expectedValue).append(", but got: ").append(parsedValue);
                }
            } catch (Exception ex) {
                if (expectedValue.equals("error")) {
                    sb.append("[EXPECTED]");
                } else {
                    error++;
                    sb.append("[ERROR]");
                }
                sb.append(ex.getMessage());
            }
        }

        sb.append("\n error=").append(error);
        System.out.println(sb);
        return error;
    }


    private Map<String, String> buildOffsetDateTimeTestData(String ts, String zoneIn) {
        if (ts == null) {
            ts = "2024-06-30T08:45:52";
        }

        if (!zoneIn.equals("")) {
            zoneIn = "[" + zoneIn + "]";// from "America/Toronto" to "[America/Toronto]"
        }
        final String zoneOut = "";
        Map<String, String> data = new TreeMap<>();
        data.put(ts + "-4" + zoneIn, ts + "-04:00" + zoneOut);
        data.put(ts + "+4" + zoneIn, ts + "+04:00" + zoneOut);
        data.put(ts + "-0" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "+0" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "-04" + zoneIn, ts + "-04:00" + zoneOut);
        data.put(ts + "+04" + zoneIn, ts + "+04:00" + zoneOut);
        data.put(ts + "-00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "+00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "-4:00" + zoneIn, ts + "-04:00" + zoneOut);
        data.put(ts + "+4:00" + zoneIn, ts + "+04:00" + zoneOut);
        data.put(ts + "-0:00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "+0:00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "-04:00" + zoneIn, ts + "-04:00" + zoneOut);
        data.put(ts + "+04:00" + zoneIn, ts + "+04:00" + zoneOut);
        data.put(ts + "-00:00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "+00:00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "-0400" + zoneIn, ts + "-04:00" + zoneOut);
        data.put(ts + "+0400" + zoneIn, ts + "+04:00" + zoneOut);
        data.put(ts + "-0000" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "+0000" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "-400" + zoneIn, ts + "-04:00" + zoneOut);
        data.put(ts + "+400" + zoneIn, ts + "+04:00" + zoneOut);
        data.put(ts + "-000" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "+000" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "-04:03:02" + zoneIn, ts + "-04:03:02" + zoneOut);
        data.put(ts + "+04:03:02" + zoneIn, ts + "+04:03:02" + zoneOut);
        data.put(ts + "-00:00:00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "+00:00:00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "-040302" + zoneIn, ts + "-04:03:02" + zoneOut);
        data.put(ts + "+040302" + zoneIn, ts + "+04:03:02" + zoneOut);
        data.put(ts + "-000000" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "+000000" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "-4:03:02" + zoneIn, ts + "-04:03:02" + zoneOut);
        data.put(ts + "+4:03:02" + zoneIn, ts + "+04:03:02" + zoneOut);
        data.put(ts + "-0:00:00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "+0:00:00" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "Z" + zoneIn, ts + "Z" + zoneOut);
        data.put(ts + "" + zoneIn, "error");
        return Map.copyOf(data);
    }


    private String buildTs(String date, String hour, String minutesecond) {
        return date + "T" + hour + ":" + minutesecond;
    }

    private Map<String, String> buildZonedDateTimeTestData() {
        String date = "2024-06-30";
        String hour = "08";
        String minutesecond = "45:52";
        String ts = buildTs(date, hour, minutesecond);
        String zoneIn = "America/Toronto", zoneOut = "America/Toronto";

        if (!zoneIn.equals("")) {
            zoneIn = "[" + zoneIn + "]";// from "America/Toronto" to "[America/Toronto]"
        }
        if (!zoneOut.equals("")) {
            zoneOut = "[" + zoneOut + "]";// from "America/Toronto" to "[America/Toronto]"
        }
        final String offset = "-04:00";
        Map<String, String> data = new TreeMap<>();
        data.put(ts + "-4" + zoneIn, ts + offset + zoneOut);
        data.put(ts + "+4" + zoneIn, buildTs(date, "00", minutesecond) + offset + zoneOut);
        data.put(ts + "-0" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "+0" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "-04" + zoneIn, ts + offset + zoneOut);
        data.put(ts + "+04" + zoneIn, buildTs(date, "00", minutesecond) + offset + zoneOut);
        data.put(ts + "-00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "+00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "-4:00" + zoneIn, ts + offset + zoneOut);
        data.put(ts + "+4:00" + zoneIn, buildTs(date, "00", minutesecond) + offset + zoneOut);
        data.put(ts + "-0:00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "+0:00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "-04:00" + zoneIn, ts + offset + zoneOut);
        data.put(ts + "+04:00" + zoneIn, buildTs(date, "00", minutesecond) + offset + zoneOut);
        data.put(ts + "-00:00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "+00:00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "-0400" + zoneIn, ts + offset + zoneOut);
        data.put(ts + "+0400" + zoneIn, buildTs(date, "00", minutesecond) + offset + zoneOut);
        data.put(ts + "-0000" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "+0000" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "-400" + zoneIn, ts + offset + zoneOut);
        data.put(ts + "+400" + zoneIn, buildTs(date, "00", minutesecond) + offset + zoneOut);
        data.put(ts + "-000" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "+000" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "-04:03:02" + zoneIn, buildTs(date, "08", "48:54") + offset + zoneOut);
        data.put(ts + "+04:03:02" + zoneIn, buildTs(date, "00", "42:50") + offset + zoneOut);
        data.put(ts + "-00:00:00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "+00:00:00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "-040302" + zoneIn, buildTs(date, "08", "48:54") + offset + zoneOut);
        data.put(ts + "+040302" + zoneIn, buildTs(date, "00", "42:50") + offset + zoneOut);
        data.put(ts + "-000000" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "+000000" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "-4:03:02" + zoneIn, buildTs(date, "08", "48:54") + offset + zoneOut);
        data.put(ts + "+4:03:02" + zoneIn, buildTs(date, "00", "42:50") + offset + zoneOut);
        data.put(ts + "-0:00:00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "+0:00:00" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "Z" + zoneIn, buildTs(date, "04", minutesecond) + offset + zoneOut);
        data.put(ts + "" + zoneIn, ts + offset + zoneOut);
        return Map.copyOf(data);
    }
}
