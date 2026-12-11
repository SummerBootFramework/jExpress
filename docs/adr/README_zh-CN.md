[English](README.md) | **中文**

# 架构决策记录（Architecture Decision Records, ADR）

本目录用于归档 **jExpress 框架** 的核心架构决策记录（ADR），完整留存重要技术选型的业务背景、最终方案与优缺点权衡。

## 决策索引总表

| 编号                                                  | 决策标题                                                    |       状态        |    日期    |
|:------------------------------------------------------|:------------------------------------------------------------|:-----------------:|:----------:|
| [ADR-0001](0001-multi-module-maven-topology_zh-CN.md) | 通过多模块 Maven 拓扑将 PDF 与模板引擎剥离为独立模块        | 已采纳 (Accepted) | 2026-11-28 |
| [ADR-0002](0002-jwt-agent-multi-issuer_zh-CN.md)      | 用可插拔的 `JwtAgent` 取代静态 `JwtUtil`，并支持多渠道验签  | 已采纳 (Accepted) | 2026-12-08 |
| [ADR-0003](0003-post-quantum-hardening_zh-CN.md)      | TLS、密钥处理与数据加密的后量子加固（REF283-3 至 REF283-6） | 已采纳 (Accepted) | 2026-12-08 |

## 如何新增一条 ADR 记录

1. 复制 [`template_zh-CN.md`](template_zh-CN.md) 并重命名为 `NNNN-简短英文短横线标题_zh-CN.md`（使用顺延的四位数字编号）。
2. 完整填写 **背景与核心问题**、**最终决策** 以及 **影响与权衡** 三个章节。
3. 提交 Pull Request 进行评审，评审通过后同步更新上方索引表。
