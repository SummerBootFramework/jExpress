# jExpress focuses on addressing non-functional and operational maintainability needs, some of which Spring Boot may not yet provide.

> **Java 21+ · Netty 4.2 · Guice 7 · Jakarta EE · Virtual Threads**


Summer Boot Framework was initiated by a group of developers in 2004 to provide a high-performance, free, customizable, and lightweight Netty JAX-RS RESTful, WebSocket, and gRPC service with JPA and
other powerful reusable non-functional features. Since 2011, it has been adopted by several Toronto law firms to customize their back-end services.

Its sub-project, **jExpress** (a.k.a. Summer Boot Framework Core), focuses on solving the following non-functional and operational maintainability requirements.

**Open Source History:** jExpress was initially open-sourced on MS MySpace in Sep 2006. Due to the shutdown of MySpace, this framework was migrated to a server sponsored by one of the law firms in
October 2011, then to GitLab in Dec 2016, and eventually to GitHub in Sep 2021.


> Disclaimer: We really had a great time with GitLab until 2021 when we realized one of the contributor's employers was also using GitLab at that time. We decided to move to GitHub
> instead to avoid incurring unnecessary hassles.


---

### maven

- **Option 1 (Recommended)**: Inherit directly from `jexpress-starter-parent` for out-of-the-box compiler baselines and dependency management:

 ```xml
 <parent>
    <groupId>org.summerboot</groupId>
    <artifactId>jexpress-starter-parent</artifactId>
    <version>2.8.3</version>
    <relativePath/>
</parent>


<dependencies>
<dependency>
    <groupId>org.summerboot</groupId>
    <artifactId>jexpress-starter</artifactId>
</dependency>


<!-- Optional: add PDF & FreeMarker support -->
<dependency>
    <groupId>org.summerboot</groupId>
    <artifactId>jexpress-pdf</artifactId>
</dependency>
</dependencies>
 ```

- **Option 2 (Custom Corporate Parent POM)**: If your business application must inherit from a unified internal parent project and cannot modify `<parent>`, import the `jexpress-dependencies` BOM:

 ```xml
 <dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.summerboot</groupId>
            <artifactId>jexpress-dependencies</artifactId>
            <version>2.8.3</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>


<dependencies>
<dependency>
    <groupId>org.summerboot</groupId>
    <artifactId>jexpress-starter</artifactId>
</dependency>
</dependencies>
 ```

- **Option 3 (Seamless `<= 2.8.2` Backward Compatibility)**: Existing applications can upgrade to `2.8.3` without changing coordinates (includes `jexpress-starter` + `jexpress-pdf` out of the box):

 ```xml
 <dependency>
    <groupId>org.summerboot</groupId>
    <artifactId>jexpress</artifactId>
    <version>2.8.3</version>
</dependency>
 ```

- **Option 4 (Shared Library / SDK Development)**: When developing a shared library or SDK (`library-a`) that compiles against jExpress APIs without leaking transitive dependencies to downstream
  applications, import the `jexpress-dependencies` BOM and declare `jexpress-core` with `<scope>provided</scope>` (downstream business applications consuming this library should supply the runtime via
  **Option 1** or **Option 2**):

 ```xml
 <dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.summerboot</groupId>
            <artifactId>jexpress-dependencies</artifactId>
            <version>2.8.3</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>


<dependencies>
<dependency>
    <groupId>org.summerboot</groupId>
    <artifactId>jexpress-core</artifactId>
    <scope>provided</scope>
</dependency>
</dependencies>
 ```

> 💡 **Optional PDF & FreeMarker Module (`jexpress-pdf`):** Starting in `2.8.3`, PDF generation (`PdfBuilder`, `PDFBox`, `OpenHTMLToPDF`, optional `iText`) and `FreeMarker` templating live in a
> separate module (`org.summerboot:jexpress-pdf`). Services that do not generate PDFs omit it and avoid loading unnecessary rendering libraries.




---

## 1. Performance: RESTful Web Services (JAX-RS) with Non-blocking I/O (powered by Netty Reactor)

### 1.1 Intent

- Solve the performance bottleneck of traditional multi-threading at the I/O layer.
- Quickly develop a RESTful Web Service with JAX-RS with minimal code.

### 1.2 Motivation

- Application servers are always heavy, and some are not free (IBM WebSphere, Oracle Glassfish, Payara, Red Hat JBoss, Tomcat).
- Netty Reactor's _multiplexing_ approach provides incredible power for socket-level custom communication protocols.
- **Virtual Thread** support (Java 21): `VirtualThread`, `CPU`, `IO`, and `Mixed` modes are configurable for HTTP server, HTTP client, gRPC server, and BackOffice.

### 1.3 Sample Code

**step 1 — main class:**

```java
import org.summerboot.jexpress.boot.SummerApplication;

public class Main {
    public static void main(String... args) {
        SummerApplication.run();
    }
}
```

**step 2 — lifecycle hooks (replaces deprecated `SummerRunner`):**

Implement `AppLifecycleListener` or extend `AppLifecycleHandler` (recommended):

```java
import com.google.inject.Singleton;
import org.summerboot.jexpress.boot.SummerApplication;
import org.summerboot.jexpress.boot.lifecycle.app.AppInitializer;
import org.summerboot.jexpress.annotation.Order;
import org.summerboot.jexpress.boot.lifecycle.app.AppLifecycleHandler;
import org.apache.commons.cli.Options;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;

@Singleton
@Order(1)
public class MainLifecycle extends AppLifecycleHandler implements AppInitializer {

    private static final Logger log = LogManager.getLogger(MainLifecycle.class);

    @Override
    public void initCLI(Options options) {
        log.info("CLI options initialized");
    }

    @Override
    public void initAppBeforeIoC(File configDir) {
        log.info("before IoC: {}", configDir);
    }

    @Override
    public void initAppAfterIoC(File configDir, com.google.inject.Injector guiceInjector) {
        log.info("after IoC: {}", configDir);
    }

    @Override
    public void beforeApplicationStart(SummerApplication.AppContext context) throws Exception {
        log.debug("application about to start");
    }
}
```

