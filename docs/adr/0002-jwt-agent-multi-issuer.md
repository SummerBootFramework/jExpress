**English** | [中文](0002-jwt-agent-multi-issuer_zh-CN.md)

# ADR-0002: Replacing the Static `JwtUtil` with a Pluggable `JwtAgent` and Multi-Issuer Verification

- **Status:** Accepted
- **Date:** 2026-12-08
- **Deciders:** jExpress Core Team
- **Supersedes:** The static `JwtUtil` (kept, `@Deprecated`, as a reference)

## Context and Problem Statement

`JwtUtil` was a static utility class hard-wired to **jjwt**, with one set of keys from `AuthConfig`. Two limits became concrete:

1. **No choice of JWT library, no way to customize.** An application could not switch to **Nimbus JOSE + JWT**, and could not replace a part of the JWT logic (for example the claim
   layout, `kid` rules or key handling) because a static class cannot be overridden.
2. **One issuer only.** The service could verify only tokens signed with its own configured keys. Accepting tokens from several partners (each with its own `iss`, keys, algorithms
   and key rotation) meant mixing all keys into one configuration, with no per-partner algorithm or `kid` restriction.

## Decision

### Goal 1: Switchable implementations and custom logic

`JwtUtil` is replaced by the **`JwtAgent`** interface (`sign`, `parse`, `init`, `getKid`, key helpers) with two built-in implementations:

| `jwt.impl`                     | Class                       | Library                                                      |
|:-------------------------------|:----------------------------|:-------------------------------------------------------------|
| `jjwt` (default)               | `jjwt.JwtAgentJjwtImpl`     | jjwt (a dependency of `jexpress-core`)                       |
| `nimbus`                       | `nimbus.JwtAgentNimbusImpl` | Nimbus JOSE + JWT (`<optional>`, add it to your application) |
| any fully qualified class name | your class                  | yours                                                        |

- `JwtAgentFactory.create(impl)` loads the class by reflection, so the library of an unused implementation need not be on the classpath. A blank value means `jjwt`.
- `AuthConfig.cfg.getJwtAgent()` holds the agent built from the config (only `AuthConfig` sets it, callers cannot replace it); `BootAuthenticator` and business code call it and do
  not care about the implementation.
- Both implementations produce the same **JWS** (signed, not encrypted) with the same claim layout: `aud` is always an array, claim order is `jti, iss, sub, exp, iat, nbf, aud`,
  then custom claims, and the `kid` header is written when set. A shared contract test (`JwtAgentContractTest`) runs against both.
- **Customizing**: implement `JwtAgent`, or extend `JwtAgentJjwtImpl` / `JwtAgentNimbusImpl` and override only the methods to change (for example `sign` to add a header, or
  `generateKid`), then set `jwt.impl` to the fully qualified class name. The class needs a public no-argument constructor.
- **Per-agent lifetime check**: the max TTL is the last parameter of `JwtAgent.init(...)`, each agent instance keeps its own value, so one application can run several agents for
  several `AuthConfig`.
  Every implementation calls `JwtClaims.check(acceptedMaxTtl)` in `parse(...)`. `MultiIssuerJwtAgent` delegates to `parse` of the wrapped agent, so a token is checked exactly once,
  including tokens of other issuers.
- **Maximum token lifetime** (`jwt.all.parse.maxTtl.minutes` since 2.8.4, was `jwt.parse.maxTtl.minutes`, default `21600` = 15 days): a parsed token without `exp`, or with `exp - iat` above the limit
  (no `iat`: measured from
  now),
  is rejected with `JwtAuthException`; an expired token is still a `JwtExpiredException`. `AuthConfig` passes it to `JwtAgent.init(...)`; `0` disables the check (a warning is
  logged). Without `AuthConfig` (for example in unit tests) there is no limit. **Breaking:** tokens without `exp` are no longer accepted by default, and implementations of
  `JwtAgent` must take the max TTL in `init(...)` and apply the check in `parse`.
