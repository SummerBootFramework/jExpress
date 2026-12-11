[English](0001-multi-module-maven-topology.md) | **中文**

# ADR-0001: 通过多模块 Maven 拓扑将 PDF 与模板引擎剥离为独立模块（`jexpress-pdf`）

- **状态 (Status):** 已采纳 (Accepted)
- **日期 (Date):** 2026-12-03
- **决策者 (Deciders):** SummerBootFramework 核心开发团队
- **替代方案 (Supersedes):** `2.8.2 及更早版本` 的单体 `jexpress` POM 结构

## 背景与核心问题 (Context and Problem Statement)

在 `jExpress 2.8.2 及更早版本` 中，框架的所有能力——包括重量级的文档生成与模板渲染引擎（**PDFBox**、**OpenHTMLToPDF**、**iText** 以及 **FreeMarker**）——均打包在单一 Maven 构件（
`org.summerboot:jexpress`）中。随着框架在各类微服务场景中的推广，将 PDF 渲染与核心运行时强绑定暴露出三个实际的工程痛点：

1. **依赖包体膨胀与资源浪费：** 仅提供 RESTful API、gRPC 或 WebSocket 通信的常规微服务，被迫在部署包和类路径中加载大量用不到的 PDF 渲染、字体解析及 SVG/XML 处理库。
2. **传递依赖冲突与开源协议隔离：** PDF 生态库会引入深层的传递依赖树（如 `woodstox-core`、`batik`、`fontbox`），极易与业务项目的其他依赖发生版本冲突；同时 iText
   等组件涉及特定开源协议（AGPL），不应默认传递给不需要 PDF 功能的业务服务。
3. **构建插件污染：** 内部发布插件（GPG 签名、Javadoc 生成、Central Portal 发布）无法在单体结构下作为父 POM 共享而不污染下游业务构建。

## 最终决策 (Decision)

自 `2.8.3` 起，jExpress 将 PDF 与 FreeMarker 模板渲染功能从核心内核中独立剥离为 **`jexpress-pdf`** 模块，并演进为 **7-POM 多模块拓扑架构**。这一设计使不需要 PDF 功能的业务应用彻底告别冗余依赖，同时为
`<= 2.8.2` 老用户保留平滑的升级路径：

### 1. 继承关系与 Maven Reactor 构建顺序

```text
[1/7] jexpress-build/                   <-- 根构建父工程 (packaging: pom)：最先加载，初始化全局 JDK 21、UTF-8 编码、Enforcer 版本校验及内部发布插件
├── [2/7] jexpress-dependencies/        <-- 模块1：BOM 版本清单 (packaging: pom)：继承 build，集中锁定全网依赖版本与安全漏洞覆盖
│    └── [3/7] jexpress-starter-parent/ <-- 模块2：对外业务父 POM (packaging: pom)：继承 dependencies，供外部业务项目继承，强制 -parameters 与原生访问权限等基线
├── [4/7] jexpress-core/                <-- 模块3：纯净核心微内核 (packaging: jar)：继承 build，包含 REST、gRPC、WebSocket、JPA 与安全底座（零 PDF 依赖）
├── [5/7] jexpress-pdf/                 <-- 模块4：按需引入的 PDF 与模板模块 (packaging: jar)：继承 build，独立封装 PDFBox、OpenHTMLToPDF、iText 与 FreeMarker
├── [6/7] jexpress-starter/             <-- 模块5：标准启动器 (packaging: jar)：继承 build，绑定 jexpress-core 与强制安全补丁覆盖包（默认不含 PDF）
└── [7/7] jexpress/                     <-- 模块6：向后兼容门面 (packaging: jar)：继承 build，透传 jexpress-starter，保持旧坐标平滑升级
```

### 2. 下游业务 App 调用链路

```text
业务 App (jExpressApp)
 ├── [可选继承] ──▶ jexpress-starter-parent ──(继承)──▶ jexpress-dependencies (BOM 锁版本)
 ├── [核心底座] ──▶ jexpress-starter (或旧坐标 jexpress)
 │                     ├──▶ jexpress-core (轻量级微服务核心运行时)
 │                     └──▶ 强制安全补丁覆盖包 (Guava, Woodstox, Protobuf 等)
 └── [按需扩展] ──▶ jexpress-pdf (仅需生成 PDF 的业务 App 显式引入)
                       └──▶ PDFBox、OpenHTMLToPDF、FreeMarker 及可选 iText 支持
```

- **按需按模块加载：** 不需要生成文档的微服务只需引入 `jexpress-starter`（或 `jexpress-core`），运行期零 PDF 依赖；需要 PDF 功能的业务系统显式引入 `org.summerboot:jexpress-pdf` 即可。
- **构建环境隔离：** `jexpress-starter-parent` 继承自 `jexpress-dependencies` 而非 `jexpress-build`，避免内部发布插件污染下游业务构建。

## 影响与权衡 (Consequences)

| 核心优势（Pros）                                                                                             | 维护成本与限制（Cons）                                                                               |
|:-------------------------------------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------|
| **常规微服务极致轻量化：** 剥离冗余的 PDF/字体/SVG 依赖库，显著减小非 PDF 服务的部署体积与内存占用。         | **PDF 功能需显式引入：** 原 `<= 2.8.2` 中使用了 PDF 功能的项目升级时需额外添加 `jexpress-pdf` 依赖。 |
| **清晰的协议与依赖隔离：** 将 AGPL 协议及重型 PDF 传递依赖严格限制在显式引入 `jexpress-pdf` 的项目中。       | **多文件联动维护：** 高冲突安全补丁需在 BOM 与 Starter 模块间同步维护。                              |
| **零阻力上手体验：** 遵循业界通用的 BOM、父 POM 与 Starter 分层，方便习惯 Spring Boot 生态的开发者快速接入。 | **发版构件增多：** 每次发版需向 Maven Central 与公司私服推送 7 组完整构件。                          |
