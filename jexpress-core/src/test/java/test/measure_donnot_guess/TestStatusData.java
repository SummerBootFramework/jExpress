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
import org.summerboot.jexpress.infra.metrics.IoStatusData;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestStatusData {

    public TestStatusData() {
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
    public void hello() throws InterruptedException, JsonProcessingException {

        long hps = 234;
        long tps = 70000;
        int active = 3542;
        int queue = 2342;
        long totalHit = 2000000;
        long pingHit = 2;
        long bizHit = totalHit - pingHit;
        long totalChannel = 2000000;
        long totalChannelActive = 2000000;
        long pool = 4096;
        int core = 4096;
        long max = 4096;
        long largest = 4096;
        long task = 2000000;
        long completed = 2000000;
//                    log.debug(() -> "HPS=" + hps + ", TPS=" + tps + ", total.hit=" + totalHit + ", total.chn=" + totalChannel + ", total.chn.active=" + totalChannelActive
//                            + ", Executor[ task=" + task + ", completed=" + completed + ", queue=" + queue + ", active=" + active + ", pool=" + pool + ", core=" + core + ", max=" + max + ", largest=" + largest
//                            + "), Executor status:(isShutdown=" + tpe.isShutdown() + ", isTerminated=" + tpe.isTerminated() + ", isTerminating=" + tpe.isTerminating() + ")]");
        int load = 3000;

        for (int k = 0; k < 10; k++) {
            long start = System.currentTimeMillis();
            for (int i = 0; i < load; i++) {
                hps++;
                tps++;
                active++;
                queue++;
                totalHit++;
                totalChannel++;
                totalChannelActive++;
                pool = 4096;
                core = 4096;
                max = 4096;
                largest = 4096;
                task++;
                completed++;
                String a = "hps=" + hps + ", tps=" + tps + ", totalHit=" + totalHit + ", totalChannel=" + totalChannel + ", totalChannelActive=" + totalChannelActive + ", task=" + task + ", completed=" + completed + ", queue=" + queue + ", active=" + active + ", pool=" + pool + ", core=" + core + ", max=" + max + ", largest=" + largest;
            }
            long end = System.currentTimeMillis();
            System.out.println("string=" + (end - start));
            //TimeUnit.SECONDS.sleep(2);

            start = System.currentTimeMillis();
            for (int i = 0; i < load; i++) {
                hps++;
                tps++;
                active++;
                queue++;
                totalHit++;
                totalChannel++;
                totalChannelActive++;
                pool = 4096;
                core = 4096;
                max = 4096;
                largest = 4096;
                task++;
                completed++;
                IoStatusData data = new IoStatusData(hps, tps, totalHit, pingHit, bizHit, totalChannel, totalChannelActive, task, completed, queue, active, pool, core, max, largest);
                String a = data.toString();
            }
            end = System.currentTimeMillis();
            System.out.println("data=" + (end - start));

            start = System.currentTimeMillis();
            for (int i = 0; i < load; i++) {
                hps++;
                tps++;
                active++;
                queue++;
                totalHit++;
                totalChannel++;
                totalChannelActive++;
                pool = 4096;
                core = 4096;
                max = 4096;
                largest = 4096;
                task++;
                completed++;
                IoStatusData data = new IoStatusData(hps, tps, totalHit, pingHit, bizHit, totalChannel, totalChannelActive, task, completed, queue, active, pool, core, max, largest);
                String a = BeanUtil.toJson(data);
            }
            end = System.currentTimeMillis();
            System.out.println("gson=" + (end - start) + "\n");

            //TimeUnit.SECONDS.sleep(2);
        }
    }
}
