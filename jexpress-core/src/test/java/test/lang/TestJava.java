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

package test.lang;

import org.apache.logging.log4j.Level;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestJava {

    public TestJava() {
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
    public void testList() {
        List<Mock> result = new ArrayList();
        int[] arr = {3, 2, 1, 0, 4, 5, 9, 8, 7, 6, 2, 1, 0, -2};
        Map<Integer, List<Mock>> m = new HashMap();
        Set<Integer> s = new TreeSet();
        for (int i : arr) {
            Mock o = new Mock(i, i);
            List<Mock> l = m.get(i);
            if (l == null) {
                l = new ArrayList();
                m.put(i, l);
            }
            l.add(o);
            s.add(i);
        }
        for (int i : s) {
            result.addAll(m.get(i));
        }

        System.out.println(result);
    }

    @Test
    public void testLog4jLevel() {
        Level level = Level.DEBUG;
        assertTrue(level.isLessSpecificThan(Level.WARN));
        assertTrue(level.isLessSpecificThan(Level.DEBUG));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        level = Level.TRACE;
        assertTrue(level.isLessSpecificThan(Level.WARN));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        level = Level.TRACE;
        assertTrue(level.isLessSpecificThan(Level.TRACE));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        level = Level.TRACE;
        assertFalse(level.isMoreSpecificThan(Level.DEBUG));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        Level[] levels = Level.values();
        for (Level l : levels) {
            System.out.println(l.toString() + "=" + l.intLevel());
        }

        level = Level.ALL;
        assertTrue(level.isLessSpecificThan(Level.TRACE));
        assertFalse(level.isMoreSpecificThan(Level.TRACE));

        level = Level.TRACE;
        assertTrue(level.isLessSpecificThan(Level.TRACE));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        level = Level.DEBUG;
        assertFalse(level.isLessSpecificThan(Level.TRACE));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        level = Level.INFO;
        assertFalse(level.isLessSpecificThan(Level.TRACE));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        level = Level.WARN;
        assertFalse(level.isLessSpecificThan(Level.TRACE));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        level = Level.ERROR;
        assertFalse(level.isLessSpecificThan(Level.TRACE));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        level = Level.FATAL;
        assertFalse(level.isLessSpecificThan(Level.TRACE));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));

        level = Level.OFF;
        assertFalse(level.isLessSpecificThan(Level.TRACE));
        assertTrue(level.isMoreSpecificThan(Level.TRACE));
    }

    @Test
    public void testArrayParam() {
        String result = withArrayParam("m1");
        System.out.println(result);
        assertEquals(result, "m1");

        Object[] args = {"a", "b", "c", "d"};
        result = withArrayParam("m1", args);
        System.out.println(result);
        assertEquals(result, "m1abcd");

        Object[] args2 = new Object[0];
        result = withArrayParam("m1", args2);
        System.out.println(result);
        assertEquals(result, "m1");

        Object[] args3 = {};
        result = withArrayParam("m1", args3);
        System.out.println(result);
        assertEquals(result, "m1");
    }

    private String withArrayParam(Object obj, Object... args) {
        StringBuilder sb = new StringBuilder();
        sb.append(obj);
        for (Object arg : args) {
            sb.append(arg);
        }
        return sb.toString();
    }

    @Test
    public void testFindStringInSet() {
        String[] a = {"apple", "banana", "cherry"};
        String[] b = {"apple", "banana2", "cherry"};
        String[] c = {};
        String[] d = null;
        Set<String> s = Set.of("grape", "banana", "melon");

        boolean found = isUserSpecifieduserSpecifiedalternativeNames(s, a);
        System.out.println(found);
        assertTrue(found);

        found = isUserSpecifieduserSpecifiedalternativeNames(s, b);
        System.out.println(found);
        assertFalse(found);

        found = isUserSpecifieduserSpecifiedalternativeNames(s, c);
        System.out.println(found);
        assertFalse(found);

        found = isUserSpecifieduserSpecifiedalternativeNames(s, d);
        System.out.println(found);
        assertFalse(found);

        found = isUserSpecifieduserSpecifiedalternativeNames(new HashSet<String>(), d);
        System.out.println(found);
        assertFalse(found);
    }

    protected boolean isUserSpecifieduserSpecifiedalternativeNames(Set<String> userSpecifiedalternativeNames, String... alternativeNames) {
        String[] n = {};
        if (alternativeNames == null) {
            alternativeNames = n;
        }
        return Arrays.stream(alternativeNames).anyMatch(userSpecifiedalternativeNames::contains);
    }

    @Test
    public void aa() throws InterruptedException {
        BankAccount account = new BankAccount();

        // 使用虚拟线程（Java 21+）
        var threadFactory = Thread.ofVirtual().factory();
        List<Thread> threads = new ArrayList<>();

        for (int i = 0; i < 1000; i++) {
            Thread t = threadFactory.newThread(() -> {
                account.deposit(10);
            });
            threads.add(t);
            t.start();
        }

        // Wait for all threads to finish executing
        for (Thread t : threads) {
            t.join();
        }

        System.out.println("Final balance: " + account.getBalance());
    }
}


class BankAccount {
    private int balance = 0;

    // 加 synchronized，确保同一时间只有一个线程能访问这个方法
    public synchronized void deposit(int amount) {
        balance += amount;
    }

    public synchronized void withdraw(int amount) {
        if (balance >= amount) {
            balance -= amount;
        } else {
            System.out.println("余额不足！");
        }
    }

    public synchronized int getBalance() {
        return balance;
    }
}


class Mock {

    private final int order;
    private final String event;

    public Mock(int order, int event) {
        this.order = order;
        this.event = "" + event;
    }

    @Override
    public String toString() {
        return "Mokc{" + "order=" + order + ", event=" + event + '}';
    }

}
