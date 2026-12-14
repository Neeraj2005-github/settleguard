# SETTLEGUARD
## Final Project Specification, GitHub Reality Check, Development Plan and New-Chat Handoff
**Version:** 1.0  |  **Prepared:** 14 December 2026  |  **Status:** Approved concept; NOT implemented

> **Read first:** This document is the single source of truth for the new SettleGuard project. It is a learning-first Java full-stack portfolio project, not a real payment processor, wallet, banking platform or production-ready finance system. Only synthetic/demo financial data may be used.

## 1. One-minute project explanation

**SettleGuard is a financial settlement discrepancy investigation platform.** An online business has its own payment transaction records. Its payment provider later supplies a settlement statement. The two may disagree because of missing records, duplicates, incorrect amounts, reporting delays or status differences. SettleGuard imports both datasets, validates them, matches transactions using deterministic rules, explains discrepancies with evidence, and enables authorized finance operators to investigate, resolve and audit them.

**It does not send money, issue real refunds, integrate a live gateway, or pretend to be a bank.**

**Target users:** Finance operations teams, payment operations analysts, small SaaS merchants, and developers investigating payment-report mismatches. The final prototype is for learning/demonstration.

**Signature demo:** Import two synthetic CSVs; deliberately create a duplicate, one missing record, one amount mismatch, and one valid match; run reconciliation; view an evidence-backed report; retry the same upload safely; have two operator sessions attempt a conflicting resolution; show the conflict and audit trail.

## 2. Problem statement and why it matters

### The problem
Merchant database: PAY101 INR 1000, PAY102 INR 2500, PAY103 INR 800, PAY104 INR 1200. External provider statement: PAY101 INR 1000, PAY102 INR 2400, PAY104 INR 1200 twice. A naive spreadsheet comparison is slow, difficult to audit, and vulnerable to duplicate handling mistakes. A serious system must distinguish confirmed differences from incomplete information.

### Expected findings
- PAY101: MATCHED (reference, currency, amount and expected status agree).
- PAY102: AMOUNT_MISMATCH (INR 100 difference, given the agreed gross-amount comparison contract).
- PAY103: MISSING_EXTERNAL (no statement match within the selected reconciliation window; this is NOT proof money was lost).
- PAY104: DUPLICATE_EXTERNAL_REFERENCE (two provider rows with the same relevant business identity; do not silently pair both).

**Business caution:** A bank/provider net settlement can legitimately be less than the original charge because of fees, taxes, refunds or chargebacks. MVP fixtures compare gross amounts under a clearly documented synthetic-provider contract. Future versions model gross, fees and net separately. Avoid implying a status mismatch proves fraud or that the platform determines final cash ownership.

### Why not another CRUD project?
The central work is reconciliation correctness, conflict handling and traceability rather than routine customer or wallet CRUD. Success depends on rigorous matching rules, explicit states, PostgreSQL constraints, idempotency, transaction boundaries and repeatable tests.

## 3. GitHub reality check (researched December 2026)

| Existing open-source project | Publicly described capabilities | How SettleGuard should respond |
|---|---|---|
| mrioan/transaction-reconciliation | Plain Java core + Spring Boot web; compare two CSV files | Simple CSV diff is a baseline, not a differentiator. |
| rahulkumar-live/Bank-Reconciliation | Spring Boot/React, JWT, matching rules, dashboard and manual overrides | A React dashboard and JWT alone are insufficient differentiation. |
| kristikomini/batch-integration | Java 21/Spring Batch, restartable and idempotent high-volume processing | Treat scalable batch operation as optional later; test and measure claims. |
| ekoindia/reconciliation-app (Eko Recon) | Rich multi-format matching, exception workflows and auditability | Exception investigation is established industry practice, not new invention. |
| juspay/hyperswitch-reconciliation | Modular open-source payment reconciliation, auditable data | Demonstrates real demand; do not claim feature superiority. |
| lawale/settlement-reconciler | Three-way reconciliation and discrepancy classification (.NET) | Multi-source comparison is a possible extension, not MVP. |

