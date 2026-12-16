# SettleGuard — Settlement Reconciliation & Investigation Platform

SettleGuard is a planned full-stack portfolio project for investigating differences between an organization's payment records and a provider's settlement statement. It is a learning and demonstration system, not a payment processor or production finance product.

## Problem and proposed solution

Internal records and provider statements can differ because of missing rows, duplicate references, amount or status differences, and reporting delays. A simple comparison can hide ambiguity and leave little evidence for an operator. A missing statement row within a selected window is a reporting discrepancy, not proof that money was lost.

The backend imports and validates two CSV datasets, normalizes records, and reconciles unique references using deterministic rules. Duplicate and ambiguous references produce explicit findings. Stored results include source-row evidence and rule identifiers. Authorized operators can investigate exceptions with notes, resolutions, concurrency protection, and an audit trail. Exact import replays and identical reconciliation reruns reuse existing records.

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
| Frontend | React, TypeScript, Vite, React Router, Tailwind CSS, TanStack Query, Axios |
| Tests | JUnit, Mockito, PostgreSQL integration tests, Vitest and React Testing Library |

The design is a modular monolith with packages by feature under `com.settleguard`. React will call a REST API; PostgreSQL will be the source of truth for imports, normalized rows, reconciliation results, investigations, and audit events. API DTOs will be separate from database entities. Docker, Kafka, Redis, Kubernetes, microservices, and AI features are outside the MVP.

## Development milestones

1. **Gate 0 — Foundation:** scope, contracts, schema design, backend skeleton, local PostgreSQL connection, first Flyway migration.
2. **Gate 1 — First vertical slice:** two CSV imports, normalized records, matching, stored results, summary API, core tests.
3. **Gate 2 — Operator workflow:** authentication, roles, investigations, optimistic locking, audit history, access tests.
4. **Gate 3 — Full-stack demo:** React flows and reproducible synthetic demo data.
5. **Gate 4 — Engineering proof:** failure tests, measured benchmark, query analysis, API and demo documentation.

## Current implementation status

The SettleGuard backend provides JWT authentication, atomic CSV imports, deterministic reconciliation, operator investigation cases with versioned notes and audit history, and scoped CSV report downloads. The React frontend integrates those workflows and ADMIN operator provisioning and deactivation.

### CSV validation

`CsvImportParser` validates the internal payment and provider settlement schemas in the [data contract](docs/data-contract.md). It accepts strict UTF-8 with an optional leading BOM, LF or CRLF, and valid single-line quoted fields. It enforces 5 MiB and 10,000 data records, rejects blank records and malformed CSV, and preserves normalized values alongside original decoded fields and record numbers.

The parser uses exact `BigDecimal` amounts and UTC instants, preserves duplicate references, and fingerprints the original bytes with SHA-256. A rejected file produces up to 20 safe errors without returning partially validated rows. The synthetic PAY101–PAY104 fixtures are in `backend/src/test/resources/imports/`.

## Repository structure

| Path | Current role |
| --- | --- |
| `backend/` | Spring Boot application, Flyway migrations, and PostgreSQL integration tests |
| `frontend/` | React and TypeScript app, auth workflow, UI components, and frontend tests |
| `docs/` | Project handoff, implementation contracts and development log |
| `tests/` | Placeholder for cross-component tests |
| `infra/` | Empty placeholder; no container or deployment setup is planned for the MVP |
| `.github/workflows/` | Placeholder for future CI |
| `AGENTS.md` | Development and manual commit rules |

## Local backend setup on Windows

Use JDK 21, Maven 3.9.11, and local PostgreSQL 17. These commands use the installed JDK and accept either Maven on PATH or an existing local Maven 3.9.11 wrapper cache. Run from the repository root in PowerShell.

