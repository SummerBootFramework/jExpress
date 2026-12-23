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
package org.summerboot.jexpress.boot.config;

import java.io.File;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public interface JExpressConfig {

    File getCfgFile();

    String info();

    String name();

    /**
     * @return null - disable reload
     */
    JExpressConfig temp();

    void load(File cfgFile, boolean isReal) throws Exception;

    /**
     * REF284-5: releases what the configuration holds (a thread pool, a connection pool). It is called when the JVM exits (the hook that {@code ConfigUtil.loadConfig} registers for every configuration), and for an
     * instance that was only loaded to check a file ({@code BootConfig.load(file, false)}). A configuration that holds nothing does not override it.
     */
    default void shutdown() {
    }
}
