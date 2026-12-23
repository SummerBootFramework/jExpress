**English** | [中文](GUIDE_zh-CN.md)

# GUIDE.md — jExpress Java Developer Guide (Code-Aligned)

> **Audience**: Java developers who build and maintain services with jExpress.
> `README.md` is for **IT selection/governance decision-makers**, not implementation details.

## 1. Recommended reading order

1. [README.md](../README.md): selection and governance view
2. [CHANGES.md](CHANGES.md): version deltas and breaking changes
3. [ADR Index](ADR/README.md): architecture decision context
4. This guide: implementation behavior and operational config keys

## 2. Maven integration (developer defaults)

### 2.1 Recommended: inherit `jexpress-starter-parent`

```xml
<parent>
    <groupId>org.summerboot</groupId>
    <artifactId>jexpress-starter-parent</artifactId>
    <version>${jexpress.version}</version>
    <relativePath/>
</parent>


<dependencies>
<dependency>
    <groupId>org.summerboot</groupId>
    <artifactId>jexpress-starter</artifactId>
</dependency>
</dependencies>
```

### 2.2 If your project must keep a corporate parent: import BOM

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.summerboot</groupId>
            <artifactId>jexpress-dependencies</artifactId>
            <version>${jexpress.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

### 2.3 Legacy coordinate compatibility

You can still use `org.summerboot:jexpress` for smooth upgrades, but new projects should prefer `jexpress-starter`.

### 2.4 PDF/template capability is opt-in

PDF and template features were split to `jexpress-pdf` (ADR-0001). Add it only when needed.

### 2.5 Netty modules (REF284-minor8)

`jexpress-core` depends on the Netty modules that it uses (transport, handler, `codec-http`, `codec-stomp`, the epoll and kqueue transports with their native libraries, netty-tcnative), not on `netty-all`.
An application that needs another Netty module (HTTP/2, DNS, QUIC ...) adds it, and takes its version from `netty.version` of `jexpress-dependencies` (the BOM has no entry for the modules that the framework does not use).

## 3. Module topology (ADR-0001)

| Module                    | Purpose                                  |
|---------------------------|------------------------------------------|
| `jexpress-dependencies`   | Dependency BOM                           |
| `jexpress-starter-parent` | Public parent POM                        |
| `jexpress-core`           | Core runtime (HTTP/gRPC/security/config) |
| `jexpress-pdf`            | Optional PDF/template extension          |
| `jexpress-starter`        | Recommended app entry dependency         |
| `jexpress`                | Legacy-compatible aggregate artifact     |

## 4. Minimal bootstrap and lifecycle

### 4.1 Minimal startup

```java
import org.summerboot.jexpress.boot.SummerApplication;

public class Main {
    public static void main(String[] args) {
        SummerApplication.run();
    }
}
```

### 4.2 Lifecycle extension (replacing old SummerRunner)

- Implement `AppLifecycleListener`, or extend `AppLifecycleHandler`.
- Common hooks: `initCLI`, `initAppBeforeIoC`, `initAppAfterIoC`, `beforeApplicationStart`, `onIdle`.

## 5. Startup directories and naming

### 5.1 Auto-initialized files at startup

- `etc\boot.conf` (auto-created if missing)
- `etc\master.password` (filename configurable via boot settings)

### 5.2 Choosing config directory

Use one of:

- `-cfgdir <path>`: explicit config directory
- `-domain <name>`: `standalone_<name>\configuration`

If neither is provided, default is `.\configuration`.
Log and plugin directories are siblings of the config directory: `log`, `plugin` (both names configurable).

### 5.3 Default config filenames (overridable in `boot.conf`)

| Config key               | Default value         |
|--------------------------|-----------------------|
| `naming.file.AuthConfig` | `cfg_auth.properties` |
| `naming.file.SMTPConfig` | `cfg_smtp.properties` |
| `naming.file.NIOConfig`  | `cfg_nio.properties`  |
| `naming.file.gRPCConfig` | `cfg_grpc.properties` |

## 6. Config model, template generation, and hot reload

### 6.1 Config model

- Config classes extend `BootConfig` and map fields via `@Config`.
- `ConfigUtil` handles loading, validation, and hot-reload monitoring.
- Hot reload (REF284-NM3): `ConfigurationMonitor` watches the config folder. A config file is reloaded once, `default.ConfigChangeMonitor.Throttle.Milliseconds` (default `100`, the command line option `-monitorInterval` sets it)
  after its last change, with what it has by then: an editor, `cp` and `kubectl cp` truncate a file and write it after that, it used to be reloaded empty and the second event was dropped. A change is a different time or a different
  content of the file: the second event of a write, and the write that the reload itself does when it encrypts a `DEC()` password, are not reloaded again; a `touch` reloads. The `pause` file is handled at once. An exception of a
  reload, or of a listener (`AppLifecycleListener.onConfigChangeBefore`, `onConfigChangedAfter`), is logged and the watcher goes on: a listener that throws in `onConfigChangeBefore` makes the reload fail (`onConfigChangedAfter` gets the
  exception as the cause, the settings stay as they were). The watcher ends, and logs it, only when its folder cannot be watched any more. When the events of the operating system overflow, the config files are compared with what was loaded.
- The dump of a config (REF284-NM4): `JExpressConfig.info()` is written at the start (`DEBUG`), twice at every reload (`WARN`), and sent in the "Config Changed" e-mails of `AppLifecycleHandler`. It has the fields of the config. It does
  not have the raw keys and values of the file (`BootConfig.props`: the `ENC()` ciphertexts, and every key that no field wraps), a key store, a trust store or a password: mark such a field of your own config class `@JsonIgnore`
  (`BootConfigInfoTest` fails for the ones of the framework). A config that cannot be serialized gives the reason instead of failing the reload.
- The reload of the config of a client (REF284-R3Minor2): the `HttpClient` that a reload of `HttpClientConfig` (or `updateBuilder`) replaces still takes requests for `5` s, then no new one, and is closed when its
  requests are done, at the latest after `120` s (`retireMinWait()`, `retireMaxWait()`): read the client of `getHttpClient()` for every request. A connected `GrpcClient` connects again with the new settings, the
  channel that it replaces serves its calls in progress (the same times); a client that is not connected is not connected by a reload, and `close()` takes it off its config. Two config files of gRPC clients with
  load balancing need two `gRpc.client.LoadBalancing.scheme`: the same scheme fails the load. The JDK reads `networkaddress.cache.ttl`, `networkaddress.cache.negative.ttl`, `jdk.httpclient.keepalive.timeout` and
  `jdk.httpclient.keepalive.timeout.h2` once: a reload that changes one logs a WARN, the service has to be restarted.

### 6.2 Typical auto-generated config files

| File                  | Trigger                      |
|-----------------------|------------------------------|
| `cfg_auth.properties` | `AuthConfig` is loaded       |
| `cfg_smtp.properties` | `SmtpClientConfig` is loaded |
| `cfg_nio.properties`  | `@Controller` is detected    |
| `cfg_grpc.properties` | `@GrpcService` is detected   |

Use `-cfgdemo` to export templates.

### 6.3 DEC/ENC behavior

- `DEC(...)`: converted to `ENC(...)` on startup/hot reload (when master password is set)
- `ENC(...)`: transparently decrypted when read

Common CLI:

- `-encrypt`, `-decrypt`, `-format`
- `-psv <envId>`
- `-monitorInterval <milliseconds>`: the time that a config file has to be quiet before it is reloaded, default `100` (REF284-NM3: it said seconds, the value was always milliseconds)

## 7. Key and certificate templates (REF283-19.6)

`ApplicationUtil.createIfNotExist(...)` no longer copies security template resources for these names; it now generates them dynamically via `TemplateKeys`:

- `keystore.p12`
- `truststore.p12`
- `truststore_empty.p12`
- `jwt_private.key` / `jwt_public.key`
- `keystore_ml-kem-1024.p12`
- `truststore_ml-kem-1024.p12`
- `jwt_private_ml-kem-1024.key` / `jwt_public_ml-kem-1024.key`

Current behavior:

- RSA keystore creates 6 backward-compatible aliases: `server{1..3}_{2048|4096}.jexpress.org`
- Each RSA cert SAN includes at least `localhost` (DNS) and `127.0.0.1` (IP)
- `truststore*.p12` is derived from sibling `keystore.p12`
- JWT RSA key uses 4096 bits; if only public key is missing, it is derived from private key
- Password source is `test.p12.password` in `application-test.properties`
- Existing target files are never overwritten (idempotent)

Upgrade note: if old sample key files still exist in a deployment, remove them and restart to regenerate deployment-unique key material.

## 8. JWT and authentication (ADR-0002)

- `jwt.impl`: `jjwt` (default) / `nimbus` / custom `JwtAgent` class
- `jwt.issuers.file`: multi-issuer verification entry point (channelized by `iss` whitelist). When it is not set, a sample `jwt_issuers.json.sample` is copied from the template resources next to the
  cfg file if it does not exist (it is never loaded as the setting)
- Naming by role (REF284-1): `jwt.sign.*` is about the tokens issued by this service, `jwt.self.parse.*` about the tokens of this service itself (no `iss`, or `iss` = `jwt.issuer`), `jwt.all.parse.*`
  about
  every parsed token, also those of other issuers. The 2.8.3 keys `jwt.ttl.minutes`, `jwt.audience`, `jwt.parse.maxTtl.minutes`, `jwt.copyAudToGroupsClaim` and `jwt.filter.*` are not read any more and
  are
  ignored silently (the defaults apply and the filter is off): rename them to `jwt.sign.ttl.minutes`, `jwt.sign.audience`, `jwt.all.parse.maxTtl.minutes`, `jwt.self.parse.copyAudToGroupsClaim` and
  `jwt.all.parse.filter.*` before you run `-format`
- `jwt.sign.ttl.minutes` (default `1440`): lifetime of the tokens issued by this service
- `jwt.sign.audience` (CSV, falls back to `jwt.issuer`; if both are empty, config load fails): the `aud` values that `BootAuthenticator.toJwt` writes into every token issued by this service
- `jwt.self.parse.audience` (CSV, falls back to `jwt.sign.audience`): the `aud` values that this service accepts, a token without `iss` or with `iss` = `jwt.issuer` must contain at least one of them.
  Set it
  only when it must differ from `jwt.sign.audience`, e.g. this service issues tokens for `orders-api` and `users-api` (`jwt.sign.audience=orders-api, users-api`) and is itself addressed as
  `auth-service`
  (`jwt.self.parse.audience=auth-service`). A warning is logged at startup if the two have no value in common (this service rejects its own tokens then). The `aud` of the tokens of other issuers is
  the
  `audience` of their channel in `jwt.issuers.file`
- `jwt.groupsClaim` defaults to `groups` and must not be `aud`
- `jwt.self.parse.copyAudToGroupsClaim` is migration-only compatibility behavior: `fromJwt` also reads the groups of the own tokens (never of other issuers) from `aud`
- `jwt.all.parse.maxTtl.minutes` (default `21600`) limits accepted token lifetime; `0` relaxes the check with warning
- `jwt.all.parse.filter.by`: the claim to filter, or a parameter of the JOSE header with the prefix `header.` (`header.kid`, `header.typ`, `header.alg`, REF284-2); blank = no filter, the two lists are
  ignored.
  A token without it, or with an empty list, is filtered as the text `null`. A list (`aud`, `groups`) is checked value by value, in any order (REF284-3). The filter is applied to every accepted token,
  the own
  tokens and those of other issuers, when a request is authenticated (HTTP, gRPC, WebSocket), not when a token is issued or logged out
- `jwt.all.parse.filter.Whitelist`: full-string match; a list needs at least one whitelisted value, the other values are not checked against it (REF284-3)
- `jwt.all.parse.filter.Blacklist`: reject on match (`find` semantics); a list is rejected when any of its values matches, also a whitelisted one (REF284-3)

### 8.1 Caller identity (REF283-V5-02)

- A caller of a token of this service is identified by `tenantId` + `id` (parsed from the `jti`).
- The callers of the external issuers (`jwt.issuers.file`) and of the LDAP login have `tenantId` and `id` `0`: they are identified by issuer + uid. `Caller.getIssuer()` is the `iss` of the token
  (`null` for the others),
  so `User.equals/hashCode` tell the same `sub` of two issuers apart. Do not key application data by `id` for them, use `getIssuer()` + `getUid()`.

### 8.2 Login throttling (REF283-V5-03)

- The failed logins are counted per user name + address and per address (the TCP peer: `X-Forwarded-For` is never trusted, behind a reverse proxy it is the address of the proxy). When a counter
  reaches its limit within the
  window its key is locked and `BootController.login` answers `429` with `Retry-After`, without asking the directory (also for the right password, and the same for an unknown user name).
  The lock doubles for every following lock up to the maximum; a successful login clears the user name + address counter.
- Keys of the auth cfg file (section 1.4), `0` turns a limit off: `login.throttle.maxFailures.perUser=5`, `login.throttle.maxFailures.perAddress=100`, `login.throttle.window.seconds=300`,
  `login.throttle.lock.seconds=60`, `login.throttle.lock.max.seconds=900`.
- A failed login is answered after at least `login.failure.minDuration.milliseconds` (default `300`), so the duration does not tell a wrong password from an unknown user name.
- The counters are in the memory of the node: override `BootAuthenticator.loginThrottle()` to share them in a cluster. Behind a reverse proxy raise the per-address limit or set it to `0`.

### 8.3 LDAP password scheme (REF283-V5-04)

- The scheme that `LdapAgent.createUser/changePassword/generateSSHA` write into `userPassword` is a setting of each `LdapAgent` instance, the directory server has to support it:
  `PBKDF2-SHA256` / `PBKDF2-SHA512` (`{PBKDF2-SHA256}iterationssalthash`, OpenLDAP `pw-pbkdf2` module) or `SSHA512` / `SSHA384` / `SSHA256` (salted SHA-2: 389-DS, OpenDJ, OpenLDAP `pw-sha2`).
    - `new LdapAgent(cfg, baseDN, isAD, tenantGroupName, passwordAlgorithm)` sets it for the instance. The constructor without it, and a blank value, use `AuthConfig.DEFAULT_LDAP_PASSWORD_ALGORITHM`,
      which is `algorithm.PasswordDigest` of `boot.conf` (section 5.2, default `PBKDF2-SHA256`, read once at startup).
    - `LdapAgent.build()` uses `ldap.PasswordAlgorithm` of the auth cfg file (blank by default = the `boot.conf` value).
    - The `algorithm` argument of `createUser` / `changePassword` is for that call only, blank = the algorithm of the agent. `agent.generateSSHA(password)` uses the algorithm of the agent,
      the static `LdapAgent.generateSSHA(password, algorithm)` the given one (blank = the `boot.conf` value).
- `SSHA` (SHA-1), `SMD5` (MD5) and other JDK digests (e.g. `SHA3-256`, the former default, which no directory server verifies) still work and log a warning. The hashes that are already in the
  directory are not changed.

### 8.4 Endpoint access control (REF283-V5-D1)

- Four annotations decide who may call a `@Controller` method, on the method or on the class: `@RolesAllowed` (a caller who has one of the roles), `@PermitAll` (a logged-in caller who has any declared
  role), `@DenyAll` (nobody: 401 without a valid token, 403 with one)
  and `@Anonymous` (`org.summerboot.jexpress.annotation.rest.Anonymous`: public on purpose, no token needed). Only one of them is allowed on the same method or class, otherwise the application does
  not start.
- The annotation of the method wins over the annotation of the class. A class-level annotation applies to every method of the class that has none of its own, also the inherited ones. It is the
  annotation of the controller class, otherwise the one of the nearest superclass that has one.
  Example: `@DenyAll` on the class locks it, `@RolesAllowed("Admin")` or `@Anonymous` on a method opens that method.
- A method that has none of the four, on the method and on the class, is public (the documented default: no token check). These methods are listed in a warning at startup, mark the ones that are meant
  to be public with `@Anonymous`.
- `security.defaultDeny` (boot.conf, section 5.8, default `false`, read at startup): `true` denies such a method like `@DenyAll`. The login, logout and one-time token methods of `BootController` are
  marked `@Anonymous`, an application that overrides them has to mark its override.
  Add an annotation to every method in the startup list first, then turn it on.
- Moving from older versions: `@PermitAll` or `@DenyAll` on a controller class used to be ignored (the methods were public), now they apply. The class-level `@RolesAllowed` of a base controller now
  also applies to its subclasses.

### 8.5 LDAP: a directory server that does not answer (REF284-NM1)

- `ldap.connect.timeout.seconds` (default `5`: the TCP connection and the answer to the bind of the connection) and `ldap.read.timeout.seconds` (default `10`: the answer to a request after it, a search, the bind of the
  user; it is also the time limit that a search asks the directory server for), `0` = no limit (a SECURITY WARNING is logged). A login makes four requests (bind, two searches, the bind of the user): it can take up
  to about 40 s with the defaults, `nio.server.BizExecutor.TaskTimeoutSeconds` (9.5) is the limit of the whole request.
- `ldap.maxConcurrent` (default `200`, `0` = unlimited, a SECURITY WARNING is logged): the most LDAP connections that are open at the same time, the logins and the code that builds an `LdapAgent` together. Every
  connection has a platform thread of the JNDI provider, a directory server that does not answer keeps one for every login that waits for it. An `LdapAgent` above the limit fails at once with a
  `ServiceUnavailableException` (a login is answered `503` with `Retry-After`, the other requests of the server are not affected): close every `LdapAgent` (try-with-resources), a connection that is not closed keeps its permit.
- The lookup of the user of a login asks the directory server for at most 10 entries (`LdapAgent.LOGIN_MATCH_LIMIT`): more entries of one login name is a `SizeLimitExceededException`, not a login as the first of them.
  `query(...)` and `queryPerson(...)` of your own code are not limited, `query(filter, countLimit)` and `queryPerson(key, value, countLimit)` limit them. An `LdapAgent` is for one login: `authenticateUser` leaves its connection
  bound as the user.

## 9. HTTP/NIO and gRPC boundary settings

### 9.1 NIO request-body size limit

- Config key: `nio.server.HttpObjectAggregator.maxContentLength` (default `65536` bytes, `0` = no request body is accepted, must not be negative)
- `NioServerHttpRequestHandler` has no independent payload-limit option; it handles already-aggregated `FullHttpRequest`
- REF284-Minor3: a request whose body is over this limit is answered `413` (the error says "HTTP content length exceeded 65536 bytes.") and the connection is closed after the answer. The answer is written in its turn, after the
  responses of the requests that the connection has before it: the aggregator of Netty wrote it at once, so a client that pipelined `GET /slow` and a body that is too large took the 413 for the answer to `/slow`
  (`InOrderHttpObjectAggregator`). `Expect: 100-continue` with a `Content-Length` over the limit is answered the same way; `100 Continue` itself is still written at once (an interim response).
- REF284-minor2: a value that Netty rejects fails the load of the cfg file, with the name of the key in the message (the server used to start, and every connection failed with an exception in `initChannel`):
  `nio.server.httpServerCodec.MaxInitialLineLength`, `MaxHeaderSize` and `MaxChunkSize` must be positive, `nio.server.HttpObjectAggregator.maxContentLength` must not be negative, `nio.server.socket.SO_BACKLOG` must
  not be negative, `SO_RCVBUF` and `SO_SNDBUF` must be positive, `nio.server.EventLoopGroup.AcceptorSize`, `WorkerSize` and `nio.server.ssl.SessionTimeoutSeconds` must not be negative

### 9.2 File upload path

- Without upload handler, `BootHttpFileUploadRejector` rejects multipart uploads.
- With `BootHttpFileUploadHandler`:
    - pre-check via `Content-Length`
    - chunk-level cumulative-size check
    - final threshold is decided by app logic `getCallerFileUploadSizeLimit_Bytes(...)`
    - Every multipart request gets exactly one response (REF283-V5-09): `onFileUploaded(...)` is called once, for the only file, when the whole request is received (`params` has all the attributes of
      the request).
      More than one file part: `400`, the method is not called. No file part: `400`. Send several files in separate requests. The media type `multipart/form-data` is matched case-insensitively.
- Under keep-alive, request-scoped `params/caller` state is reset for each new request.
- REF284-M1: `authenticate`, `isValidRequestPath`, `getCallerFileUploadSizeLimit_Bytes` and `onFileUploaded` are called by a thread of the handler executor (`nio.server.HandlerExecutor.Size`, default `64`,
  `0` = the event loop), they may block. The `file` of `onFileUploaded` is a temp file that is deleted when the method returns: move or copy it inside the method.
- REF284-M8: the temp folder (`nio.server.webserver.tempupload`) is checked when the server starts (an unusable folder stops the start). `nio.server.webserver.upload.MaxAttributeBytes` (default `1048576`) is the
  largest value of a form field (`413`), `nio.server.webserver.upload.MaxConcurrent` (default `100`) the most uploads in progress (`429`); `0` = unlimited. A body that is not valid multipart is answered `400`
  (`500` for a disk error), and so is an exception of the application's methods (`500`), a multipart `Content-Type` whose boundary has no value (`400`).
- REF284-M3: an upload is not accepted behind a request of the same connection that has no response yet (HTTP/1.1 pipelining): the upload handlers answer on their own, the response would come before the ones
  of the requests that were sent first. The upload is refused (nothing of it reaches `onFileUploaded`), the responses that are owed are written, and the connection is closed a second later: the client sends the
  upload again on a connection of its own (RFC 7230 6.3.2). A client that waits for a response before it sends the upload (a browser, curl) is not affected.
- REF284-R3Minor7: a multipart request whose head the HTTP codec could not read (two `Content-Length` that differ, `Content-Length` with `Transfer-Encoding`, ...) is answered `400` and its connection is closed,
  before `authenticate` and without a place of the uploads. A part of the body that the codec could not read: `400`, the connection is closed, `onFileUploaded` is not called.
- REF284-R3Minor7: `nio.server.webserver.upload.MaxConcurrentPerCaller` (default `10`, `0` = unlimited) is the most uploads in progress of one caller (its tenant and its uid, the caller of `authenticate`;
  `callerKey(Caller)` can be overridden), within `MaxConcurrent`: `429` above it. Raise it for an integration that uploads many files at the same time with the same credentials.
- REF284-R3Minor7: an upload that is refused before its body is read (`400`, `401`, `413`, `429`, `500` of the precheck) is answered with `Connection: close`, nothing more is read from its connection, and the
  connection is closed a second after the answer (the client is still sending the body: a close at once can reset the connection before the client has read the answer).

### 9.3 Caller filtering

- NIO: `nio.server.filter.CallerAddress.*`
- gRPC: `gRpc.server.filter.CallerAddress.*`
- REF284-R3Minor4: an entry of the whitelist or the blacklist is one of these, and it is compared in that one way:
  - an IP address (`10.0.0.5`, `2001:db8::1`, `[::1]`, `fe80::1%eth0`): the address of the connection is that address, an IPv6 address whatever way it is written and without its scope, `::ffff:a.b.c.d` as its
    IPv4 address. The blacklist entry `1.2.3.4` blocks that address only (not `11.2.3.4`);
  - a network in the CIDR notation (`10.0.0.0/8`, `192.168.1.0/24`, `2001:db8::/32`);
  - a host name (`api.example.com`): the name of the caller, whatever the case. It needs `*.filter.CallerAddress.option` `HostName`, `AddrHostName` or `CanonicalHostName` (a DNS lookup);
  - `regex:<pattern>`: the pattern matches the whole text of the address that the option gives (`HostAddress`: `10.0.0.5`, an IPv6 address in its full form `2001:db8:0:0:0:0:0:1`), in the whitelist and in the
    blacklist; `regex:.*\\.example\\.com` in the cfg file for a part. A comma separates the entries, a regex can not have one.

  The entries are parsed when the config is loaded (the log has them by kind), anything else stops the start with the way to write it: `1.2.3.*` is `1.2.3.0/24`, `192\\.168\\.1\\..*` is `192.168.1.0/24` or
  `regex:192\\.168\\.1\\..*`. A caller that an entry of the blacklist matches is refused, then a caller that no entry of a whitelist matches.
- The address and network entries are applied when the connection is accepted, before the TLS handshake (NIO), whatever the option is; the host name and regex entries too, unless the option looks the name of the
  caller up in the DNS: then when the request is processed (a lookup would block the event loop). The request filter (`nio.server.filter.Request.*`) and the JWT filters keep their regexes (REF283-19.3).

### 9.4 gRPC inbound message size

- Server: `gRpc.server.channel.maxInboundMessageBytes` (gRPC default 4MB if unset)
- Client: `gRpc.client.channel.maxInboundMessageSize` (gRPC default 4MB if unset)
- Call report (REF284-NC4): `gRpc.server.log.maxBodyChars` (default `8192`) is the most characters of text that the report of a call (written when the call ends, while the logger `GrpcServerCallListener`
  is at `INFO`) keeps of the request messages, and the same of the response message. A message is logged whole or not at all: the first request message that does not fit, and the ones after it, are left out
  and the report says how many messages and bytes (the size in the report is the size of the protobuf messages); a call with several response messages logs the last one. `0` = no message is logged, they are
  still counted; a value above `65536` logs a SECURITY WARNING. The memory that the calls that run can take is their number (`gRpc.server.BizExecutor.MaxSize`) x 2 x this value (a client streaming call
  that does not end used to keep the text of all its messages), so it is not for a whole message: the limit of one message is `gRpc.server.channel.maxInboundMessageBytes`.

### 9.5 Connection and resource limits (REF283-V5-01, REF283-V5-07, REF283-V5-08, REF284-C2, REF284-C3, REF284-M1, REF284-M2, REF284-M3, REF284-M6, REF284-M7, REF284-minor4, REF284-minor5)

- Idle connections: `nio.server.HttpIdleTimeoutSeconds` (default `60`, `0` = never) closes an HTTP connection that has had no read, no write and no request in progress for that time. A request that is
  being processed and a
  response that is being sent keep it open; WebSocket connections are not affected. `nio.server.ReaderIdleSeconds` / `WriterIdleSeconds` (default `0`) are the heartbeat of non-HTTP socket clients (the
  writer idle writes the raw text `ping`).
- Business executor queue: `nio.server.BizExecutor.QueueSize` (default `1000`, used by `CPU`, `IO` and `Mixed` only, not by the default `VirtualThread` mode): a request that does not fit in gets `429`. A cfg
  file generated by an earlier version has `2147483647`, change it.
- Business executor limit (REF284-C2, REF284-4): in the default `VirtualThread` mode every request runs in its own virtual thread, nothing is pooled, and a `Semaphore` limits how many of them run at the same
  time: the larger of `nio.server.BizExecutor.CoreSize` and `nio.server.BizExecutor.MaxSize` (both `0`, or not in the cfg file, = `10000`). `QueueSize`, `KeepAliveSeconds`, `prestartAllCoreThreads` and
  `allowCoreThreadTimeOut` are not used in this mode. A request above the limit gets `429` at once (the event loop takes the permit with a non-blocking `tryAcquire()` and never waits, no thread is created for
  the request, and a request body is not even decoded), with `Content-Length`, `Content-Type` and `Retry-After` (`nio.server.BizExecutor.RejectedRetryAfterSeconds`, default `1`, `0` = none). The connection stays
  open after the `429`, unless the request is not keep-alive or `nio.server.BizExecutor.RejectedCloseConnection=true` (overload protection: the client has to reconnect). The same for the gRPC server, with the
  same keys: `gRpc.server.BizExecutor.MaxSize` (and `gRpc.server.BizExecutor.QueueSize`, default `1000`, for the other modes); a gRPC call above the limit is reset at once, the client gets the status `INTERNAL`. The log of the
  rejected requests is one line per second. In code, `BootConfig.buildExecutor(...)` builds these executors (`BoundedVirtualThreadExecutor`) and `ExecutorStatus.of(executor)` reads their numbers.
- Business executor, the time of a task (REF284-NM1): the permit of a task goes back when the task returns, so a call that never returns (a dependency that does not answer: LDAP, a database, an HTTP service that is called
  without a timeout) kept its permit for ever, and when all the permits were kept every request was answered `429`. `nio.server.BizExecutor.TaskTimeoutSeconds` (default `120`, `0` = no limit, a SECURITY WARNING is
  logged, `VirtualThread` mode only) is the longest time that a request may be processed: a request that runs for longer has its thread interrupted (again every second until it ends), which sets free a call that waits on a socket, a
  sleep, a lock or a `Future`, is logged (a WARN per second, with the stack of the thread) and answered `504 Gateway Timeout` (error `SERVICE_TIMEOUT`, no alert e-mail) when it ends with an exception; a request that ends with a
  normal answer keeps it. Code that never looks at the interrupt (a loop) keeps its permit. Raise the limit for a service that has requests that really take longer (a report). `gRpc.server.BizExecutor.TaskTimeoutSeconds`
  is the same for the gRPC server, the call is closed with `DEADLINE_EXCEEDED`; its task is what the executor runs for a call (the callbacks of a call that are run one after the other), a stream whose messages always wait is one long task.
  In code: `BoundedVirtualThreadExecutor.setTaskTimeout(...)`, `isCurrentTaskTimedOut()` and `getTimedOutCount()`; `nio.server.BizExecutor.bizTimeoutWarnThresholdMs` only raises the level of the log of a slow request.
- Connections (REF284-M2): `nio.server.MaxConnections` (default `10000`, `0` = unlimited) is the most connections that the server has open, `nio.server.MaxConnectionsPerAddress` (default `0` = unlimited;
  an IPv6 client counts by its /64 network) the most of one client address. A connection above a limit, and a connection from an address that `nio.server.filter.CallerAddress.*` blocks (its address and network
  entries; its host name and regex entries unless the option needs a DNS lookup, REF284-R3Minor4), is closed before the TLS handshake. Set `MaxConnectionsPerAddress` when clients connect directly, leave `0` behind a load balancer or a NAT (all the
  connections have its address). The TLS handshakes are computed by their own threads (`nio.server.ssl.HandshakeExecutor.Size`, `0` = half of the processors), not on the event loop, and
  `nio.server.ssl.HandshakeTimeoutSeconds` (default `10`) is applied.
- Slow senders (REF283-V6-04, REF284-R3Minor7): a request has `nio.server.HttpRequestReadTimeoutSeconds` (default `30`, `0` = no limit) from its first byte, extended by a second for every
  `nio.server.HttpRequestReadMinBytesPerSecond` (default `1024`) bytes: the bytes of its head, then the content of its body. The chunk sizes, chunk extensions and trailers of a chunked body, and the bytes that
  the codec drops after a request that it could not decode, do not extend it.
- Slow readers (REF284-C3): while a client has not taken what the server wrote to it, it has `nio.server.ResponseWriteTimeoutSeconds` (default `30`, `0` = never) first, once, then it has to take at least
  `nio.server.ResponseWriteMinBytesPerSecond` (default `10240`) bytes for every second, whatever the size of the response: a client that reads slower is closed, one that reads nothing after the 30 seconds
  (`0` for the speed: no minimum speed, every write has the 30 seconds); it also applies to WebSocket messages. `Channel.isWritable()` turns false above
  `nio.server.socket.WRITE_BUFFER_HIGH_WATER_MARK` (default `131072`) and true again below `WRITE_BUFFER_LOW_WATER_MARK` (default `32768`): a handler that pushes messages (WebSocket) must check it
  before it writes, a message that is written to a client that does not read stays in the memory of the server.
- Pipelining (REF284-M3): a connection is served one request at a time, in order; the requests that a client sends before it has the response of the previous one wait, at most
  `nio.server.HttpPipeliningMaxQueued` (default `16`), a client that sends more is closed. An upload that is pipelined behind a request that is not answered is refused (9.2).
- WebSocket compression: `nio.server.WebSocket.Compress.maxAllocation` (default `0` = the same as `nio.server.WebSocket.maxFrameSize`) limits the inflated size of a frame, a larger frame closes the
  connection.
- WebSocket connections (REF284-M6): `nio.server.WebSocket.IdleTimeoutSeconds` (default `120`, `0` = never): the server pings a quiet connection after half of it, and closes (`1001`) a connection that has read
  nothing, not even the Pong that a peer sends by itself, for that time. `nio.server.WebSocket.MaxLifetimeSeconds` (default `0` = no limit) closes a connection that is that old, the client connects again with a
  new one-time token and is authenticated again. `nio.server.WebSocket.MaxConnectionsPerUser` (default `20`, `0` = unlimited) is the most connections of one caller, a handshake above it gets `429`. A
  message that a peer sends in fragments (Continuation frames) is one STOMP frame, and one `TextWebSocketFrame` or `BinaryWebSocketFrame` for a handler of `WebSocketFrame` (its size is limited by
  `nio.server.WebSocket.maxFrameSize`, a larger message raises a `TooLongFrameException` to the handler).
- Handler executor (REF284-M1): the upload handlers and the `@Service(type = Business)` handlers run on `nio.server.HandlerExecutor.Size` executors (default `64`, `0` = the event loop), the handler of the framework,
  the ping handler and the WebSocket handlers stay on the event loop. A connection whose executor is far behind (more than 128 tasks wait) is not read until it has caught up.
- Handlers of the application (REF284-Minor7): a handler that is a Guice singleton (`@Singleton` on a `@Service(binding = ChannelHandler.class)` class, whatever its `type`) must be `@ChannelHandler.Sharable`: the same
  instance is added to the pipeline of every connection, and Netty refuses a handler that is not sharable from the second connection on. The server does not start (the message has the name of the handler, its class and
  its type) instead of serving the first connection only. A handler that is not a singleton is made for every connection, it is not looked at and not created at the start.
- Exceptions (REF284-M7): the connection of an exception that no handler handled is closed, it is a debug message when the peer is gone (`IOException`), otherwise one warning per second without the stack trace
  (with it at the debug level or `-debug`). An answer that ends the connection (a request that failed to decode, `Connection: close`, a server that is shutting down) says `Connection: close`.
- Failed answers (REF284-R3M5): a request whose service or whose answer fails, also with an `Error` (`StackOverflowError`, `NoClassDefFoundError`, `AssertionError`), is answered with its error (`500`, `504` when it ran
  over `nio.server.BizExecutor.TaskTimeoutSeconds`); what the service had set as its answer (a text, data, a file) is not sent. When the answer of the error fails too (`beforeSendingError` of the application, the
  serialization of the error, a `ResponseEncoder`), the last resort is sent: the status of the error, the body `{"ref":"…","errors":[{"errorDesc":"Internal Server Error"}]}` (no code of the application runs,
  `beforeSendingError` is not called), `Connection: close`, and the connection is closed; the requests pipelined behind it are not processed (the client sends them again). The failure is logged (ERROR, at most one
  per second) and is in the report of the request (memo `lastResort`). An `OutOfMemoryError` is answered, then it goes on to the uncaught exception handler of the thread.
- Web resource cache: `default.web.resource.cache.maxEntries` (boot.conf, default `10000`, `0` = unlimited); only an existing file is cached, a new file is served without being cached when the cache
  is full.
- Downloads (REF284-minor4): a file (`sendFile`) and a `byte[]` (`sendData`) are answered with the headers of the server, and the connection of a keep-alive request stays open after them (it was closed after every
  download). A transfer that fails closes the connection. A `byte[]` (`SessionContext.response(byte[])`, or returned by a JAX-RS method) has the content type that was set on the context (`contentType(...)`,
  `application/octet-stream` when none, REF284-R3Minor6); it is an attachment named by `downloadFleName(...)` (the reference of the request when none), or shown when `downloadMode(false)` was set before.
- Port sharing (REF284-minor5): `nio.server.socket.SO_REUSEPORT` (default `false`, epoll on Linux only). With `false` a second instance on the same address and port stops with an address in use error. With `true`
  several processes listen on it and the kernel spreads the new connections, so a new version can start before the old one stops; all of them need it, and a second instance that is started by mistake then
  takes its share of the traffic without a word.

### 9.5.1 Graceful shutdown (REF284-M5, REF284-R3M1, REF284-R3M4)

- When the JVM is asked to stop (SIGTERM, Ctrl+C, `System.exit`), its one hook `ShutdownHook.jExpress` (`ShutdownCoordinator`) runs the phases of the shutdown one after the other:
  1. The ping of the HTTP server answers `503` and the one of the gRPC server (a method whose name ends with `/ping`) `UNAVAILABLE` (a load balancer takes the instance out), the HTTP answers end their connections
     (`Connection: close`), the scheduler fires no new job, the watcher of the config files stops.
  2. The servers keep serving for `shutdown.DelaySeconds` (boot.conf, default `0`; a little more than the health check interval of the load balancer, e.g. `5`).
  3. All the servers at the same time stop listening and answer what is in progress, for at most `shutdown.TimeoutSeconds` (boot.conf, default `30`, `0` = no waiting): an HTTP connection that has no request in
     progress is closed at once, the others when the answer of their request is written (REF284-R3Minor9; a WebSocket gets `1001`); a gRPC call that is not done then is cancelled. The scheduled jobs that run are
     waited for too.
  4. `AppLifecycleListener.onApplicationStop`, then the BackOffice executor, the HTTP and gRPC clients, what the configurations hold (JPA, Redis, the executors), the health monitor and JMX, and Log4j last.
- A phase that does not end in its time is left behind, the next one starts: the JVM exits at most `DelaySeconds + TimeoutSeconds + 55` s after it was asked to stop, a few seconds when everything stops at once.
  In Kubernetes keep `terminationGracePeriodSeconds` above `DelaySeconds + TimeoutSeconds + 15` (its default `30` is the default `TimeoutSeconds`).
- An application releases its own resources in a phase with `ShutdownCoordinator.JVM.register(phase, name, task)` (a hook of its own runs at the same time as all this). `NioServer.shutdown()`,
  `GrpcServer.shutdown()` and `SummerApplication.shutdown()` stop the servers only, with the same times (the gRPC server without the delay), and they can be started again. An interrupt of the thread that calls
  them does not cut the drain short, it is set again after it (REF284-R3Minor9).
- The framework turns the shutdown hook of Log4j off (`log4j2.shutdownHookEnabled=false`, unless the command line sets it): the logs of the shutdown are written. When Log4j was started before the framework (a static
  `Logger` in the main class) a WARN says to add `-Dlog4j2.shutdownHookEnabled=false` to the command line.

### 9.5.2 gRPC transport limits (REF284-NM5)

The REST port has a limit of the connections, a handshake time, an idle time and the times of the read and the write (9.5). The gRPC server has the options of the Netty builder, and they were all off. The keys are
`gRpc.server.channel.*`, they are applied when the server starts (a change needs a restart), `0` = off (a SECURITY WARNING is logged), and a value that gRPC would refuse fails the load:

| Key                                                   | Default | What it limits                                                                                                                                                                                                      |
|-------------------------------------------------------|---------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `gRpc.server.channel.maxConcurrentCallsPerConnection` | `100`   | the calls that one connection has in progress (HTTP/2 `MAX_CONCURRENT_STREAMS`), a client waits for a free place. With no limit one connection can take all the places of the executor (`gRpc.server.BizExecutor.MaxSize`) |
| `gRpc.server.channel.maxRstFrames`                    | `1000`  | the `RST_STREAM` frames that one connection sends in `gRpc.server.channel.maxRstWindowSeconds` (default `30`), a connection above it is closed: HTTP/2 rapid reset (CVE-2023-44487)                                    |
| `gRpc.server.channel.handshakeTimeoutSeconds`         | `10`    | the TLS handshake and the HTTP/2 negotiation (it was `120`), blank = the gRPC default                                                                                                                              |
| `gRpc.server.channel.maxConnectionIdleSeconds`        | `300`   | a connection with no call, counted from its start or from the end of its last call: it gets a `GOAWAY`, the client connects again when it needs it (it was never closed)                                               |

- A client sends `RST_STREAM` when it cancels a call (its deadline is over), so a connection that serves many clients (a proxy) and has many timeouts can reach `maxRstFrames`: the connection is closed with its calls, and the client
  gets `GOAWAY` with `ENHANCE_YOUR_CALM` and `too_many_rststreams`. Raise it for such a connection.
- The number of connections has no option in the gRPC builder (a `ServerTransportFilter` sees a connection, it cannot refuse it). Limit it in the load balancer, with `iptables connlimit`, or with the limit of file descriptors, and
  keep `maxConnectionIdleSeconds` and the handshake time short.
- The calls limit and the `RST_STREAM` limit are options of the Netty builder of `grpc-netty-shaded`; for another builder a WARN says that they are not applied.

### 9.6 Request path and query string (REF283-D7)

- The request path is decoded once and checked (path traversal, a second encoding layer, control characters: `400`).
- The query string is passed on as it is, it is not HTML-encoded. A parameter value is plain data: encode it where you write it into HTML (e.g. `org.owasp.encoder.Encode.forHtml`). A malformed escape
  (`%zz`) is rejected with `400`.

## 10. TLS/PQC default baseline (ADR-0003)

- `ssl.Provider` default: `JDK` (NIO/gRPC)
- `ssl.Protocols` default: `TLSv1.3` (NIO/gRPC)
- `ssl.Groups` default includes `X25519MLKEM768, X25519, secp256r1, secp384r1`
- `tls.RequirePostQuantumGroup=false` (warn by default, do not fail startup)
- `algorithm.RejectLegacy=false` (warn by default, do not fail startup)

Notes:

- Effective use of `X25519MLKEM768` depends on runtime JDK capability (full support requires JDK 25.0.5+).
- If gRPC client uses `gRpc.client.ssl.TrustStore.Default=TrustAll`, server certificate validation is disabled and a security warning is emitted.
- A gRPC server that has no key store (`gRpc.server.ssl.KeyStore` is not set) listens in plaintext: the calls, their messages and the tokens of their metadata are not encrypted. A SECURITY WARNING with its address is
  logged when the server is made (REF284-Minor7); a server with a key store says nothing.

## 11. Logging and sensitive-data masking (REF283-18.2)

- Config key: `logging.http.sensitiveHeaders`
- Default value: `Authorization, Proxy-Authorization, Cookie, Set-Cookie, X-API-KEY, X-AuthToken`
- Even when `nio.server.verbose.aspect.ReqHeader/RespHeader` is enabled, those header values are still masked
- HTTP RPC response-header logs also apply masking
- `-debug` mode disables this masking behavior (local debugging only)
- Data fields (REF284-Minor2): `@Log(maskDataFields = ...)` masks the whole value of a JSON string field, also when the value has a quote or a backslash, in the JSON as it is (the response body) and in the request body as the log has it
  (`SecurityUtil.sanitizeCRLF` escapes it before it is put in the report). The mask stopped at the first quote, and the rest of the value was written to the log. A value that is not closed (a body that is not valid JSON) is
  masked to the end of its line in the log.
- REF284-R3Minor3: at the debug level, the body of a request is in the report of the request only (with `@Log` and the masking), `NioHttpUtil` does not log it. With its logger (`io.netty.handler.logging.LoggingHandler`,
  or the root logger) at `DEBUG`, the `LoggingHandler` of Netty is in the pipeline of the HTTP server: it logs the events of a connection and the size of what it reads and writes (`READ: 512B`), not the bytes. It
  is behind the TLS handler, the bytes are the requests and the responses as they are (the `Authorization` header, the cookies, the passwords).
- Log4j is initialized by the framework once `etc/boot.conf` is loaded, with the `log4j2.xml` of the config folder (REF284-logging). A class that the loading of the boot config or of a config uses must not create a
  Log4j `Logger` in a static initializer, or log, before that: Log4j would start with its default configuration and the application would have no logs. Use `org.summerboot.jexpress.boot.config.DeferredLog`
  (REF283-17), the messages are logged after the logging is initialized.

## 12. Plugin extension (external JARs)

- Plugin directory: `<parent of config dir>\plugin`
- Startup scans JARs in this directory and includes discovered classes in reflective scanning
- Suitable for external extension implementations and config-bearing components

## 13. Upgrade checklist (developer side)

1. Move old `SummerRunner` logic to `AppLifecycleListener` / `AppLifecycleHandler`.
2. Stop depending on historical sample key files; clean old `keystore/truststore/jwt` sample artifacts.
3. If your service uses PDF features, ensure `jexpress-pdf` is explicitly added (ADR-0001).
4. For JWT migration, rename the 2.8.3 keys (`jwt.ttl.minutes`, `jwt.audience`, `jwt.parse.maxTtl.minutes`, `jwt.copyAudToGroupsClaim`, `jwt.filter.*` to `jwt.sign.ttl.minutes`, `jwt.sign.audience`,
   `jwt.all.parse.maxTtl.minutes`, `jwt.self.parse.copyAudToGroupsClaim`, `jwt.all.parse.filter.*`), and review `jwt.impl`, `jwt.issuers.file`, and `jwt.all.parse.maxTtl.minutes` (ADR-0002).
5. For TLS/PQC migration, review `ssl.Groups` and `tls.RequirePostQuantumGroup` (ADR-0003).

## 14. Common commands

```bash
# full test suite
mvn -o test




# core module only
mvn -o -pl jexpress-core test




# selected test classes
mvn -o -pl jexpress-core test -Dtest=NioServerMlKem1024Test,GrpcTlsProviderMatrixTest




# export config templates (example)
java -jar your-app.jar -cfgdemo -domain dev
```

## 15. Documentation maintenance rules

- **Code is the source of truth**: if docs conflict with runtime behavior, follow code.
- When behavior changes, update all of:
    - `docs/GUIDE.md` (English developer guide)
    - `docs/GUIDE_zh-CN.md` (Chinese developer guide)
    - `docs/CHANGES.md` (release change log)
    - `docs/ADR/*.md` (architecture rationale when long-term design tradeoffs are involved)

