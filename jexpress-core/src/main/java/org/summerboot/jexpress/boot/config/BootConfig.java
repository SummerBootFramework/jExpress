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

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonAutoDetect.Visibility;
import com.fasterxml.jackson.annotation.JsonIgnore;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigFilename;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.infra.netty.util.AbortPolicyWithReport;
import org.summerboot.jexpress.security.EncryptionUtil;
import org.summerboot.jexpress.security.ssl.SslUtil;
import org.summerboot.jexpress.util.concurrent.BoundedVirtualThreadExecutor;
import org.summerboot.jexpress.util.concurrent.EmptyBlockingQueue;
import org.summerboot.jexpress.util.concurrent.NamedDefaultThreadFactory;
import org.summerboot.jexpress.util.lang.BeanUtil;
import org.summerboot.jexpress.util.reflect.ReflectionUtil;
import org.summerboot.jexpress.util.runtime.ApplicationUtil;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.summerboot.jexpress.boot.config.ConfigUtil.ENCRYPTED_WARPER_PREFIX;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
@JsonAutoDetect(fieldVisibility = Visibility.ANY)
public abstract class BootConfig implements JExpressConfig {

    protected static final Map<Class, JExpressConfig> cache = new HashMap<>();

    protected static final String DEFAULT_DEC_VALUE = "DEC(changeit)";

    protected static final String DESC_KMF_SERVER = "Path to key store file. Required when TLS protocol is not blank or not empty";
    protected static final String DESC_TMF_SERVER = "Path to trust store file. Two-Way SSL (Client-Auth required) when specified, otherwise One-Way SSL (Client-Auth not required)";

    // REF283-5: TLSv1.3 only by default, TLSv1.2 cannot negotiate the post-quantum hybrid key exchange (ML-KEM)
    protected static final String DESC_TLS_PROTOCOL = "Default and recommended: " + SslUtil.DEFAULT_PROTOCOL + ". Use plaintext socket no SSL/TLS when specified as blank. "
            + "Adding TLSv1.2 (CSV, legacy compatibility only) allows downgrade and disables post-quantum hybrid key exchange (ML-KEM) for those peers.";

    protected static final String DESC_KMF_CLIENT = "Path to key store file. Use JDK default keystore when not specified";
    protected static final String DESC_TMF_CLIENT = "Path to trust store file. Use JDK default truststore when not specified";
    public static final String DESC_PLAINPWD = "plain text inside this DEC() will be automatically encrypted by app root password when the application starts or is running";
    protected static final String FILENAME_KEYSTORE = "keystore.p12";
    protected static final String FILENAME_SRC_TRUSTSTORE = "truststore.p12";

    public static <T extends JExpressConfig> T instance(Class<T> implclass) {
        JExpressConfig instance = cache.get(implclass);
        if (instance != null) {
            //return (T) instance;
            return implclass.cast(instance);
        }
        try {
            Constructor<T> cons = implclass.getDeclaredConstructor();
            cons.setAccessible(true);
            T ret = (T) cons.newInstance();
            //cache.put(subclass, ret); - done by ret.Constructor --> registerSingleton()
            //return ret;// - discard the new instance, return the cached singleton
            //return (T) cache.get(implclass);
            return implclass.cast(cache.get(implclass));
        } catch (Exception ex) {
            throw new RuntimeException("Failed to instance " + implclass, ex);
        }
    }

    @JsonIgnore
    protected Logger logger;

    @JsonIgnore
    private DeferredLog deferredLog; // REF283-17

    protected boolean generateTemplate = false;

    @JsonIgnore // REF284-NM4: the raw keys and values of the file (the ENC ciphertexts, and the keys that no field wraps) are not in info(): it is in the logs and in the e-mails of a reload
    protected final Properties props = new Properties();

    @JsonIgnore // REF284-NM4: the same properties, they were in info() twice, as "props" and as "properties"
    public Properties getProperties() {
        return props;
    }

    protected BootConfig() {
        registerSingleton();
    }

    protected void registerSingleton() {
        Class key = this.getClass();
        if (cache.containsKey(key)) {
            //throw new FindException("No a singleton: " + key.getName());
            return;
        }
        cache.put(key, this);
    }

    @Override
    public JExpressConfig temp() {
        BootConfig ret = null;
        Class c = this.getClass();
        try {
            Constructor<? extends BootConfig> cons = c.getDeclaredConstructor();
            cons.setAccessible(true);
            ret = (BootConfig) cons.newInstance();
        } catch (NoSuchMethodException | SecurityException | InstantiationException | IllegalAccessException |
                 IllegalArgumentException | InvocationTargetException ex) {
            if (logger == null) {
                logger = LogManager.getLogger(getClass());
            }
            logger.warn("failed to create temp " + c.getName(), ex);
        }
        return ret;
    }

    protected File cfgFile;
    protected String configName = getClass().getSimpleName();

    //public BootConfig(){}
//    public BootConfig(String configName) {
//        this.configName = configName;
//        if (StringUtils.isBlank(configName)) {
//            this.configName = getClass().getSimpleName();
//        }
//    }
    @Override
    public String name() {
        return configName;
    }

    @Override
    public File getCfgFile() {
        return cfgFile;
    }

    @Override
    public String info() {
        try {
            return BeanUtil.toJson(this, true, false);
        } catch (RuntimeException ex) { // REF284-NM3: the text is for the logs and the e-mails of a reload: a config that can not be shown must not fail the reload (RedisConfig.info() does the same)
            return getClass().getSimpleName() + ": the config can not be shown: " + ex;
        }
    }

