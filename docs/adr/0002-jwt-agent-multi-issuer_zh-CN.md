[English](0002-jwt-agent-multi-issuer.md) | **中文**

# ADR-0002: 用可插拔的 `JwtAgent` 取代静态 `JwtUtil`，并支持多渠道验签

- **状态 (Status):** 已采纳 (Accepted)
- **日期 (Date):** 2026-12-08
- **决策者 (Deciders):** jExpress 核心开发团队
- **替代方案 (Supersedes):** 静态 `JwtUtil`（保留并标记 `@Deprecated`，仅作参考）

## 背景与核心问题 (Context and Problem Statement)

`JwtUtil` 是写死使用 **jjwt** 的静态工具类，只有 `AuthConfig` 里的一组密钥。这带来两个实际限制：

1. **无法切换 JWT 库，也无法定制。** 应用不能改用 **Nimbus JOSE + JWT**；静态类也无法被覆盖，所以不能只替换其中一部分 JWT 逻辑（如 claim 布局、`kid` 规则、密钥处理）。
2. **只支持一个签发方。** 服务只能验证用自己配置的密钥签发的 token。要接收多个合作方的 token（各有 `iss`、密钥、算法和密钥轮换），只能把所有密钥混在一份配置里，且无法按合作方限制算法或
   `kid`。

## 最终决策 (Decision)

### 目的一：可切换的实现与自定义逻辑

用 **`JwtAgent`** 接口（`sign`、`parse`、`init`、`getKid`、密钥辅助方法）取代 `JwtUtil`，内置两个实现：

| `jwt.impl`     | 类                          | 库                                                |
|:---------------|:----------------------------|:--------------------------------------------------|
| `jjwt`（默认） | `jjwt.JwtAgentJjwtImpl`     | jjwt（`jexpress-core` 的依赖）                    |
| `nimbus`       | `nimbus.JwtAgentNimbusImpl` | Nimbus JOSE + JWT（`<optional>`，需应用自行引入） |
| 任意完整类名   | 你的类                      | 你自己的                                          |

- `JwtAgentFactory.create(impl)` 通过反射加载，未使用的实现所需的库不必在类路径上。留空表示 `jjwt`。
- `AuthConfig.cfg.getJwtAgent()` 保存由配置创建的实现（只有 `AuthConfig` 能设置，调用者不能替换）；`BootAuthenticator` 和业务代码只调用它，不关心具体实现。
- 两个实现产生相同的 **JWS**（只签名，不加密），claim 布局一致：`aud` 始终是数组，claim 顺序为 `jti, iss, sub, exp, iat, nbf, aud`，之后是自定义 claim，设置了 `kid` 时写入 `kid` 头。共享的契约测试（
  `JwtAgentContractTest`）对两者同时运行。
- **自定义**：实现 `JwtAgent`，或继承 `JwtAgentJjwtImpl` / `JwtAgentNimbusImpl` 只覆盖要改的方法（例如在 `sign` 中增加头字段，或覆盖 `generateKid`），再把 `jwt.impl` 设为完整类名。该类需要有
  public 无参构造方法。
- **每个 agent 独立的有效期检查**：最大有效期是 `JwtAgent.init(...)` 的最后一个参数，每个 agent 实例各自保存，所以同一个应用可以为多个 `AuthConfig` 使用多个 agent。每个实现类在
  `parse(...)` 中调用 `JwtClaims.check(acceptedMaxTtl)`。`MultiIssuerJwtAgent` 委托的是被包装 agent 的 `parse`，所以每个 token（包括其他签发方的）只检查一次。
- **token 最长有效期**（2.8.4 起为 `jwt.all.parse.maxTtl.minutes`，原 `jwt.parse.maxTtl.minutes`，默认 `21600` = 15 天）：解析的 token 没有 `exp`，或 `exp - iat` 超过上限（没有 `iat` 时从当前时间算起），抛出
  `JwtAuthException`；已过期的
  token 仍是
  `JwtExpiredException`。`AuthConfig` 把它传给 `JwtAgent.init(...)`；`0` 表示不检查（会打印警告）。没有 `AuthConfig`（例如单元测试）时不限制。 **不兼容变更：** 默认不再接受没有 `exp` 的
  token；`JwtAgent` 的实现类需要在 `init(...)` 接收最大有效期，并在 `parse` 中执行检查。
