# Development Log

## Feature 01 — Repository migration and development governance

**Status:** Complete for the authorized repository and documentation scope. Backend migration and Gate 0 application verification remain pending.

### Completed

- Replaced the EventRelay instructions and normalized `Agents.md` to `AGENTS.md`.
- Replaced the EventRelay README with an initial SettleGuard overview that separates planned work from current implementation.
- Confirmed `docker-compose.yml` was an empty placeholder and `mock-receiver/` contained only a zero-byte `.gitkeep`, then removed them.
- Reviewed `.gitignore`; its Java, Maven, Node, React, VS Code, local configuration, credential, log, and generated-output exclusions were sufficient, so it was not changed.
- Preserved both SettleGuard handoff documents and all backend, frontend, test, documentation, infrastructure, and workflow scaffolding outside the authorized cleanup.

### Design decisions

- Use one authorized feature or milestone per approval cycle, with related file changes and a manual user commit checkpoint.
- Keep the MVP as a Java 21/Spring Boot modular monolith under `com.settleguard` with local PostgreSQL and synthetic data only.
- Keep copied EventRelay backend files visible until the backend migration milestone; do not claim they implement SettleGuard.

### Verification performed

- Verified exact `AGENTS.md` casing and absence of `Agents.md`, `docker-compose.yml`, and `mock-receiver/`.
- Verified the SettleGuard handoff Markdown and PDF, backend scaffold, and retained placeholders still exist.
- Searched `AGENTS.md` and `README.md` for old product references; the README mentions EventRelay only to describe the copied backend scaffold.
- Git status showed no commits and only untracked project files. No Git staging, commit, push, reset, or clean command was run.
- Direct JDK commands reported Java and javac 21.0.6. The `java` command on PATH reported 17.0.8.1.
- Direct Maven command from the local wrapper cache reported Maven 3.9.11 using Java 21.0.6. `mvn` was not found on PATH and `MAVEN_HOME` pointed to a missing location.
- PostgreSQL service `postgresql-x64-17` was running; direct `psql.exe --version` reported 17.4.

### Pending work and known limitations

- Align Java and Maven command discovery for ordinary development shells. Do not change system environment variables without a separate authorized step.
- PostgreSQL database existence, credentials, login, application startup, tests, and Flyway migration have not been verified.
- `backend/pom.xml`, `application.yml`, and Java source/test files still use EventRelay names and are reserved for a later authorized milestone.
- No application behavior or performance was tested in Feature 01.

## Feature 02 — Architecture and technical contracts

- Wrote the requirements, security, data, database and API contracts. Linked them from the README. The original handoff remains the product source; the contracts settle choices it left open.
- Chose byte-exact, organization-and-source scoped upload identity; atomic rejection of invalid files; and one result per canonical reference. `INVALID_RECORD` is reserved and has zero v1 results. Use `DUPLICATE_EXTERNAL_REFERENCE` as a rule under `DUPLICATE_REFERENCE`, and `AMBIGUOUS` for repeats on both sides. Amount mismatch takes precedence when both amount and status differ, with both differences recorded.
- Reuse an identical completed run and keep prior results immutable. Documented ordered evidence, UTC reporting windows and the PAY101–PAY104 fixture.
- Use separate ADMIN and OPERATOR responsibilities, offline ADMIN bootstrap, JWT, BCrypt, and a temporary test-source-only Gate 1 launcher. The public registration sketch is replaced by explicit ADMIN provisioning.
- Cases open explicitly. Case edits and notes use the parent version and append one audit event in the same transaction. The API wraps failures in Problem Details.
- Documentation checks confirmed all five contracts, seven README documentation links, five Mermaid blocks, all 19 endpoint/role pairs and all eight demo category counts. Git scope checks found only the seven documentation paths changed and no backend or handoff diff.
- Pending implementation: establish the Java/Maven shell setup and dedicated PostgreSQL database, migrate the copied backend scaffold, confirm dependency resolution, and verify the first Flyway migration. Later milestones must prove the concurrent transaction and authorization behaviors against real PostgreSQL. This milestone does not produce application test or benchmark results.

## Feature 03 — Spring Boot and PostgreSQL foundation

**Status:** Complete. Build, PostgreSQL integration tests, packaged startup, health, and migration restart checks passed.

### Changes and decisions

- Changed the Maven coordinates to `com.settleguard:settleguard-backend:0.1.0-SNAPSHOT` and moved the application and integration test to `com.settleguard`. Kept Spring Boot 4.2.0, which Spring publishes as a stable release compatible with Java 21. The framework parent manages the PostgreSQL, Flyway, JPA, validation, Web MVC, Actuator, and test versions.
- Configured loopback HTTP and PostgreSQL connections, HikariCP, UTC JDBC handling, Hibernate schema validation, bounded multipart requests, and status-only health. The integration tests use separate credentials and fix the database name to `settleguard_test`.
- Added Flyway V1 for `organizations` with a UUID primary key, unique and fixed `demo` slug, nonblank name, and nonnull creation time. It seeds one deterministic demo row. User accounts and later tables are reserved for their own milestones.
- Updated `README.md` and `.env.example` for PowerShell and dedicated PostgreSQL users, and added the [study notes](learning/03-backend-foundation.md). Deferred adding a Maven Wrapper to avoid another bootstrap path in this milestone. The documented commands accept the verified Maven 3.9.11 installation and use process-level configuration.

### Verification setup

