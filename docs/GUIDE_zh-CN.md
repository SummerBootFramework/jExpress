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

### 2.5 Netty 模块（REF284-minor8）

`jexpress-core` 依赖的是它实际用到的 Netty 模块（transport、handler、`codec-http`、`codec-stomp`、带原生库的 epoll 与 kqueue 传输、netty-tcnative），不再依赖 `netty-all`。
应用如果需要其他 Netty 模块（HTTP/2、DNS、QUIC 等），自行添加，版本取 `jexpress-dependencies` 里的 `netty.version`（BOM 里没有框架不用的模块的条目）。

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
- 热更新（REF284-NM3）：`ConfigurationMonitor` 监视配置目录。配置文件在最后一次变化之后 `default.ConfigChangeMonitor.Throttle.Milliseconds`（默认 `100`，命令行选项 `-monitorInterval` 也可设置）才重新加载，只加载一次，读到的是那时的内容：
  编辑器、`cp`、`kubectl cp` 先截断文件再写入，原先会读到空文件，第二个事件还被丢弃。变化指文件的时间或内容不同：同一次写入的第二个事件，以及重新加载自己加密 `DEC()` 口令时写文件产生的事件，不会再次加载；`touch` 会触发加载。
  `pause` 文件立即处理。重新加载或监听器（`AppLifecycleListener.onConfigChangeBefore`、`onConfigChangedAfter`）的异常会记录日志，监视线程继续运行：`onConfigChangeBefore` 抛异常会使这次重新加载失败（`onConfigChangedAfter` 收到该异常，
  配置保持原样）。只有被监视的目录不能再监视时，监视线程才结束，并记录日志。操作系统的事件溢出时，会把配置文件与已加载的版本比较
- 配置的转储（REF284-NM4）：`JExpressConfig.info()` 在启动时（`DEBUG`）、每次热更新两次（`WARN`）输出，也会发在 `AppLifecycleHandler` 的“Config Changed”邮件里。它包含配置的字段，不包含文件的原始键值
  （`BootConfig.props`：`ENC()` 密文和没有字段包装的键）、密钥库、信任库和口令：自己的配置类里这样的字段请加 `@JsonIgnore`（框架自己的由 `BootConfigInfoTest` 检查）。配置无法序列化时 `info()` 返回原因，不会让热更新失败
- 客户端配置的热更新（REF284-R3Minor2）：`HttpClientConfig` 热更新（或 `updateBuilder`）替换下来的 `HttpClient` 还会接收请求 `5` 秒，之后不再接收新请求，在途请求完成后关闭，最长 `120` 秒
  （`retireMinWait()`、`retireMaxWait()`）：请每次请求都从 `getHttpClient()` 取 client。已连接的 `GrpcClient` 用新配置重新连接，被替换的 channel 让在途调用完成（时间同上）；未连接的 client 不会被热更新连上，
  `close()` 之后不再接收热更新。两个启用负载均衡的 gRPC client 配置文件需要不同的 `gRpc.client.LoadBalancing.scheme`，相同会加载失败。`networkaddress.cache.ttl`、`networkaddress.cache.negative.ttl`、
  `jdk.httpclient.keepalive.timeout` 和 `jdk.httpclient.keepalive.timeout.h2` 由 JDK 只读一次：热更新改了它们会记录 WARN，需要重启服务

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
- `-monitorInterval <milliseconds>`：配置文件在最后一次变化之后保持安静多久才重新加载，默认 `100`（REF284-NM3：原先写的是秒，值一直是毫秒）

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

### 8.5 LDAP：目录服务器不应答时（REF284-NM1）

- `ldap.connect.timeout.seconds`（默认 `5`：TCP 连接，以及对该连接 bind 的应答）和 `ldap.read.timeout.seconds`（默认 `10`：连接建立之后一个请求的应答，搜索、用户的 bind；它同时是搜索向目录服务器要求的时间上限），`0` 表示不限制（会记一条
  SECURITY WARNING）。一次登录有四个请求（bind、两次搜索、用户的 bind）：用默认值最坏约 40 秒，`nio.server.BizExecutor.TaskTimeoutSeconds`（9.5）是整个请求的上限
