# MultiIssuerJwtAgent：多渠道 JWT 验签

[English](0002-jwt-multi-issuer.md) | **中文**

`MultiIssuerJwtAgent` 包装在现有的 `JwtAgent`（jjwt 或 Nimbus）之外，让本服务可以验证**多个外部签发方**的
token。配置文件格式和字段说明见 [jwt-issuers-sample.md](0002-jwt-issuers-sample.md)。

## 使用方式

### 配置（推荐）

在 `AuthConfig` 里设置 `jwt.issuers.file=<渠道 JSON 路径>`，启动时自动完成包装：

1. 按 `jwt.impl` 创建 agent 并用默认密钥初始化。
2. 读取并校验渠道 JSON，用 `MultiIssuerJwtAgent.create(...)` 包装。
3. `AuthConfig` 保存该 agent，通过 `AuthConfig.cfg.getJwtAgent()` 获取。

业务代码不用改，`BootAuthenticator.parseJWT` 和 `AuthConfig.cfg.getJwtAgent().parse(token)` 自动走多渠道逻辑。签发（`sign`）照旧使用默认私钥。不配 `jwt.issuers.file` 时，行为和以前完全一样。

### 手动创建（测试或自定义启动）

```java
JwtAgent base = JwtAgentFactory.create("jjwt");
base.

init(symmetricKey, privateKeyFile, privateKeyPwd, publicKeyFile);

List<JwtIssuerConfig> configs = JwtIssuerConfigLoader.load(new File("jwt_issuers.json"));
JwtAgent agent = MultiIssuerJwtAgent.create(base, "myIssuer", configs); // 第二个参数是本服务的 jwt.issuer，可为 null

JwtAgent.

use(agent);

JwtClaims claims = agent.parse(token);
```

- 创建时会对每个 JWKS 渠道预取一次，失败只告警，之后按重试间隔再试。
- 验签失败抛 `JwtAuthException`，过期抛 `JwtExpiredException`，和普通 agent 一致。
- `delegate()` 取回被包装的原 agent。

## 好处

1. **多渠道验签**：每个签发方（`iss`）有自己的公钥或 JWKS，不用把所有对方的密钥混进默认配置。
2. **`iss` 白名单**：不在 `jwt.issuers.file` 里的 `iss` 一律拒绝，不会去验未知来源的 token。
3. **安全限制**：
    - 每个渠道限定可用的 `algorithms`，`none` 和 HS 系列被拒，防算法混淆攻击。
    - 可选 `allowedKids` 限制可用的密钥。
    - 可选 `audience` 拒绝发给其他服务的 token；`groupsClaim`、`allowedGroups` 和 `groupMapping` 决定受信任的签发方能授予哪些组（REF283-14）。
    - 算法或 `kid` 不符时先拒绝，不会触发 JWKS 请求，伪造 `kid` 也不能让服务反复访问对方的接口。
4. **密钥轮换**：用 JWKS 时，对方换密钥无需改配置或重启，遇到新 `kid` 自动刷新，有冷却时间。
   也支持 OIDC 发现（`"jwks": {"discovery": true}`）：从 `<iss>/.well-known/openid-configuration` 自动找到 JWKS 地址；文档中的 `issuer` 必须与 `iss` 完全一致，`jwks_uri` 必须是 https。
5. **容错**：JWKS 拉取失败只告警，服务仍能启动，期间继续用缓存，直到超过 `maxStaleMinutes` 才不再使用。
6. **不影响现有逻辑**：没有 `iss`，或 `iss` 等于 `jwt.issuer` 的 token 照旧走默认密钥，签发 token 也不变。
7. **与实现无关**：jjwt 和 Nimbus 都能用，是包装在上层，不改它们的代码。

## 不需要它的情况

只验自己签发的 token 时，不配 `jwt.issuers.file` 即可。