~~~powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21' # Adjust for your JDK installation.
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'
$maven = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
if (!$maven) {
    $cache = Join-Path $env:USERPROFILE '.m2\wrapper\dists\apache-maven-3.9.11'
    $maven = Get-ChildItem -LiteralPath $cache -Filter mvn.cmd -Recurse -ErrorAction SilentlyContinue |
        Select-Object -First 1 -ExpandProperty FullName
}
if (!$maven) { throw 'Set $maven to the full path to Maven 3.9.11 bin\mvn.cmd.' }
& $java -version
& $maven -version
~~~

The Maven version output should show Java 21. The absolute executable paths avoid any older Java on PATH.

### Provision the development and test databases

In an interactive PostgreSQL administrator session (for example `& 'C:\Program Files\PostgreSQL\17\bin\psql.exe' -h 127.0.0.1 -U postgres -d postgres -W`), run the following once for new SettleGuard roles and databases. The `\password` commands prompt privately. If the names already exist, verify ownership and reuse the dedicated databases with their existing credentials.

~~~sql
CREATE ROLE settleguard_dev LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
\password settleguard_dev
CREATE DATABASE settleguard OWNER settleguard_dev;
CREATE ROLE settleguard_test LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
\password settleguard_test
CREATE DATABASE settleguard_test OWNER settleguard_test;
~~~

Use these dedicated owners for local development and tests. They can apply Flyway migrations in their respective databases. Use separate migration and runtime roles with narrower grants before any hosted deployment.

### Build, run and verify

Set the variables in the same PowerShell session as Maven and Java. The example file lists the keys only. Spring Boot reads process environment variables.

~~~powershell
$env:SETTLEGUARD_DB_PORT = '5432'
$env:SETTLEGUARD_DB_USER = 'settleguard_dev'
$env:SETTLEGUARD_DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Dev database password' -AsSecureString)).Password
$env:SETTLEGUARD_TEST_DB_PORT = '5432'
$env:SETTLEGUARD_TEST_DB_USER = 'settleguard_test'
$env:SETTLEGUARD_TEST_DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Test database password' -AsSecureString)).Password
$secret = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($secret) } finally { $rng.Dispose() }
$env:SETTLEGUARD_JWT_KEY = [Convert]::ToBase64String($secret)
[Array]::Clear($secret, 0, $secret.Length)

& $maven -B -f backend/pom.xml clean verify dependency:tree
if ($LASTEXITCODE -ne 0) { throw 'Backend verification failed.' }
$jar = 'backend/target/settleguard-backend-0.1.0-SNAPSHOT.jar'
& $java -jar $jar --bootstrap-admin demo_admin
if ($LASTEXITCODE -ne 0) { throw 'Administrator bootstrap failed.' }
& $java -jar $jar
~~~

In a second shell, run `Invoke-RestMethod http://127.0.0.1:8080/actuator/health`. A healthy app returns `{"status":"UP"}`. Stop it with Ctrl+C when finished and close the credential-bearing shell. Keep credentials out of shell history and repository files.

The application connects to `settleguard`. Use a fresh, dedicated `settleguard_test` database for the full suite so the tests can verify initial ADMIN creation. Tests use random HTTP ports. Both database ports default to 5432. Flyway applies pending migrations and Hibernate validates the mapped schema. The tests use the owner of the dedicated test database to create and remove test-only triggers.

`SETTLEGUARD_JWT_KEY` is required for web startup. Supply at least 32 randomly generated bytes encoded as Base64 through local process configuration. Keep the same key between starts if existing tokens should remain valid. `SETTLEGUARD_CORS_ORIGINS` is an optional comma-separated list of exact allowed origins, for example `http://localhost:5173`. Leave it unset for local PowerShell usage.

To run only the CSV unit tests without PostgreSQL, use `& $maven -B -f backend/pom.xml "-Dtest=CsvImportParserTests" test`. Run the full verification command above for the CSV tests and PostgreSQL foundation tests together. Feature 04 verification passed all 49 CSV tests and 2 PostgreSQL foundation tests. See the [development log](docs/development-log.md) for the command and test environment.

## Sign in and try the API

