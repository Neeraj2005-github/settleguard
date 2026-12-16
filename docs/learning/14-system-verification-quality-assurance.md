# Feature 14 — System verification and quality assurance

SettleGuard uses focused unit tests for CSV parsing, classification and frontend state. PostgreSQL integration tests cover migrations, exact decimal storage, constraints, claim identities and committed or rolled-back transactions. The Chrome release scenario starts the packaged JAR and production preview over loopback and exercises the real API, browser, JWTs and database together.

A positive check proves a permitted action succeeds. Negative tests prove illegal fields, unauthorized roles, invalid credentials, or malformed files fail with the intended contract. Boundary checks cover the 5 MiB byte limit, 10,000 rows, the 17-digit integer part of `NUMERIC(19,2)`, and the UTC window's exclusive end. Browser interceptions simulate a delayed response and unwanted report statuses separately from the actual backend restart and real PostgreSQL errors.

The harness creates a fresh cluster, verifies the empty schema, starts Flyway through the JAR and checks V1–V5, key constraint types and the seed organization. It provisions the ADMIN through the offline console flow with a generated synthetic password. The browser restarts the backend and compares migration history and persisted results. Test-only failure mechanisms run against an isolated database with the existing deterministic integration tests.

Reproducible builds use `mvn clean verify` and `npm ci`. The release review also inventories resolved dependencies and checks the npm registry and OSV advisories. Browser inspections exercise responsive widths, keyboard focus and named controls, supplemented by selected axe-core rules. Requirements traceability connects each promised capability to implementation and observed evidence. A defect entry records reproduction, root cause, correction and regression checks so the same failure can be repeated and verified.

## Interview questions

1. **Why separate unit tests and integration tests?** Unit tests isolate logic. Integration tests exercise infrastructure and contracts such as database constraints, Jackson serialization and transaction visibility.
2. **What does Chrome add?** It checks browser routing, forms, fetch behavior, CORS, live server responses and downloads together.
3. **What is a regression test?** A repeatable assertion for behavior already delivered or for a corrected defect.
4. **What is a negative test?** A check that malformed input, a disallowed role, or a stale version results in a controlled rejection.
5. **Why test values just outside accepted limits?** The off-by-one at a byte, row, time, or precision boundary often exposes an incorrect comparison.
6. **What makes a fixture isolated?** It has controlled identity and storage so it cannot affect ordinary development data or change another test's assumptions.
7. **What does npm ci verify?** It installs from the committed lockfile and requires the manifest to agree with it.
8. **Why compare Flyway history after restart?** A successful startup can hide repeated initialization or missing persistence. History and database reads verify both concerns.
9. **Why separate network simulation from an actual outage?** Simulation isolates client behavior for a chosen response. An actual stop verifies how the deployed configuration fails when the service is unavailable.
10. **How is a two-operator case race verified?** Both sessions read the same version. One change succeeds, the stale request gets 409, and audit contains committed versions only.
11. **What can dependency scans establish?** They compare resolved versions with advisories present in the queried databases at the time of the check.
12. **What can automated accessibility checks establish?** They catch selected DOM and contrast issues. Keyboard and focus checks exercise real interactions that scan results alone cannot establish.
13. **What is requirements traceability?** A map from each requirement to code, endpoints, screens and repeatable evidence.
14. **How does a defect become a release decision?** Reproduce it, establish the cause, verify the correction and assess any remaining exposure against the declared release scope.