> **Migration note (from < 2.6.5):**
> `SummerRunner` has been removed. Move your `run()` logic to `AppLifecycleListener.beforeApplicationStart()`.


**step 3 — a RESTful controller:**

```java
import com.google.inject.Singleton;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;

import java.util.List;

import org.summerboot.jexpress.annotation.Controller;
import org.summerboot.jexpress.annotation.rest.Log;
import org.summerboot.jexpress.api.common.SessionContext;
import io.netty.handler.codec.http.HttpResponseStatus;

@Singleton
@Controller
@Path("/hellosummer")
public class MyController {

    @GET
    @Path("/account/{name}")
    @Produces(MediaType.TEXT_PLAIN)
    public String hello(@NotNull @PathParam("name") String myName) {
        return "Hello " + myName;
    }

    @POST
    @Path("/account/{name}")
    @Consumes({MediaType.APPLICATION_JSON, MediaType.APPLICATION_XML})
    @Produces({MediaType.APPLICATION_JSON, MediaType.APPLICATION_XML})
    public ResponseDto hello_no_validation(@PathParam("name") String myName, RequestDto request) {
        return new ResponseDto();
    }

    /**
     * Three features:
     * 1. auto-validate JSON request via Bean Validation (enabled by default in v2.6+, no @Valid needed)
     * 2. mask sensitive fields in log via @Log(maskDataFields)
     * 3. mark performance POI via ioc.poi(key)
     */
    @POST
    @Path("/hello/{name}")
    @Consumes({MediaType.APPLICATION_JSON, MediaType.APPLICATION_XML})
    @Produces({MediaType.APPLICATION_JSON, MediaType.APPLICATION_XML})
    @Log(maskDataFields = {"creditCardNumber", "clientPrivacy", "secretList"})
    public ResponseDto hello(@NotNull @PathParam("name") String myName,
                             @NotNull RequestDto request,          // @Valid not required since v2.6.0
                             final SessionContext context) {
        context.poi("DB begin");
        // ... DB access ...
        context.poi("DB end");

        context.status(HttpResponseStatus.CREATED);
        return new ResponseDto();
    }

    public static class RequestDto {
        @NotNull
        private String creditCardNumber;
        @NotNull
        private List<String> shoppingList;
    }

    public static class ResponseDto {
        private String clientPrivacy;
        private final List<String> secretList = List.of("aa", "bb");
    }
}
```

> **v2.6.0+:** Bean Validation is **enabled by default** for all `@Controller` methods — no need to add `@Valid` on request body parameters.

### 1.4 Use `AlternativeName`

The controller is only activated when the app is launched with `-use RoleBased`:

```java
@Controller(AlternativeName = "RoleBased")
```

### 1.5 PING endpoint

```java
import org.summerboot.jexpress.api.rest.PingController;

@Controller
@Path("/hellosummer")
public class MyController extends PingController {
    // GET /hellosummer/ping is auto-registered
}
```

or use `@Ping` directly:

```java
import org.summerboot.jexpress.annotation.rest.Ping;

@Controller
@Path("/hellosummer")
public class MyController {
    @GET
    @Path("/ping")
    @Ping
    public void ping() {
    }
}
```

### 1.6 Role-Based Access Control

**step 1 — annotate the controller:**

```java
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import org.summerboot.jexpress.api.rest.BootController;

@Controller
@Path("/hellosummer")
public class MyController extends BootController {

    @GET
    @Path("/hello/anonymous")
    public void anonymous() {
    }

    @GET
    @Path("/helloAdmin/user")
    @PermitAll
    public void loginedUserOnly() {
    }

    @GET
    @Path("/helloAdmin/admin")
    @RolesAllowed({"AppAdmin"})
    public void adminOnly() {
    }

    @GET
    @Path("/helloAdmin/employee")
    @RolesAllowed({"Employee"})
    public void employeeOnly() {
    }
}
```

> REF283-V5-D1: `@PermitAll` and `@DenyAll` also work on the controller class (the annotation of the method wins), `@Anonymous` marks a method that is public on purpose, and
> `security.defaultDeny=true` denies a method that has none of them. See `GUIDE.md` section 8.4.


**step 2 — implement an Authenticator:**

```java
import com.google.inject.Singleton;
import io.netty.handler.codec.http.HttpHeaders;

import javax.naming.NamingException;

import org.summerboot.jexpress.annotation.Service;
import org.summerboot.jexpress.api.common.SessionContext;
import org.summerboot.jexpress.api.auth.Authenticator;
import org.summerboot.jexpress.boot.lifecycle.auth.AuthenticatorListener;
import org.summerboot.jexpress.security.auth.BootAuthenticator;
import org.summerboot.jexpress.api.auth.Caller;
import org.summerboot.jexpress.api.auth.User;
import handler.org.summerboot.jexpress.web.netty.RequestProcessor;

@Singleton
@Service(binding = Authenticator.class)
public class MyAuthenticator extends BootAuthenticator<Long> {

    @Override
    protected Caller authenticate(String username, String password, Long metaData,
                                  AuthenticatorListener listener, SessionContext context) throws NamingException {
        if ("wrongpwd".equals(password)) return null;
        long tenantId = 1;
        String tenantName = "jExpress Org";
        long userId = 456;
        User user = new User(tenantId, tenantName, userId, username);
        user.addGroup("AdminGroup");
        user.addGroup("EmployeeGroup");
        return user;
    }

    @Override
    public boolean customizedAuthorizationCheck(RequestProcessor processor,
                                                HttpHeaders httpRequestHeaders,
                                                String httpRequestPath,
                                                SessionContext context) throws Exception {
        return true;
    }
}
```

> **v2.6+:** `BootAuthenticator` also implements `ServerInterceptor` for unified JWT auth across both HTTP and gRPC.


**step 3 — cfg_auth.properties:**

```properties
roles.AppAdmin.groups=AdminGroup
#roles.AppAdmin.users=admin1, admin2
roles.Employee.groups=EmployeeGroup
#roles.Employee.users=employee1, employee2
```

### 1.7 Request Log Sample (v2.6.6)

