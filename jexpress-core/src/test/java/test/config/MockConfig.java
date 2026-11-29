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

package test.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.TrustManagerFactory;
import java.io.File;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class MockConfig extends BootConfig {

    public static final MockConfig cfg = new MockConfig();

    private MockConfig() {
    }

    @Override
    public void shutdown() {
    }

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) {
        System.out.println(this.info());
    }

    @Config(key = "default.zoneId", defaultValue = "America/Toronto")
    private volatile ZoneId zoneId;

    @Config(key = "required.missing", required = true)
    private volatile Object required;

    @Config(key = "default.boolean", defaultValue = "true")
    private volatile boolean default_boolean;// = true;
    @Config(key = "default.byte", defaultValue = "8")
    private volatile byte default_byte;// = 8;
    @Config(key = "default.char", defaultValue = "56")
    private volatile char default_char;// = '8';
    @Config(key = "default.short", defaultValue = "88")
    private volatile short default_short;// = 88;
    @Config(key = "default.int", defaultValue = "888")
    private volatile int default_int;// = 888;
    @Config(key = "default.long", defaultValue = "8888")
    private volatile long default_long;// = 8888;
    @Config(key = "default.float", defaultValue = "88.88")
    private volatile float default_float;// = 88.88f;
    @Config(key = "default.double", defaultValue = "888.888")
    private volatile double default_double;// = 888.888d;
    @Config(key = "default.String", defaultValue = "888")
    private volatile String default_String;// = "888";

    //Collection.Map
    @Config(key = "nio.server.bindings", defaultValue = "0.0.0.0:80, 127.0.0.1:443")
    private volatile Map<String, Integer> bindingAddresses = Map.of("192.168.1.17", 8989);
    // Collection.Set
    @Config(key = "set.string")
    private volatile Set<String> setString;
    @Config(key = "set.int")
    private volatile Set<Integer> setInt;
    @Config(key = "set.intErr")
    private volatile Set<Integer> setIntErr;
    @Config(key = "set.email", validate = Config.Validate.EmailRecipients)
    protected volatile Set<String> setEmail;
    // Collection.List
    @Config(key = "list.string")
    private volatile List<String> listString;
    @Config(key = "list.int")
    private volatile List<Integer> listInt;
    @Config(key = "list.intErr")
    private volatile List<Integer> listIntErr;
    // Collection.Array
    @Config(key = "array.string")
    private String[] arrayString;
    @Config(key = "array.string", validate = Config.Validate.EmailRecipients)
    private String[] arrayStringAsEmail;
    @Config(key = "array.Integer")
    private Integer[] arrayInteger;
    @Config(key = "array.int")
    private int[] arrayInt;
    @Config(key = "array.intErr")
    private int[] arrayIntErr;

    //String
    @Config(key = "java.string")
    private volatile String javaString;
    //password
    @Config(key = "java.password", validate = Config.Validate.Encrypted)
    protected String javaPassword;
    @Config(key = "java.passwordWrong", validate = Config.Validate.Encrypted)
    protected String passwordWrong;
    //boolean
    @Config(key = "java.booleanTrue")
    private volatile boolean javabooleanTrue;
    @Config(key = "java.booleanFalse")
    private volatile boolean javabooleanFalse;
    @Config(key = "java.BooleanTrue")
    private volatile Boolean javaBooleanTrue;
    @Config(key = "java.BooleanFalse")
    private volatile Boolean javaBooleanFalse;
    @Config(key = "java.BooleanNull")
    private volatile Boolean javaBooleanNull;
    //byte
    @Config(key = "java.byte")
    private volatile byte javabyte;
    @Config(key = "java.Byte")
    private volatile Byte javaByte;
    //char
    @Config(key = "java.char", defaultValue = "88")
    private volatile char javachar = 88;
    //short
    @Config(key = "java.short")
    private volatile short javashort;
    @Config(key = "java.Short")
    private volatile Short javaShort;
    //int
    @Config(key = "java.int")
    private volatile int javaInt;
    @Config(key = "java.Integer")
    private volatile int javaInteger;
    //long
    @Config(key = "java.long")
    private volatile long javalong;
    @Config(key = "java.Long")
    private volatile Long javaLong;
    //float
    @Config(key = "java.float")
    private volatile float javafloat;
    @Config(key = "java.Float")
    private volatile Float javaFloat;
    //double
    @Config(key = "java.double")
    private volatile double javadouble;
    @Config(key = "java.Double")
    private volatile Double javaDouble;
    //BigDecimal
    @Config(key = "java.BigDecimal")
    private volatile BigDecimal javaBigDecimal;

    //URI
    @Config(key = "java.uri")
    private volatile URI uri;
    @Config(key = "java.uriErr")
    private volatile URI uriErr;
    //URL
    @Config(key = "java.url")
    private volatile URL url;
    @Config(key = "java.urlErr")
    private volatile URL urlErr;
    //Path
    @Config(key = "java.Path")
    private volatile Path path;
    //File
    @Config(key = "java.File")
    private volatile File file;
    @Config(key = "java.FileErr")
    private volatile File FileErr;

    public static enum Type {
        e1, e2
    }

    //enum
    @Config(key = "java.enum")
    private volatile Type enumOk;
    @Config(key = "java.enumError")
    private volatile Type enumError;
    @Config(key = "httpclient.redirectOption")
    private volatile HttpClient.Redirect redirectOption = HttpClient.Redirect.NEVER;

    //KeyManagerFactory
    @JsonIgnore
    @Config(key = "java.KeyStore", StorePwdKey = "java.KeyStorePwd",
            AliasKey = "java.KeyAlias", AliasPwdKey = "java.KeyPwd")
    private volatile KeyManagerFactory kmf;

    @JsonIgnore
    @Config(key = "java.KeyStore", StorePwdKey = "java.KeyStorePwdWrong",
            AliasKey = "java.KeyAlias", AliasPwdKey = "java.KeyPwd")
    private volatile KeyManagerFactory kmfWrongStorePwd;

    @JsonIgnore
    @Config(key = "java.KeyStore", StorePwdKey = "java.KeyStorePwd",
            AliasKey = "java.KeyAlias", AliasPwdKey = "java.KeyPwdWrong")
    private volatile KeyManagerFactory kmfWrongKeyPwd;

    @JsonIgnore
    @Config(key = "java.KeyStoreNull", StorePwdKey = "java.KeyStorePwd",
            AliasKey = "java.KeyAlias", AliasPwdKey = "java.KeyPwd")
    private volatile KeyManagerFactory kmfNull;

    //TrustManagerFactory
    @JsonIgnore
    @Config(key = "java.TrustStore", StorePwdKey = "java.TrustStorePwd")
    private volatile TrustManagerFactory tmf;

    @JsonIgnore
    @Config(key = "java.TrustStore", StorePwdKey = "java.TrustStorePwdWrong")
    private volatile TrustManagerFactory tmfWrongStorePwd;

    @JsonIgnore
    @Config(key = "java.TrustStoreNull", StorePwdKey = "java.TrustStorePwd")
    private volatile TrustManagerFactory tmfNull;

    //DateTime
    @Config(key = "java.OffsetDateTime")
    private volatile OffsetDateTime offsetDateTime = null;

    @Config(key = "java.LocalDateTime")
    private volatile LocalDateTime localDateTime = null;

    @Config(key = "noCfgValue.case1", required = true)// 1. no cfg value, but required
    private volatile Type defaultType1 = Type.e1;

    @Config(key = "noCfgValue.case2")// 2. empty cfg value as null
    private volatile Type defaultType2 = Type.e1;

    @Config(key = "noCfgValue.case3", defaultValue = "e2")// 3. no cfg item, use annotationDefaultValue
    private volatile Type defaultType3 = Type.e1;

    @Config(key = "noCfgValue.case4", defaultValue = "e2")// 4. no cfg item, no annotationDefaultValue, use class field default value
    private volatile Type defaultType4 = Type.e2;

    @Config(key = "withCfgValue.case5", defaultValue = "e2")// 5. override default field value with cfg value
    private volatile Type defaultType5 = Type.e1;

    @Config(key = "empty.boolean")// 2. empty cfg value as false 
    private volatile boolean emptyBoolean = true;

    @Config(key = "empty.int")// 2. empty cfg value as false 
    private volatile int emptyInt = 1;

    public boolean isDefault_boolean() {
        return default_boolean;
    }

    public ZoneId getZoneId() {
        return zoneId;
    }

    public byte getDefault_byte() {
        return default_byte;
    }

    public char getDefault_char() {
        return default_char;
    }

    public short getDefault_short() {
        return default_short;
    }

    public int getDefault_int() {
        return default_int;
    }

    public long getDefault_long() {
        return default_long;
    }

    public float getDefault_float() {
        return default_float;
    }

    public double getDefault_double() {
        return default_double;
    }

    public String getDefault_String() {
        return default_String;
    }

    public Map<String, Integer> getBindingAddresses() {
        return bindingAddresses;
    }

    public Set<String> getSetString() {
        return setString;
    }

    public Set<Integer> getSetInt() {
        return setInt;
    }

    public Set<String> getSetEmail() {
        return setEmail;
    }

    public Set<Integer> getSetIntErr() {
        return setIntErr;
    }

    public List<String> getListString() {
        return listString;
    }

    public List<Integer> getListInt() {
        return listInt;
    }

    public List<Integer> getListIntErr() {
        return listIntErr;
    }

    public String[] getArrayString() {
        return arrayString;
    }

    public Object getRequired() {
        return required;
    }

    public String[] getArrayStringAsEmail() {
        return arrayStringAsEmail;
    }

    public Integer[] getArrayInteger() {
        return arrayInteger;
    }

    public int[] getArrayInt() {
        return arrayInt;
    }

    public int[] getArrayIntErr() {
        return arrayIntErr;
    }

    public String getJavaString() {
        return javaString;
    }

    public String getJavaPassword() {
        return javaPassword;
    }

    public String getPasswordWrong() {
        return passwordWrong;
    }

    public boolean isJavabooleanTrue() {
        return javabooleanTrue;
    }

    public boolean isJavabooleanFalse() {
        return javabooleanFalse;
    }

    public Boolean getJavaBooleanTrue() {
        return javaBooleanTrue;
    }

    public Boolean getJavaBooleanFalse() {
        return javaBooleanFalse;
    }

    public Boolean getJavaBooleanNull() {
        return javaBooleanNull;
    }

    public byte getJavabyte() {
        return javabyte;
    }

    public Byte getJavaByte() {
        return javaByte;
    }

    public char getJavachar() {
        return javachar;
    }

    public short getJavashort() {
        return javashort;
    }

    public Short getJavaShort() {
        return javaShort;
    }

    public int getJavaInt() {
        return javaInt;
    }

    public int getJavaInteger() {
        return javaInteger;
    }

    public long getJavalong() {
        return javalong;
    }

    public Long getJavaLong() {
        return javaLong;
    }

    public float getJavafloat() {
        return javafloat;
    }

    public Float getJavaFloat() {
        return javaFloat;
    }

    public double getJavadouble() {
        return javadouble;
    }

    public Double getJavaDouble() {
        return javaDouble;
    }

    public BigDecimal getJavaBigDecimal() {
        return javaBigDecimal;
    }

    public URI getUri() {
        return uri;
    }

    public URI getUriErr() {
        return uriErr;
    }

    public URL getUrl() {
        return url;
    }

    public URL getUrlErr() {
        return urlErr;
    }

    public Path getPath() {
        return path;
    }

    public File getFile() {
        return file;
    }

    public File getFileErr() {
        return FileErr;
    }

    public Type getEnumOk() {
        return enumOk;
    }

    public Type getEnumError() {
        return enumError;
    }

    public HttpClient.Redirect getRedirectOption() {
        return redirectOption;
    }

    public KeyManagerFactory getKmf() {
        return kmf;
    }

    public KeyManagerFactory getKmfWrongStorePwd() {
        return kmfWrongStorePwd;
    }

    public KeyManagerFactory getKmfWrongKeyPwd() {
        return kmfWrongKeyPwd;
    }

    public KeyManagerFactory getKmfNull() {
        return kmfNull;
    }

    public TrustManagerFactory getTmf() {
        return tmf;
    }

    public TrustManagerFactory getTmfWrongStorePwd() {
        return tmfWrongStorePwd;
    }

    public TrustManagerFactory getTmfNull() {
        return tmfNull;
    }

    public OffsetDateTime getOffsetDateTime() {
        return offsetDateTime;
    }

    public LocalDateTime getLocalDateTime() {
        return localDateTime;
    }

    public Type getDefaultType1() {
        return defaultType1;
    }

    public Type getDefaultType2() {
        return defaultType2;
    }

    public Type getDefaultType3() {
        return defaultType3;
    }

    public Type getDefaultType4() {
        return defaultType4;
    }

    public Type getDefaultType5() {
        return defaultType5;
    }

    public boolean isEmptyBoolean() {
        return emptyBoolean;
    }

    public int getEmptyInt() {
        return emptyInt;
    }

}
