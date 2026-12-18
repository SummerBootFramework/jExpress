Overview and usage: [English](0002-jwt-multi-issuer.md) | [中文](0002-jwt-multi-issuer_zh-CN.md)

# JWT issuers file (`jwt.issuers.file`)

Optional JSON file that lets this service verify tokens issued by **other** parties (channels).
It is plain JSON (no comments). Relative key file paths are resolved against the directory of this file.

## Verification rules

1. Tokens without `iss`, or with `iss` equal to this service's `jwt.issuer`, are verified with the default keys of `AuthConfig` (`jwt.symmetric.key` / `jwt.asymmetric.*`).
2. Any other `iss` must match a channel `iss` below (whitelist), otherwise the token is rejected.
3. The token `alg` must be listed in the channel `algorithms` (RS256/384/512, PS256/384/512, ES256/384/512 only, case-sensitive).
4. If `allowedKids` is not empty, the token must carry a `kid` listed there.
5. The key is looked up by `kid` in the channel's static `keys` first, then in its `jwks`.
   A token without `kid` is accepted only when the channel has exactly one key.
6. `exp` / `nbf` are checked as usual. `aud` must contain one of the channel `audience` values (REF283-16.2, mandatory unless `"audienceRequired": false`).
7. Roles of an external token come only from `allowedGroups` / `groupMapping`. The `allowedGroups` are granted as `<groupPrefix><group>` (default `<name>.<group>`, e.g.
   `roles.Reader.groups=partnerA.Reader`), so they cannot collide with local groups or other channels; the `groupMapping` targets are used as they are. `roles.<role>.users` of `AuthConfig` is matched
   for this service's own tokens only (REF283-16.1).

## Full sample

```json
{
  "issuers": [
    {
      "name": "partnerA",
      "iss": "https://idp.a.example.com",
      "audience": [
        "my-service"
      ],
      "algorithms": [
        "RS256",
        "RS512"
      ],
      "allowedKids": [
        "a-2025",
        "a-2026"
      ],
      "keys": [
        {
          "kid": "a-2025",
          "file": "partnerA/2025.pem"
        },
        {
          "kid": "a-2026",
          "file": "partnerA/2026.cer"
        },
        {
          "file": "partnerA/backup.pem"
        }
      ]
    },
    {
      "name": "partnerB",
      "iss": "https://idp.b.example.com",
      "audience": [
        "my-service"
      ],
      "algorithms": [
        "ES256"
      ],
      "jwks": {
        "url": "https://idp.b.example.com/.well-known/jwks.json",
        "cacheTtlMinutes": 10,
        "refreshCooldownSeconds": 30,
        "maxStaleMinutes": 1440,
        "retryIntervalSeconds": 60,
        "connectTimeoutSeconds": 3,
        "readTimeoutSeconds": 5
      }
    },
    {
      "name": "partnerC",
      "iss": "partnerC",
      "audience": [
        "my-service"
      ],
      "algorithms": [
        "PS384"
      ],
      "allowedKids": [
        "c-1",
        "c-2"
      ],
      "keys": [
        {
          "kid": "c-1",
          "file": "partnerC/c1.pem"
        }
      ],
      "jwks": {
        "url": "https://c.example.com/jwks.json"
      }
    }
  ]
}
```

## Fields

