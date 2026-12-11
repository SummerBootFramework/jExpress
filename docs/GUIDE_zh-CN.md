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
- `jwt.audience` 为空时回退 `jwt.issuer`；两者都空会报配置错误
- `jwt.groupsClaim` 默认 `groups`，不能用 `aud`
- `jwt.copyAudToGroupsClaim` 仅用于迁移期兼容读取
- `jwt.parse.maxTtl.minutes`（默认 `21600`）限制 token 生命周期；设为 `0` 会放宽检查并告警
- `jwt.filter.Whitelist`：整串匹配
- `jwt.filter.Blacklist`：命中即拒绝（`find` 语义）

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
- keep-alive 下每个新请求会重置 `params/caller` 状态（避免请求间串数据）

### 9.3 调用方过滤

- NIO：`nio.server.filter.CallerAddress.*`
- gRPC：`gRpc.server.CallerAddressFilter.*`
- 语义统一：白名单整串匹配、黑名单命中即拒绝

### 9.4 gRPC 消息体大小

- 服务端：`gRpc.server.channel.maxInboundMessageBytes`（不设置时使用 gRPC 默认 4MB）
- 客户端：`gRpc.client.channel.maxInboundMessageSize`（不设置时使用 gRPC 默认 4MB）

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
4. JWT 迁移关注 `jwt.impl`、`jwt.issuers.file`、`jwt.parse.maxTtl.minutes`（ADR-0002）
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

