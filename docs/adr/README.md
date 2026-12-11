**English** | [中文](README_zh-CN.md)

# Architecture Decision Records (ADR)

This directory contains the Architecture Decision Records (ADRs) for the **jExpress Framework**, documenting significant architectural choices, their context, and trade-offs.

## Index of Decisions

| ID                                              | Title                                                                                    |  Status  |    Date    |
|:------------------------------------------------|:-----------------------------------------------------------------------------------------|:--------:|:----------:|
| [ADR-0001](0001-multi-module-maven-topology.md) | Modularizing PDF & Template Engines (`jexpress-pdf`) via a Multi-Module Maven Topology   | Accepted | 2026-11-28 |
| [ADR-0002](0002-jwt-agent-multi-issuer.md)      | Replacing the Static `JwtUtil` with a Pluggable `JwtAgent` and Multi-Issuer Verification | Accepted | 2026-12-08 |
| [ADR-0003](0003-post-quantum-hardening.md)      | Post-Quantum Hardening of TLS, Key Handling and Data Encryption (REF283-3 to REF283-6)   | Accepted | 2026-12-08 |

## How to Add a New ADR

1. Copy [`template.md`](template.md) to `NNNN-short-kebab-case-title.md` (using the next sequential 4-digit number).
2. Fill in the **Context**, **Decision**, and **Consequences** sections.
3. Submit a Pull Request for review and update the index table above once accepted.
