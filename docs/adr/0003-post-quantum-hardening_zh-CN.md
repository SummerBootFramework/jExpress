[English](0003-post-quantum-hardening.md) | **中文**

# ADR-0003: TLS、密钥处理与数据加密的后量子加固（REF283-3 至 REF283-6）

- **状态 (Status):** 已采纳 (Accepted)
- **日期 (Date):** 2026-12-08
- **决策者 (Deciders):** jExpress 核心团队
- **替代方案 (Supersedes):** `2.8.2 及更早版本` 仅经典算法的 TLS 与加密默认值（RSA、允许 TLSv1.2、静默容忍 SHA-1/CBC/PKCS#1）

## 背景与核心问题 (Context and Problem Statement)

今天被记录的流量和密文，可以先存下来，等量子计算机出现后再解密（"先收集，后解密"，harvest now, decrypt later）。jExpress 保护这类数据的四个位置，在本次改动前都是经典算法（RSA / ECDH /
ECDSA）：

1. **TLS 密钥交换**：HTTP 服务端、gRPC 服务端/客户端、HTTP 客户端、MQTT 客户端、LDAP 客户端。
2. **协议与密码套件策略**：默认允许 TLSv1.2，而 TLSv1.2 无法协商后量子混合密钥交换，对端可以降级到它。
3. **密钥、证书与签名**（JWT、数据签名）和**数据加密**（`EncryptionUtil`，非对称默认 `RSA`）。
4. **缺乏可见性**：应用不报告实际使用的密钥交换、协议、算法和密钥强度，弱配置可能长期无人发现。

改动分四步交付（REF283-3 至 REF283-6），目标和配置项相同，所以在此一起决策。

## 决策 (Decision)

### REF283-3：安全补丁，JDK 25.0.5+ 与加固的 TLS 基线

- **运行时要求 JDK 25.0.5+**（已在 Eclipse Temurin 25.0.5+ 测试），该版本支持混合 TLS 组 `X25519MLKEM768`（ML-KEM-768 + X25519）。
- **`ssl.Groups`**（按优先级排序的 CSV，默认 `X25519MLKEM768, X25519, secp256r1, secp384r1`）由所有 TLS 组件应用。第一个是后量子混合组，其余经典组是不支持 ML-KEM
  的对端的回退（兼容模式）。`ssl.Groups=X25519MLKEM768` 为严格模式。
- **P0，密码套件与信任基线**：`SecurityUtil.CIPHER_SUITES` 只保留 TLS 1.3 套件和 TLS 1.2 具备前向保密的 AEAD 套件（不含 NULL、匿名、静态 RSA 密钥交换、CBC、DSS）。它是 NIO 服务端、gRPC
  服务端/客户端、HTTP 客户端、MQTT 客户端和 LDAP 客户端 `ssl.CipherSuites` 的缺省值（REF283-11；此前该列表只有定义、从未生效）。不安全的"全部信任"
  TrustManager 标记为 `@Deprecated`，"全部放行"的主机名校验器不再使用。TLS session 超时可配置。
- **P1，命名组的传递**：`SslUtil.buildNamedGroupsParameters` 和 `SslConnectionFactory` 把组配置传到 socket；NIO 服务端、gRPC 和各客户端都使用。新增后量子信封加密 `PqcKemUtil`
  （ML-KEM，FIPS
  203，配合 AES-256-GCM）。

### REF283-4：让降级可观测

`NioChannelInitializer` 增加握手完成监听器，记录每个协商到 **TLS 1.2 或更低版本**的对端。这类会话无法使用混合密钥交换，日志能告诉运维哪些客户端阻碍了"只用 TLSv1.3"。

### REF283-5：安全默认值、ML-DSA 密钥与一致的 TLS

