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
package org.summerboot.jexpress.integration.mail.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.mail.Authenticator;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigHeader;
import org.summerboot.jexpress.boot.BackOffice;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.util.strategy.BackoffStrategy;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Volatile Bean　Pattern
 *
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
//@ImportResource(BootConstant.FILE_CFG_SMTP)
public class SmtpClientConfig extends BootConfig {

    public static void main(String[] args) {
        String t = generateTemplate(SmtpClientConfig.class);
        System.out.println(t);
    }

    public static final SmtpClientConfig cfg = new SmtpClientConfig();

    public static final String KEY_STARTTLS_ENABLE = "mail.smtp.starttls.enable";
    public static final String KEY_STARTTLS_REQUIRED = "mail.smtp.starttls.required";
    public static final String KEY_SSL_ENABLE = "mail.smtp.ssl.enable";
    public static final String KEY_SSL_CHECK_SERVER_IDENTITY = "mail.smtp.ssl.checkserveridentity";
    public static final String KEY_SSL_TRUST = "mail.smtp.ssl.trust";
    public static final String KEY_CONNECTION_TIMEOUT = "mail.smtp.connectiontimeout";
    public static final String KEY_READ_TIMEOUT = "mail.smtp.timeout";
    public static final String KEY_WRITE_TIMEOUT = "mail.smtp.writetimeout";
    public static final int DEFAULT_CONNECTION_TIMEOUT_MS = 10000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 60000;
    public static final int DEFAULT_WRITE_TIMEOUT_MS = 60000;

    protected SmtpClientConfig() {
    }

    @Override
    public void shutdown() {
    }

    @JsonIgnore
    protected volatile Session mailSession;

    @JsonIgnore
    protected volatile String smtpServer = describeServer(new Properties());

    //1. SMTP Settings
    @ConfigHeader(title = "1. SMTP Settings")
    @Config(key = "mail.smtp.host", required = false, desc = "The SMTP server to connect to. i.e. Gmail server: smtp.gmail.com")
    protected volatile String smtpHost;

    @Config(key = "mail.smtp.port", defaultValue = "25",
            desc = "25: The original standard SMTP port\n"
                    + "587: The standard secure SMTP port")
    protected volatile int smtpPort = 25;

    @Config(key = "mail.smtp.auth", desc = "Whether to attempt to authenticate the user using the AUTH command")
    protected volatile Boolean smtpAuth;

    @Config(key = KEY_STARTTLS_ENABLE, defaultValue = "true",
            desc = "REF283-19.2: upgrade the connection with STARTTLS before the credentials and the mails are sent. A blank value means true.\n"
                    + "false sends everything in clear text (a warning is logged at startup).")
    protected volatile Boolean smtpStarttls = true;

    @Config(key = KEY_STARTTLS_REQUIRED, defaultValue = "true",
            desc = "REF283-19.2: refuse to send when the server does not offer STARTTLS. A blank value means true when STARTTLS is enabled.\n"
                    + "false makes STARTTLS optional: a man in the middle can strip it and read the credentials and the mails (a warning is logged at startup).")
    protected volatile Boolean smtpStarttlsRequired = true;

    @Config(key = KEY_SSL_ENABLE, desc = "true: TLS from the first byte (implicit TLS, usually port 465) instead of STARTTLS. false (default): plain connection upgraded with STARTTLS")
    protected volatile Boolean smtpSsl;

    @Config(key = KEY_SSL_CHECK_SERVER_IDENTITY, defaultValue = "true",
            desc = "REF283-19.2: verify that the server certificate matches mail.smtp.host. A blank value means true (the JavaMail default is false, which accepts a valid certificate of any host).")
    protected volatile Boolean smtpSslCheckServerIdentity = true;

    @Config(key = KEY_CONNECTION_TIMEOUT, defaultValue = "" + DEFAULT_CONNECTION_TIMEOUT_MS,
            desc = "REF283-21: milliseconds to wait for the connection to the SMTP server. A blank value means " + DEFAULT_CONNECTION_TIMEOUT_MS + ".\n"
                    + "0 waits until the OS gives up (the JavaMail default).")
    protected volatile Integer smtpConnectionTimeout = DEFAULT_CONNECTION_TIMEOUT_MS;

