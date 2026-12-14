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

The SettleGuard backend provides atomic CSV imports and deterministic reconciliation with persisted runs, evidence, and database-backed idempotency. Temporary import and reconciliation endpoints are available through the loopback test launcher. Production authentication, investigations, reports, and the frontend remain planned.

### CSV validation

`CsvImportParser` validates the internal payment and provider settlement schemas in the [data contract](docs/data-contract.md). It accepts strict UTF-8 with an optional leading BOM, LF or CRLF, and valid single-line quoted fields. It enforces 5 MiB and 10,000 data records, rejects blank records and malformed CSV, and preserves normalized values alongside original decoded fields and record numbers.

The parser uses exact `BigDecimal` amounts and UTC instants, preserves duplicate references, and fingerprints the original bytes with SHA-256. A rejected file produces up to 20 safe errors without returning partially validated rows. The synthetic PAY101–PAY104 fixtures are in `backend/src/test/resources/imports/`.

## Repository structure

| Path | Current role |
| --- | --- |
| `backend/` | Spring Boot application, Flyway migrations, and PostgreSQL integration tests |
| `frontend/` | Placeholder for React |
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

& $maven -B -f backend/pom.xml clean verify dependency:tree
if ($LASTEXITCODE -ne 0) { throw 'Backend verification failed.' }
& $java -jar backend/target/settleguard-backend-0.1.0-SNAPSHOT.jar
~~~

In a second shell, run `Invoke-RestMethod http://127.0.0.1:8080/actuator/health`. A healthy app returns `{"status":"UP"}`. Stop it with Ctrl+C when finished and close the credential-bearing shell. Keep credentials out of shell history and repository files.

The application connects to `settleguard`. Tests require the separate `settleguard_test` database and use random HTTP ports. Both database ports default to 5432. Flyway applies pending migrations and validates its history on each startup. Hibernate validates the import entity mappings against the migrated schema. The integration tests use the owner of the dedicated test database to create and remove test-only triggers.

To run only the CSV unit tests without PostgreSQL, use `& $maven -B -f backend/pom.xml "-Dtest=CsvImportParserTests" test`. Run the full verification command above for the CSV tests and PostgreSQL foundation tests together. Feature 04 verification passed all 49 CSV tests and 2 PostgreSQL foundation tests. See the [development log](docs/development-log.md) for the command and test environment.

## Try the import API on loopback

Flyway V2 creates `import_batches`, `internal_transactions`, and `provider_statement_rows`. A committed batch includes all source rows and their original decoded fields. If any insert fails, PostgreSQL rolls back the batch and its rows together. Uploading identical bytes in the same organization and source scope returns the original batch and metadata.

The temporary launcher and HTTP routes are in test sources. The regular executable JAR has no import routes. The launcher uses `settleguard_test`, binds to `127.0.0.1:8081` by default, and requires a fresh bearer token. Set the test database credentials as above. Generate the token without printing it, then start the launcher in a job that inherits the environment.

~~~powershell
$secret = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($secret) } finally { $rng.Dispose() }
$env:SETTLEGUARD_GATE1_TOKEN = [BitConverter]::ToString($secret).Replace('-', '')
$repo = (Get-Location).Path
$job = Start-Job -ScriptBlock {
    param($root, $mvn)
    Set-Location $root
    & $mvn -B -f backend/pom.xml test-compile spring-boot:test-run "-Dspring-boot.run.main-class=com.settleguarddev.imports.Gate1ImportLauncher"
} -ArgumentList $repo, $maven
# Use Receive-Job $job to check startup.
~~~

In the same PowerShell 7 session, use `-Form` to send the synthetic fixtures. A fresh database returns HTTP 201 for the first upload of each file and HTTP 200 for the replay.

~~~powershell
$url = 'http://127.0.0.1:8081/api/v1/imports'
$headers = @{ Authorization = "Bearer $env:SETTLEGUARD_GATE1_TOKEN" }
$internal = Get-Item backend/src/test/resources/imports/internal-payments.csv
$provider = Get-Item backend/src/test/resources/imports/provider-settlements.csv
$first = Invoke-WebRequest "$url/internal" -Headers $headers -Method Post -Form @{ file = $internal }
$repeat = Invoke-WebRequest "$url/internal" -Headers $headers -Method Post -Form @{ file = $internal }
$statement = Invoke-WebRequest "$url/provider" -Headers $headers -Method Post -Form @{ file = $provider }
$batch = $statement.Content | ConvertFrom-Json
Invoke-RestMethod "$url/$($batch.id)" -Headers $headers
~~~

