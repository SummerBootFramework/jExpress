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
package org.summerboot.jexpress.boot.lifecycle.http;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import jakarta.persistence.PersistenceException;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.Level;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.common.RequestProcessor;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.api.mail.PostOffice;
import org.summerboot.jexpress.integration.HealthMonitor;
import org.summerboot.jexpress.integration.mail.config.SmtpClientConfig;
import org.summerboot.jexpress.util.concurrent.BoundedVirtualThreadExecutor;

import javax.naming.AuthenticationException;
import javax.naming.NamingException;
import javax.naming.ServiceUnavailableException;
import java.io.IOException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 * @version 1.0
 */
@Singleton
public class HttpExceptionHandler implements HttpExceptionListener {

    @Inject
    protected PostOffice po;

    @Override
    public void onActionNotFound(ChannelHandlerContext ctx, HttpHeaders httpRequestHeaders, HttpMethod httpMethod, String httpRequestPath, Map<String, List<String>> queryParams, String httpPostRequestBody, SessionContext context) {
        Err e = new Err(BootErrorCode.AUTH_INVALID_URL, null, null, null, "Action not found: " + httpMethod + " " + httpRequestPath);
        context.error(e).status(HttpResponseStatus.NOT_FOUND).logRequestHeader(false).logRequestBody(false);
    }

    @Override
    public void onNamingException(NamingException ex, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        if (ex instanceof AuthenticationException) {
            Err e = new Err(BootErrorCode.AUTH_LOGIN_FAILED, null, "Authentication failed", null, "Authentication failed: " + httpMethod + " " + httpRequestPath);
            context.error(e).status(HttpResponseStatus.UNAUTHORIZED);
        } else if (ex instanceof ServiceUnavailableException) { // REF284-NM1: ldap.maxConcurrent connections are open (or the directory server is busy): the login is turned away, not failed
            Err e = new Err(BootErrorCode.ACCESS_ERROR_LDAP, null, "LDAP is busy, try again later", ex, "LDAP is busy: " + ex.getMessage());
            context.error(e).status(HttpResponseStatus.SERVICE_UNAVAILABLE).level(Level.WARN).responseHeader(HttpHeaderNames.RETRY_AFTER.toString(), 1);
        } else {
            Throwable cause = ExceptionUtils.getRootCause(ex);
            if (cause == null) {
                cause = ex;
            }
            if (cause instanceof IOException) {// java.net.UnknownHostException
                HealthMonitor.inspect();
                nakFatal(context, HttpResponseStatus.BAD_GATEWAY, BootErrorCode.NETWORK_ERROR, "LDAP " + cause.getClass().getSimpleName(), ex, SmtpClientConfig.cfg.getEmailToAppSupport(), httpMethod + " " + httpRequestPath);
            } else {
                onNamingException(ex, cause, httpMethod, httpRequestPath, context);
            }
        }
    }

    protected void onNamingException(NamingException ex, Throwable cause, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        Err e = new Err(BootErrorCode.ACCESS_ERROR_LDAP, null, null, ex, cause.toString());
        context.error(e).status(HttpResponseStatus.INTERNAL_SERVER_ERROR);
    }

    @Override
    public void onPersistenceException(PersistenceException ex, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        Throwable cause = ExceptionUtils.getRootCause(ex);
        if (cause == null) {
            cause = ex;
        }
        if (cause instanceof IOException) {// java.net.ConnectException
            HealthMonitor.inspect();
            nakFatal(context, HttpResponseStatus.BAD_GATEWAY, BootErrorCode.ACCESS_ERROR_DATABASE, "DB " + cause.getClass().getSimpleName(), ex, SmtpClientConfig.cfg.getEmailToAppSupport(), httpMethod + " " + httpRequestPath);
        } else {
            onPersistenceException(ex, cause, httpMethod, httpRequestPath, context);
        }
    }

    protected void onPersistenceException(PersistenceException ex, Throwable cause, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        Err e = new Err(BootErrorCode.ACCESS_ERROR_DATABASE, null, null, ex, cause.toString());
        context.error(e).status(HttpResponseStatus.INTERNAL_SERVER_ERROR);
    }