**Honest differentiation:** a small, understandable Java implementation combining *deterministic evidence per exception + safe reprocessing + concurrency-safe investigation + deliberately seeded failure demonstrations*. This is project-level emphasis and verifiable engineering evidence, NOT a claim of global novelty. Repository README claims were reviewed, not independent implementations or benchmarks.

Sources: https://github.com/mrioan/transaction-reconciliation ; https://github.com/rahulkumar-live/Bank-Reconciliation ; https://github.com/kristikomini/batch-integration ; https://github.com/ekoindia/reconciliation-app ; https://github.com/juspay/hyperswitch-reconciliation ; https://github.com/lawale/settlement-reconciler

## 4. Final product boundaries and decisions

- **Project name:** SettleGuard — Explainable Settlement Reconciliation & Investigation.
- **Primary focus:** Java 21, Spring Boot, PostgreSQL, React/TypeScript; backend-heavy.
- **Architecture:** single modular monolith, package-by-feature, one local PostgreSQL database.
- **Data:** synthetic CSVs only; one synthetic provider, one currency (INR), clearly specified gross amount semantics.
- **Matching:** deterministic exact reference first, then compare amount/currency/status. No fuzzy auto-matching in MVP. An ambiguous reference becomes an exception, never a guessed match.
- **No Docker now**, no Kafka, Redis, Kubernetes, microservices, live payment gateway, real fund movement, generative AI or cloud deployment in MVP.
- **Learning:** AI/Codex may generate one file per step, but user must understand and approve each file and personally control Git.
- **Time goal:** demonstrable vertical slice rapidly; target full MVP + investigation before early January if progress permits; prioritize quality over number of features.

## 5. End-to-end user journey

1. Finance operator signs in (for first development slice, fixture-based APIs may temporarily precede auth; auth is required before final showcase).
2. Operator uploads **internal-payments.csv** (validated rows and stored metadata).
3. Operator uploads **provider-settlements.csv** (validated rows and stored metadata).
4. System calculates SHA-256 file content fingerprints, validates the file schema, rejects corrupt files, and deduplicates repeated ingestion within defined scope.
5. Operator starts a reconciliation run for selected batches and reporting window.
6. Backend matches unique references and classifies outcomes: MATCHED, MISSING_INTERNAL, MISSING_EXTERNAL, AMOUNT_MISMATCH, STATUS_MISMATCH, DUPLICATE_REFERENCE, AMBIGUOUS, INVALID_RECORD.
7. Backend persists immutable run results and the exact basis of each classification (source row IDs, field differences, rule version).
8. Dashboard summarizes matched/unmatched counts and allows evidence inspection.
9. Operator opens an exception, assigns/reviews it, adds notes, and marks it resolved with a reason; reconciliation data is unchanged.
10. Second operator trying to update stale investigation state receives a conflict (optimistic version check); audit history shows what happened.
11. Operator exports a results CSV or runs the exact same import/reconciliation again without duplicating source records or corrupting existing history.

**Interpretation rule:** a missing record is a reporting discrepancy within a selected dataset/window, not conclusive evidence of lost funds.

## 6. MVP scope — enforce this strictly

### Required (must work end-to-end)
- Import two synthetic CSV datasets through REST APIs, validate format and rows, and preserve import provenance.
- File-level idempotency: same byte-identical file, same organization/source/context -> recognized as already imported; unique constraints enforce correctness under concurrent uploads.
- Normalization: canonical transaction reference, INR monetary `BigDecimal` / PostgreSQL `NUMERIC`, known statuses, timestamps; no floating-point money.
- Deterministic one-to-one matching where references are unique on each side; duplicate references are isolated and flagged rather than matched arbitrarily.
- Reconciliation results stored with source record IDs, rule identifiers, expected/actual values, differences and timestamps.
- REST API to start a reconciliation and retrieve summary + paginated results/exception details.
- Investigation lifecycle OPEN -> IN_REVIEW -> RESOLVED -> REOPENED (with valid transition checks); operator notes, audit records, optimistic locking.
- Basic login/roles: OPERATOR can investigate, ADMIN can manage relevant users; filter data by tenant/organization or explicitly restrict to a single demo organization. Choose one security model before coding and enforce consistently.
- React dashboard: import screen, run screen, summary, exceptions, details and resolution history.
- Tests: duplicate import, missing/duplicate/mismatched rows, rerun, concurrent investigation update, rollback failure, authorization checks.
- README, schema diagram, API contracts, demo instructions, actual test results.