```
[411043] 2025-08-17T11:50:58,429 WARN org.summerboot.jexpress.api.rest.BootHttpRequestHandler.() [Netty-HTTP.Biz-5-vt-1]
[411043-2 /127.0.0.1:8311] [200 OK, error=0, queuing=1ms, process=5798ms, response=5801ms]
HTTP/1.1 GET /hellosummer/services/appname/v1/aaa/111
POI.t0=2025-08-17T11:50:52.627-04:00 service.begin=0ms, process.begin=1ms, biz.begin=6ms, biz.end=5795ms, process.end=5798ms, service.end=5801ms,
1.client_req.headers=...
2.client_req.body(0 bytes)=null
3.server_resp.headers=...
4.server_resp.body(158 bytes)={"name":"...","value":"..."}
```

> **v2.6.6 API change:** `SessionContext.uri()` renamed to `SessionContext.uriRawDecoded()`.
> `SessionContext.uriRawDecoded()` = raw URI from `FullHttpRequest.uri()`
> `ServiceRequest.getHttpRequestPath()` = decoded path from `QueryStringDecoder.path()`


---

## 2. Auto-Generated Configuration Files

### 2.1 Intent

- Keep configuration files clean and in sync with your code.

### 2.2 Auto-generated configs — all applications

| File                  | Purpose                                                      |
|-----------------------|--------------------------------------------------------------|
| `log4j2.xml`          | Async logging via Log4j2 + Disruptor                         |
| `cfg_smtp.properties` | SMTP / email alert settings                                  |
| `cfg_auth.properties` | JWT signing, role/group mapping                              |
| `etc/boot.ini`        | Master security algorithms, keystore type, thread pool modes |

> `log4j2.xml` requires JVM arg: `-Dlog4j2.contextSelector=org.apache.logging.log4j.core.async.AsyncLoggerContextSelector`

### 2.3 Auto-generated configs — type-based

| File                         | Condition                                                                              |
|------------------------------|----------------------------------------------------------------------------------------|
| `cfg_nio.properties`         | Application contains `@Controller`                                                     |
| `cfg_grpc.properties`        | Application contains a gRPC service                                                    |
| Any `@ImportResource` config | Annotated with `@ImportResource`, extends `BootConfig`, or implements `JExpressConfig` |

> The first start also generates TLS and JWT keys next to these files, with a new key pair per deployment (see 18.9).

### 2.4 etc/boot.ini — new in v2.6.0

Key new sections in `etc/boot.ini`:

```properties
#######################
# 3. Default Settings #
#######################
#default.ConfigChangeMonitor.Throttle.Milliseconds=100
#####################################################
# 5.1 Security Settings: keystore type and provider #
#####################################################
## PKCS12 (default), PKCS11, JCEKS, JKS, BCFKS
#keystore.type=PKCS12
#keystore.provider=
#########################################
# 5.2 Security Settings: message digest #
#########################################
## SHA3-256 (default), SHA3-384, SHA3-512, SHA-256, SHA-384, SHA-512
#algorithm.MessageDigest=SHA3-256
###################################################################
# 5.3 Security Settings: asymmetric key                          #
###################################################################
#algorithm.Asymmetric=RSA
#transformation.Asymmetric=RSA/None/OAEPWithSHA-256AndMGF1Padding
######################################################
# 5.4 Security Settings: symmetric key               #
######################################################
#algorithm.Symmetric=AES
#length.SymmetricKey.Bits=256
#transformation.Symmetric=AES/GCM/NoPadding
#length.SymmetricKey.AuthenticationTag.Bits=128
#length.symmetricKey.InitializationVector.Bytes=12
#####################################################
# 5.5 Security Settings: secret key (with password) #
#####################################################
#algorithm.SecretKey=PBKDF2WithHmacSHA256
#length.algorithm.SecretKey.Bits=256
#length.algorithm.SecretKey.Salt.Bits=16
#count.algorithm.SecretKey.iteration=310000
```

---

## 3. Hot Configuration

### 3.1 Intent

- Guarantee service continuity when configuration changes (3rd-party tokens, license keys, etc.).

### 3.2 Sample Code

```java
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.io.File;
import java.util.Properties;

import org.summerboot.jexpress.annotation.config.ConfigFilename;
import org.summerboot.jexpress.boot.config.BootConfig;
import org.summerboot.jexpress.boot.config.ConfigUtil;
import org.summerboot.jexpress.annotation.config.Config;
import org.summerboot.jexpress.annotation.config.ConfigHeader;

@ConfigFilename("cfg_app.properties")
public class MyConfig extends BootConfig {

    public static final MyConfig cfg = new MyConfig();

    private MyConfig() {
    }

    @ConfigHeader(title = "My Header description")
    @JsonIgnore
    @Config(key = "my.licenseKey", validate = Config.Validate.Encrypted, required = true)
    protected volatile String licenseKey;

    @Override
    protected void loadCustomizedConfigs(File cfgFile, boolean isNotMock, ConfigUtil helper, Properties props) throws Exception {
    }

    @Override
    public void shutdown() {
    }

    public String getLicenseKey() {
        return licenseKey;
    }
}
```

Generate the template at any time:

```java
public static void main(String[] args) {
    String template = MyConfig.generateTemplate(MyConfig.class);
    System.out.println(template);
}
```

Generated `cfg_app.properties`:

```properties
#########################
# My Header description #
#########################
my.licenseKey=DEC(plain password)
```

---

## 4. Protected Configuration

### 4.1 Intent

- Sensitive data (passwords, license keys, JWT signing keys, 3rd-party tokens) must not be plain text.
- **Two-Level Protection:** root admin controls the encryption key; app admin manages the config values.

### 4.2 How It Works

| Level   | Role              | Capability                                             |
|---------|-------------------|--------------------------------------------------------|
| Level 1 | Application Admin | Writes plain `DEC(...)` values; app auto-encrypts them |
| Level 2 | Root (OS) Admin   | Holds the root password file used to encrypt/decrypt   |

Launch the app with:

```bash
java -jar jExpressApp.jar -authfile /etc/security/my-service.root_pwd
```

