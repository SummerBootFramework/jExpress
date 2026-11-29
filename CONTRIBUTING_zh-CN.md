[English](CONTRIBUTING.md) | **简体中文**

## 目录结构总览

```text
jexpress-build/                   <-- 根构建父工程 (packaging: pom)
├── jexpress-dependencies/        <-- 模块1：BOM 版本清单 (packaging: pom)
├── jexpress-starter-parent/      <-- 模块2：对外业务父 POM (packaging: pom)
├── jexpress-core/                <-- 模块3：纯净核心代码 (packaging: jar)
├── jexpress-starter/             <-- 模块4：3.0 标准启动器 (core + 安全补丁覆盖)
└── jexpress/                     <-- 模块5：【向后兼容门面】直接依赖 jexpress-starter
```

---

## 依赖管理与治理规范（3.0.0+）

为贯彻 **“Enforcement-as-Code（代码即强制规范）”** 理念，防止下游业务应用引入传递依赖漏洞（CVE）或发生版本降级，所有新增依赖与模块扩展必须遵循以下多模块管理规范：

### 1. 引入核心直接依赖（`jexpress-core`）

* **BOM 版本锁定（`jexpress-dependencies/pom.xml`）**：在 `<properties>` 中定义版本号属性（例如 `<caffeine.version>3.2.0</caffeine.version>`），并在 `<dependencyManagement>` 的第 1 部分（Direct
  Dependencies）声明该构件。
* **核心模块引用（`jexpress-core/pom.xml`）**：在 `<dependencies>` 中添加该依赖（**不写 `<version>` 标签**），使其直接继承 BOM 中锁定的版本。

### 2. 覆盖传递依赖与安全漏洞补丁

* **BOM 安全锁定（`jexpress-dependencies/pom.xml`）**：在 `<dependencyManagement>` 的第 2 部分（Transitive Security & Conflict Overrides）中，为高风险或易冲突组件（如 `guava`、`woodstox-core`、`protobuf-java`
  ）锁定安全版本。
* **标准启动器强制传播（`jexpress-starter/pom.xml`）**：在 `<dependencies>` 中声明无版本号的该依赖，确保未显式导入 BOM 的下游应用也能自动获得安全版本覆盖。
* **向后兼容门面兜底（`jexpress/pom.xml`）**：对于在深层依赖树中极易被业务依赖抢占的高冲突库，需同步在 `jexpress/pom.xml` 的 `<dependencies>` 中声明，以提升依赖路径优先级，保障 `2.x` 老用户无缝兼容。

### 3. 新增扩展启动器模块（如 `jexpress-starter-*`）

* **根工程注册（`pom.xml`）**：在项目根目录新建子模块文件夹，并在根聚合父工程 `jexpress-build` 的 `<modules>` 节点下注册该模块。
* **BOM 坐标注册（`jexpress-dependencies/pom.xml`）**：在 `<dependencyManagement>` 的第 0 部分（Internal Framework Modules）中声明新模块的坐标与版本。
* **子模块配置（`jexpress-starter-*/pom.xml`）**：将 `<parent>` 指向 `jexpress-build`，通过 `<scope>import</scope>` 导入 `jexpress-dependencies`，并在 `<dependencies>` 中引入 `jexpress-core`
  及该扩展模块专属的第三方依赖。

### 4. 提交前自动化自检清单

每次修改依赖配置后，提交代码前必须在根目录 `jexpress-build` 下依次执行以下命令进行验证：

```bash
# 1. 本地全量安装，验证多模块依赖编译与版本收敛
mvn clean install -Dmaven.test.skip=true

# 2. 检查依赖树中是否存在意外的低版本冲突淘汰
mvn dependency:tree -pl jexpress -Dverbose | grep "omitted for conflict"

# 3. 执行 OWASP 全局聚合安全漏洞扫描
mvn org.owasp:dependency-check-maven:aggregate
```
