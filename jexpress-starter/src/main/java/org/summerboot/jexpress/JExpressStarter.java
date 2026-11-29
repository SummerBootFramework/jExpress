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

package org.summerboot.jexpress;


/**
 * Out-of-the-Box (OOTB) starter entry point and version marker for the jExpress Framework.
 *
 * <p>Including this artifact automatically brings in {@code jexpress-core} along with
 * enforced security-patched transitive dependency versions.</p>
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class JExpressStarter {
    private JExpressStarter() {
        // Utility / marker class; prevent instantiation
    }

    /**
     * Returns the runtime version of the jExpress starter artifact, if available in manifest.
     *
     * @return the jExpress version string, or {@code "unknown"} when running outside a packaged JAR
     */
    public static String getVersion() {
        Package pkg = JExpressStarter.class.getPackage();
        String version = (pkg != null) ? pkg.getImplementationVersion() : null;
        return (version != null) ? version : "unknown";
    }
}