- Maven 3.9.11 reported Oracle Java 21.0.6. The PostgreSQL 17.4 executable and existing service were available. No SettleGuard database credentials were present for that service.
- Verification uses a separate local PostgreSQL 17.4 instance bound to loopback, with separate non-superuser owners of `settleguard` and `settleguard_test`. The existing Windows service and its databases are outside this verification. The README provides SQL for provisioning the two databases for ordinary local work.
- The first Maven run reached real PostgreSQL and applied V1. One test failed because Boot added liveness and readiness groups to the health response. Disabled those probe groups for the agreed minimal response and reran verification.
- `mvn -B -ntp -f backend/pom.xml clean verify dependency:tree` returned BUILD SUCCESS with 2 tests, 0 failures, 0 errors, and 0 skipped. Maven compiled with release 21 and resolved PostgreSQL JDBC 42.7.14, Flyway 12.11.0, Hibernate 7.4.15.Final, and HikariCP 7.1.0. The PostgreSQL-backed tests verified the V1 seed and constraints, the effective Hibernate validation setting, and HTTP 200 for health and HTTP 404 for the Actuator environment endpoint.
- Started the packaged JAR twice against the same dedicated `settleguard` database using `java -jar backend/target/settleguard-backend-0.1.0-SNAPSHOT.jar --server.port=58083`. Both starts returned `{"status":"UP"}` at `/actuator/health`. Flyway applied V1 on the first start and reported the schema up to date on restart. Direct `psql` queries confirmed the same demo row and the same single successful V1 history row, including its installation timestamp, after both starts.
- Verified the active backend sources and packaged JAR contain no EventRelay identity. Stopped the isolated PostgreSQL instance after verification. The next milestone can add import schema objects and CSV ingestion under the approved contracts.

## Feature 04 — CSV import, validation and normalization

**Status:** Complete. Both contract formats and the existing PostgreSQL foundation passed verification.

- Added Apache Commons CSV 1.14.1. Spring Boot 4.2.0 does not manage Commons CSV, so its version is explicit. Maven resolved Commons IO 2.20.0 and Commons Codec 1.22.1 transitively.
- Added `CsvImportParser` and immutable result, metadata, provenance and validation error types in `imports`. Added typed internal and provider models in `transactions` and `statements`. Kept the parser independent of Spring and persistence.
- Read up to the 5 MiB limit plus one byte, hash original bytes, decode strict UTF-8, and check the contract's single-line grammar before Commons CSV decodes fields. Preserve original decoded fields, canonical references, exact scale-2 INR amounts, source-specific enums and UTC instants. The header is record 1. Reject multiline records at their starting record.
- Preserve duplicates and reject the whole file on any validation failure. Cap detail at 20 errors in record and column order. Read failures propagate separately. Fingerprinting produces metadata for later idempotency without looking up or persisting duplicate files.
- Added two synthetic PAY101–PAY104 fixtures. Tests retained four internal and four provider records, including both PAY104 provider rows at source records 4 and 5.
- Executed Maven 3.9.11 on Java 21.0.6 with `mvn -B -ntp -f backend/pom.xml verify dependency:tree "-Dincludes=org.apache.commons:commons-csv,commons-codec:commons-codec,commons-io:commons-io"`. The build passed 49 CSV tests and 2 foundation tests with 0 failures, 0 errors and 0 skipped. The foundation tests used a dedicated `settleguard_test` database on an isolated PostgreSQL 17.4 instance, which was stopped after the run.
- Added the [CSV validation study notes](learning/04-csv-import-validation.md). The parser buffers one bounded file in memory. Transactional persistence, upload endpoints and database-backed idempotency remain future work.

## Feature 05 — Atomic import persistence and idempotency

### Implementation

- Flyway V2 adds `import_batches`, `internal_transactions`, and `provider_statement_rows`. The batch fingerprint key covers organization, source type and SHA-256. A typed composite foreign key enforces organization and source consistency. Each source table has a unique batch and record-number key and an organization/batch/timestamp index. Business references may repeat.
- Added JPA entity mappings, an organization-scoped batch repository, and source-row stores. The parser remains outside the write transaction. The separate transactional writer shares the connection between the PostgreSQL claim statement and JPA inserts. JSONB retains decoded fields and `NUMERIC(19,2)` preserves exact money.
- The claim uses `ON CONFLICT ON CONSTRAINT uq_import_batches_fingerprint DO NOTHING RETURNING id`. A losing transaction queries again under READ COMMITTED to read the original committed metadata. Rejected attempts are not stored as batches. The JPA write path uses individual inserts.
- Multipart POST routes and the GET batch route are isolated in the test-source Gate 1 launcher, bound to loopback with a per-launch bearer token and a server-selected actor and organization. The packaged application exposes no import routes. Unexpected failures return sanitized Problem Details without uploaded data or database messages.
- Documented PowerShell usage and SQL prerequisites in the README, with a [code walkthrough and interview questions](learning/05-import-persistence-idempotency.md).

### Verification

- Ran Maven 3.9.11 on Java 21.0.6 against dedicated isolated PostgreSQL 17.4 databases. `mvn -B -ntp -f backend/pom.xml clean verify` passed 58 tests: 49 CSV unit tests, 2 foundation tests, and 7 import integration tests. No failures, errors, or skips.
- The PAY101–PAY104 demo returned 201 for both uploads, 200 for both replays and the provider metadata read, and 422 for an invalid CSV. Each replay returned its original batch ID. Queries showed exactly four internal and four provider rows across the fixture batches, including two provider PAY104 rows.
- PostgreSQL reported the first upload waiting at a test-only advisory lock and its competitor waiting on the fingerprint insert. The two HTTP responses were 201 and 200 with the same batch ID. Committed state contained one batch and one source row for the concurrency fixture.
- A test-only trigger observed the first source row and rejected the second with SQLSTATE 23514. The HTTP request returned a generic 500 and committed state contained zero matching batches and rows. The same bytes returned 201 after the trigger was removed, with one batch and two rows.
- The packaged JAR excluded the Gate 1 classes. Two healthy packaged starts returned 404 for all three anonymous import routes. V2 retained the same successful history row, installation timestamp, and checksum on restart.
- Ran the documented `test-compile spring-boot:test-run` command with the Gate 1 main class. The launcher returned 401 without a bearer token and 200 for the demo provider batch with the token. The response contained a four-row batch. During the rollback verification, the application logged a trace ID and exception type without the SQL error text.

