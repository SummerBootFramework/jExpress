/*
 *
 *  * Copyright 2005-2026 Du Law Office - jExpress, The Summer Boot Framework Project
 *  *
 *  * Licensed under the Apache License, Version 2.0 (the "License");
 *  * you may not use this file except in compliance with the License.
 *  * You may obtain a copy of the License at
 *  *
 *  *     https://apache.org
 *  *
 *  * Unless required by applicable law or agreed to in writing, software
 *  * distributed under the License is distributed on an "AS IS" BASIS,
 *  * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  * See the License for the specific language governing permissions and
 *  * limitations under the License.
 *  *
 *
 */

package org.summerboot.jexpress.boot.config;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * REF283-17: a logger for classes that are used while the configs are loading.
 * <p>
 * Log4j must not be initialized that early (it breaks the logging setup of the application), so the messages are queued
 * and the real logger is created only when {@link #enableAll()} is called by {@link BootConfig} after the config is loaded.
 * After that the messages are logged directly. At most {@link #MAX_PENDING} messages are kept per instance.
 */
public final class DeferredLog {

    private static final int MAX_PENDING = 1000;
    private static final List<DeferredLog> INSTANCES = new CopyOnWriteArrayList<>();
    private static volatile boolean enabled;

    private final Class<?> owner;
    private final ConcurrentLinkedQueue<Consumer<Logger>> pending = new ConcurrentLinkedQueue<>();
    private volatile Logger logger;

    private DeferredLog(Class<?> owner) {
        this.owner = owner;
    }

    public static DeferredLog of(Class<?> owner) {
        DeferredLog ret = new DeferredLog(owner);
        INSTANCES.add(ret);
        if (enabled) {
            ret.enable();
        }
        return ret;
    }

    /**
     * Creates the real loggers and logs the queued messages in order.
     */
    public static void enableAll() {
        enabled = true;
        for (DeferredLog l : INSTANCES) {
            l.enable();
        }
    }

    private synchronized void enable() {
        if (logger == null) {
            logger = LogManager.getLogger(owner);
        }
        Consumer<Logger> action;
        while ((action = pending.poll()) != null) {
            action.accept(logger);
        }
    }

    private void submit(Consumer<Logger> action) {
        Logger l = logger;
        if (l != null) {
            action.accept(l);
        } else if (pending.size() < MAX_PENDING) {
            pending.add(action);
        }
    }

    public void warn(String message, Object... params) {
        submit(l -> l.warn(message, params));
    }

    public void info(String message, Object... params) {
        submit(l -> l.info(message, params));
    }

    public void info(Supplier<String> message) {
        submit(l -> l.info(message));
    }

    public void error(String message, Throwable ex) {
        submit(l -> l.error(message, ex));
    }

    public void debug(Object message) {
        submit(l -> l.debug(message));
    }

    public boolean isDebugEnabled() {
        Logger l = logger;
        return l != null && l.isDebugEnabled();
    }
}
