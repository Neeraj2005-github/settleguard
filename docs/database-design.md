# PostgreSQL database design

## Conventions and ownership

All IDs are application-generated UUIDs. Columns are NOT NULL unless marked nullable. Every table has `created_at TIMESTAMPTZ DEFAULT now()`. Mutable tables also have `updated_at TIMESTAMPTZ DEFAULT now()`, set on each application update. Money uses `NUMERIC(19,2)`. Scoped lookups always include `organization_id`; composite foreign keys enforce matching organization on relationships. Where referenced, parent tables have UNIQUE `(organization_id,id)` or the longer key listed below. Foreign keys use NO ACTION without cascading deletes. Seed one organization with `slug='demo'` through Flyway; the unique slug and check permit only that organization. No membership join table is needed.

Retain all records for the life of the demo database. There are no row deletion or purge endpoints. Accounts can be deactivated, which retains attribution. Imports, rows, completed runs/results, notes, and audit events are append-only after commit. The maintenance owner may reset the dedicated synthetic database outside application operation. Keep the Flyway owner separate from the application role. Grant runtime SELECT/INSERT as needed and narrow UPDATE grants for users, cases and columns finalized inside import/run transactions. Revoke runtime DELETE and audit UPDATE.

## Tables

**organizations** — demo ownership root. `id UUID PK, slug VARCHAR(32), name VARCHAR(100), created_at`. UNIQUE(slug), CHECK slug = 'demo' and name nonblank. Immutable. Slug index supports identity bootstrap.

**users** — login and actor identity. `id UUID PK, organization_id UUID FK organizations, username VARCHAR(64), password_hash VARCHAR(100), role VARCHAR(16), active BOOLEAN DEFAULT true, credential_version BIGINT DEFAULT 0, created_at, updated_at`. UNIQUE(organization_id,id), UNIQUE(organization_id,username); check username format per security contract, role ADMIN/OPERATOR, credential_version ≥ 0. The username key supports login and ordered user listings. No role change API. Seed organization only, and bootstrap ADMIN separately.

**import_batches** — accepted file fingerprints and metadata. `id UUID PK, organization_id UUID FK organizations, source_type VARCHAR(8), file_sha256 BYTEA, original_name VARCHAR(255), file_size INTEGER, row_count INTEGER, created_at`. UNIQUE(organization_id,source_type,file_sha256) handles upload identity; UNIQUE(organization_id,id,source_type) supports typed foreign keys. Check source INTERNAL/PROVIDER, digest length 32, file size 1–5242880, row count 1–10000 and nonblank filename. Source and run references use the typed key. A committed batch is accepted by definition. Before Gate 2 there is no persistent user identity. Import attribution is batch provenance, with request actor recorded in sanitized application telemetry rather than a batch FK.

**internal_transactions** — normalized internal rows and evidence provenance. `id UUID PK, organization_id UUID, batch_id UUID, source_type VARCHAR(8) DEFAULT 'INTERNAL', reference VARCHAR(64), raw_reference TEXT, gross_amount NUMERIC(19,2), currency CHAR(3), payment_status VARCHAR(16), occurred_at TIMESTAMPTZ, source_row_number INTEGER, raw_fields JSONB, created_at`. Composite FK (organization_id,batch_id,source_type) to import_batches. CHECK type INTERNAL, reference matches uppercase canonical pattern, amount ≥ 0, currency INR, status CAPTURED/FAILED/PENDING, row number 2–10001 and raw_fields is an object of decoded original columns. UNIQUE(organization_id,batch_id,source_row_number) supports ordered reads. Index (organization_id,batch_id,occurred_at) for interval filtering. No uniqueness on reference.

**provider_statement_rows** — normalized provider rows. Same columns, constraints and purpose as internal_transactions except source type defaults to and must equal PROVIDER, `provider_status VARCHAR(16)` is SETTLED/REJECTED/PENDING, and `settled_at TIMESTAMPTZ` replaces occurred_at in both schema and interval index.

**reconciliation_runs** — immutable completed run metadata. `id UUID PK, organization_id UUID FK organizations, internal_batch_id UUID, internal_source_type VARCHAR(8) DEFAULT 'INTERNAL', provider_batch_id UUID, provider_source_type VARCHAR(8) DEFAULT 'PROVIDER', window_start TIMESTAMPTZ, window_end TIMESTAMPTZ, rule_version VARCHAR(32), internal_rows INTEGER, provider_rows INTEGER, completed_at TIMESTAMPTZ nullable while writing, created_at`. Check fixed source types, typed FK for each batch, start < end, nonblank rule version, each row count 0–10000, and completed_at ≥ created_at when set. UNIQUE(organization_id,id) for result FK and scoped retrieval. UNIQUE(organization_id,internal_batch_id,provider_batch_id,window_start,window_end,rule_version) enforces run identity. Stamp completed_at before committing. Only completed runs are exposed. Compute summary counts from indexed results, avoiding duplicate counters.

