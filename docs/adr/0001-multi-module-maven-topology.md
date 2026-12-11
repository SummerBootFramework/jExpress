**English** | [中文](0001-multi-module-maven-topology_zh-CN.md)

# ADR-0001: Modularizing PDF & Template Engines (`jexpress-pdf`) via a Multi-Module Maven Topology

- **Status:** Accepted
- **Date:** 2026-12-03
- **Deciders:** SummerBootFramework Core Team
- **Supersedes:** Single-module `jexpress` POM structure (`2.8.2 and earlier`)

## Context and Problem Statement

In `jExpress 2.8.2 and earlier`, all framework capabilities—including heavy document generation engines (**PDFBox**, **OpenHTMLToPDF**, **iText**, and **FreeMarker**)—were bundled
inside a single monolithic Maven artifact (`org.summerboot:jexpress`). As downstream adoption grew, coupling PDF rendering with the core microservice runtime created three concrete
operational problems:

1. **Dependency Bloat & Unnecessary Overhead:** Microservices that only handle RESTful APIs, gRPC, or WebSockets were forced to carry heavy PDF rendering, font-parsing, and XML/SVG
   processing libraries in their deployment artifacts and classpath.
2. **Transitive Dependency Collisions & Licensing Isolation:** PDF libraries pull in deep transitive trees (e.g., `woodstox-core`, `batik`, `fontbox`) that frequently collide with
   other application libraries, and engines like iText carry distinct licensing terms (AGPL) that non-PDF services should not inherit by default.
3. **Build Plugin Leakage & Upgrade Friction:** Internal release plugins (GPG signing, Javadoc generation, Central Portal publishing) could not be shared as a parent POM without
   polluting downstream business builds.

## Decision

Starting with version **2.8.3**, jExpress extracts PDF and FreeMarker rendering into a dedicated **`jexpress-pdf`** module and transitions to a **7-POM multi-module topology**.
This allows business applications that do not require PDF generation to stay lightweight while preserving a 100% backward-compatible upgrade path for `<= 2.8.2` users:

### 1. Inheritance & Maven Reactor Build Order

```text
[1/7] jexpress-build/                   <-- Root Build Aggregator (packaging: pom): Loaded first; initializes Java 21, UTF-8 encoding, Enforcer baselines, and internal release plugins
├── [2/7] jexpress-dependencies/        <-- Module 1: BOM (packaging: pom): Inherits build; centralizes dependency versions and transitive security overrides
│    └── [3/7] jexpress-starter-parent/ <-- Module 2: Public Parent POM (packaging: pom): Inherits dependencies; enforces -parameters and native access flags for downstream apps
├── [4/7] jexpress-core/                <-- Module 3: Core Microkernel (packaging: jar): Inherits build; core REST, gRPC, WebSocket, JPA, and security runtime (zero PDF dependencies)
├── [5/7] jexpress-pdf/                 <-- Module 4: Optional PDF & Template Module (packaging: jar): Inherits build; isolates PDFBox, OpenHTMLToPDF, iText, and FreeMarker
├── [6/7] jexpress-starter/             <-- Module 5: Standard Starter (packaging: jar): Inherits build; bundles jexpress-core with enforced security overrides (excludes PDF by default)
└── [7/7] jexpress/                     <-- Module 6: Backward-Compatible Facade (packaging: jar): Inherits build; delegates to jexpress-starter (and optional compatibility bridges) for zero-change upgrades
```

### 2. Downstream Application Resolution Chain

```text
Business App (jExpressApp)
 ├── [Optional Parent] ──▶ jexpress-starter-parent ──(inherits)──▶ jexpress-dependencies (BOM Version Lock)
 ├── [Core Runtime]    ──▶ jexpress-starter (or legacy jexpress)
 │                             ├──▶ jexpress-core (Lightweight Microservice Runtime)
 │                             └──▶ Enforced Security Overrides (Guava, Woodstox, Protobuf, etc.)
 └── [Opt-in Feature]  ──▶ jexpress-pdf (Added ONLY by apps that generate PDFs)
                               └──▶ PDFBox, OpenHTMLToPDF, FreeMarker, and optional iText support
```

- **Opt-In Modularity:** Services without document generation requirements depend solely on `jexpress-starter` (or `jexpress-core`) and load zero PDF libraries. Applications that
  need PDF generation explicitly add `org.summerboot:jexpress-pdf`.
- **Isolation Boundary:** `jexpress-starter-parent` inherits from `jexpress-dependencies` rather than `jexpress-build` so internal release plugins never leak into downstream
  projects.

## Consequences

| Pros (Benefits)                                                                                                                                          | Cons (Maintenance Costs)                                                                                                            |
|:---------------------------------------------------------------------------------------------------------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------------|
| **Leaner Non-PDF Microservices:** Eliminates unused PDF/font/SVG JARs from standard API and gRPC services, reducing artifact size and memory footprint.  | **Explicit Opt-In for PDF Users:** Existing `<= 2.8.2` applications that use PDF generation must add `jexpress-pdf` when upgrading. |
| **Clean Licensing & Dependency Isolation:** Keeps AGPL/heavy PDF transitive trees strictly isolated to services that explicitly opt into `jexpress-pdf`. | **Multi-File Synchronization:** High-collision security patches must be mirrored across BOM and Starter modules.                    |
| **Zero-Friction Adoption:** Familiar BOM, parent POM, and starter conventions allow Spring Boot developers to onboard immediately.                       | **Release Footprint:** Publishes 7 distinct artifact sets per release to Maven Central and internal Nexus repositories.             |