V4 adds organization-scoped users with BCrypt password hashes, an ADMIN or OPERATOR role, active state and a credential version. There is no public registration. From an interactive local console, the explicit bootstrap applies pending Flyway migrations, prompts privately for the initial password, and creates one ADMIN in the demo organization. It never overwrites an existing administrator.

In a second PowerShell 7 console, sign in as that administrator and provision an operator. The bearer tokens stay in memory.

~~~powershell
$api = 'http://127.0.0.1:8080/api/v1'
function Read-LocalPassword($label) {
    [System.Net.NetworkCredential]::new('', (Read-Host $label -AsSecureString)).Password
}
$adminLogin = @{ username = 'demo_admin'; password = (Read-LocalPassword 'Administrator password') } | ConvertTo-Json
$admin = Invoke-RestMethod "$api/auth/login" -Method Post -ContentType application/json -Body $adminLogin
Remove-Variable adminLogin
$adminHeaders = @{ Authorization = "Bearer $($admin.accessToken)" }
$operatorInput = @{ username = 'demo_operator'; password = (Read-LocalPassword 'New operator password') } | ConvertTo-Json
$operator = Invoke-RestMethod "$api/users" -Method Post -Headers $adminHeaders -ContentType application/json -Body $operatorInput
Remove-Variable operatorInput
$operatorLogin = @{ username = 'demo_operator'; password = (Read-LocalPassword 'Operator password') } | ConvertTo-Json
$operatorSession = Invoke-RestMethod "$api/auth/login" -Method Post -ContentType application/json -Body $operatorLogin
Remove-Variable operatorLogin
$headers = @{ Authorization = "Bearer $($operatorSession.accessToken)" }
~~~

| Route | Access |
| --- | --- |
| GET /actuator/health | Public status only |
| POST /api/v1/auth/login | Public with throttling |
| POST /api/v1/auth/password | The authenticated account owner |
| GET or POST /api/v1/users, GET or PATCH /api/v1/users/{id} | ADMIN. Create and deactivate OPERATOR accounts only. |
| Import and reconciliation routes | OPERATOR |

Change a password with `POST /api/v1/auth/password` and JSON containing `currentPassword` and `newPassword`. A successful update returns 204 and invalidates existing access tokens. A JWT expires after 15 minutes, with up to 30 seconds of validation clock skew. Spring Security checks the active account, role, organization, and credential version on every protected request. Deactivation invalidates existing tokens, and replacing the signing key requires a new login. Passwords are untrimmed and must contain 12–72 UTF-8 bytes. Usernames follow the approved ASCII username contract.

### Upload the synthetic fixtures

Flyway V2 stores accepted imports atomically. Requests with identical bytes, organization and source return the original batch. In PowerShell 7, use the operator bearer header with multipart `-Form`.

~~~powershell
$url = "$api/imports"
$internal = Get-Item backend/src/test/resources/imports/internal-payments.csv
$provider = Get-Item backend/src/test/resources/imports/provider-settlements.csv
$first = Invoke-WebRequest "$url/internal" -Headers $headers -Method Post -Form @{ file = $internal }
$repeat = Invoke-WebRequest "$url/internal" -Headers $headers -Method Post -Form @{ file = $internal }
$statement = Invoke-WebRequest "$url/provider" -Headers $headers -Method Post -Form @{ file = $provider }
$batch = $statement.Content | ConvertFrom-Json
Invoke-RestMethod "$url/$($batch.id)" -Headers $headers
~~~

The API returns batch metadata and a Location header for both new uploads and replays. Missing or malformed multipart input returns 400, oversized uploads return 413, invalid CSV returns 422, and unknown batch IDs return 404. The fixture batches contain four rows each, including both provider PAY104 rows.

## Deterministic reconciliation

The in-memory v1 engine compares normalized internal and provider rows for a UTC window with an inclusive start and exclusive end. It groups by canonical reference and applies this precedence: ambiguous on both sides, duplicate on one side, missing internal, missing provider, amount mismatch, status mismatch, then matched. Only a unique pair gets a gross INR comparison and a signed provider-minus-internal delta. If both amount and status differ, evidence preserves both differences under AMOUNT_MISMATCH.

