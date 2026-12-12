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
package org.summerboot.jexpress.api.web;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.HttpContent;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpObject;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.LastHttpContent;
import io.netty.handler.codec.http.multipart.Attribute;
import io.netty.handler.codec.http.multipart.DefaultHttpDataFactory;
import io.netty.handler.codec.http.multipart.DiskAttribute;
import io.netty.handler.codec.http.multipart.DiskFileUpload;
import io.netty.handler.codec.http.multipart.FileUpload;
import io.netty.handler.codec.http.multipart.HttpData;
import io.netty.handler.codec.http.multipart.HttpDataFactory;
import io.netty.handler.codec.http.multipart.HttpPostRequestDecoder;
import io.netty.handler.codec.http.multipart.HttpPostRequestDecoder.EndOfDataDecoderException;
import io.netty.handler.codec.http.multipart.InterfaceHttpData;
import io.netty.handler.codec.http.multipart.InterfaceHttpData.HttpDataType;
import io.netty.util.ReferenceCountUtil;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.api.auth.Caller;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.infra.netty.config.NioConfig;
import org.summerboot.jexpress.infra.netty.util.NioHttpUtil;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.webserver.multipart.MultipartUtil;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
//NOT @ChannelHandler.Sharable due to BootHttpFileUploadHandler is stateful
//NOT @Singleton
public abstract class BootHttpFileUploadHandler<T> extends SimpleChannelInboundHandler<HttpObject> {

    protected Logger log = LogManager.getLogger(this.getClass());

    protected static final boolean AUTO_RELEASE = false;
    protected static final boolean USER_DISK = true;
    protected static final HttpDataFactory HDF = new DefaultHttpDataFactory(USER_DISK);
    //protected static final Authenticator auth = new AuthenticatorImplLdap();
    static final AtomicLong COUNTER_UPLOAD_COUNT = new AtomicLong(0);

    protected static final NioConfig uploadCfg = NioConfig.cfg;

