[English](GUIDE.md) | **中文**

# GUIDE_zh-CN.md — jExpress Java 开发者指南（以当前代码为准）

> **读者定位**：本文件面向“使用 jExpress 开发与维护服务”的 Java 开发人员。
> `README.md` 面向 **IT 选型/治理决策人员**，不是开发实现手册。

## 1. 建议阅读顺序

1. [README.md](../README.md)：选型与治理视角
2. [CHANGES.md](CHANGES.md)：版本变化与 breaking changes
3. [ADR 索引](ADR/README.md)：关键架构决策背景
4. 本文：开发落地、配置键与运行时行为

## 2. Maven 接入（开发者常用）

### 2.1 推荐：继承 `jexpress-starter-parent`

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

### 2.2 你的项目已有企业 Parent：导入 BOM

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

### 2.3 兼容老坐标

仍可用 `org.summerboot:jexpress` 做平滑升级，但新项目建议使用 `jexpress-starter`。

### 2.4 PDF/模板能力按需引入

PDF 与模板能力已拆分到 `jexpress-pdf`（见 ADR-0001），仅在需要时增加该依赖。

## 3. 模块拓扑（ADR-0001）

| 模块                      | 作用                              |
|---------------------------|-----------------------------------|
| `jexpress-dependencies`   | 依赖 BOM                          |
| `jexpress-starter-parent` | 对外 Parent POM                   |
| `jexpress-core`           | 核心运行时（HTTP/gRPC/安全/配置） |
| `jexpress-pdf`            | 可选 PDF/模板扩展                 |
| `jexpress-starter`        | 推荐业务接入入口                  |
| `jexpress`                | 兼容旧坐标的聚合入口              |

## 4. 最小启动与生命周期

### 4.1 最小启动

```java
import org.summerboot.jexpress.boot.SummerApplication;

public class Main {
    public static void main(String[] args) {
        SummerApplication.run();
    }
}
```

### 4.2 生命周期扩展（替代旧 SummerRunner）

- 实现 `AppLifecycleListener`，或扩展 `AppLifecycleHandler`。
- 常用钩子：`initCLI`、`initAppBeforeIoC`、`initAppAfterIoC`、`beforeApplicationStart`、`onIdle`。

## 5. 启动目录与命名规则

### 5.1 启动时自动初始化

- `etc\boot.conf`（不存在则自动创建）
- `etc\master.password`（文件名可通过 boot 配置改名）

### 5.2 配置目录选择

常见用法二选一：

- `-cfgdir <path>`：显式配置目录
- `-domain <name>`：`standalone_<name>\configuration`

都不指定时使用 `.\configuration`。
日志目录与插件目录位于“配置目录的上级目录”：`log`、`plugin`（名字可改）。

### 5.3 配置文件默认命名（可在 `boot.conf` 修改）

| 配置键                   | 默认值                |
|--------------------------|-----------------------|
| `naming.file.AuthConfig` | `cfg_auth.properties` |
| `naming.file.SMTPConfig` | `cfg_smtp.properties` |
| `naming.file.NIOConfig`  | `cfg_nio.properties`  |
| `naming.file.gRPCConfig` | `cfg_grpc.properties` |

## 6. 配置模型、模板生成、热更新

### 6.1 配置模型

- 配置类继承 `BootConfig`，字段用 `@Config` 映射。
- `ConfigUtil` 负责加载、校验、热更新监控。

### 6.2 常见模板文件生成

| 文件                  | 触发条件                    |
|-----------------------|-----------------------------|
| `cfg_auth.properties` | `AuthConfig` 参与加载       |
| `cfg_smtp.properties` | `SmtpClientConfig` 参与加载 |
| `cfg_nio.properties`  | 扫描到 `@Controller`        |
| `cfg_grpc.properties` | 扫描到 `@GrpcService`       |

可通过 `-cfgdemo` 导出模板。

### 6.3 DEC/ENC 行为

- `DEC(...)`：启动/热更时会转换为 `ENC(...)`（前提已设置主密码）
- `ENC(...)`：读取时自动解密

常用 CLI：

- `-encrypt`、`-decrypt`、`-format`
- `-psv <envId>`
- `-monitorInterval <seconds>`

## 7. 密钥与证书模板（REF283-19.6）

