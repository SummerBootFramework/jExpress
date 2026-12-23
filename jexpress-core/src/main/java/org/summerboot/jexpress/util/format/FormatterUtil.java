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
package org.summerboot.jexpress.util.format;

import io.netty.handler.codec.http.QueryStringDecoder;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.security.EncryptionUtil;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;

import static org.summerboot.jexpress.boot.config.ConfigUtil.DECRYPTED_WARPER_PREFIX;
import static org.summerboot.jexpress.boot.config.ConfigUtil.ENCRYPTED_WARPER_PREFIX;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class FormatterUtil {

    protected static Logger log = null;// = LogManager.getLogger(FormatterUtil.class);

    public static final long INT_MASK = 0xFFFFFFFFL;//(long) Integer.MAX_VALUE - (long) Integer.MIN_VALUE;
    public static final int SHORT_MASK = 0xFFFF;
    public static final short BYTE_MASK = 0xFF;
    public static final short NIBBLE_MASK = 0x0F;

    public static final ThreadLocal<DecimalFormat> MONEY_FORMATTER =
            ThreadLocal.withInitial(() -> {
                DecimalFormat df = new DecimalFormat("$#,##0.00"); // In financial microservices, you must use $#,##0.00 (or #,##0.00 without a sign).
                df.setParseBigDecimal(true);
                return df;
            });

    public static final String[] EMPTY_STR_ARRAY = {};
    public static final String REGEX_EMAIL = "^[a-zA-Z0-9_+&*-]+(?:\\.[a-zA-Z0-9_+&*-]+)*@(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,7}$";
    public static final Pattern REGEX_EMAIL_PATTERN = Pattern.compile(REGEX_EMAIL);

    /**
     * 基础格式化方法 (默认不改变原对象的缩放)
     * Basic formatting methods (by default, they do not change the scaling of the original object).
     */
    public static String formatCurrency(BigDecimal amount) {
        if (amount == null) {
            return "0.00";
        }
        return MONEY_FORMATTER.get().format(amount);
    }

    public static String formatCurrencyRetail(BigDecimal amount) {
        return formatCurrency(amount, RoundingMode.HALF_UP);
    }

    public static String formatCurrencyBanker(BigDecimal amount) {
        return formatCurrency(amount, RoundingMode.HALF_EVEN);
    }

    /**
     * 极致性能优化版：先强制高精度舍入，再送入格式化（推荐在高并发下使用）
     * Ultimate performance optimized version: Forces high-precision rounding first, then sends the data for formatting (recommended for use under high concurrency).
     *
     * @param amount       金额
     * @param roundingMode For retail RoundingMode.HALF_UP (四舍五入), For Banker RoundingMode.HALF_EVEN（银行家舍入）
     */
    public static String formatCurrency(BigDecimal amount, RoundingMode roundingMode) {
        if (amount == null) {
            return "0.00";
        }
        // 关键性能点：先截断，让 DecimalFormat 只做字符串拼接，不做数学运算
        BigDecimal scaledAmount = amount.setScale(2, roundingMode);
        return MONEY_FORMATTER.get().format(scaledAmount);
    }

    public static String[] parseLines(String txt) {
        return StringUtils.isBlank(txt) ? EMPTY_STR_ARRAY : txt.split("\\r?\\n");
    }

    public static String[] parseDsv(String dsv, String delimiter) {
        return parseDsv(dsv, delimiter, true);
    }

    public static String[] parseDsv(String dsv, String delimiter, boolean trim) {
        if (StringUtils.isBlank(dsv)) {
            return EMPTY_STR_ARRAY;
        }

        if (trim) {
            // Replace all consecutive spaces or delimiter characters with a single delimiter character
            //String regex = "\\s*" + delimiter + "\\s*";
            String regex = "\\s*+" + delimiter + "\\s*+";
            dsv = dsv.trim().replaceAll(regex, delimiter);
        }
        // Use StringUtils.split, which does not use regular expressions
        return StringUtils.split(dsv, delimiter);
    }

    public static String[] parsePsv(String psv) {
        return parsePsv(psv, true);
    }

    public static String[] parsePsv(String psv, boolean trim) {
        //return StringUtils.isBlank(csv) ? EMPTY_STR_ARRAY : csv.trim().split(REGEX_PSV);
        if (StringUtils.isBlank(psv)) {
            return EMPTY_STR_ARRAY;
        }
        if (trim) {
            // Replace all consecutive spaces or delimiter characters with a single delimiter character
            String regex = "[\\s|]+";
            //String regex = "\\s*+|\\s*+";
            psv = psv.trim().replaceAll(regex, "|");
        }
        // Use StringUtils.split, which does not use regular expressions
        return StringUtils.split(psv, '|');
    }

    public static String[] parseCsv(String csv) {
        return parseCsv(csv, true);
    }

    public static String[] parseCsv(String csv, boolean trim) {
        if (StringUtils.isBlank(csv)) {
            return EMPTY_STR_ARRAY;
        }
        if (trim) {
            // Replace all consecutive spaces or delimiter characters with a single delimiter character
            //String regex = "\\s*,\\s*";
            String regex = "\\s*+,\\s*+";
            csv = csv.trim().replaceAll(regex, ",");
        }
        // Use StringUtils.split, which does not use regular expressions
        return StringUtils.split(csv, ',');
    }

    public static String[] parseURL(String url) {
        return parseURL(url, true);
    }

    public static String[] parseURL(String url, boolean trim) {
        if (StringUtils.isBlank(url)) {
            return EMPTY_STR_ARRAY;
        }
        if (trim) {
            url = normalizeURL(url);
        }
        return StringUtils.split(url, '/');
    }

    private static final Pattern URL_SPACES_AROUND_SLASH = Pattern.compile("\\s*+/\\s*+");

    /**
     * REF283-V5-D2: the URL the way {@link #parseURL(String, boolean)} reads it: without the leading and trailing white spaces, and without the white spaces around every '/'
     */
    public static String normalizeURL(String url) {
        // Replace all consecutive spaces or delimiter characters with a single delimiter character
        return URL_SPACES_AROUND_SLASH.matcher(url.trim()).replaceAll("/");
    }

    @Deprecated
    public static String parseUrlQueryParam(String url, Map<String, String> queryParam) {
        final QueryStringDecoder qd = new QueryStringDecoder(url, StandardCharsets.UTF_8, true);
        Map<String, List<String>> pms = qd.parameters();
        for (String key : pms.keySet()) {
            queryParam.put(key, pms.get(key).get(0));
        }
        String action = qd.path();
        return action;
    }

    @Deprecated
    public static String parseUrlQueryParamEx(String url, Map<String, String> queryParam) {
        String[] request = url.split("\\?", 2);
        String action = request[0];
        String query;
        if (request.length < 2) {
            if (!action.contains("=") && !action.contains("&")) {
                return action;
            }
            action = null;
            query = request[0];
        } else {
            query = request[1];
        }
        //String queryParamString = isUrlEncoded ? URLDecoder.decode(query, StandardCharsets.UTF_8) : query;
        parseFormParam(query, queryParam);
        return action;
    }

    /**
     * Break on #
     *
     * @param formBody
     * @param queryParam
     */
    public static void parseFormParam_Netty(String formBody, Map<String, String> queryParam) {
        QueryStringDecoder qd = new QueryStringDecoder(formBody, StandardCharsets.UTF_8, false);
        Map<String, List<String>> pms = qd.parameters();
        for (String key : pms.keySet()) {
            queryParam.put(key, pms.get(key).get(0));
        }
    }

    /**
     * Will not break on #
     *
     * @param formBody
     * @param queryParam
     */
    public static void parseFormParam(String formBody, Map<String, String> queryParam) {
        String[] pairs = formBody.split("&");
        for (String param : pairs) {
            String[] keyValuePair = param.split("=", 2);
            String key = URLDecoder.decode(keyValuePair[0], StandardCharsets.UTF_8);
            if (keyValuePair.length < 2) {
                queryParam.put(key, "");
            } else {
                String value = keyValuePair[1];
                value = URLDecoder.decode(value, StandardCharsets.UTF_8);
                queryParam.put(key, value);
            }
        }
    }

    public static <T extends Object> String toCSV(Collection<T> a) {
        return a.stream().map(String::valueOf).collect(Collectors.joining(", "));
    }

    public static String[] getEnumNames(Class<? extends Enum<?>> e) {
        //return Arrays.stream(MyEnum.values()).map(MyEnum::name).toArray(String[]::new);
        return Arrays.stream(e.getEnumConstants()).map(Enum::name).toArray(String[]::new);
    }

    public static Pattern INSIDE_PARENTHESES_VALUE = Pattern.compile("\\(([^)]+)\\)");

    public static String getInsideParenthesesValue(String value) {
        String ret = value;
//        Matcher m = INSIDE_PARENTHESES_VALUE.matcher(value);
//        if (m.find()) {
//                ret = m.group(1);
//        }
//        return ret;
        int end = value.lastIndexOf(")");
        if (end >= 0) {
            ret = value.substring(value.indexOf("(") + 1, end);
        }
        return ret;
    }

    public static final String REGEX_FIRST_AND_LAST_B = "\\(.*\\)";

    public static final Pattern REGEX_DEC_PATTERN = Pattern.compile(DECRYPTED_WARPER_PREFIX + REGEX_FIRST_AND_LAST_B);

    public static final Pattern REGEX_ENC_PATTERN = Pattern.compile(ENCRYPTED_WARPER_PREFIX + REGEX_FIRST_AND_LAST_B);

    public static String updateProtectedLine(String line, boolean encrypt) throws GeneralSecurityException {
        Matcher matcher = encrypt
                ? REGEX_DEC_PATTERN.matcher(line)
                : REGEX_ENC_PATTERN.matcher(line);
        if (matcher.find()) {
            String match = matcher.group();
            String converted;
            if (encrypt) {
                converted = EncryptionUtil.encrypt(match, true);
                return line.replace(match, ENCRYPTED_WARPER_PREFIX + "(" + converted + ")");
            } else {
                converted = EncryptionUtil.decrypt(match, true);
                return line.replace(match, DECRYPTED_WARPER_PREFIX + "(" + converted + ")");
            }
        }
        return null;
    }

    @Deprecated
    public static String updateProtectedLine_(String line, boolean encrypt) throws GeneralSecurityException {
        String ret = null;
        int eq = line.indexOf("=");
        if (eq < 0) {
            return null;
        }
        String key = line.substring(0, eq).trim();
        String value = line.substring(++eq).trim();
        if (encrypt && value.startsWith(DECRYPTED_WARPER_PREFIX + "(") && value.endsWith(")")) {
            String encrypted = EncryptionUtil.encrypt(value, true);
            ret = key + "=" + ENCRYPTED_WARPER_PREFIX + "(" + encrypted + ")";
        } else if (!encrypt && value.startsWith(ENCRYPTED_WARPER_PREFIX + "(") && value.endsWith(")")) {
            String decrypted = EncryptionUtil.decrypt(value, true);
            ret = key + "=" + DECRYPTED_WARPER_PREFIX + "(" + decrypted + ")";
        }
        return ret;
    }

    public static String b2n(String s) {
        return StringUtils.isBlank(s) ? null : s.trim();
    }

    /*
     * BindAddresses = 192.168.1.10:8445, 127.0.0.1:8446, 0.0.0.0:8447
     */
    public static Map<String, Integer> parseBindingAddresss(String bindAddresses) {
        Map<String, String> stringMap = parseMap(bindAddresses, true);
        Map<String, Integer> integerMap = stringMap.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey, // key remains the same
                        entry -> Integer.valueOf(entry.getValue()) // convert value to Integer
                ));
        return integerMap;
    }

    public static Map<String, String> parseMap(String mapCVS) {
        return parseMap(mapCVS, true);
    }

    public static Map<String, String> parseMap(String mapCVS, boolean trim) {
        Map<String, String> ret = new HashMap<>();
        String[] mapKeyValues = parseCsv(mapCVS, true);
        for (String mapKeyValue : mapKeyValues) {
            if (trim) {
                //String regex = "\\s*:\\s*";
                String regex = "\\s*+:\\s*+";
                mapKeyValue = mapKeyValue.trim().replaceAll(regex, ":");
            }
            String[] ap = StringUtils.split(mapKeyValue, ':');
            ret.put(ap[0], ap[1]);
        }
        return ret;
    }

    public static String convertTo(String value, String targetCharsetName) throws UnsupportedEncodingException {
        //String rawString = "Fantasticèéçà Entwickeln Sie mit Vergnügen";
        return new String(value.getBytes(targetCharsetName), targetCharsetName);
    }

    public static String base64MimeEncode(byte[] contentBytes) {
        return Base64.getMimeEncoder().encodeToString(contentBytes);
    }

    public static byte[] base64MimeDecode(String encodedMime) {
        return Base64.getMimeDecoder().decode(encodedMime);
    }

    public static String base64Encode(byte[] contentBytes) {
        return Base64.getEncoder().encodeToString(contentBytes);
    }

    public static byte[] base64Decode(String encodedMime) {
        return Base64.getDecoder().decode(encodedMime);
    }

    public static ByteBuffer getByteBufferFromString(String str, final int position, final int limit, final int capacity, ByteOrder byteOrder) {
        if (StringUtils.isBlank(str)) {
            return ByteBuffer.allocate(Math.max(0, capacity));
        }

        Pattern hexPattern = Pattern.compile("0x([0-9A-Fa-f]{2})");
        Matcher hexMatcher = hexPattern.matcher(str);

        List<Byte> byteList = new ArrayList<>();
        while (hexMatcher.find()) {
            byteList.add((byte) Integer.parseInt(hexMatcher.group(1), 16));
        }

        int byteCount = byteList.size();
        int safeCapacityInput = Math.max(0, capacity);
        int safeLimitInput = Math.max(0, limit);
        int safePositionInput = Math.max(0, position);

        int effectiveCapacity = Math.max(safeCapacityInput, Math.max(byteCount, Math.max(safeLimitInput, safePositionInput)));
        ByteBuffer buffer = ByteBuffer.allocate(effectiveCapacity);

        for (Byte b : byteList) {
            buffer.put(b);
        }

        int effectiveLimit = Math.max(byteCount, safeLimitInput);
        effectiveLimit = Math.min(effectiveLimit, effectiveCapacity);

        int effectivePosition = Math.min(safePositionInput, effectiveLimit);

        buffer.limit(effectiveLimit);
        buffer.position(effectivePosition);
        buffer.order(byteOrder);
        return buffer;
    }

    /**
     * @param bi
     * @param format - png
     * @return
     * @throws IOException ImageIO failed to access system cache dir
     */
    public static byte[] toByteArray(BufferedImage bi, String format) throws IOException {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();) {
            ImageIO.write(bi, format, baos);
            byte[] bytes = baos.toByteArray();
            return bytes;
        }
    }

    public static String toString(byte[] byteArray) {
        ByteBuffer buffer = ByteBuffer.allocate(byteArray.length);
        buffer.put(byteArray);
        buffer.flip();
        return toString(buffer, true, true, 10, "\t");
    }

    public static String toString(ByteBuffer buffer) {
        return toString(buffer, true, true, 10, "\t");
    }

    public static String toString(ByteBuffer buffer, boolean showStatus, boolean showHeaderfooter, int numberOfBytesPerLine) {
        return toString(buffer, showStatus, showHeaderfooter, numberOfBytesPerLine, "\t");
    }

    public static String toString(ByteBuffer buffer, boolean showStatus, boolean showHeaderfooter, int numberOfBytesPerLine, String delimiter) {
        return toString(buffer, showStatus, showHeaderfooter, numberOfBytesPerLine, delimiter, BootConstants.BR, "ByteBuffer Contents starts", "ByteBuffer Contents ends");
    }

    public static String toString(ByteBuffer buffer, boolean showStatus, boolean showHeaderfooter, int numberOfBytesPerLine, String delimiter, String br, String header, String footer) {
        if (buffer == null) {
            return "";
        }
        if (br == null) {
            br = BootConstants.BR;
        }
        StringBuilder sb = new StringBuilder();
        if (showStatus) {
            sb.append("ByteBuffer status:")
                    .append(" Order=").append(buffer.order())
                    .append(" Position=").append(buffer.position())
                    .append(" Limit=").append(buffer.limit())
                    .append(" Capacity=").append(buffer.capacity())
                    .append(" Remaining=").append(buffer.remaining())
                    .append(br);
        }
        if (showHeaderfooter) {
            buildHeaderFooter(header, numberOfBytesPerLine, delimiter, sb, br);
        }
        boolean eol = false;
        if (numberOfBytesPerLine > 0) {
            byte[] array = buffer.array();
            for (int i = 0; i < buffer.limit(); i++) {
                eol = (i + 1) % numberOfBytesPerLine == 0;
                //String hexChars = String.format("0x%02X", array[i]);
                // replaced String.format("0x%02X", i) with better performance api, 100 times faster via byte operations: 10k loads performance: 317ms vs 2ms
                char[] hexChars = toString(array[i], true);
                sb.append(hexChars).append(eol ? br : delimiter);
            }
        }
        if (showHeaderfooter) {
            if (!eol) {
                sb.append("\n");
            }
            buildHeaderFooter(footer, numberOfBytesPerLine, delimiter, sb, br);
        }
        return sb.toString();
    }

    public static final short HEX_STRING_SIZE = 4;
    public static final char[] HexArrayIndexTable = "0123456789ABCDEF".toCharArray();

    private static void buildHeaderFooter(String title, int numberOfBytesPerLine, String delimiter, StringBuilder sb, String br) {
        int delimiterSize = delimiter.equals("\t") ? 4 : delimiter.length();
        int lineSize = HEX_STRING_SIZE * numberOfBytesPerLine + delimiterSize * (numberOfBytesPerLine - 1);
        int titleSize = title.length() + 2;
        int totalAsteriskSize = lineSize - titleSize;
        int asteriskSize = Math.max(2, totalAsteriskSize / 2 + totalAsteriskSize % 2);
        String asteriskLine = StringUtils.repeat("*", asteriskSize);
        sb.append(asteriskLine).append(" ").append(title).append(" ").append(asteriskLine).append(br);
    }

    /**
     * replaced String.format("0x%02X", i) with better performance api, 100 times faster via byte operations: 10k loads performance: 317ms vs 2ms
     *
     * @param v
     * @return
     */
    public static char[] toString(byte v, boolean append0x) {
        int b = v & 0xFF;
        char[] hexChars;
        if (append0x) {
            hexChars = new char[4];
            hexChars[0] = '0';
            hexChars[1] = 'x';
            hexChars[2] = HexArrayIndexTable[b >>> 4];
            hexChars[3] = HexArrayIndexTable[b & 0x0F];
        } else {
            hexChars = new char[2];
            hexChars[0] = HexArrayIndexTable[b >>> 4];
            hexChars[1] = HexArrayIndexTable[b & 0x0F];
        }
        return hexChars;
    }

    /**
     * For old Java before Java 17 HexFormat.of().parseHex(s)
     *
     * @param hexString must be an even-length string
     * @return
     */
    public static byte[] parseHex(String hexString) {
        String evenLengthHexString = hexString.replaceAll("0x", "").replaceAll("[^a-zA-Z0-9]", "");//remove "0x" and other delimiters, 0x5A   ,;/n/t|...   0x01 -> 5A01
        int len = evenLengthHexString.length();
        if (len % 2 != 0) {
            throw new IllegalArgumentException("Converted Hex string length=" + len + " and is not an even-length: \n\t arg: " + hexString + "\n\t hex: " + evenLengthHexString);
        }
        String hex = evenLengthHexString.replaceAll("[^a-fA-F0-9]", "");
        if (!evenLengthHexString.equals(hex)) {
            throw new IllegalArgumentException("Invalid Hex string \n\t arg: " + hexString + "\n\t hex: " + evenLengthHexString);
        }
        byte[] data = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            data[i / 2] = (byte) ((Character.digit(evenLengthHexString.charAt(i), 16) << 4)
                    + Character.digit(evenLengthHexString.charAt(i + 1), 16));
        }
        return data;
    }

    public static <T extends Object> Set<T> findDuplicates(List<T> listContainingDuplicates) {
        final Set<T> setToReturn = new HashSet<>();
        final Set<T> set1 = new HashSet<>();

        for (T yourInt : listContainingDuplicates) {
            if (!set1.add(yourInt)) {
                setToReturn.add(yourInt);
            }
        }
        return setToReturn;
    }

    public static String protectContentNumber(String plain, String keyword, String delimiter, String replaceWith) {
        if (StringUtils.isBlank(plain)) {
            return plain;
        }
        String regex = "(?i)" + keyword + "\\s*" + delimiter + "\\s*\"*[0-9]*";
        String replacement = keyword + delimiter + replaceWith;
        return plain.replaceAll(regex, replacement);
    }

    public static String protectContent(String plain, String keyword, String delimiter, String wrapper, String replaceWith) {
        if (StringUtils.isBlank(plain)) {
            return plain;
        }
        if (wrapper == null) {
            wrapper = "";
        }
        final String regex = "(?i)" + keyword + "\\s*" + delimiter + "\\s*" + wrapper + "(\\w*\\s*\\w*(-\\w*)*\\.*!*:*=*\\+*/*@*#*\\$*\\^*&*\\**\\(*\\)*)*" + wrapper;
        final String replacement = keyword + delimiter + replaceWith + wrapper;
        if (log == null) {
            log = LogManager.getLogger(FormatterUtil.class);
        }
        log.trace(() -> "replace " + plain + "\n\t regex=" + regex + "\n\t with=" + replacement);
        return plain.replaceAll(regex, replacement);
    }

    private static final Map<String, Pattern> patternCache = new ConcurrentHashMap<>();

    /**
     * REF284-Minor2: what is between the quotes of a JSON string, up to its closing quote: characters, and escape sequences ({@code \"}, {@code \\}, {@code \n}, {@code \u00e9}...) in which a quote or a backslash does
     * not end the string. The quantifiers are possessive: the matcher does not go back, and does not recurse for every character of the value (a body is as long as the limit of the aggregator, a response is longer).
     */
    private static final String JSON_STRING_CONTENT = "[^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+";

    /**
     * REF284-Minor2: the same in the text that {@link org.summerboot.jexpress.security.SecurityUtil#sanitizeCRLF(String)} made of the JSON (the request body in the log): every quote of it is {@code \"}, every backslash is {@code \\}, a control character or one
     * that is not ASCII is {@code \n}, {@code \t}, {@code \u00e9}... A backslash of the JSON (two characters now) takes the character that it escapes with it. The body is one line of the log: there is no line break in it.
     */
    private static final String SANITIZED_JSON_STRING_CONTENT = "(?:[^\\\\\"\\r\\n]++|\\\\[^\\\\\"\\r\\n]|\\\\\\\\(?:\\\\\\\\|\\\\\"|\\\\?[^\\\\\"\\r\\n]))*+";

    public enum RegexType {
        jsonNumber, jsonString, jsonArray,
        jsonNumberSanitized, jsonStringSanitized, jsonArraySanitized,
        xml, FormParam, Header
    }

    public static Pattern getPattern(String dataFieldName, RegexType type) {
        // Cache and retrieve Pattern
        String key = type + "." + dataFieldName;
        Pattern pattern = patternCache.computeIfAbsent(key, k -> {
            String regex = switch (type) {
                case jsonNumber -> "(\"" + dataFieldName + "\"\\s*:\\s*)(\\d+)";
                case jsonNumberSanitized -> "(\"" + dataFieldName + "\\\\\"\\s*:\\s*)(\\d+)";
                case jsonString -> "(\"" + dataFieldName + "\"\\s*:\\s*\")" + JSON_STRING_CONTENT + "(\")";//("key"\s*:\s*")content(")
                // a value that is not closed (a body that is not JSON, or is cut) ends with its line: it is masked to the end of it, nothing of it is left in the log
                case jsonStringSanitized -> "(\"" + dataFieldName + "\\\\\"\\s*:\\s*\\\\\")" + SANITIZED_JSON_STRING_CONTENT + "(\\\\\"|(?=[\\r\\n])|\\z)";//("key\"\s*:\s*\")content(\"|end of the line)
                case jsonArray -> "(\"" + dataFieldName + "\"\\s*:\\s*\\[)[^\\[]*(\\])";
                case jsonArraySanitized -> "(\"" + dataFieldName + "\\\\\"\\s*:\\s*\\[)[^\\[]*(\\])";
                case xml -> String.format("(<%1$s>)(.*?)(</%1$s>)", Pattern.quote(dataFieldName));
                case FormParam -> "(?i)" + dataFieldName + "=[^&]*";
                case Header -> "(" + Pattern.quote(dataFieldName) + "\\s*:\\s*)([^,\\]]+)";
            };
            return Pattern.compile(regex, Pattern.DOTALL);
        });
        return pattern;
    }

    public static String replaceDataField(RegexType type, String data, String key, String newValue) {
        if (StringUtils.isBlank(data) || StringUtils.isBlank(key)) {
            return data;
        }
        if (newValue == null) {
            newValue = "";
        }

        // Cache and retrieve Pattern
        Pattern pattern = getPattern(key, type);

        Matcher matcher = pattern.matcher(data);
        if (matcher.find()) {
            switch (type) {
                case jsonNumber, jsonNumberSanitized, Header -> {
                    return matcher.replaceAll("$1" + Matcher.quoteReplacement(newValue));
                }
                case xml -> {
                    return matcher.replaceAll("$1" + Matcher.quoteReplacement(newValue) + "$3");
                }
                case FormParam -> {
                    return matcher.replaceAll(key + "=" + newValue);
                }
                default -> {
                    return matcher.replaceAll("$1" + Matcher.quoteReplacement(newValue) + "$2");
                }
            }
        }

        return data;
    }

    public static String replaceDataField(String data, String key, String newValue) {
        String ret = data;
        ret = replaceDataField(RegexType.jsonString, ret, key, newValue);
        ret = replaceDataField(RegexType.jsonStringSanitized, ret, key, newValue);
        ret = replaceDataField(RegexType.jsonNumber, ret, key, newValue);
        ret = replaceDataField(RegexType.jsonNumberSanitized, ret, key, newValue);
        ret = replaceDataField(RegexType.jsonArray, ret, key, newValue);
        ret = replaceDataField(RegexType.jsonArraySanitized, ret, key, newValue);
        ret = replaceDataField(RegexType.xml, ret, key, newValue);
        ret = replaceDataField(RegexType.FormParam, ret, key, newValue);
        ret = replaceDataField(RegexType.Header, ret, key, newValue);
        return ret;
    }

    public static String replaceJsonString(String json, String key, String newValue) {
        String ret = json;
        ret = replaceDataField(RegexType.jsonString, ret, key, newValue);
        ret = replaceDataField(RegexType.jsonStringSanitized, ret, key, newValue);
        return ret;
    }

    public static String replaceJsonNumber(String json, String key, String newValue) {
        String ret = json;
        ret = replaceDataField(RegexType.jsonNumber, ret, key, newValue);
        ret = replaceDataField(RegexType.jsonNumberSanitized, ret, key, newValue);
        return ret;
    }

    public static String replaceJsonArray(String json, String key, String newValue) {
        String ret = json;
        ret = replaceDataField(RegexType.jsonArray, ret, key, newValue);
        ret = replaceDataField(RegexType.jsonArraySanitized, ret, key, newValue);
        return ret;
    }

    public static String replaceXMLValue(String xml, String key, String newValue) {
        return replaceDataField(RegexType.xml, xml, key, newValue);
    }

    public static String preplaceFormParam(String formRequest, String key, String newValue) {
        return replaceDataField(RegexType.FormParam, formRequest, key, newValue);
    }

    public static String replaceJsonString_InString(String json, String key, String replaceWith) {
        final String regex = "(\"" + key + "\\\\\"\\s*:\\s*\\\\\")[^\"]*(\")";
        return json.replaceAll(regex, "$1" + replaceWith + "$2");
    }

    public static String replaceJsonNumber_InString(String json, String key, String replaceWith) {
        String regex = "(\"" + key + "\\\\\"\\s*:\\s*)(\\d+)";
        return json.replaceAll(regex, "$1" + replaceWith);
    }

    public static String[] splitByLength(String plain, int chunckSize) {
        return plain.split("(?<=\\G.{" + chunckSize + "})");
    }

    public static <T> T[] arrayCopy(T[] array1, T[] array2) {
        T[] result = Arrays.copyOf(array1, array1.length + array2.length);
        System.arraycopy(array2, 0, result, array1.length, array2.length);
        return result;
    }

    public static <T> T[] arrayAdd(T[] array1, T newElement) {
        int size = array1.length;
        T[] result = Arrays.copyOf(array1, size + 1);
        result[size] = newElement;
        return result;
    }

    public static Pattern checkValidRegex(String regexString) {
        if (regexString == null || regexString.isEmpty()) {
            return null;
        }

        try {
            return Pattern.compile(regexString);
        } catch (PatternSyntaxException e) {
            // If compilation fails, the string is not a valid regular expression.
            return null;
        }
    }

    /**
     * Converts milliseconds to a clean decimal seconds string without trailing zeros.
     * Examples: 1556 -> "1.556", 1500 -> "1.5", 60000 -> "60"
     */
    public static String formatMillisAsSeconds(long millis) {
        if (millis % 1000 == 0) {
            return Long.toString(millis / 1000);
        }
        return BigDecimal.valueOf(millis, 3).stripTrailingZeros().toPlainString();
    }
}