- `ldap.maxConcurrent`（默认 `200`，`0` 表示不限制，会记一条 SECURITY WARNING）：同时打开的 LDAP 连接数上限，登录和你自己构建 `LdapAgent` 的代码合计。每个连接有 JNDI 的一个平台线程，目录服务器不应答时，
  每个等待它的登录都占一个。超过上限的 `LdapAgent` 立即失败，抛 `ServiceUnavailableException`（登录返回 `503` 和 `Retry-After`，服务器的其他请求不受影响）：每个 `LdapAgent` 都要关闭（try-with-resources），不关闭的连接一直占着它的许可
- 登录时对用户的查找最多向目录服务器要 10 条（`LdapAgent.LOGIN_MATCH_LIMIT`）：一个登录名匹配更多条是 `SizeLimitExceededException`，而不是以第一条登录。你自己代码里的 `query(...)`、`queryPerson(...)` 不受限制，
  `query(filter, countLimit)`、`queryPerson(key, value, countLimit)` 可以限制。一个 `LdapAgent` 只用于一次登录：`authenticateUser` 之后它的连接是以该用户绑定的

## 9. HTTP/NIO 与 gRPC 边界配置

### 9.1 NIO 请求体上限

- 配置键：`nio.server.HttpObjectAggregator.maxContentLength`（默认 `65536` 字节，`0` 表示不接受请求体，不能为负数）
- `NioServerHttpRequestHandler` 本身没有独立 payload 大小开关，它处理的是聚合后的 `FullHttpRequest`
- REF284-Minor3：请求体超过这个上限的请求，应答 `413`（错误信息里有 "HTTP content length exceeded 65536 bytes."），应答之后关闭连接。应答按顺序写出，排在这个连接上它之前的请求的响应之后：Netty 自己的聚合器
  是立刻写出 413 的，所以先发 `GET /slow`、再发一个过大请求体的 pipelining 客户端，会把 413 当成 `/slow` 的应答（`InOrderHttpObjectAggregator`）。`Expect: 100-continue` 且 `Content-Length` 超过上限的请求同样处理；
  `100 Continue` 本身仍然立刻写出（它是临时响应）。
- REF284-minor2：Netty 不接受的值会让 cfg 文件加载失败，消息里带 key 的名字（以前服务照常启动，每个连接都因 `initChannel` 抛异常被关闭）：`nio.server.httpServerCodec.MaxInitialLineLength`、`MaxHeaderSize`、
  `MaxChunkSize` 必须大于 0，`nio.server.HttpObjectAggregator.maxContentLength` 不能为负，`nio.server.socket.SO_BACKLOG` 不能为负，`SO_RCVBUF`、`SO_SNDBUF` 必须大于 0，
  `nio.server.EventLoopGroup.AcceptorSize`、`WorkerSize` 与 `nio.server.ssl.SessionTimeoutSeconds` 不能为负

### 9.2 文件上传链路

- 未注册上传 handler：`BootHttpFileUploadRejector` 会拒绝 multipart 上传
- 使用 `BootHttpFileUploadHandler` 时：
    - 先做 `Content-Length` 预检查
    - 再做分片累计大小检查
    - 实际阈值由业务实现 `getCallerFileUploadSizeLimit_Bytes(...)`
    - 每个 multipart 请求只返回一个响应（REF283-V5-09）：整个请求接收完后，`onFileUploaded(...)` 只为唯一的文件调用一次（`params` 包含请求中的全部属性）。
      多于一个文件：返回 `400`，不调用该方法；没有文件：返回 `400`。多个文件请分成多个请求发送。媒体类型 `multipart/form-data` 不区分大小写
- keep-alive 下每个新请求会重置 `params/caller` 状态（避免请求间串数据）
- REF284-M1：`authenticate`、`isValidRequestPath`、`getCallerFileUploadSizeLimit_Bytes` 和 `onFileUploaded` 由 handler 线程池（`nio.server.HandlerExecutor.Size`，默认 `64`，`0` = 事件循环）的线程调用，可以阻塞。
  `onFileUploaded` 的 `file` 是上传的临时文件，方法返回后即被删除：请在方法内移动或复制
