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
package org.summerboot.jexpress.webserver.multipart;

import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.multipart.HttpPostRequestDecoder;
import org.apache.commons.lang3.StringUtils;

/**
 * @author https://github.com/netty/netty/blob/4.1/codec-http/src/main/java/io/netty/handler/codec/http/multipart/HttpPostRequestDecoder.java
 */
public class MultipartUtil {

    /**
     * Check if the given request is a multipart request
     *
     * @param request
     * @return True if the request is a Multipart request
     * @throws HttpPostRequestDecoder.ErrorDataDecoderException REF284-M7: the request is declared multipart, and its Content-Type can not be understood: the boundary has no value, or a parameter is empty
     *                                                          ({@code multipart/form-data; ;}). The request can not be decoded, answer it with 400
     */
    public static boolean isMultipart(HttpRequest request) {
        String mimeType = request.headers().get(HttpHeaderNames.CONTENT_TYPE);
        final String multiPartHeader = HttpHeaderValues.MULTIPART_FORM_DATA.toString();
        // REF283-V5-09: a media type is case-insensitive, Multipart/Form-Data is a multipart request too (it passed as a normal request to the next handler, and the upload rejector)
        if (mimeType != null && mimeType.regionMatches(true, 0, multiPartHeader, 0, multiPartHeader.length())) {
            return getMultipartDataBoundary(mimeType) != null;
        }
        return false;
    }

    /**
     * REF283-V5-09: the HttpPostRequestDecoder of Netty compares the media type case-sensitively, it takes Multipart/Form-Data for a form and finds no file.
     * The media type is written in lower case, the parameters (the boundary) are not changed.
     */
    public static void normalizeMediaType(HttpRequest request) {
        String contentType = request.headers().get(HttpHeaderNames.CONTENT_TYPE);
        final String multiPartHeader = HttpHeaderValues.MULTIPART_FORM_DATA.toString();
        if (contentType != null && !contentType.startsWith(multiPartHeader)
                && contentType.regionMatches(true, 0, multiPartHeader, 0, multiPartHeader.length())) {
            request.headers().set(HttpHeaderNames.CONTENT_TYPE, multiPartHeader + contentType.substring(multiPartHeader.length()));
        }
    }

    /**
     * Check from the request ContentType if this request is a Multipart
     * request.
     *
     * @param contentType
     * @return an array of String if multipartDataBoundary exists with the
     * multipartDataBoundary as first element, charset if any as second (missing
     * if not set), else null
     */
    protected static String[] getMultipartDataBoundary(String contentType) {
        // Check if Post using "multipart/form-data; boundary=--89421926422648 [; charset=xxx]"
        String[] headerContentType = splitHeaderContentType(contentType);
        final String multiPartHeader = HttpHeaderValues.MULTIPART_FORM_DATA.toString();
        if (headerContentType[0].regionMatches(true, 0, multiPartHeader, 0, multiPartHeader.length())) {
            int mrank;
            int crank;
            final String boundaryHeader = HttpHeaderValues.BOUNDARY.toString();
            if (headerContentType[1].regionMatches(true, 0, boundaryHeader, 0, boundaryHeader.length())) {
                mrank = 1;
                crank = 2;
            } else if (headerContentType[2].regionMatches(true, 0, boundaryHeader, 0, boundaryHeader.length())) {
                mrank = 2;
                crank = 1;
            } else {
                return null;
            }
            String boundary = StringUtils.substringAfter(headerContentType[mrank], '=');
            // REF284-M7: commons-lang3 returns "" for what is not there, Netty's own StringUtil returns null: "boundary=" (no value) went on to boundary.charAt(0), and "boundary=\"" to substring(1, 0):
            // StringIndexOutOfBoundsException, from the first handler of the pipeline, for a request that needs no credentials. It is the error that Netty raises for a boundary without a value.
            if (boundary.length() > 1 && boundary.charAt(0) == '"') {
                String bound = boundary.trim();
                int index = bound.length() - 1;
                if (index > 0 && bound.charAt(index) == '"') {
                    boundary = bound.substring(1, index);
                }
            }
            if (boundary.isEmpty() || "\"".equals(boundary)) {
                throw new HttpPostRequestDecoder.ErrorDataDecoderException("Needs a boundary value");
            }
            final String charsetHeader = HttpHeaderValues.CHARSET.toString();
            if (headerContentType[crank].regionMatches(true, 0, charsetHeader, 0, charsetHeader.length())) {
                String charset = StringUtils.substringAfter(headerContentType[crank], '=');
                if (charset != null) {
                    return new String[]{"--" + boundary, charset};
                }
            }
            return new String[]{"--" + boundary};
        }
        return null;
    }

    /**
     * Split the very first line (Content-Type value) in 3 Strings
     *
     * @return the array of 3 Strings
     * @throws HttpPostRequestDecoder.ErrorDataDecoderException REF284-M7: a parameter is empty ({@code multipart/form-data; ;}). The method that this one was copied from (the HttpPostRequestDecoder of Netty,
     *                                                          which has the same flaw: its own decoder throws it for such a request) took the end of that parameter for a position before its start:
     *                                                          StringIndexOutOfBoundsException, from the first handler of the pipeline, for a request that needs no credentials, which nobody answered
     */
    protected static String[] splitHeaderContentType(String sb) {
        int aStart;
        int aEnd;
        int bStart;
        int bEnd;
        int cStart;
        int cEnd;
        aStart = HttpPostBodyUtil.findNonWhitespace(sb, 0);
        aEnd = sb.indexOf(';');
        if (aEnd == -1) {
            return new String[]{sb, "", ""};
        }
        bStart = HttpPostBodyUtil.findNonWhitespace(sb, aEnd + 1);
        if (aEnd > 0 && sb.charAt(aEnd - 1) == ' ') {
            aEnd--;
        }
        bEnd = sb.indexOf(';', bStart);
        if (bEnd == -1) {
            bEnd = HttpPostBodyUtil.findEndOfString(sb);
            return new String[]{part(sb, aStart, aEnd), part(sb, bStart, bEnd), ""};
        }
        cStart = HttpPostBodyUtil.findNonWhitespace(sb, bEnd + 1);
        if (sb.charAt(bEnd - 1) == ' ') {
            bEnd--;
        }
        cEnd = HttpPostBodyUtil.findEndOfString(sb);
        return new String[]{part(sb, aStart, aEnd), part(sb, bStart, bEnd), part(sb, cStart, cEnd)};
    }

    private static String part(String sb, int start, int end) {
        if (start > end) {
            throw new HttpPostRequestDecoder.ErrorDataDecoderException("Invalid Content-Type: a parameter is empty"); // not the value of the header: it is the client's
        }
        return sb.substring(start, end);
    }
}
