# MultiIssuerJwtAgent: multi-issuer JWT verification

**English** | [中文](0002-jwt-multi-issuer_zh-CN.md)

`MultiIssuerJwtAgent` wraps an existing `JwtAgent` (jjwt or Nimbus) so this service can verify tokens issued by **several external issuers**. See [jwt-issuers-sample.md](0002-jwt-issuers-sample.md) for the
file format and field reference.

## Usage

### Configuration (recommended)

Set `jwt.issuers.file=<path of the issuers JSON>` in `AuthConfig`. The wrapping happens at startup:

1. An agent is created by `jwt.impl` and initialized with the default keys.
2. The issuers JSON is read, validated and wrapped with `MultiIssuerJwtAgent.create(...)`.
3. `AuthConfig` keeps it as its agent, available through `AuthConfig.cfg.getJwtAgent()`.

Business code does not change: `BootAuthenticator.parseJWT` and `AuthConfig.cfg.getJwtAgent().parse(token)` use the multi-issuer logic automatically. Signing (`sign`) still uses the default private key. Without
`jwt.issuers.file` the behavior is exactly as before.

### Manual creation (tests or custom bootstrap)

```java
JwtAgent base = JwtAgentFactory.create("jjwt");
base.

init(symmetricKey, privateKeyFile, privateKeyPwd, publicKeyFile);

List<JwtIssuerConfig> configs = JwtIssuerConfigLoader.load(new File("jwt_issuers.json"));
JwtAgent agent = MultiIssuerJwtAgent.create(base, "myIssuer", configs); // 2nd argument: this service's jwt.issuer, may be null

JwtAgent.

use(agent);

JwtClaims claims = agent.parse(token);
```

- Each JWKS channel is fetched once at creation. A failure only logs a warning and is retried after the retry interval.
- An invalid token throws `JwtAuthException`, an expired one `JwtExpiredException`, same as a plain agent.
- `delegate()` returns the wrapped agent.

## Benefits

1. **Multi-issuer verification**: every issuer (`iss`) has its own public keys or JWKS, so you do not mix all partner keys into the default configuration.
2. **`iss` whitelist**: an `iss` that is not in `jwt.issuers.file` is always rejected, tokens from unknown sources are never verified.
3. **Safety limits**:
    - Each channel restricts its `algorithms`; `none` and the HS family are rejected, which prevents algorithm confusion attacks.
    - Optional `allowedKids` restricts the usable keys.
    - Optional `audience` rejects tokens that were issued for another service; `groupsClaim`, `allowedGroups` and `groupMapping` decide which groups a trusted issuer can grant (REF283-14).
    - A mismatching algorithm or `kid` is rejected before any key lookup, so forged `kid` values cannot make the service hammer the issuer's endpoint.
4. **Key rotation**: with JWKS the issuer can rotate keys without any change or restart on your side; an unknown `kid` triggers a refresh, limited by a cooldown.
   OIDC discovery (`"jwks": {"discovery": true}`) also finds the JWKS URL from `<iss>/.well-known/openid-configuration`; the document's `issuer` must equal `iss` and `jwks_uri` must be https.
5. **Resilience**: a failed JWKS fetch only logs a warning and the service still starts; the cached keys stay in use until `maxStaleMinutes` is exceeded.
6. **Existing behavior is untouched**: tokens without `iss`, or with `iss` equal to `jwt.issuer`, still use the default keys, and token signing is unchanged.
7. **Implementation independent**: works with both jjwt and Nimbus because it wraps them from above and does not change their code.

## When you do not need it

If you only verify tokens signed by this service, leave `jwt.issuers.file` unset.