The API returns batch metadata and a Location header for both new uploads and replays. Missing or malformed multipart input returns 400, oversized uploads return 413, invalid CSV returns 422, and unknown batch IDs return 404. The fixture batches contain four rows each, including both provider PAY104 rows.

Feature 05 verification passed all 58 tests on PostgreSQL 17.4. The Maven test launcher returned 401 anonymously and 200 for the authorized provider batch lookup. See the [development log](docs/development-log.md) for the concurrency, rollback and restart results.

## Deterministic reconciliation

The in-memory v1 engine compares normalized internal and provider rows for a UTC window with an inclusive start and exclusive end. It groups by canonical reference and applies this precedence: ambiguous on both sides, duplicate on one side, missing internal, missing provider, amount mismatch, status mismatch, then matched. Only a unique pair gets a gross INR comparison and a signed provider-minus-internal delta. If both amount and status differ, evidence preserves both differences under AMOUNT_MISMATCH.

Results are ordered by ASCII reference and include every eligible candidate UUID and source record number. The synthetic demo yields one MATCHED (0.00 INR), one AMOUNT_MISMATCH (-100.00 INR), one MISSING_EXTERNAL, and one DUPLICATE_REFERENCE with both provider PAY104 rows retained. That is four references and eight eligible source rows. A missing result indicates absence within the selected window.

Hash-map grouping averages linear time in the input rows. Reference sorting adds O(K log K) for K distinct references, and out-of-order candidate lists are sorted by record number and UUID. Engine space is linear in eligible rows and distinct references. Run the engine tests alone with `& $maven -B -f backend/pom.xml "-Dtest=ReconciliationEngineTests" test` or use the full PostgreSQL build above.

Feature 06 passed 79 tests, including 21 engine tests and the 58 existing tests. The engine suite exercised the PAY101–PAY104 fixtures and a generated input of 10,000 rows per source.

### Run reconciliation through Gate 1

Use the same loopback launcher, bearer headers, and fixture upload responses from the import example. Run these requests **before stopping the launcher**. The reconciliation endpoint takes two batch IDs and a start-inclusive/end-exclusive window. The server chooses rule version v1.

~~~powershell
$runUrl = 'http://127.0.0.1:8081/api/v1/reconciliations'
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

The read endpoints expose completed summaries and immutable results. Result pages are zero-based, default to 25, and accept at most 100. The optional `category` filter uses the approved enum values. Both filtered and unfiltered results sort by ordinal, and a page beyond the last one is empty. The regular executable JAR has no reconciliation or import HTTP routes.

Feature 07 verification passed all 86 tests, including seven new PostgreSQL integration tests. The signature demo returned HTTP 201 for the first run and 200 for the replay, with one run and four stored results. See the [development log](docs/development-log.md) for the race, rollback, pagination and restart checks.

When finished, run:

~~~powershell
Stop-Job $job
Remove-Job $job
Remove-Item Env:SETTLEGUARD_GATE1_TOKEN
~~~

## Project documentation

- [Project handoff](docs/SettleGuard_Master_Project_Handoff.md)
- [Requirements and architecture](docs/requirements.md)
- [Security model](docs/security-model.md)
- [CSV and reconciliation contract](docs/data-contract.md)
- [Database design](docs/database-design.md)
- [API contract](docs/api-contract.md)
- [Development log](docs/development-log.md)
- [Backend foundation study notes](docs/learning/03-backend-foundation.md)
- [CSV validation study notes](docs/learning/04-csv-import-validation.md)
- [Import persistence study notes](docs/learning/05-import-persistence-idempotency.md)
- [Reconciliation engine study notes](docs/learning/06-reconciliation-engine.md)
- [Reconciliation persistence and API study notes](docs/learning/07-reconciliation-persistence-apis.md)