- REF284-M8：临时目录（`nio.server.webserver.tempupload`）在服务启动时检查（目录不可用则启动失败）。`nio.server.webserver.upload.MaxAttributeBytes`（默认 `1048576`）是表单字段值的上限（`413`），
  `nio.server.webserver.upload.MaxConcurrent`（默认 `100`）是同时进行的上传数上限（`429`）；`0` 表示不限制。不是合法 multipart 的请求体返回 `400`（磁盘错误返回 `500`）；业务方法抛出异常返回 `500`；
  multipart 的 `Content-Type` 的 boundary 没有值返回 `400`
- REF284-M3：上传不会被接受在同一连接上"尚未收到响应"的请求之后（HTTP/1.1 pipelining）：上传 handler 自己应答，它的响应会先于更早发送的请求的响应。这样的上传被拒绝（没有任何内容到达 `onFileUploaded`），
  欠下的响应写完后，连接在一秒后关闭：客户端用新连接重新发送上传（RFC 7230 6.3.2）。先等响应再发送上传的客户端（浏览器、curl）不受影响
- REF284-R3Minor7：HTTP 编解码器无法解析请求头的 multipart 请求（两个不同的 `Content-Length`、`Content-Length` 与 `Transfer-Encoding` 并存等）返回 `400` 并关闭连接，不调用 `authenticate`，也不占上传名额。
  编解码器无法解析的请求体分片：返回 `400` 并关闭连接，不调用 `onFileUploaded`
- REF284-R3Minor7：`nio.server.webserver.upload.MaxConcurrentPerCaller`（默认 `10`，`0` 表示不限制）是单个调用方（tenant 加 uid，即 `authenticate` 返回的 caller；可覆盖 `callerKey(Caller)`）同时进行的上传数上限，
  包含在 `MaxConcurrent` 之内，超过返回 `429`。用同一凭据并发上传大量文件的集成方需要调大它
- REF284-R3Minor7：在读取请求体之前就被拒绝的上传（预检查的 `400`、`401`、`413`、`429`、`500`）响应带 `Connection: close`，之后不再从该连接读取任何内容，并在响应写出一秒后关闭连接
  （客户端还在发送请求体，立即关闭可能在客户端读到响应之前就重置连接）

### 9.3 调用方过滤

- NIO：`nio.server.filter.CallerAddress.*`
- gRPC：`gRpc.server.filter.CallerAddress.*`
- REF284-R3Minor4：白名单和黑名单的每个条目只属于下面一种，也只按这一种方式比较：
  - IP 地址（`10.0.0.5`、`2001:db8::1`、`[::1]`、`fe80::1%eth0`）：连接的地址就是这个地址；IPv6 不论写法、不含 scope，`::ffff:a.b.c.d` 视为其 IPv4 地址。黑名单写 `1.2.3.4` 只拦这一个地址（不会拦 `11.2.3.4`）
  - CIDR 网段（`10.0.0.0/8`、`192.168.1.0/24`、`2001:db8::/32`）
  - 主机名（`api.example.com`）：调用方的名字，不区分大小写。需要把 `*.filter.CallerAddress.option` 设为 `HostName`、`AddrHostName` 或 `CanonicalHostName`（DNS 查询）
  - `regex:<正则>`：正则必须匹配 option 给出的整段地址文本（`HostAddress`：`10.0.0.5`；IPv6 为完整形式 `2001:db8:0:0:0:0:0:1`），黑白名单相同；要匹配一部分，在配置文件里写 `regex:.*\\.example\\.com`。
    条目之间用逗号分隔，正则里不能有逗号

  条目在加载配置时解析（日志按类型列出），其它写法会让启动失败，报错里给出改法：`1.2.3.*` 应写成 `1.2.3.0/24`，`192\\.168\\.1\\..*` 应写成 `192.168.1.0/24` 或 `regex:192\\.168\\.1\\..*`。
  黑名单任一条目命中就拒绝；白名单非空且没有条目命中，也拒绝