    @Override
    public void onHttpConnectTimeoutException(HttpConnectTimeoutException ex, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        HealthMonitor.inspect();
        context.status(HttpResponseStatus.GATEWAY_TIMEOUT)
                .level(Level.WARN)
                .error(new Err(BootErrorCode.HTTP_CONNECTION_TIMEOUT, null, "Http Connection Timeout", ex, "Http Connect Timeout: " + ex.getMessage()));
    }

    @Override
    public void onHttpTimeoutException(HttpTimeoutException ex, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        context.status(HttpResponseStatus.GATEWAY_TIMEOUT)
                .level(Level.WARN)
                .error(new Err(BootErrorCode.HTTP_REQUEST_TIMEOUT, null, "Http Request Timeout", ex, "Http Request Timeout: " + ex.getMessage()));
    }

    @Override
    public void onRejectedExecutionException(Throwable ex, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        context.status(HttpResponseStatus.SERVICE_UNAVAILABLE)
                .level(Level.WARN)
                .error(new Err(BootErrorCode.HTTPCLIENT_TOO_MANY_CONNECTIONS_REJECT, null, "Too many Http client requests, try again later: ", ex, "Too many request, try again later: " + ex.getMessage()));
    }

    @Override
    public void onConnectException(Throwable ex, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        HealthMonitor.inspect();
        nakFatal(context, HttpResponseStatus.BAD_GATEWAY, BootErrorCode.IO_BASE, "Failed to connect: " + ex.getClass().getSimpleName(), ex, SmtpClientConfig.cfg.getEmailToAppSupport(), httpMethod + " " + httpRequestPath);
    }

    @Override
    public void onIOException(Throwable ex, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        HealthMonitor.inspect();
        nakFatal(context, HttpResponseStatus.BAD_GATEWAY, BootErrorCode.IO_BASE, "IO issue: " + ex.getClass().getSimpleName(), ex, SmtpClientConfig.cfg.getEmailToAppSupport(), httpMethod + " " + httpRequestPath);
    }

    @Override
    public void onInterruptedException(InterruptedException ex, HttpMethod httpMethod, String httpRequestPath, SessionContext context) {
        Thread.currentThread().interrupt();
        nakFatal(context, HttpResponseStatus.INTERNAL_SERVER_ERROR, BootErrorCode.APP_INTERRUPTED, "Service Interrupted", ex, SmtpClientConfig.cfg.getEmailToDevelopment(), httpMethod + " " + httpRequestPath);
    }

    @Override
    public void onUnexpectedException(Throwable ex, RequestProcessor processor, ChannelHandlerContext ctx, HttpHeaders httpRequestHeaders, HttpMethod httpMethod, String httpRequestPath, Map<String, List<String>> queryParams, String httpPostRequestBody, SessionContext context) {
        nakFatal(context, HttpResponseStatus.INTERNAL_SERVER_ERROR, BootErrorCode.NIO_UNEXPECTED_PROCESSOR_FAILURE, "Unexpected Failure: " + ex.getClass().getSimpleName(), ex, SmtpClientConfig.cfg.getEmailToDevelopment(), httpMethod + " " + httpRequestPath);
    }

    /**
     * Build negative acknowledgement ioc with exception at FATAL level, no
     * matter ex is null or not
     *
     * @param context
     * @param httpResponseStatus
     * @param appErrorCode
     * @param errorMessage
     * @param ex
     * @param emailTo
     * @param content
     */
    protected void nakFatal(SessionContext context, HttpResponseStatus httpResponseStatus, int appErrorCode, String errorMessage, Throwable ex, Collection<String> emailTo, String content) {
        // 1. build JSON ioc with same app error code and exception
        Err e = new Err(appErrorCode, null, null, ex, errorMessage);
        context.status(httpResponseStatus).level(Level.FATAL).error(e);
        // 2. send sendAlertAsync
        if (po != null && !BoundedVirtualThreadExecutor.isCurrentTaskTimedOut()) { // REF284-NM1: the interrupt of the limit of the time of a task, not a failure: no alert for every request that ran over the limit
            // build email content
            String briefContent = "caller=" + context.callerId() + ", request#" + context.txId() + ": " + content;
            po.sendAlertAsync(emailTo, errorMessage, briefContent, ex, true);
        }
    }

}