**reconciliation_results** — one immutable finding per reference. `id UUID PK, organization_id UUID, run_id UUID, reference VARCHAR(64), ordinal INTEGER, category VARCHAR(24), rule_code VARCHAR(40), expected_amount NUMERIC(19,2) nullable, actual_amount NUMERIC(19,2) nullable, amount_delta NUMERIC(19,2) nullable, evidence_json JSONB, created_at`. Composite FK (organization_id,run_id) to reconciliation_runs. UNIQUE(organization_id,id), UNIQUE(organization_id,run_id,reference), UNIQUE(organization_id,run_id,ordinal), and INDEX(organization_id,run_id,category,ordinal) for filters and counts. Check reference format, ordinal 1–20000, category/rule pairs per data contract (INVALID_RECORD reserved, no persisted rule in v1), evidence object, and all amounts present for unique-pair categories only, with delta equal to actual minus expected. Evidence holds ordered internal/provider candidate arrays with source UUIDs and record numbers, the expected/actual statuses for unique pairs, and mismatch codes. JSONB permits variable candidate lists. Candidate IDs inside JSON are validated by constructing them only from the immutable, scoped inputs of that run in the same transaction. No GIN index or query by evidence is needed in v1.

**investigation_cases** — one optional case per nonmatched result, opened explicitly. `id UUID PK, organization_id UUID, result_id UUID, status VARCHAR(16) DEFAULT 'OPEN', assignee_id UUID nullable, resolution_reason VARCHAR(500) nullable, version BIGINT DEFAULT 0, created_at, updated_at`. Composite FK to result and optional scoped assignee to users. UNIQUE(organization_id,id) and UNIQUE(organization_id,result_id). Check status OPEN/IN_REVIEW/RESOLVED/REOPENED, version ≥ 0 and nonblank resolution reason present only for RESOLVED. Service validates result category and active OPERATOR assignment. Deactivation retains prior assignment for historical visibility.

**case_notes** — immutable operator notes. `id UUID PK, organization_id UUID, case_id UUID, author_id UUID, body VARCHAR(2000), created_at`. Scoped FK to cases and users. Check nonblank body. Index (organization_id,case_id,created_at,id) supports stable chronological paging.

**audit_events** — append-only case history. `id UUID PK, organization_id UUID, case_id UUID, actor_id UUID, action VARCHAR(24), case_version BIGINT, before_state JSONB nullable, after_state JSONB, created_at`. Scoped FK to cases and users. Actions CASE_OPENED, CASE_UPDATED, NOTE_ADDED. Check version ≥ 0, before_state null only for CASE_OPENED, and state payloads are objects. UNIQUE(organization_id,case_id,case_version) supports stable audit paging and one event per successful mutation. Store relevant status, assignee, resolution and transition reason or note ID as applicable. Preserve password and token confidentiality. Use relational columns for lookup keys and JSONB for variable state snapshots.

## Transactions and concurrency

- Parse/hash/validate outside a write transaction. In READ COMMITTED, claim import identity with a targeted INSERT ON CONFLICT DO NOTHING RETURNING id against the fingerprint key. The winner inserts all rows and commits. A contender waits on the key then selects the committed batch in a subsequent statement and returns it. If the winner rolls back, a contender may insert and proceed. Do not catch a uniqueness error and continue inside an aborted transaction.
- Select immutable inputs and compute results before opening the write transaction. Claim the run using the same insert-or-read pattern on the run identity. The winner inserts results, stamps completion and commits, or rolls back everything. A loser may have computed the same result but returns the winner's run. Persisted partial runs are never intentional. Failed attempts can be retried. Historical runs remain queryable.
- Case creation uses the same pattern scoped to result_id and appends CASE_OPENED on creation only. For PATCH and note creation, compare expectedVersion and use the case version in the write predicate. JPA @Version guards case updates. Ensure note creation explicitly increments the parent version with a version-qualified update before inserting the note and audit event, even when the status and assignee are unchanged. Flush and obtain the resulting version before inserting audit. Roll back case changes, notes and audit together if any step fails. Map the stale write to 409 after rollback. Failed attempts do not append case history. Lock/validate an active assignee in the transaction when assigning to serialize that check with deactivation.

## ER diagram

~~~mermaid
erDiagram
    ORGANIZATIONS ||--o{ USERS : owns
    ORGANIZATIONS ||--o{ IMPORT_BATCHES : owns
    ORGANIZATIONS ||--o{ RECONCILIATION_RUNS : owns
    IMPORT_BATCHES ||--o{ INTERNAL_TRANSACTIONS : contains
    IMPORT_BATCHES ||--o{ PROVIDER_STATEMENT_ROWS : contains
    IMPORT_BATCHES ||--o{ RECONCILIATION_RUNS : internal_input
    IMPORT_BATCHES ||--o{ RECONCILIATION_RUNS : provider_input
    RECONCILIATION_RUNS ||--o{ RECONCILIATION_RESULTS : produces
    RECONCILIATION_RESULTS ||--o| INVESTIGATION_CASES : investigated_as
    USERS o|--o{ INVESTIGATION_CASES : assigned_to
    INVESTIGATION_CASES ||--o{ CASE_NOTES : contains
    INVESTIGATION_CASES ||--o{ AUDIT_EVENTS : records
    USERS ||--o{ CASE_NOTES : authors
    USERS ||--o{ AUDIT_EVENTS : performs
~~~

## Proposed migration order

1. Gate 0: V1 creates organizations and the single demo row.
2. Gate 1: V2 creates import batches and both source tables. V3 creates runs and results.
3. Gate 2: V4 creates users. V5 creates cases, notes and audit. Provision the first ADMIN separately.
