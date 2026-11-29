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

package test.security;

import org.summerboot.jexpress.security.UrlSanitizer;
import org.testng.annotations.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.testng.Assert.assertEquals;

/**
 * Performance test for UrlSanitizer
 * Tests various URL patterns and measures execution time
 */

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class UrlSanitizerPerformanceTest {

    private static final int WARMUP_ITERATIONS = 1000;
    private static final int TEST_ITERATIONS = 100000;

    // Test URLs representing different scenarios
    private static final String[] TEST_URLS = {
            // Simple clean URLs (best case)
            "/api/users",
            "/api/v1/products/123",
            "/static/css/style.css",

            // URLs with query parameters (common case)
            "/search?q=test&page=1",
            "/api/data?id=123&name=test&limit=10",

            // URLs with XSS attempts (worst case - requires encoding)
            "/search?q=<script>alert(1)</script>",
            "/data?input=<img src=x onerror=alert(1)>",
            "/test?value=javascript:alert(1)",

            // URLs with path traversal (worst case - requires normalization)
            "/../../../../etc/passwd",
            "/../../../windows/win.ini",
            "/app/../../secrets/config",

            // Complex URLs with both XSS and path traversal
            "/../../test?q=<script>alert(1)</script>",
            "/../data?input=<iframe src='evil.com'></iframe>",

            // URLs with encoded characters (requires decoding)
            "/search?q=%3Cscript%3Ealert%281%29%3C%2Fscript%3E",
            "/%2e%2e%2f%2e%2e%2f%2e%2e%2fetc%2fpasswd",

            // Malformed URLs (edge cases)
            "/test?q=%\"<script>alert(1)</script>",
            "/?action:%{(new java.lang.ProcessBuilder(new java.lang.String[]{'id'})).start()}",

            // Long URLs
            "/api/search?q=" + "a".repeat(1000),
            "/path/to/very/long/nested/resource/that/goes/on/and/on/and/on/and/on/test.html?param1=value1&param2=value2&param3=value3"
    };

    @Test
    public void testCleanURL() {
        Map<String, String> testCases = new LinkedHashMap<>();
        // Simple clean URLs (best case)
        testCases.put("/api/users", "/api/users");
        testCases.put("/api/v1/products/123", "/api/v1/products/123");
        testCases.put("/static/css/style.css", "/static/css/style.css");

        // URLs with query parameters (common case)
        testCases.put("/search?q=test&page=1", "/search?q=test&page=1");
        testCases.put("/api/data?id=123&name=test&limit=10", "/api/data?id=123&name=test&limit=10");

        // URLs with XSS attempts (worst case - requires encoding)
        testCases.put("/search?q=<script>alert(1)</script>", "/search?q=&lt;script&gt;alert(1)&lt;/script&gt;");
        testCases.put("/data?input=<img src=x onerror=alert(1)>", "/data?input=&lt;img src=x onerror=alert(1)&gt;");
        testCases.put("/test?value=javascript:alert(1)", "/test?value=javascript:alert(1)");


        // URLs with path traversal (worst case - requires normalization)
        testCases.put("/../../../../etc/passwd", "");
        testCases.put("/../../../windows/win.ini", "");
        testCases.put("/app/../../secrets/config", "");
        testCases.put("/app/../../secrets/config?a=b", "?a=b");
        testCases.put("/%2e%2e%2f%2e%2e%2f%2e%2e%2fetc%2fpasswd?a=b", "?a=b");


        // Complex URLs with both XSS and path traversal
        testCases.put("/../../test?q=<script>alert(1)</script>", "?q=&lt;script&gt;alert(1)&lt;/script&gt;");
        testCases.put("/../data?input=<iframe src='evil.com'></iframe>", "?input=&lt;iframe src=&#39;evil.com&#39;&gt;&lt;/iframe&gt;");


        // URLs with encoded characters (requires decoding)
        testCases.put("/jackrabbit/search.jsp?q=%\"<script>alert(1770213717)</script>", "/jackrabbit/search.jsp?q=%&#34;&lt;script&gt;alert(1770213717)&lt;/script&gt;");
        testCases.put("/search?q=%3Cscript%3Ealert%281%29%3C%2Fscript%3E", "/search?q=%3Cscript%3Ealert%281%29%3C%2Fscript%3E");
        testCases.put("/%2e%2e%2f%2e%2e%2f%2e%2e%2fetc%2fpasswd", "");


        // Malformed URLs (edge cases)
        testCases.put("/test?q=%\"<script>alert(1)</script>", "/test?q=%&#34;&lt;script&gt;alert(1)&lt;/script&gt;");
        testCases.put("/?action:%{(new java.lang.ProcessBuilder(new java.lang.String[]{'id'})).start()}", "/?action:%{(new java.lang.ProcessBuilder(new java.lang.String[]{&#39;id&#39;})).start()}");


        // Long URLs
        testCases.put("/api/search?q=" + "a".repeat(1000), "/api/search?q=" + "a".repeat(1000));
        testCases.put("/path/to/very/long/nested/resource/that/goes/on/and/on/and/on/and/on/test.html?param1=value1&param2=value2&param3=value3", "/path/to/very/long/nested/resource/that/goes/on/and/on/and/on/and/on/test.html?param1=value1&param2=value2&param3=value3");

        // Other
        //testCases.put("/static/cms/news.html?newsitemid=../pricing/default.js?cb=alert(document.domain)//", "");

        for (String receivedURL : testCases.keySet()) {
            String expectedURL = testCases.get(receivedURL);
            String cleanedURL = UrlSanitizer.cleanUrl(receivedURL).cleanedURL();
            System.out.println("receivedURL=" + receivedURL + " cleanedURL=" + cleanedURL);
            assertEquals(cleanedURL, expectedURL);
        }

    }


    @Test
    public void testPerformanceCleanUrl() {
        System.out.println("=== UrlSanitizer.cleanUrl() Performance Test ===\n");

        // Warmup
        System.out.println("Warming up...");
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            for (String url : TEST_URLS) {
                UrlSanitizer.cleanUrl(url);
            }
        }

        // Test each URL pattern
        System.out.println("\nPerformance by URL Pattern:");
        System.out.println("-".repeat(100));

        for (String url : TEST_URLS) {
            long startTime = System.nanoTime();
            for (int i = 0; i < TEST_ITERATIONS; i++) {
                UrlSanitizer.cleanUrl(url);
            }
            long endTime = System.nanoTime();

            double avgTimeNanos = (endTime - startTime) / (double) TEST_ITERATIONS;
            double avgTimeMicros = avgTimeNanos / 1000.0;
            double opsPerSecond = 1_000_000_000.0 / avgTimeNanos;

            String urlDisplay = url.length() > 60 ? url.substring(0, 57) + "..." : url;
            System.out.printf("%-60s | Avg: %8.2f ns (%6.2f μs) | Ops/sec: %12.0f%n",
                    urlDisplay, avgTimeNanos, avgTimeMicros, opsPerSecond);
        }

        // Overall performance test
        System.out.println("\n" + "-".repeat(100));
        System.out.println("\nOverall Performance Test:");
        long totalStartTime = System.nanoTime();
        for (int i = 0; i < TEST_ITERATIONS; i++) {
            for (String url : TEST_URLS) {
                UrlSanitizer.cleanUrl(url);
            }
        }
        long totalEndTime = System.nanoTime();

        double totalAvgTimeNanos = (totalEndTime - totalStartTime) / (double) (TEST_ITERATIONS * TEST_URLS.length);
        double totalAvgTimeMicros = totalAvgTimeNanos / 1000.0;
        double totalOpsPerSecond = 1_000_000_000.0 / totalAvgTimeNanos;

        System.out.printf("Average time per call: %.2f ns (%.2f μs)%n", totalAvgTimeNanos, totalAvgTimeMicros);
        System.out.printf("Operations per second: %.0f%n", totalOpsPerSecond);
        System.out.printf("Total operations: %,d%n", TEST_ITERATIONS * TEST_URLS.length);
        System.out.printf("Total time: %.2f ms%n", (totalEndTime - totalStartTime) / 1_000_000.0);
    }

    @Test
    public void testPerformanceCleanUrlAggressive() {
        System.out.println("\n=== UrlSanitizer.cleanUrlAggressive() Performance Test ===\n");

        // Warmup
        System.out.println("Warming up...");
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            for (String url : TEST_URLS) {
                UrlSanitizer.cleanUrlAggressive(url);
            }
        }

        // Test each URL pattern
        System.out.println("\nPerformance by URL Pattern:");
        System.out.println("-".repeat(100));

        for (String url : TEST_URLS) {
            long startTime = System.nanoTime();
            for (int i = 0; i < TEST_ITERATIONS; i++) {
                UrlSanitizer.cleanUrlAggressive(url);
            }
            long endTime = System.nanoTime();

            double avgTimeNanos = (endTime - startTime) / (double) TEST_ITERATIONS;
            double avgTimeMicros = avgTimeNanos / 1000.0;
            double opsPerSecond = 1_000_000_000.0 / avgTimeNanos;

            String urlDisplay = url.length() > 60 ? url.substring(0, 57) + "..." : url;
            System.out.printf("%-60s | Avg: %8.2f ns (%6.2f μs) | Ops/sec: %12.0f%n",
                    urlDisplay, avgTimeNanos, avgTimeMicros, opsPerSecond);
        }

        // Overall performance test
        System.out.println("\n" + "-".repeat(100));
        System.out.println("\nOverall Performance Test:");
        long totalStartTime = System.nanoTime();
        for (int i = 0; i < TEST_ITERATIONS; i++) {
            for (String url : TEST_URLS) {
                UrlSanitizer.cleanUrlAggressive(url);
            }
        }
        long totalEndTime = System.nanoTime();

        double totalAvgTimeNanos = (totalEndTime - totalStartTime) / (double) (TEST_ITERATIONS * TEST_URLS.length);
        double totalAvgTimeMicros = totalAvgTimeNanos / 1000.0;
        double totalOpsPerSecond = 1_000_000_000.0 / totalAvgTimeNanos;

        System.out.printf("Average time per call: %.2f ns (%.2f μs)%n", totalAvgTimeNanos, totalAvgTimeMicros);
        System.out.printf("Operations per second: %.0f%n", totalOpsPerSecond);
        System.out.printf("Total operations: %,d%n", TEST_ITERATIONS * TEST_URLS.length);
        System.out.printf("Total time: %.2f ms%n", (totalEndTime - totalStartTime) / 1_000_000.0);
    }

    @Test
    public void testMemoryAllocation() {
        System.out.println("\n=== Memory Allocation Test ===\n");

        Runtime runtime = Runtime.getRuntime();

        // Force GC before test
        System.gc();
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        long memoryBefore = runtime.totalMemory() - runtime.freeMemory();

        // Run test
        for (int i = 0; i < 10000; i++) {
            for (String url : TEST_URLS) {
                UrlSanitizer.cleanUrl(url);
            }
        }

        // Force GC after test
        System.gc();
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        long memoryAfter = runtime.totalMemory() - runtime.freeMemory();
        long memoryUsed = memoryAfter - memoryBefore;

        System.out.printf("Memory before: %,d bytes%n", memoryBefore);
        System.out.printf("Memory after: %,d bytes%n", memoryAfter);
        System.out.printf("Memory used: %,d bytes (%.2f MB)%n", memoryUsed, memoryUsed / (1024.0 * 1024.0));
        System.out.printf("Avg memory per operation: %.2f bytes%n", memoryUsed / (10000.0 * TEST_URLS.length));
    }

    @Test
    public void compareMethodPerformance() {
        System.out.println("\n=== Comparing cleanUrl() vs cleanUrlAggressive() ===\n");

        // Warmup
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            for (String url : TEST_URLS) {
                UrlSanitizer.cleanUrl(url);
                UrlSanitizer.cleanUrlAggressive(url);
            }
        }

        // Test cleanUrl
        long startTime1 = System.nanoTime();
        for (int i = 0; i < TEST_ITERATIONS; i++) {
            for (String url : TEST_URLS) {
                UrlSanitizer.cleanUrl(url);
            }
        }
        long endTime1 = System.nanoTime();
        double time1 = (endTime1 - startTime1) / 1_000_000.0;

        // Test cleanUrlAggressive
        long startTime2 = System.nanoTime();
        for (int i = 0; i < TEST_ITERATIONS; i++) {
            for (String url : TEST_URLS) {
                UrlSanitizer.cleanUrlAggressive(url);
            }
        }
        long endTime2 = System.nanoTime();
        double time2 = (endTime2 - startTime2) / 1_000_000.0;

        System.out.printf("cleanUrl():           %.2f ms%n", time1);
        System.out.printf("cleanUrlAggressive(): %.2f ms%n", time2);
        System.out.printf("Difference:           %.2f ms (%.1f%%)%n",
                Math.abs(time2 - time1),
                Math.abs(time2 - time1) / time1 * 100);

        if (time1 < time2) {
            System.out.printf("\ncleanUrl() is %.2fx faster%n", time2 / time1);
        } else {
            System.out.printf("\ncleanUrlAggressive() is %.2fx faster%n", time1 / time2);
        }
    }

}
