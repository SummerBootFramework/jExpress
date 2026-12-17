## 📅 CHANGES

## 📌 TODO (post-quantum, waiting for ecosystem/standards)

- [ ] **PQC TLS certificates / server identity (ML-DSA)**: TLS certificates are still classical (RSA/EC). Blocked by JDK ML-DSA certificate support in the TLS stack and CA/client
  ecosystem. Until then
  keep RSA >= 3072 / EC >= P-384 (`SslUtil.warnQuantumVulnerableKeys` warns). Key exchange is already post-quantum (`X25519MLKEM768`).
- [ ] **JWT ML-DSA `alg` identifiers**: `MlDsaJwsAlgorithm` uses names from an IETF draft that is not a final RFC, so tokens may not interoperate with other implementations. Use
  ML-DSA JWTs only
  between jExpress services; re-check the names and keep the old ones accepted once the RFC is published.

## Version 2.8.4 (unreleased)

## ⚠️ BREAKING CHANGES in 2.8.4 - read before upgrading

- **JWT keys of the auth cfg file (`cfg_auth.properties`) are renamed, named by role (REF284-1)**: `jwt.sign.*` is about the tokens issued by this service, `jwt.self.parse.*` about the tokens of this
  service itself (no `iss`, or `iss` = `jwt.issuer`), `jwt.all.parse.*` about every parsed token, also those of other issuers. The old keys are **not read any more**:

| 2.8.3 and earlier          | 2.8.4                                 |
|----------------------------|---------------------------------------|
| `jwt.ttl.minutes`          | `jwt.sign.ttl.minutes`                |
| `jwt.audience`             | `jwt.sign.audience`                   |
| `jwt.parse.maxTtl.minutes` | `jwt.all.parse.maxTtl.minutes`        |
| `jwt.copyAudToGroupsClaim` | `jwt.self.parse.copyAudToGroupsClaim` |
| `jwt.filter.by`            | `jwt.all.parse.filter.by`             |
| `jwt.filter.Whitelist`     | `jwt.all.parse.filter.Whitelist`      |
| `jwt.filter.Blacklist`     | `jwt.all.parse.filter.Blacklist`      |

**An old key in your cfg file is ignored silently** (no error, no warning): the lifetime of the issued tokens (`1440` minutes), the lifetime limit (`21600` minutes), the `aud` (the value of
`jwt.issuer`) and the groups switch (`false`) fall back to their defaults, and the JWT filter is off. Rename the keys when you upgrade, and **before** you run `-format`: it writes only the keys that
are known now, so it drops the old ones (the old file is kept as `*.bk`). `JwtClaims.CONFIG_KEY` is `jwt.all.parse.maxTtl.minutes` now, the other keys (`jwt.issuer`, `jwt.groupsClaim`, ...) are
unchanged.

- **API (source incompatible)**: `AuthConfig.getJwtAudience()` is `getJwtSignAudience()` and returns a `Set<String>` (never null, empty if `jwt.sign.audience` and `jwt.issuer` are both blank), the new
  `getJwtSelfParseAudience()` is the accepted one; the `selfAudience` parameter of the constructor and of the `create(...)` methods of `MultiIssuerJwtAgent` is a `Set<String>` (blank values are
  ignored,
  null or empty = not checked). An override of `Authenticator.toJwt` that wrote `AuthConfig.cfg.getJwtAudience()` as `aud` must pass `getJwtSignAudience()` to `JwtClaimsBuilder.audience(...)`.
  `getJwtTTLMinutes()` and `getJwtAcceptedMaxTtlMinutes()` keep their names.

### REF284-1: the JWT keys are named by role, the `aud` of the issued tokens and the `aud` that this service accepts are separate settings, both are lists

- `jwt.audience` (REF283-18.6) was both the `aud` that `BootAuthenticator.toJwt` writes into every issued token and the `aud` that `MultiIssuerJwtAgent.parse` requires in an own token (no `iss`,
  or `iss` = `jwt.issuer`), so a service that issues tokens for other services (`aud` = the recipients) and is itself addressed by another `aud` could not be configured.
- `jwt.sign.audience` (was `jwt.audience`, CSV, one value is still valid, a value that contains a comma is split): `toJwt` writes every value into `aud`. Default: the value of `jwt.issuer`.
- New `jwt.self.parse.audience` (CSV, section 2. JWT): the `aud` values that this service accepts, the `aud` of an own token must contain at least one of them. Default: the value of
  `jwt.sign.audience`, so a cfg file of 2.8.3 behaves as before once its keys are renamed. A warning is logged at startup if `jwt.sign.audience` and `jwt.self.parse.audience` have no value in common
  (this service would reject the tokens it issues itself). Example: `jwt.sign.audience=orders-api, users-api` and `jwt.self.parse.audience=auth-service`.
- The `aud` of the tokens of other issuers is still the `audience` of their channel in `jwt.issuers.file`, `jwt.self.parse.*` is only about the own tokens.
- `jwt.all.parse.filter.by` / `.Whitelist` / `.Blacklist` (were `jwt.filter.*`) are `all`: `BootAuthenticator.verifyToken` filters a claim of every token that is accepted (the own tokens and those of
  other
  issuers) when a request is authenticated (HTTP, gRPC, WebSocket one-time token), not when a token is issued or logged out. A blank `jwt.all.parse.filter.by` = no filter (the lists are ignored). The
  behavior
  is unchanged, only the names and the documentation.
- `jwt.self.parse.copyAudToGroupsClaim` (was `jwt.copyAudToGroupsClaim`, REF283-14) is `self.parse`: `fromJwt` reads the groups from `aud` only of the own tokens, never of the tokens of other issuers.
  The behavior is unchanged, only the name.

### REF284-2: `jwt.all.parse.filter.by` can also filter a parameter of the JOSE header

- `jwt.all.parse.filter.by=header.<name>` selects a parameter of the JWS header (`header.kid`, `header.typ`, `header.alg`, `header.cty`, ...), `jwt.all.parse.filter.Whitelist` and `.Blacklist` are
  applied to its
  value like they are to a claim (a value that is not a string is filtered as its text, a token without the parameter as the text `null`). Example: `jwt.all.parse.filter.by=header.kid` and
  `jwt.all.parse.filter.Blacklist=old-key-2025, compromised-.*`.
- Every other value is still a claim, so the existing settings do not change (a claim whose name starts with `header.` can not be filtered any more). The prefix is explicit on purpose: a claim with
  the name of a
  header parameter (`typ` is a claim of Keycloak tokens), or a claim `kid` that the signer of a compromised key adds, must not take the place of the header value.
- The header is read from the token after the `JwtAgent` has accepted it (the signature covers it), new `JwtHeader.parse(token)`. A header with duplicate parameter names is rejected as an invalid
  token (RFC 7515 4), otherwise two parsers could read different values of the same token (the first `kid` or the last one). `BootAuthenticator.verifyToken` calls the new overridable
  `filterJwt(claims, token)`.

### REF284-3: `jwt.all.parse.filter.*` checks the values of a list one by one (`aud`, `groups`, ...)

- A claim or header parameter that is a list (`aud`, `groups`, `crit`, ...) was filtered as its text, `[a, b]`: the whitelist had to match that whole text, so the order of the values mattered, a list
  of unordered
  values had no stable text, and "contains this value" could not be written. Now every value is checked on its own, whatever the order:
    - **whitelist**: at least one value must be whitelisted, the other values are not checked against it (a token for `orders-api` and `users-api` passes the whitelist `orders-api`).
    - **blacklist**: the token is blocked when any value is blacklisted, also a value that is whitelisted.
    - A value that is not a list, and a list of one value, behave exactly as before. A token without the attribute, or with an empty list, is still filtered as the text `null`.
- Behavior change: an entry that was written for the text of a list (`\[orders-api\]`) does not match any more, write the value (`orders-api`).
- New overload `SecurityUtil.whitelistbalcklistilter(String memo, Collection<String> targets, Set<String> whiteList, Set<String> blackList)`, used by `BootAuthenticator.filterJwt`. The filters of the
  caller
  address and of the request (NioServer, gRPC) check one string and are unchanged.

## Version 2.8.3 (2026-12-15)

## ⚠️ BREAKING CHANGES in 2.8.3 - read before upgrading

- ** `EncryptorUtil` renamed to `EncryptionUtil`
- **JWT lifetime is limited (`jwt.parse.maxTtl.minutes`, default `21600` = 15 days)**: every parsed JWT (own and other issuers) must carry `exp`, and `exp - iat` must not exceed
  the limit (no `iat`: measured from now), otherwise `JwtAuthException` is thrown. Tokens without `exp` are no longer accepted. Set the value above your longest token lifetime, or
  `0` to disable (not recommended, logs a warning). Custom `JwtAgent` implementations must accept the
  max TTL as the 5th parameter of `init(...)` and call `JwtClaims.check(...)` in `parse(...)`, see [ADR-0002](adr/0002-jwt-agent-multi-issuer.md).




- **Expired / not yet valid X.509 certificate files are rejected at load time** (`EncryptionUtil.loadPublicKey`, used for JWT public keys and `jwt.issuers.file` channels):
  startup fails with `CertificateExpiredException` / `CertificateNotYetValidException`. Renew the certificate, or use a `-----BEGIN PUBLIC KEY-----` file instead.
- **JWKS / JWT hardening**: JWKS keys that are RSA < 2048 or > 8192 bits, have an even / < 3 / > 32-bit exponent, or EC points not on the curve are skipped; the Nimbus ML-DSA
  verifier rejects tokens with an unknown `crit` header; `JwtAgentFactory` no longer runs static initializers of configured classes that are not a `JwtAgent`.
