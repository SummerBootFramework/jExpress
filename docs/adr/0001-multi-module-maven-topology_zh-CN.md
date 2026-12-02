[English](0001-multi-module-maven-topology.md) | **简体中文**

# ADR-0001: 面向 Spring Boot 开发者零阻力迁移的六模块 Maven 架构

- **状态 (Status):** 已采纳 (Accepted)
- **日期 (Date):** 2026-11-28
- **决策者 (Deciders):** SummerBootFramework 核心开发团队
- **替代方案 (Supersedes):** `2.8.2 及更早版本` 的单体 `jexpress` POM 结构
- **修订 (2.8.3)：** PDF 与 FreeMarker 功能已从 `jexpress-core` 拆分为可选模块 `jexpress-pdf`（现为 7 个 POM，见下文）。

## 背景与核心问题 (Context and Problem Statement)

在 `jExpress 2.8.2 及更早版本` 中，框架为单一 Maven 模块。为落实企业级安全基线（“Enforcement-as-Code，代码即强制规范”）及 Java 21+ 规范，单体架构面临以下痛点：

1. **传递依赖版本降级：** Maven 最短路径优先仲裁机制容易将底层库降级为旧版或带安全漏洞的版本（如 `protobuf-java`、`woodstox-core`）。
2. **构建插件污染：** 内部发布插件（GPG、Javadoc、Sonatype 插件）会泄漏给下游业务。
3. **缺乏纯净微内核引用能力：** 仅需基础工具类的项目被迫拉取所有强制安全覆盖的依赖。

## 最终决策 (Decision)

自 `2.8.3` 起，jExpress 重构为面向 Spring Boot 开发者零阻力迁移的 **7-POM 多模块拓扑架构**，同时提供 100% 兼容 `2.8.2 及更早版本` 的升级路径：

### 1. 继承关系与 Maven Reactor 构建顺序

```text
[1/7] jexpress-build/                   <-- 根构建父工程 (packaging: pom)：最先加载，初始化全局 JDK 21、UTF-8 编码、Enforcer 版本校验及内部发布插件
├── [2/7] jexpress-dependencies/        <-- 模块1：BOM 版本清单 (packaging: pom)：继承 build，集中锁定全网依赖版本与安全漏洞覆盖
│    └── [3/7] jexpress-starter-parent/ <-- 模块2：对外业务父 POM (packaging: pom)：继承 dependencies，供外部业务项目继承，强制 -parameters 与原生访问权限等基线
├── [4/7] jexpress-core/                <-- 模块3：纯净核心代码 (packaging: jar)：继承 build，编译打包核心 Java 源文件，生成纯净微内核 JAR
├── [5/7] jexpress-pdf/                 <-- 模块4：可选 PDF 与 FreeMarker (packaging: jar)：继承 build，依赖 jexpress-core，独占 iText/openhtmltopdf/PDFBox/Batik 等依赖
├── [6/7] jexpress-starter/             <-- 模块5：3.0 标准启动器 (packaging: jar)：继承 build，依赖 jexpress-core（不含 PDF）并绑定安全补丁覆盖包
└── [7/7] jexpress/                     <-- 模块6：向后兼容门面 (packaging: jar)：继承 build，透传 jexpress-starter + jexpress-pdf，保持 2.8.2 及更早版本零改动升级
```

### 2. 下游业务 App 调用链路

```text
业务 App (jExpressApp)
 ├── [可选继承] ──▶ jexpress-starter-parent ──(继承)──▶ jexpress-dependencies (BOM 锁版本)
 └── [直接引入] ──▶ jexpress-starter (或旧坐标 jexpress)
                         ├──▶ jexpress-core (框架核心逻辑)
                         └──▶ 安全补丁覆盖包 (Guava, Woodstox, Protobuf 等)
 └── [按需引入] ──▶ jexpress-pdf (PDF、FreeMarker、Batik 补丁覆盖；旧坐标 jexpress 已包含)
```

- **按需 PDF：** 不需要 PDF/FreeMarker 的业务只依赖 `jexpress-starter`，无需任何 `<exclusions>`。

- **物理隔离：** `jexpress-starter-parent` 继承自 `jexpress-dependencies` 而非 `jexpress-build`，避免内部发布插件污染下游业务构建。

## 影响与权衡 (Consequences)

| 核心优势（Pros）                                                     | 维护成本与限制（Cons）                                                  |
|:---------------------------------------------------------------------|:------------------------------------------------------------------------|
| **彻底消除依赖冲突：** BOM 锁定结合短路径覆盖压制低版本漏洞包。      | **多文件联动：** 高冲突补丁需在 BOM、Starter 与门面间同步维护。         |
| **模块化扩展性：** 支持未来按需拆分独立扩展启动器而不动内核。        | **本地预安装：** 执行单插件目标前需先在根目录运行 `mvn clean install`。 |
| **全场景兼容：** 同时满足继承父 POM、导入 BOM 以及老版本零改动升级。 | **发版构件增多：** 每次发版需向 Maven Central 推送 7 组完整构件。       |