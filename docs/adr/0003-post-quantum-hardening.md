**English** | [简体中文](0003-post-quantum-hardening_zh-CN.md)

# ADR-0003: Post-Quantum Hardening of TLS, Key Handling and Data Encryption (REF283-3 to REF283-6)

- **Status:** Accepted
- **Date:** 2026-12-08
- **Deciders:** jExpress Core Team
- **Supersedes:** The classical-only TLS and encryption defaults of `2.8.2` and earlier (RSA, TLSv1.2 allowed, SHA-1/CBC/PKCS#1 tolerated without notice)

## Context and Problem Statement

Recorded traffic and encrypted data can be stored today and decrypted when a quantum computer exists ("harvest now, decrypt later"). jExpress protects such data in four places, all
of them classical (RSA / ECDH / ECDSA) before this change:

1. **TLS key exchange** of the HTTP server, gRPC server/client, HTTP client, MQTT client and LDAP client.
2. **Protocol and cipher policy:** TLSv1.2 is allowed by default, and TLSv1.2 cannot negotiate a post-quantum hybrid key exchange, so a peer can downgrade to it.
3. **Keys, certificates and signatures** (JWT, data signatures) and **data encryption** (`EncryptorUtil`, asymmetric default `RSA`).
4. **No visibility:** the application did not report which key exchange, protocol, algorithm or key strength was really in use, so a weak setting could stay unnoticed.

The change was delivered in four steps, REF283-3 to REF283-6. They share one goal and one set of settings, so they are decided together here.

## Decision

### REF283-3: Security patch, JDK 25.0.5+ and a hardened TLS baseline

- **Runtime requires JDK 25.0.5+** (tested on Eclipse Temurin 25.0.5+), the JDK that supports the hybrid TLS group `X25519MLKEM768` (ML-KEM-768 + X25519).
- **`ssl.Groups`** (a CSV in preference order, default `X25519MLKEM768, X25519, secp256r1, secp384r1`) is applied by every TLS component. The first group is the post-quantum
  hybrid;
  the classical groups are the fallback for peers without ML-KEM (compatibility profile). `ssl.Groups=X25519MLKEM768` is the strict profile.
- **P0, cipher and trust baseline:** `SecurityUtil.CIPHER_SUITES` keeps only the TLS 1.3 suites and the TLS 1.2 forward-secret AEAD suites (no NULL, anonymous, static-RSA key
  exchange, CBC or DSS). It is the default of `ssl.CipherSuites` for   the NIO server, the gRPC server/client, the HTTP client, the MQTT client and the LDAP client (REF283-11; the list was previously defined but
    never applied). The insecure all-trusting trust manager is `@Deprecated`, and the all-trusting hostname verifier is removed from use. TLS session timeout is configurable.
- **P1, named groups plumbing:** `SslUtil.buildNamedGroupsParameters` and `SslConnectionFactory` carry the groups to the sockets; the NIO server, gRPC and the clients use them.
  Post-quantum envelope encryption is added as `PqcKemUtil` (ML-KEM, FIPS 203, with AES-256-GCM).

### REF283-4: Observe downgrades

`NioChannelInitializer` adds a handshake-complete listener that logs every peer that negotiated **TLS 1.2 or lower**. Such a session cannot use the hybrid key exchange, and the
log tells the operator which clients block switching to TLSv1.3 only.

### REF283-5: Secure defaults, ML-DSA keys and consistent TLS

| Area               | Decision                                                                                                                                                                                                                                                                        |
|:-------------------|:--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Protocol           | `ssl.Protocols` defaults to **`TLSv1.3` only** (NIO server, gRPC); to restore legacy peers set `ssl.Protocols=TLSv1.2, TLSv1.3`.                                                                                                                                                |
| Provider           | `ssl.Provider` default changes from `OPENSSL` to **`JDK`** (no native code, patched with the JDK). `OPENSSL` stays optional; requesting it without `netty-tcnative` **fails fast** instead of silently downgrading.                                                             |
| Groups everywhere  | `ssl.Groups` applies to the NIO server (both providers), gRPC server/client (a `DelegatingSslContext` for the JDK provider), `HttpClient` (an `SSLContext`/`SSLEngine` wrapper, because `java.net.http.HttpClient` drops named groups), MQTT, and LDAP (new `ldap.ssl.Groups`). |
| Guard              | `tls.RequirePostQuantumGroup` (default `false`): when `true` startup fails if `X25519MLKEM768` is not effective for a JDK-TLS component.                                                                                                                                        |
| Legacy crypto      | `algorithm.RejectLegacy` (default `false`) turns the legacy-crypto warning into a config error (see REF283-6).                                                                                                                                                                  |
| Key strength       | RSA < 3072 bits or EC < 384 bits logs a WARN; any other classical key logs an INFO that it is quantum-vulnerable. Trust managers use `PKIX`, key managers use the default algorithm instead of `SunX509`.                                                                       |
| Asymmetric default | `algorithm.Asymmetric` changes from `RSA` to **`ML-KEM-1024`**. It is only a fallback: loading existing key files detects the algorithm from the key itself.                                                                                                                    |
| Data envelope      | `PqcKemUtil`: ML-KEM-1024 + AES-256-GCM, hybrid ML-KEM + X25519 (`encryptHybrid`), sender authentication (`encryptAndSign`) with ML-DSA, EdDSA or ECDSA.                                                                                                                        |
| JWT signatures     | ML-DSA-44/65/87 (FIPS 204) through `MlDsaJwsAlgorithm`; see [ADR-0002](0002-jwt-agent-multi-issuer.md). `jwt.asymmetric.ParsingKeyFile` also accepts a keystore (`ParsingKeyPwd`, `ParsingKeyAlias`).                                                                           |
| Shared provider    | One lazily created BouncyCastle provider (`BcProvider`) serves `EncryptorUtil`, `PqcKemUtil` and ML-DSA; it is the fallback for ML-KEM/ML-DSA on JDK < 24.                                                                                                                      |
| Other fixes        | `generateKeyPair` typo `EDSA` fixed, `DSA` rejected, unsupported EC sizes throw instead of falling back to P-256, hybrid decrypt compares the digest in constant time, gRPC works with `ssl.Provider=JDK` (ALPN config follows the provider).                                   |

### REF283-6: Make the real state visible and remove guesswork

- **Effective groups log:** `SslUtil.logEffectiveGroups` probes the running JDK once per component (HTTP server, HTTP/MQTT/LDAP/gRPC clients), logs configured versus effective
  groups, and warns when `X25519MLKEM768` is unusable (JDK older than 25.0.5) or not enabled by `ssl.Groups`. Java and Netty do not expose the negotiated group, so the handshake
  log shows provider, protocol and cipher only; confirm the group from the client side (`openssl s_client -groups X25519MLKEM768`).
- **Legacy crypto listing:** `BackOffice.findLegacyCrypto` reports MD5/SHA-1 digests, DES/3DES/Blowfish/RC4/RC2, ECB/CBC modes, RSA `PKCS1Padding` or SHA-1 OAEP and
  `PBKDF2WithHmacSHA1` at startup as `SECURITY WARNING`. It is not a quantum issue, but part of the same crypto hygiene; `algorithm.RejectLegacy=true` makes it fatal.
- **Key algorithm auto-detection:** `EncryptorUtil.loadPublicKey/loadPrivateKey` read RSA, EC, Ed25519, ML-KEM or ML-DSA from the OID of the key (`detectKeyAlgorithm`), so a
  key file no longer needs `algorithm.Asymmetric`. `loadPublicKey(PKCS12|JKS, ...)` reads the certificate key of a real keystore.
- **Native providers first:** JDK 24+ ML-KEM/ML-DSA is preferred; BouncyCastle is the fallback. Keys read from files report only `ML-KEM`/`ML-DSA`, so the parameter set is taken
  from the key OID and the key is re-imported into BouncyCastle when needed. Envelopes and signatures stay interoperable between both providers.
- **Stronger envelope:** the ML-KEM secret goes through HKDF-SHA256 (salt = header) before it becomes the AES key (envelope VERSION 2, VERSION 1 is still decryptable);
  `encryptAndSign` / `decryptAndVerify` bind the SHA-256 fingerprints of both public keys as AES-GCM AAD, so signature stripping or redirecting an envelope fails.

### Rollout

1. Stay on the **compatibility profile** (default groups, `TLSv1.3`) and read the startup log and the REF283-4 handshake log until all peers negotiate TLSv1.3 with the hybrid
   group.
2. Then switch to **strict** (`ssl.Groups=X25519MLKEM768`) and set `tls.RequirePostQuantumGroup=true` so a wrong JDK cannot start silently.
3. Set `algorithm.RejectLegacy=true` once the legacy warnings are cleaned up.

Certificates stay classical (RSA/EC) until the PKI and the JDK TLS stack support ML-DSA certificates; use RSA-3072+ or P-384+ meanwhile. See `docs/GUIDE.md` section 18.5.

## Alternatives Considered

| Alternative                                  | Why it was not chosen                                                                                                                 |
|:---------------------------------------------|:--------------------------------------------------------------------------------------------------------------------------------------|
| Keep `OPENSSL` as the default provider       | It needs a separately upgraded native library; the JDK provider supports the hybrid group on JDK 25.0.5+ and is patched with the JDK. |
| Keep TLSv1.2 in the defaults                 | A peer could always downgrade and bypass the hybrid key exchange; an explicit opt-in keeps legacy peers possible.                     |
| Only post-quantum groups by default (strict) | Peers without ML-KEM would be rejected; compatibility first, strict is an explicit step (and `tls.RequirePostQuantumGroup`).          |
| Replace RSA/ECDSA certificates by ML-DSA now | The JDK TLS stack and public PKIs do not support it yet; keys are detected from the file, so migration needs no code change.          |
| Use BouncyCastle only                        | JDK 24+ provides ML-KEM/ML-DSA natively and is patched with the JDK; BouncyCastle stays as the fallback.                              |

## Consequences

| Pros (Benefits)                                                                                                                                   | Cons (Maintenance Costs)                                                                                                                                                                                         |
|:--------------------------------------------------------------------------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **Protected by default:** hybrid key exchange wherever both peers support it, no TLSv1.2 downgrade, weak ciphers removed.                         | **JDK 25.0.5+ required** for the hybrid group; older JDKs fall back to classical key exchange and the startup log warns (or fails with `tls.RequirePostQuantumGroup`).                                           |
| **Observable:** effective groups, handshake protocol, legacy algorithms and weak keys are logged, so misconfiguration is found at startup.        | **Breaking default: `TLSv1.2` removed.** Peers that only speak TLSv1.2 cannot connect; set `ssl.Protocols=TLSv1.2, TLSv1.3` to restore (ML-KEM is lost for them).                                                |
| **No code change for key migration:** key algorithm detected from the file; ML-DSA JWT keys and ML-KEM envelopes work with the same API.          | **Breaking default: `algorithm.Asymmetric` is `ML-KEM-1024`.** RSA-encrypted data needs `algorithm.Asymmetric=RSA`; `encryptAndSign`/`decryptAndVerify` signatures changed and old envelopes cannot be verified. |
| **Safe fallback:** BouncyCastle on JDK < 24; fail-fast instead of silent downgrade (OPENSSL without `netty-tcnative`, `RequirePostQuantumGroup`). | **Provider default changed to `JDK`:** throughput for large payloads is lower than `OPENSSL` in our loopback benchmark (about 20-50% at 256 KB).                                                                 |
| **Opt-in strictness:** `tls.RequirePostQuantumGroup` and `algorithm.RejectLegacy` default to `false`, so existing deployments keep starting.      | **Limits:** the negotiated group is not visible to the server; certificates are still classical; the groups are checked locally, not what peers negotiate.                                                       |