## Feature 06 — Deterministic settlement reconciliation engine

**Status:** Complete. The engine and existing import foundation passed verification.

- Confirmed Feature 05 was committed as `d828f58` with a clean working tree. Reviewed the committed claim and write transactions, typed import schema, rollback and concurrency tests, and Gate 1 launcher evidence. Before editing, the existing suite passed all 58 tests on isolated PostgreSQL 17.4. The rerun reproduced atomic rollback, successful retry, and one committed batch for concurrent identical uploads. The prior packaged-JAR and anonymous route checks were recorded under Feature 05.
- Added the pure `com.settleguard.reconciliation` engine and immutable input, reporting window, rule, result, evidence and summary models. Canonical references are grouped after the start-inclusive/end-exclusive filter. Duplicate candidates take precedence over missing and pair rules. Only a unique pair gets signed gross INR comparison and status evidence. `INVALID_RECORD` remains reserved with zero results in v1.
- Reference ordering is ASCII. A candidate list arrived in record order stays in that order. Reordered lists are sorted by record number and UUID. Average scanning/grouping is O(N), reference sorting is O(K log K), and out-of-order candidate lists add O(Σ d log d). Engine space is O(E + K), where E is eligible rows and K is distinct eligible references.
- The two existing synthetic fixtures produced four internal rows, four provider rows and four results. PAY101 matched with delta 0.00. PAY102 had an amount mismatch with delta -100.00. PAY103 had no eligible provider record. PAY104 retained both provider UUIDs and row numbers under `DUPLICATE_EXTERNAL_REFERENCE`, without a pair comparison.
- Ran `mvn -B -ntp -f backend/pom.xml clean verify` on Maven 3.9.11, Java 21.0.6 and isolated PostgreSQL 17.4. **79 tests passed, 0 failures, 0 errors, 0 skipped.** This included 21 reconciliation unit cases, 49 CSV unit cases, 2 foundation integration cases and 7 import integration cases. The engine tests included 10,000 generated rows per source. The temporary PostgreSQL instance was stopped after verification.
- Added [reconciliation study notes](learning/06-reconciliation-engine.md). Batch retrieval and ownership checks, run creation and idempotency, result persistence, and reconciliation APIs remain for Feature 07. No performance benchmark was run.

## Feature 07 — Reconciliation persistence and REST APIs

**Status:** Complete. The persisted API, PostgreSQL concurrency and failure recovery, and restart checks passed.

### Implementation

- Verified Feature 06 commit `30686ff`, a clean starting worktree, and the prior 79-test reports. Reviewed the committed import transaction, Gate 1 checks, reconciliation engine, and contracts.
- Flyway V3 adds `reconciliation_runs` and `reconciliation_results`. Typed batch foreign keys enforce organization and source type. Unique keys cover the complete run identity and one reference and ordinal per run. Pair amount columns are nullable only for non-pairs, with a check on provider minus internal. JSONB stores ordered candidate UUIDs and row numbers, status evidence, counts, mismatch codes and the explanation.
- Scoped source readers fetch only eligible rows from immutable batches. The unchanged engine runs outside the write transaction. A separate READ COMMITTED transaction claims the run, writes all JPA result rows, and stamps completion. A competing request can compute the same result, waits on the unique key, and reads the completed winner in a new statement. A failure rolls back the claim and all results.
- Completed summaries aggregate counts from the result table. Scoped pages use database counts and ordinal ordering. The run API represents completion with `completedAt` as specified in the contract. Reconciliation POST, run GET, and results GET share the existing test-only bearer gate and Problem Details adapter.
- Added [reconciliation persistence and API study notes](learning/07-reconciliation-persistence-apis.md), including the request flow and PostgreSQL concurrency behavior.

### Verification

- Ran `mvn -B -ntp -f backend/pom.xml clean verify` with Maven 3.9.11, Java 21.0.6 and dedicated PostgreSQL 17.4 databases. All **86 tests passed**, with zero failures, errors or skips. This included 49 CSV unit tests, 21 engine unit tests, 2 foundation integration tests, 7 import integration tests, and 7 persisted reconciliation integration tests. Hibernate validated the V3 mappings.
- The signature demo returned HTTP 201 for the first run and 200 for its identical replay, run retrieval, category-filtered results and paginated results. PostgreSQL contained one run with four result rows. PAY101 matched at 0.00 INR, PAY102 differed by -100.00 INR, PAY103 had no eligible provider candidate, and PAY104 had both provider UUIDs and record numbers in JSONB. Counts contained one of each outcome and zero for the other four categories.
- The concurrent test observed one request waiting inside a result trigger and the other waiting on the unique run key. The two returned 201 and 200 with the same run ID, and PostgreSQL contained one completed run and one result for that fixture.
- A test trigger confirmed the unfinished claim and the first result existed before rejecting the second with SQLSTATE 23514. HTTP returned a sanitized 500 and PostgreSQL showed zero newly committed runs or results. Retrying the same request returned 201 with one run and two results.
- Restarted the test launcher against the same database. The completed run and page were still retrievable with HTTP 200, replays returned the same run, and V3 history was unchanged. Ran the packaged JAR twice and checked Actuator health, inspected JAR entries, and confirmed HTTP 404 for all six import/reconciliation routes. The V3 history row retained its rank, checksum and installation timestamp.
- Existing migrations, engine, and handoff were unchanged. Reconciliation runs synchronously and writes results as individual JPA inserts. Only the isolated Gate 1 launcher exposes the API until Feature 08 adds authentication.