| 方面            | 决策                                                                                                                                                                                                                                                 |
|:----------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 协议            | `ssl.Protocols` 默认只有 **`TLSv1.3`**（NIO 服务端、gRPC）；要兼容旧对端，设置 `ssl.Protocols=TLSv1.2, TLSv1.3`。                                                                                                                                    |
| Provider        | `ssl.Provider` 默认从 `OPENSSL` 改为 **`JDK`**（无原生代码，随 JDK 打补丁）。`OPENSSL` 仍可选；未装 `netty-tcnative` 却请求它时**快速失败**，不再静默降级。                                                                                          |
| 各处应用 groups | `ssl.Groups` 应用于 NIO 服务端（两种 provider）、gRPC 服务端/客户端（JDK provider 用 `DelegatingSslContext`）、`HttpClient`（`SSLContext`/`SSLEngine` 包装，因为 `java.net.http.HttpClient` 会丢弃命名组）、MQTT 和 LDAP（新增 `ldap.ssl.Groups`）。 |
| 启动保护        | `tls.RequirePostQuantumGroup`（默认 `false`）：为 `true` 时，若 JDK-TLS 组件上 `X25519MLKEM768` 未生效则启动失败。                                                                                                                                   |
| 遗留算法        | `algorithm.RejectLegacy`（默认 `false`）把遗留算法警告变成配置错误（见 REF283-6）。                                                                                                                                                                  |
| 密钥强度        | RSA < 3072 位或 EC < 384 位记 WARN；其他经典密钥记 INFO，说明其易受量子攻击。TrustManager 使用 `PKIX`，KeyManager 使用默认算法而不是 `SunX509`。                                                                                                     |
| 非对称默认值    | `algorithm.Asymmetric` 从 `RSA` 改为 **`ML-KEM-1024`**。它只是回退值：加载已有密钥文件时算法从密钥本身识别。                                                                                                                                         |
| 数据信封        | `PqcKemUtil`：ML-KEM-1024 + AES-256-GCM，混合 ML-KEM + X25519（`encryptHybrid`），发送方认证（`encryptAndSign`，支持 ML-DSA、EdDSA、ECDSA）。                                                                                                        |
| JWT 签名        | 通过 `MlDsaJwsAlgorithm` 支持 ML-DSA-44/65/87（FIPS 204），见 [ADR-0002](0002-jwt-agent-multi-issuer_zh-CN.md)。`jwt.asymmetric.ParsingKeyFile` 也接受 keystore（`ParsingKeyPwd`、`ParsingKeyAlias`）。                                              |
| 共享 provider   | 一个延迟创建的 BouncyCastle provider（`BcProvider`）供 `EncryptionUtil`、`PqcKemUtil` 和 ML-DSA 使用；JDK < 24 时它是 ML-KEM/ML-DSA 的回退。                                                                                                         |
| 其他修复        | 修正 `generateKeyPair` 的 `EDSA` 拼写，拒绝 `DSA`，不支持的 EC 位数抛异常而不是回退 P-256，混合解密用常量时间比较摘要，gRPC 支持 `ssl.Provider=JDK`（ALPN 配置随 provider 变化）。                                                                   |

### REF283-6：让真实状态可见，去掉猜测

- **有效 groups 日志**：`SslUtil.logEffectiveGroups` 对每个组件（HTTP 服务端、HTTP/MQTT/LDAP/gRPC 客户端）探测一次当前 JDK，记录配置的与实际生效的组；当 `X25519MLKEM768` 不可用（JDK 低于
  25.0.5）或未被 `ssl.Groups` 启用时告警。Java 和 Netty 不暴露协商出的组，所以握手日志只显示 provider、协议和密码套件；要确认组，请从客户端验证（
  `openssl s_client -groups X25519MLKEM768`）。
- **遗留算法清单**：`BackOffice.findLegacyCrypto` 在启动时以 `SECURITY WARNING` 报告 MD5/SHA-1 摘要、DES/3DES/Blowfish/RC4/RC2、ECB/CBC 模式、RSA `PKCS1Padding` 或 SHA-1
  OAEP、`PBKDF2WithHmacSHA1`。这不是量子问题，但属于同一套密码学卫生；`algorithm.RejectLegacy=true` 使其成为致命错误。
- **密钥算法自动识别**：`EncryptorUtil.loadPublicKey/loadPrivateKey` 根据密钥的 OID 识别 RSA、EC、Ed25519、ML-KEM、ML-DSA（`detectKeyAlgorithm`），密钥文件不再需要
  `algorithm.Asymmetric`。`loadPublicKey(PKCS12|JKS, ...)` 可从真实 keystore 读取证书公钥。
- **优先使用原生 provider**：优先用 JDK 24+ 的 ML-KEM/ML-DSA，BouncyCastle 作为回退。从文件读取的密钥只报告 `ML-KEM`/`ML-DSA`，所以参数集取自密钥 OID，必要时重新导入 BouncyCastle。两种
  provider
  之间的信封和签名可互通。
