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
package org.summerboot.jexpress.security;


import org.apache.commons.io.FilenameUtils;
import org.apache.tika.utils.StringUtils;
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
     * Clean the path of a URL from path traversal, the query string is returned as it is (REF283-D7: it is not HTML-encoded any more,
     * encode the values at the place where they are written into HTML, a value read from the query string is plain data).
     * Example: {@code /../../../../windows/win.ini?q=a%3Cb}
     * Result: cleanPath is empty (rejected), cleanQuery is {@code q=a%3Cb}
     * <p>
     * REF283-V6-03: a path that has a space next to a '/' or at either end after the decoding is rejected as well (cleanPath is empty).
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


        // 3. Query string: kept as it is, the caller decodes it once (REF283-D7)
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
        if (hasSpaceAroundSlash(decoded)) {// REF283-V6-03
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
     * REF283-V6-03: a space next to a '/' or at either end of the decoded path ({@code %20} or {@code +} in the request) is rejected, nothing rewrites it. The request filters, the router and the hooks
     * have to read the same path: a router that dropped the space around the slashes ({@code /%20admin/x} is {@code /admin/x}) would route a path that the filters did not see.
     * The other white space is a control character, rejected before.
     */
    private static boolean hasSpaceAroundSlash(String s) {
        int n = s.length();
        if (n == 0) {
            return false;
        }
        if (s.charAt(0) == ' ' || s.charAt(n - 1) == ' ') {
            return true;
        }
        for (int i = s.indexOf('/'); i >= 0; i = s.indexOf('/', i + 1)) {
            if (i > 0 && s.charAt(i - 1) == ' ' || i < n - 1 && s.charAt(i + 1) == ' ') {
                return true;
            }
        }
        return false;
    }


    /**
     * REF283-D7: the query string is returned unchanged. It used to be HTML-encoded here while it was still percent-encoded, which neither
     * blocked anything ({@code %3Cscript%3E} passed and was decoded afterwards by QueryStringDecoder) nor kept the values intact (a raw {@code '}
     * became {@code &#39;}, and its ampersand split the parameter). A malformed escape ({@code %zz}) is rejected by the QueryStringDecoder of the caller (400).
     */
    private static String cleanQueryString(String queryString) {
        return queryString == null ? "" : queryString;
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
