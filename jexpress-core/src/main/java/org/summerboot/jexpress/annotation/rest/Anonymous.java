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
package org.summerboot.jexpress.annotation.rest;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * REF283-V5-D1: the method, or every method of the class that has no security annotation of its own, is public on purpose: no authentication is required.
 * <p>
 * It is one of the four security annotations {@code @RolesAllowed}, {@code @PermitAll}, {@code @DenyAll} and {@code @Anonymous}: only one of them is allowed
 * on the same method or class, and the annotation of the method wins over the annotation of the class.
 * <p>
 * Without {@code security.defaultDeny=true} it only documents the intention (a method without any of the four is public as well, and listed in a warning at startup);
 * with {@code security.defaultDeny=true} a method without any of the four is denied, so this is how a method is kept public.
 * Unlike {@code @PermitAll}, which requires a logged-in caller who has any declared role, nothing is checked.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Anonymous {
}
