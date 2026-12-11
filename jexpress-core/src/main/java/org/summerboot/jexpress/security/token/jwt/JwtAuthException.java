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

/**
 * Library-neutral JWT failure (invalid signature, malformed token, unsupported key...), implementations wrap their own exceptions into it.
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class JwtAuthException extends RuntimeException {
    private static final int MAX_SAFE_LENGTH = 100;

    public JwtAuthException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * REF283-15: a value taken from a token (iss, kid, alg, jti...) must not be put into a message or log as it is: control characters (e.g. CR/LF) could forge log lines,
     * and a huge value would bloat the log.
     *
     * @return the value with every control character replaced by ?, cut to 100 characters (then ends with ...), "null" for null
     */
    public static String safe(Object value) {
        return safe(value, MAX_SAFE_LENGTH);
    }

    /**
     * @param maxLength longer values are cut, e.g. 100 for an id, more for the message of a parser
     */
    public static String safe(Object value, int maxLength) {
        if (value == null) {
            return "null";
        }
        String s = value.toString();
        boolean cut = s.length() > maxLength;
        int n = Math.min(s.length(), maxLength);
        StringBuilder sb = new StringBuilder(n + 3);
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            sb.append(Character.isISOControl(c) || c == '\u2028' || c == '\u2029' ? '?' : c);
        }
        return cut ? sb.append("...").toString() : sb.toString();
    }
}