`ApplicationUtil.createIfNotExist(...)` 对安全模板文件不再复制资源，而是调用 `TemplateKeys` 动态生成：

- `keystore.p12`
- `truststore.p12`
- `truststore_empty.p12`
- `jwt_private.key` / `jwt_public.key`
- `keystore_ml-kem-1024.p12`
- `truststore_ml-kem-1024.p12`
- `jwt_private_ml-kem-1024.key` / `jwt_public_ml-kem-1024.key`

关键行为：

- RSA keystore 生成 6 个历史兼容 alias：`server{1..3}_{2048|4096}.jexpress.org`
- 每个 RSA 证书 SAN 至少包含：`localhost`（DNS）与 `127.0.0.1`（IP）
- `truststore*.p12` 由同目录 `keystore.p12` 派生
- JWT RSA key 使用 4096 位；只缺公钥时可由私钥推导
- 口令来自 `application-test.properties` 的 `test.p12.password`
- 目标文件存在时不会被覆盖（幂等）

升级建议：历史环境若仍保留旧示例密钥，建议清理后重启，让新部署重新生成独立密钥材料。

## 8. JWT 与认证（ADR-0002）

- `jwt.impl`：`jjwt`（默认）/ `nimbus` / 自定义 `JwtAgent` 类名
- `jwt.issuers.file`：多 issuer 验证入口（按 `iss` 白名单分 channel）。未设置时，若 cfg 文件同目录下不存在 `jwt_issuers.json.sample`，会从模板资源复制一份示例（不会被当作该配置项加载）
- 按角色命名（REF284-1）：`jwt.sign.*` 针对本服务签发的 token，`jwt.self.parse.*` 针对本服务自己的 token（没有 `iss`，或 `iss` 等于 `jwt.issuer`），`jwt.all.parse.*` 针对所有被解析的 token，包括其他签发方的。
  2.8.3 的 `jwt.ttl.minutes`、`jwt.audience`、`jwt.parse.maxTtl.minutes`、`jwt.copyAudToGroupsClaim`、`jwt.filter.*` 不再被读取，且会被静默忽略（使用默认值，过滤器关闭）：请在运行 `-format` 之前把它们改名为
  `jwt.sign.ttl.minutes`、`jwt.sign.audience`、`jwt.all.parse.maxTtl.minutes`、`jwt.self.parse.copyAudToGroupsClaim`、`jwt.all.parse.filter.*`
- `jwt.sign.ttl.minutes`（默认 `1440`）：本服务签发的 token 的有效期
- `jwt.sign.audience`（CSV，为空时回退 `jwt.issuer`；两者都空会报配置错误）：`BootAuthenticator.toJwt` 写入本服务签发的每个 token 的 `aud`
- `jwt.self.parse.audience`（CSV，为空时回退 `jwt.sign.audience`）：本服务接受的 `aud`，没有 `iss` 或 `iss` 等于 `jwt.issuer` 的 token 的 `aud` 必须至少包含其中一个。只在它必须与 `jwt.sign.audience` 不同时才设置，
  例如本服务为 `orders-api` 和 `users-api` 签发 token（`jwt.sign.audience=orders-api, users-api`），而自己的 `aud` 是 `auth-service`（`jwt.self.parse.audience=auth-service`）。两者没有共同的值时启动会记录警告
  （此时本服务会拒绝自己签发的 token）。其他签发方的 token 的 `aud` 仍由 `jwt.issuers.file` 中各渠道的 `audience` 决定
- `jwt.groupsClaim` 默认 `groups`，不能用 `aud`
- `jwt.self.parse.copyAudToGroupsClaim` 仅用于迁移期兼容读取：`fromJwt` 还会从 `aud` 读取本服务自己的 token（不包括其他签发方的）的组
- `jwt.all.parse.maxTtl.minutes`（默认 `21600`）限制 token 生命周期；设为 `0` 会放宽检查并告警
- `jwt.all.parse.filter.by`：要过滤的 claim，或带前缀 `header.` 的 JOSE header 参数（`header.kid`、`header.typ`、`header.alg`，REF284-2）；为空表示不过滤，两个名单都会被忽略。token 没有该项，或是空列表时，按文本
  `null` 过滤。
  列表（`aud`、`groups`）逐个值检查，与顺序无关（REF284-3）。请求认证时（HTTP、gRPC、WebSocket）对每个被接受的 token 生效，包括本服务自己的和其他签发方的；签发 token 和注销 token 时不过滤
