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