## Feature 08 — Authentication, JWT, and authorization

### Implementation

- Verified the Feature 07 commit `7935953`, clean starting worktree, and prior 86-pass reports. V4 creates `users` with the approved ASCII **username** identifier, organization FK, unique scoped identifiers, ADMIN/OPERATOR role check, active flag, credential version, timestamps, and an additional unique partial index for the single ADMIN. No users are seeded.
- Added Boot 4.2.0 security and resource-server starters and Spring Security test support. Maven resolved Spring Security 7.2.0 and its transitive Nimbus JOSE JWT 10.9.1 on Java 21.0.6. Login and offline provisioning use BCrypt cost 12 and require 12–72 UTF-8 bytes without trimming. The explicit packaged bootstrap reads a hidden console password and locks the demo organization before checking and inserting the first ADMIN.
- Implemented stateless HS256 Bearer tokens with a 15-minute lifetime, issuer `settleguard`, audience `settleguard-api`, subject, organization and credential version. Require a Base64-encoded key of at least 32 bytes and fail web startup if misconfigured. Protected requests reload the active scoped account and get its current role from PostgreSQL. Password changes and account deactivation increment the version, invalidating old tokens on their next request.
- Added login, password change and ADMIN user management, route roles and default denial, Problem Details for filter and controller failures, an explicit CORS allowlist, and a bounded in-process IP/username login throttle. The API uses Authorization headers and no cookie or session authentication.
- Moved the import and reconciliation adapters into the packaged application and removed the Gate 1 launcher, filter, and secret. Original imports, transaction boundaries, and engine remain unchanged. The 14 existing import and reconciliation integration tests now authenticate with real JWTs.

### Verification

- `mvn -B -ntp -f backend/pom.xml clean verify` ran against isolated PostgreSQL 17.4 and verified V4 and Hibernate mapping. The suite passed 96 tests, including all 86 previous cases and 10 new cases, with zero failures, errors or skips. Tests cover token validation using explicit timestamps, role restrictions, brute-force limits, CORS, account status, username uniqueness, and credential-version invalidation.
- Exercised the actual packaged `--bootstrap-admin <username>` command against a fresh isolated real database. It prompted without echo and produced one enabled ADMIN with a cost-12 BCrypt hash. The integration concurrency test independently proved that two bootstrap attempts create one administrator and a repeat preserves the hash.
- The authenticated PAY101–PAY104 demo provisioned an OPERATOR through ADMIN, uploaded both fixtures with 201 responses, created the run with 201, then retrieved the summary and filter with 200. The replay returned 200 and the original run. PAY101 matched, PAY102 had a -100.00 INR difference, PAY103 was missing externally, and PAY104 kept both provider candidates. Anonymous and invalid bearer requests returned 401. The operator's ADMIN request returned 403.
- The packaged JAR contains the production security and bootstrap classes with no Gate 1 classes. Packaged startup failed safely with missing and invalid signing configuration, then returned health UP with a valid key. Anonymous financial calls and the environment endpoint returned 401. The startup output check found no configured secrets, default password, or BCrypt hash.
- See the [authentication study notes](learning/08-authentication-authorization.md). The throttle is local per process and clears on restart. There is no token refresh, per-token denylist, public registration, or hosted secret management. Deployments beyond loopback require TLS and a least-privileged runtime database role.
## Feature 09 — Investigation case management

### Implementation

- Verified Feature 08 at `bb0d3f6` and reviewed the 96 passing reports, authenticated organization context, and scoped result persistence.
- V5 adds `investigation_cases`, `case_notes`, and `audit_events`. Composite foreign keys enforce scoped relationships. Unique keys enforce one case per result and one audit event per case version. Notes are indexed by organization, case, creation time and ID.
- Added scoped case creation, reads, assignment, transitions, notes, and audit pages under the existing OPERATOR permissions. Case creation uses a PostgreSQL conflict target and returns the original case on replay. MATCHED results cannot become cases.
- The contract uses resolution and reopening reasons, without a separate resolution code. Reopening clears the current reason while the audit snapshot retains the earlier decision. Financial evidence remains accessible through the case's `resultId` in the existing reconciliation results.
- Case PATCH uses JPA `@Version`; a note uses an explicit version-qualified update and rereads the parent. Assignment locks the scoped operator while checking eligibility. Each successful version and its audit event commit together. An optimistic conflict returns 409 and failed persistence rolls back all related rows.
- Added [investigation study notes](learning/09-investigation-case-management.md) and PowerShell examples in the README. Feature 10 will independently stress competing updates and audit behavior.

### Verification

- Ran `mvn -B -ntp -f backend/pom.xml test-compile` and the full `mvn -B -ntp -f backend/pom.xml verify` suite with Java 21 and a fresh isolated PostgreSQL 17.4 database. Flyway applied V5 and Hibernate validated the mappings. The final suite reported 102 tests with zero failures, errors, or skips, retaining all 96 previous tests.
- The initial run exposed shared test fixture state. The rollback test added a second window for the existing reconciliation test's batches. Isolated that test with the approved UTF-8 BOM form and reran successfully.
- PAY102 case creation returned 201 and replay returned 200 with the original case. Assignment and review returned 200, adding a note returned 201, and resolve, reopen and return to review returned 200. The final case was IN_REVIEW at version 6 with seven audit events. An invalid transition and stale version returned 409, an anonymous call returned 401, and ADMIN access was denied with 403. PostgreSQL and API reads confirmed the original result still had delta -100.00 INR and selected source values were unchanged.
- Test-only database constraints forced audit failure for creation, patch and note, and forced a separate note insert failure. The API returned sanitized 500 responses, failed work left no new audit or note rows, and the case version stayed unchanged. The successful retry advanced the case and appended its matching event.