- 地址和网段条目在接受连接时（TLS 握手之前，NIO）就生效，与 option 无关；主机名和正则条目也一样，除非 option 需要 DNS 查询，这时在处理请求时才比较（查询会阻塞事件循环）。
  请求过滤（`nio.server.filter.Request.*`）和 JWT 过滤仍按原来的正则规则（REF283-19.3）

### 9.4 gRPC 消息体大小

- 服务端：`gRpc.server.channel.maxInboundMessageBytes`（不设置时使用 gRPC 默认 4MB）
- 客户端：`gRpc.client.channel.maxInboundMessageSize`（不设置时使用 gRPC 默认 4MB）
- 调用报告（REF284-NC4）：`gRpc.server.log.maxBodyChars`（默认 `8192`）是调用报告（调用结束时写出，`GrpcServerCallListener` 的 logger 为 `INFO` 时）最多保留的请求消息文本的字符数，响应消息同样。
  一条消息要么完整记录，要么不记录：第一条放不下的请求消息及其后的消息都不记录，报告会写明省略了多少条消息和多少字节（报告里的大小是 protobuf 消息的字节数）；有多条响应消息的调用只记录最后一条。
  `0` 表示不记录任何消息，仍然计数；大于 `65536` 的值会记一条 SECURITY WARNING。同时运行的调用能占用的内存是它们的个数（`gRpc.server.BizExecutor.MaxSize`）x 2 x 这个值（不会结束的
  客户端流调用以前会保留它所有消息的文本），所以它不是用来记录整条大消息的：单条消息的上限是 `gRpc.server.channel.maxInboundMessageBytes`。

### 9.5 连接与资源限制（REF283-V5-01、REF283-V5-07、REF283-V5-08、REF284-C2、REF284-C3、REF284-M1、REF284-M2、REF284-M3、REF284-M6、REF284-M7、REF284-minor4、REF284-minor5）

- 空闲连接：`nio.server.HttpIdleTimeoutSeconds`（默认 `60`，`0` 表示不关闭）关闭在该时间内没有读、没有写、也没有处理中请求的 HTTP 连接。正在处理的请求和正在发送的响应会让连接保持打开；WebSocket 连接不受影响。
  `nio.server.ReaderIdleSeconds` / `WriterIdleSeconds`（默认 `0`）是非 HTTP socket 客户端的心跳（writer idle 会写入原始文本 `ping`）
- 业务线程池队列：`nio.server.BizExecutor.QueueSize`（默认 `1000`，只用于 `CPU`、`IO`、`Mixed` 模式，默认的 `VirtualThread` 模式不使用）：放不进队列的请求返回 `429`。旧版本生成的 cfg 文件里是 `2147483647`，请修改
- 业务线程池上限（REF284-C2、REF284-4）：默认的 `VirtualThread` 模式下每个请求一个虚拟线程，不做池化，用一个 `Semaphore` 限制同时运行的个数：`nio.server.BizExecutor.CoreSize` 与 `nio.server.BizExecutor.MaxSize` 中较大的一个
  （两者都是 `0`，或 cfg 里没有这两个 key，= `10000`）。该模式不使用 `QueueSize`、`KeepAliveSeconds`、`prestartAllCoreThreads`、`allowCoreThreadTimeOut`。超过上限的请求立即返回 `429`（事件循环用非阻塞的 `tryAcquire()` 取许可，从不等待，
  也不为该请求创建线程，请求体甚至不会被解码），响应带 `Content-Length`、`Content-Type` 和 `Retry-After`（`nio.server.BizExecutor.RejectedRetryAfterSeconds`，默认 `1`，`0` 表示不带）。`429` 之后连接保持打开，除非请求本身不是 keep-alive，
  或设置了 `nio.server.BizExecutor.RejectedCloseConnection=true`（过载保护：客户端必须重新连接）。gRPC 服务端相同，键也相同：`gRpc.server.BizExecutor.MaxSize`（其他模式的 `gRpc.server.BizExecutor.QueueSize` 默认 `1000`）；超限的 gRPC 调用立即被重置，
  客户端得到状态 `INTERNAL`。被拒绝请求的日志每秒最多一行。代码里用 `BootConfig.buildExecutor(...)` 构建这些执行器（`BoundedVirtualThreadExecutor`），用 `ExecutorStatus.of(executor)` 读取它们的指标
