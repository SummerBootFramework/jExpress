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
package org.summerboot.jexpress.integration.jpa.config;

import jakarta.persistence.EntityManager;
import org.apache.logging.log4j.LogManager;
import org.hibernate.cfg.Environment;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.util.format.FormatterUtil;
import org.summerboot.jexpress.util.reflect.ReflectionUtil;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public abstract class JpaConfig extends BootConfig {
    protected final Map<String, Object> settings = new HashMap<>();
    protected final List<Class<?>> entityClasses = new ArrayList<>();

    public Map<String, Object> getSettings() {
        return settings;
    }

    public List<Class<?>> getEntityClasses() {
        return entityClasses;
    }

    /**
     * REF284-R3C1: an instance that is loaded with {@code isReal == false} only checks the file (the reload of {@code ConfigUtil} tries the file on a temporary instance first): the SessionFactory that it built, and
     * its connection pool, are closed when the check is done, as {@code BootConfig.load(File, boolean)} does for the other configurations. This method overrides that one, and it kept them open: a SessionFactory
     * and a connection pool for every reload of the file
     *
     * @param cfgFile the file
     * @param isReal  false: a temporary instance that checks the file
     * @throws IOException when the file cannot be read
     */
    @Override
    public void load(File cfgFile, boolean isReal) throws IOException {
        try {
            load(cfgFile);
        } finally {
            if (!isReal) {
                shutdown();
            }
        }
    }

    /**
     * @param cfgFile
     * @param packages in which contains the @Entity classes
     * @throws IOException
     */
    public void load(File cfgFile, String... packages) throws IOException {
        if (logger == null) {
            logger = LogManager.getLogger(getClass());
        }
        this.cfgFile = cfgFile.getAbsoluteFile();

        props.clear(); // REF284-R3C1: a key that was removed from the file was still in the settings after a reload
        try (InputStream is = new FileInputStream(cfgFile);) {
            props.load(is);
        }
        if (!cfgFile.canRead() || props.isEmpty()) {
            throw new IOException("Failed to load DB config file " + cfgFile);
        }

        ConfigUtil helper = new ConfigUtil(this.cfgFile.getAbsolutePath());
        Set<Object> keys = props.keySet();
        settings.clear();
        keys.forEach((key) -> {
            String name = key.toString();
            //if (name.startsWith("hibernate.")) {
            settings.put(name, props.getProperty(name));
            //}
        });

        if (props.get(Environment.JAKARTA_JDBC_PASSWORD) != null) {
            settings.put(Environment.JAKARTA_JDBC_PASSWORD, helper.getAsPassword(props, Environment.JAKARTA_JDBC_PASSWORD));
        } /*else if (props.get(Environment.PASS) != null) {
            settings.put(Environment.PASS, helper.getAsPassword(props, Environment.PASS));
        }*/

        String error = helper.getError();
        if (error != null) {
            throw new IllegalArgumentException(error);
        }
        //scan @Entity
        //settings.put(Environment.LOADED_CLASSES, entityClasses);
        Set<String> packageSet = new HashSet<>();
        packageSet.addAll(Set.of(packages));
        Set<String> configuredPackageSet = BackOffice.agent.getRootPackageNames();
        if (configuredPackageSet != null && !configuredPackageSet.isEmpty()) {
            packageSet.addAll(configuredPackageSet);
        }
        String csvPackageNames = props.getProperty(Environment.LOADED_CLASSES, "");
        scanAnnotation_Entity(csvPackageNames, packageSet);

        buildEntityManagerFactory();
    }

    protected void scanAnnotation_Entity(String csvPackageNames, Set<String> packageSet) {
        logger.debug("_rootPackageNames={}", csvPackageNames);
        String[] rootPackageNames = FormatterUtil.parseCsv(csvPackageNames);
        List<String> rootPackageNameList = new ArrayList<>();
        rootPackageNameList.addAll(Arrays.asList(rootPackageNames));
        rootPackageNameList.addAll(List.copyOf(packageSet));
        rootPackageNameList = rootPackageNameList.stream()
                .distinct()
                .collect(Collectors.toList());
        rootPackageNameList.removeAll(Collections.singleton(""));
        rootPackageNameList.removeAll(Collections.singleton(null));
        logger.debug("rootPackageNameList:{}", rootPackageNameList);
        entityClasses.clear();
        Set<Class<?>> tempEntityClasses = ReflectionUtil.getAllImplementationsByAnnotation(jakarta.persistence.Entity.class, false, rootPackageNameList);
        entityClasses.addAll(tempEntityClasses);
    }

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws Exception {
    }

    protected abstract void buildEntityManagerFactory();

    public abstract EntityManager em();
}