| Field              | Required               | Description                                                                                                                                                                                                   |
|--------------------|------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `name`             | yes                    | Unique channel name, used in logs and error messages.                                                                                                                                                         |
| `iss`              | yes                    | Unique issuer value of the token `iss` claim.                                                                                                                                                                 |
| `algorithms`       | yes                    | Accepted JWS algorithms: `RS256/384/512`, `PS256/384/512`, `ES256/384/512`. `none` and `HS*` are rejected.                                                                                                    |
| `allowedKids`      | no                     | Whitelist of `kid`. No duplicated or blank items. Empty or absent means any `kid` that resolves to a key.                                                                                                     |
| `keys`             | one of `keys` / `jwks` | Static public keys. `file` is a `-----BEGIN PUBLIC KEY-----` PEM or an X.509 certificate (PEM/DER). `kid` is optional, defaults to the RFC 7638 thumbprint of the key.                                        |
| `audience`         | **yes** (REF283-16.2)  | The token `aud` must contain one of these values, otherwise it is rejected. A missing or blank value fails the loading.                                                                                       |
| `audienceRequired` | no                     | `false` explicitly opts out of `audience` (any `aud` is accepted, a warning is logged at startup). Default `true`.                                                                                            |
| `groupsClaim`      | no                     | REF283-14: claim carrying the groups, default `jwt.groupsClaim` of `AuthConfig` (`groups`). `aud` is not allowed.                                                                                             |
| `allowedGroups`    | no                     | REF283-14: token groups granted with the `groupPrefix` (default `<name>.`, e.g. `Reader` becomes `partnerA.Reader`). Groups that are neither here nor in `groupMapping` are dropped.                          |
| `groupMapping`     | no                     | REF283-14: object, token group to local group, e.g. `{"idp-admins":"Admin"}`. The local group is used as it is, without `groupPrefix`. Without `allowedGroups` and `groupMapping` the caller has no group.    |
| `groupPrefix`      | no                     | Prefix of the groups granted by `allowedGroups`. Absent: `<name>.` (then `name` must not contain `.`). `""`: no prefix (logs a warning, may collide with local groups). Not blank, and unique among channels. |
| `jwks`             | one of `keys` / `jwks` | Remote JWKS endpoint, given by exactly one of `url`, `discovery` or `discoveryUrl` (see below). All URLs must be `https`, redirects are not followed, responses are limited to 1 MB.                          |

### `jwks` source (exactly one)

| Field          | Description                                                                                                                                                               |
|----------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `url`          | The JWKS endpoint itself.                                                                                                                                                 |
| `discovery`    | `true`: OIDC discovery. Reads `<iss>/.well-known/openid-configuration` (a trailing `/` of `iss` is trimmed), then the `jwks_uri` found there. `iss` must be an https URL. |
| `discoveryUrl` | OIDC discovery with an explicit document URL, for providers whose document is not under `iss`. The channel `iss` is still the expected issuer.                            |

With discovery, the document's `issuer` must equal the channel `iss` exactly and `jwks_uri` must be `https`, otherwise the document is rejected and no keys are fetched. REF283-16.8: the `jwks_uri`
host must be the host of `iss` / `discoveryUrl`, share its registrable domain (dot-boundary suffix match), or be listed in the optional `jwks.jwksHostAllowList` (array of host names). The `jwks_uri`
is cached and discovered again after a failed fetch.

```json
"jwks": { "discovery": true }
```

### `jwks` options (all optional)

| Field                    | Default | Description                                                                                                                                   |
|--------------------------|---------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| `cacheTtlMinutes`        | 10      | The key set is refreshed after this time.                                                                                                     |
| `refreshCooldownSeconds` | 30      | Minimum time between two refreshes, also applies to refreshes triggered by an unknown `kid` (protects the endpoint from forged `kid` floods). |
| `maxStaleMinutes`        | 1440    | When a refresh fails, the cached keys stay in use for at most this long.                                                                      |
| `retryIntervalSeconds`   | 60      | Minimum time before retrying after a failed fetch.                                                                                            |
| `connectTimeoutSeconds`  | 3       | HTTP connect timeout.                                                                                                                         |
| `readTimeoutSeconds`     | 5       | HTTP read timeout.                                                                                                                            |

All numbers must be positive.

Only RSA and EC keys with a `kid` and `use` absent or `sig` are taken from a JWKS. `oct` keys, keys with private parameters and unknown curves are skipped.

## Failure behavior

- The file is validated at startup. Any error (duplicated `iss` or `name`, bad algorithm, non-https URL, no `keys` and no `jwks`, ...) fails the startup with a message naming the channel.
- A JWKS endpoint that cannot be reached at startup only logs a warning; it is retried lazily, so the service still starts.