- 业务线程池，任务的时间（REF284-NM1）：任务返回时才归还许可，所以永不返回的调用（不应答的依赖：LDAP、数据库、没设超时的 HTTP 服务）会一直占着许可，所有许可都被占住后，每个请求都返回 `429`。`nio.server.BizExecutor.TaskTimeoutSeconds`
  （默认 `120`，`0` 表示不限制并记一条 SECURITY WARNING，只用于 `VirtualThread` 模式）是一个请求最长的处理时间：运行更久的请求，它的线程会被中断（任务不结束就每秒再中断一次），等待 socket、sleep、锁或 `Future` 的调用因此被放开，
  同时记日志（每秒一条 WARN，带线程的堆栈），任务以异常结束时返回 `504 Gateway Timeout`（错误 `SERVICE_TIMEOUT`，不发告警邮件）；正常结束的请求保留它的响应。从不检查中断的代码（循环）仍占着许可。
  有真正更慢的请求（报表）的服务请调大它。`gRpc.server.BizExecutor.TaskTimeoutSeconds` 是 gRPC 服务端的同一设置，调用以 `DEADLINE_EXCEEDED` 关闭；它的任务是执行器为一个调用运行的内容（一个调用依次运行的回调），
  消息总在排队的流是一个很长的任务。代码里：`BoundedVirtualThreadExecutor.setTaskTimeout(...)`、`isCurrentTaskTimedOut()`、`getTimedOutCount()`；`nio.server.BizExecutor.bizTimeoutWarnThresholdMs` 只提高慢请求日志的级别
- 连接数（REF284-M2）：`nio.server.MaxConnections`（默认 `10000`，`0` 表示不限制）是服务端同时打开的连接数上限，`nio.server.MaxConnectionsPerAddress`（默认 `0` 表示不限制；IPv6 客户端按 /64 网段计）是单个客户端地址的上限。
  超过上限的连接，以及被 `nio.server.filter.CallerAddress.*` 拒绝的地址（地址和网段条目；主机名和正则条目在 option 不需要 DNS 查询时，REF284-R3Minor4），在 TLS 握手之前就被关闭。客户端直连服务时设置 `MaxConnectionsPerAddress`；在负载均衡或 NAT 后面保持 `0`（所有连接都是它的地址）。
  TLS 握手由独立线程计算（`nio.server.ssl.HandshakeExecutor.Size`，`0` = 处理器数的一半），不再占用事件循环；`nio.server.ssl.HandshakeTimeoutSeconds`（默认 `10`）现在真正生效
- 慢速发送（REF283-V6-04、REF284-R3Minor7）：请求从第一个字节起有 `nio.server.HttpRequestReadTimeoutSeconds`（默认 `30`，`0` 表示不限制）的时间，每收到 `nio.server.HttpRequestReadMinBytesPerSecond`（默认 `1024`）
  字节延长一秒：先按请求头的字节计，再按请求体的内容计。分块请求体的块长度、块扩展和 trailer，以及编解码器在无法解析的请求之后丢弃的字节，都不延长时间
- 慢读客户端（REF284-C3）：客户端没有取走服务端写给它的数据时，先有 `nio.server.ResponseWriteTimeoutSeconds`（默认 `30`，`0` 表示不限制）的宽限时间（一次），之后每秒至少要取走 `nio.server.ResponseWriteMinBytesPerSecond`（默认 `10240`）字节，与响应大小无关：
  读得更慢的客户端会被关闭，什么都不读的客户端在 30 秒后被关闭（速度设为 `0` 表示没有最低速度，每次写入各有 30 秒）；也适用于 WebSocket 消息。
  待写数据超过 `nio.server.socket.WRITE_BUFFER_HIGH_WATER_MARK`（默认 `131072`）时 `Channel.isWritable()` 为 false，低于 `WRITE_BUFFER_LOW_WATER_MARK`（默认 `32768`）后恢复：主动推送消息的 handler（WebSocket）写入前必须检查它，
  写给不读取数据的客户端的消息会一直留在服务端内存里
