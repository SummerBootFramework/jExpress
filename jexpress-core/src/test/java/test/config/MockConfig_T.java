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

import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;

import java.io.File;
import java.util.Properties;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class MockConfig_T extends BootConfig {

    public static final MockConfig_T cfg = new MockConfig_T();

    private MockConfig_T() {
    }

//    @Config(key = "set.email")
//    protected volatile Set<? extends String> setEmail;
//
//    @Config(key = "nio.server.bindings", defaultValue = "0.0.0.0:80, 127.0.0.1:443")
//    private volatile Map<String, ? extends Number> bindingAddresses;
//
//    public Set<? extends String> getSetEmail() {
//        return setEmail;
//    }
//
//    public Map<String, ? extends Number> getBindingAddresses() {
//        return bindingAddresses;
//    }

    @Config(key = "array.string")
    private String[] arrayString;

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) throws Exception {
    }

    @Override
    public void shutdown() {
    }

}