- `AuthConfig` 的密钥语义不变：先对称密钥，再非对称；私钥覆盖对称签名密钥，公钥（`-----BEGIN PUBLIC KEY-----` 或 X.509 证书）覆盖对称验签密钥。

#### Java 25 上的后量子签名（ML-DSA）

两个实现都能签发和验证 **ML-DSA**（FIPS 204，JOSE 算法 `ML-DSA-44`、`ML-DSA-65`、`ML-DSA-87`），且一方签发的 token 可由另一方验证。

- **提供者：** Java 24+（包括 Java 25）内置 ML-DSA（JEP 497），直接用 `KeyPairGenerator`/`KeyFactory`/`Signature` 的 `"ML-DSA"`；更低版本的 JDK 回退到 BouncyCastle。`MlDsaJwsAlgorithm`（
  `jjwt`
  包）屏蔽了这个差异，也是唯一执行签名运算的地方。
- **jjwt：** `MlDsaJwsAlgorithm` 就是 jjwt 的 `SecureDigestAlgorithm`，注册到解析器上。
- **Nimbus：** Nimbus 本身不支持 ML-DSA，所以由 `MlDsaNimbus` 为这三个算法名提供自定义的 `JWSSigner` 和 `JWSVerifier`，签名运算仍交给 `MlDsaJwsAlgorithm`。
- **算法选择：** `alg` 头始终由密钥的参数集决定（取自已加载密钥的 OID，因为从文件读入的密钥只报告 `ML-DSA`）。验签时 token 的 `alg` 必须是与密钥匹配的 ML-DSA 算法；ML-DSA 密钥不会接受
  RSA、EC 或 HMAC 的
  token，反之亦然，从而防止算法混淆。
- **`kid`：** ML-DSA 公钥的 `kid` 是 `{"alg","kty":"AKP","pub"}` JWK 成员的 SHA-256 指纹（RFC 7638 方式）。经典密钥类型下两个实现算出的 `kid` 相同；ML-DSA 的 `kid` 不保证两者一致。
- **限制：** ML-DSA 密钥用于默认密钥配置（`AuthConfig`）和 `generateKid`；多渠道目前只接受 `RS*`、`PS*`、`ES*`。ML-DSA 签名很大（ML-DSA-44 约 2.4 KB，ML-DSA-87 约 4.6 KB，再加 Base64
  开销），在对请求头大小有限制的场合
  token 可能放不下。

### 目的二：多渠道（多签发方）验签

`MultiIssuerJwtAgent` **包装**任意 `JwtAgent`，由 `jwt.issuers.file` 启用；不配置则行为完全不变。每个渠道（每个签发方一个）有自己的：

- `iss`（白名单）、允许的 `algorithms`（只允许 `RS*`、`PS*`、`ES*`，拒绝 `none` 和 `HS*`）、可选的 `allowedKids`；
- 密钥来源：本地文件（PEM 公钥或 X.509 证书）、远程 JWKS（`url`），或 **OIDC 发现**（`discovery` / `discoveryUrl`）。

规则：没有 `iss`，或 `iss` 等于 `jwt.issuer` 的 token 使用默认密钥；其他 `iss` 必须在白名单中。先检查算法和 `kid`，再查找密钥，所以伪造的 `kid` 不会触发远程请求。远程密钥会缓存，遇到未知
`kid` 时按冷却时间刷新，端点不可用时继续使用过期缓存（最长 `maxStaleMinutes`）；启动时失败只告警。所有远程地址必须是 `https`，不跟随重定向，响应上限 1 MB，发现文档中的 `issuer` 必须等于渠道的
`iss`。签发始终使用默认私钥。

**每个渠道的授权（REF283-14）。** 验签只能证明 token 是谁签发的，不能说明它在本服务里能做什么，所以每个渠道还有：

- `audience`（**必填**，REF283-16.2）：token 的 `aud` 必须包含其中一个值，否则拒绝，这样发给其他服务的 token 不能在这里重放。渠道没有 `audience` 时加载失败，除非设置
  `"audienceRequired": false`（启动时记录警告）。
- `groupsClaim`（默认 `groups`，由 `AuthConfig` 的 `jwt.groupsClaim` 设置，不能是 `aud`）：承载调用者组的 claim。`aud` 表示接收方，对其他签发方的 token **永远不会**当作组。
- `allowedGroups` / `groupMapping`：只有 `allowedGroups` 中列出的组，或经 `groupMapping`（token 中的组映射到本地组，例如 `idp-admins` 到 `Admin`
  ）映射的组才会被授予。两者都没有时，该渠道已认证的调用者没有任何组，受信任的签发方不能给自己授予
  `Admin` 等本地组。
