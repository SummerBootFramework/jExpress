**English** | [简体中文](0001-multi-module-maven-topology_zh-CN.md)

# ADR-0001: Multi-Module Maven Topology for Zero-Friction Adoption by Spring Boot Developers

- **Status:** Accepted
- **Date:** 2026-11-28
- **Deciders:** SummerBootFramework Core Team
- **Supersedes:** Single-module `jexpress` POM structure (`2.8.2 and earlier`)
- **Amendment (2.8.3):** PDF and FreeMarker support was split out of `jexpress-core` into the optional `jexpress-pdf` module (now 7 POMs, see below).

## Context and Problem Statement

In `jExpress 2.8.2 and earlier`, the framework was packaged as a single monolithic Maven module (`org.summerboot:jexpress`). As the framework evolved to enforce enterprise security baselines ("Enforcement-as-Code")
and Java 21+ runtime standards, several limitations emerged:

1. **Transitive Dependency Downgrades:** Deep dependency chains in downstream applications (e.g., `mysql-connector-j`, `itext-core`) caused Maven's nearest-wins arbitration to downgrade critical
   transitive libraries (such as `protobuf-java` and `woodstox-core`) to older or vulnerable versions.
2. **Build Plugin Leakage:** Internal release plugins (GPG signing, Javadoc generation, Central Portal publishing) could not be cleanly shared as a parent POM without polluting downstream business
   builds.
3. **Lack of Core-Only Consumption:** Downstream applications needing only core utilities were forced to pull in all transitive security overrides.

## Decision

Starting with version **2.8.3**, jExpress transitions to a **7-POM multi-module topology** designed for zero-friction adoption by Spring Boot developers, while preserving a 100% backward-compatible upgrade path for `2.8.2 and earlier` users:


### 1. Inheritance & Maven Reactor Build Order

```text
[1/7] jexpress-build/                   <-- Root Build Aggregator (packaging: pom): Loaded first; initializes Java 21, UTF-8 encoding, Enforcer baselines, and internal release plugins
├── [2/7] jexpress-dependencies/        <-- Module 1: BOM (packaging: pom): Inherits build; centralizes dependency versions and transitive security overrides
│    └── [3/7] jexpress-starter-parent/ <-- Module 2: Public Parent POM (packaging: pom): Inherits dependencies; enforces -parameters and native access flags for downstream apps
├── [4/7] jexpress-core/                <-- Module 3: Core Microkernel (packaging: jar): Inherits build; compiles core Java sources with clean direct dependencies
├── [5/7] jexpress-pdf/                 <-- Module 4: Optional PDF & FreeMarker (packaging: jar): Inherits build; depends on jexpress-core; owns iText/openhtmltopdf/PDFBox/Batik dependencies
├── [6/7] jexpress-starter/             <-- Module 5: 3.0 Standard Starter (packaging: jar): Inherits build; bundles jexpress-core (no PDF) with enforced security overrides
└── [7/7] jexpress/                     <-- Module 6: Backward-Compatible Facade (packaging: jar): Inherits build; jexpress-starter + jexpress-pdf for zero-change 2.8.2 and earlier upgrades
```

### 2. Downstream Application Resolution Chain

```text
Business App (jExpressApp)
 ├── [Optional Parent] ──▶ jexpress-starter-parent ──(inherits)──▶ jexpress-dependencies (BOM Version Lock)
 └── [Direct Import]   ──▶ jexpress-starter (or legacy jexpress)
                               ├──▶ jexpress-core (Framework Core Logic)
                               └──▶ Enforced Security Overrides (Guava, Woodstox, Protobuf, etc.)
 └── [Optional PDF]    ──▶ jexpress-pdf (PDF, FreeMarker, Batik overrides; already included by legacy jexpress)
```

- **Optional PDF:** Applications that do not need PDF/FreeMarker depend on `jexpress-starter` only, with no `<exclusions>` required.

- **Isolation Boundary:** `jexpress-starter-parent` inherits from `jexpress-dependencies` rather than `jexpress-build` so internal release plugins never leak into downstream projects.

## Consequences

| Pros (Benefits)                                                                                                                                        | Cons (Maintenance Costs)                                                                                                           |
|:-------------------------------------------------------------------------------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------|
| **Zero-Conflict Arbitration:** Combines centralized BOM locks with short-path overrides to neutralize transitive CVEs.                                 | **Multi-File Synchronization:** High-collision security patches must be mirrored across BOM, Starter, and Facade modules.          |
| **Modular Extensibility:** Enables future extension starters (e.g., `jexpress-starter-pdf`, `jexpress-starter-mqtt`) without bloating `jexpress-core`. | **Reactor Pre-Requisite:** Developers must run `mvn clean install` from the root directory prior to executing single-plugin goals. |
| **Triple Integration Paths:** Supports parent inheritance, corporate BOM import, and zero-change `2.8.2 and earlier` upgrades.                                       | **Release Footprint:** Publishes 7 distinct artifact sets per release to Maven Central and internal Nexus repositories.            |