- Pipelining（REF284-M3）：一个连接一次只处理一个请求，按请求顺序响应；客户端在收到前一个响应之前发送的请求会排队等待，最多 `nio.server.HttpPipeliningMaxQueued`（默认 `16`）个，发送更多的客户端会被关闭。排在未应答请求之后的上传会被拒绝（见 9.2）
- WebSocket 压缩：`nio.server.WebSocket.Compress.maxAllocation`（默认 `0` = 与 `nio.server.WebSocket.maxFrameSize` 相同）限制一个帧解压后的大小，更大的帧会关闭连接
- WebSocket 连接（REF284-M6）：`nio.server.WebSocket.IdleTimeoutSeconds`（默认 `120`，`0` 表示不检测）：安静的连接在一半时间后由服务端发 Ping，在该时间内什么都没读到（包括对端自动回复的 Pong）就以 `1001` 关闭。
  `nio.server.WebSocket.MaxLifetimeSeconds`（默认 `0` = 不限制）关闭存活超过该时间的连接，客户端用新的一次性 token 重连，应用会重新认证调用方。`nio.server.WebSocket.MaxConnectionsPerUser`（默认 `20`，`0` = 不限制）
  是同一调用方的连接数上限，超出的握手返回 `429`。对端分片发送的消息（Continuation 帧）对 STOMP handler 是同一个 STOMP 帧，对 `WebSocketFrame` handler 是一个 `TextWebSocketFrame` 或 `BinaryWebSocketFrame`
  （大小受 `nio.server.WebSocket.maxFrameSize` 限制，更大的消息会向 handler 抛出 `TooLongFrameException`）
- handler 线程池（REF284-M1）：上传 handler 和 `@Service(type = Business)` handler 在 `nio.server.HandlerExecutor.Size`（默认 `64`，`0` = 事件循环）个线程池上运行；框架自己的 handler、ping handler 和 WebSocket handler 仍在事件循环上。
- 应用的 handler（REF284-Minor7）：是 Guice 单例的 handler（`@Service(binding = ChannelHandler.class)` 的类上有 `@Singleton`，不论 `type`）必须加 `@ChannelHandler.Sharable`：同一个实例会被加到每个连接的 pipeline，
  而 Netty 从第二个连接起就拒绝不是 sharable 的 handler。现在服务启动时就失败（消息里有 handler 的名字、类和类型），而不是只服务第一个连接。不是单例的 handler 每个连接新建一个，不检查，也不会在启动时创建。
  线程池积压超过 128 个任务的连接会暂停读取，直到追上
- 异常（REF284-M7）：没有 handler 处理的异常会关闭连接；对端已断开（`IOException`）只记 debug，其他异常每秒最多一行 warn，不带堆栈（debug 级别或 `-debug` 时带堆栈）。结束连接的响应（解码失败的请求、
  `Connection: close`、正在关闭的服务）带有 `Connection: close`
- 应答失败（REF284-R3M5）：服务或其应答失败的请求（包括 `Error`：`StackOverflowError`、`NoClassDefFoundError`、`AssertionError`）以其错误应答（`500`；超过 `nio.server.BizExecutor.TaskTimeoutSeconds` 时为 `504`），
  服务已设置的应答内容（文本、data、文件）不会发出。错误应答本身也失败时（应用的 `beforeSendingError`、错误的序列化、`ResponseEncoder` 抛异常），发送最后兜底应答：错误的状态码、固定正文
  `{"ref":"…","errors":[{"errorDesc":"Internal Server Error"}]}`（不执行应用代码，不调用 `beforeSendingError`）、`Connection: close`，然后关闭连接；排在它后面的 pipelining 请求不再处理（由客户端重发）。
  这个失败记一条 ERROR 日志（每秒最多一条），并以 memo `lastResort` 写入该请求的报告。`OutOfMemoryError` 先应答，再交给线程的未捕获异常处理器
