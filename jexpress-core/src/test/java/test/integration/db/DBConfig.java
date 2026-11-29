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

package test.integration.db;

import org.summerboot.jexpress.annotation.config.ConfigFilename;
import org.summerboot.jexpress.integration.jpa.config.JpaHibernateConfig;

@ConfigFilename(value = "cfg_db.properties", whenUseAlternative = "mockdb", thenLoadConfig = true)
/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class DBConfig extends JpaHibernateConfig {

    public static final DBConfig cfg = new DBConfig();

    private DBConfig() {
    }
}
