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

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.LineIterator;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.annotation.config.ConfigFilename;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.lifecycle.app.AppLifecycleListener;
import org.summerboot.jexpress.boot.lifecycle.app.ShutdownCoordinator;
import org.summerboot.jexpress.security.EncryptionUtil;
import org.summerboot.jexpress.security.ssl.SslUtil;
import org.summerboot.jexpress.util.concurrent.Timeout;
import org.summerboot.jexpress.util.format.FormatterUtil;
import org.summerboot.jexpress.util.i18n.I18n;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class ConfigUtil {

    public static Path cfgRoot(String domainFolderPrefix, String domainName, String configDirName) {
//        String f = StringUtils.isBlank(runtimeDomain)
//                ? runtimeRootDirName + File.separator + configDirName
//                : runtimeRootDirName + '_' + runtimeDomain + File.separator + configDirName;
//        return new File(f).getAbsoluteFile();
        String root = StringUtils.isBlank(domainName)
                ? domainFolderPrefix
                : domainFolderPrefix + '_' + domainName;
        Path p = Paths.get(root, configDirName);
        return p.toAbsolutePath();
    }

    //    public static File getConfigFile(Path configFolder, String cfgFile) {
//        Path p = Paths.get(configFolder.toString(), cfgFile);
//        return p.toFile();
//    }
    protected static AppLifecycleListener cfgListener;

    public static void setConfigChangeListener(AppLifecycleListener listener) {
        cfgListener = listener;
    }

    public enum ConfigLoadMode {
        cli_encrypt(true, true), cli_decrypt(false, true), cli_format(true, true), app_run(true, false);

        private final boolean encryptMode;
        private final boolean cliMode;

        ConfigLoadMode(boolean encryptMode, boolean cliMode) {
            this.encryptMode = encryptMode;
            this.cliMode = cliMode;
        }

        public boolean isEncryptMode() {
            return encryptMode;
        }

        public boolean isCliMode() {
            return cliMode;
        }
    }

    public static int loadConfigs(ConfigLoadMode mode, Logger log, Locale defaultRB, Path configFolder, Map<String, JExpressConfig> configs, long userSpecifiedCfgMonitorThrottleMillis, File cfgConfigDir) throws Exception {
        // 1. load configs
        int updated = 0;
        Map<File, Runnable> cfgUpdateTasks = new HashMap<>();
        long timeoutMs = BackOffice.agent.getProcessTimeoutMilliseconds();
        String timeoutDesc = BackOffice.agent.getProcessTimeoutAlertMessage();

        if (ConfigLoadMode.cli_format == mode) {
            updated += formatConfig(Path.of("etc", "boot.conf").toFile(), BackOffice.agent);
            for (String fileName : configs.keySet()) {
                File configFile = Paths.get(configFolder.toString(), fileName).toFile();
                try (var a = Timeout.watch("loading config file " + configFile, timeoutMs).withDesc(timeoutDesc)) {
                    updated += formatConfig(configFile, configs.get(fileName));
                }
            }
            return updated;
        }

        for (String fileName : configs.keySet()) {
            File configFile = Paths.get(configFolder.toString(), fileName).toFile();
            try (var a = Timeout.watch("loading config file " + configFile, timeoutMs).withDesc(timeoutDesc)) {
                updated += loadConfig(mode, log, defaultRB, configFile, configs.get(fileName), cfgUpdateTasks, cfgConfigDir);
            }
        }
        // 2. monitor the change of config files
        if (!mode.isCliMode()) {
            ConfigurationMonitor.cfgMonitor.start(configFolder, userSpecifiedCfgMonitorThrottleMillis, cfgUpdateTasks);
        }
        return updated;
    }

    public static void createConfigFile(Class<? extends JExpressConfig> c, File cfgConfigDir, String cfgName, boolean cliMode) throws IOException {
        String configContent = BootConfig.generateTemplate(c);
//        if (StringUtils.isBlank(configContent)) {
//            return;
//        }
        ConfigFilename ir = c.getAnnotation(ConfigFilename.class);
        String fileName = ir == null ? cfgName : ir.value();
        if (cliMode) {
            fileName = fileName + ".sample";
        }

        File cfgFile = new File(cfgConfigDir, fileName).getAbsoluteFile();
        if (cliMode) {
            System.out.print("saving " + c.getName() + " to " + cfgFile);
        }
        Files.writeString(cfgFile.toPath(), configContent);
        if (cliMode) {
            System.out.println(" done!");
        }
    }

    public static int formatConfig(File targetFile, JExpressConfig cfg) throws IOException {
        File configFile = targetFile.getAbsoluteFile();
        ConfigFilename ir = (ConfigFilename) cfg.getClass().getAnnotation(ConfigFilename.class);
        if (ir != null && !ir.generateTemplate()) {
            return 0;
        }
        // Maintains insertion order (line order). Used to preserve commented-out configuration items
        final List<String> currentContentLines = Collections.unmodifiableList(Files.readAllLines(configFile.toPath()));
        // used for verify content change
        final String currentContent = Files.readString(configFile.toPath());
        final Properties currentSettings = new Properties();
        try (InputStream input = new FileInputStream(configFile)) {
            // Load the properties file
            currentSettings.load(input);
        }
        String formattedContent = BootConfig.generateTemplate(cfg.getClass(), currentSettings, currentContentLines, BootConstants.BR);
        if (Objects.equals(currentContent, formattedContent)) {
            return 0;
        }
        configFile.renameTo(Paths.get(configFile.getParent(), configFile.getName() + "_" + System.currentTimeMillis() + ".bk").toFile());
        Files.writeString(configFile.toPath(), formattedContent);
        System.out.println("Config file has been formatted: " + configFile);
        return 1;
    }

    public static int loadConfig(ConfigLoadMode mode, Logger log, Locale defaultRB, File configFile, JExpressConfig cfg, Map<File, Runnable> cfgUpdateTasks, File cfgConfigDir) throws Exception {
        if (cfg == null) {
            log.warn("null instance for {}", configFile);
            return 0;
        }
        if (!configFile.exists()) {
            if (cfgConfigDir == null || !cfgConfigDir.isDirectory() || !cfgConfigDir.canWrite()) {
                return 0;
            }
            createConfigFile(cfg.getClass(), cfgConfigDir, configFile.getName(), false);
        }
        //ConfigurationMonitor.cfgMonitor.stop();
        int updated = updatePasswords(configFile, null, mode.isEncryptMode());
        if (mode.isCliMode()) {
            System.out.println(updated + " config items have been " + (mode.isEncryptMode() ? "encrypted" : "decrypted") + " in " + configFile.getAbsolutePath());
            return updated;
        }
        cfg.load(configFile, true);
        log.debug(() -> cfg.info());
        cfgUpdateTasks.put(configFile, () -> {
            Throwable cause = null;
            try {
                // REF284-NM3: the listener is code of the application and info() serializes the config, they were outside of the try: an exception of them ended the thread that watches the config files
                if (cfgListener != null) {
                    cfgListener.onConfigChangeBefore(configFile, cfg);
                }
                log.warn(I18n.info.cfgChangedBefore.format(defaultRB, cfg.info()));
                //ConfigurationMonitor.cfgMonitor.stop();
                if (updatePasswords(configFile, null, true) > 0) {
                    ConfigurationMonitor.cfgMonitor.ignoreOwnWrite(configFile); // REF284-NM3: the file has a new version, it is the one that is loaded below
                }
                //ConfigurationMonitor.cfgMonitor.start();
                JExpressConfig temp = cfg.temp();
                if (temp != null) {
                    temp.load(configFile, false);// try it first on a temp vo to avoid bad CFG file damage the current settings
                }
                cfg.load(configFile, true);
            } catch (Throwable ex) { // REF284-NM3: it was Exception, the listener below was told that an Error was a success
                cause = ex;
                log.error(configFile, ex);
            } finally {
                log.warn(I18n.info.cfgChangedAfter.format(defaultRB, cfg.info()));
                if (cfgListener != null) {
                    cfgListener.onConfigChangedAfter(configFile, cfg, cause);
                }
            }
        });
        // REF284-R3M1: the RESOURCES phase of the shutdown of the process, after the servers drained (it was a hook of its own, that released the database, Redis and the executors of the servers while they drained)
        ShutdownCoordinator.JVM.register(ShutdownCoordinator.Phase.RESOURCES, "config " + cfg.name() + " (" + configFile.getName() + ")", timeLeftMillis -> cfg.shutdown());
        return updated;
    }

    protected StringBuilder sb = null;
    protected final String cfgFile;

    public ConfigUtil(String cfgFile) {
        this.cfgFile = cfgFile;
    }

    public void addError(String e, Throwable ex) {
        if (sb == null) {
            sb = new StringBuilder();
            sb.append("config file = ").append(cfgFile);
        }
        sb.append(BootConstants.BR).append("\t").append(e);
        if (ex != null) {
            String trace = ExceptionUtils.getStackTrace(ex);
            sb.append(BootConstants.BR).append("\t").append(trace);
        }
    }

    public String getError() {
        return sb == null ? null : sb.toString();
    }

    /**
     * @param props
     * @param key
     * @param defaultValue the default value if value is not specified in props,
     *                     null means required and no default value
     * @return
     */
    public boolean getAsBoolean(Properties props, String key, Boolean defaultValue) {
        String v = props.getProperty(key);
        if (StringUtils.isBlank(v)) {
            if (defaultValue == null) {
                addError("missing \"" + key + "\"", null);
                return false;
            } else {
                return defaultValue;
            }
        }
        try {
            return Boolean.parseBoolean(v.trim());
        } catch (RuntimeException ex) {
            addError("invalid \"" + key + "\"", ex);
            return false;
        }
    }

    /**
     * @param props
     * @param key
     * @param defaultValue the default value if value is not specified in props,
     *                     null means required and no default value
     * @return
     */
    public int getAsInt(Properties props, String key, Integer defaultValue) {
        String v = props.getProperty(key);
        if (StringUtils.isBlank(v)) {
            if (defaultValue == null) {
                addError("missing \"" + key + "\"", null);
                return Integer.MIN_VALUE;
            } else {
                return defaultValue;
            }
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (RuntimeException ex) {
            addError("invalid \"" + key + "\"", ex);
            return Integer.MIN_VALUE;
        }
    }

    /**
     * @param props
     * @param key
     * @param defaultValue the default value if value is not specified in props,
     *                     null means required and no default value
     * @return
     */
    public long getAsLong(Properties props, String key, Long defaultValue) {
        String v = props.getProperty(key);
        if (StringUtils.isBlank(v)) {
            if (defaultValue == null) {
                addError("missing \"" + key + "\"", null);
                return Long.MIN_VALUE;
            } else {
                return defaultValue;
            }
        }
        try {
            return Long.parseLong(v.trim());
        } catch (RuntimeException ex) {
            addError("invalid \"" + key + "\"", ex);
            return Long.MIN_VALUE;
        }
    }

    /**
     * @param props
     * @param key
     * @param defaultValue the default value if value is not specified in props,
     *                     null means required and no default value
     * @return
     */
    public float getAsFloat(Properties props, String key, Float defaultValue) {
        String v = props.getProperty(key);
        if (StringUtils.isBlank(v)) {
            if (defaultValue == null) {
                addError("missing \"" + key + "\"", null);
                return Float.MIN_VALUE;
            } else {
                return defaultValue;
            }
        }
        try {
            return Float.parseFloat(v.trim());
        } catch (RuntimeException ex) {
            addError("invalid \"" + key + "\"", ex);
            return Float.MIN_VALUE;
        }
    }

    /**
     * @param props
     * @param key
     * @param defaultValue the default value if value is not specified in props,
     *                     null means required and no default value
     * @return
     */
    public double getAsDouble(Properties props, String key, Double defaultValue) {
        String v = props.getProperty(key);
        if (StringUtils.isBlank(v)) {
            if (defaultValue == null) {
                addError("missing \"" + key + "\"", null);
                return Double.MIN_VALUE;
            } else {
                return defaultValue;
            }
        }
        try {
            return Double.parseDouble(v.trim());
        } catch (RuntimeException ex) {
            addError("invalid \"" + key + "\"", ex);
            return Double.MIN_VALUE;
        }
    }

    /**
     * @param props
     * @param key
     * @param defaultValue the default value if value is not specified in props,
     *                     null means required and no default value
     * @return
     */
    public String getAsString(Properties props, String key, String defaultValue) {
        String v = props.getProperty(key);
        if (StringUtils.isBlank(v)) {
            if (defaultValue == null) {
                addError("missing \"" + key + "\"", null);
                return null;
            } else {
                return defaultValue;
            }
        }
        return v.trim();
    }

    /**
     * @param props
     * @param key
     * @param defaultValue the default value if value is not specified in props,
     *                     null means required and no default value
     * @return
     */
    public String[] getAsCSV(Properties props, String key, String defaultValue) {
        String v = props.getProperty(key);
        if (StringUtils.isBlank(v)) {
            if (defaultValue == null) {
                addError("missing \"" + key + "\"", null);
                return FormatterUtil.EMPTY_STR_ARRAY;
            } else {
                try {
                    return FormatterUtil.parseCsv(defaultValue);
                } catch (RuntimeException ex) {
                    addError("invalid default CSV  of \"" + key + "\"", ex);
                }
            }
        }
        try {
            return FormatterUtil.parseCsv(v);
        } catch (RuntimeException ex) {
            addError("invalid CSV of \"" + key + "\"", ex);
        }
        return FormatterUtil.EMPTY_STR_ARRAY;
    }

    public Long[] getAsRangeLong(Properties props, String key, Set<Long> filterCodeSet) {
        String[] a = getAsCSV(props, key, null);
        if (a.length < 1) {
            return null;
        }
        Long[] ret = null;
        if (a.length == 1) {
            String r = a[0];
            String[] ra = r.split("\\s*-\\s*");
            Long filterCodeRangeFrom = Long.valueOf(ra[0]);
            Long filterCodeRangeTo = ra.length == 1
                    ? filterCodeRangeFrom
                    : Long.valueOf(ra[1]);
            if (filterCodeRangeFrom > filterCodeRangeTo) {
                addError("\"" + key + "\" " + filterCodeRangeFrom + " should be less than \"" + filterCodeRangeTo + "\"", null);
            } else {
                Long[] range = {filterCodeRangeFrom, filterCodeRangeTo};
                ret = range;
            }
        } else {
            filterCodeSet.addAll(Arrays.asList(a).stream().map(Long::valueOf).collect(Collectors.toList()));
        }
        return ret;
    }

    public Double[] getAsRangeDouble(Properties props, String key, Set<Double> filterCodeSet) {
        String[] a = getAsCSV(props, key, null);
        if (a.length < 1) {
            return null;
        }
        Double[] ret = null;
        if (a.length == 1) {
            String r = a[0];
            String[] ra = r.split("\\s*-\\s*");
            Double filterCodeRangeFrom = Double.parseDouble(ra[0]);
            Double filterCodeRangeTo = ra.length == 1
                    ? filterCodeRangeFrom
                    : Double.parseDouble(ra[1]);
            if (filterCodeRangeFrom > filterCodeRangeTo) {
                addError("\"" + key + "\" " + filterCodeRangeFrom + " should be less than \"" + filterCodeRangeTo + "\"", null);
            } else {
                Double[] range = {filterCodeRangeFrom, filterCodeRangeTo};
                ret = range;
            }
        } else {
            filterCodeSet.addAll(Arrays.asList(a).stream().map(Double::valueOf).collect(Collectors.toList()));
        }
        return ret;
    }

    public static final String ENCRYPTED_WARPER_PREFIX = "ENC";
    public static final String DECRYPTED_WARPER_PREFIX = "DEC";

    public String getAsPassword(Properties props, String key) {
        String v = props.getProperty(key);
        if (StringUtils.isBlank(v)) {
            return null;
        }
        String pwd = null;
        try {
            String value = v.trim();
            if (value.startsWith(ENCRYPTED_WARPER_PREFIX + "(") && value.endsWith(")")) {
                pwd = EncryptionUtil.decrypt(value, true);
            } else {
                addError("invalid format, expected:  \"" + key + "\"=ENC(encrypted value)", null);
            }
        } catch (Exception ex) {
            addError("invalid \"" + key + "\"", ex);
        }
        return pwd;
    }

    public static int updatePasswords(File configFile, File destFile, boolean encrypt) throws IOException, GeneralSecurityException {
        if (!configFile.exists()) {
            return 0;
        }
        int updated = 0;
        //File newFile = new File("src/test/resources/config/cfg_all3.properties");
        StringBuilder sb = new StringBuilder();
        LineIterator iterator = FileUtils.lineIterator(configFile, "UTf-8");
        while (iterator.hasNext()) {
            String line = iterator.next().trim();
            if (!line.startsWith("#")) {
                String updatedLine = FormatterUtil.updateProtectedLine(line, encrypt);
                if (updatedLine != null) {
                    line = updatedLine;
                    updated++;
                }
            }
            sb.append(line).append(BootConstants.BR);
        }

        if (updated > 0) {
            if (destFile == null) {
                destFile = configFile;
            }
            try (FileOutputStream output = new FileOutputStream(destFile); FileChannel foc = output.getChannel()) {
                foc.write(ByteBuffer.wrap(sb.toString().getBytes(StandardCharsets.UTF_8)));
            }
        }
        return updated;
    }

    public Map<String, Integer> getAsBindingAddress(Properties props, String key) {
        try {
            String v = props.getProperty(key).trim();
            if (StringUtils.isBlank(v)) {
                addError("invalid \"" + key + "\"", null);
                return null;
            }
            return FormatterUtil.parseBindingAddresss(v);
        } catch (Exception ex) {
            addError("invalid \"" + key + "\"", ex);
            return null;
        }
    }

    public KeyManagerFactory getAsKeyManagerFactory(Properties props, String configFolder, String keyFile, String storePwd, String keyAlias, String keyPwd) {
        String keyFileValue = props.getProperty(keyFile);
        if (StringUtils.isBlank(keyFileValue)) {
            return null;
        }
        String sslKeyStorePath = getFile(configFolder, keyFileValue).getAbsolutePath();
        String alias = props.getProperty(keyAlias);
        KeyManagerFactory kmf = null;
        try {
            String storePwdText = getAsPassword(props, storePwd);
            char[] pwdStore = storePwdText == null ? null : storePwdText.toCharArray();

            String keyPwdText = getAsPassword(props, keyPwd);
            char[] pwdKey = StringUtils.isBlank(alias) || keyPwdText == null ? null : keyPwdText.toCharArray();

            kmf = SslUtil.buildKeyManagerFactory(sslKeyStorePath, pwdStore, alias, pwdKey);
        } catch (Exception ex) {
            addError("Failed to load \"" + sslKeyStorePath + "\") - " + ex, ex);
        }
        return kmf;
    }

    public TrustManagerFactory getAsTrustManagerFactory(Properties props, String configFolder, String keyFile, String storePwd) {
        String trustStorePath = props.getProperty(keyFile);
        if (StringUtils.isBlank(trustStorePath)) {
            return null;
        }

        String sslKeyStorePath = getFile(configFolder, trustStorePath).getAbsolutePath();
        TrustManagerFactory tmf = null;
        try {
            String pwd = getAsPassword(props, storePwd);
            char[] pwdStore = pwd == null ? null : pwd.toCharArray();
            tmf = SslUtil.buildTrustManagerFactory(sslKeyStorePath, pwdStore);
        } catch (Exception ex) {
            addError("Failed to load \"" + sslKeyStorePath + "\") - " + ex.toString(), ex);
        }
        return tmf;
    }

    private static final DeferredLog LOG = DeferredLog.of(ConfigUtil.class);

    public File getFile(String configFolder, String filepath) {
        File file = new File(filepath);
        if (!file.isAbsolute()) {
            file = new File(configFolder + File.separator + filepath);
        }
        return file.getAbsoluteFile();
    }
}