Results are ordered by ASCII reference and include every eligible candidate UUID and source record number. The synthetic demo yields one MATCHED (0.00 INR), one AMOUNT_MISMATCH (-100.00 INR), one MISSING_EXTERNAL, and one DUPLICATE_REFERENCE with both provider PAY104 rows retained. That is four references and eight eligible source rows. A missing result indicates absence within the selected window.

Hash-map grouping averages linear time in the input rows. Reference sorting adds O(K log K) for K distinct references, and out-of-order candidate lists are sorted by record number and UUID. Engine space is linear in eligible rows and distinct references. Run the engine tests alone with `& $maven -B -f backend/pom.xml "-Dtest=ReconciliationEngineTests" test` or use the full PostgreSQL build above.

Feature 06 passed 79 tests, including 21 engine tests and the 58 existing tests. The engine suite exercised the PAY101–PAY104 fixtures and a generated input of 10,000 rows per source.

### Run reconciliation as an operator

Use the operator bearer header and batch IDs from the upload example. The reconciliation endpoint takes two batch IDs and a start-inclusive/end-exclusive window. The server chooses rule version v1.

~~~powershell
$runUrl = "$api/reconciliations"
$input = @{
    internalBatchId = ($first.Content | ConvertFrom-Json).id
    providerBatchId = ($statement.Content | ConvertFrom-Json).id
    windowStart = '2026-12-14T00:00:00Z'
    windowEnd = '2026-12-15T00:00:00Z'
} | ConvertTo-Json
$created = Invoke-WebRequest $runUrl -Headers $headers -Method Post -ContentType 'application/json' -Body $input
$run = $created.Content | ConvertFrom-Json
Invoke-RestMethod "$runUrl/$($run.id)" -Headers $headers
Invoke-RestMethod "$runUrl/$($run.id)/results?page=0&size=2" -Headers $headers
Invoke-RestMethod "$runUrl/$($run.id)/results?category=AMOUNT_MISMATCH" -Headers $headers
$replay = Invoke-WebRequest $runUrl -Headers $headers -Method Post -ContentType 'application/json' -Body $input
~~~

Flyway V3 adds `reconciliation_runs` and `reconciliation_results`. For a new run, scoped source rows are read and compared before the write transaction. The unique run key controls the claim. Results and completion commit together, and a failure rolls back the entire run. Identical requests return the original completed run with HTTP 200 after the initial 201. A concurrent replay can wait for that commit while its own result computation is discarded.

The read endpoints expose completed summaries and immutable results. Result pages are zero-based, default to 25, and accept at most 100. The optional `category` filter uses the approved enum values. Both filtered and unfiltered results sort by ordinal, and a page beyond the last one is empty.

Feature 07 verification passed all 86 tests, including seven new PostgreSQL integration tests. The signature demo returned HTTP 201 for the first run and 200 for the replay, with one run and four stored results. See the [development log](docs/development-log.md) for the race, rollback, pagination and restart checks.

Feature 08 verification passed all 96 tests against isolated PostgreSQL 17.4. The authenticated demo retains the same outcomes and one completed run on replay. Requests without a valid bearer token return 401, and an OPERATOR attempting ADMIN user management receives 403.

## Investigate a reconciliation exception

Flyway V5 adds `investigation_cases`, append-only `case_notes`, and `audit_events`. An authenticated OPERATOR can open one case per eligible finding. The new case returns 201 with its Location, and a repeat returns 200 with the existing case. The case's `resultId` links to the original finding in the reconciliation results for the selected run.

| Current status | Next status | Required reason |
| --- | --- | --- |
| OPEN | IN_REVIEW | Optional |
| IN_REVIEW | RESOLVED | Required |
| RESOLVED | REOPENED | Required |
| REOPENED | IN_REVIEW | Optional |