- **更强的信封**：ML-KEM 共享密钥先经 HKDF-SHA256（salt = 头部）再作为 AES 密钥（信封 VERSION 2，VERSION 1 仍可解密）；`encryptAndSign` / `decryptAndVerify` 把双方公钥的 SHA-256
  指纹作为 AES-GCM AAD，因此剥离签名或把信封转给其他接收方都会失败。

### 推广步骤

1. 先用**兼容模式**（默认 groups，`TLSv1.3`），观察启动日志和 REF283-4 的握手日志，直到所有对端都用混合组协商 TLSv1.3。
2. 再切换到**严格模式**（`ssl.Groups=X25519MLKEM768`），并设置 `tls.RequirePostQuantumGroup=true`，避免 JDK 版本不对时静默启动。
3. 清理完遗留算法警告后，设置 `algorithm.RejectLegacy=true`。

在 PKI 和 JDK TLS 栈支持 ML-DSA 证书之前，证书仍是经典的（RSA/EC），期间请使用 RSA-3072+ 或 P-384+。详见 `../GUIDE_v1.md` 第 18.5 节。

## 备选方案 (Alternatives Considered)

| 备选方案                            | 未采纳的原因                                                                                           |
|:------------------------------------|:-------------------------------------------------------------------------------------------------------|
| 保持 `OPENSSL` 为默认 provider      | 需要单独升级原生库；JDK provider 在 JDK 25.0.5+ 已支持混合组，并随 JDK 打补丁。                        |
| 默认保留 TLSv1.2                    | 对端始终可以降级，绕过混合密钥交换；改为显式开启，仍可兼容旧对端。                                     |
| 默认只允许后量子组（严格模式）      | 不支持 ML-KEM 的对端会被拒绝；兼容优先，严格模式是显式的一步（并配合 `tls.RequirePostQuantumGroup`）。 |
| 现在就用 ML-DSA 替换 RSA/ECDSA 证书 | JDK TLS 栈和公共 PKI 尚不支持；密钥从文件中识别，将来迁移无需改代码。                                  |
| 只用 BouncyCastle                   | JDK 24+ 原生提供 ML-KEM/ML-DSA 并随 JDK 打补丁；BouncyCastle 保留为回退。                              |

## 后果 (Consequences)

| 优点 (Pros)                                                                                                                  | 代价 (Cons)                                                                                                                                                                   |
|:-----------------------------------------------------------------------------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **默认受保护：** 双方都支持时使用混合密钥交换，无 TLSv1.2 降级，弱密码套件被移除。                                           | **需要 JDK 25.0.5+** 才有混合组；更老的 JDK 回退为经典密钥交换，启动日志告警（设置 `tls.RequirePostQuantumGroup` 则启动失败）。                                               |
| **可观测：** 有效 groups、握手协议、遗留算法和弱密钥都有日志，配置错误在启动时就能发现。                                     | **破坏性默认值：移除 `TLSv1.2`。** 只支持 TLSv1.2 的对端无法连接；设置 `ssl.Protocols=TLSv1.2, TLSv1.3` 可恢复（这些对端失去 ML-KEM）。                                       |
| **密钥迁移无需改代码：** 从文件识别密钥算法；ML-DSA 的 JWT 密钥和 ML-KEM 信封使用同一套 API。                                | **破坏性默认值：`algorithm.Asymmetric` 为 `ML-KEM-1024`。** RSA 加密的数据需设置 `algorithm.Asymmetric=RSA`；`encryptAndSign`/`decryptAndVerify` 签名已变化，旧信封无法验证。 |
| **安全回退：** JDK < 24 用 BouncyCastle；快速失败而非静默降级（无 `netty-tcnative` 的 OPENSSL、`RequirePostQuantumGroup`）。 | **默认 provider 改为 `JDK`：** 在我们的回环基准中，大负载（256 KB）吞吐比 `OPENSSL` 低约 20-50%。                                                                             |
| **严格性按需开启：** `tls.RequirePostQuantumGroup` 和 `algorithm.RejectLegacy` 默认 `false`，现有部署照常启动。              | **局限：** 服务端看不到协商出的组；证书仍是经典的；groups 只检查本地能力，不检查对端协商结果。                                                                                |
