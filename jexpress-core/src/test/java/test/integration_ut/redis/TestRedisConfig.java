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

import org.summerboot.jexpress.integration.cache.redis.RedisConfig;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

import java.io.File;

import static org.testng.Assert.assertEquals;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestRedisConfig {

    public TestRedisConfig() {
    }

    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}

    static RedisConfig cfg;

    @BeforeClass
    public static void setUpClass() throws Exception {
        cfg = RedisConfig.cfg;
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

    public static void main(String[] args) throws Exception {
        String p = "src\\test\\java\\test\\integration\\redis\\cfg_redis.properties";
        //manualTest_Failover(p);
        manualTest_autoFailover(p);
    }

    //@Test Manual Test autoFailover
    public static void manualTest_Failover(String p) throws Exception {
        // https://copdips.com/2018/11/creating-multiple-redis-instance-services-on-windows.html
        // > redis-server --service-install redis.windows.conf --service-name redis_6381 --port 6381

        //String p = "src\\test\\java\\test\\integration\\redis\\cfg_redis.properties";
        File cfgFile = new File(p);
        System.out.println("cfgFile=" + cfgFile.getAbsolutePath());
        cfg.load(cfgFile, true);
        System.out.println("cfg=\n" + cfg.info());

        //1. all 3 running, make 6379 primary, (6381,6382>del primary)
        String newnode = cfg.autoFailover(null);
        System.out.println(newnode);//localhost:6379
        assertEquals(newnode, "localhost:6379");

        //2, stop 6379
        newnode = cfg.autoFailover(null);
        System.out.println(newnode);//localhost:6381
        assertEquals(newnode, "localhost:6381");

        //3. do nothing
        newnode = cfg.autoFailover(null);
        System.out.println(newnode);//localhost:6381
        assertEquals(newnode, "localhost:6381");

        //4. start 6379
        newnode = cfg.autoFailover(null);
        System.out.println(newnode);//localhost:6381
        assertEquals(newnode, "localhost:6381");

        //5. stop 6381 and 6382
        newnode = cfg.autoFailover(null);
        System.out.println(newnode);//localhost:6379
        assertEquals(newnode, "localhost:6379");

        //6. stop 6379, start 6382
        newnode = cfg.autoFailover(null);
        System.out.println(newnode);//localhost:6382
        assertEquals(newnode, "localhost:6382");

        //7. stop 6381, 6382, start 6379
        newnode = cfg.autoFailover(null);
        System.out.println(newnode);//localhost:6379
        assertEquals(newnode, "localhost:6379");
    }

    public static void manualTest_autoFailover(String p) throws Exception {

        File cfgFile = new File(p);
        System.out.println("cfgFile=" + cfgFile.getAbsolutePath());
        cfg.load(cfgFile, true);
        System.out.println("cfg=\n" + cfg.info());

        RedisMockImpl redisCache = new RedisMockImpl();
        String key = "foo", value = null;

        //1. all 3 running, make 6381 primary, (6382,6383>del primary)
        value = redisCache.getValue(key);
        System.out.println("1. 6381=" + value);//6381

        //2, stop 6381
        try {
            value = redisCache.getValue(key);
            System.out.println("2. 6382=" + value);//6382
        } catch (Exception ex) {
            System.out.println("2. 6382=" + ex);
        }

        //3. do nothing
        try {
            value = redisCache.getValue(key);
            System.out.println("3. 6382=" + value);//6382
        } catch (Exception ex) {
            System.out.println("3. 6382=" + ex);
        }

        //4. start 6381
        try {
            value = redisCache.getValue(key);
            System.out.println("4. 6382=" + value);//6382
        } catch (Exception ex) {
            System.out.println("4. 6382=" + ex);
        }

        //5. stop 6382 and 6383
        try {
            value = redisCache.getValue(key);
            System.out.println("5. 6381=" + value);//6381
        } catch (Exception ex) {
            System.out.println("5. 6381=" + ex);
        }

        //6. stop 6381, start 6383
        try {
            value = redisCache.getValue(key);
            System.out.println("6. 6383=" + value);//6383
        } catch (Exception ex) {
            System.out.println("6. 6383=" + ex);
        }

        //7. stop 6382, 6383, start 6381
        try {
            value = redisCache.getValue(key);
            System.out.println("7. 6381=" + value);//6381
        } catch (Exception ex) {
            System.out.println("7. 6381=" + ex);
        }

    }

    @Test
    public void testredisURL() {
        String url = "arbitrary_usrname:password@host:6380";
        String[] fields = url.split("\\:");
        //String user = fields[0];
        String[] f2 = fields[1].split("\\@");
        String user = fields[0];
        String pwd = f2[0];
        int port = Integer.parseInt(fields[2]);
        String host = f2[1];
        assertEquals("arbitrary_usrname", user);
        assertEquals("password", pwd);
        assertEquals("host", host);
        assertEquals(6380, port);
    }

    @Test
    public void testredisURL_no_pwd() {
        String url = "arbitrary_usrname:@host:6380";
        String[] fields = url.split("\\:");
        //String user = fields[0];
        String[] f2 = fields[1].split("\\@");
        String user = fields[0];
        String pwd = f2[0];
        int port = Integer.parseInt(fields[2]);
        String host = f2[1];
        assertEquals("arbitrary_usrname", user);
        assertEquals("", pwd);
        assertEquals("host", host);
        assertEquals(6380, port);
    }
}