Root password file format:

```bash
APP_ROOT_PASSWORD=<base64 encoded root password>
```

> **v2.6.0+:** The default master password is no longer hardcoded. It is loaded from `etc/master.password` (auto-created if absent) when `-authfile` is not provided.

### 4.3 Operations

**Auto-encrypt:** Wrap plain text with `DEC()` and save. The app encrypts it within 5 seconds:

```properties
datasource.password=DEC(plain password)
# becomes →
datasource.password=ENC(encrypted password)
```

**Manual batch encrypt:**

```bash
java -jar my-service.jar -cfgdir <config folder> -encrypt -authfile <root pwd file>
java -jar my-service.jar -cfgdir <config folder> -encrypt
```

**Manual batch decrypt (root password required):**

```bash
java -jar my-service.jar -cfgdir <config folder> -decrypt
```

> Default `<app root password>` is `changeit` when `-authfile` is provided.


---

## 5. Ping with Load Balancer

### 5.1 Sample Code

Enable `GET /hellosummer/ping` without polluting your application log:

```java
import org.summerboot.jexpress.annotation.rest.Ping;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.summerboot.jexpress.annotation.Controller;
import org.summerboot.jexpress.api.rest.BootController;

@Controller
@Path("/hellosummer")
public class WebController extends BootController {

    @GET
    @Ping
    @Path("/ping")
    public void ping() {
    }

    @GET
    @Path("/hello/{name}")
    public String hello(@PathParam("name") String name) {
        return "Hello " + name;
    }
}
```

### 5.2 cfg_nio.properties — ping-related new items (v2.6.0)

```properties
ping.sync.HealthStatus.requiredHealthChecks=
ping.sync.PauseStatus=
ping.sync.showRootCause=
```

---

## 6. Ping with Health Check / Auto-Shutdown

### 6.1 Intent

- Automatically respond with an error to the load balancer when a dependency (DB, 3rd-party service) is down.

### 6.2 Sample Code

```java


import org.summerboot.jexpress.annotation.Service;
import org.summerboot.jexpress.api.health.HealthChecker;
import domain.org.summerboot.jexpress.webserver.netty.Err;

import java.util.List;

@org.summerboot.jexpress.annotation.health.HealthCheck(name = "myDB")
@Service(binding = HealthChecker.class)
public class MyHealthInspector implements HealthChecker<Void> {

    @Override
    public List<Err> ping(Void... param) {
        List<Err> errors = new java.util.ArrayList<>();
        // check DB connectivity, add Err on failure
        // errors.add(new Err(123, "DB_DOWN", "Database is unreachable", null));
        return errors;
    }
}
```

> **Daemon mode:** Annotate a `@Controller` class or method with `@Daemon` to keep it accessible even when the service is paused or health-check fails:
>
> ```java
> @Daemon(requiredHealthChecks = {"myDB"})
> @GET @Path("/admin/status")
> public void adminStatus() {}
> ```


---

## 7. Auto-Alert (SMTP)

### 7.1 Intent

- Get notified before someone knocks on your door. Debounce repeated alerts.

### 7.2 cfg_smtp.properties

```properties
####################
# 1. SMTP Settings #
####################
mail.smtp.host=smtpserver
mail.smtp.user=abc_service@email.addr
mail.smtp.user.displayname=ABC Service
mail.smtp.user.password=DEC(changeit)
###########################################
# 2. Alert Recipients (CSV format)        #
###########################################
#email.to.AppSupport=
#email.to.Development=
#email.to.ReportViewer=
## Same-title alerts suppressed within this many minutes
debouncing.emailalert_minute=30
```

No code changes required — just update `cfg_smtp.properties`.

### 7.3 TLS to the SMTP Server

The SMTP AUTH credentials and the alerts (they can contain configuration dumps) must not travel in clear text. A key that is missing or blank gets the secure value (REF283-19.2):

| Key                                 | Default | Meaning                                                                                        |
|-------------------------------------|---------|------------------------------------------------------------------------------------------------|
| `mail.smtp.starttls.enable`         | `true`  | Upgrade the connection with STARTTLS (not needed when `mail.smtp.ssl.enable=true`)             |
| `mail.smtp.starttls.required`       | `true`  | Refuse to send when the server does not offer STARTTLS, so a man in the middle cannot strip it |
| `mail.smtp.ssl.enable`              | off     | `true`: TLS from the first byte (implicit TLS, usually port 465)                               |
| `mail.smtp.ssl.checkserveridentity` | `true`  | The server certificate must match `mail.smtp.host` (the JavaMail default is `false`)           |

- A server without STARTTLS (e.g. a plain relay on port 25) fails to send. Enable TLS on the server, or set `mail.smtp.starttls.enable=false` explicitly, which logs a security warning at startup.
- A warning is also logged for `mail.smtp.starttls.required=false`, `mail.smtp.ssl.checkserveridentity=false` and `mail.smtp.ssl.trust=*`.

### 7.4 Timeouts and Failed Sends

JavaMail waits for ever when a timeout is not set, so a mail server that does not answer would block the sender. A key that is missing or blank gets the default (REF283-21), `0` is no limit:

| Key                           | Default | Meaning                                                                        |
|-------------------------------|---------|--------------------------------------------------------------------------------|
| `mail.smtp.connectiontimeout` | `10000` | Milliseconds to wait for the connection to the server                          |
| `mail.smtp.timeout`           | `60000` | Milliseconds to wait for the server to answer                                  |
| `mail.smtp.writetimeout`      | `60000` | Milliseconds a write to the server may block (one extra thread per connection) |

A failed send is logged as `Failed to send email via <mail.smtp.host>:<port>: <root cause>`. When the root cause is `java.net.ConnectException: Connection timed out` or
`java.net.SocketTimeoutException: Connect timed out`, the server did not answer the connection at all: it is the network, not the application. Check `mail.smtp.host` and `mail.smtp.port`, the firewall
for the outbound port (25, 587 or 465), and whether the mail relay allows the application server. Test from the application server:

```
Test-NetConnection <host> -Port <port>               # Windows PowerShell, TcpTestSucceeded must be True
curl -v --connect-timeout 10 telnet://<host>:<port>  # Linux, Windows 10+, the server banner (220 ...) must appear
```

`Connection refused` means that the host answered and nothing listens on that port.


---

## 8. Log After Response Sent

### 8.1 Features

- Request and response logged together in a single log entry.
- Client receives response without waiting for logging.
- Log file auto-rotated and named with the server hostname.

### 8.2 POI (Point of Interest)

```java
context.poi("DB begin");
// ... DB access ...
context.

poi("DB end");
```

Sample POI output:

```
POI: service.begin=4ms, auth.begin=4ms, process.begin=4ms, biz.begin=4ms,
    biz.end=18ms, process.end=18ms, service.end=18ms
```

### 8.3 Two Log Types

1. **Request log** — Security, performance, full client↔server conversation.
2. **App status/event log** — Version, start/stop events, config-change events, TPS counters.

---

## 9. Application Lifecycle — `AppLifecycleListener`

### 9.1 Interface (v2.6.5+)

`SummerRunner` and `IdleEventMonitor.IdleEventListener` have been consolidated into:

```java
public interface AppLifecycleListener extends IdleEventMonitor.IdleEventListener {
    void beforeApplicationStart(SummerApplication.AppContext context) throws Exception;

    void onApplicationStart(SummerApplication.AppContext context, String appVersion, String fullConfigInfo) throws Exception;

    void onApplicationStop(SummerApplication.AppContext context, String appVersion);

    void onApplicationStatusUpdated(SummerApplication.AppContext context, boolean healthOk, boolean paused,
                                    boolean serviceStatusChanged, String reason) throws Exception;

    void onHealthInspectionFailed(SummerApplication.AppContext context, boolean healthOk, boolean paused,
                                  long retryIndex, int nextInspectionIntervalSeconds) throws Exception;

    void onConfigChangeBefore(File configFile, JExpressConfig cfg);

    void onConfigChangedAfter(File configFile, JExpressConfig cfg, Throwable ex);

    // from IdleEventMonitor.IdleEventListener:
    void onIdle(IdleEventMonitor idleEventMonitor) throws Exception;
}
```

Extend the default adapter `AppLifecycleHandler` and override only what you need.

### 9.2 Idle Event Monitoring (v2.6.5+)

Configure idle thresholds in configuration files:

```properties
# cfg_nio.properties
nio.server.idle.threshold.second=60
# cfg_grpc.properties
gRpc.server.idle.threshold.second=60
```

---

## 10. CLI — A/B/Mock Mode

### 10.1 Sample Code

```java


@Service                           // default implementation
public class MyServiceImpl implements MyService { ...
}

@Service(AlternativeName = "impl1")
public class MyServiceImpl_1 implements MyService { ...
}

@Service(AlternativeName = "impl2")
public class MyServiceImpl_2 implements MyService { ...
}
```

```bash
java -jar my-service.jar -?
# shows: -use <items>  launch application in mock mode, valid values <impl1, impl2>


java -jar my-service.jar -use impl1
```

---

## 11. CLI — List and Check Duplicate Error Codes

### 11.1 Sample Code

```java
import org.summerboot.jexpress.api.common.BootErrorCode;
import org.summerboot.jexpress.annotation.validation.Unique;
import org.summerboot.jexpress.annotation.validation.UniqueIgnore;

@Unique(name = "ErrorCode", type = int.class)
public interface AppErrorCode extends BootErrorCode {
    int APP_UNEXPECTED_FAILURE = 1001;
    int BAD_REQUEST = 1002;
    int AUTH_CUSTOMER_NOT_FOUND = 1003;
    int DB_SP_ERROR = 1004;

    // suppress false-positive duplicate alert:
    @UniqueIgnore
    int ALIAS_BAD_REQUEST = BAD_REQUEST;
}

@Unique(name = "POI", type = String.class)
public interface AppPOI extends BootPOI {
    String FILE_BEGIN = "file.begin";
    String FILE_END = "file.end";
}
```

```bash
java -jar my-service.jar -unique ErrorCode
java -jar my-service.jar -unique POI
```

---

## 12. Scheduled Tasks — `@Scheduled`

```java
import org.summerboot.jexpress.annotation.Scheduled;

public class MyJob {

    @Scheduled(cron = "0 15 10 ? * 6L 2024-2030")  // every last Friday at 10:15am
    public void monthlyReport() { ...}

    @Scheduled(hour = 2, minute = 0)               // daily at 2:00am
    public void dailyMaintenance() { ...}

    @Scheduled(fixedRateMs = 10_000, initialDelayMs = 5_000)  // every 10s
    public void polling() { ...}

    @Scheduled(fixedDelayMs = 10_000)              // 10s after completion
    public void delayedPolling() { ...}
}
```

Dynamic cron from a static field:

```java
private static String MY_CRON = "0 0 * * * ?";

@Scheduled(cronField = "MY_CRON")
public void dynamicJob() { ...}
```

---

## 13. gRPC Service

### 13.1 Server-side

Annotate your gRPC service implementation with `@GrpcService`:

```java
import org.summerboot.jexpress.annotation.GrpcController;
import org.summerboot.jexpress.boot.annotation.GrpcService;

@GrpcController
public class MyGrpcServiceImpl extends MyGrpcService.MyGrpcServiceImplBase {
    // implement gRPC methods
}
```

Configure in **cfg_grpc.properties**.

### 13.2 Client-side

```java
import org.summerboot.jexpress.infra.grpc.client.config.GrpcClientConfig;
import org.summerboot.jexpress.infra.grpc.client.GrpcClient;

GrpcClient client = new GrpcClient(GrpcClientConfig.cfg);
```

Supports:

- 2-way TLS (mutual authentication)
- Client-side load balancing via `BootLoadBalancerProvider`
- Bearer token authentication via `BearerAuthCredential`
- Dynamic configuration reload

### 13.3 gRPC Test Helper

```java


// see https://github.com/SummerBootFramework/jExpressDemo-HelloSummer
```

---