- `jwt.all.parse.filter.Whitelist`：整串匹配；列表至少要有一个值在白名单内，其余的值不再检查白名单（REF284-3）
- `jwt.all.parse.filter.Blacklist`：命中即拒绝（`find` 语义）；列表中任一个值命中就拒绝，包括白名单内的值（REF284-3）

### 8.1 调用方身份（REF283-V5-02）

- 本服务签发的 token：调用方按 `tenantId` + `id`（由 `jti` 解析）识别
- 外部 issuer（`jwt.issuers.file`）和 LDAP 登录的调用方 `tenantId`、`id` 都是 `0`，按 issuer + uid 识别：`Caller.getIssuer()` 是 token 的 `iss`（其他调用方为 `null`），
  所以 `User.equals/hashCode` 能区分两个 issuer 的同一个 `sub`。不要用 `id` 作为这些调用方的数据键，请用 `getIssuer()` + `getUid()`

### 8.2 登录限流（REF283-V5-03）

- 失败登录按"用户名 + 地址"和"地址"计数（地址是 TCP 对端：永远不信任 `X-Forwarded-For`，在反向代理后面就是代理的地址）。窗口内计数达到上限时锁定该 key，
  `BootController.login` 返回 `429` 和 `Retry-After`，不再访问目录服务（即使密码正确也一样，用户名不存在时返回相同）。
  每次再次锁定，锁定时间翻倍，直到上限；登录成功会清除"用户名 + 地址"的计数
- auth 配置文件第 1.4 节的键，`0` 表示关闭该限制：`login.throttle.maxFailures.perUser=5`、`login.throttle.maxFailures.perAddress=100`、`login.throttle.window.seconds=300`、
  `login.throttle.lock.seconds=60`、`login.throttle.lock.max.seconds=900`
- 失败的登录至少在 `login.failure.minDuration.milliseconds`（默认 `300`）之后才返回，所以耗时无法区分"密码错误"和"用户名不存在"
- 计数保存在本节点内存中：集群里要共享，请覆盖 `BootAuthenticator.loginThrottle()`。反向代理后面请调大"地址"上限或设为 `0`

### 8.3 LDAP 密码方案（REF283-V5-04）

- `LdapAgent.createUser/changePassword/generateSSHA` 写入 `userPassword` 的方案是每个 `LdapAgent` 实例自己的设置，目录服务必须支持：
  `PBKDF2-SHA256` / `PBKDF2-SHA512`（`{PBKDF2-SHA256}iterationssalthash`，OpenLDAP `pw-pbkdf2` 模块）或 `SSHA512` / `SSHA384` / `SSHA256`（加盐 SHA-2：389-DS、OpenDJ、OpenLDAP `pw-sha2`）
    - `new LdapAgent(cfg, baseDN, isAD, tenantGroupName, passwordAlgorithm)` 为该实例指定。没有该参数的构造函数和空值使用 `AuthConfig.DEFAULT_LDAP_PASSWORD_ALGORITHM`，
      即 `boot.conf` 的 `algorithm.PasswordDigest`（5.2 节，默认 `PBKDF2-SHA256`，启动时读取一次）
    - `LdapAgent.build()` 使用 auth cfg 文件的 `ldap.PasswordAlgorithm`（默认为空 = 使用 `boot.conf` 的值）
    - `createUser` / `changePassword` 的 `algorithm` 参数只对本次调用生效，为空则用该实例的算法。`agent.generateSSHA(password)` 使用该实例的算法，
      静态方法 `LdapAgent.generateSSHA(password, algorithm)` 使用给定的算法（为空 = `boot.conf` 的值）
- `SSHA`（SHA-1）、`SMD5`（MD5）和其他 JDK 摘要（如以前的默认值 `SHA3-256`，没有目录服务能校验它）仍可使用，并输出告警。目录中已有的哈希不会改变

### 8.4 接口访问控制（REF283-V5-D1）

