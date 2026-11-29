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


import org.summerboot.jexpress.util.concurrent.ConcurrentUtil;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;


/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class ThreadTest {

    private static int size = 99;
    private static Set<Integer> NullSet = Set.of(3, 5, 33, 55);
    private static Set<Integer> ExceptionSet = Set.of(4, 6, 44, 66);

    @Test
    public void runAndGetAllResultOrderTest() {
        // 1. build tasks
        List<MyResult> myResults = new ArrayList<>(size);
        List<Callable<MyResult>> tasks = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            final int idx = i; // capture at task-creation time, not execution time
            Callable<MyResult> task = () -> myFunction(idx);
            tasks.add(task);
        }

        // 2. run and wait
        long start = System.currentTimeMillis();
        try {
            ConcurrentUtil.runAndWaitForAllResults(tasks, myResults);
        } catch (ExecutionException e) {
            e.printStackTrace();
        }
        long cost = System.currentTimeMillis() - start;

        // 3. check total time cost
        System.out.println("cost=" + cost);
        Assert.assertTrue(cost < 4000, "Total time cost should be less than 4000 ms, but was " + cost + " ms");

        // 4. check sequence of each result
        int index = 0;
        for (MyResult r : myResults) {
            final int i = index++;
            //
            if (NullSet.contains(i)) {
                Assert.assertNull(r);
            }
            if (ExceptionSet.contains(i)) {
                Assert.assertNull(r);
            }
            if (r == null) {
                System.out.println(i + "=null");
                continue;
            }
            int index2 = r.getIndex();
            System.out.println(index2);
            Assert.assertEquals(index2, i, "TicketImage at position " + i + " should have index " + i);
        }
    }

    private static MyResult myFunction(int index) throws IOException {
        try {
            TimeUnit.MILLISECONDS.sleep(10 + (long) (Math.random() * 2991)); // simulate random work 10–3000 ms
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        System.out.println("biz " + index);

        if (NullSet.contains(index)) {
            return null;
        }
        if (ExceptionSet.contains(index)) {
            throw new RuntimeException("Simulated failure for index " + index);
        }

        MyResult ret = new MyResult();
        ret.setIndex(index);
        return ret;
    }

    static class MyResult {
        private int index;

        public int getIndex() {
            return index;
        }

        public void setIndex(int index) {
            this.index = index;
        }
    }
}