### Post-MVP only
- Multi-provider normalization templates, fee/gross/net calculations, partial refunds/chargebacks, three-way reconciliation.
- Background/async jobs, Spring Batch restartability for large files, cursor pagination, streaming and query-plan tuning.
- Advanced reconciliation rules, manual matching with a two-person approval, scheduled reconciliation, SLA/aging reports.
- Multi-tenant production hardening, secure file scanning, object storage, deployment and monitoring.
- Optional agentic AI that reads exception evidence and suggests investigation steps; NEVER automatically changes financial records.

## 7. Core technical design

### Component flow
```text
React finance dashboard
       |
   REST/JSON + auth
       v
Spring Boot (modular monolith)
  Import Controller -> File Validation -> Import Service -> PostgreSQL
  Reconciliation Controller -> Matching Engine -> Result Repository
  Exception Controller -> Investigation Service -> Audit Repository
       |
       v
 PostgreSQL: authoritative import, raw/normalized row, run, result, case and audit records
```

### Modules (packages under com.settleguard)
| Module | Owns | Key lesson |
|---|---|---|
| `auth` and `security` | login, permissions, request identity | Spring Security, JWT, ownership checking |
| `organization` | demo tenant context and authorization scope | secure boundaries |
| `imports` | file metadata, parsing, checksum, validation, raw row provenance | Java NIO, parsing, validation |
| `transactions` | normalized internal transaction records | JPA, constraints, SQL |
| `statements` | normalized external provider rows | schema modeling, DTOs |
| `reconciliation` | deterministic matching, runs, immutable results | HashMap/SQL joins, algorithm correctness |
| `investigation` | exception cases, transitions, notes, versions | transactions, optimistic locking |
| `audit` | who/when/what changed, append-only records | traceability |
| `reporting` | summaries, pagination, exports | aggregation/indexing |
| `common` | reusable errors, time, constants | clear boundaries |

Don't create all modules or classes upfront. Introduce files only when an approved vertical slice requires them.

### Suggested tables
- `organizations`, `users`, `organization_members` (can simplify to one organization + roles if schedule demands, documented explicitly).
- `import_batches` (`id`, `organization_id`, `source_type`, `file_sha256`, `original_name`, `row_count`, `status`, `created_at`, unique scope+fingerprint).
- `internal_transactions` (`id`, `batch_id`, `reference`, `gross_amount`, `currency`, `payment_status`, `occurred_at`, `source_row_number`).
- `provider_statement_rows` (`id`, `batch_id`, `reference`, `gross_amount`, `currency`, `provider_status`, `settled_at`, `source_row_number`).
- `reconciliation_runs` (`id`, `internal_batch_id`, `provider_batch_id`, `rule_version`, `window_start`, `window_end`, `status`, `created_at`, `completed_at`, unique identity for idempotent reruns or explicit rerun-versioning).
- `reconciliation_results` (`id`, `run_id`, `internal_row_id` nullable, `provider_row_id` nullable, `category`, `rule_code`, `expected_amount`, `actual_amount`, `difference`, `evidence_json`, `created_at`).
- `investigation_cases` (`id`, `result_id`, `status`, `assignee_id`, `resolution_code`, `version`, `updated_at`).
- `case_notes` (`id`, `case_id`, `author_id`, `note`, `created_at`).
- `audit_events` (`id`, `actor_id`, `action`, `entity_type`, `entity_id`, `old_state`, `new_state`, `timestamp`).

Store raw CSVs only if explicitly justified; raw row provenance is required for reproducibility. Use `NUMERIC(19,2)` for INR demo amounts with validation and timestamps with time zones. Add FK, CHECK, UNIQUE and read-path indexes via Flyway migrations. CSV formulas must be treated as untrusted when exporting spreadsheet-compatible files.