## 14. HTTP Client

```java


import org.summerboot.jexpress.api.rpc.RpcResult;

// inject or create an RPCDelegate instance
RpcResult<MyResponseDto> result = rpcDelegate.get(url, MyResponseDto.class, context);
if(result.

        hasError()){
        // handle errors
        }
        MyResponseDto dto = result.getResult();
```

Configure in **cfg_httpclient.properties** (proxy, TLS, timeout, thread pool mode, etc.).


---

## 15. JPA / Database

```java




```

Configure in a JPA config file that extends `JPAHibernateConfig`. DB credentials use `DEC()`/`ENC()`:

```properties
jakarta.persistence.jdbc.url=jdbc:mysql://localhost:3306/mydb
jakarta.persistence.jdbc.user=myuser
jakarta.persistence.jdbc.password=DEC(changeit)
jakarta.persistence.jdbc.driver=com.mysql.jdbc.Driver
```

---

## 16. MQTT Client

```java


```

Configure in a MQTT config file. TLS settings follow the same pattern as HTTP/gRPC clients.


---

## 17. Cache (Redis)

```java


```

Jedis (Redis) is a provided dependency. Add it to your app's dependencies if needed:

```xml


<dependency>
    <groupId>redis.clients</groupId>
    <artifactId>jedis</artifactId>
    <version>7.2.1</version>
</dependency>
```

---

## 18. Security Enhancements (v2.6.x)

### 18.1 URL Sanitizer

Requests with illegal characters or path traversal in the URL are automatically rejected with **400 Bad Request** (a path that decodes to a control character, such as `%0d%0a` which would forge
access-log lines, is rejected too, REF283-19.4):

```
/../../../../windows/win.ini?q=<script>alert(1)</script>   → 400
/?action:%{(new java.lang.ProcessBuilder(...)).start()}    → 400
```

Only the path is sanitized. The query string is passed on as it is (it is not HTML-encoded, REF283-D7): a parameter value is plain data, encode it where you write it into HTML. A malformed escape such
as `%zz` is rejected with `400`.

`UrlSanitizer.cleanUrl(String url)` returns:

```java
public record UrlSanitized(String cleanPath, String cleanQuery, String cleanedURL, boolean isPathTraversal) {
}
```

### 18.2 Caller Address Filter

Whitelist/blacklist of the caller address (HTTP and gRPC), of the request (`Method+Path`, e.g. `GET/service1/action1/x`) and of a JWT claim or header parameter (`jwt.all.parse.filter.*`). An entry of
the request and JWT filters is a fixed value or a regex (REF283-19.3); an entry of the caller address filter has a kind of its own (2.8.4, REF284-R3Minor4, see the last bullet):

- **Whitelist**: the target must equal an entry or match an entry **entirely**. `GET/service1/.*` for a method and path prefix. `acme` does not accept `evilacme`.
- **Blacklist**: the target is blocked when it equals an entry or an entry is found anywhere in it (`/admin` blocks `GET/x/admin/y`), a partial match can only block more.
- A whitelisted target is still checked against the blacklist.
- A JWT claim or header parameter that is a list (`aud`, `groups`) is checked value by value, in any order (REF284-3): the whitelist needs at least one whitelisted value, the blacklist blocks the
  token when
  any value is blacklisted. An entry is matched against a value, not against the text of the list (`orders-api`, not `\\[orders-api\\]`).
- **Caller address** (2.8.4, REF284-R3Minor4): an entry is an IP address (`10.0.0.5`, `2001:db8::1`: that address only, an IPv6 address whatever way it is written), a network in the CIDR notation
  (`192.168.1.0/24`), a host name (`api.example.com`, with a `CallerAddress.option` that looks the name up: `HostName`, `AddrHostName`, `CanonicalHostName`) or `regex:<pattern>` (it matches the whole text of
  the address that `CallerAddress.option` gives: `HostAddress`, the default, is the plain IP such as `10.0.0.5`; `String` is `InetSocketAddress.toString()` such as `/10.0.0.5:54321`). Anything else stops the
  start: the regexes of 2.8.3 (`192\\.168\\.1\\..*`) are written `192.168.1.0/24` or `regex:192\\.168\\.1\\..*`. See [GUIDE.md](GUIDE.md) section 9.3.

```properties
# cfg_nio.properties
nio.server.filter.CallerAddress.option=HostAddress
nio.server.filter.CallerAddress.Whitelist=127.0.0.1, 192.168.1.0/24
# cfg_grpc.properties
gRpc.server.filter.CallerAddress.option=HostAddress
```

### 18.3 File Download Security

```java
import org.summerboot.jexpress.security.SecurityUtil;

String safeFilename = SecurityUtil.escape4Filename(userInput);
```

### 18.4 Keystore & Cipher Defaults

| Setting        | Default                                |
|----------------|----------------------------------------|
| Keystore type  | PKCS12                                 |
| Message digest | SHA3-256                               |
| Asymmetric     | RSA/None/OAEPWithSHA-256AndMGF1Padding |
| Symmetric      | AES/GCM/NoPadding                      |
| Secret key     | PBKDF2WithHmacSHA256                   |
| EC curve       | secp384r1 (P-384)                      |

### 18.5 Post-Quantum Readiness

- Key exchange: `ssl.Groups` prefers `X25519MLKEM768`. The default `ssl.Provider=JDK` supports it on JDK 25.0.5+ (older JDKs fall back to classical x25519); OpenSSL is not required.
  `ssl.Groups` is applied by the NIO server, gRPC server/client, HttpClient, MQTT and LDAP with either provider. The startup log reports the effective groups and warns when the JDK lacks
  `X25519MLKEM768`.
  Choose one of the two profiles below (see "Compatibility vs strict groups").
- Protocols: `ssl.Protocols` defaults to `TLSv1.3` only (no TLSv1.2 downgrade). Adding TLSv1.2 back disables ML-KEM for those peers.
- Certificates are still classical (RSA/EC): use RSA-3072+ / P-384+ for now; a startup WARN flags weaker keys and an INFO notes every other classical key as quantum-vulnerable. Migrate to ML-DSA
  certificates once supported by your PKI and JDK.