Assignment requires an active operator in the same organization. Send `assigneeId: null` to unassign, or omit the field to retain the current assignment. Assignment-only changes and notes are allowed in every state. A resolution reason stays in audit history when a case reopens. The approved contract uses a reason without a separate resolution code.

Use the operator token and completed run from the preceding example.

~~~powershell
$cases = "$api/investigations"
$finding = (Invoke-RestMethod "$runUrl/$($run.id)/results?category=AMOUNT_MISMATCH" -Headers $headers).items[0]
$case = Invoke-RestMethod $cases -Method Post -Headers $headers -ContentType application/json -Body (@{ resultId = $finding.id } | ConvertTo-Json)
$caseUrl = "$cases/$($case.id)"
$case = Invoke-RestMethod $caseUrl -Method Patch -Headers $headers -ContentType application/json -Body (@{ expectedVersion = $case.version; status = 'IN_REVIEW'; assigneeId = $operator.id } | ConvertTo-Json)
$entry = Invoke-RestMethod "$caseUrl/notes" -Method Post -Headers $headers -ContentType application/json -Body (@{ expectedVersion = $case.version; body = 'Checked the provider statement.' } | ConvertTo-Json)
$case = Invoke-RestMethod $caseUrl -Method Patch -Headers $headers -ContentType application/json -Body (@{ expectedVersion = $entry.caseVersion; status = 'RESOLVED'; reason = 'Compared gross amounts.' } | ConvertTo-Json)
Invoke-RestMethod "$caseUrl/notes?page=0&size=25" -Headers $headers
Invoke-RestMethod "$caseUrl/audit?page=0&size=25" -Headers $headers
~~~

The example assumes a new case. For an existing case, fetch its current state before transitioning. Every successful patch or note advances the case version and appends one audit event. Stale mutations return 409 and require a reload. A write failure rolls back case state, version, notes, and audit together. Resolving the case records an operator outcome while preserving the original financial result.

Feature 09 passed 102 tests against isolated PostgreSQL 17.4. The PAY102 demo finished at version 6 with seven audit events, while the underlying reconciliation difference stayed at -100.00 INR. See the [development log](docs/development-log.md) for the rollback checks.

If two operators submit changes at the same case version, the database allows only one mutation to commit. A stale request returns `409 STALE_VERSION`. Reload the case and review the winner's change before choosing whether to retry. Notes use the same version contract as status and assignment updates. A successful mutation records one audit event at its new version, and a failed mutation leaves the prior version and history intact.