- Web 资源缓存：`default.web.resource.cache.maxEntries`（boot.conf，默认 `10000`，`0` 表示不限制）；只缓存存在的文件，缓存满时新文件直接返回而不缓存
- 下载（REF284-minor4）：文件（`sendFile`）和 `byte[]`（`sendData`）的响应带有服务的默认响应头，keep-alive 请求的连接在下载之后保持打开（以前每次下载后都关闭）；传输失败会关闭连接。
  `byte[]`（`SessionContext.response(byte[])` 或 JAX-RS 方法的返回值）使用在 context 上设置的内容类型（`contentType(...)`，未设置时为 `application/octet-stream`，REF284-R3Minor6）；
  作为附件下载，文件名由 `downloadFleName(...)` 指定（未指定时为请求的 reference），事先设置 `downloadMode(false)` 时直接显示
- 端口共享（REF284-minor5）：`nio.server.socket.SO_REUSEPORT`（默认 `false`，仅 Linux 的 epoll）。`false` 时在同一地址和端口上启动第二个实例会因地址已被占用而失败；`true` 时多个进程可以监听同一端口，
  内核在它们之间分配新连接，新版本可以在旧版本停止之前启动；所有进程都要设置它，而误启动的第二个实例此时会悄悄分走一部分流量

### 9.5.1 优雅停机（REF284-M5、REF284-R3M1、REF284-R3M4）

- JVM 被要求停止时（SIGTERM、Ctrl+C、`System.exit`），唯一的钩子 `ShutdownHook.jExpress`（`ShutdownCoordinator`）按阶段依次执行：
  1. HTTP 的 ping 返回 `503`，gRPC 的 ping（方法名以 `/ping` 结尾）返回 `UNAVAILABLE`（负载均衡摘除实例），HTTP 响应带 `Connection: close`，调度器不再触发新任务，配置文件监视器停止
  2. 服务在 `shutdown.DelaySeconds`（boot.conf，默认 `0`；设为略大于负载均衡健康检查间隔，如 `5`）内继续服务
  3. 所有服务同时停止监听并处理完进行中的请求，最多 `shutdown.TimeoutSeconds`（boot.conf，默认 `30`，`0` = 不等待）：没有处理中请求的 HTTP 连接立即关闭，其余在请求的应答写出后关闭（REF284-R3Minor9；
     WebSocket 收到 `1001`）；到时仍未完成的 gRPC 调用被取消。正在运行的定时任务也会被等待
  4. `AppLifecycleListener.onApplicationStop`，然后是 BackOffice 线程池、HTTP 和 gRPC 客户端、各配置持有的资源（JPA、Redis、线程池）、健康监视器和 JMX，最后是 Log4j
- 某阶段超时未完成则不再等待，直接进入下一阶段：JVM 最迟在 `DelaySeconds + TimeoutSeconds + 55` 秒后退出，全部正常结束时只需几秒。Kubernetes 中请让 `terminationGracePeriodSeconds` 大于
  `DelaySeconds + TimeoutSeconds + 15`（其默认值 `30` 等于 `TimeoutSeconds` 的默认值）
- 应用可用 `ShutdownCoordinator.JVM.register(phase, name, task)` 在某个阶段释放自己的资源（自己注册的 JVM 钩子会与上述过程同时运行）。`NioServer.shutdown()`、`GrpcServer.shutdown()` 和
  `SummerApplication.shutdown()` 只停止服务（时间相同，gRPC 不等待延迟），之后可以再次启动。调用线程被中断不会提前结束排空，排空结束后恢复中断标志（REF284-R3Minor9）
- 框架关闭 Log4j 自带的关闭钩子（`log4j2.shutdownHookEnabled=false`，命令行已设置时不覆盖），停机过程中的日志不会丢失。若 Log4j 在框架之前已初始化（主类中有静态 `Logger`），会记录 WARN，提示在命令行加上
  `-Dlog4j2.shutdownHookEnabled=false`

### 9.5.2 gRPC 传输层限制（REF284-NM5）

REST 端口有连接数上限、握手时间、空闲时间和读写时间限制（9.5）；gRPC 服务端有 Netty builder 的这些选项，但原先全部关闭。键是 `gRpc.server.channel.*`，服务启动时应用（修改后需要重启），`0` = 关闭（记录 SECURITY WARNING），
gRPC 会拒绝的值会让加载失败：