## Feature 10 — Investigation concurrency and audit integrity

Verified Feature 09 at `fb3ae72` and its 102 passing reports. Existing PATCH flushes its Hibernate `@Version` update before appending audit. The note path uses a scoped, version-qualified bulk update, clears the persistence context, reloads the parent, and records the refreshed version. Both paths keep case, note and audit writes in one transaction. No isolation, migration, or security policy changes were needed.

A standalone MVC regression reproduced a commit wrapper with a nested optimistic-lock exception returning 500. The shared problem handler now finds nested optimistic conflicts and returns 409 STALE_VERSION. The regression also checks that an unrelated wrapped commit failure stays a sanitized 500.

The concurrent integration tests use separate JWT sessions and HTTP requests. A separate PostgreSQL transaction holds a row lock until both version-qualified UPDATE statements are observed waiting. Creation uses a test-only audit-table lock to hold a winner while the other request contends on the database uniqueness key. PostgreSQL reported READ COMMITTED. The tests assert committed state, winning actor, note identity, no extra audit event, and a deliberate retry using the refreshed case version.

### Verification

- Ran `mvn -B -ntp -f backend/pom.xml -Dtest=InvestigationConcurrencyTests test` in five separate Maven executions. Each passed all nine integration cases with zero failures, errors or skips on isolated PostgreSQL 17.4.
- Then ran `mvn -B -ntp -f backend/pom.xml verify` with Java 21 and Maven 3.9.11. The full build succeeded with **113 tests**: 76 unit and 37 PostgreSQL integration tests, with zero failures, errors or skips. All 102 previous tests passed, including authentication, token invalidation, imports, reconciliation and Feature 09 rollback cases. The isolated database server stopped after verification.
- Competing resolutions, assignments, notes, assignment and review, note and review, and note and assignment each committed exactly one new version and one corresponding audit event. The losing request returned `409 STALE_VERSION`. Concurrent opening returned 201 and 200 for the same case and left one version-0 event.
- In the two-operator PAY102 demonstration, both operators read version 1. Resolving returned HTTP 200 and 409, and the case reached version 2. A note after reload returned 201 at version 3. Reopening returned 200 at version 4. The case had one note and five audit events, the original source rows and reconciliation result were unchanged, and the difference remained -100.00 INR.
- Forced audit constraint failures after an assignment and a note attempt restored the previous committed state and version. Retrying with that version succeeded. The tests also checked audit actors, snapshots, stable version-ordered pages, unique case versions and authenticated organization scope.
- The isolated MVC regression (`mvn -B -ntp -f backend/pom.xml -Dtest=InvestigationConflictMappingTests surefire:test`) returned 500 before the fix when given a simulated commit exception with a nested optimistic-lock cause. Both MVC tests passed in the full build after the fix. The PostgreSQL races independently exercised database-detected stale updates at flush or during the explicit note update.
- Audit is append-only through the application. Privileged PostgreSQL users can edit its tables. These runs verify correctness for the exercised pairs of competing requests.

See the [concurrency and audit study notes](learning/10-concurrency-optimistic-locking-audit.md).
### Verification

- Ran `mvn -B -ntp -f backend/pom.xml test-compile` and the full `mvn -B -ntp -f backend/pom.xml verify` suite with Java 21 and a fresh isolated PostgreSQL 17.4 database. Flyway applied V5 and Hibernate validated the mappings. The final suite reported 102 tests with zero failures, errors, or skips, retaining all 96 previous tests.
- The initial run exposed shared test fixture state. The rollback test added a second window for the existing reconciliation test's batches. Isolated that test with the approved UTF-8 BOM form and reran successfully.
- PAY102 case creation returned 201 and replay returned 200 with the original case. Assignment and review returned 200, adding a note returned 201, and resolve, reopen and return to review returned 200. The final case was IN_REVIEW at version 6 with seven audit events. An invalid transition and stale version returned 409, an anonymous call returned 401, and ADMIN access was denied with 403. PostgreSQL and API reads confirmed the original result still had delta -100.00 INR and selected source values were unchanged.
- Test-only database constraints forced audit failure for creation, patch and note, and forced a separate note insert failure. The API returned sanitized 500 responses, failed work left no new audit or note rows, and the case version stayed unchanged. The successful retry advanced the case and appended its matching event.

## Feature 11 — Reconciliation reporting and secure CSV export

### Implementation

- Verified Feature 10 at `b0bf0db` and its 113 passing reports. Implemented `GET /api/v1/reports/reconciliations/{id}.csv` for an authenticated OPERATOR. The run must be complete and in the account's organization. Requests use the run UUID and accept zero query parameters.
- A read-only reconciliation transaction validates the run and projects the nine approved columns in stored ordinal order, including two statuses extracted from JSONB. The query uses the scoped ordinal key. It reads the complete export without API page limits, per-result queries, or candidate-array loading. Full candidate evidence remains accessible through the JSON result pages.
- Commons CSV writes UTF-8 without a BOM and CRLF between records. The endpoint completes serialization before returning a UUID-named attachment with `Cache-Control: no-store`. Amounts use exact scale-2 plain decimals. Missing, duplicate and ambiguous results retain their rule and classification with empty comparison cells. Risk-bearing text receives an apostrophe before CSV quoting. Spreadsheet applications can strip this prefix when resaving.
- The import limits and one row per reference bound the report at 20,000 rows. Rows and CSV bytes are buffered in memory. Memory grows with row count and concurrent downloads. The 301-row integration run verifies completeness beyond JSON pagination. It provides no capacity measurement for maximum-size concurrent downloads.

### Backend endpoint review

