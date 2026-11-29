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

package test.util;

import org.summerboot.jexpress.util.jna.JnaUtil;
import org.testng.annotations.Test;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class JPATest {
    @Test
    public void testJNA() {
        String jnaLibPath = System.getProperty(JnaUtil.SYS_JNA_LIB_PATH);
        System.out.println("jnaLibPath=" + jnaLibPath);
        String libName = "msvcrt";
        JnaUtil.LibC libC = JnaUtil.LibC.INSTANCE;//JnaUtil.CLibrary.load(libName);
        libC.printf("JNA - Hello, World\n");
        String[] a = {"a1", "a2"};
        for (int i = 0; i < a.length; i++) {
            libC.printf("Argument %d: %s\n", i, a[i]);
        }
    }
}
