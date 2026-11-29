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

import org.summerboot.jexpress.infra.netty.util.AbortPolicyWithReport;
import org.summerboot.jexpress.util.concurrent.EmptyBlockingQueue;
import org.summerboot.jexpress.util.concurrent.NamedDefaultThreadFactory;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;

import java.util.Scanner;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestThreadPoolExecutor {

    public TestThreadPoolExecutor() {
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


    //@Test
    public void testS() throws InterruptedException {
        main("1", "1", "0", "10", "false", "false", "10", "10");
    }

    public static void main(String... args) throws InterruptedException {
        int core = Integer.parseInt(args[0]);// 1
        int max = Integer.parseInt(args[1]);// 1
        int queue = Integer.parseInt(args[2]);// 0;
        long keepAliveSec = Integer.parseInt(args[3]);// 10;
        boolean allowCoreThreadTimeOut = Boolean.parseBoolean(args[4]);// false;
        boolean useVirtualThread = Boolean.parseBoolean(args[5]);// false;
        final long waitSec = Long.parseLong(args[6]);// 10;
        int taskAmount = Integer.parseInt(args[7]);// 10;
        testThread(core, max, queue, keepAliveSec, allowCoreThreadTimeOut, useVirtualThread, waitSec, taskAmount);
    }

    public static void testThread(int core, int max, int queue, long keepAliveSec, boolean allowCoreThreadTimeOut, boolean useVirtualThread, long waitSec, int taskAmount) throws InterruptedException {
        BlockingQueue<Runnable> bq = queue > 0 ? new LinkedBlockingQueue<>(queue) : new EmptyBlockingQueue();
        ThreadPoolExecutor tpe = new ThreadPoolExecutor(core, max, keepAliveSec, TimeUnit.SECONDS, bq, NamedDefaultThreadFactory.build("AAA", useVirtualThread), new AbortPolicyWithReport("TestThreadExecutor"));
        tpe.allowCoreThreadTimeOut(allowCoreThreadTimeOut);
        final long startTs = System.currentTimeMillis();

        int check = 0;
        do {
            check++;
            TimeUnit.SECONDS.sleep(1);
            System.out.println(getTs(startTs) + "checking " + tpe);
        } while (check < 5);
        System.out.print("Enter to continue:");
        Scanner in = new Scanner(System.in);
        String s = in.nextLine();

        for (int i = 0; i < taskAmount; i++) {
            final int k = i;
            Runnable asyncTask = () -> {
                System.out.println(getTs(startTs) + "running: task" + k + " - " + System.currentTimeMillis());
                long lastExecutedTs = AL.getAndSet(System.currentTimeMillis());
                long elapsedTime = System.currentTimeMillis() - lastExecutedTs;
                try {
                    TimeUnit.SECONDS.sleep(waitSec);
                } catch (InterruptedException ex) {
                }
                System.out.println(getTs(startTs) + "done: task" + k + " - " + System.currentTimeMillis());
            };
            //if (tpe.getActiveCount() < 1) {
            try {
                System.out.println(getTs(startTs) + "before: task" + k + " - " + tpe);
                tpe.execute(asyncTask);
                System.out.println(getTs(startTs) + "after: task" + k + " - " + tpe);
            } catch (RejectedExecutionException ex) {
                System.out.println(getTs(startTs) + "Rejected task" + i + " - " + ex);
            }
//            } else {
//                System.out.println("Skipped#" + i);
//            }
        }

        //tpe.shutdown(); task-1 will be NOT be executed due to shutdown while in queue
        check = 0;
        while (tpe.getActiveCount() > 0) {
            check++;
            TimeUnit.SECONDS.sleep(1);
            System.out.println(getTs(startTs) + "checking " + tpe);
        }
        tpe.shutdownNow();
    }

    private static AtomicLong AL = new AtomicLong(0);

    private static String getTs(long startTs) {
        return "[" + (System.currentTimeMillis() - startTs) / 1000 + "] ";
    }

    /*
[1] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 0]
[2] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 0]
[3] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 0]
[4] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 0]
[5] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 0]
[5] before: task0 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 0]
[5] after: task0 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 1, queued tasks = 0, completed tasks = 0]
[5] before: task1 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 1, queued tasks = 0, completed tasks = 0]
[5] after: task1 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 1, queued tasks = 1, completed tasks = 0]
[5] before: task2 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 1, queued tasks = 1, completed tasks = 0]
[5] after: task2 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 1, queued tasks = 2, completed tasks = 0]
[5] before: task3 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 1, queued tasks = 2, completed tasks = 0]
[5] after: task3 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 1, queued tasks = 3, completed tasks = 0]
[5] before: task4 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 1, queued tasks = 3, completed tasks = 0]
[5] after: task4 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 3, completed tasks = 0]
[5] before: task5 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 3, completed tasks = 0]
[5] running: task0 - 1734459320354
[5] running: task4 - 1734459320367
[5] Rejected task5 - java.util.concurrent.RejectedExecutionException: TestThreadExecutor[ Pool Size=2 (queue=3, active=2, core=1, max=2, largest=2), Task=5 (completed: 0), Executor status:(isShutdown:false, isTerminated:false, isTerminating:false)]
[5] before: task6 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 3, completed tasks = 0]
[5] Rejected task6 - java.util.concurrent.RejectedExecutionException: TestThreadExecutor[ Pool Size=2 (queue=3, active=2, core=1, max=2, largest=2), Task=5 (completed: 0), Executor status:(isShutdown:false, isTerminated:false, isTerminating:false)]
[5] before: task7 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 3, completed tasks = 0]
[5] Rejected task7 - java.util.concurrent.RejectedExecutionException: TestThreadExecutor[ Pool Size=2 (queue=3, active=2, core=1, max=2, largest=2), Task=5 (completed: 0), Executor status:(isShutdown:false, isTerminated:false, isTerminating:false)]
[5] before: task8 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 3, completed tasks = 0]
[5] Rejected task8 - java.util.concurrent.RejectedExecutionException: TestThreadExecutor[ Pool Size=2 (queue=3, active=2, core=1, max=2, largest=2), Task=5 (completed: 0), Executor status:(isShutdown:false, isTerminated:false, isTerminating:false)]
[5] before: task9 - java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 3, completed tasks = 0]
[5] Rejected task9 - java.util.concurrent.RejectedExecutionException: TestThreadExecutor[ Pool Size=2 (queue=3, active=2, core=1, max=2, largest=2), Task=5 (completed: 0), Executor status:(isShutdown:false, isTerminated:false, isTerminating:false)]
[6] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 3, completed tasks = 0]
[7] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 3, completed tasks = 0]
[8] done: task0 - 1734459323377
[8] running: task1 - 1734459323377
[8] done: task4 - 1734459323378
[8] running: task2 - 1734459323378
[8] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 1, completed tasks = 2]
[9] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 1, completed tasks = 2]
[10] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 2, queued tasks = 1, completed tasks = 2]
[11] done: task1 - 1734459326389
[11] running: task3 - 1734459326390
[11] done: task2 - 1734459326390
[11] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 1, queued tasks = 0, completed tasks = 4]
[12] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 2, active threads = 1, queued tasks = 0, completed tasks = 4]
[13] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 1, queued tasks = 0, completed tasks = 4]
[14] done: task3 - 1734459329399
[14] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 0, queued tasks = 0, completed tasks = 5]
[15] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 1, active threads = 0, queued tasks = 0, completed tasks = 5]
[16] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
[17] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
[18] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
[19] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
[20] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
[21] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
[22] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
[23] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
[24] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
[25] checking java.util.concurrent.ThreadPoolExecutor@4aa83f4f[Running, pool size = 0, active threads = 0, queued tasks = 0, completed tasks = 5]
     */
}
