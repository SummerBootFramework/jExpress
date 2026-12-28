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
package org.summerboot.jexpress.infra.netty.util;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelProgressiveFuture;
import io.netty.channel.ChannelProgressiveFutureListener;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.DefaultHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.handler.stream.ChunkedFile;
import io.netty.handler.stream.ChunkedStream;
import io.netty.util.AsciiString;
import jakarta.activation.MimetypesFileTypeMap;
import jakarta.ws.rs.core.MediaType;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.tika.Tika;
import org.summerboot.jexpress.api.cache.SimpleLocalCache;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.ProcessorSettings;
import org.summerboot.jexpress.api.common.ResponseEncoder;
import org.summerboot.jexpress.api.common.ServiceRequest;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.api.rest.ErrorAuditor;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.integration.cache.local.SimpleLocalCacheImpl;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.util.concurrent.LogRateLimiter;
import org.summerboot.jexpress.util.runtime.ApplicationUtil;
import org.summerboot.jexpress.util.time.TimeUtil;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class NioHttpUtil {

    protected static final Logger log = LogManager.getLogger(NioHttpUtil.class.getName());

    //security
    public static final String HTTP_HEADER_AUTH_TOKEN = "Authorization";// "X-AuthToken";// "X_Authorization"; //RFC 7235, sec. 4.2
    public static final String HTTP_HEADER_AUTH_TYPE = "Bearer";// RFC6750, https://tools.ietf.org/html/rfc6750
//    protected static String HeaderName_ServerTimestamp = NioConfig.cfg.getHttpServiceResponseHeaderName_ServerTimestamp();
//    protected static String HeaderName_Reference = NioConfig.cfg.getHttpServiceResponseHeaderName_Reference();

    // <img src="data:image/png;base64,<base64 str here>" alt="Red dot" />
    // <object type="application/pdf" data="data:application/pdf;base64,<base64 str here>"/>
    public static String encodeMimeBase64(File file) throws IOException {
        byte[] contentBytes = Files.readAllBytes(file.toPath());
        return Base64.getMimeEncoder().encodeToString(contentBytes);
    }

    public static String encodeMimeBase64(byte[] contentBytes) {
        return Base64.getMimeEncoder().encodeToString(contentBytes);
    }

    public static byte[] decodeMimeBase64(String contentBase64) {
        return Base64.getMimeDecoder().decode(contentBase64);
    }

    public static void decodeMimeBase64(String contentBase64, File dest) throws IOException {
        byte[] contentBytes = Base64.getMimeDecoder().decode(contentBase64);
        FileUtils.writeByteArrayToFile(dest, contentBytes);
    }

    public static final AsciiString KEEP_ALIVE = new AsciiString("keep-alive");
    public static final AsciiString CONNECTION = new AsciiString("Connection");

    private static void sendRedirect(ChannelHandlerContext ctx, String newUri, HttpResponseStatus status, HttpHeaders responseHeaders) {
        FullHttpResponse resp = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status);//HttpResponseStatus.FOUND, HttpResponseStatus.PERMANENT_REDIRECT : HttpResponseStatus.TEMPORARY_REDIRECT
        if (responseHeaders != null) {
            resp.headers().set(responseHeaders);
        }
        resp.headers().set(HttpHeaderNames.LOCATION, newUri);
        ctx.writeAndFlush(resp).addListener(ChannelFutureListener.CLOSE);
    }

    public static long sendResponse(ChannelHandlerContext ctx, boolean isKeepAlive, final SessionContext sessionContext, final ErrorAuditor errorAuditor, final ProcessorSettings processorSettings) {
        return sendResponse(ctx, isKeepAlive, -1, sessionContext, errorAuditor, processorSettings);
    }

    /**
     * REF284-R3Minor7: the answer says {@code Connection: close}, and the connection is closed {@code closeDelayMillis} after the answer is written, not at once: the client may still be sending a body that
     * nobody reads (an upload that is refused), the bytes that arrive after the close reset the connection, and a client can lose the answer then. The answer of an upload that was refused said keep-alive,
     * and its connection was closed a second later anyway: a client that sent its next request on it lost that request. A file or data is answered as with {@code isKeepAlive = false}.
     *
     * @return the length of the body that was sent
     */
    public static long sendResponseAndCloseLater(ChannelHandlerContext ctx, final SessionContext sessionContext, final ErrorAuditor errorAuditor, final ProcessorSettings processorSettings, long closeDelayMillis) {
        return sendResponse(ctx, false, Math.max(0, closeDelayMillis), sessionContext, errorAuditor, processorSettings);
    }

    /**
     * REF284-R3Minor7: closes the connection after a while, on its event loop: the client has the time to read what was written (it may still be sending what nobody reads, a close at once resets the
     * connection)
     */
    public static void closeLater(Channel channel, long delayMillis) {
        if (delayMillis <= 0) {
            channel.close();
            return;
        }
        try {
            channel.eventLoop().schedule(() -> channel.close(), delayMillis, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ex) { // the event loop is stopped, the connection with it
            channel.close();
        }
    }

    /**
     * @param closeDelayMillis -1: as {@code isKeepAlive} says; otherwise {@code Connection: close} and the connection is closed this long after the answer (see {@link #sendResponseAndCloseLater})
     */
    private static long sendResponse(ChannelHandlerContext ctx, boolean isKeepAlive, long closeDelayMillis, final SessionContext sessionContext, final ErrorAuditor errorAuditor, final ProcessorSettings processorSettings) {
        String headerKey_reference;
        String headerKey_serverTimestamp;
        if (processorSettings == null) {
            headerKey_reference = BootConstants.RESPONSE_HEADER_KEY_REF;
            headerKey_serverTimestamp = BootConstants.RESPONSE_HEADER_KEY_TS;
        } else {
            headerKey_reference = processorSettings.getHttpServiceResponseHeaderName_Reference();
            headerKey_serverTimestamp = processorSettings.getHttpServiceResponseHeaderName_ServerTimestamp();
        }
        sessionContext.responseHeader(headerKey_reference, sessionContext.txId());
        sessionContext.responseHeader(headerKey_serverTimestamp, OffsetDateTime.now().format(TimeUtil.ISO_ZONED_DATE_TIME3));
        final HttpResponseStatus status = sessionContext.status();

        if (sessionContext.file() != null) {
            return sendFile(ctx, isKeepAlive, sessionContext, errorAuditor, processorSettings, sessionContext.responseHeaders());
        }
        if (sessionContext.data() != null) {
            return sendData(ctx, isKeepAlive, sessionContext, errorAuditor, processorSettings, sessionContext.responseHeaders());
        }
        if (sessionContext.redirect() != null) {
            sendRedirect(ctx, sessionContext.redirect(), status, sessionContext.responseHeaders());
            return 0;
        }

        boolean hasErrorContent = StringUtils.isEmpty(sessionContext.txt()) && status.code() >= 400;
        if (hasErrorContent) {
            if (sessionContext.error() == null) {
                sessionContext.error(null);
            }
            String clientAcceptContentType = sessionContext.clientAcceptContentType();
            String errorResponse;
            String errorContentType;
            if (clientAcceptContentType != null && clientAcceptContentType.contains("xml")) {
                errorResponse = sessionContext.error().toXML();
                errorContentType = MediaType.APPLICATION_XML;
            } else {
                errorResponse = sessionContext.error().toJson();
                errorContentType = MediaType.APPLICATION_JSON;
            }
            if (errorAuditor != null) {
                errorResponse = errorAuditor.beforeSendingError(errorResponse);
            }
            sessionContext.response(errorResponse);
            sessionContext.contentType(errorContentType); // REF284-4: after response(), which resets the content type: the answer to an error (the 429 too) was sent with a JSON or XML body and without a Content-Type
        }

        if (HttpResponseStatus.OK.equals(status) && sessionContext.autoConvertBlank200To204() && StringUtils.isEmpty(sessionContext.txt())) {
            sessionContext.status(HttpResponseStatus.NO_CONTENT);
        }
        return sendText(ctx, isKeepAlive, closeDelayMillis, sessionContext.responseHeaders(), sessionContext.status(), sessionContext.txt(), sessionContext.contentType(), sessionContext.charsetName(), true, sessionContext.responseEncoder());
    }

    //protected static final Charset DEFAULT_CHARSET = StandardCharsets.UTF_8;

    public static long sendText(ChannelHandlerContext ctx, boolean isKeepAlive, HttpHeaders serviceHeaders, HttpResponseStatus status, String content, String contentType, String charsetName, boolean flush, ResponseEncoder responseEncoder) {
        return sendText(ctx, isKeepAlive, -1, serviceHeaders, status, content, contentType, charsetName, flush, responseEncoder);
    }

    private static long sendText(ChannelHandlerContext ctx, boolean isKeepAlive, long closeDelayMillis, HttpHeaders serviceHeaders, HttpResponseStatus status, String content, String contentType, String charsetName, boolean flush, ResponseEncoder responseEncoder) {
        if (content == null) {
            content = "";
        }
        if (responseEncoder != null) {
            content = responseEncoder.encode(content);
        }
        //FullHttpResponse resp = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(content.getBytes(CharsetUtil.UTF_8)));
        byte[] contentBytes;
        if (charsetName == null) {
            Charset DEFAULT_CHARSET = NioConfig.cfg.getDefaultResponseCharset();
            contentBytes = content.getBytes(DEFAULT_CHARSET);
            charsetName = DEFAULT_CHARSET.name();
        } else {
            try {
                contentBytes = content.getBytes(charsetName);
            } catch (UnsupportedEncodingException ex) {
                if (log.isWarnEnabled()) {
                    String error = SecurityUtil.sanitizeCRLF("Unsupported Header (Accept-Charset: " + charsetName + "): " + ex.getMessage());
                    log.warn(error);
                }
                Charset DEFAULT_CHARSET = NioConfig.cfg.getDefaultResponseCharset();
                contentBytes = content.getBytes(DEFAULT_CHARSET);
                charsetName = DEFAULT_CHARSET.name();
            }
        }
//        int a = 252;//"ü"
//        byte[] b = {(byte) a};
//        contentBytes = b;
        FullHttpResponse resp = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(contentBytes));
        HttpHeaders h = resp.headers();
        if (serviceHeaders != null) {
            //headers.forEach((k, v) -> h.set(k, v));
            h.set(serviceHeaders);
        }
        if (contentType != null) {
            h.set(HttpHeaderNames.CONTENT_TYPE, contentType + ";charset=" + charsetName);
        }
        int responseDataBytes = resp.content().readableBytes();
        h.set(HttpHeaderNames.CONTENT_LENGTH, String.valueOf(responseDataBytes));

        // send
        if (isKeepAlive) {//HttpUtil.isKeepAlive(req);
            // Add keep alive responseHeader as per:
            // - http://www.w3.org/Protocols/HTTP/1.1/draft-ietf-http-v11-spec-01.html#Connection
            h.set(HttpHeaderNames.CONNECTION, KEEP_ALIVE);
            if (flush) {
                ctx.writeAndFlush(resp);
            } else {
                ctx.write(resp);
            }
        } else {
            // If keep-alive is off, close the connection once the content is fully written. REF284-M7: and say so (the client sees the response of a request that failed to decode, or of HTTP/1.0, end the connection)
            h.set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
            ChannelFuture written = flush ? ctx.writeAndFlush(resp) : ctx.write(resp);
            if (closeDelayMillis < 0) {
                written.addListener(ChannelFutureListener.CLOSE);
            } else {
                written.addListener(f -> closeLater(ctx.channel(), closeDelayMillis)); // REF284-R3Minor7
            }
        }
        if (serviceHeaders != null) {
            serviceHeaders.set(h);
        }
        return responseDataBytes;
    }

    /**
     * REF284-minor4: {@code Connection: keep-alive}, or {@code Connection: close} when the connection ends with the response (the same as {@link #sendText})
     */
    private static void setConnectionHeader(HttpHeaders headers, boolean isKeepAlive) {
        headers.set(HttpHeaderNames.CONNECTION, isKeepAlive ? KEEP_ALIVE : HttpHeaderValues.CLOSE);
    }

    /**
     * REF284-minor4: ends a response that is streamed ({@code ChunkedStream}, {@code ChunkedFile}) with {@code LastHttpContent}: the HTTP encoder needs it to take the next response of the connection (it fails with
     * "unexpected message type" otherwise), and so does {@link org.summerboot.jexpress.infra.netty.handler.HttpPipeliningHandler}, to hand over the next request of a pipelining client. The connection is closed after it
     * only when the request was not keep-alive. It used to be closed after every download, and a {@code sendData} download did not end with a last content at all.
     */
    private static void endStreamedResponse(ChannelHandlerContext ctx, boolean isKeepAlive) {
        ChannelFuture lastContentFuture = ctx.writeAndFlush(LastHttpContent.EMPTY_LAST_CONTENT);
        if (!isKeepAlive) {
            lastContentFuture.addListener(ChannelFutureListener.CLOSE);
        }
    }

    private static long sendData(ChannelHandlerContext ctx, boolean isKeepAlive, final SessionContext context, final ErrorAuditor errorAuditor, final ProcessorSettings processorSettings, HttpHeaders responseHeaders) {
        byte[] data = context.data();
        long dataSize = data.length;
        // 1. 创建 HTTP 响应对象
        /*FullHttpResponse response = new DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                HttpResponseStatus.OK,
                Unpooled.wrappedBuffer(data) // 包装 byte[] 为 ByteBuf
        );
        long dataSize = response.content().readableBytes();*/
        HttpResponse response = new DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK);

        // 2. 设置 HTTP 头信息（让浏览器识别为文件下载）
        HttpHeaders headers = response.headers();
        if (responseHeaders != null) {
            headers.set(responseHeaders); // REF284-minor4: the headers of the server (Strict-Transport-Security, Content-Security-Policy, the reference and the timestamp ...) that every other response has, a download had none. First: set(HttpHeaders) replaces what the headers have
        }
        // REF284-R3Minor6: the content type of the context (response(byte[]) puts application/octet-stream when the application set none), it was always application/octet-stream
        String contentType = context.contentType();
        headers.set(HttpHeaderNames.CONTENT_TYPE, StringUtils.isBlank(contentType) ? HttpHeaderValues.APPLICATION_OCTET_STREAM : contentType);
        headers.set(HttpHeaderNames.CONTENT_LENGTH, dataSize);
        // 设置附件下载的文件名
        String cd = context.contentDescription(); //String.format("attachment; filename=\"%s\"", fileName);
        if (context.isDownloadMode()) {
            if (StringUtils.isBlank(cd)) {
                context.downloadFleName(context.txId());
                cd = context.contentDescription();
            }
            headers.set(HttpHeaderNames.CONTENT_DISPOSITION, cd);
        } // REF284-R3Minor6: shown (downloadMode false), not an attachment: it was a NullPointerException, there is no name of a download to put in the header
        final String contentDisposition = cd == null ? "data of " + context.txId() : cd;
        setConnectionHeader(headers, isKeepAlive); // REF284-minor4

        // 3.1. 只 write，不 flush
        ctx.write(response); // 只 write，不 flush
        // 3.2. 将 byte[] 包装成输入流，并转为 Netty 的 ChunkedStream
        ByteArrayInputStream inputStream = new ByteArrayInputStream(data);
        // 这里的 8192 是每块的大小（8KB），可根据需要调整
        ChunkedStream chunkedStream = new ChunkedStream(inputStream, 8192);
        // 3.3. 写入分块数据，并获取 ChannelFuture
        // ChunkedWriteHandler 会捕获这个对象并分批 flush
        ChannelFuture downloadFuture = ctx.writeAndFlush(chunkedStream, ctx.newProgressivePromise());
        // 3.4. 绑定监听器记录详细过程
        downloadFuture.addListener(new ChannelProgressiveFutureListener() {
            @Override
            public void operationProgressed(ChannelProgressiveFuture future, long progress, long total) {
                // total 会自动对应 fileBytes.length
                double percent = ((double) progress / total) * 100;
                log.debug(() -> contentDisposition + " -> Transfer progress: " + percent + "% " + progress + " / " + total);
            }

            @Override
            public void operationComplete(ChannelProgressiveFuture future) {
                if (future.isSuccess()) {
                    log.debug(() -> contentDisposition + " -> Transfer complete: " + dataSize);
                } else {
                    log.error(() -> contentDisposition + " -> Transfer failed:" + future.cause().getMessage());
                    ctx.close(); // REF284-minor4: the response is cut short (the length that it announced is not reached): nothing can follow it on this connection
                }
            }
        });
        endStreamedResponse(ctx, isKeepAlive); // REF284-minor4
        return dataSize;
    }

    private static long sendFile(ChannelHandlerContext ctx, boolean isKeepAlive, final SessionContext context, final ErrorAuditor errorAuditor, final ProcessorSettings processorSettings, HttpHeaders responseHeaders) {
        HttpResponse response = new DefaultHttpResponse(HttpVersion.HTTP_1_1, context.status());
        HttpHeaders h = response.headers();
        if (responseHeaders != null) {
            h.set(responseHeaders);
        }
        h.set(context.responseHeaders());
        long fileLength = -1;
        RandomAccessFile randomAccessFile = null;
        File file = context.file();
        long dataSize = file.length();
        String filePathRequested = file.getAbsolutePath();
        context.memo("sendFile.requested", filePathRequested);
        String filePathChecked = SecurityUtil.escape4Filename(filePathRequested);
        context.memo("sendFile.checked", filePathRequested);
        file = new File(filePathChecked);
        if (!SecurityUtil.precheckFile(file, context)) {
            File errorFile = buildErrorFile(context);
            if (errorFile.isFile() && !errorFile.getAbsolutePath().equals(filePathRequested)) {
                context.response(errorFile, false);
            } else {
                // REF284-R3M5: no error page that can be sent (it cannot be written: a docroot that is read only; or it is the page that failed the check: a docroot in a hidden folder). The error is
                // answered as text: it was the error page again, and again, until StackOverflowError, and the request had no answer
                dropFailedAnswer(context);
            }
            return sendResponse(ctx, isKeepAlive, context, errorAuditor, processorSettings);
        }

        String filePath = file.getName();
        try {
            randomAccessFile = new RandomAccessFile(file, "r");// CWE-404 False Positive: try with resource will close the IO while the async thread is still using it.
            RandomAccessFile raf = randomAccessFile;
            fileLength = randomAccessFile.length();
            ChunkedFile chunkedFile = new ChunkedFile(randomAccessFile, 0, fileLength, 8192); // REF284-R3M5: before anything is written, so the answer to an IOException is the only answer
            h.set(HttpHeaderNames.CONTENT_LENGTH, fileLength); // REF284-minor4: the connection is not closed after the file any more, so the length ends the response: the length of what ChunkedFile sends
            setConnectionHeader(h, isKeepAlive);
            ctx.write(response);
            // the sending progress
            ChannelFuture downloadFuture = ctx.write(chunkedFile, ctx.newProgressivePromise());
            downloadFuture.addListener(new ChannelProgressiveFutureListener() { // CWE-404 False Positive prove
                @Override
                public void operationProgressed(ChannelProgressiveFuture future, long progress, long total) {
                    // total 会自动对应 fileBytes.length
                    double percent = ((double) progress / total) * 100;
                    log.debug(() -> filePath + " -> Transfer progress: " + percent + "% " + progress + " / " + total);
                }

                @Override
                public void operationComplete(ChannelProgressiveFuture future) {
                    if (future.isSuccess()) {
                        log.debug(() -> filePath + " -> Transfer complete: " + dataSize);
                    } else {
                        log.error(() -> filePath + " -> Transfer failed:" + future.cause().getMessage());
                        ctx.close(); // REF284-minor4: the response is cut short (the length that it announced is not reached): nothing can follow it on this connection
                    }
                }
            });
            endStreamedResponse(ctx, isKeepAlive); // REF284-minor4
        } catch (IOException ex) {
            if (randomAccessFile != null) {
                try {
                    randomAccessFile.close();
                } catch (IOException e) {
                    String error = SecurityUtil.sanitizeCRLF("Failed to close file: " + file.getAbsolutePath());
                    log.error(error, e);
                }
            }
            Err err = new Err(BootErrorCode.NIO_UNEXPECTED_SERVICE_FAILURE, null, "Failed to send file: " + file.getName(), ex, "Failed to send file: " + file.getAbsolutePath());
            // REF284-R3M5: it was response((File) null, false), which does nothing: the file was sent again, and again, until StackOverflowError, and the request had no answer (Too many open files, a file that is
            // locked or deleted after the check)
            dropFailedAnswer(context);
            context.error(err).status(HttpResponseStatus.INTERNAL_SERVER_ERROR);
            return sendResponse(ctx, isKeepAlive, context, errorAuditor, processorSettings);
        }
        return fileLength;
    }

    /**
     * REF284-R3M5: drops what an answer that failed left in the context: the file, the data, the redirect, the text, and the attachment header of a download. What is sent next is the error of the context (the
     * file or the data was sent again, and failed again).
     */
    public static void dropFailedAnswer(final SessionContext context) {
        context.resetResponse(false);
        HttpHeaders headers = context.responseHeaders();
        if (headers != null) {
            headers.remove(HttpHeaderNames.CONTENT_DISPOSITION);
        }
    }

    /**
     * REF284-R3M5: the reference of a request in the body of the last resort, when it is plain text (the one of the framework is digits and a dash): the body is not serialized
     */
    private static final Pattern PLAIN_REF = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    /**
     * REF284-R3M5: the last answer to a request, when the answer of its error failed too (the {@code beforeSendingError} of the application, the serialization of the error, a {@code ResponseEncoder} ... threw).
     * It runs no code of the application, no serialization and no encoder: the status of the error (500 when the status of the context is not a 4xx or a 5xx) with its standard reason, a fixed JSON body with the
     * reference of the request ({@code {"ref":"…","errors":[{"errorDesc":"Internal Server Error"}]}}), the default headers of the server, the header of the reference, and {@code Connection: close}. The connection is
     * closed after it: what failed may have left a part of an answer, and the requests that the client pipelined behind this one are not served (it sends them again, RFC 7230 6.6). When even that cannot be
     * written, the connection is closed: the client sees the end of the connection, it does not wait for the idle timeout. What was sent is put in the context, for the report of the request.
     *
     * @param refHeaderName the name of the header of the reference, null: none
     * @return the length of the body, -1 when nothing could be written
     */
    public static long sendLastResort(final ChannelHandlerContext ctx, final SessionContext context, final String refHeaderName) {
        try {
            int code = context.status() == null ? 500 : context.status().code();
            HttpResponseStatus status = code >= 400 && code <= 599 ? HttpResponseStatus.valueOf(code) : HttpResponseStatus.INTERNAL_SERVER_ERROR;
            String ref = context.txId();
            boolean plainRef = ref != null && PLAIN_REF.matcher(ref).matches();
            String body = (plainRef ? "{\"ref\":\"" + ref + "\"," : "{") + "\"errors\":[{\"errorDesc\":\"" + status.reasonPhrase() + "\"}]}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            FullHttpResponse resp = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, status, Unpooled.wrappedBuffer(bytes));
            HttpHeaders h = resp.headers();
            HttpHeaders serverHeaders = NioConfig.cfg.getServerDefaultResponseHeaders();
            if (serverHeaders != null) {
                h.set(serverHeaders);
            }
            if (plainRef && StringUtils.isNotBlank(refHeaderName)) {
                h.set(refHeaderName, ref);
            }
            h.set(HttpHeaderNames.CONTENT_TYPE, MediaType.APPLICATION_JSON + ";charset=" + StandardCharsets.UTF_8.name());
            h.setInt(HttpHeaderNames.CONTENT_LENGTH, bytes.length);
            h.set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE);
            ctx.writeAndFlush(resp).addListener(ChannelFutureListener.CLOSE);
            context.response(body).contentType(MediaType.APPLICATION_JSON).status(status);
            return bytes.length;
        } catch (Throwable ex) {
            ctx.close();
            return -1;
        }
    }

    public static File buildErrorFile(final SessionContext sessionContext) {
        HttpResponseStatus status = sessionContext.status();
        int errorCode = status.code();
        boolean isDownloadMode = sessionContext.isDownloadMode();
        String errorFileName = errorCode + (isDownloadMode ? ".txt" : ".html");
        final NioConfig nioCfg = NioConfig.cfg;
        String errorPageFolderName = nioCfg.getErrorPageFolderName();
        File errorFile;
        if (StringUtils.isBlank(errorPageFolderName)) {
            errorFile = new File(nioCfg.getDocrootDir() + File.separator + errorFileName).getAbsoluteFile();
        } else {
            errorFile = new File(nioCfg.getDocrootDir() + File.separator + errorPageFolderName + File.separator + errorFileName).getAbsoluteFile();
        }
        if (!errorFile.exists()) {
            errorFile.getParentFile().mkdirs();
            String title = BackOffice.agent.getVersionShort();
            String errorDesc = status.reasonPhrase();
            StringBuilder sb = new StringBuilder();
            Path errorFilePath = errorFile.getAbsoluteFile().toPath();
            try (InputStream ioStream = sessionContext.getClass()
                    .getClassLoader()
                    .getResourceAsStream(ApplicationUtil.RESOURCE_PATH + "HttpErrorTemplate" + (isDownloadMode ? ".txt" : ".html")); InputStreamReader isr = new InputStreamReader(ioStream); BufferedReader br = new BufferedReader(isr);) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append(BootConstants.BR);
                }
                String errorFileContent = sb.toString().replace("${title}", title).replace("${code}", "" + errorCode).replace("${desc}", errorDesc);
                //errorFileContent = errorFileContent..replace("${title}", title);
                Files.writeString(errorFilePath, errorFileContent);
            } catch (IOException ex) {
                String message = title + ": errCode=" + errorCode + ", desc=" + errorDesc;
                Err e = new Err(BootErrorCode.FILE_NOT_FOUND, null, null, ex, "Failed to generate error page:" + errorFile.getName() + ", " + message);
                sessionContext.error(e);
            }
        }
        return errorFile;
    }

    // REF283-V5-01: bounded, and only files that exist are cached (every distinct requested path used to be cached for the TTL, also the ones that do not exist)
    public static final SimpleLocalCache<String, File> WebResourceCache = new SimpleLocalCacheImpl<>(BootConstants.WEB_RESOURCE_CACHE_MAX_ENTRIES);

    public static void sendWebResource(final ServiceRequest request, final SessionContext response) throws IOException {
        String httpRequestPath = request.getHttpRequestPath();
        sendWebResource(httpRequestPath, response);
    }

    public static void sendWebResource(final String httpRequestPath, final SessionContext context) throws IOException {
        HttpHeaders headers = context.requestHeaders();
        if (headers != null) {
            String accept = headers.get(HttpHeaderNames.ACCEPT);
            if (accept != null) {
                accept = accept.toLowerCase();
                if (!accept.contains("html") && !accept.contains("web") && !accept.contains("image") && (accept.contains("json") || accept.contains("xml"))) {
                    var error = new Err(BootErrorCode.NIO_REQUEST_BAD_HEADER, null, "Client request header expect " + HttpHeaderNames.ACCEPT + "=" + accept + ", but request a web resource", null);
                    context.error(error).status(HttpResponseStatus.NOT_FOUND);
                    return;
                }
            }
        }
        File webResourceFile = WebResourceCache.get(httpRequestPath);
        if (webResourceFile == null) {
            webResourceFile = new File(NioConfig.cfg.getDocrootDir(), httpRequestPath);// CWE-73 False Positive
            String requestedPath = webResourceFile.getCanonicalPath();
            // REF283-16.11: compare path elements, not strings ("/docroot-evil" must not match "/docroot")
            java.nio.file.Path docroot = new File(NioConfig.cfg.getDocrootDir()).getCanonicalFile().toPath();
            if (!java.nio.file.Path.of(requestedPath).startsWith(docroot)) {
                Err e = new Err(BootErrorCode.FILE_NOT_ACCESSIBLE, null, null, null, "Invalid request path: " + httpRequestPath);
                context.status(HttpResponseStatus.FORBIDDEN).error(e);
                return;
            }

            if (webResourceFile.isFile()) { // REF283-V5-01: a path that does not exist is not cached
                WebResourceCache.put(httpRequestPath, webResourceFile, BootConstants.WEB_RESOURCE_TTL_MS);
            }
        }
        context.response(webResourceFile, false).level(Level.TRACE);
    }

    /**
     * REF284-minor4: one detector for all the files, Tika is thread-safe ({@link org.summerboot.jexpress.util.io.FileUtil} does the same). A new one for each file cost 0.69 ms, this one 0.15 ms (measured on Tika.detect(File))
     */
    private static final Tika TIKA = new Tika();

    public static String getFileContentType(File file) {
        String mimeType;
        try {
            mimeType = TIKA.detect(file);
        } catch (IOException ex) {
            MimetypesFileTypeMap mimeTypesMap = new MimetypesFileTypeMap();
            mimeType = mimeTypesMap.getContentType(file.getPath());
            if (log.isWarnEnabled()) {
                String error = SecurityUtil.sanitizeCRLF("Failed to get MIME type from " + file.getAbsolutePath() + ": " + ex.getMessage());
                log.warn(error);
            }
        }
        return mimeType;
    }

    protected static final Pattern ALLOWED_FILE_NAME = Pattern.compile("[A-Za-z0-9][-_A-Za-z0-9\\.]*");

    public static String getHttpPostBodyString(FullHttpRequest fullHttpRequest) {
        ByteBuf buf = fullHttpRequest.content();
        String jsonStr = buf.toString(io.netty.util.CharsetUtil.UTF_8);
        //buf.release();
        // REF284-R3Minor3: the body is not logged here: at the debug level it went to the log as it was (passwords, tokens), out of the reach of @Log(requestBody = false) and of the masking of the report
        //log.debug(() -> "\n" + fullHttpRequest.uri() + "\n" + jsonStr);
        return jsonStr;
    }

    public static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8.toString());
        } catch (UnsupportedEncodingException ex) {
            return value;
        }
    }

    // REF284-M7
    private static final LogRateLimiter EXCEPTION_LOG_LIMITER = new LogRateLimiter(1, TimeUnit.SECONDS);

    /**
     * REF284-M7: the exception of a connection that no handler before has handled. It was: a warning with the whole stack trace for every exception of every connection (a client that sends garbage
     * costs the server a log entry of several KB, at no cost for itself), the connection stayed open (after a decoder failure the rest of the stream is garbage, and a request that got no response waited
     * for the idle timeout), and the caller address filter ran first, with its reverse DNS lookup on the event loop when {@code nio.server.filter.CallerAddress.option} is a host name option.
     * <p>
     * Now the connection is always closed: after an exception that nobody handled the state of the pipeline is not known (fail closed). An IOException (the peer is gone: connection reset, broken pipe,
     * a TLS alert) is a debug message. Any other exception is one warning line per second, without the stack trace unless the debug level (or -debug) is on.
     */
    public static void onExceptionCaught(ChannelHandlerContext ctx, Throwable ex, Logger logger) {
        try {
            final String caller = String.valueOf(ctx.channel().remoteAddress());
            if (BootConstants.isDebugMode()) {
                logger.warn(SecurityUtil.sanitizeCRLF(caller + ": " + ex), ex);
            } else if (isCausedByIO(ex)) {
                if (logger.isDebugEnabled()) {
                    logger.debug(SecurityUtil.sanitizeCRLF(caller + ": " + ex));
                }
            } else {
                long held = EXCEPTION_LOG_LIMITER.tryAcquire();
                if (held >= 0) {
                    logger.warn(SecurityUtil.sanitizeCRLF(caller + ": " + ex) + (held > 0 ? " (" + held + " more exceptions of connections were not logged since the last one)" : ""));
                    if (logger.isDebugEnabled()) {
                        logger.debug(SecurityUtil.sanitizeCRLF("stack trace of " + caller), ex);
                    }
                }
            }
        } finally {
            ctx.close();
        }
    }

    private static boolean isCausedByIO(Throwable ex) {
        Throwable t = ex;
        for (int depth = 0; t != null && depth < 8; depth++) {
            if (t instanceof IOException) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }

}
//        List<Integer> failed = rdlList.keySet()
//                .stream()
//                .filter(k -> rdlList.get(k) == null)
//                .sorted()
//                .collect(Collectors.toList());
//        log.error(() -> "RDL Signon failed: " + failed);
//
//        Map<Integer, String> success = rdlList.entrySet()
//                .stream()
//                .filter(e -> e.getValue() != null)
//                .collect(Collectors.toMap(e -> e.getKey(), e -> e.getValue()));
