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
package org.summerboot.jexpress.infra.netty.util;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.util.concurrent.LogRateLimiter;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class AbortPolicyWithReport extends ThreadPoolExecutor.AbortPolicy {

    protected static final Logger log = LogManager.getLogger(AbortPolicyWithReport.class.getName());

    protected final String threadName;

    // REF284-C2: the pool that is full rejects every task above its limit, one log line per second is enough to tell (a flood must not become a log flood)
    protected final LogRateLimiter logLimiter = new LogRateLimiter(1, TimeUnit.SECONDS);

    public AbortPolicyWithReport(String threadName) {
        this.threadName = threadName;
    }

    @Override
    public void rejectedExecution(Runnable r, ThreadPoolExecutor tpe) {
        // getActiveCount(), getTaskCount() and getCompletedTaskCount() visit every worker under the lock of the pool (up to the max size of it): only for the one log line per second
        long held = logLimiter.tryAcquire();
        if (held >= 0) {
            String msg = threadName + "[ Pool Size=" + tpe.getPoolSize() + " (queue=" + tpe.getQueue().size() + ", active=" + tpe.getActiveCount() + ", core=" + tpe.getCorePoolSize() + ", max=" + tpe.getMaximumPoolSize() + ", largest=" + tpe.getLargestPoolSize()
                    + "), Task=" + tpe.getTaskCount() + " (completed: " + tpe.getCompletedTaskCount() + "), Executor status:(isShutdown:" + tpe.isShutdown() + ", isTerminated:" + tpe.isTerminated() + ", isTerminating:" + tpe.isTerminating() + ")]";
            log.warn(held == 0 ? msg : msg + " (" + held + " more tasks were rejected since the last report)");
        }
        throw new RejectedExecutionException(threadName + " rejected a task: max=" + tpe.getMaximumPoolSize() + ", isShutdown=" + tpe.isShutdown());
    }
}

