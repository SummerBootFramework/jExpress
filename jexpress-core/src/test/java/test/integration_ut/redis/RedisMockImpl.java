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

import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.integration.cache.redis.BootCacheRedisImpl;

import java.util.List;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class RedisMockImpl extends BootCacheRedisImpl {

    @Override
    protected void onNoticeRedisDown(String info, Throwable ex) {
        System.out.println("onNoticeRedisDown: " + info);
        ex.printStackTrace();
    }

    @Override
    protected void onNoticeAutoFailover(String info, String newNode) {
        System.out.println("onNoticeAutoFailover: " + info + "\n new node=" + newNode);
    }

    public String getValue(String key) {
        final Holder<String> holder = new Holder<>(null);
        super.execute(true, jedis -> {
            String v = jedis.get(key);
            holder.value(v);
        });
        return holder.value();
    }

    @Override
    public List<Err> ping(Object... params) {
        return null;
    }
}
