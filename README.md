# SettleGuard — Settlement Reconciliation & Investigation Platform

SettleGuard is a Java and React portfolio application for finance operations teams investigating differences between a business's payment records and a provider's settlement statement. It imports **synthetic INR data**, reconciles exact references using versioned rules, preserves evidence for every result, and supports an auditable investigation workflow. It is a local demonstration application.

## Problem and solution

A spreadsheet can show that two totals differ, but it is harder to explain which source rows caused a mismatch, whether a reference was duplicated, and who resolved an exception. SettleGuard keeps the original records and reconciliation findings intact while operators investigate them. The signature fixture produces a match (PAY101), a gross amount difference (PAY102), a missing provider record (PAY103), and two provider candidates for one reference (PAY104). Duplicate candidates are flagged without arbitrary pairing.

## Implemented features

- Validate bounded UTF-8 internal and provider CSVs, store normalized rows and retain source row provenance.
- Reuse byte-identical imports through SHA-256 fingerprints and database uniqueness.
- Reconcile selected batches in a half-open UTC window using deterministic reference rules.
- Show paginated findings, rule explanations, candidates and exact INR decimal strings.
- Open, assign, review, resolve and reopen cases with versioned notes and transactional audit history.
- Export scoped, safely encoded CSV reports and rediscover prior batches, runs and cases.
- Authenticate ADMIN and OPERATOR accounts with BCrypt passwords and short-lived JWTs.

## Architecture

```mermaid
flowchart LR
  UI[React and TypeScript] -->|REST and bearer token| API[Spring Boot modular monolith]
  API --> IMP[CSV imports]
  API --> REC[Reconciliation]
  API --> CASE[Investigations and audit]
  API --> AUTH[Authentication]
  API --> REP[CSV reports]
  IMP --> DB[(PostgreSQL)]
  REC --> DB
  CASE --> DB
  AUTH --> DB
  REP --> DB
```

The backend uses Java 21, Spring Boot 4.2, Maven, Spring Security, Spring Data JPA, Hibernate, JDBC, Flyway and PostgreSQL 17. The client uses React 19, TypeScript, Vite, Axios and TanStack Query. Features live under `com.settleguard`. Controllers handle HTTP, services hold transaction and business rules, and PostgreSQL constraints arbitrate concurrent claims and versioned writes. Flyway V1–V5 creates the one-organization schema with users, import batches, typed source rows, runs, results, cases, notes and audit events. Money uses `BigDecimal` and `NUMERIC(19,2)`. [Architecture and diagrams](docs/architecture.md)

## Application workflow

1. Bootstrap one ADMIN locally, then create two OPERATOR accounts.
2. Upload synthetic internal and provider CSVs. Repeating identical bytes returns the original batch ID.
3. Choose the batches and UTC window, then run reconciliation. Repeating the request returns the completed run.
4. Review PAY102's `−100.00 INR` provider-minus-internal difference and PAY104's two provider candidates.
5. Open PAY102 as a case, record decisions and notes, then inspect its audit versions. A stale second operator receives `409 STALE_VERSION` and reviews the winning change before retrying.
6. Download the report and retrieve the same records after a backend restart.

Imported rows and reconciliation evidence remain unchanged when a case is updated. The authenticated principal supplies the organization and actor. ADMIN manages users, while OPERATOR handles the financial workflow. The frontend keeps its bearer token in memory and clears cached server state when the session ends. [Security model](docs/security-model.md) · [API contract](docs/api-contract.md)

## Application screenshots

These captures come from the verified local Chrome workflow with synthetic accounts and records.

| Operator overview | Reconciliation findings |
| --- | --- |
| ![Operator overview with one match and three exceptions](docs/screenshots/02-operator-dashboard.png) | ![Reconciliation result summary](docs/screenshots/05-reconciliation-summary.png) |