| 键                                                    | 默认值  | 限制什么                                                                                                                                                  |
|-------------------------------------------------------|---------|-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| `gRpc.server.channel.maxConcurrentCallsPerConnection` | `100`   | 一个连接上同时进行中的调用数（HTTP/2 `MAX_CONCURRENT_STREAMS`），客户端等待空位。不限制时一个连接就能占满线程池的全部名额（`gRpc.server.BizExecutor.MaxSize`） |
| `gRpc.server.channel.maxRstFrames`                    | `1000`  | 一个连接在 `gRpc.server.channel.maxRstWindowSeconds`（默认 `30`）内发送的 `RST_STREAM` 帧数，超过则关闭该连接：HTTP/2 rapid reset（CVE-2023-44487）          |
| `gRpc.server.channel.handshakeTimeoutSeconds`         | `10`    | TLS 握手和 HTTP/2 协商的时间（原先是 `120`），留空 = gRPC 默认值                                                                                          |
| `gRpc.server.channel.maxConnectionIdleSeconds`        | `300`   | 连接上没有调用的时间（从连接建立或最后一次调用结束算起），到时发 `GOAWAY`，客户端需要时重新连接（原先永不关闭）                                           |

- 客户端取消调用（超时）时会发送 `RST_STREAM`，所以为许多客户端服务的连接（代理）若超时很多，可能达到 `maxRstFrames`：连接连同其上的调用被关闭，客户端收到 `GOAWAY`（`ENHANCE_YOUR_CALM`，`too_many_rststreams`）。这类连接请调大它
- 连接数没有 gRPC builder 选项（`ServerTransportFilter` 只能看到连接，不能拒绝）。请在负载均衡、`iptables connlimit` 或文件描述符上限处限制，并保持 `maxConnectionIdleSeconds` 和握手时间较短
- 调用数限制和 `RST_STREAM` 限制是 `grpc-netty-shaded` 的 Netty builder 的选项；其他 builder 会记录 WARN，说明未应用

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
- gRPC 服务端没有密钥库（没有设置 `gRpc.server.ssl.KeyStore`）就以明文监听：调用、消息和 metadata 里的令牌都不加密。创建服务时会输出带监听地址的 SECURITY WARNING（REF284-Minor7）；有密钥库的服务不输出。

## 11. 日志与敏感信息保护（REF283-18.2）

- 配置键：`logging.http.sensitiveHeaders`
- 默认值：`Authorization, Proxy-Authorization, Cookie, Set-Cookie, X-API-KEY, X-AuthToken`
- 在 `nio.server.verbose.aspect.ReqHeader/RespHeader` 开启时，上述 header 值仍会掩码
- HTTP RPC 的响应头日志同样应用掩码
- `-debug` 模式会关闭这类脱敏保护（仅建议本地调试）
- 数据字段（REF284-Minor2）：`@Log(maskDataFields = ...)` 会掩码 JSON 字符串字段的整个值，值里有引号或反斜杠也一样；既掩码 JSON 原文（响应体），也掩码日志里的请求体（它放进报告前经过
  `SecurityUtil.sanitizeCRLF` 转义）。以前掩码在第一个引号处就停了，值的其余部分被写进日志。没有闭合的值（不是合法 JSON 的请求体）在日志里掩码到所在行的末尾。
- REF284-R3Minor3：DEBUG 级别下，请求体只出现在请求报告里（遵守 `@Log` 和掩码），`NioHttpUtil` 不再单独打印。Netty 的 `LoggingHandler` 在它的 logger（`io.netty.handler.logging.LoggingHandler`，
  或根 logger）为 `DEBUG` 时加入 HTTP 服务的 pipeline，只记录连接事件和收发的字节数（如 `READ: 512B`），不记录内容。它位于 TLS 之后，内容就是明文的请求和响应（`Authorization` 头、cookie、口令）。
- Log4j 由框架在加载 `etc/boot.conf` 之后用配置目录里的 `log4j2.xml` 初始化（REF284-logging）。加载 boot 配置或其他配置时用到的类，不能在这之前用静态初始化块创建 Log4j `Logger`，也不能打日志，
  否则 Log4j 会用默认配置启动，应用就没有日志了。请用 `org.summerboot.jexpress.boot.config.DeferredLog`（REF283-17），消息会在日志初始化之后输出。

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