- 四个注解决定谁能调用 `@Controller` 方法，可写在方法上或类上：`@RolesAllowed`（拥有其中一个角色的调用方）、`@PermitAll`（已登录且拥有任一已声明角色的调用方）、`@DenyAll`（任何人都不行：没有有效 token 返回
  401，有 token 返回 403）、
  `@Anonymous`（`org.summerboot.jexpress.annotation.rest.Anonymous`：有意公开，不需要 token）。同一个方法或同一个类上只允许其中一个，否则应用无法启动
- 方法上的注解优先于类上的注解。类上的注解对该类中没有自己注解的所有方法生效，包括继承来的方法。类级注解取控制器类自身的，没有则取最近一个带注解的父类的。
  例：类上写 `@DenyAll` 整体锁定，某个方法上写 `@RolesAllowed("Admin")` 或 `@Anonymous` 单独开放
- 方法上和类上都没有这四个注解时，方法是公开的（文档化的默认行为：不检查 token）。启动时会用一条警告列出这类方法，想公开的请标 `@Anonymous`
- `security.defaultDeny`（boot.conf 第 5.8 节，默认 `false`，启动时读取）：`true` 时，没有这四个注解的方法按 `@DenyAll` 拒绝。`BootController` 的登录、登出和一次性 token 方法已标 `@Anonymous`
  ，覆盖它们的应用要给覆盖的方法也标上。
  先给启动清单里的每个方法补上注解，再开启
- 从旧版本升级：控制器类上的 `@PermitAll`、`@DenyAll` 以前被忽略（方法是公开的），现在生效；父类控制器上的类级 `@RolesAllowed` 现在也作用于子类

## 9. HTTP/NIO 与 gRPC 边界配置

### 9.1 NIO 请求体上限

- 配置键：`nio.server.HttpObjectAggregator.maxContentLength`（默认 `65536` 字节）
- `NioServerHttpRequestHandler` 本身没有独立 payload 大小开关，它处理的是聚合后的 `FullHttpRequest`

### 9.2 文件上传链路

- 未注册上传 handler：`BootHttpFileUploadRejector` 会拒绝 multipart 上传
- 使用 `BootHttpFileUploadHandler` 时：
    - 先做 `Content-Length` 预检查
    - 再做分片累计大小检查
    - 实际阈值由业务实现 `getCallerFileUploadSizeLimit_Bytes(...)`
    - 每个 multipart 请求只返回一个响应（REF283-V5-09）：整个请求接收完后，`onFileUploaded(...)` 只为唯一的文件调用一次（`params` 包含请求中的全部属性）。
      多于一个文件：返回 `400`，不调用该方法；没有文件：返回 `400`。多个文件请分成多个请求发送。媒体类型 `multipart/form-data` 不区分大小写
- keep-alive 下每个新请求会重置 `params/caller` 状态（避免请求间串数据）

### 9.3 调用方过滤

- NIO：`nio.server.filter.CallerAddress.*`
- gRPC：`gRpc.server.CallerAddressFilter.*`
- 语义统一：白名单整串匹配、黑名单命中即拒绝

### 9.4 gRPC 消息体大小

- 服务端：`gRpc.server.channel.maxInboundMessageBytes`（不设置时使用 gRPC 默认 4MB）
- 客户端：`gRpc.client.channel.maxInboundMessageSize`（不设置时使用 gRPC 默认 4MB）

### 9.5 连接与资源限制（REF283-V5-01、REF283-V5-07、REF283-V5-08）

- 空闲连接：`nio.server.HttpIdleTimeoutSeconds`（默认 `60`，`0` 表示不关闭）关闭在该时间内没有读、没有写、也没有处理中请求的 HTTP 连接。正在处理的请求和正在发送的响应会让连接保持打开；WebSocket 连接不受影响。
  `nio.server.ReaderIdleSeconds` / `WriterIdleSeconds`（默认 `0`）是非 HTTP socket 客户端的心跳（writer idle 会写入原始文本 `ping`）
