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