Feature 10 passed nine PostgreSQL tests in each of five independent runs, then passed all 113 tests in the full build. The tests covered competing resolutions, assignments, notes, and mixed edits. Concurrent opening returned 201 and 200 for the same case. The PAY102 demo ended at version 4 with one note, five audit events, and the original -100.00 INR difference. The error handler now also returns 409 when a transaction wrapper contains an optimistic-lock failure. Audit history is append-only through the application. Privileged PostgreSQL users can edit the tables. [Feature 10 verification](docs/development-log.md#feature-10--investigation-concurrency-and-audit-integrity)

## Download a reconciliation report

With the OPERATOR bearer headers and completed `$run` from the walkthrough, save the UTF-8 CSV using the run ID:

~~~powershell
$report = Join-Path ([IO.Path]::GetTempPath()) "reconciliation-$($run.id).csv"
Invoke-WebRequest -Uri "$api/reports/reconciliations/$($run.id).csv" -Headers $headers -OutFile $report
Import-Csv -LiteralPath $report -Encoding UTF8
~~~

HTTP 200 returns an attachment named `reconciliation-<run-uuid>.csv` with `Cache-Control: no-store`. Authentication failures return 401, ADMIN accounts receive 403, and unknown, incomplete or inaccessible runs return `404 RUN_NOT_FOUND`. The report accepts zero filters or pagination parameters. Empty completed runs return a header-only CSV.

~~~csv
ordinal,reference,category,rule_code,expected_amount,actual_amount,amount_delta,expected_status,actual_status
1,PAY101,MATCHED,EXACT_AGREEMENT,1000.00,1000.00,0.00,SETTLED,SETTLED
2,PAY102,AMOUNT_MISMATCH,GROSS_AMOUNT_DIFFERS,2500.00,2400.00,-100.00,SETTLED,SETTLED
3,PAY103,MISSING_EXTERNAL,NO_PROVIDER_IN_WINDOW,,,,,
4,PAY104,DUPLICATE_REFERENCE,DUPLICATE_EXTERNAL_REFERENCE,,,,,
~~~

`ordinal` is the stored 1-based order. `reference` is the canonical business reference. `category` and `rule_code` identify the persisted finding. For unique pairs, the amount columns contain internal gross, provider gross, and provider minus internal in INR. The status columns contain the expected and actual provider status. Non-pairs have five empty comparison cells. Candidate IDs and source record numbers are available through the paginated JSON results endpoint.

The application reads only the report fields for the completed, scoped run and buffers the file before sending success. The existing import limits cap one report at 20,000 references. Memory scales with the row count and concurrent downloads. Commons CSV handles quoting and CRLF record separators. Spreadsheet-risk text receives an apostrophe prefix before quoting. Amounts keep two decimal places and their sign. Spreadsheet applications can remove the prefix when resaving CSV. [CSV export study notes](docs/learning/11-reporting-csv-export.md)

The full backend suite passed 137 tests on PostgreSQL 17.4, including 24 new report tests. The report suite verified all 301 rows in the large fixture, identical repeat downloads, and unchanged source, result, case, note, and audit records. [Feature 11 verification](docs/development-log.md#feature-11--reconciliation-reporting-and-secure-csv-export)

Close the client and server PowerShell sessions when finished. Login throttling is bounded and local to one process, so restarting the app clears its counters. There is no token refresh, browser cookie authentication, or public registration. Use TLS and managed secrets before any non-loopback deployment. This prototype has no production security or compliance certification.

## Run the frontend locally

Use Node.js 24.8.0 and npm 11.6.0 or a compatible Node 24 and npm 11 release. Start the backend with the database, signing key and administrator provisioning described in [Local backend setup on Windows](#local-backend-setup-on-windows). Set the exact frontend origin in the backend shell before starting the JAR:

~~~powershell
$env:SETTLEGUARD_CORS_ORIGINS = 'http://localhost:5173'
& $java -jar $jar
~~~

Use the ADMIN API walkthrough to provision an OPERATOR account. In a separate PowerShell session, start the frontend:

~~~powershell
Set-Location frontend
if (!(Test-Path .env.local)) { Copy-Item .env.example .env.local }
npm.cmd ci
npm.cmd run dev
~~~

Open `http://localhost:5173`. The default API is `http://127.0.0.1:8080/api/v1`. Vite exposes `VITE_API_BASE_URL` to the browser. Store only the public base URL there. Keep the signing key, database password and account credentials outside frontend settings. Stop both local processes with Ctrl+C when finished.

An OPERATOR sees Overview, Data imports, Reconciliation, Investigations, Reports, and Account settings. An ADMIN sees User management and Account settings. Direct navigation enforces the same role restrictions. After login, `GET /api/v1/auth/me` supplies the account identity and role. The backend validates the bearer token and role on each protected request.

The token stays in memory. Reloading, signing out, an expired session, or a protected 401 returns the user to login and clears cached account data. Password changes return to login because the backend invalidates the old credential version. Local sign-out leaves an issued JWT valid at the server until its normal expiry or server invalidation.

Run `npm.cmd run typecheck`, `npm.cmd run lint`, `npm.cmd test`, `npm.cmd run build`, and `npm.cmd audit` from `frontend/`. The build writes static assets to `frontend/dist/`. The router uses browser history. A host serving the built assets needs to serve `index.html` for client routes such as `/account`, with assets and API requests handled by their respective servers. Vite development and preview provide this fallback locally.

The frontend passed 34 automated unit and component tests and built for production. The clean Maven build passed 140 tests, including 44 integration tests against isolated PostgreSQL 17.4. [System verification report](docs/verification/system-verification-report.md)

The frontend uses React 19.3.1, TypeScript 6.0.3, Vite 8.4.3, React Router 8.5.4, Tailwind CSS 4.3.5, Axios 1.22.0, TanStack Query 5.108.7, React Hook Form, Zod and Lucide. The lockfile pins the full dependency graph. [Frontend architecture and authentication walkthrough](docs/learning/12-frontend-foundation-authentication.md)

### Browser workflow

1. Bootstrap the ADMIN account, sign in, and create two synthetic operator accounts in User management.
2. As an OPERATOR, upload the internal and provider fixtures from `backend/src/test/resources/imports/`. Repeating an identical upload displays the existing batch. CSV validation errors show row and field details when available.
3. Select the batches and enter `2026-12-14T00:00` to `2026-12-15T00:00` UTC in Start reconciliation. The start is inclusive and the end is exclusive. An identical request reopens the persisted run.
4. Open the run, filter by category, and expand the evidence. PAY102 shows −100.00 INR. PAY104 retains both provider rows. The UI formats decimal strings with exact integer grouping. Missing comparisons display a dash.
5. Open a case from an eligible finding, assign it, move it into review, add a note, resolve, and reopen. If a competing edit wins, review and acknowledge the refreshed version before resubmitting the preserved draft. Audit history shows committed actions in version order.
6. Download the CSV from the run or Reports. The browser uses the bearer header and releases the download object URL. After a new sign-in, use the paginated history screens to find batches, runs and cases.

Overview counts describe the selected run. The release checks cover a fresh database, packaged startup and offline ADMIN bootstrap. The demo runbook includes local setup and browser verification. Feature 15 measured 1,000 to 10,000 synthetic rows per source and a 20,000 reference case. Hibernate now batches reconciliation result inserts in groups of 50. Frontend routes load page modules on demand, bringing the initial JavaScript chunk below Vite's 500 kB advisory. Report exports remain bounded and buffered. [Benchmark report](docs/performance/benchmark-report.md) · [Demo runbook](docs/demo-runbook.md)

## Project documentation

- [Project handoff](docs/SettleGuard_Master_Project_Handoff.md)
- [Requirements and architecture](docs/requirements.md)
- [Security model](docs/security-model.md)
- [CSV and reconciliation contract](docs/data-contract.md)
- [Database design](docs/database-design.md)
- [API contract](docs/api-contract.md)
- [Development log](docs/development-log.md)
- [System verification report](docs/verification/system-verification-report.md)
- [Performance benchmark and query plans](docs/performance/benchmark-report.md)
- [MVP requirements traceability](docs/verification/requirements-traceability.md)
- [Verification defect register](docs/verification/defect-register.md)
- [Demo runbook](docs/demo-runbook.md)
- [Backend foundation study notes](docs/learning/03-backend-foundation.md)
- [CSV validation study notes](docs/learning/04-csv-import-validation.md)
- [Import persistence study notes](docs/learning/05-import-persistence-idempotency.md)
- [Reconciliation engine study notes](docs/learning/06-reconciliation-engine.md)
- [Reconciliation persistence and API study notes](docs/learning/07-reconciliation-persistence-apis.md)
- [Authentication and authorization study notes](docs/learning/08-authentication-authorization.md)
- [Investigation case management study notes](docs/learning/09-investigation-case-management.md)
- [Concurrency, optimistic locking, and audit study notes](docs/learning/10-concurrency-optimistic-locking-audit.md)
- [Reporting and CSV export study notes](docs/learning/11-reporting-csv-export.md)
- [Frontend foundation and authentication study notes](docs/learning/12-frontend-foundation-authentication.md)
- [Full-stack workflow integration study notes](docs/learning/13-fullstack-workflow-integration.md)
- [System verification and quality assurance study notes](docs/learning/14-system-verification-quality-assurance.md)
- [Performance engineering study notes](docs/learning/15-performance-engineering.md)