- 业务线程池队列：`nio.server.BizExecutor.QueueSize`（默认 `1000`，默认的 `VirtualThread` 模式不使用）：放不进队列的请求返回 `429`。旧版本生成的 cfg 文件里是 `2147483647`，请修改
- WebSocket 压缩：`nio.server.WebSocket.Compress.maxAllocation`（默认 `0` = 与 `nio.server.WebSocket.maxFrameSize` 相同）限制一个帧解压后的大小，更大的帧会关闭连接
- Web 资源缓存：`default.web.resource.cache.maxEntries`（boot.conf，默认 `10000`，`0` 表示不限制）；只缓存存在的文件，缓存满时新文件直接返回而不缓存

### 9.6 请求路径与查询串（REF283-D7）

- 请求路径只解码一次并检查（路径穿越、二次编码、控制字符：`400`）
- 查询串原样传递，不再做 HTML 编码。参数值是普通数据：写入 HTML 的地方再编码（如 `org.owasp.encoder.Encode.forHtml`）。格式错误的转义（`%zz`）返回 `400`

## 10. TLS/PQC 默认基线（ADR-0003）

- `ssl.Provider` 默认 `JDK`（NIO/gRPC）
- `ssl.Protocols` 默认 `TLSv1.3`（NIO/gRPC）
- `ssl.Groups` 默认包含 `X25519MLKEM768, X25519, secp256r1, secp384r1`
- `tls.RequirePostQuantumGroup=false`（默认仅告警，不强制失败）
- `algorithm.RejectLegacy=false`（默认告警，不强制失败）

注意：

- `X25519MLKEM768` 的有效协商依赖运行时 JDK（JDK 25.0.5+ 才能完整支持）
- gRPC 客户端若使用 `gRpc.client.ssl.TrustStore.Default=TrustAll`，会关闭服务端证书校验并输出安全告警

## 11. 日志与敏感信息保护（REF283-18.2）

- 配置键：`logging.http.sensitiveHeaders`
- 默认值：`Authorization, Proxy-Authorization, Cookie, Set-Cookie, X-API-KEY, X-AuthToken`
- 在 `nio.server.verbose.aspect.ReqHeader/RespHeader` 开启时，上述 header 值仍会掩码
- HTTP RPC 的响应头日志同样应用掩码
- `-debug` 模式会关闭这类脱敏保护（仅建议本地调试）

## 12. 插件扩展（External JAR）

- 插件目录：`<配置目录上级>\plugin`
- 启动时会扫描该目录中的 jar，并加入反射扫描范围
- 适用于外部扩展服务实现/配置组件装配

## 13. 升级检查清单（开发侧）

1. 旧 `SummerRunner` 逻辑迁移到 `AppLifecycleListener`/`AppLifecycleHandler`
2. 不再依赖历史示例密钥文件；检查并清理旧 `keystore/truststore/jwt` 样例文件
3. 使用 PDF 能力的服务确认已显式引入 `jexpress-pdf`（ADR-0001）
4. JWT 迁移：把 2.8.3 的键改名（`jwt.ttl.minutes`、`jwt.audience`、`jwt.parse.maxTtl.minutes`、`jwt.copyAudToGroupsClaim`、`jwt.filter.*` 改为 `jwt.sign.ttl.minutes`、`jwt.sign.audience`、
   `jwt.all.parse.maxTtl.minutes`、`jwt.self.parse.copyAudToGroupsClaim`、`jwt.all.parse.filter.*`），并关注 `jwt.impl`、`jwt.issuers.file`、`jwt.all.parse.maxTtl.minutes`（ADR-0002）
5. TLS/PQC 迁移关注 `ssl.Groups` 与 `tls.RequirePostQuantumGroup`（ADR-0003）

## 14. 常用命令

```bash
# 全量测试
mvn -o test




# 仅 core 模块
mvn -o -pl jexpress-core test




# 指定测试类
mvn -o -pl jexpress-core test -Dtest=NioServerMlKem1024Test,GrpcTlsProviderMatrixTest




# 导出配置模板（示例）
java -jar your-app.jar -cfgdemo -domain dev
```

## 15. 文档维护约定

- **代码是最终事实来源**：文档与代码冲突时，以代码行为为准。
- 行为变更时应同步更新：
    - `docs/GUIDE.md`（英文开发者手册）
    - `docs/GUIDE_zh-CN.md`（中文开发者手册）
    - `docs/CHANGES.md`（版本变化面）
    - `docs/ADR/*.md`（架构决策面，若涉及长期设计取舍）