- JWT: `ML-DSA-44/65/87` (FIPS 204) signatures are supported. Generate keys with OpenSSL 3.5+ (`openssl genpkey -algorithm ML-DSA-65`); the key algorithm is detected from the key file, no
  `algorithm.Asymmetric` setting is needed.
  `jwt.asymmetric.ParsingKeyFile` accepts a PEM/DER public key or a `.p12`/`.pfx`/`.jks` keystore (opened with `jwt.asymmetric.ParsingKeyPwd`, falling back to `jwt.asymmetric.SigningKeyPwd` when
  blank; optional `jwt.asymmetric.ParsingKeyAlias` selects the certificate, default is the first one).
- Data encryption: `algorithm.Asymmetric` defaults to `ML-KEM-1024` (ML-KEM + AES-256-GCM). Existing RSA key pairs need `algorithm.Asymmetric=RSA` (a one-time warning is logged when RSA is used).
- `PqcKemUtil`: ML-KEM envelopes (HKDF-derived AES key), hybrid ML-KEM + X25519 (`encryptHybrid`), and sender authentication with sender/recipient identity binding (`encryptAndSign` /
  `decryptAndVerify` with ML-DSA, EdDSA or ECDSA).
  JDK 24+ native ML-KEM/ML-DSA is used when available, BouncyCastle otherwise.
- Trust managers use `PKIX` (full chain validation), not the legacy `SunX509`.

#### Compatibility vs strict groups

| Profile                 | `ssl.Groups`                                   | `ssl.Protocols` | Effect                                                                                                                                                                             |
|-------------------------|------------------------------------------------|-----------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Compatibility (default) | `X25519MLKEM768, X25519, secp256r1, secp384r1` | `TLSv1.3`       | Post-quantum hybrid whenever both peers support it, classical ECDHE otherwise. Peers without ML-KEM still connect, so those sessions stay exposed to "harvest now, decrypt later". |
| Strict                  | `X25519MLKEM768`                               | `TLSv1.3`       | Peers without `X25519MLKEM768` are rejected at the handshake. Requires JDK 25.0.5+ (or `OPENSSL`) on every client and server.                                                      |

Recommended rollout: stay on Compatibility, watch the startup log and handshake logs until all peers (browsers, gateways, gRPC and HTTP clients) negotiate TLSv1.3 with the hybrid group, then switch
the server to Strict.
Java and Netty do not expose the negotiated group, so confirm it from the client side (e.g. `openssl s_client -groups X25519MLKEM768` or a packet capture) rather than from the server log.
Leave `ssl.Groups` empty only to use the library default. Setting `ssl.Protocols` to include `TLSv1.2` allows classical key exchange regardless of `ssl.Groups`.

`tls.RequirePostQuantumGroup=true` (boot.conf, default `false`) is a startup guard: the application refuses to start when `X25519MLKEM768` is not effective for a JDK-TLS component (JDK < 25.0.5, or
`ssl.Groups` without it). It checks local capability only, not what peers negotiate, and is skipped for the OPENSSL provider.

### 18.6 TLS Provider Selection (`ssl.Provider`)

|                  | `JDK` (default)                                               | `OPENSSL` (optional)                                                     |
|------------------|---------------------------------------------------------------|--------------------------------------------------------------------------|
| Security         | JDK/JSSE: patched with the JDK, FIPS-friendly, no native code | BoringSSL via netty-tcnative: native, must be upgraded separately        |
| Throughput       | Same as OPENSSL for small requests (~1KB)                     | About 20-50% higher for large payloads (256KB) in our loopback benchmark |
| Handshake        | Equivalent                                                    | Equivalent                                                               |
| `X25519MLKEM768` | JDK 25.0.5+                                                   | Bundled BoringSSL                                                        |

`ssl.Groups` support: NIO server (JDK and OPENSSL), HttpClient (JDK, applied through `SslUtil.withNamedGroups`), Mqtt and LDAP (`ldap.ssl.Groups`, JDK sockets), gRPC server/client (JDK and OPENSSL;
with JDK the groups are applied per engine).

- Requesting `OPENSSL` when the native library is unavailable fails at startup; the OpenSSL version is logged.
- NioServer uses netty-tcnative (`netty-tcnative.version`); gRPC uses the BoringSSL shaded inside grpc-netty-shaded (`grpc.version`). They are independent: bump and test them separately.
- Verify: `mvn -pl jexpress-core test -Dtest=NioServerMlKem1024Test,GrpcTlsProviderMatrixTest,HttpClientNioServerMatrixTest`.
- Benchmark: run `test.security.GrpcTlsBench <rounds> <threads> <seconds>` (gRPC) or `test.security.NioTlsBench <rounds> <threads> <seconds>` (NioServer + HttpClient) from the test classpath.
  `org.summerboot.jexpress.security.GrpcTlsBench_JExpress` runs the same gRPC benchmark through the production `GrpcServerConfig`/`GrpcServer` and `GrpcClientConfig`/`GrpcClient`.

### 18.7 Sensitive Headers in the Request Log (`logging.http.sensitiveHeaders`)