- Key configuration semantics of `AuthConfig` are unchanged: symmetric key first, then asymmetric; a private key overrides the symmetric signing key and a public key (`-----BEGIN PUBLIC KEY-----` or
  an X.509 certificate) overrides the symmetric parsing key.

#### Post-quantum signatures (ML-DSA) on Java 25

Both implementations sign and verify **ML-DSA** (FIPS 204; JOSE algorithms `ML-DSA-44`, `ML-DSA-65`, `ML-DSA-87`), and a token signed by one can be verified by the other.

- **Provider:** Java 24+ (so Java 25) has ML-DSA built in (JEP 497), used directly through `KeyPairGenerator`/`KeyFactory`/`Signature` `"ML-DSA"`. Older JDKs fall back to
  BouncyCastle.
  `MlDsaJwsAlgorithm` (`jjwt` package) hides the difference and is the single place that does the signature.
- **jjwt:** `MlDsaJwsAlgorithm` is a jjwt `SecureDigestAlgorithm`, registered on the parser.
- **Nimbus:** Nimbus has no ML-DSA support, so `MlDsaNimbus` adds a custom `JWSSigner` and `JWSVerifier` for the three algorithm names; the signature itself is made by
  `MlDsaJwsAlgorithm`.
- **Algorithm choice:** the `alg` header always follows the parameter set of the key (taken from the OID of the loaded key, because keys read from files only report `ML-DSA`). When
  verifying, the
  token `alg` must be an ML-DSA algorithm matching the key; an ML-DSA key never accepts RSA, EC or HMAC tokens and the reverse, which prevents algorithm confusion.
- **`kid`:** for ML-DSA public keys it is the SHA-256 thumbprint (RFC 7638 style) of the `{"alg","kty":"AKP","pub"}` JWK members. For the classic key types both implementations
  compute the same `kid`;
  for ML-DSA this is not guaranteed.
- **Limits:** ML-DSA keys are for the default key configuration (`AuthConfig`) and `generateKid`; multi-issuer channels accept only `RS*`, `PS*` and `ES*` for now. ML-DSA
  signatures are large (about
  2.4 KB for ML-DSA-44 up to 4.6 KB for ML-DSA-87, plus Base64), so such tokens may not fit where headers are size limited.

### Goal 2: Multi-issuer (multi-channel) verification

`MultiIssuerJwtAgent` **wraps** any `JwtAgent` and is enabled by `jwt.issuers.file`. Without that setting nothing changes. Each channel (one per issuer) has its own:

- `iss` (whitelist), accepted `algorithms` (`RS*`, `PS*`, `ES*` only; `none` and `HS*` are rejected), optional `allowedKids`;
- keys from local files (PEM public key or X.509 certificate), a remote JWKS (`url`), or **OIDC discovery** (`discovery` / `discoveryUrl`).

Rules: a token without `iss`, or with `iss` equal to `jwt.issuer`, uses the default keys; any other `iss` must be in the whitelist. The algorithm and `kid` are checked before any
key lookup, so forged `kid` values never trigger remote requests. Remote keys are cached, refreshed on unknown `kid` with a cooldown, and stale keys are used (up to
`maxStaleMinutes`) when the endpoint is down; a failure at startup only logs a warning. All remote URLs must be `https`, redirects are not followed, responses are limited to 1 MB,
and a discovery document must state an `issuer` equal to the channel `iss`. Signing always uses the default private key.

**Authorization per channel (REF283-14).** Verifying the signature only proves who issued the token, not what it may do here, so each channel also has:

- `audience` (**required**, REF283-16.2): the `aud` of the token must contain one of these values, otherwise the token is rejected, so a token issued for another service cannot be
  replayed here. A
  channel without `audience` fails to load unless it sets `"audienceRequired": false` (a warning is logged at startup).
- `groupsClaim` (default `groups`, set by `jwt.groupsClaim` in `AuthConfig`; never `aud`): the claim that carries the groups of the caller. `aud` identifies the recipient and is **never**
  used as groups for a token of another issuer.