### Matching algorithm — v1 (explicit contract)
1. Filter relevant rows by imported batches and agreed reporting window; validate and normalize statuses and references.
2. Group internal and external rows by canonical reference. Avoid implicit reference collision across organizations, providers or batches.
3. For each reference in the union of keys: if either side has more than one candidate, classify as duplicate/ambiguous and do NOT auto-consume candidates.
4. Unique internal and unique provider candidate: compare currency, amount and normalized eligible statuses; produce MATCHED or a precise mismatch category.
5. Present on one side only: MISSING_EXTERNAL or MISSING_INTERNAL (bounded by the chosen window).
6. Save immutable results in a deterministic order; reconciling the same input and rule version should produce the same classification counts. Preserve tie and ambiguous cases for human review.
7. Keep reconciliation read-only with respect to imported financial records; resolving a case changes investigation metadata, not original sources.

Time complexity target for in-memory matching: O(n + m) average-time grouping/lookup for bounded datasets; memory O(n + m). For large datasets investigate SQL joins, pagination, streamed processing or Spring Batch, not premature performance claims.

### API sketch (`/api/v1`)
- `POST /auth/register`, `POST /auth/login` (authorization design to be approved)
- `POST /imports/internal`, `POST /imports/provider`
- `GET /imports/{id}`
- `POST /reconciliations` (internalBatchId, providerBatchId, window)
- `GET /reconciliations/{id}`
- `GET /reconciliations/{id}/results?category=&page=&size=`
- `GET /investigations/{id}`
- `PATCH /investigations/{id}` (expectedVersion, transition, reason)
- `POST /investigations/{id}/notes`
- `GET /investigations/{id}/audit`
- `GET /reports/reconciliations/{id}.csv`

Specify response codes (201 creation, 200 read, 400 invalid, 401 unauthenticated, 403 unauthorized, 404 unknown, 409 duplicate/conflict as appropriate, 422 rejected row/schema) and consistent error contracts before implementation.

## 8. Nonfunctional requirements and hard boundaries

- **Correctness:** never silently match ambiguous duplicate references. Every result has evidence.
- **Idempotency:** imports backed by database uniqueness, not only a Java `if` check. Define rerun behavior.
- **Atomicity:** no partially committed successful import or case transition; use transaction boundaries appropriately. For very large imports, use explicit batch statuses/chunks instead of falsely promising one giant transaction.
- **Security:** file-size limits, content validation, safe filenames, input validation, hashed passwords, least privilege, tenant ownership checks, sensitive log redaction; no secrets committed.
- **Performance:** baseline on 1k and 10k synthetic rows first; benchmark time and memory with known hardware/input sizes before claims.
- **Auditability:** old investigation changes remain discoverable, actor identity captured; no destructive changes to reconciled source records.
- **Testability:** deterministic datasets, fixture generators, negative/failure tests, PostgreSQL integration tests.
- **No real financial impact:** synthetic demo only; not PCI compliant or production ready.

## 9. Development milestones and acceptance gates

### Gate 0 — Documentation and environment (Days 1–2)
Create scope, AGENTS.md, schema/ERD, API contract, Spring Boot skeleton, local PostgreSQL connection, Flyway. Verify build starts and migration applies. **No Docker.**

### Gate 1 — The first vertical slice (Days 3–8)
Two file imports -> normalized DB records -> deterministic matching -> stored results -> API summary; include tests for missing/duplicate/amount mismatch and repeat upload. Simple API responses are sufficient before a full UI. This is the **first meaningful finished area**.

### Gate 2 — Operator workflow (Days 9–14)
JWT/roles and access checks; investigate exception, attach note, resolve/reopen, optimistic version protection and audit history. Test two concurrent editors and unauthorized access.

### Gate 3 — Full-stack demo (Days 15–19)
React import flow, reconciliation summary, exceptions list/details; pagination and clear error states. Demo from fresh database using seeded samples.

### Gate 4 — Engineering proof and portfolio (Days 20–25)
Add integration/failure tests, repeat-run test, one measured 10k-row benchmark, EXPLAIN analysis for relevant queries, architecture diagrams, API docs and 2-3 minute walkthrough. If schedule slips, protect Gates 1–2 and tests before optional UI polish.

**Stop conditions:** never add Kafka/Redis/AI until Gates 1–4 are dependable. Never call it completed based solely on controllers compiling.

## 10. Learning plan — one concept at a time

