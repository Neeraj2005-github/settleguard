# SettleGuard architecture

SettleGuard is a Java 21 modular monolith for one synthetic demo organization. The React and TypeScript client calls a Spring Boot REST API. PostgreSQL is the source of truth. Flyway V1–V5 defines the schema. The backend groups code by feature under `com.settleguard`. Controllers validate HTTP requests, services own business and transaction boundaries, repositories and JDBC clients access the database, and response records keep API data separate from JPA entities.

## System

```mermaid
flowchart LR
  UI[React routes and TanStack Query] -->|HTTP JSON, CSV, bearer token| SEC[Spring Security filter chain]
  SEC --> API[Spring MVC controllers]
  API --> AUTH[auth and security]
  API --> IMP[imports]
  API --> REC[reconciliation]
  API --> INV[investigation and audit]
  API --> REP[reporting]
  IMP --> TX[transactions and statements]
  REC --> IMP
  REC --> TX
  INV --> REC
  INV --> AUTH
  INV --> AUD[audit]
  REP --> REC
  AUTH --> PG[(PostgreSQL)]
  IMP --> PG
  TX --> PG
  REC --> PG
  INV --> PG
  AUD --> PG
```

`auth` manages users, BCrypt credentials, login, account changes and the offline ADMIN bootstrap. `security` validates JWTs and maps the authenticated principal. `imports` owns CSV validation, fingerprints and batch claims. `transactions` and `statements` own normalized source rows and window reads. `reconciliation` owns rule v1, run identity, findings and ordered result pages. `investigation` owns case transitions and versioned notes. `audit` appends case changes in the caller's transaction. `reporting` serializes scoped completed runs as safe CSV. `common` maps errors and discovery pages.

```mermaid
erDiagram
  ORGANIZATIONS ||--o{ USERS : scopes
  ORGANIZATIONS ||--o{ IMPORT_BATCHES : scopes
  IMPORT_BATCHES ||--o{ INTERNAL_TRANSACTIONS : internal_rows
  IMPORT_BATCHES ||--o{ PROVIDER_STATEMENT_ROWS : provider_rows
  IMPORT_BATCHES ||--o{ RECONCILIATION_RUNS : selected_batch
  RECONCILIATION_RUNS ||--o{ RECONCILIATION_RESULTS : findings
  RECONCILIATION_RESULTS ||--o| INVESTIGATION_CASES : investigated_by
  INVESTIGATION_CASES ||--o{ CASE_NOTES : notes
  INVESTIGATION_CASES ||--o{ AUDIT_EVENTS : versions
  USERS ||--o{ CASE_NOTES : authors
  USERS ||--o{ AUDIT_EVENTS : actors
  ORGANIZATIONS { uuid id PK }
  USERS { uuid id PK uuid organization_id FK string role bigint credential_version }
  IMPORT_BATCHES { uuid id PK uuid organization_id FK string source_type bytea file_sha256 }
  INTERNAL_TRANSACTIONS { uuid id PK uuid batch_id FK decimal gross_amount int source_row_number }
  PROVIDER_STATEMENT_ROWS { uuid id PK uuid batch_id FK decimal gross_amount int source_row_number }
  RECONCILIATION_RUNS { uuid id PK uuid internal_batch_id FK uuid provider_batch_id FK string rule_version }
  RECONCILIATION_RESULTS { uuid id PK uuid run_id FK string reference string category jsonb evidence_json }
  INVESTIGATION_CASES { uuid id PK uuid result_id FK bigint version string status }
  CASE_NOTES { uuid id PK uuid case_id FK uuid author_id FK }
  AUDIT_EVENTS { uuid id PK uuid case_id FK uuid actor_id FK bigint case_version }
```

The migration files define composite organization foreign keys, unique batch fingerprints, unique run identity, one result per canonical reference and ordinal, one case per finding, and one audit event per case version. Gross amounts and differences use `NUMERIC(19,2)`. Source row numbers and JSONB evidence preserve provenance. The diagram compresses typed keys and checks. [Database design](database-design.md)

## CSV ingestion

```mermaid
sequenceDiagram
  actor Operator
  participant Controller as ImportController
  participant Parser as CsvImportParser
  participant Writer as ImportBatchWriter
  participant Claim as ImportBatchClaim
  participant DB as PostgreSQL
  Operator->>Controller: POST synthetic CSV with bearer
  Controller->>Parser: Validate bytes and rows
  Parser-->>Writer: Normalized rows and SHA-256 fingerprint
  Writer->>Claim: Insert organization and source scoped claim
  Claim->>DB: INSERT ON CONFLICT DO NOTHING
  alt New fingerprint
    Writer->>DB: Insert batch and all source rows in one transaction
    Writer-->>Operator: 201 and batch ID
  else Identical bytes already committed
    Writer->>DB: Read existing batch after conflict wait
    Writer-->>Operator: 200 and same batch ID
  end
```