- `allowedGroups` / `groupMapping`: only the groups listed in `allowedGroups`, or mapped by `groupMapping` (token group to local group, e.g. `idp-admins` to `Admin`), are granted.
  Without both, an
  authenticated caller of this channel has no group, so a trusted issuer cannot grant itself local groups such as `Admin`.
- `groupPrefix` (default `<name>.`): prepended to the groups granted by `allowedGroups` (`Reader` of `partnerA` becomes `partnerA.Reader` in `roles.<role>.groups`), so a group of an
  external issuer cannot collide with a local group or with another channel. The `groupMapping` targets are used as they are, because they are local groups chosen by the operator. Own tokens
  are not prefixed.

This follows Spring Security (`JwtAuthenticationConverter` reads groups from a configurable claim, `aud` is only validated, one configuration per issuer).
For this service's own tokens, `toJwt` writes the groups to the `groups` claim only (never to `aud`) and `fromJwt` reads it; while the temporary read-only switch
`jwt.self.parse.copyAudToGroupsClaim` (was `jwt.copyAudToGroupsClaim` before 2.8.4; in `AuthConfig`, `isJwtCopyAudToGroupsClaim()`, default `false`)
is on, the groups are also read from `aud`, so tokens issued before this change keep working. Turn it on only until those tokens have expired.

File format and field reference: [0002-jwt-issuers-sample.md](0002-jwt-issuers-sample.md). Usage and benefits: [0002-jwt-multi-issuer.md](0002-jwt-multi-issuer.md)
([中文](0002-jwt-multi-issuer_zh-CN.md)).

## Comparison with Spring Security

Spring Security resource server (`spring-security-oauth2-resource-server`), as understood from its documentation:

