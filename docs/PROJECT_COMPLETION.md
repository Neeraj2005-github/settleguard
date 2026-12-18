# SettleGuard project completion handoff

SettleGuard is a completed **local synthetic-data portfolio MVP** for settlement discrepancy investigation. The implementation is a Java 21 and Spring Boot modular monolith with PostgreSQL as its source of truth and a React/TypeScript client. No real customer records or live payment operations were used.

## Milestones

| Milestone | Delivered |
| --- | --- |
| 01 | Separate repository, governance and manual Git checkpoints. |
| 02 | Requirements, architecture, data, security, database and API contracts. |
| 03 | Spring Boot foundation, local PostgreSQL connection and Flyway schema. |
| 04 | Bounded CSV validation and normalized source models. |
| 05 | Atomic imports, SHA-256 fingerprint claims and replay APIs. |
| 06 | Deterministic reference matching with evidence and exact INR arithmetic. |
| 07 | Atomic reconciliation runs, idempotent run identity, result and summary APIs. |
| 08 | Offline ADMIN bootstrap, BCrypt, JWT, role rules and account lifecycle. |
| 09 | Investigation cases, assignments, states and notes. |
| 10 | Optimistic locking, conditional note versions and transactional audit. |
| 11 | Authenticated, safely encoded CSV reports. |
| 12 | React shell, sign-in and role navigation. |
| 13 | Integrated imports, runs, evidence, cases, audit, reporting and discovery. |
| 14 | Fresh database and packaged Chrome system verification, security review, accessibility checks and demo runbook. |
| 15 | Synthetic benchmarks, PostgreSQL plans, verified JDBC batching and frontend route splitting. |
| 16 | Recruiter-readable README, architecture diagrams, verified screenshots, resume and demo materials, study roadmap and interview handbook. |

The detailed milestone evidence and decisions remain in the [development log](development-log.md).

## Architecture and behavior

Spring Security authenticates JWT bearers and enforces ADMIN or OPERATOR route rules for one demo organization. Imports validate synthetic internal and provider CSVs, then persist batch and source rows atomically. The reconciliation engine groups exact canonical references and stores rule-versioned, immutable findings. Cases refer to results and advance through guarded states. Notes and updates advance a version and append actor-attributed audit events in the same transaction. The frontend uses TanStack Query for server state and preserves a draft across a stale-version conflict. [Architecture diagrams](architecture.md) · [Security boundary](security-model.md) · [Database design](database-design.md)

## Verified evidence

- Latest clean backend gate passed **140 tests**, including **96 unit** and **44 PostgreSQL integration** tests, with zero failures or skips. The frontend passed **34 unit and component** tests, type checking, lint and production build. One packaged Chrome system workflow passed with independent ADMIN and OPERATOR contexts. [System verification](verification/system-verification-report.md)
- Three local synthetic executions per size measured reconciliation medians of **697 → 412 ms** at 1,000 rows per source, **2,648 → 1,965 ms** at 5,000, **4,720 → 3,365 ms** at 10,000, and **8,730 → 5,907 ms** at 20,000 distinct references. Hibernate traced 22 executed batches of 50 result inserts for 1,100 findings. The initial JavaScript chunk fell from 540,288 to 493,719 bytes. [Benchmark methods and ranges](performance/benchmark-report.md)
- The Chrome workflow verified PAY101–PAY104, idempotent replay, case versions 0–7, a stale second operator, financial record immutability, report equality and persisted records after restart. The [nine selected screenshots](screenshots/) show synthetic accounts and records.

## Local startup

Follow the [demo runbook](demo-runbook.md) on Windows with JDK 21, PostgreSQL 17, Maven 3.9, Node 24 and npm 11. Create dedicated `settleguard` and `settleguard_test` databases, set local environment secrets, run Maven verification, execute the packaged JAR's interactive ADMIN bootstrap, start the JAR, build the frontend and run the Vite preview. The runbook supplies the fixture paths, UTC window and operator actions. [API contract](api-contract.md)

## Limits

The MVP models one demo organization, one provider CSV format, synthetic INR gross amounts and a bounded synchronous workflow. A missing row means no match within selected data and time. Import and report data are buffered, and Java heap peaks were not measured reliably. Login throttling is process local. Browser tokens have no refresh flow or individual-token denylist. Audit rows are append-only through application access, while privileged database users retain control. Local HTTP and locally supplied secrets require a different security and operational design before any hosted or real-finance use. The benchmark is a local synthetic comparison, not production throughput.

## Documentation index

- Product and contracts — [original handoff](SettleGuard_Master_Project_Handoff.md), [requirements](requirements.md), [data contract](data-contract.md), [API contract](api-contract.md), [database design](database-design.md), [security model](security-model.md).
- Engineering evidence — [architecture](architecture.md), [system verification](verification/system-verification-report.md), [traceability](verification/requirements-traceability.md), [defect register](verification/defect-register.md), [performance benchmark](performance/benchmark-report.md), [development log](development-log.md).
- Portfolio and learning — [resume material](portfolio/resume-project.md), [demo script](portfolio/demo-script.md), [study roadmap](learning/00-study-roadmap.md), [interview handbook](portfolio/interview-handbook.md), [topic learning notes](learning/15-performance-engineering.md), [screenshots](screenshots/), [demo runbook](demo-runbook.md).

## Possible future scope

**Unimplemented.** A future project could evaluate more provider formats, gross/fee/net accounting, resumable asynchronous work, larger data sets, streaming reports, multi-organization administration, hosted secrets and operations, and formal security/compliance review. Those changes require new requirements and measurements.
