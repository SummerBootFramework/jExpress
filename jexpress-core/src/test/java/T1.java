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

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class T1 {

    public static final String PROP_NAME = "dummy.property";

    public static void main(String[] s) {
        System.setProperty(PROP_NAME, "T1");

        // Keep printing value of "dummy.property" forever.
        while (true) {
            System.out.println(System.getProperty(PROP_NAME));
            try {
                Thread.sleep(500);
            } catch (Exception e) {
            }
        }
    }
}