| Stage | Learn before/while implementing | Interview defense question |
|---|---|---|
| Files and imports | Java file streams, CSV parsing, validation, exceptions | Why not read every row into memory? |
| Database | relational modeling, FK/unique/check constraints, indexes, SQL joins | Which database constraint prevents duplicate imported files? |
| Spring Boot | request lifecycle, DI, DTOs, @Service, repositories, exception advice | Why separate entity and API DTO? |
| Matching | HashMap, HashSet, grouping, BigDecimal, complexity | How do you safely handle two records with the same reference? |
| Transactions | ACID, @Transactional, rollback, isolation | What happens if import fails halfway? |
| Investigation | optimistic locking, version conflicts, audit log | What if two operators resolve the same case? |
| Security | JWT, roles, ownership boundaries | Why isn't UI role hiding enough? |
| Tests and performance | JUnit, Mockito, real PostgreSQL tests, profiling, EXPLAIN | What actual failure did your test reproduce? |
| System design | modular monolith, sync vs async, batch processing | When would you add a background job instead of synchronous HTTP? |

Daily learning protocol: **20–30 min concept -> one approved file -> 10 min code walkthrough -> run smallest test -> answer 2 interview questions -> you commit when satisfied.** Maintain a `docs/learning-log.md` to describe key concepts in your own words after approval.

## 11. Codex rules — STRICT and non-negotiable

1. This document is the authoritative plan. The assistant must not restart idea selection or swap domains.
2. **Do not code until the user authorizes the first file.** Start new chat by explaining day 1 and proposing the first file only.
3. Inspect current repository and list planned files, but **create or edit exactly ONE file per approval cycle**.
4. After every file, explain purpose, classes/functions, connections, Java/Spring/SQL concepts, testing commands and limitations.
5. **STOP. Ask: "Please review this file. May I proceed to the next file?"** No automatic next-file work.
6. User reviews and personally runs Git stage/commit/push; Codex **must never run `git add`, `git commit`, `git push` or deploy**.
7. Codex must not generate multiple files indirectly via Spring Initializr, shell scripts, code generators or auto-formatters without permission. If a command would touch multiple files, ask first or split the task.
8. If the user requests correction, edit only the current authorized file, then stop again.
9. Respect user choice **no Docker now**. Install/run PostgreSQL locally; no Kafka/Redis for MVP.
10. No invented test results, simulated customers or performance metrics presented as achievements.
11. Preserve existing EventRelay repository; SettleGuard lives in a separate repo.
12. Never create, claim or use a real bank/payment integration for demos; use synthetic data.
13. Review security implications of file upload and export. Never expose credentials or sensitive values.
14. Keep answers simple, technically accurate and tied to code actually written.

**Suggested first files once authorized:** `AGENTS.md`, `docs/requirements.md`, `docs/data-contract.md`, `docs/database-design.md`, `backend/pom.xml`, `backend/src/main/java/com/settleguard/SettleGuardApplication.java`, `backend/src/main/resources/application.yml`, first Flyway migration. Each is a separate approval gate; adjust order to current workspace.

## 12. Proof that makes it resume-worthy

Before replacing the healthcare appointment project on a Java resume, require:
- Runnable demo with sample input files and clear expected results.
- Measured tests for wrong schema, duplicate references, mismatch, missing record, repeated import, rerun, and stale operator update.
- SQL schema and constraint explanation; API README; screenshots or demo video.
- Evidence showing why one matching algorithm was chosen, and its limitations.
- An actual measured benchmark (input rows, hardware, elapsed time, peak memory if measured), even if results are modest.
- Honest documentation of incomplete features and unresolved bugs.

**Resume bullets are templates, not current claims:**
- "Built a Java/Spring Boot reconciliation platform that compares synthetic internal payment records against provider settlements, classifies discrepancies, and exposes evidence-backed investigation APIs."
- "Designed PostgreSQL constraints and idempotent imports, with automated tests validating duplicate uploads, matching ambiguity, and failure handling."
- "Implemented concurrency-safe exception updates using optimistic locking and an auditable investigation lifecycle."

Only use a bullet once verified and use real measurements instead of invented numbers.

## 13. Assessment for 8–13 LPA ambitions

