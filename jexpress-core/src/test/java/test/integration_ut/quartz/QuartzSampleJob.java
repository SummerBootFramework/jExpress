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

package test.integration_ut.quartz;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.summerboot.jexpress.annotation.Scheduled;
import org.summerboot.jexpress.api.cache.AuthTokenCache;

import java.util.Date;
import java.util.concurrent.TimeUnit;

/*
    Cron Expression Generator & Explainer - Quartz
    https://www.freeformatter.com/cron-expression-generator-quartz.html
 */
//@Scheduled(cron="0 15 10 ? * 6L 2012-2015")// cron expression: Fire at 10:15am on every last Friday of every month during the years 2012, 2013, 2014 and 2015
//@Scheduled(daysOfMonth = 1, hour=2, minute=3)// monthly: every 2:03am 1st day of the month
//@Scheduled(daysOfWeek=1, hour=14, minute=15)// weekly: 2:15pm every Sunday
//@Scheduled(daysOfWeek={1, 6, 7}, hour=14, minute=15)// weekly: 2:15pm every Sunday, Friday and Saturday
//@Scheduled(hour = 14, minute = 15, second = 16)// daily: 2:15:16pm everyday
//@Scheduled(minute = 15, second = 16)// hourly: every hour at the 15th minute and the 16th second
//@Scheduled(second = 16)// minutely: every minute at the 16th second
@Scheduled(fixedRateMs = 10_000, initialDelayMs = 5_000)
// start job after 5 seconds, run job every 10 secsonds no matter how long the job takes
//@Scheduled(fixedDelayMs = 10_000, initialDelayMs = 5_000)// start job after 5 seconds, when the job finished wait 10 seconds then start it again
@Singleton
/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class QuartzSampleJob implements Job {

    @Inject
    private AuthTokenCache cache;

    @Override
    public void execute(JobExecutionContext context) throws JobExecutionException {
        String key = this.hashCode() + "@" + new Date() + ": ";
        System.out.println(key + cache);
        System.out.println(key + context.getTrigger().getDescription() + "\n\t running @" + context.getFireTime() + "\n\tnext time:" + context.getNextFireTime());
        try {
            TimeUnit.SECONDS.sleep(4);
            System.out.println(key + "sleep 4 seconds done");
        } catch (InterruptedException ex) {
            System.out.println(key + "sleep 4 seconds error: " + ex);
        }
    }
}
