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
package org.summerboot.jexpress.integration.mail;

import com.google.inject.Singleton;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.api.common.Err;
import org.summerboot.jexpress.api.mail.PostOffice;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.boot.BootConstants;
import org.summerboot.jexpress.boot.SummerApplication;
import org.summerboot.jexpress.integration.mail.config.SmtpClientConfig;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
@Singleton
public class BootPostOfficeImpl implements PostOffice {

    protected String appVersion = BootConstants.VERSION;

    @Override
    public void setAppVersion(String appVersion) {
        this.appVersion = appVersion;
    }

    protected Logger log = LogManager.getLogger(getClass());

    /**
     * Update alert subject
     *
     * @param subject
     * @return
     */
    protected String updateAlertEmailSubject(String subject) {
        return "Alert@" + SummerApplication.HOST + " " + appVersion + "[" + BootConstants.APP_ID + "] - " + subject + " [" + OffsetDateTime.now() + "]";
    }

    /**
     * Update alert content
     *
     * @param content
     * @param cause
     * @return
     */
    protected String updateAlertContent(String content, Throwable cause) {
        if (cause == null) {
            return content;
        } else {
            return content + "\n\n" + ExceptionUtils.getStackTrace(cause);
        }
    }

    @Override
    public void sendAlertAsync(Collection<String> to, final String subject, final String content, final Throwable cause, boolean debouncing) {
        sendAlert(to, subject, content, cause, debouncing, true);
    }

    @Override
    public void sendAlertSync(Collection<String> to, final String subject, final String content, final Throwable cause, boolean debouncing) {
        sendAlert(to, subject, content, cause, debouncing, false);
    }

    /**
     * The implementation of both sendAlertAsync and sendAlertSync
     *
     * @param to
     * @param subject
     * @param content
     * @param cause
     * @param debouncing
     * @param async
     */
    @Override
    public void sendAlert(Collection<String> to, final String subject, final String content, final Throwable cause, boolean debouncing, boolean async) {
        if (debouncing) {
            String key = subject;
            Throwable rootCause = ExceptionUtils.getRootCause(cause);
            if (rootCause == null) {
                rootCause = cause;
            }
            if (rootCause != null) {
                key = key + rootCause.getClass().getName();
            }
            if (debounced(key, SmtpClientConfig.cfg.getEmailAlertDebouncingIntervalMinutes())) {
                return;
            }
        }
        sendEmail(to, updateAlertEmailSubject(subject), updateAlertContent(content, cause), false, async);
    }

    @Override
    public boolean sendEmailAsync(Collection<String> to, String subject, String content, boolean isHTMLFormat) {
        return this.sendEmail(to, subject, content, isHTMLFormat, true);
    }

    @Override
    public boolean sendEmailSync(Collection<String> to, String subject, String content, boolean isHTMLFormat) {
        return this.sendEmail(to, subject, content, isHTMLFormat, false);
    }

    @Override
    public boolean sendEmail(Collection<String> to, String subject, String content, boolean isHTMLFormat, boolean async) {
        Email email = Email.compose(subject, content, isHTMLFormat ? Email.Format.html : Email.Format.text).to(to);
        if (to == null || to.isEmpty()) {
            log.warn(() -> "unknown recipient: " + email);
            return false;
        }

        boolean success = false;
        try {
            if (async) {
                Runnable postman = () -> {
                    try {
                        email.send(SmtpClientConfig.cfg.getMailSession());
                    } catch (Exception ex) {
                        log.fatal(sendFailureMessage(SmtpClientConfig.cfg.getSmtpServer(), ex), ex);
                    }
                };
                BackOffice.execute(postman);
            } else {
                email.send(SmtpClientConfig.cfg.getMailSession());
            }
            success = true;
        } catch (Exception ex) {
            log.fatal(sendFailureMessage(SmtpClientConfig.cfg.getSmtpServer(), ex), ex);
        }
        return success;
    }

    /**
     * The log message of an email that cannot be sent: the SMTP server (host:port) and the root cause. The exception of JavaMail around the root cause has the host
     * and port only for a connection failure, so without the server a TLS, authentication or timeout failure does not tell which server it is about.
     *
     * @param smtpServer host:port
     * @param ex
     * @return
     */
    protected String sendFailureMessage(String smtpServer, Throwable ex) {
        return "Failed to send email via " + smtpServer + ": " + ExceptionUtils.getRootCause(ex);
    }

    protected final Map<String, Long> debouncingData = new ConcurrentHashMap<>();

    protected boolean debounced(String key, int ttlMinute) {
        long now = System.currentTimeMillis();
        long ttl = now + ttlMinute * 60000;
        clean(now);
        Long existingTTL = debouncingData.putIfAbsent(key, ttl);
//        if (existingTTL == null) {
//            return false;
//        }
//        if (existingTTL < now) {
//            debouncingData.put(key, ttl);
//            return false;
//        }
//        return true;
        return existingTTL != null;
    }

    protected void clean(long now) {
        debouncingData.keySet().forEach(key -> {
            Long existingTTL = debouncingData.get(key);
            if (existingTTL == null || existingTTL < now) {
                debouncingData.remove(key);
            }
        });
    }

    @Override
    public List<Err> ping(String... emails) {
        Set<String> r = Set.of(emails);
        Err e = null;
        boolean success = sendEmailSync(r, "[Ping] " + appVersion, "just to test if you can receive this email.", false);
        if (!success) {
            e = new Err(BootErrorCode.ACCESS_ERROR_SMTP, null, "Mail Access Error - failed to send test email to app support", null, null);
        }
        List<Err> errors = null;
        if (e != null) {
            errors = new ArrayList<>();
            errors.add(e);
        }
        return errors;
    }

}
