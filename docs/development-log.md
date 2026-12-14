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
