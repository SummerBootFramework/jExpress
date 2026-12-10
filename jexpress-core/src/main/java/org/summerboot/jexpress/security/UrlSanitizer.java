/*
 *
 *  * Copyright 2005-2026 Du Law Office - jExpress, The Summer Boot Framework Project
 *  *
 *  * Licensed under the Apache License, Version 2.0 (the "License");
 *  * you may not use this file except in compliance with the License.
 *  * You may obtain a copy of the License at
 *  *
 *  *     https://apache.org
 *  *
 *  * Unless required by applicable law or agreed to in writing, software
 *  * distributed under the License is distributed on an "AS IS" BASIS,
 *  * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  * See the License for the specific language governing permissions and
 *  * limitations under the License.
 *  *
 *
 */
package org.summerboot.jexpress.security;

import org.apache.commons.io.FilenameUtils;
import org.apache.tika.utils.StringUtils;
import org.owasp.encoder.Encode;
import org.summerboot.jexpress.boot.BootConstants;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class UrlSanitizer {
    public record UrlSanitized(String cleanPath, String cleanQuery, String cleanedURL, boolean isPathTraversal) {

    }

    private static final UrlSanitized EMPTY_URL = new UrlSanitized(null, null, null, false);

    /**
     * Clean URL from both XSS and path traversal attacks
     * Example: /../../../../windows/win.ini?q=<script>alert(1)</script>
     * Result: windows/win.ini?q=&lt;script&gt;alert(1)&lt;/script&gt;
     */
    public static UrlSanitized cleanUrl(String url) {
        return cleanUrl(url, BootConstants.ALLOW_ENCODED_PERCENT_IN_PATH);
    }

    public static UrlSanitized cleanUrl(String url, boolean allowEncodedPercentInPath) {
        if (url == null || url.isEmpty()) {
            return EMPTY_URL;
        }

        // 1. Split URL into path and query
        int queryStart = url.indexOf('?');
        String path = queryStart >= 0 ? url.substring(0, queryStart) : url;
        String queryString = queryStart >= 0 ? url.substring(queryStart + 1) : "";

        // 2. Clean path: Remove path traversal using Apache Commons IO
        String cleanPath = cleanPathTraversal(path, allowEncodedPercentInPath);

        // 3. Clean query string: Sanitize XSS using OWASP Encoder
        String cleanQuery = cleanQueryString(queryString);

        // 4. Reconstruct URL
        String cleanedURL = cleanQuery.isEmpty() ? cleanPath : cleanPath + "?" + cleanQuery;

        return new UrlSanitized(cleanPath, cleanQuery, cleanedURL, StringUtils.isBlank(cleanPath));
    }

    /**
     * Remove path traversal using Apache Commons IO FilenameUtils
     */
    private static String cleanPathTraversal(String path, boolean allowEncodedPercentInPath) {
        if (path == null || path.isEmpty()) {
            return "";
        }

        // REF283-18.4: decode exactly once and the result is the path that is used, nothing decodes it again.
        // A '%' left after the decoding is a second encoding layer (%252e) or an invalid escape: rejected, so no
        // later decoder (proxy, QueryStringDecoder, ...) can turn the checked path into a different one.
        // allowEncodedPercentInPath=true keeps a literal '%' (sent as %25): only safe while nothing decodes the returned path again.
        String decoded;
        try {
            decoded = URLDecoder.decode(path, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return "";
        }
        if (!allowEncodedPercentInPath && decoded.indexOf('%') >= 0) {// REF283-18.4
            return "";
        }
        if (hasControlCharacter(decoded)) {// REF283-19.4
            return "";
        }

        // Remove Windows drive letters (C:, D:, etc.)
        decoded = decoded.replaceAll("^[a-zA-Z]:[/\\\\]", "");

        // Use Apache Commons IO to normalize and remove .. and .
        String normalized = FilenameUtils.normalize(decoded, true);

        // If normalization fails (invalid path), return empty
        if (normalized == null) {
            return "";
        }

        return normalized;
        // Remove leading slashes
        //return normalized.replaceAll("^/+", "");
    }

    /**
     * REF283-19.4: a decoded %0d%0a (CR LF) or another control character is never part of a valid path, it would forge lines in the access log (CWE-117)
     * wherever the decoded path is logged. U+2028 and U+2029 are line breaks for many log viewers and parsers.
     */
    private static boolean hasControlCharacter(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isISOControl(c) || c == '\u2028' || c == '\u2029') {
                return true;
            }
        }
        return false;
    }

    /**
     * Sanitize query string from XSS using OWASP Encoder
     */
    private static String cleanQueryString(String queryString) {
        if (queryString == null || queryString.isEmpty()) {
            return "";
        }

        // Parse query parameters
        String[] params = queryString.split("&");
        StringBuilder result = new StringBuilder();

        for (String param : params) {
            if (param.isEmpty()) continue;

            String[] pair = param.split("=", 2);
            String key = pair[0];
            String value = pair.length > 1 ? pair[1] : "";

            // Encode both key and value for HTML ioc
            String encodedKey = Encode.forHtml(key);
            String encodedValue = Encode.forHtml(value);

            if (result.length() > 0) {
                result.append("&");
            }
            result.append(encodedKey);
            if (!value.isEmpty()) {
                result.append("=").append(encodedValue);
            }
        }

        return result.toString();
    }

    /**
     * Alternative: More aggressive XSS cleaning (removes scripts entirely)
     */
    public static UrlSanitized cleanUrlAggressive(String url) {
        if (url == null || url.isEmpty()) {
            return EMPTY_URL;
        }

        int queryStart = url.indexOf('?');
        String path = queryStart >= 0 ? url.substring(0, queryStart) : url;
        String queryString = queryStart >= 0 ? url.substring(queryStart + 1) : "";

        // Clean path
        String cleanPath = cleanPathTraversal(path, BootConstants.ALLOW_ENCODED_PERCENT_IN_PATH);

        // Aggressively remove XSS patterns from query string
        String cleanQuery = removeXssPatterns(queryString);

        String cleanedURL = cleanQuery.isEmpty() ? cleanPath : cleanPath + "?" + cleanQuery;

        return new UrlSanitized(cleanPath, cleanQuery, cleanedURL, StringUtils.isBlank(cleanPath));
    }

    private static String removeXssPatterns(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }

        // Remove script tags and content
        String cleaned = input.replaceAll("(?i)<script[^>]*>.*?</script>", "");
        cleaned = cleaned.replaceAll("(?i)<iframe[^>]*>.*?</iframe>", "");
        cleaned = cleaned.replaceAll("(?i)<object[^>]*>.*?</object>", "");
        cleaned = cleaned.replaceAll("(?i)<embed[^>]*>", "");

        // Remove javascript: protocol
        cleaned = cleaned.replaceAll("(?i)javascript:", "");

        // Remove event handlers
        cleaned = cleaned.replaceAll("(?i)on\\w+\\s*=", "");

        return cleaned;
    }
}