`ImportService.upload` calls `CsvImportParser` before `ImportBatchWriter.writeInternal` or `writeProvider` enters its database transaction. The parser caps each file at 5 MiB and 10,000 data rows, validates UTF-8, fields and INR decimal amounts. `ImportBatchClaim.insert` and the V2 unique constraint arbitrate concurrent identical uploads. A failed insert rolls back the batch and rows together. The process buffers each bounded input and its decoded rows.

## Reconciliation

```mermaid
sequenceDiagram
  actor Operator
  participant Controller as ReconciliationController
  participant Service as ReconciliationService
  participant Engine as ReconciliationEngine
  participant Tx as ReconciliationTransactions
  participant DB as PostgreSQL
  Operator->>Controller: POST batch IDs and UTC window
  Controller->>Service: run scoped request
  Service->>DB: Validate batches and find completed identity
  alt Completed run exists
    Service-->>Operator: 200 and existing run
  else Fresh request
    Service->>DB: Read eligible source rows in half-open window
    Service->>Engine: Group and classify canonical references
    Engine-->>Tx: Ordered immutable findings
    Tx->>DB: Claim unique run identity
    alt Claim won
      Tx->>DB: Insert findings in JDBC batches of 50
      Tx->>DB: Mark run completed in same transaction
      Tx-->>Operator: 201 and completed run
    else Concurrent request won
      Tx->>DB: Read winner's committed run
      Tx-->>Operator: 200 and same run
    end
  end
```

`ReconciliationEngine.reconcile` groups by exact canonical reference, checks duplicate or ambiguous candidate sets before one-to-one comparisons, and sorts references for stable output. Money uses `BigDecimal`. The agreed synthetic contract compares provider and internal gross INR amounts. The difference is provider minus internal. `ReconciliationTransactions.persist` keeps the run claim, all findings, and completion atomic. It flushes and clears managed results every 50 inserts. Two callers can compute the same output, while the V3 unique run identity lets only one persist it. Findings never update imported rows.

## Authentication and protected requests

```mermaid
sequenceDiagram
  actor User
  participant UI as React AuthProvider
  participant Auth as AuthController
  participant Tokens as JwtTokens
  participant Filter as ApiSecurity filter chain
  participant DB as Users table
  User->>UI: Sign in
  UI->>Auth: POST /auth/login
  Auth->>DB: Find active scoped account and BCrypt verify
  Auth->>Tokens: Issue short-lived HS256 token
  Tokens-->>UI: Bearer token
  UI->>Filter: GET /auth/me with bearer
  Filter->>Tokens: Verify signature, claims and expiry
  Filter->>DB: Reload active user and credential version
  Filter-->>UI: Scoped account profile
  UI->>Filter: Protected request with bearer
  Filter-->>UI: Role and organization scoped result
```

`ApiSecurity` permits login and minimal health, assigns ADMIN access to user management, OPERATOR access to financial workflows, and denies other routes. It validates issuer, audience, algorithm, active account and credential version on protected requests. `AccountPrincipal` supplies the demo organization and actor. The frontend keeps the bearer in memory, cancels requests and clears TanStack Query cache on sign-out or session invalidation. Password changes and deactivation invalidate earlier credentials. Login throttling is process local. [Security model](security-model.md)

## Concurrent case updates

```mermaid
sequenceDiagram
  actor One as Operator one
  actor Two as Operator two
  participant Service as InvestigationService
  participant Case as InvestigationCase
  participant Audit as AuditService
  participant DB as PostgreSQL
  One->>Service: Read case version 5
  Two->>Service: Read case version 5
  One->>Service: PATCH with expectedVersion 5
  Service->>Case: Validate transition and update
  Service->>DB: Flush optimistic version 6
  Service->>Audit: Append version 6 event
  DB-->>One: 200 committed
  Two->>Service: Add note with expectedVersion 5
  Service->>DB: Compare and advance parent case version
  DB-->>Two: 409 STALE_VERSION
  Two->>Service: Reload, review, retry at version 6
  Service->>DB: Insert note and append version 7 audit event
  DB-->>Two: 201 committed
```

`InvestigationCase` has a JPA `@Version`. `InvestigationService.update` flushes before appending audit. `addNote` uses a conditional parent version advance, since a note also changes case history. `AuditService.append` requires the caller's transaction. V5 enforces unique case versions in audit. A stale request leaves case, note and audit unchanged, and the React conflict view preserves the draft for an explicit retry. [Concurrency study notes](learning/10-concurrency-optimistic-locking-audit.md)