| Aspect                             | Spring Security                                                                                                                                                                                                     | jExpress `MultiIssuerJwtAgent`                                                                                                                                                                                                                                                                                                                                                                                                      |
|:-----------------------------------|:--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Multi-issuer entry point           | `JwtIssuerAuthenticationManagerResolver` with trusted issuers (a list, or a custom predicate)                                                                                                                       | `jwt.issuers.file`, a whitelist of channels                                                                                                                                                                                                                                                                                                                                                                                         |
| Key source                         | Issuer OIDC discovery (`.well-known`) or a `jwk-set-uri`, resolved per issuer lazily                                                                                                                                | Local key files, JWKS `url`, OIDC `discovery` / `discoveryUrl`; several sources per channel                                                                                                                                                                                                                                                                                                                                         |
| Configuration                      | Java beans or `application.yml`; one issuer per property set, several issuers need code                                                                                                                             | One JSON file, any number of channels, validated at startup with messages naming the channel                                                                                                                                                                                                                                                                                                                                        |
| Allowed algorithms per issuer      | Default `RS256`; changed through `jwsAlgorithm(...)` on the decoder builder (code)                                                                                                                                  | Required `algorithms` per channel, `none` and `HS*` always rejected                                                                                                                                                                                                                                                                                                                                                                 |
| `kid` restriction                  | None built in (custom validator)                                                                                                                                                                                    | Optional `allowedKids` per channel                                                                                                                                                                                                                                                                                                                                                                                                  |
| Local public keys without https    | Through a custom `JwtDecoder` bean (`withPublicKey`)                                                                                                                                                                | Declarative `keys` files (PEM or certificate), several per channel                                                                                                                                                                                                                                                                                                                                                                  |
| Unknown-`kid` refresh protection   | Handled by the Nimbus library cache and rate limit                                                                                                                                                                  | Explicit `refreshCooldownSeconds`, plus algorithm / `kid` checks before any lookup                                                                                                                                                                                                                                                                                                                                                  |
| Stale keys when the issuer is down | Library cache behavior                                                                                                                                                                                              | Explicit `maxStaleMinutes` and `retryIntervalSeconds`                                                                                                                                                                                                                                                                                                                                                                               |
| Discovery `issuer` check           | Yes, validated against the configured issuer                                                                                                                                                                        | Yes, must equal the channel `iss`                                                                                                                                                                                                                                                                                                                                                                                                   |
| Switching the JWT library          | Nimbus only                                                                                                                                                                                                         | `jjwt`, `nimbus` or your own class                                                                                                                                                                                                                                                                                                                                                                                                  |
| Claims to authorities (roles)      | `JwtAuthenticationConverter` + `JwtGrantedAuthoritiesConverter`: reads `scope`/`scp` (prefix `SCOPE_`) or any claim you name (`setAuthoritiesClaimName`), nested claims need a custom converter; configured in Java | `BootAuthenticator.fromJwt` builds a `User`. Another issuer's groups come from the channel's `groupsClaim` (default `groups`, never `aud`), filtered by `allowedGroups` and renamed by `groupMapping` (REF283-14). Own tokens use the `groups` claim (and `aud` while `jwt.self.parse.copyAudToGroupsClaim` is on, read only, a single CSV `aud` is split when `CFG_JWT_AUD_AS_CSV` is on); override `fromJwt` to read other claims |
| Audience (`aud`) check             | Not automatic; add a `JwtClaimValidator` / `OAuth2TokenValidator` per decoder                                                                                                                                       | Mandatory `audience` per channel (REF283-16.2); a token whose `aud` does not contain it is rejected (REF283-14)                                                                                                                                                                                                                                                                                                                     |
| Authority to permission            | `hasAuthority(...)`, `hasRole(...)`, `@PreAuthorize`                                                                                                                                                                | `roles.<role>.groups` / `roles.<role>.users` in `AuthConfig` map groups or users to roles used by `@RolesAllowed`, `@PermitAll`, `@DenyAll`. `users` (matched by `sub`) applies to tokens of this service only, never to an external channel (REF283-16.1)                                                                                                                                                                          |
| Expression-based authorization     | `@PreAuthorize` / `@PostAuthorize` / `@PreFilter` / `@PostFilter` with SpEL; can use method arguments, return values and custom beans (data-level rules such as "only own records")                                 | Not provided. `@RolesAllowed` only checks whether the caller holds a role; it cannot see arguments or return values. Data-level rules are written in business code                                                                                                                                                                                                                                                                  |
| Scope                              | Full security framework (filters, authorities, OAuth2 flows)                                                                                                                                                        | Token layer plus role-based access control, plugs into `BootAuthenticator`                                                                                                                                                                                                                                                                                                                                                          |

Spring offers a richer ecosystem (OAuth2 flows, opaque tokens, method security expressions). Both map token claims to roles, in a similar style since REF283-14: the groups come
from a configurable
claim (never from `aud` for another issuer), the audience is only validated, and each issuer has its own settings. Spring configures a converter in Java and can read any claim;
jExpress declares
`groupsClaim`, `allowedGroups` and `groupMapping` per channel in the issuers file, and the role mapping in `AuthConfig`. jExpress trades the breadth for a declarative, file-driven,
per-channel policy
with no code and a small, auditable surface. This ADR does not copy Spring's API.

## Consequences

| Pros (Benefits)                                                                                                                   | Cons (Maintenance Costs)                                                                                                            |
|:----------------------------------------------------------------------------------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------------|
| **Switchable and extensible:** jjwt or Nimbus by one setting; custom logic by overriding one class.                               | **Two implementations to keep aligned:** claim layout and error behavior must stay identical; the shared contract test enforces it. |
| **Multi-issuer with per-channel policy:** whitelist, algorithms, `kid`, local keys, JWKS or OIDC discovery in one validated file. | **New operational surface:** outbound HTTPS to issuers, cache and staleness settings to tune.                                       |
| **Backward compatible:** without `jwt.issuers.file` and with `jwt.impl` unset, behavior is as before.                             | **`JwtUtil` is deprecated:** applications calling it directly should move to `AuthConfig.cfg.getJwtAgent()`.                        |
| **Safe defaults:** HS and `none` rejected for external issuers, https only, bounded responses.                                    | **Not supported yet:** JWE (encrypted tokens).                                                                                      |