    protected void createIfNotExist(String srcFileName, String destFileName) {
        if (cfgFile == null || !generateTemplate) {
            return;
        }
        String location = cfgFile.getParentFile().getAbsolutePath();
        ClassLoader classLoader = this.getClass().getClassLoader();
        ApplicationUtil.createIfNotExist(location, classLoader, srcFileName, destFileName);
    }

    protected void resetToDefault() throws Exception {
        resetToNull();
        reset();
    }

    protected void resetToNull() throws IllegalAccessException {
        Class c = this.getClass();
        List<Field> fields = ReflectionUtil.getDeclaredAndSuperClassesFields(c);
        for (Field field : fields) {
            Config cfgAnnotation = field.getAnnotation(Config.class);
            if (cfgAnnotation == null) {
                continue;
            }
            field.setAccessible(true);
            //field.set(this, null);
            Object nullValue = ReflectionUtil.toStandardJavaType(null, false, field.getType(), false, false, null);
            field.set(this, nullValue);
        }
    }

    protected void reset() throws Exception {
    }

    protected void preLoad(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws Exception {
    }

    /**
     * Load config settings with @Config, supported Java types:
     * <pre>{@code
     * 1. T, K: enum, String, boolean/Boolean, byte/Byte, char/short/Short, int/Integer,
     * long/Long, float/Float, double/Double, BigDecimal, URI, URL, Path, File
     * 2. <T>[] array
     * 3. Immutable Set<T>
     * 4. Immutable List<T>
     * 5. Immutable Map<T, K>
     * 6. KeyManagerFactory
     * 7. TrustManagerFactory
     * }</pre>
     *
     * @param cfgFile
     * @param isReal
     * @throws FileNotFoundException
     * @throws IOException
     */
    @Override
    public void load(File cfgFile, boolean isReal) throws IOException {
        String configFolder = cfgFile.getParent();
        this.cfgFile = cfgFile.getAbsoluteFile();
        if (configName == null) {
            configName = cfgFile.getName();
        }
        //props = new Properties();
        props.clear();
        try (InputStream is = new FileInputStream(cfgFile); InputStreamReader isr = new InputStreamReader(is, StandardCharsets.UTF_8);) {
            props.load(isr);
        }
        ConfigUtil helper = new ConfigUtil(this.cfgFile.getAbsolutePath());
        try {
            resetToDefault();
            preLoad(cfgFile, isReal, helper, props);
        } catch (Exception ex) {
            ex.printStackTrace();
            helper.addError("failed to preLoad configs:" + ex, ex);
        }

        Class c = this.getClass();
        List<Field> fields = ReflectionUtil.getDeclaredAndSuperClassesFields(c);
        boolean autoDecrypt = true;
        for (Field field : fields) {
            try {
                this.loadField(field, configFolder, helper, props, autoDecrypt);
            } catch (NullPointerException ex) {
                ex.printStackTrace();
            } catch (Exception ex) {
                String key = field.getAnnotation(Config.class).key();
                Class expectedType = field.getType();
                helper.addError("invalid \"" + key + "\" - " + expectedType + ", error=" + ex, ex);
            }
        }

        // 3. more
        try {
            loadCustomizedConfigs(cfgFile, isReal, helper, props);
        } catch (Exception ex) {
            ex.printStackTrace();
            helper.addError("failed to init customized configs:" + ex, ex);
        } finally {
            if (!isReal) {
                shutdown();
            }
        }

        String error = helper.getError();
        if (error != null) {
            throw new IllegalArgumentException(error);
            //logger.fatal(error);
            //System.exit(BootErrorCode.RTO_CFG_LOAD_ERROR);
        }
        if (isReal && logger == null) {
            logger = LogManager.getLogger(getClass());
        }
    }

    /**
     * REF283-17: the logging is initialized by SummerSingularity.initLogger, any log call before it breaks the logging,
     * so use this (not logger) from loadCustomizedConfigs: the message is logged once the logging is initialized.
     */
    protected void warnAfterLoad(String message, Object... params) {
        deferredLog().warn(message, params);
    }

    /**
     * REF284-R3Minor4: the same as {@link #warnAfterLoad}, at the info level
     */
    protected void infoAfterLoad(String message, Object... params) {
        deferredLog().info(message, params);
    }

    /**
     * REF284-R3Minor4: the same as {@link #warnAfterLoad}, at the debug level
     */
    protected void debugAfterLoad(Object message) {
        deferredLog().debug(message);
    }

    private DeferredLog deferredLog() {
        if (deferredLog == null) {
            deferredLog = DeferredLog.of(getClass());
        }
        return deferredLog;
    }

    protected abstract void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws Exception;

    protected void loadField(Field field, String configFolder, ConfigUtil helper, Properties props, boolean autoDecrypt) throws IllegalAccessException {
        Config cfgAnnotation = field.getAnnotation(Config.class);
        if (cfgAnnotation == null) {
            return;
        }
        final String annotationKey = cfgAnnotation.key();
        String valueInCfgFile = props.getProperty(annotationKey);
        field.setAccessible(true);
        if (StringUtils.isBlank(valueInCfgFile)) {
            if (cfgAnnotation.required()) {// 1. no cfg value, but required
                helper.addError("missing \"" + annotationKey + "\"", null);
                return;
            }
            boolean isSpecifiedInCfgFile = props.containsKey(annotationKey);
            if (isSpecifiedInCfgFile) {// 2. empty cfg value as null 
                Object nullValue = ReflectionUtil.toStandardJavaType(null, false, field.getType(), false, false, null);
                field.set(this, nullValue);
                return;
            } else {
                String annotationDefaultValue = cfgAnnotation.defaultValue();
                boolean hasDefaultValue = StringUtils.isNotBlank(annotationDefaultValue);
                if (hasDefaultValue) {// 3. no cfg item, use annotationDefaultValue
                    valueInCfgFile = annotationDefaultValue;
                } else {// 4. no cfg item, no annotationDefaultValue, use class field default value
//                    Object nullValue = ReflectionUtil.toStandardJavaType(null, false, field.getType(), false, false, null);
//                    field.set(this, nullValue);
                    return;
                }
            }
        }

        // 5. override default field value with cfg value
        Config.Validate validate = cfgAnnotation.validate();
        boolean isEncrypted = validate.equals(Config.Validate.Encrypted);
        if (isEncrypted) {
            if (valueInCfgFile.startsWith(ENCRYPTED_WARPER_PREFIX + "(") && valueInCfgFile.endsWith(")")) {
                try {
                    valueInCfgFile = EncryptionUtil.decrypt(valueInCfgFile, true);
                } catch (GeneralSecurityException ex) {
                    throw new IllegalArgumentException("Failed to decrypt", ex);
                }
            } else {
                helper.addError("invalid \"" + annotationKey + "\" - require encrypted format, missing warpper: ENC(encrypted value)", null);
                return;
            }
        }
        boolean isEmailRecipients = validate.equals(Config.Validate.EmailRecipients);

        Class fieldClass = field.getType();
        if (fieldClass.equals(KeyManagerFactory.class)) {
            String key_storeFile = annotationKey;
            String key_storePwd = cfgAnnotation.StorePwdKey();
            String key_keyAlias = cfgAnnotation.AliasKey();
            String key_keyPwd = cfgAnnotation.AliasPwdKey();
            KeyManagerFactory kmf = helper.getAsKeyManagerFactory(props, configFolder,
                    key_storeFile, key_storePwd, key_keyAlias, key_keyPwd);
            field.set(this, kmf);
        } else if (fieldClass.equals(TrustManagerFactory.class)) {
            String key_storeFile = annotationKey;
            String key_storePwd = cfgAnnotation.StorePwdKey();
            TrustManagerFactory tmf = helper.getAsTrustManagerFactory(props, configFolder,
                    key_storeFile, key_storePwd);
            field.set(this, tmf);
        } else {
            if (valueInCfgFile != null && (fieldClass.equals(File.class) || fieldClass.equals(Path.class))) {
                File file = new File(valueInCfgFile);
                if (!file.isAbsolute()) {
                    valueInCfgFile = configFolder + File.separator + valueInCfgFile;
                }
            }
            String collectionDelimiter = cfgAnnotation.collectionDelimiter();
            ReflectionUtil.loadField(this, field, valueInCfgFile, autoDecrypt, isEmailRecipients, collectionDelimiter);
        }
    }

    protected String updateFilePath(File domainDir, String fileName) {
        if (StringUtils.isBlank(fileName)) {
            return fileName;
        }
        if (fileName.startsWith(File.separator)) {
            return new File(fileName).getAbsolutePath();
        } else {
            return new File(domainDir.getAbsolutePath() + File.separator + fileName).getAbsolutePath();
        }
    }

    public void updateConfigFile(Map<String, String> updatedCfgs) throws IOException {
        if (updatedCfgs == null || updatedCfgs.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        String BR = BootConstants.BR;
        try (Stream<String> lines = Files.lines(cfgFile.toPath())) {
            lines.forEach(line -> {
                if (!line.startsWith("#")) {
                    int i = line.indexOf("=");
                    if (i > 0) {
                        String key = line.substring(0, i).trim();
                        if (updatedCfgs.containsKey(key)) {
                            line = key + "=" + updatedCfgs.get(key);
                        }
                    }
                }
                sb.append(line).append(BR);
            });
        }

        try (FileOutputStream output = new FileOutputStream(cfgFile); FileChannel foc = output.getChannel();) {
            foc.write(ByteBuffer.wrap(sb.toString().getBytes(StandardCharsets.UTF_8)));
        }
    }

    public static String generateTemplate(Class configClass) {
        return generateTemplate(configClass, null, BootConstants.BR);
    }

    public static String generateTemplate(Class configClass, Properties currentConfig) {
        return generateTemplate(configClass, currentConfig, BootConstants.BR);
    }

    public static String generateTemplate(Class configClass, String BR) {
        return generateTemplate(configClass, null, BR);
    }

    public static String generateTemplate(Class configClass, Properties currentConfig, String BR) {
        return generateTemplate(configClass, currentConfig, null, BR);
    }

    public static String generateTemplate(Class configClass, Properties currentConfig, List<String> currentContentLines, String BR) {
        /*final Map<String, String> configMap;
        if (currentContentLines == null) {
            configMap = Map.of();
        } else {
            configMap = currentContentLines.stream()
                    .filter(line -> line.contains("="))
                    .collect(Collectors.toMap(
                            line -> line.split("=")[0].trim(), // Key
                            line -> line.split("=")[1].trim(), // Value
                            (existing, replacement) -> existing // 遇到重复Key保留第一个
                    ));
        }*/

        Object objectInstance = null;
        if (JExpressConfig.class.isAssignableFrom(configClass)) {
            objectInstance = instance(configClass);
        }
        if (objectInstance == null) {
            try {
                Constructor cons = configClass.getDeclaredConstructor();
                cons.setAccessible(true);
                objectInstance = cons.newInstance();
            } catch (Exception ex) {
                ex.printStackTrace();
            }
        }

        String namespace = "";
        ConfigFilename ir = (ConfigFilename) configClass.getAnnotation(ConfigFilename.class);
        if (ir != null) {
            namespace = ir.namespace();
        }
        if (!namespace.isBlank()) {
            namespace += ".";
        }

        List<Field> configItems = ReflectionUtil.getDeclaredAndSuperClassesFields(configClass, true);
        boolean hasConfig = false;
        StringBuilder sb = new StringBuilder();
        for (Field field : configItems) {
            // desc
            ConfigHeader header = field.getAnnotation(ConfigHeader.class);
            if (header != null) {
                List<String> list = parse(header);
                int maxSize = 0;
                for (String s : list) {
                    maxSize = Math.max(maxSize, getLength(s));
                }
                maxSize += 2;

                //1. top line ######################
                sb.append(BR + BR);
                hasConfig = true;
                for (int i = 0; i < maxSize; i++) {
                    sb.append("#");
                }
                //2. desc
                sb.append(BR);
                for (String s : list) {
                    sb.append(s);
                    int size = maxSize - s.length() - 1;
                    for (int i = 0; i < size; i++) {
                        sb.append(" ");
                    }
                    sb.append("#").append(BR);
                }

                //3. bottom line ######################
                for (int i = 0; i < maxSize; i++) {
                    sb.append("#");
                }
                sb.append(BR);

                if (objectInstance != null) {
                    String callbackFunc = header.callbackMethodName4Dump();
                    if (StringUtils.isNotBlank(callbackFunc)) {
                        Class[] cArg = {StringBuilder.class, Properties.class};//new Class[1];
                        try {
                            Method cbMethod = ReflectionUtil.getMethod(configClass, callbackFunc, cArg);//configClass.getDeclaredMethod(callbackFunc, cArg);
                            if (cbMethod != null) {
                                cbMethod.setAccessible(true);
                                cbMethod.invoke(objectInstance, sb, currentConfig);
                            } else {
                                sb.append("NoSuchMethodException: ").append(callbackFunc).append(BR);
                            }
                        } catch (IllegalAccessException | IllegalArgumentException | /*NoSuchMethodException |*/
                                 SecurityException | InvocationTargetException ex) {
                            sb.append(ex).append(BR);
                        }
                    }
                }
            }

            //config
            Config cfg = field.getAnnotation(Config.class);
            if (cfg != null) {
                String desc = cfg.desc();
                boolean hasDesc = StringUtils.isNotBlank(desc);
                String format = cfg.format();
                boolean hasFormat = StringUtils.isNotBlank(format);
                String example = cfg.example();
                boolean hasExample = StringUtils.isNotBlank(example);
                if (header == null && (hasDesc || hasFormat || hasExample)) {
                    sb.append(BR);
                }

                boolean isEncrypted = cfg.validate().equals(Config.Validate.Encrypted);
                if (hasDesc) {
                    List<String> memoList = new ArrayList<>();
                    lineBreak(desc, "Note: ", memoList);
                    for (String s : memoList) {
                        hasConfig = true;
                        sb.append(s).append(BR);
                    }
                }
                if (hasFormat) {
                    List<String> memoList = new ArrayList<>();
                    lineBreak(format, "[Format] ", memoList);
                    for (String s : memoList) {
                        hasConfig = true;
                        sb.append(s).append(BR);
                    }
                }
                if (hasExample) {
                    List<String> memoList = new ArrayList<>();
                    lineBreak(example, "[Example] ", memoList);
                    for (String s : memoList) {
                        hasConfig = true;
                        sb.append(s).append(BR);
                    }
                }

                boolean isRequired = cfg.required();
                boolean hasDefaultValue = false, hasPredefinedValue = false;
                final String key = namespace + cfg.key();
                String currentValue = currentConfig == null ? null : currentConfig.getProperty(key);
                String dv = currentValue == null ? cfg.predefinedValue() : currentValue;
                if (isEncrypted && currentValue != null) {
                    isEncrypted = false;// do not warp with DEC()
                }
                if (!StringUtils.isBlank(dv)) {
                    hasPredefinedValue = true;
                } else {
                    dv = cfg.defaultValue();
                    if (StringUtils.isBlank(dv) && cfg.useInstanceDefaultValue() && objectInstance != null) {
                        try {
                            field.setAccessible(true);
                            Object dfv = field.get(objectInstance);
                            if (dfv != null) {
                                dv = dfv.toString();//String.valueOf(dfv);
                            }
                        } catch (Exception ex) {
                            ex.printStackTrace();
                        }
                    }
                    if (StringUtils.isNotBlank(dv)) {
                        hasDefaultValue = true;
                    }
                }
                if (StringUtils.isNotBlank(dv)) {
                    dv = dv.replace("\n", "\\n");// use \n\ as the ending of the line in properties file
                    dv = dv.replace(BR, "\\n");
                }

                boolean dumpDefault = true;
                if (objectInstance != null) {
                    String callbackFunc = cfg.callbackMethodName4Dump();
                    if (StringUtils.isNotBlank(callbackFunc)) {
                        Class[] cArg = {StringBuilder.class, Properties.class};//new Class[1];
                        try {
                            Method cbMethod = ReflectionUtil.getMethod(configClass, callbackFunc, cArg);//configClass.getDeclaredMethod(callbackFunc, cArg);
                            if (cbMethod != null) {
                                cbMethod.setAccessible(true);
                                cbMethod.invoke(objectInstance, sb, currentConfig);
                                dumpDefault = false;
                            } else {
                                sb.append("NoSuchMethodException: ").append(callbackFunc).append(BR);
                            }
                        } catch (IllegalAccessException | IllegalArgumentException | /*NoSuchMethodException |*/
                                 SecurityException | InvocationTargetException ex) {
                            sb.append(ex).append(BR);
                        }
                    }
                }
                if (dumpDefault) {
                    if (!hasPredefinedValue && !isRequired || hasDefaultValue) {
                        sb.append("#");
                    } else {
                        // preserve commented-out configuration items
                        preserveCommentedoutConfigurationItem(currentContentLines, key, sb, BR);
                    }
                    sb.append(key).append("=");
                    if (isEncrypted) {
                        sb.append("DEC(");
                    }
                    if (hasDefaultValue || hasPredefinedValue) {
                        sb.append(dv);
                    } else if (isEncrypted) {
                        sb.append(DESC_PLAINPWD);
                    }
                    if (isEncrypted) {
                        sb.append(")");
                    }
                    sb.append(BR);

                    int i = 0;
                    String[] keys = {cfg.StorePwdKey(), cfg.AliasKey(), cfg.AliasPwdKey()};
                    for (String skey : keys) {
                        if (StringUtils.isNotBlank(skey)) {
                            if (!isRequired) {
                                sb.append("#");
                            }
                            sb.append(skey).append("=");
                            if (i == 0 || i == 2) {
                                sb.append("DEC(").append(DESC_PLAINPWD).append(")");
                            }
                            sb.append(BR);
                        }
                        i++;
                    }
                }
                /*if (hasDesc) {
                    sb.append(BR);
                }*/
            }
        }

        return hasConfig ? sb.substring(BR.length() * 2) : sb.toString();
    }

    /*protected String getCurrentValue(String key, Properties currentValues, String defaultValue) {
        String value = currentValues == null ? null : currentValues.getProperty(key);
        return key + "=" + (value == null ? defaultValue : value) + BootConstant.BR;
    }*/

    protected static void preserveCommentedoutConfigurationItem(List<String> lines, String target, StringBuilder sb, String BR) {
        if (lines == null || lines.size() == 0) {
            return;
        }
        List<String> ret = new ArrayList<>();
        for (String line : lines) {
            if (line.matches("^#\\s*" + java.util.regex.Pattern.quote(target) + "\\s*=.*")) {
                sb.append(line).append(BR);
            }
        }
    }

    protected String appendCurrentValue(String key, Properties currentValues, String defaultValue, StringBuilder sb) {
        return appendCurrentValue(key, currentValues, defaultValue, sb, false);
    }

    protected String appendCurrentValue(String key, Properties currentValues, String defaultValue, StringBuilder sb, boolean disableOnDefault) {
        String value = currentValues == null ? null : currentValues.getProperty(key);
        String line = (value == null && disableOnDefault ? "#" : "") + key + "=" + (value == null ? defaultValue : value) + BootConstants.BR;
        sb.append(line);
        return line;
    }

    protected boolean appendCurrentValue(String keyPrefix, Properties currentValues, StringBuilder sb) {
        Set<Object> keys = currentValues != null ? currentValues.keySet() : Set.of();
        List<String> keyList = keys.stream()
                .map(Object::toString)
                .filter(k -> k.startsWith(keyPrefix))
                .sorted()
                .collect(Collectors.toList());
        //keyList.forEach(key -> sb.append(key).append("=").append(getCurrentValue(key, currentValues, "")).append(BootConstant.BR));
        keyList.forEach(key -> appendCurrentValue(key, currentValues, "", sb));
        return !keyList.isEmpty();
    }

    protected static List<String> parse(ConfigHeader memo) {
        List<String> ret = new ArrayList<>();
        lineBreak(memo.title(), null, ret);
        lineBreak(memo.desc(), null, ret);
        lineBreak(memo.format(), "[Format] ", ret);
        lineBreak(memo.example(), "[Example] ", ret);

        return ret;
    }

    protected static String[] lineBreak(String s, String prefix, List<String> list) {
        if (StringUtils.isBlank(s)) {
            return null;
        }
        String[] ret = s/*.trim()*/.split("\\r?\\n", -1);
        if (ret != null) {
            for (String r : ret) {
                if (r != null) {
                    if (StringUtils.isNotBlank(prefix)) {
                        r = prefix + r;
                    }
                    list.add("# " + r);
                }
            }
        }
        return ret;
    }

    protected static int getLength(String s) {
        return StringUtils.isBlank(s) ? 0 : s/*.trim()*/.length();
    }

    protected static final int CPU_CORE = Runtime.getRuntime().availableProcessors();

    /**
     * REF284-C2: the most tasks that a virtual-thread pool runs at the same time when its MaxSize is 0 (not set). A virtual thread is cheap, but a request that is being processed holds its
     * body, its response and what it waits for (a database, a remote service), so the number of them is limited like the number of threads of a classic pool is.
     */
    public static final int DEFAULT_VIRTUAL_THREAD_MAX_SIZE = 10_000;

    public enum ThreadingMode {
        VirtualThread, CPU, IO, Mixed
    }

    /**
     * REF284-4: the description of the {@code mode} key of an executor ({@code nio.server.BizExecutor.mode}, {@code gRpc.server.BizExecutor.mode}, {@code backoffice.executor.mode},
     * {@code HttpClient.responseCallback.executor.mode}). The executors have the same keys ({@code mode}, {@code CoreSize}, {@code MaxSize}, {@code QueueSize}, {@code KeepAliveSeconds},
     * {@code prestartAllCoreThreads}, {@code allowCoreThreadTimeOut}), so they have the same words.
     */
    protected static final String DESC_EXECUTOR_MODE = "valid value = VirtualThread (default), CPU, IO and Mixed\n"
            + "VirtualThread: every task runs in its own virtual thread, nothing is pooled, a Semaphore limits how many of them run at the same time (the larger of CoreSize and MaxSize permits), "
            + "QueueSize, KeepAliveSeconds, prestartAllCoreThreads and allowCoreThreadTimeOut are not used (REF284-C2, REF284-4)\n"
            + "CPU: a thread pool of platform threads, processors + 1 of them, for CPU bound tasks\n"
            + "IO: a thread pool of platform threads, processors x 2 + 1 of them, for I/O bound tasks\n"
            + "Mixed: a thread pool of platform threads, CoreSize and MaxSize are yours to set (0 = processors x 2 + 1), find the best values with a performance test";

    /**
     * REF284-4: the description of the {@code KeepAliveSeconds} key of an executor
     */
    protected static final String DESC_EXECUTOR_KEEP_ALIVE = "Only for CPU, IO and Mixed mode: how long an idle thread of the pool waits for a task. VirtualThread does not use it, a virtual thread ends with its task (REF284-4)";

    /**
     * REF284-4: the description of the keys {@code prestartAllCoreThreads} and {@code allowCoreThreadTimeOut} of an executor
     */
    protected static final String DESC_EXECUTOR_POOL_ONLY = "Only for CPU, IO and Mixed mode. VirtualThread does not use it (REF284-4)";

    /**
     * REF284-NM1: the default of the key {@code TaskTimeoutSeconds} of the executor of a server
     */
    public static final int DEFAULT_TASK_TIMEOUT_SECONDS = 120;

    /**
     * REF284-NM1: the description of the key {@code TaskTimeoutSeconds} of the executor of a server ({@code nio.server.BizExecutor.TaskTimeoutSeconds}, {@code gRpc.server.BizExecutor.TaskTimeoutSeconds}),
     * the description of a server adds what it does with the task that is cut short
     */
    protected static final String DESC_EXECUTOR_TASK_TIMEOUT = "VirtualThread only, the other modes do not use it. REF284-NM1: the longest time that a task may run, counted from the moment it starts. "
            + "A task that runs for longer has its thread interrupted (again every second until the task ends: a library may clear the interrupt), which sets free a call that waits on a socket, a sleep, a lock or a Future: "
            + "the task ends with an exception. Before, a task that never returned (a dependency that does not answer: an LDAP server, a database, an HTTP service that is called without a timeout) kept its virtual thread "
            + "and its permit for ever, and when all the permits (MaxSize) were kept, every request was rejected while nothing was overloaded. Code that never looks at the interrupt (a loop) keeps its permit. "
            + "0 = no limit (a SECURITY WARNING is logged). Raise it for a service that has tasks that really run longer (a report). A reload applies the new value to the tasks that run under a limit too";

    /**
     * REF284-NM1: checks the limit of the time of a task and gives it to the executor of a server.
     *
     * @param executor the executor that {@link #buildExecutor} returned, only a {@link BoundedVirtualThreadExecutor} (VirtualThread) has the limit
     * @param key      the key of the limit, for the messages
     */
    protected void applyTaskTimeout(ExecutorService executor, String key, int seconds, ThreadingMode mode) {
        if (seconds < 0) {
            throw new IllegalArgumentException(key + " must not be negative (0 = no limit): " + seconds);
        }
        if (seconds == 0 && mode == ThreadingMode.VirtualThread) {
            warnAfterLoad("SECURITY WARNING: {}=0: a task that never ends (a dependency that does not answer) keeps its permit for ever, when all the permits are kept every request is rejected", key);
        }
        if (executor instanceof BoundedVirtualThreadExecutor virtualThreads) {
            virtualThreads.setTaskTimeout(seconds, TimeUnit.SECONDS);
        }
    }

    /**
     * REF284-4: the executor of the tasks of a server ({@code nio.server.BizExecutor.*}, {@code gRpc.server.BizExecutor.*}, ...), what a mode of {@link ThreadingMode} means:
     * <ul>
     * <li>{@code VirtualThread} (the default): a {@link BoundedVirtualThreadExecutor}, one virtual thread for every task and a {@link java.util.concurrent.Semaphore} that limits how many of them run at the same time:
     * {@code max(core, max)} permits ({@link #DEFAULT_VIRTUAL_THREAD_MAX_SIZE} if both are less than 1, see {@link #virtualThreadLimit}). Nothing is pooled, so the queue size, the keep alive time, the rejection
     * handler, {@code prestartAllCoreThreads} and {@code allowCoreThreadTimeOut} are not used by it.</li>
     * <li>{@code CPU}, {@code IO}, {@code Mixed}: a {@link ThreadPoolExecutor} of platform threads, see {@link #buildThreadPoolExecutor}.</li>
     * </ul>
     * A reload ({@code current} is the executor that the last load built): a virtual thread executor gets its new limit, the tasks that run are not touched; a mode that changes builds the new executor and shuts the old
     * one down (it finishes what it runs), except for {@code isSingleton}: a server holds that executor, it can not be replaced while the server runs, so it stays (the caller warns that a restart is needed).
     * A task above the limit of a virtual thread executor is rejected ({@link java.util.concurrent.RejectedExecutionException}, 429 for an HTTP request).
     */
    public static ExecutorService buildExecutor(ExecutorService current, String tpeName, ThreadingMode threadingMode,
                                                int core, int max, int queue, long keepAliveSeconds, RejectedExecutionHandler rejectedExecutionHandler,
                                                boolean prestartAllCoreThreads, boolean allowCoreThreadTimeOut, boolean isSingleton) {
        return buildExecutor(current, tpeName, threadingMode, core, max, queue, keepAliveSeconds, rejectedExecutionHandler, prestartAllCoreThreads, allowCoreThreadTimeOut, isSingleton, BoundedVirtualThreadExecutor.Overflow.REJECT);
    }

    /**
     * @param overflow what a virtual thread executor does with a task above its limit: reject it (a server: its caller must not wait), or let it wait for a permit (the tasks that must not be lost)
     */
    public static ExecutorService buildExecutor(ExecutorService current, String tpeName, ThreadingMode threadingMode,
                                                int core, int max, int queue, long keepAliveSeconds, RejectedExecutionHandler rejectedExecutionHandler,
                                                boolean prestartAllCoreThreads, boolean allowCoreThreadTimeOut, boolean isSingleton, BoundedVirtualThreadExecutor.Overflow overflow) {
        return buildExecutor(current, tpeName, threadingMode, core, max, queue, keepAliveSeconds, rejectedExecutionHandler, prestartAllCoreThreads, allowCoreThreadTimeOut, isSingleton, overflow, true);
    }

    /**
     * @param shutdownReplaced REF284-R3Minor2: false, an executor that is replaced (the mode changed, the queue of a thread pool changed) is not shut down: the caller shuts it down when what uses it is done with
     *                         it (the HTTP client: the JDK aborts a client whose executor rejects a task, its requests in progress fail)
     */
    public static ExecutorService buildExecutor(ExecutorService current, String tpeName, ThreadingMode threadingMode,
                                                int core, int max, int queue, long keepAliveSeconds, RejectedExecutionHandler rejectedExecutionHandler,
                                                boolean prestartAllCoreThreads, boolean allowCoreThreadTimeOut, boolean isSingleton, BoundedVirtualThreadExecutor.Overflow overflow,
                                                boolean shutdownReplaced) {
        final boolean virtual = ThreadingMode.VirtualThread.equals(threadingMode);
        final boolean currentIsRunning = current != null && !current.isShutdown();
        if (currentIsRunning && isSingleton && virtual != (current instanceof BoundedVirtualThreadExecutor)) {
            return current;
        }
        ExecutorService built;
        if (virtual) {
            final int limit = virtualThreadLimit(core, max);
            if (currentIsRunning && current instanceof BoundedVirtualThreadExecutor vt && vt.getOverflow() == overflow) {
                vt.setMaxConcurrency(limit);
                return vt;
            }
            built = new BoundedVirtualThreadExecutor(tpeName, limit, overflow);
        } else {
            ThreadPoolExecutor reusable = currentIsRunning && current instanceof ThreadPoolExecutor tpe ? tpe : null;
            built = buildThreadPoolExecutor(reusable, tpeName, threadingMode, core, max, queue, keepAliveSeconds, rejectedExecutionHandler, prestartAllCoreThreads, allowCoreThreadTimeOut, isSingleton,
                    shutdownReplaced);
            if (built == current) {
                return built;
            }
        }
        if (shutdownReplaced && currentIsRunning && current != built && !current.isShutdown()) {
            current.shutdown();
        }
        return built;
    }

    public static ExecutorService buildExecutor(String tpeName) {
        return buildExecutor(null, tpeName, ThreadingMode.VirtualThread, 0, 0, 0, 0, null, false, false, false);
    }

    public static ExecutorService buildExecutor(String tpeName, ThreadingMode threadingMode, int core, int max, int queue, long keepAliveSeconds) {
        return buildExecutor(null, tpeName, threadingMode, core, max, queue, keepAliveSeconds, null, false, false, false);
    }

    /**
     * REF284-4: the most tasks that a virtual thread executor runs at the same time: the larger of the core size and the maximum size of the configuration (the limit that a thread pool would have had), and
     * {@link #DEFAULT_VIRTUAL_THREAD_MAX_SIZE} when neither is set (0).
     */
    public static int virtualThreadLimit(int core, int max) {
        int limit = Math.max(core, max);
        return limit < 1 ? DEFAULT_VIRTUAL_THREAD_MAX_SIZE : limit;
    }

    /**
     * REF284-5: stops an executor that a configuration owns, when it still runs: what runs is finished, nothing new is accepted ({@link ExecutorService#shutdown()}). It is said on the console, the logs may be stopped
     * already when the JVM exits.
     *
     * @param what     what the executor is, for the message
     * @param executor null, or stopped already: nothing is done
     */
    protected static void shutdownExecutor(String what, ExecutorService executor) {
        if (executor != null && !executor.isShutdown()) {
            System.out.println(Thread.currentThread().getName() + ": shutdown " + what + ": " + executor);
            executor.shutdown();
        }
    }

    /**
     * REF284-4: a thread pool of platform threads, for the modes CPU, IO and Mixed. A virtual thread is not pooled: {@code ThreadingMode.VirtualThread} is an
     * {@link IllegalArgumentException} here, build it with {@link #buildExecutor} (a thread pool that is given the factory of virtual threads keeps idle threads behind, and needs a queue, a keep alive time and
     * three sizes to say what one number says: how many tasks run at the same time).
     */
    public static ThreadPoolExecutor buildThreadPoolExecutor(String tpeName, ThreadingMode threadingMode, int core, int max, int queue, long keepAliveSeconds) {
        return buildThreadPoolExecutor(null, tpeName, threadingMode, core, max, queue, keepAliveSeconds, null, false, false, false);
    }

    public static ThreadPoolExecutor buildThreadPoolExecutor(ThreadPoolExecutor tpe, String tpeName, ThreadingMode threadingMode,
                                                             int core, int max, int queue, long keepAliveSeconds, RejectedExecutionHandler rejectedExecutionHandler,
                                                             boolean prestartAllCoreThreads, boolean allowCoreThreadTimeOut, boolean isSingleton) {
        return buildThreadPoolExecutor(tpe, tpeName, threadingMode, core, max, queue, keepAliveSeconds, rejectedExecutionHandler, prestartAllCoreThreads, allowCoreThreadTimeOut, isSingleton, true);
    }

    /**
     * @param shutdownReplaced REF284-R3Minor2: false, the pool that a new one replaces (its queue changed) is not shut down, see {@link #buildExecutor}
     */
    private static ThreadPoolExecutor buildThreadPoolExecutor(ThreadPoolExecutor tpe, String tpeName, ThreadingMode threadingMode,
                                                              int core, int max, int queue, long keepAliveSeconds, RejectedExecutionHandler rejectedExecutionHandler,
                                                              boolean prestartAllCoreThreads, boolean allowCoreThreadTimeOut, boolean isSingleton, boolean shutdownReplaced) {
        switch (threadingMode) {
            case VirtualThread -> throw new IllegalArgumentException("ThreadingMode.VirtualThread is not a thread pool, use BootConfig.buildExecutor: " + tpeName);
            case Mixed -> {// manual config is required when it is mixed
                if (core < 1) {
                    core = CPU_CORE * 2 + 1;
                }
                if (max < 1) {
                    max = CPU_CORE * 2 + 1;
                }
                if (max < core) {
                    //helper.addError("BizExecutor.MaxSize should not less than BizExecutor.CoreSize");
                    max = core;
                }
            }
            case CPU -> {// use CPU core + 1 when application is CPU bound
                core = CPU_CORE + 1;
                max = CPU_CORE + 1;
            }
            case IO -> {// use CPU core x 2 + 1 when application is I/O bound
                core = CPU_CORE * 2 + 1;
                max = CPU_CORE * 2 + 1;
            }
        }

        boolean isQueueChanged = false;
        if (tpe != null && !isSingleton) {
            int currentQueue = tpe.getQueue().size() + tpe.getQueue().remainingCapacity();
            isQueueChanged = currentQueue != queue;
        }

        if (tpe == null || isQueueChanged) {
            //backup old
            ThreadPoolExecutor old = tpe;
            //create new
            ThreadFactory factory = NamedDefaultThreadFactory.build(tpeName, false);
            BlockingQueue<Runnable> workQueue = queue > 0 ? new LinkedBlockingQueue<>(queue) : new EmptyBlockingQueue();
            if (rejectedExecutionHandler == null) {
                rejectedExecutionHandler = new AbortPolicyWithReport(tpeName);
            }
            tpe = new ThreadPoolExecutor(core, max, keepAliveSeconds, TimeUnit.SECONDS, workQueue,
                    factory, rejectedExecutionHandler);//.DiscardOldestPolicy()
            // then shotdown old tpe
            if (old != null && shutdownReplaced) {
                old.shutdown();
            }
        }

        // Update tpe: From JDK 9 the implementation of ThreadPoolExecutor's setCorePoolSize was changed and contains an additional constraints comparing the maxPoolSize and corePoolSize values.
        // If maxPoolSize is not changed but corePoolSize is given as a higher number of default maxPoolSize it throws IllegalArgumentException.
        if (max >= tpe.getCorePoolSize()) {
            tpe.setMaximumPoolSize(max);
            tpe.setCorePoolSize(core);
        } else {
            tpe.setCorePoolSize(core);
            tpe.setMaximumPoolSize(max);
        }

        tpe.allowCoreThreadTimeOut(false); // a keep alive time of 0 is only allowed while the core threads do not time out
        tpe.setKeepAliveTime(keepAliveSeconds, TimeUnit.SECONDS);
        if (prestartAllCoreThreads) {
            tpe.prestartAllCoreThreads();
        }
        tpe.allowCoreThreadTimeOut(allowCoreThreadTimeOut);
        return tpe;
    }
}
