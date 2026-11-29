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

import org.summerboot.jexpress.util.lang.BeanUtil;
import org.summerboot.jexpress.util.strategy.BackoffStrategy;
import org.testng.annotations.Test;

import java.util.concurrent.TimeUnit;

import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class BackoffStrategyTest {
    @Test
    public void testBackoffStrategy() {
        TimeUnit timeUnit = TimeUnit.SECONDS;
        // 1. 创建指数策略 (factor 传 2.0 代表翻倍)
        BackoffStrategy exp = new BackoffStrategy(
                BackoffStrategy.Strategy.EXPONENTIAL, 1000, 2.0, 60000, 50, 0
        );

        // 2. 创建线性策略 (factor 传 5000 代表每次增加 5 秒)
        BackoffStrategy lin = new BackoffStrategy(
                BackoffStrategy.Strategy.LINEAR, timeUnit, 1, 5, 60, 50, 0.0
        );

        BackoffStrategy linProd = new BackoffStrategy(BackoffStrategy.Strategy.LINEAR, TimeUnit.MINUTES, 30, 5, 60, 0, 0.05);

        String jsonExp = BeanUtil.toJson(exp);
        String jsonLin = BeanUtil.toJson(lin);
        String jsonlinProd = BeanUtil.toJson(linProd);
        System.out.println("jsonExp=" + jsonExp);
        System.out.println("jsonLin" + jsonLin);
        System.out.println("jsonlinProd" + jsonlinProd);
        BackoffStrategy exp2 = BeanUtil.fromJson(jsonExp, BackoffStrategy.class);
        BackoffStrategy lin2 = BeanUtil.fromJson(jsonLin, BackoffStrategy.class);
        boolean isEqualExp = exp.equals(exp2);
        boolean isEqualLin = lin.equals(lin2);
        System.out.println("isEqualExp=" + isEqualExp + ", isEqualLin=" + isEqualLin);
        assertTrue(isEqualExp);
        assertTrue(isEqualLin);

        long ms = 1;//000;
        TimeUnit targetTimeUnit = null;//TimeUnit.SECONDS;
        for (int i = 0; i < 10; i++) {
            long expDelay = exp.calculateDelayByAttempt(i, targetTimeUnit);
            long expDelay2 = exp.calculateDelayByPrevDelay(expDelay);
            long linDelay = lin.calculateDelayByAttempt(i, targetTimeUnit);
            long linDelay2 = lin.calculateDelayByPrevDelay(linDelay);
            long linDelayProd = linProd.calculateDelayByAttempt(i, TimeUnit.MINUTES);
            System.out.println("指数延迟prod " + i + ": " + (linDelayProd)); //
            System.out.println("指数延迟 " + i + ": " + (expDelay / ms)); // 约 4000ms
            System.out.println("指数延迟 " + i + ": " + (expDelay2 / ms)); // 约 4000ms
            System.out.println("线性延迟 " + i + ": " + (linDelay / ms)); // 约 11000ms
            System.out.println("线性延迟 " + i + ": " + (linDelay2 / ms) + "\n"); // 约 110
        }

        System.out.println(TimeUnit.MILLISECONDS.toDays(TimeUnit.HOURS.toMillis(47)));
    }
}
