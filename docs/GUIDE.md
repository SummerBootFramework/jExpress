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
- `jwt.issuers.file`: multi-issuer verification entry point (channelized by `iss` whitelist). When it is not set, a sample `jwt_issuers.json.sample` is copied from the template resources next to the cfg file if it does not exist (it is never loaded as the setting)
- `jwt.audience` falls back to `jwt.issuer`; if both are empty, config load fails
- `jwt.groupsClaim` defaults to `groups` and must not be `aud`
- `jwt.copyAudToGroupsClaim` is migration-only compatibility behavior
- `jwt.parse.maxTtl.minutes` (default `21600`) limits accepted token lifetime; `0` relaxes the check with warning
- `jwt.filter.Whitelist`: full-string match
- `jwt.filter.Blacklist`: reject on match (`find` semantics)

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
- Under keep-alive, request-scoped `params/caller` state is reset for each new request.

### 9.3 Caller filtering

- NIO: `nio.server.filter.CallerAddress.*`
- gRPC: `gRpc.server.CallerAddressFilter.*`
- Unified semantics: whitelist requires full match; blacklist rejects on match

### 9.4 gRPC inbound message size

- Server: `gRpc.server.channel.maxInboundMessageBytes` (gRPC default 4MB if unset)
- Client: `gRpc.client.channel.maxInboundMessageSize` (gRPC default 4MB if unset)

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
4. For JWT migration, review `jwt.impl`, `jwt.issuers.file`, and `jwt.parse.maxTtl.minutes` (ADR-0002).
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