**Verdict: Good to strong *if executed well*.** The project is aligned with skills advertised for Java roles: Java fundamentals, Spring Boot, REST, SQL, database design, concurrency, testing, and maintainability. A plain CSV comparison or polished CRUD UI would be weak for high-target interviews; robust failure tests, query reasoning, code ownership, and a credible demo make the difference.

**Do not claim:** that a project guarantees 13 LPA, that its scope is industry-unique, that it is production-grade, or that your resume has a validated ATS score without a specific job description. Compensation is determined by employer, interview performance and other factors. Continue DSA, Java/DBMS/OS/CN revision, applications and mock interviews in parallel.

**Portfolio recommendation:** when SettleGuard is complete, use it as the primary Java project; retain SecretGuard as a complementary ML/security project and keep crowdfunding as a possible third Java/full-stack project where role-relevant. Replace the healthcare appointment project only after SettleGuard's end-to-end tests and demo exist.

Example public job descriptions emphasizing these abilities: https://synechron.wd1.myworkdayjobs.com/en-US/SynechronCareers/job/Java-Developer---Core-Java--Multithreading--SQL--Database-Design---Spring-Boot_JR1043207 and https://synechron.wd1.myworkdayjobs.com/SynechronCareers/job/Hyderabad--Eco-Park/Full-Stack-Java-Developer---Spring-Boot--Angular-React---Microservices_JR1044358 . These roles do not imply fresher eligibility or a particular salary.

## 14. Future scope, only after an interview-ready core

1. **Realistic settlement accounting:** gross/fee/tax/net model, refund and chargeback lifecycle, late-arriving statements.
2. **Batch reliability:** Spring Batch, chunk commits, retries, restartability, staging/quarantine and progress endpoints.
3. **System design:** async jobs, work claims, bounded concurrency, operational metrics, query-plan tuning and capacity tests.
4. **More data sources:** provider adapters, standardized canonical schema, three-way comparison; avoid treating probable matches as confirmed.
5. **Governance:** maker-checker approval, case assignment SLA and stronger tenant isolation.
6. **Agentic AI extension (separate future milestone):** tool-calling assistant that reads existing evidence and proposes explanations; explicit human approval and no financial mutation by agent.

## 15. First demo scenario and exact success checklist

**Fixtures:** two synthetic CSV files containing PAY101-104 as described above. Create a known test calendar window where all four internal records are eligible and the provider contract reports gross INR values with no fees.

**Demo:** import internal -> import provider -> run -> show 1 MATCHED, 1 AMOUNT_MISMATCH, 1 MISSING_EXTERNAL, and an explicitly isolated duplicate-provider-reference exception. Exact summary counting rules must be specified once and tested consistently (count references vs rows carefully). Re-upload same exact provider file -> no duplicated source records. Try resolving same exception from two sessions using stale version -> one accepted update and one HTTP 409 conflict. Show audit trail and one exported report. Restart service and show persistence.

**Minimum technical proof:** database unique indexes and FK checks, integration tests using real local/test PostgreSQL, reproducible sample data, no false claims of lost money.

## 16. Paste this exact starter prompt into a NEW CHAT

> I am building **SettleGuard — Explainable Settlement Reconciliation & Investigation**, a Java 21 + Spring Boot + PostgreSQL + React/TypeScript full-stack portfolio project. The attached `SettleGuard_Master_Project_Handoff` is the **authoritative specification**. My goal is to gain strong Java backend, SQL, concurrency and system design knowledge while preparing for Java developer interviews by February 2027. Do not suggest alternative project ideas and do not code yet. Read the document carefully, summarize the first vertical slice and show the exact Day 1 sequence. I use Codex for implementation but must understand each file. **Create or modify exactly one file per approval step; explain it and stop before any next file; ask me for explicit approval. I personally review and handle ALL Git staging, commits and pushes. Never auto-commit or modify multiple files. No Docker, Kafka or Redis now.** Work with synthetic data. Prioritize the first working reconciliation flow and tests over boilerplate. Begin by proposing the first file and explaining why, without creating it until I authorize.

---
**End of final handoff.** This is a project plan, not a report of implemented functionality. Refer back to its scope whenever features drift.
