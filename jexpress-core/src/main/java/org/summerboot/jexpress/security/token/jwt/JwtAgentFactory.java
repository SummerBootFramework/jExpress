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
package org.summerboot.jexpress.security.token.jwt;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.Locale;

/**
 * Creates the {@link JwtAgent} named by the AuthConfig jwt.impl setting: an alias (jjwt, nimbus) or the fully qualified class name of a third party implementation.
 * Implementations are loaded by reflection, so the library of an unused one (e.g. Nimbus) does not need to be on the classpath.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class JwtAgentFactory {
    public static final String ALIAS_JJWT = "jjwt";
    public static final String ALIAS_NIMBUS = "nimbus";
    public static final String DEFAULT = ALIAS_JJWT;

    private static final String CLASS_JJWT = "org.summerboot.jexpress.security.token.jwt.jjwt.JwtAgentJjwtImpl";
    private static final String CLASS_NIMBUS = "org.summerboot.jexpress.security.token.jwt.nimbus.JwtAgentNimbusImpl";

    private JwtAgentFactory() {
    }

    /**
     * @param impl alias or fully qualified class name, jjwt if blank
     * @return a new, not yet initialized agent
     * @throws IllegalArgumentException if the implementation cannot be loaded
     */
    public static JwtAgent create(String impl) {
        String name = impl == null || impl.isBlank() ? DEFAULT : impl.trim();
        String className = switch (name.toLowerCase(Locale.ROOT)) {
            case ALIAS_JJWT -> CLASS_JJWT;
            case ALIAS_NIMBUS -> CLASS_NIMBUS;
            default -> name;
        };
        final String hint = " (valid values: " + ALIAS_JJWT + ", " + ALIAS_NIMBUS + ", or the fully qualified class name of a " + JwtAgent.class.getName() + " implementation)";
        Class<? extends JwtAgent> clazz;
        try {
            // not initialized yet: the static initializer of a class that is not a JwtAgent must never run because of a configuration value
            clazz = Class.forName(className, false, JwtAgentFactory.class.getClassLoader()).asSubclass(JwtAgent.class);
        } catch (ClassNotFoundException | LinkageError ex) {
            throw new IllegalArgumentException("JWT implementation not found: " + name + hint + ", error=" + ex, ex);
        } catch (ClassCastException ex) {
            throw new IllegalArgumentException("JWT implementation " + className + " does not implement " + JwtAgent.class.getName() + hint, ex);
        }
        if (clazz.isInterface() || Modifier.isAbstract(clazz.getModifiers())) {
            throw new IllegalArgumentException("JWT implementation " + clazz.getName() + " must be a concrete class");
        }
        try {
            return clazz.getDeclaredConstructor().newInstance();
        } catch (NoSuchMethodException ex) {
            throw new IllegalArgumentException("JWT implementation " + clazz.getName() + " needs a public no-arg constructor", ex);
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause() == null ? ex : ex.getCause();
            throw new IllegalArgumentException("JWT implementation " + clazz.getName() + " failed to initialize: " + cause, cause);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalArgumentException("JWT implementation " + clazz.getName() + " cannot be instantiated: " + ex, ex);
        }
    }
}
