# SettleGuard — Settlement Reconciliation & Investigation Platform

**Project description** A local full-stack portfolio application that imports synthetic payment and provider CSVs, classifies settlement differences with deterministic evidence, and supports versioned, audited operator investigations.

**Stack** Java 21, Spring Boot 4.2, Spring Security, Spring Data JPA, Hibernate, JDBC, PostgreSQL 17, Flyway, Maven, React 19, TypeScript, Vite, TanStack Query, JUnit and Playwright Core.

## Resume bullets

- Built a Spring Boot and PostgreSQL reconciliation application that validates synthetic CSVs, preserves source-row evidence, classifies exact-reference discrepancies, and prevents duplicate imports and runs with SHA-256 fingerprints and database uniqueness.
- Implemented a role-scoped investigation workflow with BCrypt authentication, JWT validation, optimistic case versions, transactional notes and append-only audit events. Verified stale-operator conflicts and rollback with real PostgreSQL integration tests.
- Benchmarked three fresh executions at each of four synthetic sizes, then batched Hibernate result inserts in groups of 50. Reduced median reconciliation API latency from **4,720 to 3,365 ms** at 10,000 rows per source and from **8,730 to 5,907 ms** at 20,000 distinct references. Verified 22 executed insert batches and passed 140 backend tests, 34 frontend tests and a Chrome system workflow.

## Backend-focused alternatives

- Designed Flyway migrations with organization-scoped foreign keys, fingerprint and run-identity uniqueness, `NUMERIC(19,2)` money fields, and one-audit-event-per-case-version constraints.
- Used database-backed claims and transactional boundaries to make concurrent identical imports and reconciliation requests converge on one committed record, including recovery after failed writes.
- Used `EXPLAIN (ANALYZE, BUFFERS)` and a 20,000-reference synthetic benchmark to validate existing indexes, confirm 50-row JDBC batches, and retain bounded buffered CSV export based on measured local behavior.

Select three bullets that match the role. These statements describe a verified local synthetic-data project. Development used AI-assisted implementation alongside direct code review, testing and manual Git checkpoints. Describe personal contributions accurately in an interview.

## GitHub repository description

Java 21, Spring Boot, PostgreSQL and React settlement discrepancy investigation demo with deterministic reconciliation, idempotent imports, JWT roles, optimistic locking and transactional audit history. Synthetic INR data only.

## 30-second introduction

“SettleGuard is a Java and React portfolio project for explaining discrepancies between a business's records and a provider statement. It imports synthetic CSVs, matches exact references, and shows the source evidence behind matches, missing rows, amount differences and duplicates. Operators can investigate findings without changing the financial records. I used PostgreSQL constraints for safe replays and optimistic versions plus audit events for concurrent case work.”

## 90-second technical introduction

“The backend is a Spring Boot modular monolith with packages for imports, reconciliation, investigations, authentication and reporting. PostgreSQL stores the source rows, runs, immutable findings, cases and audit events. Flyway creates composite scoped foreign keys and uniqueness for fingerprints and run identity. A bounded parser validates UTF-8 and INR decimal fields before an atomic import transaction. Reconciliation selects a half-open UTC window, groups exact canonical references and flags duplicate candidates instead of guessing a match. For a unique pair it compares gross amount and status and persists the evidence. Investigation changes use a JPA version. Notes also advance the parent version, and the audit event shares the transaction. The React client keeps its token in memory and preserves a stale note draft until the operator reviews the new version. The latest full verification passed 140 backend tests, 34 frontend tests and a Chrome workflow. A local synthetic benchmark showed the 10,000-row reconciliation median fall from 4,720 to 3,365 milliseconds after verified 50-row JDBC batching.”

## Three-minute explanation

“The problem is that two payment data sources can disagree, and a simple total comparison does not explain why. SettleGuard demonstrates an evidence-based investigation on synthetic INR records. The signature dataset contains PAY101 as a match, PAY102 with a 100-rupee provider-minus-internal gross difference, PAY103 missing from the provider statement, and PAY104 with two provider candidates. The duplicate is never paired arbitrarily. The ‘missing’ result is scoped to the selected window, so it does not prove a payment was lost.

An ADMIN is created through an offline console prompt and can provision operators. Spring Security validates short-lived HS256 JWTs, reloads the account and credential version, and applies route roles and one demo-organization scope. The operator uploads two CSVs. The parser enforces size, row, UTF-8, field and money contracts. The import transaction first claims the SHA-256 fingerprint through a PostgreSQL unique constraint, then writes the batch and rows. A concurrent identical upload waits for the winner and returns the same batch.

The reconciliation service verifies batch types and loads eligible rows for a half-open UTC interval. The pure reconciliation engine groups canonical references, classifies ambiguity before unique pairs, and creates ordered results with source IDs and rule version. A unique database run identity prevents two concurrent requests from persisting separate copies. Result inserts use Hibernate batches of 50 inside one transaction, so a failure rolls back the whole run. An investigation case points to one persisted finding. Case updates use optimistic locking, and notes use a conditional parent-version advance. Audit events include the actor, version, old state and new state in the same transaction. In the Chrome demonstration, one operator's version-6 edit made another operator's version-5 note stale. The second operator reviewed the change and explicitly saved version 7.

For evidence, the project has 44 PostgreSQL integration tests among 140 backend tests, 34 frontend tests, and a packaged Chrome workflow. The local benchmark used three fresh synthetic runs per size. At 20,000 references, median reconciliation latency changed from 8,730 to 5,907 milliseconds after batching. The browser's initial JavaScript chunk also fell from 540,288 to 493,719 bytes through route loading. The scope is a local one-organization demo. Reports and imports buffer bounded data, and Java heap peaks were not measured reliably. I can explain these limits and the implementation choices from code and test evidence.”

[Architecture](../architecture.md) · [Benchmark evidence](../performance/benchmark-report.md) · [Verification](../verification/system-verification-report.md)
