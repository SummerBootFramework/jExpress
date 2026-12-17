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
- `-monitorInterval <seconds>`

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

## 9. HTTP/NIO and gRPC boundary settings

### 9.1 NIO request-body size limit

- Config key: `nio.server.HttpObjectAggregator.maxContentLength` (default `65536` bytes)
- `NioServerHttpRequestHandler` has no independent payload-limit option; it handles already-aggregated `FullHttpRequest`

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

### 9.3 Caller filtering

- NIO: `nio.server.filter.CallerAddress.*`
- gRPC: `gRpc.server.CallerAddressFilter.*`
- Unified semantics: whitelist requires full match; blacklist rejects on match

### 9.4 gRPC inbound message size

- Server: `gRpc.server.channel.maxInboundMessageBytes` (gRPC default 4MB if unset)
- Client: `gRpc.client.channel.maxInboundMessageSize` (gRPC default 4MB if unset)

### 9.5 Connection and resource limits (REF283-V5-01, REF283-V5-07, REF283-V5-08)

- Idle connections: `nio.server.HttpIdleTimeoutSeconds` (default `60`, `0` = never) closes an HTTP connection that has had no read, no write and no request in progress for that time. A request that is
  being processed and a
  response that is being sent keep it open; WebSocket connections are not affected. `nio.server.ReaderIdleSeconds` / `WriterIdleSeconds` (default `0`) are the heartbeat of non-HTTP socket clients (the
  writer idle writes the raw text `ping`).
- Business executor queue: `nio.server.BizExecutor.QueueSize` (default `1000`, not used by the default `VirtualThread` mode): a request that does not fit in gets `429`. A cfg file generated by an
  earlier version has `2147483647`, change it.
- WebSocket compression: `nio.server.WebSocket.Compress.maxAllocation` (default `0` = the same as `nio.server.WebSocket.maxFrameSize`) limits the inflated size of a frame, a larger frame closes the
  connection.
- Web resource cache: `default.web.resource.cache.maxEntries` (boot.conf, default `10000`, `0` = unlimited); only an existing file is cached, a new file is served without being cached when the cache
  is full.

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

## 11. Logging and sensitive-data masking (REF283-18.2)

- Config key: `logging.http.sensitiveHeaders`
- Default value: `Authorization, Proxy-Authorization, Cookie, Set-Cookie, X-API-KEY, X-AuthToken`
- Even when `nio.server.verbose.aspect.ReqHeader/RespHeader` is enabled, those header values are still masked
- HTTP RPC response-header logs also apply masking
- `-debug` mode disables this masking behavior (local debugging only)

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