| Area | Contract coverage reviewed |
| --- | --- |
| Identity and administration | JWT login, password changes and token invalidation, offline ADMIN bootstrap, scoped operator provisioning, list, get and deactivate, and role authorization. |
| Imports | Both CSV uploads, scoped batch lookup, atomic batch and row persistence, and content-based idempotency. |
| Reconciliation | Deterministic rules, run creation and replay, run retrieval, scoped category filtering and ordinal pagination. |
| Investigations | Case creation and replay, read, assignment, transitions, versioned notes, stale-write conflicts, and audit history. |
| Reporting | OPERATOR-only CSV download for completed runs, with ordered classifications, numeric evidence and safe download headers. |

Each route listed in the API contract has a matching handler and role rule. The contract introduction now reflects the packaged JWT security boundary. The core backend API is ready for the frontend milestone. The frontend remains planned.

### Verification

- `mvn -B -ntp -f backend/pom.xml -Dtest=ReconciliationCsvTests,ReportingIntegrationTests test` passed 20 unit tests and four PostgreSQL integration tests after aligning the text prefix with the security model. `mvn -B -ntp -f backend/pom.xml verify` passed all **137 tests** on Java 21.0.6, Maven 3.9.11 and isolated PostgreSQL 17.4. The full run included 96 unit and 41 integration tests, zero failures, errors or skips, and all 113 previous cases.
- The PAY101–PAY104 run returned 201 for both uploads and reconciliation, 200 for retrieval and both downloads, and 401 for the anonymous download. The two CSV downloads were byte-identical. The parser verified the exact nine headers, the four ordered findings, PAY102 at -100.00 INR, and the empty comparison cells for PAY103 and PAY104. The JSON result retained both PAY104 provider UUIDs and source record numbers.
- The large export returned all 301 ordered rows and matched the persisted values. The JSON results endpoint returned 25 rows on its default first page. The final ambiguous finding retained two candidates per side in JSON. The empty run returned a header-only CSV.
- A real ADMIN bearer token received 403. Invalid bearer credentials received 401. Unknown and unfinished runs received 404. Query parameters attempting an organization override returned 400, and a spoofed organization header had no effect. A mismatched organization ID against the read service yielded `RUN_NOT_FOUND` in the single-organization schema.
- Before and after repeat exports, PostgreSQL snapshots of source rows, the run, results, and an investigation with a note and audit history matched exactly. The download response verified the filename, UTF-8 media type, `no-store`, and `nosniff`.
- The repackaged JAR rejected startup with a missing or malformed JWT signing key. With a valid generated key, a direct `curl.exe` check returned HTTP 200 with `{"status":"UP"}` from Actuator and HTTP 401 for an anonymous report request. The original PowerShell health probe missed the successful response, so the direct HTTP checks supplied the startup evidence.

See the [reporting and CSV export study notes](learning/11-reporting-csv-export.md).

### Verification

- `mvn -B -ntp -f backend/pom.xml -Dtest=ReconciliationCsvTests,ReportingIntegrationTests test` passed 20 unit tests and four PostgreSQL integration tests after aligning the text prefix with the security model. `mvn -B -ntp -f backend/pom.xml verify` passed all **137 tests** on Java 21.0.6, Maven 3.9.11 and isolated PostgreSQL 17.4. The full run included 96 unit and 41 integration tests, zero failures, errors or skips, and all 113 previous cases.
- The PAY101–PAY104 run returned 201 for both uploads and reconciliation, 200 for retrieval and both downloads, and 401 for the anonymous download. The two CSV downloads were byte-identical. The parser verified the exact nine headers, the four ordered findings, PAY102 at -100.00 INR, and the empty comparison cells for PAY103 and PAY104. The JSON result retained both PAY104 provider UUIDs and source record numbers.
- The large export returned all 301 ordered rows and matched the persisted values. The JSON results endpoint returned 25 rows on its default first page. The final ambiguous finding retained two candidates per side in JSON. The empty run returned a header-only CSV.
- A real ADMIN bearer token received 403. Invalid bearer credentials received 401. Unknown and unfinished runs received 404. Query parameters attempting an organization override returned 400, and a spoofed organization header had no effect. A mismatched organization ID against the read service yielded `RUN_NOT_FOUND` in the single-organization schema.
- Before and after repeat exports, PostgreSQL snapshots of source rows, the run, results, and an investigation with a note and audit history matched exactly. The download response verified the filename, UTF-8 media type, `no-store`, and `nosniff`.

See the [reporting and CSV export study notes](learning/11-reporting-csv-export.md).

## Feature 12 — Frontend foundation and authentication

### Implementation

- Verified Feature 11 at `b0eb418` and its 137 passing reports. Node 24.8.0 and npm 11.6.0 matched the local audit. Initialized the existing `frontend/` folder with an npm lockfile, strict TypeScript, a loopback Vite server, Tailwind, lint and tests.
- The shell has an original shield mark, navy navigation, neutral surfaces, teal actions, visible focus, breadcrumbs, user identity, and a mobile navigation toggle. Shared components include labeled text and password inputs, form errors and feedback, a loading submit button, page headers and empty state surfaces. The operator overview links to pending financial routes. ADMIN receives user management and account routes. No financial or user-management data are synthesized in the UI.
- The login DTO has a bearer token and expiry, with no role or username. The frontend requests `GET /users/{JWT subject}` against the real backend. A successful response supplies the ADMIN profile. An authenticated `403 FORBIDDEN` from that ADMIN route identifies the OPERATOR role in the current two-role model. Its display name comes from the normalized username the server authenticated. JWT decoding provides resource and expiry hints. The backend decides authorization.
- The Axios client uses a ten-second timeout, a scoped bearer interceptor, safe Problem Details codes, and request cancellation for auth forms. A protected 401 applies to the token that made the request. A 403 can be displayed without clearing the session. Authentication stays in memory. Logout, account changes and expiry cancel and clear TanStack Query state. A successful password change requires login because the backend advances the credential version.
- The loopback frontend origin is `http://localhost:5173`. The API defaults to `http://127.0.0.1:8080/api/v1`. The exact origin is configured using the existing CORS setting. Browser history needs an index fallback when serving built assets. Backend Java, migrations and endpoint permissions remained unchanged.

