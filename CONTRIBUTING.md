**English** | [简体中文](CONTRIBUTING_zh-CN.md)

## Overview of Directory Structure

```text
jexpress-build/                   <-- Root build aggregator POM (packaging: pom)
├── jexpress-dependencies/        <-- Module 1: Bill of Materials (BOM) for dependency management (packaging: pom)
├── jexpress-starter-parent/      <-- Module 2: Parent POM for downstream applications (packaging: pom)
├── jexpress-core/                <-- Module 3: Pure core implementation with clean dependencies (packaging: jar)
├── jexpress-starter/             <-- Module 4: 3.0 standard OOTB starter (core + enforced security overrides)
└── jexpress/                     <-- Module 5: [Backward-Compatible Facade] Delegates directly to jexpress-starter
```

---

## Dependency Management & Governance (3.0.0+)

To uphold **"Enforcement-as-Code"** and prevent transitive CVEs or version downgrades across downstream projects, all dependency additions and module expansions must follow these rules:

### 1. Adding Direct Core Dependencies (`jexpress-core`)

* **BOM Version Lock (`jexpress-dependencies/pom.xml`)**: Define the version property (e.g., `<caffeine.version>3.2.0</caffeine.version>`) and declare the artifact under `<dependencyManagement>`
  (Section 1).
* **Core Import (`jexpress-core/pom.xml`)**: Add the `<dependency>` without a `<version>` tag so it inherits directly from the BOM.

### 2. Overriding Transitive Dependencies & Security Patches

* **BOM Security Lock (`jexpress-dependencies/pom.xml`)**: Pin the patched version under `<dependencyManagement>` (Section 2) for high-risk or conflict-prone libraries (e.g., `guava`, `woodstox-core`,
  `protobuf-java`).
* **Starter Enforcement (`jexpress-starter/pom.xml`)**: Declare the unversioned dependency in `<dependencies>` to force safe version propagation to downstream apps.
* **Legacy Facade (`jexpress/pom.xml`)**: For high-collision libraries prone to deep-tree overrides, re-declare in `<dependencies>` to elevate dependency path priority for `2.x` backward
  compatibility.

### 3. Creating New Extension Starters (e.g., `jexpress-starter-*`)

* **Root Registration (`pom.xml`)**: Create the new module directory and register it under `<modules>` in the root `jexpress-build` aggregator POM.
* **BOM Registration (`jexpress-dependencies/pom.xml`)**: Declare the new module coordinates under `<dependencyManagement>` (Section 0: Internal Framework Modules).
* **Module Configuration (`jexpress-starter-*/pom.xml`)**: Set `<parent>` to `jexpress-build`, import `jexpress-dependencies` (`<scope>import</scope>`), and declare `jexpress-core` alongside the
  extension's specific dependencies.

### 4. Pre-Commit Verification Checklist

Run these commands from the root `jexpress-build` directory before committing:

```bash
mvn clean install -Dmaven.test.skip=true
mvn dependency:tree -pl jexpress -Dverbose | grep "omitted for conflict"
mvn org.owasp:dependency-check-maven:aggregate
```