When verbose header logging is on (`nio.server.verbose.aspect.ReqHeader` / `nio.server.verbose.aspect.RespHeader`), the values of the headers listed in `logging.http.sensitiveHeaders` (boot.conf,
section 5.7 "Security Settings: logging
and data protection") are replaced with `naming.logging.protectedContentReplaceWith` (default `***`) in `1.client_req.headers` and `3.server_resp.headers`, in the FATAL error log, and in the response
headers of
the HTTP RPC calls (`rpc.3resp` memo).

- Default: `Authorization, Proxy-Authorization, Cookie, Set-Cookie, X-API-KEY, X-AuthToken`; CSV of header names, case-insensitive. `X-AuthToken` carries the JWT of the login response. Add the custom
  credential headers of your application.
- Empty (`logging.http.sensitiveHeaders=`): no header is masked, a warning is logged at startup.
- The original headers are not changed. Debug mode (`BootConstants.isDebugMode()`) still logs everything.
- The request and response bodies of the RPC calls (`rpc.2req.body`, `rpc.4resp.body` memos) are logged as before.
- Read once at startup (`BootConstants.SENSITIVE_HEADERS`), restart to apply a change.

### 18.8 Encoded Percent in the Request Path (`url.allowEncodedPercentInPath`)

The request path is URL-decoded exactly once and the decoded path is used as it is. A path that still contains `%` afterwards (double encoding like `%252e%252e`, an invalid escape, or a literal `%`
sent as `%25`) is rejected with `400`, the same default as `StrictHttpFirewall` in Spring Security.

- `url.allowEncodedPercentInPath` (boot.conf, section 5.7, default `false`, `BootConstants.ALLOW_ENCODED_PERCENT_IN_PATH`): set `true` only if clients must send a literal `%` in the path.
  It stays literal (`%252e` becomes the text `%2e`), so keep any code that reads the path from decoding it again. Restart to apply a change.

### 18.9 Generated Keys

The first start generates the key material of the cfg files next to them with a new key pair, so every deployment has its own private key and nothing is published with jExpress:
`keystore.p12` / `truststore.p12` for TLS and `jwt_private.key` / `jwt_public.key` for JWT, all with the password `changeit` and the same aliases as always (`server1_2048.jexpress.org` ...
`server3_4096.jexpress.org`).

- Every certificate of `keystore.p12` has the SAN DNS `localhost` and IP `127.0.0.1`, so local clients verify the host name. They are self-signed and valid for 10 years.
- A trust store is built from the `keystore.p12` in the same folder, so it trusts exactly the generated certificates. An existing file is never replaced.
- The password `changeit` is only a default: for production, replace the files with your own (e.g.
  `keytool -genkeypair -alias server -keyalg RSA -keysize 3072 -validity 365 -storetype PKCS12 -keystore keystore.p12 -dname "CN=localhost" -ext san=dns:localhost`,
  and the `openssl` steps in the comment of `jwt.asymmetric.SigningKeyFile` for the JWT key pair) and change the password.
- Config folders created by an earlier 2.8.3 snapshot or older may still hold the published sample files: delete `keystore*.p12`, `truststore*.p12` and `jwt_*.key` there, and the next start generates
  new ones.

---

## 19. Plugin — External JAR Files

Place plugin JARs in the `plugin/` folder. The framework picks them up at startup, allowing you to:

- Add new features without modifying the core application.
- Override existing logic via the Visitor pattern.
- Deploy logic developed by separate teams as independent plugins.

---

## 20. CLI Reference

| Option             | Description                                                     |
|--------------------|-----------------------------------------------------------------|
| `-?`               | Show help                                                       |
| `-cfgdir <path>`   | Config folder path                                              |
| `-authfile <path>` | Root password file                                              |
| `-encrypt`         | Batch encrypt all `DEC(...)` values                             |
| `-decrypt`         | Batch decrypt all `ENC(...)` values                             |
| `-use <name>`      | Launch with alternative service implementation                  |
| `-unique <name>`   | List/validate unique codes                                      |
| `-domain <name>`   | Domain name                                                     |
| `-psv <envId>`     | Print service version for environment                           |
| `-debug`           | Enable debug mode (logs all requests/responses, ignores `@Log`) |

---

## 21. Key Dependencies (v2.6.6)

| Library             | Version      |
|---------------------|--------------|
| Java                | 21           |
| Netty               | 4.2.10.Final |
| gRPC                | 1.79.0       |
| Guice (IoC)         | 7.0.0        |
| Jackson             | 2.21.0       |
| Hibernate ORM       | 7.2.4.Final  |
| HikariCP            | 7.0.2        |
| Log4j2              | 2.25.3       |
| BouncyCastle        | 1.83         |
| jjwt                | 0.13.0       |
| Hibernate Validator | 9.1.0.Final  |
| Quartz              | 2.5.2        |
| PDFBox              | 3.0.6        |
| openhtmltopdf       | 1.1.37       |
| iText               | 9.5.0        |
| Apache Tika         | 3.2.3        |
| ZXing (barcode)     | 3.5.4        |
| Jedis (Redis)       | 7.2.1        |
| Freemarker          | 2.3.34       |

---

## Migration Guides

### From < 2.6.5 (SummerRunner removed)

1. Delete classes implementing `SummerRunner` or `IdleEventMonitor.IdleEventListener`.
2. Implement `AppLifecycleListener` **or** extend `AppLifecycleHandler`.
3. Move `SummerRunner.run()` logic → `AppLifecycleListener.beforeApplicationStart()`.
4. Move idle listener logic → `AppLifecycleListener.onIdle()`.
5. Set `nio.server.idle.threshold.second` / `gRpc.server.idle.threshold.second` in config.

### From < 2.6.6 (URI method rename)

- `SessionContext.uri()` → `SessionContext.uriRawDecoded()`

### From < 2.6.0 (encryption format change)

The encryption format changed in 2.6.0. Before upgrading, either:

```bash
java -jar your-app.jar -decrypt
```

or redeploy with `DEC(...)` values and let the new version re-encrypt them.

### From < 2.6.0 (API renames)

| Old                                                                          | New                                  |
|------------------------------------------------------------------------------|--------------------------------------|
| `@Controller.implTag`                                                        | `@Controller.AlternativeName`        |
| `@Service.implTag`                                                           | `@Service.AlternativeName`           |
| `@Log.hideJsonStringFields` / `hideJsonNumberFields` / `hideJsonArrayFields` | `@Log.maskDataFields`                |
| `ServiceContext`                                                             | `SessionContext`                     |
| `@ImportResource.checkImplTagUsed`                                           | `@ImportResource.whenUseAlternative` |
| `@ImportResource.loadWhenImplTagUsed`                                        | `@ImportResource.thenLoadConfig`     |
| `BootHealthInspectorImpl`                                                    | `@DefaultHealthInspector`            |
| `ServiceContext.reset()`                                                     | `SessionContext.resetResponseData()` |
| DB config `hibernate.*`                                                      | `jakarta.persistence.*`              |