- `groupPrefix`（默认 `<name>.`）：加在 `allowedGroups` 授予的组前面（渠道 `partnerA` 的 `Reader` 在 `roles.<role>.groups` 中是 `partnerA.Reader`），这样外部签发方的组不会与本地组或其他渠道的组重名。
  `groupMapping` 的目标值按原样使用，因为那是操作员选定的本地组。自己签发的 token 不加前缀。

这与 Spring Security 的做法一致（`JwtAuthenticationConverter` 从可配置的 claim 读取组，`aud` 只做校验，每个签发方一套配置）。
对本服务自己签发的 token，`toJwt` 只把组写入 `groups` claim（不再写 `aud`），`fromJwt` 从中读取；临时开关 `jwt.self.parse.copyAudToGroupsClaim`（2.8.4 之前叫 `jwt.copyAudToGroupsClaim`；`AuthConfig` 中设置，
`isJwtCopyAudToGroupsClaim()`，默认
`false`，只影响读取）
打开时，`fromJwt` 还会从 `aud` 读取组，这样本次改动之前签发的 token 仍然可用。只在这些 token 过期之前打开它。

文件格式和字段说明：[0002-jwt-issuers-sample.md](0002-jwt-issuers-sample.md)
。用法与好处：[0002-jwt-multi-issuer_zh-CN.md](0002-jwt-multi-issuer_zh-CN.md)（[English](0002-jwt-multi-issuer.md)）。

## 与 Spring Security 的对比

Spring Security 资源服务器（`spring-security-oauth2-resource-server`），依据其文档的理解：

| 方面                     | Spring Security                                                                                                                                                                                      | jExpress `MultiIssuerJwtAgent`                                                                                                                                                                                                                                                                                                                                                         |
|:-------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 多签发方入口             | `JwtIssuerAuthenticationManagerResolver` 加受信任签发方（列表或自定义判断）                                                                                                                          | `jwt.issuers.file`，渠道白名单                                                                                                                                                                                                                                                                                                                                                         |
| 密钥来源                 | 签发方的 OIDC 发现（`.well-known`）或 `jwk-set-uri`，按签发方懒加载                                                                                                                                  | 本地密钥文件、JWKS `url`、OIDC `discovery` / `discoveryUrl`；一个渠道可有多个来源                                                                                                                                                                                                                                                                                                      |
| 配置方式                 | Java Bean 或 `application.yml`；属性方式只对应一个签发方，多个需要写代码                                                                                                                             | 一个 JSON 文件，渠道数量不限，启动时校验，错误信息指出渠道名                                                                                                                                                                                                                                                                                                                           |
| 按签发方限定算法         | 默认 `RS256`；通过解码器构建器的 `jwsAlgorithm(...)` 修改（写代码）                                                                                                                                  | 每个渠道必填 `algorithms`，始终拒绝 `none` 和 `HS*`                                                                                                                                                                                                                                                                                                                                    |
| `kid` 限制               | 无内置（需自定义校验器）                                                                                                                                                                             | 每个渠道可选 `allowedKids`                                                                                                                                                                                                                                                                                                                                                             |
| 不走 https 的本地公钥    | 需自定义 `JwtDecoder` Bean（`withPublicKey`）                                                                                                                                                        | 声明式 `keys` 文件（PEM 或证书），每个渠道可多个                                                                                                                                                                                                                                                                                                                                       |
| 未知 `kid` 的刷新保护    | 由 Nimbus 库的缓存与限流处理                                                                                                                                                                         | 显式 `refreshCooldownSeconds`，并在任何查找前先检查算法和 `kid`                                                                                                                                                                                                                                                                                                                        |
| 签发方不可用时的过期密钥 | 取决于库的缓存行为                                                                                                                                                                                   | 显式 `maxStaleMinutes` 和 `retryIntervalSeconds`                                                                                                                                                                                                                                                                                                                                       |
| 发现文档的 `issuer` 校验 | 有，与配置的 issuer 比对                                                                                                                                                                             | 有，必须等于渠道 `iss`                                                                                                                                                                                                                                                                                                                                                                 |
| 切换 JWT 库              | 只有 Nimbus                                                                                                                                                                                          | `jjwt`、`nimbus` 或你自己的类                                                                                                                                                                                                                                                                                                                                                          |
| claim 转权限（角色）     | `JwtAuthenticationConverter` + `JwtGrantedAuthoritiesConverter`：默认读 `scope`/`scp`（前缀 `SCOPE_`），或用 `setAuthoritiesClaimName` 指定任意 claim，嵌套 claim 需自定义转换器；在 Java 代码中配置 | `BootAuthenticator.fromJwt` 生成 `User`。其他签发方的组来自渠道的 `groupsClaim`（默认 `groups`，永远不是 `aud`），用 `allowedGroups` 过滤、`groupMapping` 改名（REF283-14）。自己签发的 token 使用 `groups` claim（`jwt.self.parse.copyAudToGroupsClaim` 打开时还会读取 `aud`（只读不写），开启 `CFG_JWT_AUD_AS_CSV` 且只有一个 `aud` 时按 CSV 拆分）；要读其他 claim 就覆盖 `fromJwt` |
| 受众（`aud`）校验        | 不自动校验；需为每个解码器添加 `JwtClaimValidator` / `OAuth2TokenValidator`                                                                                                                          | 每个渠道必须配置 `audience`（REF283-16.2）；`aud` 不包含它的 token 会被拒绝（REF283-14）                                                                                                                                                                                                                                                                                               |
| 权限到访问控制           | `hasAuthority(...)`、`hasRole(...)`、`@PreAuthorize`                                                                                                                                                 | `AuthConfig` 的 `roles.<角色>.groups` / `roles.<角色>.users` 把 group 或用户映射到角色，供 `@RolesAllowed`、`@PermitAll`、`@DenyAll` 使用。`users`（按 `sub` 匹配）只对本服务签发的 token 生效，对其他签发方渠道永远不生效（REF283-16.1）                                                                                                                                              |
| 表达式授权               | `@PreAuthorize` / `@PostAuthorize` / `@PreFilter` / `@PostFilter` + SpEL，可使用方法参数、返回值和自定义 bean（数据级规则，如"只能改自己的数据"）                                                    | 不提供。`@RolesAllowed` 只判断调用者是否属于某角色，看不到参数和返回值；数据级规则写在业务代码里                                                                                                                                                                                                                                                                                       |
| 范围                     | 完整安全框架（过滤器、权限、OAuth2 流程）                                                                                                                                                            | token 层加基于角色的访问控制，接入 `BootAuthenticator`                                                                                                                                                                                                                                                                                                                                 |

