# SettleGuard — Settlement Reconciliation & Investigation Platform

SettleGuard is a planned full-stack portfolio project for investigating differences between an organization's payment records and a provider's settlement statement. It is a learning and demonstration system, not a payment processor or production finance product.

## Problem and proposed solution

Internal records and provider statements can differ because of missing rows, duplicate references, amount or status differences, and reporting delays. A simple comparison can hide ambiguity and leave little evidence for an operator. A missing statement row within a selected window is a reporting discrepancy, not proof that money was lost.

The planned application will import and validate two CSV datasets, normalize records, and reconcile unique references using deterministic rules. Duplicate and ambiguous references will be isolated instead of guessed. Stored results will include source-row evidence and rule identifiers. Authorized operators will investigate exceptions with notes, resolutions, concurrency protection, and an audit trail. Imports and reconciliation reruns will have defined idempotency behavior.

The MVP uses one demo organization, one synthetic provider, INR, and a documented gross-amount comparison contract. Only synthetic financial data may be used. There are no real payment, bank, refund, or fund-movement integrations.

## Target users

Finance operations analysts, payment operations teams, small SaaS merchants, and developers investigating payment-report differences.

## Planned MVP

- REST import of internal payment and provider statement CSVs with validation, provenance, and file-level deduplication.
- Deterministic matching and evidence-backed matched, missing, mismatched, duplicate, or ambiguous outcomes.
- Stored run summaries, paginated results, exception details, and CSV export.
- Authentication and OPERATOR/ADMIN authorization for the single demo organization.
- Investigation transitions, notes, optimistic locking, and append-only audit history.
- React dashboard for imports, runs, summaries, exceptions, and resolution history.
- Unit and real PostgreSQL integration tests for correctness, failures, idempotency, concurrency, and authorization.

## Planned technology and architecture

| Layer | Technology |
| --- | --- |
| Backend | Java 21, Spring Boot, Maven, Spring Web, Spring Data JPA, validation, Spring Security |
| Database | Local PostgreSQL and Flyway |
| Frontend | React and TypeScript |
| Tests | JUnit, Mockito, PostgreSQL integration tests |

The design is a modular monolith with packages by feature under `com.settleguard`. React will call a REST API; PostgreSQL will be the source of truth for imports, normalized rows, reconciliation results, investigations, and audit events. API DTOs will be separate from database entities. Docker, Kafka, Redis, Kubernetes, microservices, and AI features are outside the MVP.

## Development milestones

1. **Gate 0 — Foundation:** scope, contracts, schema design, backend skeleton, local PostgreSQL connection, first Flyway migration.
2. **Gate 1 — First vertical slice:** two CSV imports, normalized records, matching, stored results, summary API, core tests.
3. **Gate 2 — Operator workflow:** authentication, roles, investigations, optimistic locking, audit history, access tests.
4. **Gate 3 — Full-stack demo:** React flows and reproducible synthetic demo data.
5. **Gate 4 — Engineering proof:** failure tests, measured benchmark, query analysis, API and demo documentation.

## Current implementation status

**Repository migration is in progress.** The repository contains the SettleGuard handoff documents and a small backend scaffold copied from EventRelay. The Maven coordinates, application configuration, and Java package/class names still require migration. There is no SettleGuard API, frontend application, Flyway migration, authentication, or reconciliation implementation. Application startup and tests have not been verified for SettleGuard. The planned features above are not completed features.

## Repository structure

| Path | Current role |
| --- | --- |
| `backend/` | Spring Boot scaffold awaiting SettleGuard migration |
| `frontend/` | Placeholder for React |
| `docs/` | Project handoff, implementation contracts and development log |
| `tests/` | Placeholder for cross-component tests |
| `infra/` | Empty placeholder; no container or deployment setup is planned for the MVP |
| `.github/workflows/` | Placeholder for future CI |
| `AGENTS.md` | Development and manual commit rules |

Development will use local PostgreSQL. The Java 21 toolchain, Maven, database setup, build, and startup must be verified in a later authorized milestone. Do not use real financial records or credentials in this repository.

## Project documentation

- [Project handoff](docs/SettleGuard_Master_Project_Handoff.md)
- [Requirements and architecture](docs/requirements.md)
- [Security model](docs/security-model.md)
- [CSV and reconciliation contract](docs/data-contract.md)
- [Database design](docs/database-design.md)
- [API contract](docs/api-contract.md)
- [Development log](docs/development-log.md)