    static {
        String tempUploadDir = uploadCfg.getTempUploadDir();
        try {
            Files.createDirectories(Path.of(tempUploadDir));
            DiskFileUpload.deleteOnExitTemporaryFile = true; // should delete file on exit (in normal exit)
            DiskFileUpload.baseDirectory = tempUploadDir; // system temp directory
            DiskAttribute.deleteOnExitTemporaryFile = true; // should delete file on exit (in normal exit)
            DiskAttribute.baseDirectory = tempUploadDir; // system temp directory
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public BootHttpFileUploadHandler() {
        super(AUTO_RELEASE);
    }

    protected HttpRequest request;
    protected boolean isMultipart;
    protected HttpPostRequestDecoder httpDecoder;
    protected long hitIndex;// = NioCounter.COUNTER_BIZ_HIT.incrementAndGet();
    protected SessionContext context;// = SessionContext.build(hitIndex);
    protected HttpData partialContent;
    protected long fileSizeQuota;
    protected Caller caller;
    protected Map<String, String> params;
    /**
     * REF283-16.9: the raw, untrusted file name sent by the client of the file being passed to onFileUploaded; never use it as a path
     */
    protected String originalFileName;
    /**
     * REF283-V5-09: the file part of the current request, it is passed to onFileUploaded when the whole request is received
     */
    protected FileUpload uploadedFile;
    /**
     * REF283-V5-09: the number of the completed file parts of the current request, only one is accepted
     */
    protected int fileCount;
    /**
     * REF283-V5-09: every request gets exactly one response (several responses on a keep-alive connection are paired with the wrong requests)
     */
    protected boolean responseSent;

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable ex) {
        NioHttpUtil.onExceptionCaught(ctx, ex, log);
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        try {
            reset(); // REF283-V6-05: the client is gone in the middle of an upload: cleanFiles() only deletes the temp files, destroy() releases the buffer the decoder holds for the part that is not decoded yet
        } finally {
            ctx.fireChannelInactive();
        }
    }

    @Override
    protected void channelRead0(final ChannelHandlerContext ctx, final HttpObject httpObject) throws IOException {
        if (httpObject instanceof HttpRequest) {
            request = (HttpRequest) httpObject;
            reset();// REF283-18.3: nothing of the previous request on this keep-alive connection survives
            responseSent = false;// REF283-V5-09
            isMultipart = MultipartUtil.isMultipart(request);
            if (isMultipart) {
                MultipartUtil.normalizeMediaType(request); // REF283-V5-09
                //NioCounter.COUNTER_HIT.incrementAndGet();
                hitIndex = COUNTER_UPLOAD_COUNT.incrementAndGet();
                context = SessionContext.build(BootConstants.APP_ID + "-upload" + hitIndex, hitIndex);
                fileSizeQuota = precheck(ctx, request);
                if (fileSizeQuota < 1) {
                    ReferenceCountUtil.release(httpObject);
                    //NioHttpUtil.sendError(ctx, HttpResponseStatus.FORBIDDEN, BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT, "file upload not supported", null);
                    // give it time to flush the error message to client, without blocking the event loop
                    ctx.executor().schedule(() -> ctx.channel().close(), 1, TimeUnit.SECONDS);// the only way to stop uploading is to close socket
                    return;
                }
                httpDecoder = new HttpPostRequestDecoder(HDF, request);
                httpDecoder.setDiscardThreshold(0);
            }
        }
        if (!isMultipart) {
            //pass to next Handler
            ctx.fireChannelRead(httpObject);
            return;
        }
        if (httpObject instanceof HttpContent) {
            if (httpDecoder != null) {
                try {
                    final HttpContent chunk = (HttpContent) httpObject;
                    httpDecoder.offer(chunk);
                    boolean isOverSized = onPartialChunk(ctx, fileSizeQuota);
                    if (isOverSized) {
                        reset();
                        Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT, null, "File size over max allowed size " + fileSizeQuota, null);
                        //SessionContext ioc = SessionContext.build(hitIndex);
                        context.error(err).status(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE);
                        respondOnce(ctx);
                    } else if (fileCount > 1) {
                        // REF283-V5-09: onFileUploaded returns one response, it is not called for any file, the rest of the request is dropped
                        reset();
                        Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_REQUEST, null, "Only one file is accepted per request", null);
                        context.error(err).status(HttpResponseStatus.BAD_REQUEST);
                        respondOnce(ctx);
                    } else if (chunk instanceof LastHttpContent) {
                        onLastChunk(ctx);
                    }
                } finally {
                    ReferenceCountUtil.release(httpObject);
                }
            } else {
                // REF283-16.9: the decoder is gone (upload rejected as oversized, or done): drop the remaining chunks instead of forwarding them to the next handler
                ReferenceCountUtil.release(httpObject);
            }
        }
    }

    protected void reset() {
        //关闭httpDecoder
        if (httpDecoder != null) {
            httpDecoder.cleanFiles();
            httpDecoder.destroy();
        }
        httpDecoder = null;
        partialContent = null;
        params = null;// REF283-18.3
        caller = null;
        originalFileName = null;
        uploadedFile = null;// REF283-V5-09
        fileCount = 0;
    }

    /**
     * REF283-V5-09: sends the response of the current request, only the first call of a request sends it
     */
    protected void respondOnce(ChannelHandlerContext ctx) {
        if (responseSent) {
            return;
        }
        responseSent = true;
        NioHttpUtil.sendResponse(ctx, true, context, null, null);
    }

    protected boolean onPartialChunk(ChannelHandlerContext ctx, long maxAllowedSize) {
        long totalReceivedBytes = 0;
        try {
            while (httpDecoder.hasNext()) {
                InterfaceHttpData data = httpDecoder.next();
                if (data != null) {
                    // check if current HttpData is a FileUpload and previously set as partial
                    if (partialContent == data) {
                        log.info(" 100% (FinalSize: " + partialContent.length() + ")");
                        partialContent = null;
                    }
                    // new value
                    //writeHttpData(data);
                    switch (data.getHttpDataType()) {
                        case Attribute:
                            Attribute attribute = (Attribute) data;
                            String value;
                            try {
                                value = attribute.getValue();
                                if (params == null) {
                                    params = new HashMap<>();
                                }
                                params.put(attribute.getName(), value);
                            } catch (IOException e1) {
                                log.error("read attribute failed", e1);
                            }
                            break;
                        case FileUpload:
                            FileUpload fileUpload = (FileUpload) data;
                            if (fileUpload.isCompleted()) {
                                log.debug("file completed " + fileUpload.length());
                                fileCount++;// REF283-V5-09: onFileUploaded is called when the whole request is received, and for the only file of it
                                if (fileCount == 1) {
                                    uploadedFile = fileUpload;
                                }
                            }
                            break;
                    }
//                    if (data.getHttpDataType() == HttpDataType.Attribute) {
//                        Attribute attribute = (Attribute) data;
//                        String value;
//                        try {
//                            value = attribute.getValue();
//                        } catch (IOException e1) {
//                            log.error("read attribute failed", e1);
//                        }
//                    } else if (data.getHttpDataType() == HttpDataType.FileUpload) {
//                        FileUpload fileUpload = (FileUpload) data;
//                        if (fileUpload.isCompleted()) {
//                            log.debug("file completed " + fileUpload.length());
//                            onFileUploaded(ctx, fileUpload.getFilename(), fileUpload.getFile(), caller);
//                        }
//                    }
                }
            }

            // Check partial decoding for a FileUpload
            InterfaceHttpData data = httpDecoder.currentPartialHttpData();
            if (data != null && HttpDataType.FileUpload.equals(data.getHttpDataType())) {
                if (partialContent == null) {
                    partialContent = (HttpData) data;
                }
            }
            totalReceivedBytes = partialContent == null
                    ? 0
                    : partialContent.length();

        } catch (EndOfDataDecoderException e1) {
            log.debug(BootConstants.BR + BootConstants.BR + "END OF CONTENT CHUNK BY CHUNK" + BootConstants.BR + BootConstants.BR);
        }
        return totalReceivedBytes > maxAllowedSize;
    }

    protected void onLastChunk(ChannelHandlerContext ctx) {
        // REF283-V5-09: the request is complete, exactly one response is sent for it: the result of the only file, or the error
        try {
            if (uploadedFile == null) {
                Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_REQUEST, null, "No file in the multipart request", null);
                context.error(err).status(HttpResponseStatus.BAD_REQUEST);
            } else {
                try {
                    final FileUpload fileUpload = uploadedFile;
                    String clientFileName = fileUpload.getFilename();
                    String safeFileName = SecurityUtil.sanitizeFileName(clientFileName, "upload-" + hitIndex); // REF283-16.9
                    if (!safeFileName.equals(clientFileName)) {
                        log.warn(() -> "upload file name sanitized: " + SecurityUtil.sanitizeCRLF(clientFileName) + " -> " + safeFileName);
                    }
                    originalFileName = clientFileName;
                    T ret = onFileUploaded(ctx, safeFileName, fileUpload.getFile(), params, caller, context);
                    context.response(ret);
                } catch (IOException ex) { // reading the file, or serializing the response (it was swallowed, and the client got no response)
                    log.error("failed to process the uploaded file", ex);
                    Err err = new Err(BootErrorCode.NIO_UNEXPECTED_SERVICE_FAILURE, null, "Failed to process the uploaded file", ex);
                    context.error(err).status(HttpResponseStatus.INTERNAL_SERVER_ERROR);
                }
            }
            respondOnce(ctx);
        } finally {
            reset();
        }
    }

    /**
     * @param ctx
     * @param req
     * @return quota (in bytes) of uploaded file size
     */
    protected long precheck(ChannelHandlerContext ctx, HttpRequest req) {
        if (!isValidRequestPath(req.method(), req.uri(), context)) {
            Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_REQUEST, null, "invalid request:" + req.method() + " " + req.uri(), null);
            context.error(err).status(HttpResponseStatus.BAD_REQUEST);
            NioHttpUtil.sendResponse(ctx, true, context, null, null);
            return 0;
        }

        final HttpHeaders httpHeaders = req.headers();