- **Default TLS cipher suites changed (REF283-11)** when `ssl.CipherSuites` is not set: `SecurityUtil.CIPHER_SUITES` (TLS 1.3 + TLS 1.2 ECDHE GCM/ChaCha20 only) now applies to the HTTP
  server (replaces Netty's `Http2SecurityUtil.CIPHERS`), the gRPC server/client, the HTTP client and the MQTT client (they used the JDK/library defaults before). Peers that need CBC or
  static-RSA suites must be upgraded, or set `ssl.CipherSuites` explicitly (the gRPC client keeps its `ssl.ciphers` key).
- **Token blacklist keys changed** to `iss|jti` (or `iss|sha256:<token hash>` when `jti` is missing): old blacklist entries (plain `jti`) no longer match, and `tenantId/userId`
  are parsed from `jti` only for own tokens.




- **`count.algorithm.SecretKey.iteration` default `310000` → `600000`** (PBKDF2-HMAC-SHA256, OWASP). The value feeds the AES key derivation of
  `EncryptionUtil.encrypt/decrypt(password, ...)` and of
  every `ENC(...)` config value, so anything encrypted with the old default can no longer be decrypted and fails with `javax.crypto.AEADBadTagException: Tag mismatch`.
    - Keep existing data working: set `count.algorithm.SecretKey.iteration=310000` in `boot.conf` (any explicitly configured value is unaffected), or
    - re-encrypt all `ENC(...)` values and encrypted files with the new default. Values encrypted with 600000 cannot be decrypted by older versions.
    - Also verify `algorithm.SecretKey`, `length.algorithm.SecretKey.Bits`, `length.algorithm.SecretKey.Salt.Bits` and the master password are the same as when the data was
      encrypted.
- **`algorithm.Asymmetric` default `RSA` → `ML-KEM-1024`**: asymmetric encryption that relied on the default now uses ML-KEM and cannot decrypt RSA-encrypted data. Set
  `algorithm.Asymmetric=RSA`
  explicitly to keep using existing RSA key pairs (`transformation.Asymmetric` only applies to RSA). Loading existing key files auto-detects the algorithm from the key itself and
  is not affected.
- **`LdapAgent` password algorithm is per instance (REF283-V5-04)**: the static `LdapAgent.PASSWORD_ALGORITHM` (2.8.2: `SHA3-256`) is removed and `LdapAgent.generateSSHA(String)` is an instance method
  now, it uses the
  algorithm of the agent. Give the algorithm to the new constructor `LdapAgent(cfg, baseDN, isAD, tenantGroupName, passwordAlgorithm)`, or call the static
  `LdapAgent.generateSSHA(password, algorithm)`. Without an
  algorithm the new `boot.conf` key `algorithm.PasswordDigest` (section 5.2, default `PBKDF2-SHA256`) is used, and `ldap.PasswordAlgorithm` of the auth cfg file (the algorithm of `LdapAgent.build()`)
  is blank by default now.
- **`boot.conf` key `algorithm.Messagedigest` is renamed to `algorithm.MessageDigest`** (section 5.2, default `SHA3-256`). The keys are case-sensitive, the old name is not read any more: if you set
  it, rename it, otherwise the
  default `SHA3-256` is used for `EncryptionUtil.md5(...)` and the digest of the hybrid encryption.
- **Runtime requires JDK 25.0.5+** for the post-quantum TLS group `X25519MLKEM768` (see REF283-3).
- **JWT API no longer exposes jjwt types** (`JwtAgent` replaces direct `JwtUtil` use; `JwtUtil` is kept only as a deprecated reference and is no longer initialized by
  `AuthConfig`):
    - `Authenticator.toJwt(Caller, String)` now returns `JwtClaimsBuilder` instead of `io.jsonwebtoken.JwtBuilder`: replace `Jwts.builder().id(..).claim(..).audience().add(..)`
      with
      `new JwtClaimsBuilder().id(..).claim(..).audience(..)`.
    - `AuthenticatorListener.onLogout(Claims, ...)` now takes `JwtClaims` instead of `io.jsonwebtoken.Claims`; `BootAuthenticator.parseJWT/fromJwt` use `JwtClaims` as well.
    - Use `AuthConfig.cfg.getJwtAgent()` (`sign`, `parse`, `generateHmacKey`, ...) instead of the static `JwtUtil` methods.
    - ✨ New `AuthConfig` setting `jwt.impl` (default `jjwt`): `jjwt`, `nimbus` (HMAC/RSA/EC/ML-DSA, needs `com.nimbusds:nimbus-jose-jwt` on the classpath), or the fully qualified
      class name of your own `JwtAgent` implementation.
    - ✨ N
      New `AuthConfig` setting `jwt.issuers.file`: a JSON file of other trusted issuers (channels) for verifying external tokens. `iss` is a whitelist (unknown `iss` is rejected;
      no `iss`
      or `iss` = `jwt.issuer` keeps using the default keys), each channel restricts `algorithms` (RS/PS/ES only) and optional `allowedKids`, and gets its keys from public key /
      X.509 certificate
      files and/or an https JWKS endpoint, given directly or by OIDC discovery (`"discovery": true` or `"discoveryUrl"`) (cached, refreshed on unknown `kid` with a cooldown, a
      failed fetch only logs a warning and is retried). See [jwt-issuers-sample.md](adr/0002-jwt-issuers-sample.md)
      for the full sample and field reference, [ADR-0002](adr/0002-jwt-agent-multi-issuer.md) for the design (`JwtAgent` replaces `JwtUtil`, jjwt/Nimbus switch, multi-issuer,
      comparison with Spring Security), and [jwt-multi-issuer.md](adr/0002-jwt-multi-issuer.md) ([中文](adr/0002-jwt-multi-issuer_zh-CN.md)) for usage and benefits.

### 🐛 REF283-1: Jackson 3 deserialization: restore Jackson 2 constructor selection (default constructor + setters)

- ✨ **New config `jackson.deserialization.preferDefaultConstructor`** (BackOffice, `etc/boot.conf`, default `true`): when a class has both a default constructor and a public
  multi-arg constructor and
  `javac -parameters` is enabled, Jackson 3 picks the multi-arg constructor by parameter names (missing JSON properties become `null`/`0`, field initializers are lost), while
  Jackson 2 and jExpress
  before 2.7.5 used the default constructor + setters.
    - `true` (default): default constructor + setters (Jackson 2 behavior)
    - `false`: Jackson 3 behavior
    - Not affected: records, classes without a default constructor, and constructors annotated with `@JsonCreator`
    - Applied via `ConstructorDetector.withAllowImplicitWithDefaultConstructor(...)` in `BeanUtil` JSON/XML mappers

### 🐛 REF283-2: HttpClient proxy returns 407 for HTTPS via authenticating proxy (regression since 2.7.4)

- 🔧 **Default of `jdk.http.auth.tunneling.disabledSchemes` restored to empty** (`HttpClientConfig`): since 2.7.4 (#366) the default was `Basic`, which disables Basic proxy
  authentication when
  tunneling HTTPS through an authenticating proxy (JDK default since 8u111), so requests failed with `407 Proxy Authentication Required`. Up to 2.7.3 the framework always set it to
  an empty string.
    - Default is now empty (Basic enabled), same as 2.6.x / 2.7.3
    - Set it to `Basic` to restore the JDK behavior (disable Basic)
    - Updated the config description to state the default and valid values

### REF283-3: Post-quantum hardening - Security patch, requires JDK 25.0.5+ (Tested on Eclipse Temurin 25.0.5+)

- 📐 REF283-3 to REF283-6 are decided together in [ADR-0003](adr/0003-post-quantum-hardening.md) ([中文](adr/0003-post-quantum-hardening_zh-CN.md)).

### REF283-4: Post-quantum hardening - Add a handshake-complete listener that logs when a peer negotiates TLS 1.2 or lower.

### REF283-5: Post-quantum hardening (follow-up of REF283-3)

- 🔧 **Legacy crypto warning + `algorithm.RejectLegacy`** (BackOffice, default `false`): startup logs a SECURITY WARNING for MD5/SHA-1 digest, DES/3DES/Blowfish/RC4/RC2, ECB/CBC
  modes, RSA PKCS1Padding
  or SHA-1 OAEP, PBKDF2WithHmacSHA1; `true` makes it a config error. Defaults are unaffected.
- 🔧 **New config `tls.RequirePostQuantumGroup`** (BackOffice, default `false`): when `true`, startup fails if `X25519MLKEM768` is not effective for a JDK-TLS component (HTTP/gRPC
  server with
  `ssl.Provider=JDK`, HTTP/MQTT/LDAP clients), e.g. JDK < 25.0.5 or `ssl.Groups` without it. Not checked for the OPENSSL provider.
- 🔒 `EncryptionUtil` hybrid decrypt compares the message digest with `MessageDigest.isEqual` (constant time).
- 🔧 **`jwt.asymmetric.ParsingKeyPwd` / `ParsingKeyAlias`** (AuthConfig, both optional): keystore password and alias for a `.p12`/`.pfx`/`.jks` `ParsingKeyFile`; the password falls
  back to
  `SigningKeyPwd` when blank, and a missing password now fails with a clear message.




- 🔒 **`PqcKemUtil.encrypt`**: the ML-KEM secret now goes through HKDF-SHA256 (salt = header) before it becomes the AES key (envelope VERSION 2); VERSION 1 envelopes are still
  decryptable.
- 🔒 **Encrypt-then-sign identity binding**: `encryptAndSign(recipientPub, senderPriv, senderPub, data)` / `decryptAndVerify(recipientPriv, recipientPub, senderVerifyKey, signed)`
  authenticate
  the SHA-256 fingerprints of both public keys as AES-GCM AAD, so signature stripping and re-signing, or redirecting an envelope to another recipient, fails.
  ⚠️ The old 3-argument `encryptAndSign` / `decryptAndVerify` were replaced; envelopes made with them cannot be verified by the new methods.




- 🔧 **Native ML-KEM / ML-DSA**: `PqcKemUtil` (KEM, key generation, sender signature) and `MlDsaJwsAlgorithm` now use the JDK 24+ provider when available and keep BouncyCastle as
  the fallback for older
  JDKs; envelopes and signatures stay interoperable between both. The ML-KEM / ML-DSA parameter set is read from the key OID.
- 🔧 **Two-level key check**: weak keys (RSA < 3072, EC < 384) log a WARN; every other classical keystore key (RSA/EC/EdDSA) logs an INFO that it is quantum-vulnerable regardless of
  size.




- 🔧 **Default `algorithm.Asymmetric` changed from `RSA` to `ML-KEM-1024`** (fallback when a key's algorithm cannot be detected). ⚠️ To keep RSA key pairs for encryption set
  `algorithm.Asymmetric=RSA`;
  `transformation.Asymmetric` (RSA-OAEP) applies to RSA only.
- ✨ **Key algorithm auto-detection**: `EncryptionUtil.loadPublicKey/loadPrivateKey` without an explicit algorithm now detect RSA/EC/Ed25519/ML-KEM/ML-DSA from the key's own OID (`detectKeyAlgorithm`);
  `algorithm.Asymmetric` is only the fallback, so ML-DSA JWT keys no longer need it. New `loadPublicKey(PKCS12|JKS, file, password, alias)` reads the certificate public key from a
  real keystore.




- 🐛 **ML-KEM / ML-DSA keys loaded from files**: on JDK 24+ the JDK provider returns keys named just `ML-KEM`/`ML-DSA`, which caused `InvalidKeyException` (e.g.
  `algorithm.Asymmetric=ML-KEM-1024`). `PqcKemUtil` and `MlDsaJwsAlgorithm` now re-import such keys into BouncyCastle and detect the parameter set from the key.
- ✨ **TLSv1.2 removed from defaults**: `ssl.Protocols` (NIO server, gRPC client) now defaults to `TLSv1.3` only, so TLSv1.2 downgrade cannot bypass the ML-KEM hybrid key exchange.
  ⚠️ Peers that only support TLSv1.2 can no longer connect; to restore legacy compatibility explicitly set `ssl.Protocols=TLSv1.2, TLSv1.3`.
- ✨ **Key strength check**: a warning is logged for keystore entries with RSA < 3072 bits or EC < 384 bits (quantum-vulnerable); plan migration to ML-DSA (FIPS 204) when the TLS
  stack supports it.
- 🔧 `EncryptionUtil.generateKeyPair`: fixed typo `EDSA`, now supports `Ed25519`, `Ed448`, `EdDSA`; `DSA` is rejected; unsupported EC sizes throw instead of silently falling back to
  P-256; `generateKeyPairEC()` defaults to P-384.
- 🔧 `SslUtil` uses `KeyManagerFactory.getDefaultAlgorithm()` instead of the legacy `SunX509`; trust managers now use `PKIX` (verified by `TlsLoopbackTest`).
- ✨ **JWT ML-DSA**: `MlDsaJwsAlgorithm` (ML-DSA-44/65/87), `JwtUtil.buildParser(Key)`; `createJWT` auto-selects ML-DSA for ML-DSA keys; `AuthConfig` builds its parser with it.
- ✨ `PqcKemUtil`: defaults to ML-KEM-1024, hybrid ML-KEM + X25519 (`encryptHybrid`/`decryptHybrid`), sender authentication (`encryptAndSign`/`decryptAndVerify`).
- 🔧 Shared `BcProvider`; `EncryptionUtil` falls back to BouncyCastle `KeyFactory` for ML-DSA/ML-KEM keys on JDK < 24; one-time warning when RSA is used for asymmetric encryption.
- 🔧 Default `ssl.Provider` changed from `OPENSSL` to `JDK` (NIO server, gRPC server/client); `OPENSSL` stays optional (needs netty-tcnative). `ssl.Groups` is now also applied by
  the NIO server with the JDK provider (gRPC still needs `OPENSSL`).
- 🔧 TLS uniformity: LDAP now has `ldap.ssl.Groups` (applied to all LDAP socket factories); requesting `ssl.Provider=OPENSSL` without netty-tcnative now fails fast instead of an
  obscure error; the HTTP server logs provider/protocol/cipher per handshake.
- 🐛 gRPC server/client failed with `ssl.Provider=JDK` ("JDK provider does not support NPN_AND_ALPN"): the ALPN config is now chosen to match the configured provider. Added
  `GrpcTlsProviderMatrixTest` (server x client provider matrix) and `GrpcTlsBench` (benchmark, `src/test`).
- 🐛 `HttpClientConfig` `ssl.Groups` was silently ignored: `java.net.http.HttpClient` drops `SSLParameters.namedGroups`. Groups are now applied by an SSLContext/SSLEngine wrapper
  (`SslUtil.withNamedGroups`). Added `HttpClientNioServerMatrixTest` (HttpClient x NioServer JDK/OPENSSL).
- 🐛 `HttpClientConfig` with only a truststore (no client keystore) ignored both the truststore and `ssl.Groups`, because `SslUtil.buildSSLContext` returns null without key
  managers. An SSLContext is now built from the truststore alone.
- ✨ gRPC server: new `ssl.Protocols`, `ssl.Groups`, `ssl.Provider` settings (same semantics as the NIO server), and it now binds to the configured address when TLS is on.
- ✨ **gRPC `ssl.Groups` now also applies with `ssl.Provider=JDK`** (default): the groups are set on every SSLEngine through a `DelegatingSslContext` (`SslUtil.buildGrpcContext`),
  previously they were
  silently ignored unless `OPENSSL`. Covered by `GrpcTlsProviderMatrixTest.testJdkHybridGroupOnly`.
- ✨ **Startup log of the effective key exchange groups** (`SslUtil.logEffectiveGroups`) for HTTP server, HTTP/MQTT/LDAP/gRPC clients: it probes the running JDK, logs configured vs
  effective groups,
  and warns when `X25519MLKEM768` is not usable (JDK older than 25.0.5) or not enabled by `ssl.Groups`.

### REF283-6: Post-quantum hardening - lists configured legacy/weak algorithms (not a quantum issue, but part of the same crypto hygiene).

### REF283-7: HttpClientConfig added shutdown hook to close the underlying HttpClient when the JVM exits, preventing resource leaks and ensuring proper cleanup of resources.

### REF283-8: HttpClientConfig： Identified the following bug: the `ssl.Groups` configuration in `HttpClientConfig` was not taking effect.

### REF283-9: JWT: added Nimbus JOSE + JWT support (HMAC/RSA/EC, ML-DSA added later) via `jwt.impl=nimbus` and `com.nimbusds:nimbus-jose-jwt` on the classpath. The default is still `jjwt`.

### REF283-10: `SecureRandom.getInstanceStrong()` removed (it may block at startup on low-entropy hosts such as containers/VMs)

- `SslUtil.buildSSLContext` and `HttpClientConfig` now call `SSLContext.init(..., null)` (JDK default CSPRNG); `EncryptionUtil.generateSymmetricKey` uses the shared `new SecureRandom()`.
  The strength is the same, no configuration change is needed.

### REF283-11: `SecurityUtil.CIPHER_SUITES` is now really applied (it was defined but never used) - TLS 1.3 + TLS 1.2 forward-secret AEAD suites only

- ✨ New config `ssl.CipherSuites` (CSV, empty = the secure default) for `HttpClientConfig`, `GrpcServerConfig`, `MqttClientConfig` and LDAP (`ldap.ssl.CipherSuites` in `AuthConfig`); `NioConfig`
  already had it, `GrpcClientConfig` keeps `ssl.ciphers`.
  The default list also gained the TLS 1.2 `ECDHE_*_CHACHA20_POLY1305` suites.
- Netty/gRPC use `SupportedCipherSuiteFilter`; JDK-based clients (HTTP, MQTT, LDAP) keep only the suites supported by the JDK and log the ignored ones, so an unknown name never fails a handshake.
- LDAP: `LdapSslConnectionFactory1..6` got `init(kmf, tmf, protocol, cipherSuites, groups)`; `AuthConfig` calls it first and falls back to the older `init` signatures for custom factories (those get
  the secure default only if they delegate to `SslConnectionFactory(sf, cipherSuites, groups)`).
- Behavior change when not configured: see the BREAKING section.

### REF283-12

`JwksKeyProvider` no longer does network I/O inside a `synchronized` block.

- Keys are an immutable snapshot read without a lock; only one thread refreshes (`ReentrantLock`), the others keep using the cached keys.
- Callers wait (bounded by 2 × (connect + read) timeout) only when there are no usable keys yet.
- Behavior change: right after a key rotation, a thread that loses the refresh race may see the new `kid` as unknown once.
- `HttpJwksFetcher` now also bounds the response body read by `readTimeout`.

### REF283-13

`HttpClientConfig` `hostnameVerification=false` sets the JVM-wide `jdk.internal.httpclient.disableHostnameVerification` (affects every `java.net.http.HttpClient`, including the JWKS/OIDC fetcher). It
is now logged as a `WARN`.

- `hostnameVerification=true` no longer overwrites an operator-supplied `-Djdk.internal.httpclient.disableHostnameVerification=true` (a warning is logged instead). (The property name was first written
  as `jdk.internal.http.*`, see REF283-16.7.)

### REF283-14

Authorization per JWT issuer channel (`jwt.issuers.file`), see ADR-0002.

- New optional fields per channel: `audience`, `groupsClaim` (default is `jwt.groupsClaim`, `groups`), `allowedGroups`, `groupMapping`. When `audience` is set, a token whose `aud` does not contain it
  is rejected.
- New `AuthConfig` setting `jwt.groupsClaim` (section 2. JWT, default `groups`, never blank or `aud`): the groups claim of this service's own tokens and the default `groupsClaim` of every channel
  (`AuthConfig.getJwtGroupsClaim()`; `JwtIssuerConfig.DEFAULT_GROUPS_CLAIM` is only its default value).
- BREAKING: the `aud` of a token of another issuer is no longer used as groups. Groups come from `groupsClaim` and only the `allowedGroups` / `groupMapping` ones are granted, so configure them or the
  caller has no group.
- BREAKING: the groups granted by `allowedGroups` get the channel `groupPrefix` (default `<name>.`, `""` for none): `Reader` of channel `partnerA` is `partnerA.Reader` in `roles.<role>.groups`, so it
  cannot
  collide with a local group or with another channel. `groupMapping` targets are used as they are, own tokens are not prefixed. With the default prefix the channel `name` must not contain `.`, and a
  non-empty `groupPrefix` must be unique among the channels, otherwise the loader fails.
- Own tokens: `toJwt` writes the groups to the `groups` claim only (never to `aud`), `fromJwt` reads it. The temporary read-only switch `jwt.copyAudToGroupsClaim` (in `AuthConfig`,
  `isJwtCopyAudToGroupsClaim()`,
  default `false`) makes `fromJwt` also read the groups from `aud`, turn it on only until the old tokens have expired.
- BREAKING: `jwt.groupsClaim` and `jwt.copyAudToGroupsClaim` moved from `BackOffice` (section 5.7, removed) to `AuthConfig`; `BootAuthenticator.COPY_AUD_TO_GROUPS_CLAIM` is removed and
  `JwtIssuerConfigLoader.load/parse` and `MultiIssuerJwtAgent.create(JwtAgent, String, File)` take the default groups claim.

### REF283-15

Values taken from a token (`iss`, `kid`, `alg`, `jti`, and the message of the JWT parser) are no longer put into exception messages and logs as they are: control characters (CR/LF...) are replaced by
`?` and the value is cut to 100 characters (300 for a parser message), see `JwtAuthException.safe`. This prevents log forging and log bloating by unverified tokens.

### REF283-16

Security audit fixes (findings #1 to #12).

- REF283-16.1 BREAKING: `roles.<role>.users` (matched by `sub`/uid) now applies only to tokens issued by this service. Callers of an external channel get roles only through `allowedGroups` /
  `groupMapping` (`User.usersRoleMappingEnabled`, see ADR-0002).
- REF283-16.2 BREAKING: `audience` is mandatory for every channel of `jwt.issuers.file`, the loader fails with a clear error if it is missing or blank. Explicit opt-out: `"audienceRequired": false` on
  the channel (logs a `WARN`).
- REF283-16.3 `HttpClientConfig`: proxy credentials are supplied by a `java.net.Authenticator` that answers proxy challenges only, `Proxy-Authorization` is never added to the default request headers
  (it leaked to the origin through the CONNECT tunnel). BREAKING: `authStrategy=HEADER` now logs a `WARN` and behaves as `AUTHENTICATOR`. `jdk.http.auth.tunneling.disabledSchemes` is set only when the
  operator has not set it. It must be set before the first use of `HttpClient.Builder` (e.g. `sslParameters()`): the JDK reads it only once, in the static init of its `HttpClient` `Utils` class, and a
  later value is ignored, so the proxy answers HTTPS (CONNECT) with `407` and the `Authenticator` is never called (REF283-16.6 exposed this by always calling `sslParameters()`).
- REF283-16.4 `LdapAgent`: a blank username or an empty password is rejected centrally (no anonymous/unauthenticated bind); `AuthenticatorListener.onLoginRejected/onLoginUserNotFound` now receive
  `LdapAgent.MASKED_PASSWORD` instead of the plaintext password (signature unchanged); a `WARN` is logged when LDAP SSL is not configured (clear-text simple bind); `tenantGroupName` is escaped in all
  LDAP filters.
- REF283-16.5 `BootAuthenticator.oneTimeTokenAuthenticate` returns right after a failed authorization, no one-time token is generated or cached.
- REF283-16.6 BREAKING: `HttpClientConfig` without keystore/truststore now also builds the hardened `SSLContext`/`SSLParameters` (`TLSv1.3` only, `CIPHER_SUITES`, `ssl.Groups`) on the JDK default
  trust store, previously the JDK defaults were used.
- REF283-16.7 The JDK property is `jdk.internal.httpclient.disableHostnameVerification` (verified in the `java.net.http` sources, empty value means true);
  `jdk.internal.http.disableHostnameVerification` was ignored by the JDK. Warn-only semantics unchanged. The JDK reads it once at class load, so use `-D` for a reliable effect. Numbering: hostname
  verification is REF283-13, the JWKS lock is REF283-12 (already consistent in code).
- REF283-16.8 OIDC discovery: `jwks_uri` must be on the host of the issuer / `discoveryUrl`, or on the same registrable domain (dot-boundary suffix match), or on a host of the optional
  `jwks.jwksHostAllowList`; otherwise discovery fails.
- REF283-16.9 `BootHttpFileUploadHandler`: the client file name is sanitized (`SecurityUtil.sanitizeFileName`: no path, control or special characters, no leading dot) before `onFileUploaded`, the raw
  name is in `originalFileName`; chunks after an oversize reset are dropped instead of forwarded; `Thread.sleep` on the event loop replaced by a scheduled close.
- REF283-16.10 `AuthTokenCacheLocalImpl`: verify-and-destroy of a one-time token is atomic (`SimpleLocalCacheImpl.getAndDelete`), a token can be redeemed once. `BootCacheRedisImpl` now implements
  `oneTimeTokenPut` (`PSETEX`) and `oneTimeTokenVerifyAndDestroy` (atomic `GETDEL`).
- REF283-16.11 `NioHttpUtil.sendWebResource`: the docroot check compares `Path` elements (`Path.startsWith`) of canonical paths instead of strings.
- REF283-16.12 Minor: (a) `SecurityUtil.sanitizeFilePath` removes traversal until stable; (b) `SslUtil.InsecureTrustManager` has no usage in this repository but stays public (API compatibility), it
  now logs a `WARN` when exercised; (c) `roles.*` keys are validated, an invalid key/type is a config error instead of an `ArrayIndexOutOfBounds`/`IllegalArgumentException`; (d) non-numeric `exp`/
  `nbf` raise `JwtAuthException`; (e) null-safe `cause.toString()` in `NioServerHttpRequestHandler`; (f) removed the commented-out JDK SSL block in `NioChannelInitializer`; (g) Redis `blacklist` with
  a TTL <= 0 logs `ERROR` and blacklists for 1 day instead of silently doing nothing; (h) the 3-arg and 4-arg `SslConnectionFactory` constructors apply the hardened cipher suites (REF283-11) as the
  5-arg one does.

### REF283-17

The logging is initialized by `SummerSingularity.initLogger` (`LogManager.getLogger`), any Log4j call before it (a static `Logger` initializer or a log call while the configs are loading) breaks the
logging of the whole framework. Code added by REF283-9 to REF283-16 was doing that, in the worst case with a `NullPointerException` (`BootConfig.logger` is assigned only at the end of `load`).

- New `org.summerboot.jexpress.boot.config.DeferredLog`: queues the messages (max 1000 per instance) and does not touch Log4j until `DeferredLog.enableAll()`, which `SummerSingularity` calls right
  after the logger is initialized; later messages are logged directly. Use it instead of a static `Logger` in classes that are used while the configs are loading.
- New `BootConfig.warnAfterLoad(message, params...)`: log a warning from `loadCustomizedConfigs` (never use `logger` there). Applied to the `jwt.acceptedMaxTtl=0` warning (`AuthConfig`), the proxy
  warnings (`HttpClientConfig`) and the `TrustAll` warning (`GrpcClientConfig`).
- Switched to `DeferredLog`: `SslUtil`, `LdapAgent`, `MultiIssuerJwtAgent`, `JwtIssuerConfigLoader`, `JwksKeyProvider` and the REF283-5 quantum warning of `EncryptionUtil`.
- Known remaining: `RedisConfig` still creates its static `Logger` eagerly (not introduced by REF283-9 to REF283-16).
- If `SummerSingularity` is not used (library or unit test usage), the queued messages are not logged unless `DeferredLog.enableAll()` is called.

### REF283-18

Security review v3 fixes.

- REF283-18.1 `LdapAgent.createUser`, `replaceO` and `replaceOU` build a DN, the values are now escaped with `escapeDN` instead of the search-filter `escapeQuery`.
  Follow-up (security review v4): `SecurityUtil.escapeDN` no longer adds a backslash for a leading `#` or a trailing space (the final `trim()` left it dangling, so it escaped the next comma and merged
  the RDNs)
  and removes NUL too, its result never contains a backslash. `createUser` sanitizes the `uid` once (`escapeDN` + `escapeQuery`) and uses it for the existence check, the DN and the `uid` attribute
  (the check used to
  look for another name than the one that was created), rejects an empty `uid`, and no longer ignores `NameAlreadyBoundException` (it returned the DN of an entry that exists and was not created with
  the given
  password). `replaceO` / `replaceOU` take the new value literally (a `$` threw `IllegalArgumentException`). New `SecurityUtil.escapeLDAPFilterValue` (RFC 4515, nothing is removed) is used by
  `getUserRoleGroups`, so the groups of a DN with an escaped comma (`CN=Smith\, John,...`) are found again instead of being dropped.
- REF283-18.2 `NioServerHttpRequestHandler`: the request and response headers listed in the new `BackOffice` setting `logging.http.sensitiveHeaders` (section 5.7, default `Authorization`,
  `Proxy-Authorization`, `Cookie`, `Set-Cookie`, `X-API-KEY`, `X-AuthToken`; `BootConstants.SENSITIVE_HEADERS`) are masked in the access log even when
  `verboseReqHeader` / `verboseRespHeader` is on (also in the FATAL error logs); the original headers are not changed. Debug mode still logs everything.
  Follow-up (security review v4): `X-AuthToken` (the JWT of the login response) is in the default list; the response headers of the `HttpRpcClient` calls (`rpc.3resp` memo) are masked with the same
  list (the request and response bodies of the RPC memos are logged as before); an empty value, which was loaded as null and caused a `NullPointerException` while logging, now means that no header is
  masked
  and logs a warning at startup.
- REF283-18.3 `BootHttpFileUploadHandler`: `reset()` also clears `params`, `caller` and `originalFileName`, and it runs at the start of every request, so nothing of the previous request on a
  keep-alive
  connection is passed to `onFileUploaded`.
- REF283-18.4 BREAKING: `UrlSanitizer.cleanPathTraversal` decoded the path up to 5 times and `NioServerHttpRequestHandler` then decoded it once more (`QueryStringDecoder.path()`) after the
  traversal check, so a path encoded 6 times (`%25252525252e`) passed the check and became `..` afterwards. Now the path is decoded exactly once, a path that still contains `%` afterwards (double
  encoding, invalid escape, a literal `%` must be sent as `%25` and is rejected too) is rejected with `400`, and the handler uses the checked `cleanPath` as it is, only the query string is
  decoded by `QueryStringDecoder` (an encoded `?` in the path can no longer move the query boundary). New `BackOffice` setting `url.allowEncodedPercentInPath` (section 5.7, default `false`,
  `BootConstants.ALLOW_ENCODED_PERCENT_IN_PATH`): `true` accepts a literal `%` sent as `%25` in the path (kept literal, never decoded again).
- REF283-18.5 `MultiIssuerJwtAgent.create(...)` only logged a warning for a channel without `audience`, so a config built in code could accept tokens issued for other services. Now it throws
  `IllegalArgumentException` unless the new `JwtIssuerConfig.audienceRequired` is `false` (default `true`, the 6-arg constructor too; the explicit opt-out still logs a warning).
  `JwtIssuerConfigLoader` passes
  its `audienceRequired` key into this field. The canonical constructor of the record `JwtIssuerConfig` gains `boolean audienceRequired` after `audience` (2.8.3 is not released, no migration needed).
- REF283-18.6 BREAKING: the tokens issued by this service had no `aud`, so services sharing a key accepted each other's tokens. New `AuthConfig` key `jwt.audience` (default: the value of `jwt.issuer`;
  startup fails
  if both are blank): `BootAuthenticator.toJwt` writes it as `aud`, and `MultiIssuerJwtAgent.parse` rejects an own token (no `iss`, or `iss` = `jwt.issuer`) whose `aud` does not contain it.
  `AuthConfig` now always
  wraps the agent with `MultiIssuerJwtAgent`, also without `jwt.issuers.file`. Tokens issued before the upgrade have no `aud` and are rejected, callers must log in again; an override of
  `Authenticator.toJwt`
  must keep the `aud`.
- REF283-18.7 BREAKING: a WebSocket one-time token was not bound to the `wsURI` it was authorized for (`oneTimeTokenAuthorize(wsURI, ...)`), so a caller allowed at `/ws/public` could redeem it at
  `/ws/admin`.
  The cache key is now `ws:token:` + SHA-256(`wsURI`, trailing `/` ignored) + `:` + token, `wsURI` is required (`400` if blank), and `Authenticator.oneTimeTokenVerifyAndDestroy` takes the
  registered `wsURI` as the first argument (`WebSocketAuthHandlerOtt` passes the matched endpoint). Custom `Authenticator` implementations must adopt the new signature; tokens issued before the
  upgrade expire by themselves.

### REF283-19

Security review v4 fixes (security review v4 finding numbers: 19.1 = #1, 19.2 = #4, 19.3 = #5, 19.4 = #6, 19.5 = #7).

- REF283-19.1 `NioConfig` never sent the `nio.server.DefaultResponseHttpHeaders.<name>` headers under their own name: the name was taken as the third dot-separated part of the key, which is always
  `DefaultResponseHttpHeaders` (the prefix has two dots), so CSP, HSTS, X-Frame-Options, X-Content-Type-Options and the CORS headers were never sent (the prefix changed from `server.` to
  `nio.server.`, the index did not).
  The name is now everything after the prefix (`NioConfig.parseDefaultResponseHeaders`), a blank name or value is skipped. Behavior change: the headers that are already in your cfg file are sent now,
  review them before the upgrade (e.g. a `Content-Security-Policy` or `Access-Control-Allow-Origin` copied from the template example takes effect).
- REF283-19.2 BREAKING: the SMTP session was built from the cfg file as it is, so a server without STARTTLS received the SMTP AUTH credentials and the alerts in clear text (STARTTLS was off, and when
  on it was
  optional and could be stripped), and the certificate of any host was accepted (`mail.smtp.ssl.checkserveridentity` is `false` in JavaMail). A missing or blank key now gets the secure value
  (`SmtpClientConfig.applySecureDefaults`): `mail.smtp.starttls.enable=true`, `mail.smtp.starttls.required=true` (not when `mail.smtp.ssl.enable=true`) and `mail.smtp.ssl.checkserveridentity=true`.
  A server without STARTTLS (a plain relay) fails to send until TLS is enabled on it or `mail.smtp.starttls.enable=false` is set explicitly. A security warning is logged at startup for an explicit
  `starttls.enable=false`, `starttls.required=false`, `ssl.checkserveridentity=false` and for `ssl.trust=*`. New documented keys: `mail.smtp.starttls.required`, `mail.smtp.ssl.enable`,
  `mail.smtp.ssl.checkserveridentity`.
- REF283-19.3 BREAKING: `SecurityUtil.whitelistbalcklistilter` (the caller address, request `Method+Path` and JWT claim filters of NioServer, gRPC and `jwt.filter.*`) found a whitelist regex anywhere
  in the target, so the
  entry `10.0.0.5` also accepted `110.0.0.5` and `10.0.0.57`, `/service1/action1/` accepted `GET/admin/service1/action1/x` and `acme` accepted `evilacme`. A whitelist entry now has to equal the target
  or match
  all of it (new `SecurityUtil.matchesEntirely`), a prefix needs an explicit `.*` (`192\\.168\\.1\\..*`, `GET/service1/.*`). Review your whitelist entries before the upgrade, an entry that does not
  match any more
  blocks the request (fail closed). The blacklist still finds an entry anywhere in the target (a partial match can only block more). A target that matched a whitelist regex also skipped the blacklist,
  now the
  blacklist is always applied. The default of `nio.server.filter.CallerAddress.option` and `gRpc.server.CallerAddressFilter.option` is `HostAddress` (the plain IP, `10.0.0.5`) instead of `String`
  (`/10.0.0.5:54321`);
  an existing cfg file keeps the `String` it contains, then the whitelist entries must match `/ip:port` as a whole.
- REF283-19.4 `UrlSanitizer`: a path that decodes to a control character (`%0d%0a`, NUL, ESC, DEL, NEL, U+2028, U+2029, ...) is rejected with `400`. The decoded path is written to the access log
  (`URLSanitized` and
  `URLQueryPath` memos), so `GET /a%0d%0a2026-...%20INFO%20...` could forge a log line (CWE-117). `%enc{%m}{CRLF}` was not added to the Log4j2 template: the access log is multi-line by design.
- REF283-19.5 `GrpcServerInterceptor`: the status descriptions sent to the client no longer contain internal data. The blocked caller IP says `Blocked caller IP` (it contained the matching blacklist
  regex), the
  unexpected authentication failure says `Authentication failed` (it contained the exception message), and the paused and health-check-failed statuses use the fixed text of the HTTP response (they
  contained the
  `User` JSON of the admin who paused the service, and the names of the failed health checks). The details are logged: warn for the blocked IP and the authentication failure, debug for the other two.
- REF283-19.6 (finding #3 of the review): the first start generates the cfg files with `nio.server.ssl.KeyStore=keystore.p12`, `jwt.asymmetric.SigningKeyFile=jwt_private.key` and so on, and copied the
  sample
  key stores, trust stores and JWT keys of the template folder (password `changeit`) next to them. Those private keys were published with jExpress, so a service that kept using them could be
  impersonated (TLS) or have its JWTs
  forged by anyone. The key files are no longer part of the template folder. New class `TemplateKeys` generates them with a new key pair when `ApplicationUtil.createIfNotExist` needs one, so every
  deployment has its own private key.
  Aliases and the password `changeit` are unchanged, the generated cfg files work as before:
  `keystore.p12` (server1/2/3 x 2048/4096, `server{n}_{bits}.jexpress.org`, self-signed RSA, every certificate has the SAN DNS `localhost` and IP `127.0.0.1`),
  `truststore.p12` / `truststore_empty.p12` (the certificates of the `keystore.p12` in the same folder, all / server1 only, whatever the file name is, e.g. `truststore_httpclient.p12`),
  `jwt_private.key` / `jwt_public.key` (RSA 4096, created as a pair, one is derived from the other if only one is missing),
  and the four `*_ml-kem-1024` files (ML-KEM-1024 key issued by a new ML-DSA-87 CA, consistent with each other). An existing file is never replaced; the files are restricted to the owner where the
  file system supports it.
  Also fixed: `GrpcServerConfig` copied the trust store template to `keystore.p12`, it creates the key store now.
  The `SampleKeys` check and the `security.allowSampleKeys` switch of the first version of this item are removed, they are not needed any more. A deployment that still has the old sample files in its
  config folder
  is not detected, replace them by deleting `keystore*.p12`, `truststore*.p12`, `jwt_*.key` and restarting (the cfg files then need the new keys, so also re-import the public keys of your peers if
  any).

### REF283-V5

Security review v5 fixes (`SECURITY-REVIEW.md`). The tag is the number of the finding of the review: `REF283-D7` is finding D7, `REF283-V5-01` is finding V5-01, `REF283-V5-D1` is finding D1. Still
open in the review (not fixed here):
M1, M2, Redis, gRPC, D3, v4#2, D4, D5 and the informational items.

- REF283-D7 BREAKING: `UrlSanitizer` HTML-encoded the query string while it was still percent-encoded. That blocked nothing (`%3Cscript%3E` passed and was decoded afterwards by `QueryStringDecoder`)
  and changed valid values (a raw `'` became `&#39;`, whose `&` split the parameter). The query string is now passed on unchanged: a value read from it is plain data, encode it where you write it into
  HTML (e.g. `org.owasp.encoder.Encode.forHtml`). A malformed escape (`%zz`) is still rejected with `400` by the `QueryStringDecoder` of `NioServerHttpRequestHandler`. The path rules (decoded once,
  REF283-18.4, control characters, REF283-19.4) and `UrlSanitizer.cleanUrlAggressive` are not changed.
- REF283-V5-01 `NioHttpUtil.sendWebResource` cached the `File` of every requested path for `default.web.resource.ttl.sec` (also a path that does not exist), and `SimpleLocalCacheImpl.get` scanned the
  whole map on every call,
  so anonymous requests with many different paths used up the memory and the CPU. Now only an existing file is cached, and the cache is limited by the new `BackOffice` key
  `default.web.resource.cache.maxEntries`
  (default `10000`, `0` = unlimited): when it is full a new file is served without being cached, nothing is evicted. `SimpleLocalCacheImpl` removes the expired entries by a full scan at most once per
  second,
  the entry that is read is checked on its own, so `get` and `getWithEvicted` return what they returned before. New constructor `SimpleLocalCacheImpl(int maxEntries)`; the default constructor is
  unlimited as before (the logout blacklist and the one-time tokens must not be dropped).
- REF283-V5-02 BREAKING for callers without a numeric id: `User.equals/hashCode/compareTo` compared only `tenantId` and `id`, so all the callers of the external issuers (tenantId 0, id 0) and all the
  users of the LDAP login (`new User(0L, uid)`) were equal, and the same `sub` of two issuers was one caller (an application that keys data by the caller mixed them up). A caller with id 0 is now
  identified by issuer + uid as well.
  New `Caller.getIssuer()` (default method, `null`) and `User.issuer`: `BootAuthenticator.fromJwt` sets it to the `iss` of a token of another issuer, own tokens and the LDAP login have none.
  It is part of the JSON of the one-time token (a node of an older version cannot read it, a one-time token lives 10 seconds). A caller with a numeric id is compared as before.
- REF283-V5-03 `BootAuthenticator.signJWT(username, pwd, ...)` (the login of `BootController`) had no limit, so a password could be guessed online without end, and the directory answered an unknown
  user name faster than a wrong password.
  New `LoginThrottle`: the failed logins are counted per user name + address and per address (the TCP peer) within a window. A counter that reaches its limit locks its key, the lock doubles for every
  following lock
  up to a maximum, and a locked login is answered with `429 Too Many Requests` and `Retry-After` without asking the directory (also for the right password, and the same for an unknown user name).
  A successful login clears the counter of the user name + address. A failed login is answered after at least `login.failure.minDuration.milliseconds`, so its duration does not tell a wrong password
  from an unknown user name.
  New `AuthConfig` keys (section 1.4): `login.throttle.maxFailures.perUser` (`5`), `login.throttle.maxFailures.perAddress` (`100`), `login.throttle.window.seconds` (`300`),
  `login.throttle.lock.seconds` (`60`),
  `login.throttle.lock.max.seconds` (`900`), `login.failure.minDuration.milliseconds` (`300`); `0` turns a limit off (a warning is logged at startup when both limits are `0`). The counters are in the
  memory of the node,
  override `BootAuthenticator.loginThrottle()` to share them. Behind a reverse proxy the address is the one of the proxy (`X-Forwarded-For` is never trusted): raise the per-address limit or set it to
  `0` there.
  `BootController.login` keeps the `429` (it set `401` for every login without a token). The group lookup of `LdapAgent.authenticateUser` stays before the bind on purpose (the connection is bound as
  the user after it).
- REF283-V5-04 `LdapAgent.generateSSHA` (used by `createUser` and `changePassword`) wrote a single round of the digest with a 4 byte salt, and labelled every algorithm `{SSHA}`, so a directory server
  read a SHA-256 or SHA3-256 value as SHA-1
  and could not verify it. Now the value is labelled with its real scheme and the default is `PBKDF2-SHA256`: `{PBKDF2-SHA256}iterationssalthash` (600000 iterations, 16 byte salt; the format of the
  OpenLDAP `pw-pbkdf2` module,
  `PBKDF2-SHA512` has 210000), the salted SHA-2 schemes are `SSHA512`, `SSHA384` and `SSHA256` (also `SHA-512`, `SHA-384`, `SHA-256`), all with a 16 byte salt. The directory server has to support the
  scheme you choose (389-DS and OpenDJ support the SSHA2 ones, OpenLDAP needs `pw-pbkdf2` or `pw-sha2`). `SSHA` (SHA-1), `SMD5` (MD5) and any other JDK digest (`SHA3-256` was the default, it is
  written as `{SSHA}` as before) still work and log a warning.
  The default is `PBKDF2-SHA256` now (a cfg file that has `ldap.PasswordAlgorithm=SHA3-256` keeps it, and gets a warning at startup), and the algorithm is a setting of the `LdapAgent` instance (new
  constructor
  `LdapAgent(cfg, baseDN, isAD, tenantGroupName, passwordAlgorithm)`, `getPasswordAlgorithm()`) instead of the static `LdapAgent.PASSWORD_ALGORITHM`, which was shared by all the instances and ignored
  `ldap.PasswordAlgorithm`.
  The constructor without it, a blank value and a blank `algorithm` of `createUser/changePassword` use `AuthConfig.DEFAULT_LDAP_PASSWORD_ALGORITHM`, the new `boot.conf` key `algorithm.PasswordDigest`
  (section 5.2, default `PBKDF2-SHA256`,
  read once at startup); `LdapAgent.build()` passes `ldap.PasswordAlgorithm`, which is blank by default now (= the `boot.conf` value). New
  `LdapAgent.generatePasswordHash(password, algorithm, pbkdf2Iterations)`; an empty password is rejected;
  `hashMD5Password` (unsalted) is deprecated. The hashes that are already in the directory are not changed.
- REF283-V5-07 `nio.server.WebSocket.Compress.maxAllocation=0` means unlimited in Netty, so a compressed frame (up to `nio.server.WebSocket.maxFrameSize`, 5MB) could be inflated to gigabytes by a
  client that has a one-time token.
  `0` (the default, and the value of the existing cfg files) now means the same size as `nio.server.WebSocket.maxFrameSize`, `NioConfig.getMaxCompressAllocation()` never returns an unlimited value,
  and a frame that
  inflates beyond it closes the connection. Set a larger value if your frames inflate more than that.
- REF283-V5-08 (a) no connection was closed when it was idle or stalled (`nio.server.ReaderIdleSeconds` and `WriterIdleSeconds` are `0`). New `nio.server.HttpIdleTimeoutSeconds` (default `60`, `0` =
  never): `HttpIdleStateHandler` closes an HTTP connection that
  has had no read, no write and no request in progress for that time, so an idle keep-alive connection, a client that sends nothing and a client that stops reading the response are closed, while a
  request that is being processed (it can take longer) and a response that is being sent keep the connection open. WebSocket connections are not affected. `ReaderIdleSeconds` and `WriterIdleSeconds`
  are unchanged (default `0`): they are the heartbeat of non-HTTP socket clients,
  the reader idle closes a connection that did not receive a byte even if its request is still being processed, and the writer idle writes the raw text `ping`, neither is right as an HTTP default. (b)
  `nio.server.BizExecutor.QueueSize` was `Integer.MAX_VALUE`, an overload piled up the requests and their bodies in memory; the default is `1000`, a request that does not fit in is answered with
  `429 Too Many Requests`.
  It is not used with `nio.server.BizExecutor.mode=VirtualThread` (default). A cfg file that was generated by an earlier version has `QueueSize=2147483647` and keeps it (a warning is logged for the
  other modes), set `1000` there.
- REF283-V5-09 `BootHttpFileUploadHandler` sent a response for every completed file part (several responses for one request, which a client on a keep-alive connection pairs with its next requests),
  and none when the request had no file (the client waited for its timeout); an `IOException` while reading the file or serializing the result was swallowed too. BREAKING for an application that
  uploads several files in one request: every multipart request gets exactly one response now.
  `onFileUploaded` is called once, for the only file, when the whole request is received (so `params` also has the attributes that come after the file part). A request with more than one file part is
  answered with `400` without calling it,
  a request without a file with `400` (`NIO_FILE_UPLOAD_BAD_REQUEST`), and an `IOException` with `500`; send several files in separate requests. `MultipartUtil.isMultipart` compared the media type
  case-sensitively, so `Multipart/Form-Data` was
  not taken as an upload (it passed to the next handler as a normal request, and `BootHttpFileUploadRejector` did not reject it). It is case-insensitive now, and the new
  `MultipartUtil.normalizeMediaType` writes the media type in lower case
  before the `HttpPostRequestDecoder` of Netty (which compares it case-sensitively as well) reads the request.
- REF283-V5-D1 BREAKING: `JaxRsRequestProcessor` read the method-level `@PermitAll`, `@DenyAll` and `@RolesAllowed` but, at the class level, only `@RolesAllowed`, so a `@DenyAll` or `@PermitAll` on a
  controller class was ignored and every method without its own
  annotation was public (no token needed). Now `@RolesAllowed`, `@PermitAll`, `@DenyAll` and the new `org.summerboot.jexpress.annotation.rest.Anonymous` (public on purpose) all work on the method and
  on the class: the annotation of the method wins over the annotation
  of the class, and only one of the four is allowed on the same method or class (the class level was not checked before), otherwise the application does not start. A class-level `@PermitAll` means the
  same as on a method (a logged-in caller who has any declared role),
  a class-level `@DenyAll` answers 401 without a valid token and 403 with one. The class-level annotation is looked up on the controller class and then on its superclasses (the nearest wins): these
  annotations are not `@Inherited`, so the annotation of a base controller,
  and of a controller that Guice enhanced with an interceptor, was ignored too. New boot.conf key `security.defaultDeny` (section 5.8, default `false`, read at startup): `true` denies a method that
  has none of the four, like `@DenyAll`. The login, logout and one-time token
  methods of `BootController` are marked `@Anonymous`, so they stay reachable with `security.defaultDeny=true` (an application that overrides them has to mark the override); `loadtest/{delayMilsec}`
  (M1) is not changed here. At startup the methods without any of the four
  are listed in a warning (they are public, or denied with `security.defaultDeny=true`) and counted in the startup memo. Upgrade: a controller class that has `@PermitAll` now needs a token and one
  that has `@DenyAll` is locked (both were public), the class-level `@RolesAllowed`
  of a base controller now also applies to its subclasses, a method without any annotation is public as before. `JaxRsRequestProcessor` has a constructor with the `defaultDeny` flag (the old one reads
  `security.defaultDeny`) and `getAccess()`.

### 🐛 REF283-20: `NoClassDefFoundError: net/bytebuddy/NamingStrategySuffixingBaseNameResolver` at startup (JPA) when another library brings an older ByteBuddy

- Symptom (also on JDK 25.0.5): the application stops in `JpaHibernateConfig.buildEntityManagerFactory()` with `java.lang.NoClassDefFoundError: net/bytebuddy/NamingStrategySuffixingBaseNameResolver`
  (stack: `ServiceLoader` -> `BytecodeProviderInitiator.initiateService`), right after the `rootPackageNameList` debug line of the entity scan.
- Cause: not the JDK. The ByteBuddy bytecode provider of Hibernate 7 needs ByteBuddy >= 1.12.8 (`hibernate-core 7.4.18.Final` is built with 1.18.14), but jExpress did not manage ByteBuddy, so Maven
  picked the nearest one: `byte-buddy 1.10.14` of a **test-scoped** library (`powermock-core 2.0.9`, 3 levels deep, Hibernate's is 4+ levels deep). Because Hibernate needs ByteBuddy at runtime,
  Maven also widened the scope of that winner from `test` to `runtime`, so the old jar was copied to `run/lib` and used at runtime. Any other library with an older ByteBuddy (Mockito 3.x/4.x, the
  Spring Boot 2.x BOM, ...) does the same.
- Fix (see [CONTRIBUTING.md](../CONTRIBUTING.md) section 2): `jexpress-dependencies` locks `net.bytebuddy:byte-buddy` and `byte-buddy-agent` to the new property `byte-buddy.version` (`1.18.17`, the
  ByteBuddy of `mockito-core 5.25.0`, patch level above Hibernate's), which applies to every application that inherits `jexpress-starter-parent` or imports the BOM, whatever the dependency depth.
  `jexpress-starter` and the legacy `jexpress` also declare `byte-buddy` (`runtime`) as a direct dependency, so an application that uses neither the parent nor the BOM gets it too (nearest wins).
- Upgrade: rebuild the application with `mvn clean package` (a stale `run/lib/byte-buddy-*.jar` is not removed by `package` alone) and check `mvn dependency:tree -Dverbose -Dincludes=net.bytebuddy`:
  only `byte-buddy:1.18.x:runtime` may be used. An application that sets its own ByteBuddy version (its own `<dependencyManagement>` ahead of the BOM, or a direct dependency) must keep it >= 1.17.7
  (JDK 25) and >= `byte-buddy.version`.

### 🐛 REF283-21: SMTP: a mail server that does not answer blocks the sender, and the failure log does not say which server it is about

- Symptom: `FATAL BootPostOfficeImpl Failed to send email: java.net.ConnectException: Connection timed out: getsockopt`. `Connection timed out` means the server did not answer the connection at all,
  so it is
  the network: a wrong `mail.smtp.host` / `mail.smtp.port`, a firewall that drops the outbound port, or a relay that does not allow the application server (`Connection refused` would mean that nothing
  listens on the port). Only the root cause was logged, so the host and port that JavaMail puts in the exception around it (`Couldn't connect to host, port: <host>, <port>; timeout -1`) were lost,
  and a TLS or authentication failure never had them.
- Cause: no SMTP timeout was set, and JavaMail waits for ever without one (the connection: until the OS gives up). A server that accepts the connection and then does not answer blocked the caller of
  `sendAlertSync`, `sendEmailSync` and `ping`, or a `BackOffice` thread for `sendAlertAsync` and `sendEmailAsync`.
- Fix: `BootPostOfficeImpl` logs `Failed to send email via <host>:<port>: <root cause>` (new overridable `sendFailureMessage`, `SmtpClientConfig.getSmtpServer()`: the port as JavaMail resolves it, 25
  or
  465 with `mail.smtp.ssl.enable=true`). New documented keys `mail.smtp.connectiontimeout` (default `10000` ms), `mail.smtp.timeout` (`60000`, the wait for the answer of the server) and
  `mail.smtp.writetimeout` (`60000`, JavaMail needs one extra thread per connection for it): a missing or blank key gets the default (`SmtpClientConfig.applyTimeoutDefaults`), an explicit value is
  kept,
  `0` is no limit as before. A value that is not a number fails the startup (JavaMail ignored it and waited for ever).
- Upgrade: a connection that is not answered within 10 s now fails with `SocketTimeoutException: Connect timed out`, and a mail server that needs more than 60 s to answer a command is cut off: raise
  the keys in
  `cfg_smtp.properties`, or set `0`. To check the connection from the application server see [GUIDE_v1.md](GUIDE_v1.md) section 7.4.

### ✨ `EncryptionUtil`: encrypt and decrypt a file with a password

- New `EncryptionUtil.encrypt(password, plainDataFileName, encryptedFileName)` and `decrypt(password, encryptedFileName, plainDataFileName)` (`char[]` or `String` password).
  PBKDF2 (`algorithm.SecretKey`, `count.algorithm.SecretKey.iteration`, ...) derives an AES-256 key from the password and a random salt, AES-256-GCM encrypts the file as a stream.
  The file is `salt | iv | ciphertext + GCM tag`, the same package as `encrypt(char[], byte[])`, so the password is all that is needed to decrypt it.
  The output is written to a temp file next to the target and moved over it only after success (`decrypt`: after the GCM tag is verified), so a wrong password, a modified file or an I/O error
  leaves no partial output, an existing target stays intact, and encrypting a file onto itself is safe. An empty password is rejected.
  To check the original against the restored file, compare `EncryptionUtil.md5(File)` (`algorithm.MessageDigest`, `SHA3-256` by default).
  The JDK releases GCM plaintext only after it has read the whole ciphertext, so `decrypt` holds the file in memory.

### ♻️ ADR-0001: Architecture & Dependency Governance

- 💡 **Overview of Directory Structure**

 ```text
 jexpress-build/                   <-- Root build aggregator POM (packaging: pom)
 ├── jexpress-dependencies/        <-- Module 1: Bill of Materials (BOM) for dependency management (packaging: pom)
 ├── jexpress-starter-parent/      <-- Module 2: Parent POM for downstream applications (packaging: pom)
 ├── jexpress-core/                <-- Module 3: Pure core implementation with clean dependencies (packaging: jar)
 ├── jexpress-pdf/                 <-- Module 4: Optional PDF & FreeMarker support (iText, openhtmltopdf, PDFBox, Batik overrides)
 ├── jexpress-starter/             <-- Module 5: Standard OOTB starter (core + enforced security overrides, no PDF)
 └── jexpress/                     <-- Module 6: [Backward-Compatible Facade] jexpress-starter + jexpress-pdf
 ```

- 📦 **PDF & FreeMarker moved to the new optional module `jexpress-pdf`**
    - Moved from `jexpress-core`: `org.summerboot.jexpress.integration.pdf.*`, `org.summerboot.jexpress.integration.template.freemarker.FreeMarker`, and
      `org.summerboot.jexpress.util.format.PageCssUtil`. Package names are unchanged, so no `import` changes are needed.
    - Moved dependencies: `freemarker`, `jsoup`, `iText` (`provided`), `html2pdf` (`provided`), `openhtmltopdf`, `PDFBox`, `xmpbox`, and the Batik/xmlgraphics overrides.
    - `jexpress-core` and `jexpress-starter` no longer bring any PDF/FreeMarker dependencies, so no `<exclusions>` are needed. Applications that use them add:


       ```xml
       <dependency>
          <groupId>org.summerboot</groupId>
          <artifactId>jexpress-pdf</artifactId>
       </dependency>
       ```


    - The legacy `jexpress` artifact keeps them out of the box (depends on `jexpress-starter` + `jexpress-pdf`). To drop PDF, switch to `jexpress-starter`.

---

- 🔧 **Migration Guide**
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
  
  
          <!-- Optional: add PDF/FreeMarker support -->
          <dependency>
              <groupId>org.summerboot</groupId>
              <artifactId>jexpress-pdf</artifactId>
          </dependency>
       </dependencies>
       ```


    - **Option 2 (Custom Corporate Parent POM)**: If your business application must inherit from a unified internal parent project and cannot modify `<parent>`, import the
      `jexpress-dependencies` BOM:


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


    - **Option 3 (Seamless `<= 2.8.2` Backward Compatibility)**: Existing applications can upgrade to `2.8.3` without changing coordinates:


       ```xml
       <dependency>
          <groupId>org.summerboot</groupId>
          <artifactId>jexpress</artifactId>
          <version>2.8.3</version>
       </dependency>
       ```


    - **Option 4 (Shared Library / SDK Development)**: When developing a shared library or SDK (`library-a`) that compiles against jExpress APIs without leaking transitive
      dependencies to downstream
      applications, import the `jexpress-dependencies` BOM and declare `jexpress-core` with `<scope>provided</scope>` (downstream business applications consuming this library
      should supply the runtime
      via **Option 1** or **Option 2**):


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

---

## Version 2.8.2 (2026-11-28)

- ♻️ Dependency Management
- 🔒 Fixed vulnerabilities from dependencies:
    - [CVE-2022-34169](https://mvnrepository.com/vulnerabilities/CVE-2022-34169)


- REF282-1: Properly handle null inputs in HealthMonitor.inspect(null) and BootAuthenticator.getBearerToken(HttpHeaders)

## Version 2.8.1 (2026-11-24)

- 🔒 Fixed vulnerabilities from dependencies:
    - [CVE-2026-102554](https://mvnrepository.com/vulnerabilities/CVE-2026-102554)
- 🔧 Migration guide: configuration updated, to migrate: use `java -jar <yourapp>.jar -format [-domain <domainname>]`
- 💥 log4j2.xml updated
- 💥 GrpcServerConfig.overrideDefaultConfig now reads new config section **`4. gRpc.server ServerBuilder Settings`** to allow user override default value of Enforcement Policy,
  Server Keepalive,
  Connection Management and Size Protection.
- gRPC server detect ping: override GrpcServerInterceptor.isPing(methodName)
- gRPC server sanitize user input and logging: override `GrpcServerInterceptor.buildListener(...)`, and override `GrpcServerCallListener.sanitizeUserInput(originalInput)` and
  `buildClientServerCommunication(...)`
- Default line break (etc/boot.conf default.lineSeparator=LF): default to LF (Unix/Linux) (was system) for all generated files, including log files, config files, and generated PDF
  files. This change
  ensures consistent line endings across different operating systems and prevents potential issues when transferring files between Windows and Unix/Linux environments.
- 💥 HttpRpcClient: added index# in the log for each concurrent request to help identify and trace individual requests in high-concurrency scenarios.
    - RpcDelegate renamed to RpcClient
    - RpcDelegateHttpClientImpl renamed to HttpRpcClient
    - HttpRpcClient.getHttpClientConfig() renamed to getConfig() to provide access to the underlying HttpClientConfig for advanced configuration and customization.
    - HttpClientConfig: refactoring to support new configuration (**`HttpClient.request.limiter.max.concurrent`** and **`HttpClient.request.limiter.queuing.timeout.ms`**) items for
      limiting concurrent
      requests
      in
      high-concurrency scenarios.
    - HttpClientConfig: refactoring to support new configuration (**`networkaddress.cache.ttl`** and **`networkaddress.cache.negative.ttl`**) items for controlling DNS cache
      behavior, allowing
      fine-tuning of DNS resolution and caching strategies.
    - HttpClientConfig: refactoring to support new configuration (**`jdk.httpclient.keepalive.timeout`** and **`jdk.httpclient.keepalive.timeout.h2`**) items for controlling the
      lifetime of idle
      connections in the HTTP/1.1 and HTTP/2 connection pools, improving resource management and connection reuse.
    - RpcDelegate.rpcEx(): refactoring to support exception logging, exception details and exception cause in the context memo log, and to support exception cause in the
      ServiceError response.
    - RpcResult: refactoring to handle streaming response auto-close and auto-cleanup, preventing resource leaks and ensuring proper cleanup of resources after processing streaming
      responses.
    - At the moment an exception occurs, capture the full list of candidate IP addresses resolved for the current domain name.
    - support request type: String, InputStream, Stream, byte[], Path, Flow.Publisher and custom
    - HttpClientConfig: new config items for idle event - **`HttpClient.request.idleEventMonitor.threshold.second`** and **`HttpClient.request.idleEventMonitor.name`**
    - implements IdleEventMonitor.IdleEventListener
- etc/boot.conf: new config item **`jwt.verify-on-receipt`**: Determines whether the server verifies the JWT immediately upon receipt, even if it is not used in subsequent
  processing. Defaults to true
  to adhere to fail-fast and defense-in-depth principles, and should only be set to false when running a mock server. This item was hardcoded as true.
- IdleEventMonitor:
    - Refactored for nanosecond-precision control and idempotent startup
    - added report(..) feature
    - `AppLifecycleHandler` implements `IdleEventMonitor.IdleEventListener` on behalf of `NioServer` and `GrpcServer`; `NioServer` and `GrpcServer` automatically invoke
      `resetIdleTimer()` after
      receiving an HTTP or gRPC request.
    - `HttpRpcClient` implements `IdleEventMonitor.IdleEventListener` and automatically invokes `resetIdleTimer()` after sending a request.
    - `GrpcClient` implements `IdleEventMonitor.IdleEventListener`; and automatically invokes `resetIdleTimer()` after sending a request.
- REF280-1: gRPC server reference number format changed to `xxxxxx-g{x}` (previously shared the same `xxxxxx-{x}` format as the NIO HTTP server) so that gRPC and HTTP requests can
  be easily
  distinguished when a single server runs both gRPC and HTTP services concurrently.

## Version 2.7.5 (2026-11-01)

- ServiceError.ref is now sanitized to null if it is blank or empty, preventing the inclusion of empty or whitespace-only strings in error responses. This change enhances the
  clarity and consistency
  of error reporting by ensuring that only meaningful references are included in the ServiceError object.
- REF275-1: Enforce JJWT to use Jackson 3
- RpcDelegate and RpcResult: refactoring
- PdfBuilder: extra space for single page PDF
    - removed **`PostOffice`** parameter, replaced with **`SinglePageHeightCalculationListener.onHeightCalculationRetry()`** to let caller decide what to do when retry happened.
        - Multiple **`SinglePageHeightCalculationListener`** can be added via **`PdfBuilder.addListener()`**
        - Multiple **`SinglePageHeightCalculationListener`** can be removed via **`PdfBuilder.removeListener()`**
        - A one time **`SinglePageHeightCalculationListener`** can be provided via **`htmlToPdf(...)`** to override added listeners
    - max retry can be defined by caller via **`PdfBuilderConfig.setSinglePageHeightCalculationMaxIteration(int)`**, the default value is 3; it was previously hardcoded to 2.

## Version 2.7.4 (2026-10-24)

- 🔒 Security patch: Jackson Databind
- 💥 Http Client upgrade:
    - HttpClientConfig: refactor with new configuration items.
    - RpcDelegate and RpcResult: Support streaming processing of large HTTP client response bodies in high-concurrency scenarios.
- 💥 Refactoring: @GrpcController renamed to @GrpcService, roll back and revert changes from v2.7.1
- ✨ Updated feature: when **`SessionContext.status(HttpResponseStatus.OK)`** is called, it will not auto convert to 204 (No Content) even if the response body is empty
- ✨ Updated feature: admin URL **'/checkhealth'** now returns detailed health check results in JSON format, including the list of failed health checks if any.
- ✨ Updated feature: etc/boot.conf: new configuration item: naming.logging.protectedContentReplaceWith= ***, to replace sensitive content in logs with asterisks (***)
- ✨ Updated feature: cfg_nio.properties: `ping.sync.HealthStatus.emptyHealthCheckPolicy` and `ping.sync.HealthStatus.requiredHealthChecks` have been deprecated, use
  `nio.server.defaultRequiredHealthChecks` instead
- ✨ Updated feature: cfg_grpc.properties: `gRpc.server.HealthStatus.emptyHealthCheckPolicy` has been deprecated, use `gRpc.server.defaultRequiredHealthChecks` instead
- ✨ Updated feature: gRPC server now supports health check for each gRPC method via `@RequiresHealthCheck` annotation.
    - for any gRPC BindableService method with **`@RequiresHealthCheck`** annotation: if the required health checks fail, the request is rejected and a 9 FAILED_PRECONDITION error
      is returned.
    - for any gRPC BindableService method without **`@RequiresHealthCheck`** annotation: it depends on the new gRPC server configuration in cfg_grpc.properties: item
      `gRpc.server.HealthStatus.requiredHealthChecks`
- 🔧 Migration guide: use CLI **'-format'** to format etc/boot.conf, cfg_grpc.properties and cfg_nio.properties to see the new configuration items
- New feature: **`JnaUtil.loadLibrary()`** - loads a Linux shared library from a byte array using a memory-backed file.

> ### 📌 REF274-1: Gateway Security & Compatibility Guidelines for RSA Encryption
>
> * Affected configuration: `transformation.Asymmetric` inside `etc/boot.conf` (section 5.3)
> * **STRONGLY RECOMMENDED:** Prioritize the short transformation string **`"RSA/ECB/OAEPPadding"`**. The SDK automatically reinforces this mode with the highest security
>   specification (**Dual
>   SHA-256**) and ensures perfect cross-platform compatibility for decryption in multi-language backends such as **Go, Python, and C#**.
> * **NOT RECOMMENDED:** Avoid using long transformation strings that explicitly contain `WITH` (e.g., *`"RSA/None/OAEPWithSHA-256AndMGF1Padding"`*). This triggers Java's legacy
>   underlying behavior,
>   which silently falls back to the outdated **SHA-1** for the internal MGF1 hash.

## Version 2.7.3 (2026-09-09)

- Security patch
- REF273-1: BootHttpRequestHandler.handleRequest () remove the previously appended tenant and user ID from the thread name to avoid potential information leakage in logs or thread
  dumps. The thread
  name is now restored to its original state after processing the request.

## Version 2.7.2 (2026-08-15)

- Security patch: CVE-2026-59889 CVE-2026-54515 caused by Jackson Databind 2.22.0
- Security patch: CVE-2026-59889 caused by Jackson Databind 3.2.0
- Security patch: CVE-2026-71497 caused by Jsoup 1.22.2
- cache ping ttl and verify time are now configurable via boot.ini: cache.ping.ttl.milliseconds and cache.ping.verify.milliseconds

## Version 2.7.1 (2026-06-28)

- 🔒 Security Patch: jjwt-jackson's dependency has 5 security issues caused by old Jackson2 lib
- 🛠 REF2610-1: support application without package specified
- Refactoring: BootConstant -> BootConstants
- Refactoring: RPC*.java -> Rpc*.java
- Refactoring: @Inspector renamed to @HealthCheck
- Refactoring: HealthInspector.java renamed to HealthChecker.java
- Refactoring: @GrpcService renamed to @GrpcController
- Refactoring: @ImportResource renamed to @ConfigFilename
- Refactoring: ApplicationUtil.runAndWaitForAllResults () renamed to ConcurrentUtil.runAndWaitForAllResults ()
- Refactoring: predefined URI constants inside BootURI
- Refactoring: SessionContext.forcePrettyResponse (boolean) -> SessionContext.pretty (Boolean), it will override @Log (pretty = ?)
- Refactoring: Architecture-Oriented package names are re-organized, migration guide via IntelliJ > Editor > General > Auto Import, check the following two options, then delete the
  broken imports:
    - Add unambiguous imports on the fly
    - Optimize imports on the fly
- ✨ New API: @RequiresHealthCheck for @Controller class/method
- ✨ New API: util.pdf package.PDFBuilder, PDFBuilderConfig and ProtectionSpec
- ✨ New feature: org.summerboot.jexpress.util.io.FileUtil
- ✨ New feature: @Controller now handles Web methods as file downloads if the return type is: java.io.File, java.nio.file.Path, or byte[]
- ✨ New API: FormatterUtil.formatCurrency (BigDecimal amount, RoundingMode roundingMode)
- ✨ New API: LargeFileStreamHandler for streaming large file response with low memory usage, and support for WebSocket for partial content delivery.
- WebResourceController.requestWebResource with @Daemon to serve web resources with enhanced reliability.
- Performance improvement: AgentPdfBox - Serial graphics processing converted to parallel processing
- @Ping will return a new field affectedServices in the response if there are any unhealthy services.
- performance improvement: use LongAdder instead of AtomicLong for GrpcServiceCounter to reduce contention in high concurrency scenarios.

#### Architecture-Oriented packaging layering Rules

```text
┌──────────────────────────────────────────────┐
│                    boot                      │ wires everything (only)
└───────┬──────────────────────┬───────────────┘
       ▼                      ▼
┌────────────────────┐  ┌──────────────────────────┐
│ webserver | infra  │  │        security          │
│                    │  │        boot.lifecycle    │
└────┬────────┬──────┘  └──────────────┬───────────┘
    ▼        ▼                        ▼
┌──────────────────────────────────────────────┐
│               api | annotation               │ models, errors, session
└──────────────────────────────────────────────┘
                   ▲
                   │
┌──────────────────────────────────────────────┐
│                integration                   │ optional adapters
└──────────────────────────────────────────────┘
                   ▲
                   │
┌──────────────────────────────────────────────┐
│                   util                       │ pure helpers, no fw deps
└──────────────────────────────────────────────┘
```

## Version 2.6.9 (2026-04-24)

### 🔒 1. Security Update: Netty HTTP Request Smuggling Vulnerability (GHSA‑pwqr‑wmgm‑9rr8) and Log4J CVE-2026-34480

jExpress 2.6.9 includes two important security upgrades to address a vulnerability disclosed by the Netty and Log4J project.

#### 📌 Impacted Versions

According to the official Netty advisory, the vulnerability affects:

- Netty versions`<= 4.2.9.Final`
- Log4J version`<= 2.25.3`
- jExpress versions`<= 2.6.8.Final`

#### 🛠 Fix Included in This Release

jExpress v2.6.9 has upgraded

- Netty to: 4.2.12.Final
- Log4J to : 2.25.4

This version contains the complete upstream fix for the vulnerability and additional stability improvements.

#### ✔ Is jExpress Affected?

jExpress relies entirely on Netty’s official HTTP decoders and Log4J, and does **not** implement any custom HTTP parsing or logging logic.
Therefore, upgrading Netty to a patched version fully mitigates the vulnerability.

#### 🔧 Recommendation

All users are strongly encouraged to upgrade to **jExpress 2.6.9 or later** to ensure their applications remain secure.

### ✨ 2. Features and Enhancements

- return Application session ID when admin request version
- new Annotation: @ParamCollectionDelimiter - to be used if developer need to override the default delimiter: comma (",")
- Scope: to be used in @Controller class or method level.
- Example: @ParamCollectionDelimiter (";") means your List\<Object\> will use ; as the delimiter (obj1; obj2; obj3; ...)
- @Controller.responseHeader_ServerTs default value, was hardcoded, is now configured in boot.ini (line 138): naming.responseHeader.X-Reference=X-Reference
- @Controller.responseHeader_Reference default value, was hardcoded, is now configured in boot.ini (line 139): naming.responseHeader.X-ServerTs=X-ServerTs
- New API: force pretty response for specified @Controller method via SessionContext.forcePrettyResponse (true)
- File response and redirect response now come with SessionContext response headers
- Ping handler response header now includes X-Reference and X-ServerTs
- New API: ApplicationUtil.runAndWaitForAllResults (List\<Callable\<T\>\> tasks, List\<T\> results): Use multi-virtual-threaded concurrent calls and wait for all calls to complete
  before summarizing
  and returning and The results keep the same order as tasks
- make SessionContext thread safe
- New cfg_nio.properties added: #nio.default.response.Charset=UTF-8: Accept-Charset header is deprecated and no longer used by modern browsers, servers often default to a widely
  compatible encoding (like UTF-8) or the resource's default encoding for better user experience.
- Reformating config files
- New Class: CustomizedJsonField and AdditionalFields, ServiceError and Err now both extend AdditionalFields class, so that adAdditionalField (String key, Object value) can be used
  to set customized
  JSON fields
- RFE269-1: Enhanced Security check - gRPC Client
- REF269-2: Enhanced logging - Separate service logs from status logs by updated log4j2.xml, enabled logging with hitId.
- REF269-3a: Enhanced CLI Security - implemented password masking and removed "-auth"
- REF269-3b: New API SecurityUtil.promptPassword ();
- REF269-4: Enhanced gRPC client config description (GRPCClientConfig.java)
- REF269-5: @Config supports format and example
- REF269-6: HTTP and gRPC request can be filtered by JWT whitelist/blacklist, JWT filter configurations are added into cfg_auth.properties and handled by BootAuthenticator
- REF269-6: default lineSeparator is now configurable in etc/boot.ini (default.lineSeparator=system). Use case: If your Java application is running on Windows but specifically
  generating config files
  intended for a Linux system, you should set default.lineSeparator=Linux
- REF269-7: Enhanced/refactoring cfg_nio.properties: added section "2.2 NIO Security - Filter", filter by caller address and request
- REF269-8: New CLI: -format (format configuration files)
- REF269-9: Error Code Offset - The new `errorCodeBase` in boot.conf defines the starting numeric range for error codes within this framework.
- REF269-10: New API BackoffStrategy

## Version 2.6.8 (2026-03-11)

#### ✨ Features and Enhancements

- Jackson migrated to v3.x: com.fasterxml.jackson -> tools.jackson ([Jackson 3 Migration Guide][4])
- JSON/XML response show empty array by default, and now config line is added to cfg_nio.properties added line136: #nio.JAX-RS.toJson.IgnoreEmptyArray=false

[4]: https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md

## Version 2.6.6 (2026-02-11)

#### ✨ Features and Enhancements

- PDFBox lib migrated to io.github.openhtmltopdf from com.openhtmltopdf by Sam Li 黎韦辰
- Enhanced security for requesting file downloading/content: SecurityUtil.escape4Filename
- Enhanced security: reject and response 400 when URL contains illegal char or Path Traversal

#### 💥 Breaking Changes & API Refactoring

- SessionContext: uri () renamed to uriRawDecoded () - the difference between SessionContext.uriRawDecoded () and ServiceRequest.getHttpRequestPath ():
- SessionContext.uriRawDecoded () is the raw URI from FullHttpRequest.uri ()
- ServiceRequest.getHttpRequestPath () is the URI from QueryStringDecoder.path (uriRawDecoded)

## Version 2.6.5 (2025-12-18)

#### 💥 Breaking Changes & API Refactoring

This release introduces significant simplification and consolidation of the application lifecycle management APIs. Migration is required for projects using the deprecated
interfaces.

- **Lifecycle API Consolidation:**
- **Removed/Deprecated:** The interfaces **`SummerRunner`** has been removed.
- **New Interface:** All (SummerRunner and IdleEventMonitor.IdleEventListener) combined functionality for initialization, startup, and idle event listening is now consolidated into
  the new \* \*
  `AppLifecycleListener`** / **`AppLifecycleHandler`\*\* interface.
- **Startup Method Renamed:**
- The functionality previously found in **`SummerRunner.run()`** has been moved to **`AppLifecycleListener.beforeApplicationStart()`**.

#### ✨ Features and Enhancements

- **Unified Idle Event Handling:**
- The `AppLifecycleHandler` now supports unified handling of idle (inactivity) events for both the NIO HTTP server and the gRPC server.
- **Dynamic Idle Interval:**
- The `IdleEventMonitor` now determines its detection interval via the new API **`IdleEventMonitor.getIdleIntervalMillis()`**. This internal change prevents the monitoring
  application from
  unnecessary restarts when only configuration values are updated, improving stability.
- **Updated files:**
- etc/boot.ini (added line#122 #backoffice.IdleMonotor.Config0.Reload.IntervalSec=30)
- ./configuration/log4j2.xml

#### ⚙️ Configuration Changes

##### updated `log4j2.xml`

New configuration items have been added to set the server-specific idle connection thresholds:

- **`cfg_nio.properties`** added:
- `nio.server.idle.threshold.second`: Defines the connection inactivity threshold (in seconds) for the NIO server.
- **`cfg_grpc.properties`** added:
- `gRpc.server.idle.threshold.second`: Defines the connection inactivity threshold (in seconds) for the gRPC server.

### Migration Guide (Mandatory Steps for Upgrade)

1. **Remove Old Interfaces:** Delete any classes implementing `SummerRunner` or `IdleEventMonitor.IdleEventListener`.
2. **Implement New Handler:** Implement the new **`AppLifecycleListener`** or **`AppLifecycleHandler`** interface.
3. **Update Startup Logic:** Migrate the logic from the former `SummerRunner.run()` method to the new **`AppLifecycleListener.beforeApplicationStart()`** method.
4. **Configure Idle Threshold:** If you require custom idle monitoring, set the new `idle.threshold.second` configuration item in the corresponding `.properties` file.

## Version 2.6.3

- log root cause for config error
- memo with log level

## Version 2.6.2

- In case of multiple HttpClient instances, each with different ObjectMapper configuration (e.g. different date format), a default shared ObjectMapper instance was being used to
  parse the response,
  this has been changed to let each HttpClient instance has its own ObjectMapper instance by passing the ObjectMapper instance from HttpClient to RPCResult.
- gRPC client config: when trust store is not specified, user can choose default one as JDK or TrustAll
- IdleEventMonitor only start when the param threshold > 0
- log refactoring: make HTTP server and gRPC server status log triggered by pool size change when log.trace is enabled
- -domain <name> will throw exception when folder does not exist

## Version 2.6.1

- Fixed all legacy GitHub CodeQL alerts and security issues.
- Fixed all legacy GitHub Codacy Security Scan reported issues.
- Improved security - configuration behavior changed as below of HttpClientConfig, GRPCClientConfig, MqttClientConfig and AuthConfig (cfg_auth.properties)
    1. TLS protocol: Use plaintext no SSL/TLS if TLS protocol is configured as blank or empty string.
    2. Keystore: Use JDK default keystore if not specified, behavior of using 'plaintext no SSL/TLS' has been removed.
    3. Truststore: Use JDK default truststore if not specified, behavior of using `TrustManager` that accepts all certificates has been removed.
- Improved security - configuration behavior of NioConfig
    1. TLS protocol: Use plaintext no SSL/TLS if TLS protocol is configured as blank or empty string.
    2. Keystore: Required when TLS protocol is configured, otherwise throw IllegalStateException if not specified.
- Enhanced security: Replaced `secpr5121` with `secp256r1` for default `ECGenParameterSpec`.
- Enhanced security: Fixed the use of a cryptographic algorithm with insufficient key size - Threw `InvalidAlgorithmParameterException` when using a cryptographic algorithm with
  insufficient key size
  to call `EncryptionUtil.generateKeyPair()`.
- Enhanced security: Fixed polynomial regular expression used on uncontrolled data (`FormatterUtil`).
- Enhanced error handling: `PathParm` with regex inside URL will return `400 Bad Request` when regex does not match.
- Enhanced logging: Logged detailed information and stack trace for health check failure.
- Enhanced logging: Netty channel handler exception will be logged only when:
    1. run with `-debug`
    2. or caller address is in enabled whitelist or not in enabled blacklist


- Config change: `Regex.Prefix` is removed in `CallerAddressFilter`, the whitelist and blacklist no longer need a prefix to mark a value as regex.
    1. `cfg_nio.properties`


- removed: `CallerAddressFilter.Regex.Prefix`
- default value changed: `CallerAddressFilter.option=String` (was `"HostName"`) 2. `cfg_grpc.properties`
- removed: `gRpc.server.CallerAddressFilter.Regex.Prefix`
- default value changed: `gRpc.server.CallerAddressFilter.option=String` (was `"HostName"`)
- **Maven Central Repository:**
  `https://repo.maven.apache.org/maven2/org/summerboot/jexpress/2.6.1/`
  `https://central.sonatype.com/artifact/org.summerboot/jexpress/2.6.1`
- **mvnrepository.com:**
  `https://mvnrepository.com/artifact/org.summerboot/jexpress/2.6.1`

## Version 2.6.0

- **Enhanced security 1:** This change uses enhanced encryption/decryption to protect sensitive data, like passwords in config files. The 2.5.2 cannot read the current encrypted
  data by 2.5.1. It
  requires the app with 2.5.1 to decrypt to `DEC`, or deploy with `DEC`.
- to decrypt: `java -jar your-app.jar -decrypt -auth <root password> [-domain <your domain>]`
  or: `java -jar your-app.jar -decrypt -authfile <path to root password file> [-domain <your domain>]`
- **Enhanced security 2:** The default master password is no longer hardcoded. It will be loaded from `etc/master.password` file (auto create if not exists) when
  `"-authfile <path to master.password>"` is not provided to launch the app.
- **Enhanced security 3:** HTTP server supports caller address filter with regex precheck.
- **Enhanced security 4:** gRPC server supports caller address filter with regex precheck.
- **Enhanced security 5:** Added `@Log.maskDataFields` and refactoring `FormatterUtil.replaceDataField` to protect data not only in JSON format but also for sanitized JSON, XML,
  sanitized XML, and
  Form data.
- **Enhanced security 6:** Fixed `CWE-117, 331, 338, 327, 73, 90` flaws, and also verified and marked false positive CWE flaws.
- **Enhanced security 7:** Replaced `JKS` with `PKCS12`.
- Upgraded to Netty `4.2.x`.
- Refactoring CLI exit code.
- **API new:** Added `@UniqueIgnore` to mute `@Unique` check alert for expected duplicated values.
- **API new:** Added `@Inspector.name` and `@Daemon.requiredHealthChecks` (array of `@Inspector.names`, empty/null means ignore all HealthChecks). This is to set `Controller`
  and/or its methods on
  daemon mode (accessible when pause/health failed but not for specified `@Inspector.name`).
- **API renamed:**
- `@Controller.implTag` renamed to `@Controller.AlternativeName`.
- `@Service.implTag` renamed to with `@Service.AlternativeName`.
- `@Log.hideJsonStringFields`, `hideJsonNumberFields` and `hideJsonArrayFields` all renamed to with `@Log.maskDataFields`.
- `org.summerboot.jexpress.nio.server.domain.ServiceContext` renamed to `org.summerboot.jexpress.api.common.SessionContext`.
- `@ImportResource.checkImplTagUsed` renamed to `@ImportResource.whenUseAlternative`.
- `@ImportResource.loadWhenImplTagUsed` renamed to `@ImportResource.thenLoadConfig`.
- **Config removed:** `etc/boot.ini/default.interval.ConfigChangeMonitor`.
- **Config new:** `etc/boot.ini`

 ```properties
 #######################
# 3. Default Settings #
#######################
#default.ConfigChangeMonitor.Throttle.Milliseconds=100
#####################################################
# 5.1 Security Settings: keystore type and provider #
#####################################################
## keystore type for SSL/TLS, valid values: PKCS12 (default), PKCS11, JCEKS, JKS, BCFKS
#keystore.type=PKCS12
## keystore provider for SSL/TLS, valid values: null=JDK default, BC (BouncyCastle), SunJSSE, BCFIPS, etc.
## Note: BC will not verify the key password, so it is not recommended for production use.
## Note: BCFIPS is a FIPS compliant provider, which is required by some government applications.
#keystore.provider=
#########################################
# 5.2 Security Settings: message digest #
#########################################
## SHA3-224, SHA3-256 (default), SHA3-384, SHA3-512, SHA-256, SHA-384, SHA-512, etc.
## Note: MD5 and SHA-1 is a broken or risky cryptographic algorithm, see https://en.wikipedia.org/wiki/SHA-3 (section Comparison of SHA functions)
#algorithm.Messagedigest=SHA3-256
###################################################################
# 5.3 Security Settings: asymmetric key (public/private key pair) #
###################################################################
## Asymmetric key algorithm, valid values: RSA (default), DSA, EC, DiffieHellman, Ed25519, Ed448, etc.
#algorithm.Asymmetric=RSA
## Asymmetric cipher transformation, valid values: RSA/None/OAEPWithSHA-256AndMGF1Padding (default), RSA/ECB/PKCS1Padding, RSA/ECB/OAEPWithSHA-1AndMGF1Padding, RSA/ECB/OAEPWithSHA-256AndMGF1Padding, DSA/None/PKCS1Padding, EC/None/PKCS1Padding, etc.
## Note: cryptographic algorithm ECB is weak and should not be used: RSA/ECB/PKCS1Padding
#transformation.Asymmetric=RSA/None/OAEPWithSHA-256AndMGF1Padding
######################################################
# 5.4 Security Settings: symmetric key (no password) #
######################################################
## Symmetric key algorithm, valid values: AES (default), DES, DESede, Blowfish, ARCFOUR, ChaCha20, HmacMD5, HmacSHA1, HmacSHA224, HmacSHA256, HmacSHA384, HmacSHA512, HmacSHA512/224, HmacSHA512/256, HmacSHA3-224, HmacSHA3-256, HmacSHA3-384, HmacSHA3-512, RC2, etc.
#algorithm.Symmetric=AES
## key size in bits for symmetric key generation, algorithms may have different key size requirements.
#length.SymmetricKey.Bits=256
## Symmetric cipher transformation, valid values: AES/GCM/NoPadding (default, for modern applications), AES/CBC/PKCS5Padding (more compatible with older systems), AES/CBC/NoPadding, AES/CTR/NoPadding, AES/CFB/NoPadding, DES/CBC/PKCS5Padding, DESede/CBC/PKCS5Padding, Blowfish/CBC/PKCS5Padding, etc.
## Note: do not use AES/CBC, and AES/GCM/PKCS5Padding is no longer supported in Java17 - https://docs.oracle.com/en/java/javase/17/docs/api/java.base/javax/crypto/Cipher.html
#transformation.Symmetric=AES/GCM/NoPadding
## AuthenticationTag size in bits for symmetric key generation, algorithms may have different AuthenticationTag size requirements.
#length.SymmetricKey.AuthenticationTag.Bits=128
## IV size in bits for symmetric key generation, algorithms may have different IV size requirements.
#length.symmetricKey.InitializationVector.Bytes=12
#####################################################
# 5.5 Security Settings: secret key (with password) #
#####################################################
## Symmetric key factory generation algorithm, valid values: PBKDF2WithHmacSHA256 (default), PBKDF2WithHmacSHA512, PBKDF2WithHmacSHA1, etc.
#algorithm.SecretKey=PBKDF2WithHmacSHA256
## key size in bits for symmetric key generation, algorithms may have different key size requirements.
#length.algorithm.SecretKey.Bits=256
## salt size in bytes for symmetric key generation, algorithms may have different salt size requirements.
#length.algorithm.SecretKey.Salt.Bits=16
## for symmetric key generation, algorithms may have different iteration requirements.
#count.algorithm.SecretKey.iteration=310000
 ```

- **Config new:** `cfg_nio.properties`
- `ping.sync.HealthStatus.requiredHealthChecks`
- `ping.sync.PauseStatus`
- `ping.sync.showRootCause`
- `nio.WebSocket.Compress.maxAllocation`
- `nio.JAX-RS.fromJson.autoBeanValidation` (default true to enable Bean Validation by default for `@Controller` methods, no need to add `@Valid`)
- `nio.JAX-RS.toJson.showRefInServiceError`
- **Config renamed:** DB config use jakarta to replace hibernate
- `jakarta.persistence.jdbc.url=`
- `jakarta.persistence.jdbc.user=`
- `jakarta.persistence.jdbc.password=DEC(changeit)`
- `jakarta.persistence.jdbc.driver=com.mysql.jdbc.Driver`
- **Enhancement:** Replaced space with `_` in log file name.
- **Added:** app CLI `-debug` for debug mode.
- **Enhancement:** Added `IdleEventMonitor` and `IdleEventMonitor.IdleEventListener` to enable the app to handle gRPC/RESTFul idle event.
- **Enhancement:** HttpClient proxy config.
- **Enhancement:** Refactoring `RPCResult`:
    1. Supporting multiple error response types.
    2. Enabled Bean Validation by default.


- **Enhancement:** Enabled Bean Validation by default for `@Controller` methods, no need to add `@Valid`.
- **Enhancement:** `Err` with args.
- **Enhancement:** Added `nio.JAX-RS.toJson.showRefInServiceError` in `cfg_nio.properties`, default false to not show ref field in JSON/XML response.
- **Enhancement:** Verified Bearer Token if provided in request header for regardless of a `@Controller` method is role-based or not.
- **Enhancement:** Added `GrpcTestBase` for gRPC test (usage and example see
  `https://github.com/SummerBootFramework/jExpressDemo-HelloSummer/blob/main/HelloSummer-demo02/src/test/java/test/integration/grpc/GrpcTest.java`)
- 2-way TLS (server and client verify each other's certificate)
- Client verify server certificate, server trusts all client certificates.
- Server verify server certificate, client trusts all client certificates.
- Server and client trust all certificates.
- Server does NOT trust the client certificate, client trusts the server certificate; this will fail with `StatusRuntimeException (UNAVAILABLE: ssl exception)`.
- Client does NOT trust the server certificate, server trusts the server certificate; this will fail with `StatusRuntimeException (UNAVAILABLE: io exception)`.
- **Maven Central Repository:**
  `https://repo.maven.apache.org/maven2/org/summerboot/jexpress/2.6.0/`
  `https://central.sonatype.com/artifact/org.summerboot/jexpress/2.6.0`
- **mvnrepository.com:**
  `https://mvnrepository.com/artifact/org.summerboot/jexpress/2.6.0`

## Version 2.5.1

- Replaced `String.format(0x%02X, i)` with a better-performance API, 100 times faster via byte operations: `10k` loads performance: `317ms` vs `2ms`.
- `@Config` added `boolean trim` (default=`true`) flag to allow configuration items to keep space when `trim=false`.

## Version 2.5.0

- **Virtual Thread:** And the four (`VirtualThread`, `CPU`, `IO`, `Mixed`) modes are supported in the configuration file for HTTP server, HTTP client, gRPC server, and BackOffice.

## Version 2.4.18

- `BootController.login` will call `preLogin()` and `postLogin()` before and after signing JWT.

## Version 2.4.17

- Backward compatible with JWT and configurable in `etc/boot.ini`.

## Version 2.4.16

- Changed `BootJobListener` log level to `DEBUG` (configurable in `etc/boot.conf` section 4.2 `naming.log4j2.jboListenerLogLevel`).
- `ServiceContext.reset()` renamed to `resetResponseData()`. It only resets response data, not the status.

## Version 2.4.13

- `BootHttpFileUploadHandler<T>.T onFileUploaded()` accepts return object `T`.
- Enhanced `HealthMonitor` with email alert.
- Enhanced logging.
- Replaced Glassfish EL impl with Tomcat Embed EL.
- Enhanced GRPC client, supported dynamic configuration change.
- Enhanced email alert and logging.
- Migrated to `jjwt 0.12`.

## Version 2.4.10

- Fixed: Renaming a config file will pause/resume service.
- Added CLI: `-psv <envId>`.
- Refactored: `BootHttpFileUploadHandler`.
- HttpClient: Remote HTTP response status will not be set to the response status of `ServiceContext`.
- Supported ISO9601 offset with no colon.
- `PingHandler` returns `502 Bad Gateway` when service is paused; `503 Service Unavailable` when health check failed.
- `HealthInspector` can set log level and status of pause/healthcheck.
- Removed `BootHealthInspectorImpl.java`, replaced with newly added `@DefaultHealthInspector`.
- `NioServer` only logs status on change.
- Service pause by multiple reasons via password, and can only be resumed by all those reasons via correct password.

## Version 2.4.9

- Enabled configurable `TimeZone` for JSON parser in both Nio and Http config.
- `afterProcess` only gets triggered when `beforeProcess` succeeds.

## Version 2.4.8

- Added `ServiceContext.report()` and `ServiceContext.report(StringBuilder)`.
- `BootCache.debounced()` supports `TimeUnit`.

## Version 2.4.7

- Added `afterService()` into `HttpLifecycleListener`, called after sending a response to the client, before starting logging.

## Version 2.4.6

- Recognized `LocalDate` as JAX-RS parameter type.

## Version 2.4.5

- **Refactoring:** `SummerInitializer` init before and after `Ioc` is initialized.
- **Enhancement:** Rejected with `503` asap when paused or health check failed, unless `@Controller` or its method has `@Daemon`.

## Version 2.4.4

- **Enhancement:** Command line arguments ending with `/r` by mistake in service script no longer impact the application.

## Version 2.4.3

- **Fixed:** Version updated.
- **Enhancement:** `generateTemplate` follows parent first order.
- **Refactoring:** HTTP Client classes moved to `org.summerboot.jexpress.integration.http`.
- **New:** Released MQTT client to public.

## Version 2.4.2

- Supported multiple `@Ping`.
- Configured `ObjectMapper` with timezone specified in `etc/boot.ini#backoffice.jsonParser.TimeZone`.
- Enhanced error handling: Http decoder failed (error code 11) and File download.
- Enhanced `@FormParam` processing.
- Other than `j_security_check`, also supported `POST ${context-root}/login` with JSON request in `BootController {"username" : "value", "password" : "value"}`.
- Let the controller layer handle LDAP escape.
- Logged both raw and decoded uri.
- Refactored lifecycle/exception listeners/handlers to `org.summerboot.jexpress.boot.lifecycle`.

## Version 2.4.1

- Enabled `@jakarta.validation.constraints.Pattern` for RESTFul api parameters: `PathParam`, `MatrixParam`, `QueryParam`, `FormParam`, `HeaderParam`, and `CookieParam`.
- Fixed: cli `-decrypt` generates `cfg_grpc.properties` even if there is no gRPC impl.
- Log trace enable on `org.summerboot.jexpress.api.rest.BootHttpRequestHandler` will override `@org.summerboot.jexpress.annotation.rest.Log` settings to log all requests and
  responses.
- Reformatted Java source code via IDEA default formatter.

## Version 2.3.13

- Added `etc/boot.ini`: `log.traceWithSystemOut` (default = `false`).
- Application start with log trace.
- Auto generated `temp` dir for file uploading.
- Show internal error message in the log.

## Version 2.3.12

- Enabled customized delimiter of collection in `@Config` with new `collectionDelimiter` field.
- Enhanced logging: `ServiceError.ref` changed to `String` from `long`: replaced hit with transaction id (server session id + hit).
- Monthly security patch.

## Version 2.3.11

- No internal error will be sent to the client.
- `@Scheduled` supports dynamic config via specifying a private static field.
- Monthly security patch.

## Version 2.3.10

- `HealthMonitor` will send an email alert when status changes without debouncing.
- `HealthMonitor` will send an email alert when inspection failed with debouncing.

## Version 2.3.9

- `TPE` with name thread pool by `NamedDefaultThreadFactory`.
- Supports `org.quartz` with `@Scheduled`.
- Supports `org.quartz` with Guice IoC.
- Supports `org.quartz` with Guice `@Singleton`.
- Supports `logId`.
- Refactored `changeit` to `Constant`.

## Version 2.3.8

- `BootAuthenticator<T>` implements `Authenticator`, `ServerInterceptor` to support gRPC jwt with the same logic as the Web server.
- Fixed gRPC jwt is required by `ServerInterceptor` issue.
- Fixed gRPC client `overrideAuthority` issue:
    1. certificates with no Subject Alternative Names (SAN) caused `gRpc.client.ssl.overrideAuthority` not working, because SAN empty will DNS name is empty string as `""` in
       `sun.security.util.HostnameChecker.matchDNS()`.
    2. `BootLoadBalancerProvider.authority` is the remote server DNS name, cannot use CSV format.
- Threw `UnsupportedOperationException` when LDAP or JWT is not configured.
- Hid the cause from sending to the client.
- Fixed duplicated `@Ping` error message showing default Ping.
- Added `etc/boot.conf` to enable the user to override boot error codes.
- Supported multiple `callerRootPackageNames`.
- Added `TimeoutAlert` to catch entropy issue (`cat /dev/random`).
- Fixed `NioCinfig` load `docrootDir` with double `"run/run"` when run from the current root folder.
- Added `ServiceContext.file(String)`.
- JWT TTL can be overridden by the Caller.
- `NioHttpUtil.WebResourceCache` as `SimpleLocalCacheImpl`.

## Version 2.3.7

- Empty configuration value in config file will result in field value = `null`.
- Cleaned up `GRPCServerConfig`.
- Cleaned up `NioCinfig`.
- JSON/XML request will not receive HTML error when web resource is enabled.
- Moved template files to `org/summerboot/jexpress/template/`.
- Generated `jwt_public.key` and `jwt_private.key` when auth is enabled.
- Refactored `cfg_auth.properties`.
- `@Config` added `predefinedValue`.
- Added `JPAConfig`.
- `cfg_smtp.properties`:
- `mail.smtp.user.displayname` replaced `mail.smtp.userName`.
- `mail.smtp.user.password` replaced `mail.smtp.pwd`.
- Fixed `@Service(named + implTag)` as key causing combination duplicated false alert error.
- Refactored `IoC` memo.
- Added `type` to `@Service(binding = ChannelHandler.class, type=)`.
- Created configuration folder if not exists.

TODO: JSR356

## Version 2.3.6

- Auto-generated HTTP error page by status code when running as a web server.
- Enabled testing with programmatically starting/shutting down a server multiple times.
- Enabled auto-start NIO service via `cfg`.
- Enabled auto-start gRPC service via `cfg`.
- Enabled gRPC server binding on multiple NICs.
- Enabled gRPC with Bearer token.
- Enabled gRPC client-side load balancing.
- Added `SocketAddress` as a config type.
- Called `SummerRunner.run` before `HealthInspector.ping()`.
- Fixed `JMX` shutdown issue.
- Fixed web server cannot handle invalid file name issue.
- Fixed `multi-binding-binding` duplicated key issue.
- Fixed password contains `()` issue.

