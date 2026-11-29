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

package test.measure_donnot_guess;

import org.summerboot.jexpress.api.common.SessionContext;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class TestPOI {

    public TestPOI() {
    }

    // TODO add test methods here.
    // The methods must be annotated with annotation @Test. For example:
    //
    // @Test
    // public void hello() {}
    @BeforeClass
    public static void setUpClass() throws Exception {
    }

    @AfterClass
    public static void tearDownClass() throws Exception {
    }

    @BeforeMethod
    public void setUpMethod() throws Exception {
    }

    @AfterMethod
    public void tearDownMethod() throws Exception {
    }

    @Test
    public void testPoi() {
        {
            long start = System.currentTimeMillis();
            int max = 1;
            SessionContext r = SessionContext.build(start);
            for (int i = 0; i < max; i++) {
                r.poi("abc");
            }
        }
        for (int k = 0; k < 3; k++) {
            long start = System.currentTimeMillis();
            int max = 60000;
            SessionContext r = SessionContext.build(start);
            for (int i = 0; i < max; i++) {
                r.poi("abc");
            }
            System.out.println(max + "=" + (System.currentTimeMillis() - start) + "ms");
        }
    }
}