Spring 的生态更丰富（OAuth2 流程、不透明 token、方法级安全表达式）。自 REF283-14 起，两者的风格接近：组来自可配置的 claim（对其他签发方永远不是 `aud`），受众只做校验，每个签发方有自己的配置。Spring
在 Java
中配置转换器，可以读取任意 claim；jExpress 在签发方文件中按渠道声明 `groupsClaim`、`allowedGroups` 和 `groupMapping`，并在 `AuthConfig` 中声明角色映射。jExpress
用广度换来声明式、文件驱动、按渠道配置的策略，无需写代码，攻击面小且易审计。本
ADR 不复制 Spring 的 API。

## 影响与权衡 (Consequences)

| 优势 (Pros)                                                                                                   | 代价 (Cons)                                                                    |
|:--------------------------------------------------------------------------------------------------------------|:-------------------------------------------------------------------------------|
| **可切换、可扩展：** 一个配置项切换 jjwt 或 Nimbus；覆盖一个类即可自定义逻辑。                                | **两个实现需要保持一致：** claim 布局和错误行为必须相同，由共享契约测试保证。  |
| **按渠道配置的多签发方验签：** 白名单、算法、`kid`、本地密钥、JWKS 或 OIDC 发现，集中在一个经过校验的文件里。 | **新增运维面：** 需要出站 HTTPS 访问签发方，并调整缓存与过期设置。             |
| **向后兼容：** 不配置 `jwt.issuers.file` 且不设置 `jwt.impl` 时，行为与之前一致。                             | **`JwtUtil` 已弃用：** 直接调用它的应用应改用 `AuthConfig.cfg.getJwtAgent()`。 |
| **安全默认值：** 外部签发方拒绝 HS 和 `none`，仅 https，响应有大小上限。                                      | **暂不支持：** JWE（加密 token）。                                             |

