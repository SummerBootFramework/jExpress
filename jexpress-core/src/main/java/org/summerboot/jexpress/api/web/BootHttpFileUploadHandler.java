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
import io.netty.handler.codec.DecoderException;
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
import org.summerboot.jexpress.infra.netty.handler.HttpIdleStateHandler;
import org.summerboot.jexpress.infra.netty.handler.PipelinedUploadGuard;
import org.summerboot.jexpress.infra.netty.util.NioHttpUtil;
import org.summerboot.jexpress.security.SecurityUtil;
import org.summerboot.jexpress.util.concurrent.LogRateLimiter;
import org.summerboot.jexpress.webserver.multipart.MultipartUtil;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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

    private static final Logger STATIC_LOG = LogManager.getLogger(BootHttpFileUploadHandler.class.getName());

    // REF284-M8: how many uploads are in progress, all the connections together (see nio.server.webserver.upload.MaxConcurrent)
    private static final AtomicInteger ACTIVE_UPLOADS = new AtomicInteger();

    // REF284-R3Minor7: how many uploads of every caller are in progress (see nio.server.webserver.upload.MaxConcurrentPerCaller, callerKey), a caller is removed when it has none
    private static final ConcurrentHashMap<String, Integer> UPLOADS_PER_CALLER = new ConcurrentHashMap<>();

    /**
     * REF284-R3Minor7: the time that the client has to read the answer of an upload that is refused, before its connection is closed (the same as {@link PipelinedUploadGuard})
     */
    protected static final long CLOSE_DELAY_MILLIS = PipelinedUploadGuard.DEFAULT_CLOSE_DELAY_MILLIS;

    private static final LogRateLimiter ERROR_LOG_LIMITER = new LogRateLimiter(1, TimeUnit.SECONDS);

    private static volatile boolean tempDirectoryChecked;

    /**
     * REF284-M8: prepares the folder of the temp files of the uploads (created if it does not exist, it has to be writable). It was done by the static initializer of this class, and when it failed (the
     * folder could not be created) the class was not usable any more (ExceptionInInitializerError, then NoClassDefFoundError for every use), and the handler is created for every new connection: the server
     * started without a message, and closed every connection that it accepted, not only the uploads. It is called when the server starts (see
     * {@link org.summerboot.jexpress.infra.netty.HttpNioChannelInitializer#onServerStart}), so that an unusable folder stops the startup with its reason, and by the constructor when nobody did it
     * (an application that builds its own pipeline, a unit test), where it never throws.
     *
     * @param tempUploadDir the folder, null or blank = the temp folder of the JDK
     * @throws IOException the folder can not be created, or is not writable
     */
    public static synchronized void initTempDirectory(String tempUploadDir) throws IOException {
        tempDirectoryChecked = true;
        if (tempUploadDir == null || tempUploadDir.isBlank()) {
            return;
        }
        Path dir = Path.of(tempUploadDir);
        Files.createDirectories(dir);
        if (!Files.isDirectory(dir) || !Files.isWritable(dir)) {
            throw new IOException("The folder of the temp files of the uploads is not a writable folder: " + dir.toAbsolutePath());
        }
        DiskFileUpload.baseDirectory = tempUploadDir; // the factory creates the files with delete-on-exit off (the static of Netty is not used by it), reset() deletes them as soon as the request is done
        DiskAttribute.baseDirectory = tempUploadDir;
    }

    public BootHttpFileUploadHandler() {
        super(AUTO_RELEASE);
        if (!tempDirectoryChecked) {
            try {
                initTempDirectory(uploadCfg.getTempUploadDir());
            } catch (IOException | RuntimeException ex) {
                STATIC_LOG.error("The folder of the temp files of the uploads can not be used, the uploads fail: " + ex);
            }
        }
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
    /**
     * REF284-M8: this upload holds one of the places for the uploads that are in progress
     */
    private boolean uploadSlot;
    /**
     * REF284-R3Minor7: the caller (see {@link #callerKey}) whose place this upload holds, null = none
     */
    private String callerSlot;
    /**
     * REF284-R3Minor7: the answer said {@code Connection: close}, the connection is closed in a moment: nothing more is read from it
     */
    private boolean closing;
    /**
     * REF284-M8: onPartialChunk found a form field (not a file) that is over {@code nio.server.webserver.upload.MaxAttributeBytes}
     */
    protected boolean attributeTooLarge;

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable ex) {
        NioHttpUtil.onExceptionCaught(ctx, ex, log);
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) throws Exception {
        reset(); // REF284-M8: the place of an upload that is in progress is given back, whatever removes the handler
        super.handlerRemoved(ctx);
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
        if (closing) {
            // REF284-R3Minor7: an upload was refused, the answer said Connection: close: the rest of its body, and a request that a client sends anyway, are dropped until the connection is closed
            ReferenceCountUtil.release(httpObject);
            return;
        }
        if (httpObject instanceof HttpRequest) {
            request = (HttpRequest) httpObject;
            reset();// REF283-18.3: nothing of the previous request on this keep-alive connection survives
            responseSent = false;// REF283-V5-09
            try {
                isMultipart = MultipartUtil.isMultipart(request);
            } catch (DecoderException ex) {
                // REF284-M7: declared multipart, and its boundary has no value: a StringIndexOutOfBoundsException that nobody answered, the request waited for the idle timeout
                isMultipart = true; // the rest of the request is dropped below, it is not for the next handler
                startUpload();
                rejectAndClose(ctx, HttpResponseStatus.BAD_REQUEST, new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_REQUEST, null, "Invalid multipart request", ex));
                return;
            }
            if (isMultipart) {
                if (request.decoderResult().isFailure()) {
                    // REF284-R3Minor7: the HTTP codec gave up on this connection (two Content-Length that differ ...): it drops every byte that comes after, no part of the body ever arrives. It took a
                    // place of the uploads and waited for the end of the body for ever, and a client that sent bytes kept the read timeout away (the bytes are counted before the codec)
                    startUpload();
                    rejectAndClose(ctx, HttpResponseStatus.BAD_REQUEST, new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_REQUEST, null, "Invalid request", request.decoderResult().cause()));
                    ReferenceCountUtil.release(httpObject);
                    return;
                }
                MultipartUtil.normalizeMediaType(request); // REF283-V5-09
                //NioCounter.COUNTER_HIT.incrementAndGet();
                startUpload();
                try {
                    fileSizeQuota = precheck(ctx, request);
                } catch (RuntimeException ex) { // REF284-M7: the methods of the application (authenticate, isValidRequestPath, ...) are not answered by anybody when they throw
                    logError("The pre-check of an upload failed", ex);
                    rejectAndClose(ctx, HttpResponseStatus.INTERNAL_SERVER_ERROR, new Err(BootErrorCode.NIO_UNEXPECTED_SERVICE_FAILURE, null, "Failed to serve client request", ex));
                    return;
                }
                if (fileSizeQuota < 1) {
                    ReferenceCountUtil.release(httpObject);
                    //NioHttpUtil.sendError(ctx, HttpResponseStatus.FORBIDDEN, BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT, "file upload not supported", null);
                    // the only way to stop uploading is to close socket: a while after the answer (precheck answered it with Connection: close), so that the client can read it
                    if (!closing) { // REF284-R3Minor7: a precheck of the application that answered on its own
                        closing = true;
                        NioHttpUtil.closeLater(ctx.channel(), CLOSE_DELAY_MILLIS);
                    }
                    return;
                }
                String full = acquireUploadSlot(); // REF284-M8, REF284-R3Minor7
                if (full != null) {
                    rejectAndClose(ctx, HttpResponseStatus.TOO_MANY_REQUESTS, new Err(BootErrorCode.NIO_TOO_MANY_REQUESTS, null, full, null));
                    return;
                }
                try {
                    httpDecoder = new HttpPostRequestDecoder(HDF, request);
                    httpDecoder.setDiscardThreshold(0);
                } catch (RuntimeException ex) { // REF284-M8, REF284-M7: the decoder of Netty parses the headers of the request: a DecoderException, and the StringIndexOutOfBoundsException of its own parsing of the Content-Type
                    rejectAndClose(ctx, HttpResponseStatus.BAD_REQUEST, new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_REQUEST, null, "Invalid multipart request", ex));
                    return;
                }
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
                    if (chunk.decoderResult().isFailure()) {
                        // REF284-R3Minor7: a part of the body that the HTTP codec could not read (a chunk of a size that is not valid ...): the codec drops the rest of the connection. It was the end of the body,
                        // and the upload was done with what had arrived (onFileUploaded, with a file that is not the one that was sent)
                        rejectAndClose(ctx, HttpResponseStatus.BAD_REQUEST, new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_REQUEST, null, "Invalid request", chunk.decoderResult().cause()));
                        return;
                    }
                    boolean isOverSized;
                    try {
                        httpDecoder.offer(chunk);
                        isOverSized = onPartialChunk(ctx, fileSizeQuota);
                    } catch (DecoderException ex) {
                        onDecodeFailure(ctx, ex); // REF284-M8
                        return;
                    } catch (RuntimeException ex) { // REF284-M7: what the decoder of Netty does not wrap (a body that it can not read), nobody answered it
                        onDecodeFailure(ctx, new DecoderException(ex));
                        return;
                    }
                    if (isOverSized) {
                        final String message = attributeTooLarge ? "A form field is over the max allowed size " + uploadCfg.getUploadMaxAttributeBytes() : "File size over max allowed size " + fileSizeQuota;
                        reset();
                        Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT, null, message, null);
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

    private void startUpload() {
        hitIndex = COUNTER_UPLOAD_COUNT.incrementAndGet();
        context = SessionContext.build(BootConstants.APP_ID + "-upload" + hitIndex, hitIndex);
    }

    /**
     * REF284-M8: the body is not a valid multipart body (ErrorDataDecoderException: the decoder was left in the middle of it), it has too many fields, or the temp file can not be written. It was an exception
     * that nobody answered: the client waited for a response that never came. Now it is 400 (500 when it is the disk), and the rest of the request is dropped, as for a file that is too large.
     */
    protected void onDecodeFailure(ChannelHandlerContext ctx, DecoderException ex) {
        reset();
        if (ex.getCause() instanceof IOException) { // the temp file: the disk is full, or the folder is gone
            logError("Failed to store the data of an upload", ex);
            context.error(new Err(BootErrorCode.NIO_UNEXPECTED_SERVICE_FAILURE, null, "Failed to store the uploaded file", ex)).status(HttpResponseStatus.INTERNAL_SERVER_ERROR);
        } else {
            log.debug(() -> "invalid multipart request: " + ex);
            context.error(new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_REQUEST, null, "Invalid multipart request", ex)).status(HttpResponseStatus.BAD_REQUEST);
        }
        respondOnce(ctx);
    }

    /**
     * REF284-M7: answers the request, and closes the connection a second later (the rest of the request is not read, closing at once may reset the connection before the client has read the answer).
     * REF284-R3Minor7: the answer says {@code Connection: close} (it said keep-alive), and nothing more is read from the connection
     */
    protected void rejectAndClose(ChannelHandlerContext ctx, HttpResponseStatus status, Err err) {
        reset();
        context.error(err).status(status);
        answerAndClose(ctx);
    }

    /**
     * REF284-R3Minor7: sends the answer of the request (once) with {@code Connection: close}, and closes the connection {@link #CLOSE_DELAY_MILLIS} after it is written: the client may still be sending the
     * body, closing at once can reset the connection before the client has read the answer. It said keep-alive, and the connection was closed a second later anyway: a client that sent its next request on it
     * lost that request.
     */
    protected void answerAndClose(ChannelHandlerContext ctx) {
        closing = true;
        if (responseSent) {
            NioHttpUtil.closeLater(ctx.channel(), CLOSE_DELAY_MILLIS);
            return;
        }
        responseSent = true;
        NioHttpUtil.sendResponseAndCloseLater(ctx, context, null, null, CLOSE_DELAY_MILLIS);
    }

    private void logError(String message, Throwable ex) {
        long held = ERROR_LOG_LIMITER.tryAcquire(); // an authenticated client can send them one after the other
        if (held >= 0) {
            log.error(message + (held > 0 ? " (" + held + " more were not logged since the last one)" : ""), ex);
        }
    }

    /**
     * REF284-M8: one of the {@code nio.server.webserver.upload.MaxConcurrent} places for the uploads that are in progress, all the connections together: every one of them holds a file on the disk, of up to
     * the size that {@link #getCallerFileUploadSizeLimit_Bytes} allows. REF284-R3Minor7: and one of the {@code nio.server.webserver.upload.MaxConcurrentPerCaller} places of its caller (see
     * {@link #callerKey}): a caller could take all the places, an upload keeps its place as long as it sends, however slowly. The places are given back by {@link #reset()}.
     *
     * @return null when the upload has its places, otherwise why it has not
     */
    private String acquireUploadSlot() {
        int max = uploadCfg.getUploadMaxConcurrent();
        if (max > 0) {
            if (ACTIVE_UPLOADS.incrementAndGet() > max) {
                ACTIVE_UPLOADS.decrementAndGet();
                return "Too many uploads in progress, try again later";
            }
            uploadSlot = true;
        }
        int maxPerCaller = uploadCfg.getUploadMaxConcurrentPerCaller();
        String key = maxPerCaller > 0 ? callerKey(caller) : null;
        if (key != null) {
            boolean[] acquired = {false};
            UPLOADS_PER_CALLER.compute(key, (k, n) -> {
                int current = n == null ? 0 : n;
                if (current >= maxPerCaller) {
                    return n;
                }
                acquired[0] = true;
                return current + 1;
            });
            if (!acquired[0]) {
                return "Too many uploads in progress for the caller, try again later";
            }
            callerSlot = key;
        }
        return null;
    }

    /**
     * REF284-R3Minor7: what the uploads of a caller are counted by ({@code nio.server.webserver.upload.MaxConcurrentPerCaller}): its tenant and its uid
     *
     * @param caller the caller that {@link #authenticate} gave
     * @return null: the upload is not counted for a caller
     */
    protected String callerKey(Caller caller) {
        return caller == null ? null : caller.getTenantId() + "/" + caller.getUid();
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
        attributeTooLarge = false;
        if (uploadSlot) { // REF284-M8
            uploadSlot = false;
            ACTIVE_UPLOADS.decrementAndGet();
        }
        if (callerSlot != null) { // REF284-R3Minor7
            UPLOADS_PER_CALLER.computeIfPresent(callerSlot, (k, n) -> n <= 1 ? null : n - 1);
            callerSlot = null;
        }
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
        final long maxAttributeBytes = uploadCfg.getUploadMaxAttributeBytes(); // REF284-M8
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
                            if (maxAttributeBytes > 0 && attribute.length() > maxAttributeBytes) {
                                // REF284-M8: only the file was measured, and getValue() reads the whole value of a field into the heap (up to the size that the caller may upload, for every request at the same time)
                                attributeTooLarge = true;
                                return true;
                            }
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
            } else if (data != null && maxAttributeBytes > 0 && HttpDataType.Attribute.equals(data.getHttpDataType()) && ((HttpData) data).length() > maxAttributeBytes) {
                attributeTooLarge = true; // REF284-M8: the field that is still being received is too large already, the rest of it is not written to the disk
                return true;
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
        // REF284-M5: the request is in progress while the application works on its file (onFileUploaded): the idle timeout does not close the connection, and a server that shuts down waits for it
        HttpIdleStateHandler.requestStarted(ctx.channel());
        try {
            completeUpload(ctx);
        } finally {
            HttpIdleStateHandler.requestEndedAfterTheAnswer(ctx); // REF284-R3Minor9: after the write of the answer (a task of the event loop when this handler runs on the handler executor), it was at once
        }
    }

    private void completeUpload(ChannelHandlerContext ctx) {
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
                } catch (IOException | RuntimeException ex) { // reading the file, or serializing the response (it was swallowed, and the client got no response). REF284-M7: and the application's onFileUploaded: nobody answered when it threw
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
        // REF284-R3Minor7: a refused upload is answered with Connection: close (answerAndClose), the client is still sending its body: it said keep-alive, and the connection was closed a second later
        if (!isValidRequestPath(req.method(), req.uri(), context)) {
            Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_REQUEST, null, "invalid request:" + req.method() + " " + req.uri(), null);
            context.error(err).status(HttpResponseStatus.BAD_REQUEST);
            answerAndClose(ctx);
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
            answerAndClose(ctx);
            return 0;
        }

        long contentLength;
        String cl = httpHeaders.get(HttpHeaderNames.CONTENT_LENGTH);
        try {
            contentLength = Long.parseLong(cl);
        } catch (RuntimeException ex) {
            Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_BAD_LENGTH, null, "Invalid header: " + HttpHeaderNames.CONTENT_LENGTH + "=" + cl, ex);
            context.error(err).status(HttpResponseStatus.BAD_REQUEST);
            answerAndClose(ctx);
            return 0;
        }
        long maxAllowedSize = getCallerFileUploadSizeLimit_Bytes(caller, context);
        if (contentLength > maxAllowedSize) {
            Err err = new Err(BootErrorCode.NIO_FILE_UPLOAD_EXCEED_SIZE_LIMIT, null, "File size over max allowed size " + maxAllowedSize, null);
            context.error(err).status(HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE);
            answerAndClose(ctx);
            return 0;
        }

        context.clientAcceptContentType(httpHeaders.get(HttpHeaderNames.ACCEPT));

        return maxAllowedSize;
    }

    /**
     * REF284-M1: like {@link #onFileUploaded}, it is called by a thread of the handler executor ({@code nio.server.HandlerExecutor.Size}), it may call a database or a directory service
     */
    protected abstract boolean isValidRequestPath(HttpMethod method, String httpRequestPath, SessionContext context);

    /**
     * REF284-M1: like {@link #onFileUploaded}, it is called by a thread of the handler executor ({@code nio.server.HandlerExecutor.Size}), it may call a database or a directory service
     */
    protected abstract Caller authenticate(final HttpHeaders httpHeaders, SessionContext context);

    /**
     * REF284-M1: like {@link #onFileUploaded}, it is called by a thread of the handler executor ({@code nio.server.HandlerExecutor.Size}), it may call a database or a directory service
     */
    protected abstract long getCallerFileUploadSizeLimit_Bytes(Caller caller, SessionContext context);

    /**
     * Called once for the only file of a request, when the whole request is received.
     * <p>
     * REF284-M1: it is called by a thread of the handler executor ({@code nio.server.HandlerExecutor.Size}), not by the event loop, so a call that takes a while (a database, a virus scan) does not stop the
     * other connections of the event loop; it still delays the uploads that run on the same thread, keep it short. With {@code HandlerExecutor.Size=0} it is the event loop of the channel again, and it must
     * not block.
     * <p>
     * REF284-M1: {@code file} is a temp file of the upload, it is deleted when this method returns ({@link #reset()}). Move or copy it inside this method: a task that is started from here and that reads
     * the file later finds it gone.
     *
     * @param fileName REF283-16.9: the client file name reduced to a safe single path element (see SecurityUtil.sanitizeFileName), or upload-&lt;n&gt;;
     *                 the raw client value is in {@link #originalFileName} and must not be used as a path
     */
    protected abstract T onFileUploaded(ChannelHandlerContext ctx, String fileName, File file, Map<String, String> params, Caller caller, SessionContext context);

}