    @Config(key = KEY_READ_TIMEOUT, defaultValue = "" + DEFAULT_READ_TIMEOUT_MS,
            desc = "REF283-21: milliseconds to wait for the SMTP server to answer. A blank value means " + DEFAULT_READ_TIMEOUT_MS + ".\n"
                    + "0 waits for ever (the JavaMail default).")
    protected volatile Integer smtpReadTimeout = DEFAULT_READ_TIMEOUT_MS;

    @Config(key = KEY_WRITE_TIMEOUT, defaultValue = "" + DEFAULT_WRITE_TIMEOUT_MS,
            desc = "REF283-21: milliseconds a write to the SMTP server may block. A blank value means " + DEFAULT_WRITE_TIMEOUT_MS + ".\n"
                    + "0 waits for ever (the JavaMail default). JavaMail needs one extra thread per connection for this limit.")
    protected volatile Integer smtpWriteTimeout = DEFAULT_WRITE_TIMEOUT_MS;

    public static final String KEY_USER_ACCOUNT = "mail.smtp.user";

    @Config(key = KEY_USER_ACCOUNT, required = false, desc = "Sender email account, also as default username for SMTP when display name is not provided")
    protected volatile String smtpUser;

    public static final String KEY_USER_DISPLAYNAME = "mail.smtp.user.displayname";

    @Config(key = KEY_USER_DISPLAYNAME, desc = "Sender display name")
    protected volatile String smtpUserDisplayName;

    public static final String KEY_USER_PWD = "mail.smtp.user.passwrod";
    @JsonIgnore
    @Config(key = KEY_USER_PWD, validate = Config.Validate.Encrypted)
    protected volatile String smtpPassword;

    //2. Alert Recipients
    public static final String KEY_MAILTO_APPSUPPORT = "email.to.AppSupport";
    @ConfigHeader(title = "2. Alert Recipients",
            format = "CSV format",
            example = "johndoe@test.com, janedoe@test.com")
    @Config(key = KEY_MAILTO_APPSUPPORT, validate = Config.Validate.EmailRecipients, desc = "The default alert email recipients")
    protected volatile Set<String> emailToAppSupport;

    public static final String KEY_MAILTO_DEV = "email.to.Development";
    @Config(key = KEY_MAILTO_DEV, validate = Config.Validate.EmailRecipients, desc = "use AppSupport if not provided")
    protected volatile Set<String> emailToDevelopment;

    public static final String KEY_MAILTO_REPORT = "email.to.ReportViewer";
    @Config(key = "email.to.ReportViewer", validate = Config.Validate.EmailRecipients, desc = "use AppSupport if not provided")
    protected volatile Set<String> emailToReportViewer;

    public static final String KEY_DEBOUCING_INTERVAL = "debouncing.emailalert_minute";
    @Config(key = KEY_DEBOUCING_INTERVAL, defaultValue = "30", desc = "Alert message with the same subject will not be sent out within this minutes (default 30)")
    protected volatile int emailAlertDebouncingIntervalMinutes = 30;

    @Config(key = "debouncing.emailalert.BackoffStrategy", defaultValue = "{\"strategy\":\"LINEAR\",\"timeUnit\":\"MINUTES\",\"initialInterval\":30,\"factor\":5.0,\"maxInterval\":60,\"maxAttempts\":0,\"jitterFactor\":0.05}",
            desc = "Backoff strategy, unit = millisecond), strategy = {LINEAR, EXPONENTIAL}, In exponential mode, factor is growth multiplier; in linear mode, factor is step. Unlimited attempts when maxAttempts <= 0")
    protected volatile BackoffStrategy backoffStrategy = new BackoffStrategy(BackoffStrategy.Strategy.LINEAR, TimeUnit.MINUTES, 30, 5, 60, 0, 0.05);