//            Set<Cookie> cookies;
//            String value = httpHeaders.get(HttpHeaderNames.COOKIE);
//            if (value == null) {
//                cookies = Collections.emptySet();
//            } else {
//                cookies = ServerCookieDecoder.STRICT.decode(value);
//            }

        caller = authenticate(httpHeaders, context);
        if (caller == null) {
            context.error(Err.UNAUTHORIZED_401).status(HttpResponseStatus.UNAUTHORIZED);
            NioHttpUtil.sendResponse(ctx, true, context, null, null);
            return 0;
        }

        long contentLength;
        String cl = httpHeaders.get(HttpHeaderNames.CONTENT_LENGTH);
        try {
            contentLength = Long.parseLong(cl);
        } catch (RuntimeException ex) {
            Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_LENGTH, null, "Invalid header: " + HttpHeaderNames.CONTENT_LENGTH + "=" + cl, ex);
            context.error(err).status(HttpResponseStatus.BAD_REQUEST);
            NioHttpUtil.sendResponse(ctx, true, context, null, null);
            return 0;
        }
        long maxAllowedSize = getCallerFileUploadSizeLimit_Bytes(caller, context);
        if (contentLength > maxAllowedSize) {
            Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT, null, "File size over max allowed size " + maxAllowedSize, null);
            context.error(err).status(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE);
            NioHttpUtil.sendResponse(ctx, true, context, null, null);
            return 0;
        }

        context.clientAcceptContentType(httpHeaders.get(HttpHeaderNames.ACCEPT));

        return maxAllowedSize;
    }

    protected abstract boolean isValidRequestPath(HttpMethod method, String httpRequestPath, SessionContext context);

    protected abstract Caller authenticate(final HttpHeaders httpHeaders, SessionContext context);

    protected abstract long getCallerFileUploadSizeLimit_Bytes(Caller caller, SessionContext context);

    /**
     * @param fileName REF283-16.9: the client file name reduced to a safe single path element (see SecurityUtil.sanitizeFileName), or upload-&lt;n&gt;;
     *                 the raw client value is in {@link #originalFileName} and must not be used as a path
     */
    protected abstract T onFileUploaded(ChannelHandlerContext ctx, String fileName, File file, Map<String, String> params, Caller caller, SessionContext context);

}
