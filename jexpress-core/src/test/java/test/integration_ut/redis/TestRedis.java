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

package test.integration_ut.redis;

import org.summerboot.jexpress.api.cache.BootCache;
import org.summerboot.jexpress.integration.cache.domain.FlashSale;
import org.summerboot.jexpress.integration.cache.redis.RedisConfig;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisCluster;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.Protocol;

import java.io.File;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestRedis {

    private static final int DEFAULT_TIMEOUT = 2000;

    private static final int DEFAULT_REDIRECTIONS = 5;

    private static JedisCluster jc;
    private static JedisPool jp;

    public TestRedis() {
    }

    static RedisConfig cfg;

    @BeforeClass
    public static void setUpClass() throws Exception {
        String p = "src\\test\\java\\test\\integration\\redis\\cfg_redis.properties";
        File cfgFile = new File(p);
        System.out.println("cfgFile=" + cfgFile.getAbsolutePath());
        cfg = RedisConfig.cfg;
        cfg.load(cfgFile, true);
        System.out.println("cfg=\n" + cfg.info());

        String host = "localhost";
        int port = 6381;
        String pwd = "admin123";
        boolean clusterMode = false;
        if (clusterMode) {
            Set<HostAndPort> jedisClusterNodes = new HashSet<>();
            //Jedis Cluster will attempt to discover cluster nodes automatically
            jedisClusterNodes.add(new HostAndPort(host, port));
            jc = new JedisCluster(jedisClusterNodes, DEFAULT_TIMEOUT, DEFAULT_TIMEOUT, DEFAULT_REDIRECTIONS, pwd, null);
        } else {
            jp = new JedisPool(new JedisPoolConfig(),
                    host,
                    port,
                    Protocol.DEFAULT_TIMEOUT,
                    pwd);
        }
    }

    @AfterClass
    public static void tearDownClass() throws Exception {
        if (jc != null) {
            jc.close();
        }
        if (jp != null) {
            jp.destroy();
        }
        cfg.shutdown();
    }

    @BeforeMethod
    public void setUpMethod() throws Exception {
    }

    @AfterMethod
    public void tearDownMethod() throws Exception {
    }

    //@Test
    public void testGetValueNotFound_ReturnNull() {
        try (Jedis j1 = jp.getResource();) {
            String v = j1.get("asdfas");
            assertNull(v);
        }
    }

    //@Test
    public void testAutoRelease() {
        if (jp == null) {
            return;
        }
        for (int i = 0; i < 11; i++) {//default pool size is 8
            try (Jedis j1 = jp.getResource();) {
                logJP(jp);
            }
            System.out.println("created: " + i);
            logJP(jp);
        }
    }

    private void logJP(JedisPool p) {
        System.out.println("active=" + p.getNumActive() + ", idle=" + p.getNumIdle() + ", waiter=" + p.getNumWaiters());
    }

    //@Test
    public void testPoolResource() {
        if (jp == null) {
            return;
        }
        Jedis j1 = jp.getResource();
        Jedis j2 = jp.getResource();
        assertNotEquals(j1, j2);
        j1.set("foo", "bar");
        j1.close();
        assertEquals("bar", j2.get("foo"));
        j2.close();
    }

    private void log(String msg) {
        //System.out.println(msg);
    }

    private int groupSize = 1000;

    //@Test
    public void testThreadSafe() throws InterruptedException {
        if (jp == null) {
            return;
        }
        ExecutorService service = Executors.newCachedThreadPool();
        final CyclicBarrier cb = new CyclicBarrier(groupSize, () -> {
            System.out.println("\n\nEveryone is here, let's testThreadSafe ..." + System.currentTimeMillis() + "\n");
        });

        for (int i = 1; i <= groupSize; i++) {
            final int k = i;
            service.execute(() -> {
                String id = Thread.currentThread().getName();
                String key = "k" + k;
                String value = String.valueOf(k);
                try {
                    // 0. wait at the starting line
                    Thread.sleep((long) (Math.random() * 500));
                    log(id + " reached starting line and is waiting. There are currently " + (cb.getNumberWaiting() + 1) + " threads waiting..." + System.currentTimeMillis());
                    cb.await();

                    // 1. go!
                    log(id + " go#1 " + System.currentTimeMillis());
                    try (Jedis j1 = jp.getResource();) {
                        j1.set(key, value);
                    }
                    log(id + " reached DWA#1 and is waiting. There are currently " + (cb.getNumberWaiting() + 1) + " threads waiting..." + System.currentTimeMillis());
                    cb.await();

                    // 2. go!
                    log(id + " go#2 " + System.currentTimeMillis());
                    try (Jedis j1 = jp.getResource();) {
                        String v2 = j1.get(key);
                        assertEquals(value, v2);
                    }
                    log(id + " reached DWA#2 and is waiting. There are currently " + (cb.getNumberWaiting() + 1) + " threads waiting..." + System.currentTimeMillis());
                    cb.await();

                    // 3. go!
                    log(id + " go#3 " + System.currentTimeMillis());
                    try (Jedis j1 = jp.getResource();) {
                        j1.del(key);
                    }
                    log(id + " reached DWA#3 and is waiting. There are currently " + (cb.getNumberWaiting() + 1) + " threads waiting..." + System.currentTimeMillis());
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        }
        service.shutdown();
        while (!service.isTerminated()) {
            TimeUnit.SECONDS.sleep(1);
        }
    }

    //@Test
    public void testThreadSafe3_best_nonblocking() throws InterruptedException {
        if (jp == null) {
            return;
        }
        ExecutorService service = Executors.newCachedThreadPool();
        for (int i = 1; i <= groupSize; i++) {
            final int k = i;
            service.execute(() -> {
                String id = Thread.currentThread().getName();
                Jedis j1 = null;//jp.getResource();
                String key = "k" + k;
                String value = String.valueOf(k);
                try {
                    j1 = jp.getResource();
                    j1.set(key, value);
                    j1.close();
                    Thread.sleep((long) (Math.random() * 50));

                    j1 = jp.getResource();
                    String v2 = j1.get(key);
                    j1.close();
                    assertEquals(value, v2);
                    Thread.sleep((long) (Math.random() * 50));

                    j1 = jp.getResource();
                    j1.del(key);
                    j1.close();
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        }
        service.shutdown();
        while (!service.isTerminated()) {
            TimeUnit.SECONDS.sleep(1);
        }
    }

    //@Test
    public void testThreadSafe_blocking_eachother() throws InterruptedException {
        if (jp == null) {
            return;
        }
        ExecutorService service = Executors.newCachedThreadPool();
        for (int i = 1; i <= groupSize; i++) {
            final int k = i;
            service.execute(() -> {
                String id = Thread.currentThread().getName();
                String key = "k" + k;
                String value = String.valueOf(k);
                try {
                    try (Jedis j1 = jp.getResource();) {
                        j1.set(key, value);
                    }
                    try (Jedis j1 = jp.getResource();) {
                        String v2 = j1.get(key);
                        assertEquals(value, v2);
                    }
                    try (Jedis j1 = jp.getResource();) {
                        j1.del(key);
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        }
        service.shutdown();
        while (!service.isTerminated()) {
            TimeUnit.SECONDS.sleep(1);
        }
    }

    //@Test
    public void testThreadSafe_DistributedLock() throws InterruptedException, Exception {
        AtomicLong lockCounter = new AtomicLong(0);
        AtomicLong unlockCounter = new AtomicLong(0);

        RedisMockImpl cacheSingleton = new RedisMockImpl();
        final CyclicBarrier cb = new CyclicBarrier(groupSize, () -> {
            System.out.println("\n\nEveryone is here, let's testThreadSafe_DistributedLock ..." + System.currentTimeMillis() + "\n");
        });
        ExecutorService service = Executors.newCachedThreadPool();
        for (int i = 1; i <= groupSize; i++) {
            final int k = i;
            service.execute(() -> {
                String unlockPassword = cacheSingleton.generateUnlockPassword();
                try {
                    cb.await();
                    boolean isLocked = cacheSingleton.tryLock("mylock", unlockPassword, 600000, TimeUnit.MILLISECONDS);
                    if (isLocked) {
                        lockCounter.incrementAndGet();
                        System.out.println("locked: " + unlockPassword);
                    }
                    cb.await();
                    boolean isReleased = cacheSingleton.unlock("mylock", unlockPassword);
                    if (isReleased) {
                        unlockCounter.incrementAndGet();
                        System.out.println("released: " + unlockPassword);
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        }
        service.shutdown();
        while (!service.isTerminated()) {
            TimeUnit.SECONDS.sleep(1);
        }
        assertEquals(lockCounter.get(), 1);
        assertEquals(unlockCounter.get(), 1);
        System.out.println("unlockPassword = " + cacheSingleton.generateUnlockPassword());
        System.out.println("unlockPassword = " + cacheSingleton.generateUnlockPassword());
    }

    //@Test
    public void testFlashSale() throws InterruptedException, Exception {
        final String itemId = "book";
        Random random = new Random();
        int max = 10, min = 1, total = 10, limit = 3;

        BootCache cacheSingleton = new RedisMockImpl();
        boolean isOk = cacheSingleton.flashsaleInventoryInit(itemId, total, limit);
        assertTrue(isOk);
        cacheSingleton.flashsaleEnable(itemId, true);
        final CyclicBarrier cb = new CyclicBarrier(groupSize, () -> {
            System.out.println("\n\nEveryone is here, let's testFlashSale ..." + System.currentTimeMillis() + "\n");
        });
        ExecutorService service = Executors.newCachedThreadPool();
        for (int i = 1; i <= groupSize; i++) {
            final int k = i;
            service.execute(() -> {
                String id = Thread.currentThread().getName();
                try {
                    long orderAmount = random.nextInt(max - min + 1) + min;
                    cb.await();
                    long booked = cacheSingleton.flashsaleAcquireQuota(itemId, orderAmount);
                    if (booked > 0) {
                        assertTrue(booked <= limit);
                        System.out.println(id + " flashsale Acquired: " + booked);
                        if (booked % 2 == 0) {
                            long r = cacheSingleton.flashsaleRevokeQuota(itemId, booked);
                            System.out.println(id + " flashsale Revoked: " + r);
                        }
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        }
        service.shutdown();
        while (!service.isTerminated()) {
            TimeUnit.SECONDS.sleep(1);
        }

        FlashSale inventory = cacheSingleton.flashsaleInventoryReport(itemId);
        System.out.println(inventory);
        assertEquals(inventory.getStatus(), 1);
        assertEquals(inventory.getTotal(), total);
        //TODO assertEquals(inventory.getBooked(), total);
    }

    /// /@Test
    public void testSlidingWindowAcquireQuota() throws InterruptedException, Exception {
        final String itemId = "smsquota";
        int maxBurstPerPeriod = 5, periodSecond = 10;
        AtomicLong lockCounter = new AtomicLong(0);
        RedisMockImpl cacheSingleton = new RedisMockImpl();

        ExecutorService service = Executors.newCachedThreadPool();
        long start = System.currentTimeMillis();
        for (int i = 1; i <= groupSize; i++) {
            final int k = i;
            do {
                service.execute(() -> {
                    String id = Thread.currentThread().getName();
                    long rate = cacheSingleton.rateLimiterGetSlidingWindowRate(itemId, periodSecond);
                    if (rate <= maxBurstPerPeriod) {
                        lockCounter.incrementAndGet();
                        long ts = (System.currentTimeMillis() - start);
                        System.out.println(id + " got rate " + rate + " @ " + ts);
                    }
                });
            } while (lockCounter.get() < 10);
        }
        service.shutdown();
        while (!service.isTerminated()) {
            TimeUnit.SECONDS.sleep(1);
        }
    }

    //@Test
    public void testSlidingWindowAcquireQuotaSingleThread() throws InterruptedException, Exception {
        final String itemId = "smsquota";
        int maxBurstPerPeriod = 5, periodSecond = 10;
        AtomicLong lockCounter = new AtomicLong(0);
        RedisMockImpl cacheSingleton = new RedisMockImpl();

        long start = System.currentTimeMillis();
        for (int i = 1; i <= groupSize; i++) {
            //final int k = i;
            do {
                String id = Thread.currentThread().getName();
                int requestQuota = 1;//random.nextInt(max - min + 1) + min;
                long rate = cacheSingleton.rateLimiterGetSlidingWindowRate(itemId, periodSecond);
                if (rate <= maxBurstPerPeriod) {
                    lockCounter.incrementAndGet();
                    long ts = (System.currentTimeMillis() - start);
                    System.out.println(lockCounter.get() + " " + id + " got Quota " + requestQuota + " @ " + ts + "ms");
                } else {
                    long ts = (System.currentTimeMillis() - start);
                    System.out.println(lockCounter.get() + " " + id + " NO Quota " + requestQuota + " @ " + ts + "ms");
                }
            } while (lockCounter.get() < 10);
        }
    }
}