    //3. mail session for Json display only
    protected Properties mailSessionProp;

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isReal, ConfigUtil helper, Properties props) {
        //1. SMTP recipients
        if (emailToAppSupport == null) {
            emailToAppSupport = new HashSet<>();
        }
        if (emailToDevelopment == null) {
            emailToDevelopment = new HashSet<>(emailToAppSupport);
        }
        if (emailToDevelopment.isEmpty()) {
            emailToDevelopment.addAll(emailToAppSupport);
        }
        if (emailToReportViewer == null) {
            emailToReportViewer = new HashSet<>(emailToAppSupport);
        }
        if (emailToReportViewer.isEmpty()) {
            emailToReportViewer.addAll(emailToAppSupport);
        }

        // validate error
        String error = helper.getError();
        if (error != null) {
            throw new IllegalArgumentException(error);
        }

        props.remove(KEY_USER_PWD);
        props.remove(KEY_MAILTO_APPSUPPORT);
        props.remove(KEY_MAILTO_DEV);
        props.remove(KEY_MAILTO_REPORT);
        props.remove(KEY_DEBOUCING_INTERVAL);
        Object displayName = props.get(KEY_USER_DISPLAYNAME);
        if (displayName == null) {
            displayName = props.get("mail.smtp.userName");// for backward compatibility only, will be depreacated in next release
            if (displayName == null) {
                displayName = BackOffice.agent.getVersionShort();// use major Version
            }

            if (displayName != null) {
                props.put(KEY_USER_DISPLAYNAME, displayName);
            }
        }
        for (String warning : applySecureDefaults(props)) {// REF283-19.2
            warnAfterLoad("{}", warning);
        }
        applyTimeoutDefaults(props);// REF283-21
        smtpServer = describeServer(props);
        mailSession = Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(smtpUser, smtpPassword);
            }
        });
        mailSessionProp = mailSession.getProperties();
    }

    /**
     * REF283-19.2: the JavaMail defaults send the SMTP AUTH credentials and the mails in clear text when the server does not offer STARTTLS (STARTTLS is
     * optional and can be stripped by a man in the middle), and accept the certificate of any host (mail.smtp.ssl.checkserveridentity is false). A missing
     * or blank key (the generated cfg file lists them blank) gets the secure value: STARTTLS enabled and required, unless implicit TLS (mail.smtp.ssl.enable)
     * is on, and the server identity is checked. An explicit false is kept and warned about.
     *
     * @return the security warnings, empty if mail.smtp.host is not configured
     */
    protected static List<String> applySecureDefaults(Properties props) {
        final boolean implicitTls = isTrue(props, KEY_SSL_ENABLE);
        setIfBlank(props, KEY_SSL_CHECK_SERVER_IDENTITY, "true");
        if (!implicitTls) {
            setIfBlank(props, KEY_STARTTLS_ENABLE, "true");
            if (isTrue(props, KEY_STARTTLS_ENABLE)) {
                setIfBlank(props, KEY_STARTTLS_REQUIRED, "true");
            }
        }

        List<String> warnings = new ArrayList<>();
        String host = props.getProperty("mail.smtp.host");
        if (host == null || host.isBlank()) {
            return warnings;
        }
        final boolean starttls = !implicitTls && isTrue(props, KEY_STARTTLS_ENABLE);
        final String target = "SMTP server " + host.trim() + ":" + props.getProperty("mail.smtp.port", "25");
        if (!implicitTls && !starttls) {
            warnings.add("SECURITY WARNING: " + target + " is used without TLS (" + KEY_STARTTLS_ENABLE + " and " + KEY_SSL_ENABLE + " are off), the mails"
                    + (isTrue(props, "mail.smtp.auth") ? " and the SMTP AUTH credentials" : "") + " are sent unencrypted");
        } else if (starttls && !isTrue(props, KEY_STARTTLS_REQUIRED)) {
            warnings.add("SECURITY WARNING: " + target + " has optional STARTTLS (" + KEY_STARTTLS_REQUIRED + " is off), a man in the middle can strip it and read the mails"
                    + (isTrue(props, "mail.smtp.auth") ? " and the SMTP AUTH credentials" : ""));
        }
        if ((implicitTls || starttls) && !isTrue(props, KEY_SSL_CHECK_SERVER_IDENTITY)) {
            warnings.add("SECURITY WARNING: " + target + " is accepted with the certificate of any host (" + KEY_SSL_CHECK_SERVER_IDENTITY + " is off)");
        }
        if ("*".equals(String.valueOf(props.getProperty(KEY_SSL_TRUST)).trim())) {
            warnings.add("SECURITY WARNING: " + KEY_SSL_TRUST + "=* trusts the certificate of every SMTP server");
        }
        return warnings;
    }

    /**
     * REF283-21: without a timeout JavaMail waits for ever for a server that accepts the connection and does not answer (and for the OS to give up when the server
     * does not answer the connection), which blocks the sender: the caller of sendAlertSync/sendEmailSync/ping, or a BackOffice thread. A missing or blank key gets
     * the default, an explicit value is kept (0 = no limit).
     */
    protected static void applyTimeoutDefaults(Properties props) {
        setIfBlank(props, KEY_CONNECTION_TIMEOUT, "" + DEFAULT_CONNECTION_TIMEOUT_MS);
        setIfBlank(props, KEY_READ_TIMEOUT, "" + DEFAULT_READ_TIMEOUT_MS);
        setIfBlank(props, KEY_WRITE_TIMEOUT, "" + DEFAULT_WRITE_TIMEOUT_MS);
    }

    /**
     * REF283-21: the SMTP server of the mail session as JavaMail resolves it, to tell in the logs which server a failure is about.
     * The default port is 25, or 465 with implicit TLS (mail.smtp.ssl.enable).
     *
     * @return host:port
     */
    protected static String describeServer(Properties props) {
        String host = props.getProperty("mail.smtp.host");
        String port = props.getProperty("mail.smtp.port");
        if (port == null || port.isBlank()) {
            port = isTrue(props, KEY_SSL_ENABLE) ? "465" : "25";
        }
        return (host == null || host.isBlank() ? "(mail.smtp.host is not set)" : host.trim()) + ":" + port.trim();
    }

    private static boolean isTrue(Properties props, String key) {
        String value = props.getProperty(key);
        return value != null && value.trim().equalsIgnoreCase("true");
    }

    private static void setIfBlank(Properties props, String key, String value) {
        String current = props.getProperty(key);
        if (current == null || current.isBlank()) {
            props.setProperty(key, value);
        }
    }

    public Session getMailSession() {
        return mailSession;
    }

    /**
     * @return host:port of the SMTP server of the mail session
     */
    public String getSmtpServer() {
        return smtpServer;
    }

    public Set<String> getEmailToAppSupport() {
        return emailToAppSupport;
    }

    public Set<String> getEmailToDevelopment() {
        return emailToDevelopment;
    }

    public Set<String> getEmailToReportViewer() {
        return emailToReportViewer;
    }

    public int getEmailAlertDebouncingIntervalMinutes() {
        return emailAlertDebouncingIntervalMinutes;
    }

    public BackoffStrategy getBackoffStrategy() {
        return backoffStrategy;
    }

    public String getSmtpHost() {
        return smtpHost;
    }

    public int getSmtpPort() {
        return smtpPort;
    }

    public Boolean getSmtpAuth() {
        return smtpAuth;
    }

    public Boolean getSmtpStarttls() {
        return smtpStarttls;
    }

    public Boolean getSmtpStarttlsRequired() {
        return smtpStarttlsRequired;
    }

    public Boolean getSmtpSsl() {
        return smtpSsl;
    }

    public Boolean getSmtpSslCheckServerIdentity() {
        return smtpSslCheckServerIdentity;
    }

    public Integer getSmtpConnectionTimeout() {
        return smtpConnectionTimeout;
    }

    public Integer getSmtpReadTimeout() {
        return smtpReadTimeout;
    }

    public Integer getSmtpWriteTimeout() {
        return smtpWriteTimeout;
    }

    public String getSmtpUser() {
        return smtpUser;
    }

    public String getSmtpUserDisplayName() {
        return smtpUserDisplayName;
    }

    public Properties getMailSessionProp() {
        return mailSessionProp;
    }
}