### Versions

| Area | Direct versions |
| --- | --- |
| Runtime | React and React DOM 19.3.1, React Router 8.5.4, TanStack Query 5.108.7, Axios 1.22.0, Lucide 1.92.0, React Hook Form 7.93.0, Hook Form resolvers 7.0.20, Zod 4.6.7 |
| Build and lint | TypeScript 6.0.3, Vite 8.4.3, Vite React plugin 6.3.1, Tailwind CSS and its Vite plugin 4.3.5, ESLint 10.17.0, TypeScript ESLint 8.76.0, Node types 24.19.5 |
| Tests | Vitest 5.1.2, React Testing Library 16.3.3, User Event 14.6.15, Jest DOM 8.0.0, jsdom 29.1.1 |

### Verification

- `npm ci`, `npm run typecheck`, `npm run lint`, `npm test`, `npm run build` and `npm audit --audit-level=low` passed. Vitest reported 26 passing tests across two files with mocked responses. The production build wrote HTML, 12.43 kB of CSS and 492.16 kB of JavaScript to `dist/`. npm audit reported zero vulnerabilities at verification time.
- `mvn -B -ntp -f backend/pom.xml verify` passed all 137 backend tests on Java 21.0.6, Maven 3.9.11, and isolated PostgreSQL 17.4. This includes 96 unit and 41 integration tests with zero failures, errors or skips.
- In headless Chrome 158.0.8127.108, the packaged backend returned Actuator UP and Vite served the app. Synthetic ADMIN and OPERATOR logins showed their permitted links and denied direct navigation outside their roles. The 390 px layout opened and closed the menu and rendered the Reports placeholder without horizontal overflow. An invalid login showed the generic error, and logout and reload returned to sign-in.
- Chrome exercised the real password change and sign-in with the new password. The old password and bearer returned 401. A simulated browser clock advance cleared the local session. After deactivation, a protected request in the open operator session returned 401 and the app redirected to login. Direct backend wrong-role requests returned 403. CORS preflight returned 200 for the allowlisted origin and 403 for an unlisted origin. Sanitized screenshots and the temporary browser driver live in the ignored local cache.
- Vite preview served the production `/account` SPA entry and its bundled JavaScript with HTTP 200. Verification stopped Vite, preview, the packaged API and the isolated PostgreSQL server. `git diff --check` passed and the staging area was empty.

### Feature 13 contract proposals

The existing POST responses return the batch, run, or case ID and support following the workflow in one browser session. Existing records can be fetched by UUID. Add discovery only if the frontend needs persisted history across sign-ins:

| Proposed API under `/api/v1` | Minimal behavior |
| --- | --- |
| `GET /imports?sourceType=INTERNAL&page=0&size=25` | List scoped batch summaries, optionally filtered by INTERNAL or PROVIDER, for selecting inputs. |
| `GET /reconciliations?page=0&size=25` | List scoped completed run summaries for reopening results or downloading reports. |
| `GET /investigations?page=0&size=25` | List scoped case summaries for resuming investigations. |
| `GET /auth/me` | Optionally replace the role probe with a scoped account identity response available to both authenticated roles. |

Use existing DTO semantics, scoped OPERATOR authorization on financial lists, zero-based bounded pages, and a consistent newest-first order with a UUID tie-breaker. All four entries are proposals. The current `GET /users` API already supports ADMIN user discovery.

See the [frontend foundation and authentication study notes](learning/12-frontend-foundation-authentication.md).

## Feature 13 — Complete financial workflow and frontend integration

- Verified Feature 12 at `c2fcf19`. Added `GET /auth/me` for either active role, scoped OPERATOR discovery for imports, completed runs and investigations, and an active operator directory for assignment. Lists use zero-based database pages, a default size of 25 and a maximum of 100. Imports filter by source and cases by status. Financial lists use descending timestamps and UUID tie-breakers. The directory uses the scoped unique username order.
- `GET /investigations/{id}?includeEvidence=true` reads immutable evidence by the case's scoped result ID. The lightweight case list fetches reference labels in one additional query per page. Result views now carry the stored explanation. Existing API callers can continue using the original case response shape.
- Implemented the operator dashboard, upload and import history, batch selection and UTC window form, filtered result pages, evidence, case lifecycle and audit history, authenticated downloads, and ADMIN account provisioning and deactivation. The dashboard reports a selected run's totals. Notes and audit display the current account name and preserve other actors' UUIDs.
- Session-scoped Axios clients cancel outstanding data requests at logout. TanStack Query refreshes the affected list and detail keys. An expired session clears authentication on the matching protected 401. Imports and runs use 60- and 120-second client timeouts. A caller can check history and replay the exact file or run request after an uncertain network outcome.
- The browser keeps monetary decimal strings exact, groups the integer part with `BigInt`, and displays null comparisons as dashes. Dates are entered and displayed in UTC. Every case mutation carries the last reviewed version. `STALE_VERSION` refreshes case state and history, preserves the draft and requires deliberate acknowledgement before resubmission. File downloads validate the CSV media type and release object URLs.

### Verification

