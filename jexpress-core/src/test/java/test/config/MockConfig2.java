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

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class MockConfig2 {
    @Config(key = "a1", defaultValue = "a1")
    private volatile String a1;

    @Config(key = "a2", defaultValue = "a2b")
    private volatile String a2 = "a2a";

    @Config(key = "a3")
    private volatile String a3;
    @Config(key = "a4")
    private volatile String a4 = "a4";
    @Config(key = "i1")
    private volatile int i1;


    @Config(key = "a5", validate = Config.Validate.Encrypted)
    private volatile String a5;
}