[Login](docs/screenshots/01-login.png) · [CSV imports](docs/screenshots/03-import-workflow.png) · [Duplicate evidence](docs/screenshots/06-duplicate-evidence.png) · [Investigation](docs/screenshots/07-investigation-detail.png) · [Audit history](docs/screenshots/08-audit-history.png) · [Stale-version conflict](docs/screenshots/09-stale-version-conflict.png) · [ADMIN user management](docs/screenshots/10-admin-user-management.png)

## Verified measurements

The Feature 15 benchmark used three fresh synthetic executions per size on a local i5-1235U, Java 21.0.6 and PostgreSQL 17.4. These figures are medians of reconciliation API latency.

| Input | Before batching | With batching |
| --- | ---: | ---: |
| 1,000 rows per source | 697 ms | 412 ms |
| 5,000 rows per source | 2,648 ms | 1,965 ms |
| 10,000 rows per source | 4,720 ms | 3,365 ms |
| 20,000 distinct references across both sources | 8,730 ms | 5,907 ms |

Hibernate traced 22 executed batches of 50 inserts for 1,100 results. Route loading reduced the initial JavaScript chunk from 540,288 to 493,719 bytes, while total generated JavaScript rose slightly. Java heap peaks were not measured reliably. These local results do not establish production throughput. [Methods, ranges, regressions and SQL plans](docs/performance/benchmark-report.md)

## Verification

The latest full gate passed **140 backend tests**, including **44 PostgreSQL integration tests**, and **34 frontend unit and component tests**. The production frontend build and packaged Chrome system workflow passed. The browser run covered imports, reconciliation, case concurrency, report download, restart persistence, four viewport sizes and targeted accessibility checks. [System verification](docs/verification/system-verification-report.md) · [Requirements traceability](docs/verification/requirements-traceability.md)

## Local setup

Use JDK 21, Maven 3.9, PostgreSQL 17, Node 24 and npm 11 on Windows. Create a dedicated local `settleguard` database and owner, then set `SETTLEGUARD_DB_PORT`, `SETTLEGUARD_DB_USER`, `SETTLEGUARD_DB_PASSWORD`, `SETTLEGUARD_JWT_KEY` and `SETTLEGUARD_CORS_ORIGINS` in the backend shell. Create a separate `settleguard_test` database for the full Maven suite. Secrets are entered locally. The [runbook](docs/demo-runbook.md) shows the database and environment setup and defines `$maven` and `$java` for these commands.

```powershell
& $maven -B -ntp -f backend/pom.xml clean verify
& $java -jar backend/target/settleguard-backend-0.1.0-SNAPSHOT.jar --bootstrap-admin demo_admin
& $java -jar backend/target/settleguard-backend-0.1.0-SNAPSHOT.jar
```

The bootstrap command prompts for the ADMIN password in an interactive console. In another shell, build and preview the frontend.

```powershell
Set-Location frontend
npm.cmd ci
npm.cmd run build
npm.cmd run preview
```

Open `http://localhost:5173` and follow the [setup and synthetic demo runbook](docs/demo-runbook.md) for database commands, environment values, fixture paths and exact actions. The [API contract](docs/api-contract.md) describes endpoints.

## Limits and documentation

The MVP supports one demo organization, one synthetic provider format and gross INR comparisons. A missing record means no match in the chosen data and window. It does not establish a lost payment. CSV input and report output are bounded and buffered. Reconciliation runs synchronously. Local HTTP, process-local login throttling, no token refresh or individual-token denylist, and application-level audit immutability limit deployment readiness. There is no live payment integration or production compliance claim.

[Project completion and documentation index](docs/PROJECT_COMPLETION.md) · [Learning roadmap](docs/learning/00-study-roadmap.md) · [Interview handbook](docs/portfolio/interview-handbook.md) · [Resume summary](docs/portfolio/resume-project.md) · [Demo script](docs/portfolio/demo-script.md) · [Development log](docs/development-log.md)