- `npm ci`, `npm run typecheck`, `npm run lint`, `npm test` and `npm run build` passed. Vitest reported 33 tests across three files. The production JavaScript bundle was 539.96 kB, 168.49 kB gzipped. Vite reported its bundle-size advisory.
- `npm audit --audit-level=low` reported zero vulnerabilities. The frontend package manifest and lockfile have their previous dependency versions.
- `mvn -B -ntp -f backend/pom.xml verify` passed **140 tests** on Java 21.0.6 and isolated PostgreSQL 17.4, with 96 unit tests and 44 integration tests. The run had zero failures, errors or skips. All 137 earlier cases passed.
- Chrome ran against the packaged backend, a fresh isolated PostgreSQL database, and localhost Vite. Actuator returned UP and anonymous profile access returned 401. ADMIN received the profile, created two operators with HTTP 201 and was denied financial access with 403. Both files uploaded with 201. An identical file and an identical reconciliation replay returned 200 and reused their IDs.
- The browser showed four persisted categories and verified the category filter, both PAY104 provider candidates, and PAY102 at −100.00 INR. It opened, assigned, reviewed, noted, resolved and reopened the case. The downloaded report parsed as four rows. After signing out and back in, the operator rediscovered the batches, run and case through the UI.
- Both Chrome operator contexts read case version 5. The first mutation returned 200 and committed version 6. The stale note returned `409 STALE_VERSION`. The second operator reviewed the refreshed version with its draft intact and deliberately submitted a note that returned 201 at version 7. Audit contained versions 0–7 and two committed notes. PostgreSQL snapshots of the imported rows and reconciliation results matched before and after the investigation.
- Verified the workflow layout at 390 px and captured ten sanitized screenshots in the ignored local cache. Production Vite preview served a protected deep link and the signed-out app redirected to login. Temporary preview, backend, Vite and PostgreSQL processes stopped. The Git index remained empty.

Feature 14 covers broader system, accessibility and browser verification. Feature 15 covers measured performance. [Feature 13 study notes](learning/13-fullstack-workflow-integration.md)

## Feature 14 — Complete system verification, security review and release readiness

- Verified Feature 13 at `7018d68`. Reviewed the approved routes, documented roles and single-organization data boundary, regression coverage, and clean installation. The packaged JAR applied V1–V5 to a fresh isolated PostgreSQL 17.4 database and reached Actuator `UP`. Offline bootstrap prompted without echo and created one active BCrypt ADMIN.
- Clean Maven verification passed **140 tests** with 96 unit tests and 44 PostgreSQL integration tests. An independent fresh-database run passed all nine investigation concurrency tests. `npm ci`, type check, lint, all **34 frontend tests**, and the production build passed. The npm audit returned zero vulnerabilities and OSV returned zero matches across 135 resolved Maven coordinates.
- Fixed focus during ADMIN deactivation confirmation and horizontal overflow on the 768 px login layout. Added a keyboard regression and browser viewport assertions. The browser runner uses the production preview, packaged backend, generated credentials, and an isolated PostgreSQL cluster.
- One integrated Chrome scenario passed. It verified ADMIN provisioning, pagination, validation, deactivation, and password change, plus OPERATOR imports, reconciliation, PAY101–PAY104, audit, report download, and rediscovery. The stale write returned 409 and the reviewed retry advanced the case to version 7 without changing source or result rows. Chrome also verified exact large monetary values, 12 real CSV rejection cases through the API, representative simulated request and report failures, and persisted records after a real backend restart.
- Five screens passed width checks at 1440, 1280, 768 and 390 px and returned zero automated desktop axe findings. The browser runner stopped the temporary backend, preview and PostgreSQL instance. Ten evidence screenshots remained in the ignored cache.
- Feature 15 still covers measured throughput, query and memory behavior. CSV output is buffered, reconciliation results are inserted individually, and Vite reports a JavaScript chunk above 500 kB.

[System verification report](verification/system-verification-report.md) · [Requirements traceability](verification/requirements-traceability.md) · [Defect register](verification/defect-register.md) · [Demo runbook](demo-runbook.md) · [Study notes](learning/14-system-verification-quality-assurance.md)

## Feature 15 — Performance benchmarking and targeted optimization

- Measured three fresh synthetic operations at 1,000, 5,000 and 10,000 rows per source, plus 20,000 distinct references, on separate isolated PostgreSQL clusters. The 10,000 row reconciliation median fell from 4,720 to 3,365 ms. The 20,000 reference median fell from 8,730 to 5,907 ms. Import timings also improved. Small replay and page timings moved in both directions.
- Configured 50 statement JDBC batches and bounded the reconciliation persistence context with a flush and clear every 50 results. All findings and the run remain in one transaction. Route based lazy loading reduced the initial frontend JavaScript chunk from 540,288 to 493,719 bytes, while total JavaScript increased from 540,288 to 546,427 bytes.
- [Benchmark methods, measurements and plan findings](performance/benchmark-report.md) and [performance engineering study notes](learning/15-performance-engineering.md) record the observations and remaining limits.

## Feature 16 — Final portfolio, documentation and interview readiness

- Reworked the README into a concise implemented-project overview with workflow, architecture, verified screenshots, benchmark figures, test counts, local setup and limitations. Retained detailed setup and demonstration steps in the linked demo runbook.
- Documented the actual modules, database relationships and request flows in six Mermaid diagrams. Selected nine Chrome captures from the verified synthetic workflow. The screenshots show synthetic usernames and record IDs and no credential inputs or bearer values.
- Added resume language with a clear AI-assisted development disclosure, a timed operator demo, a 21-day source-reading roadmap, a 60-question code-specific interview handbook and the final project handoff.
- Documentation-only milestone. The latest verified application gate remains Feature 15's 140 backend tests, 34 frontend tests, production build and Chrome workflow. No application behavior was changed in Feature 16.

[Completion handoff](PROJECT_COMPLETION.md) · [Architecture](architecture.md) · [Resume](portfolio/resume-project.md) · [Demo script](portfolio/demo-script.md) · [Roadmap](learning/00-study-roadmap.md) · [Interview handbook](portfolio/interview-handbook.md)
