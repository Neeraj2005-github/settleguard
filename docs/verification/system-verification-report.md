# SettleGuard system verification

**Verification date** December 16, 2026, Asia/Calcutta. **Baseline** `7018d68` with Feature 14 verification, documentation and UI corrections in the working tree. The release target is the loopback synthetic-data MVP.

| Environment | Observed version |
| --- | --- |
| Backend and build | Java 21.0.6, Maven 3.9.11, Spring Boot 4.2.0 |
| Database | PostgreSQL 17.4, fresh loopback SCRAM cluster |
| Frontend | Node 24.8.0, npm 11.6.0, React 19.3.1, Vite 8.4.3 |
| Browser and checking tools | Chrome 159.0.8154.59, Playwright Core 1.66.0, axe-core 4.14.1 |

## Builds, regression and database

| Check | Result |
| --- | --- |
| Clean Maven verification and packaged JAR | 140 passing, including 96 unit and 44 PostgreSQL integration tests, with zero failures, errors or skips |
| Independent concurrency repeat | 9 passing PostgreSQL investigation concurrency cases on a separate fresh database |
| Frontend | `npm ci`, type check, lint, 34 unit and component tests, and production build passed |
| Browser end-to-end | One integrated production preview and packaged backend scenario passed. It used independent ADMIN and OPERATOR browser contexts. |
| Frontend build advisory | Vite reported a 540.29 kB JavaScript chunk before gzip |

The packaged application started from an empty public schema, applied all five migrations and returned Actuator `UP`. The catalogue contained 11 tables including Flyway history, 11 primary keys, 14 foreign keys, 15 unique constraints and 44 check constraints. The checks included import fingerprints, run identity, scoped case evidence and audit version uniqueness. `amount_delta` was `NUMERIC(19,2)`. One demo organization and zero users existed before offline bootstrap. The console prompted without echo and created one active ADMIN with a BCrypt cost-12 hash.

| Migration | Success | Checksum |
| --- | --- | --- |
| V1 | true | 1756739839 |
| V2 | true | -1495562024 |
| V3 | true | -2054422983 |
| V4 | true | 930448629 |
| V5 | true | 1093385010 |

## API contract review

Compared controller mappings, data views, validation and the security filter chain with the API contract. Checked HTTP behavior through the named regression suites and packaged browser workflow. Paths below omit `/api/v1`.

| Routes covered | Contract details | Automated evidence |
| --- | --- | --- |
| `POST /auth/login`, `GET /auth/me`, `POST /auth/password` | Minimal token and profile fields, active credential version, 401 and 429, password change 204 | `AuthenticationIntegrationTests`, frontend authentication tests |
| `GET/POST /users`, `GET/PATCH /users/{id}` | ADMIN scope, paged list, operator create 201, duplicate 409, restricted deactivation | `administratorManagesOperatorsWithoutMassAssignment`, profile and directory tests |
| `POST /imports/internal`, `POST /imports/provider`, `GET /imports`, `GET /imports/{id}` | Multipart validation 413/422, idempotent 201/200, type filtering, scoped details | `ImportIntegrationTests`, CSV parser and discovery tests |
| `POST/GET /reconciliations`, `GET /reconciliations/{id}`, `GET /reconciliations/{id}/results` | Created/replayed 201/200, completed runs, half-open window, string amounts, page/category validation | `ReconciliationIntegrationTests`, reporting and discovery checks, `workflow.test.tsx` |
| `GET/POST /investigations`, `GET /investigations/assignees`, `GET/PATCH /investigations/{id}` | OPERATOR scope, list filters and assignee eligibility, case identity 201/200, optional evidence, version conflicts | `InvestigationIntegrationTests`, concurrency and discovery tests |
| `GET/POST /investigations/{id}/notes`, `GET /investigations/{id}/audit` | Scoped pages, note 201, ordered committed versions and sanitized conflicts | Investigation rollback, case lifecycle and concurrency tests |
| `GET /reports/reconciliations/{id}.csv` | Scoped attachment with UTF-8 CSV media type, safe filename, persisted values, errors as Problem Details | `ReportingIntegrationTests`, `ReconciliationCsvTests` |
| `GET /actuator/health` | Public minimal `UP` response, other actuator surfaces denied by route policy | `SettleGuardApplicationTests`, authentication integration suite |

List checks include the zero-based default of 25, maximum 100, empty past-end pages, ordering tie-breakers, invalid filter values and sanitized `application/problem+json`. The review compared approved endpoints to handlers and the existing role matrix. Transaction rollback tests inject failures inside the isolated database.

## Security scope and dependency checks

The clean backend suite checked HS256 validation, expiration, issuer and audience checks, credential-version invalidation, deactivation, wrong-role responses, default denial, assignment scope, validated request fields, logged trace IDs and sanitized errors. Repository and schema review found parameterized queries and scoped keys across the financial reads and writes. CSV serialization prefixes formula-like text and generates the attachment name from the run UUID. The frontend keeps the bearer in memory, clears cached queries on session change, and uses an exact allowed origin with restricted request headers.

`npm audit --audit-level=low` reported zero advisories in the resolved frontend graph. OSV returned HTTP 200 for 135 resolved Maven coordinates, including test dependencies, with zero matching advisories in that response. These checks use the provider data available on the verification date. [npm audit](https://docs.npmjs.com/cli/audit.html/) · [OSV API](https://google.github.io/osv.dev/api/)

The verified boundary is local HTTP with synthetic data. A deployment would require TLS. Login throttling is process-local, sessions use short-lived access tokens without refresh or individual-token denylisting, secrets are supplied locally, and audit history is append-only through application access. [OWASP REST Security Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/REST_Security_Cheat_Sheet.html)

## Code quality and data integrity

The review covered controller input mapping, service-level transaction boundaries, API data views, repository scoping and constraints, and exception translation. Frontend review covered memory-only authentication, cancellation at sign-out, workflow query invalidation, and cleanup after report downloads. Feature 14 changes are limited to release automation, documentation, and demonstrated UI defects. Financial rules, migrations, package dependencies and backend production code are unchanged.

Backend regressions cover exact gross and delta arithmetic with `BigDecimal`, immutable source and investigation evidence, half-open UTC windows, stable canonical-reference ordering, atomic rollback, and CSV equality with stored amounts. The frontend regression formats decimal strings through `BigInt` and renders null comparison values as a dash. The browser verification separately exercises the packaged application against a real database.

## Browser workflow evidence

Chrome used the production Vite preview with a packaged backend and fresh PostgreSQL. The ADMIN received a scoped profile, provisioned two operators, viewed the second user-list page, saw validation for a duplicate and invalid username, deactivated an operator, and changed the ADMIN password. The earlier operator and ADMIN tokens returned 401 after deactivation and password change, respectively. The ADMIN was denied the financial API and its browser route. The OPERATOR uploaded both CSVs, replayed the internal upload and run with the original IDs, found the same data after signing out and back in, and downloaded a parsed four-row report. An incorrect password returned the generic login error. Twelve rejected upload cases returned 422 or 413, and the batch and source record counts matched before and after. Chrome also verified the row-level currency message and empty-file guidance.

| Reference | Persisted finding | Provider minus internal |
| --- | --- | --- |
| PAY101 | `MATCHED` | 0.00 INR |
| PAY102 | `AMOUNT_MISMATCH` | −100.00 INR |
| PAY103 | `MISSING_EXTERNAL` | No comparison |
| PAY104 | `DUPLICATE_REFERENCE`, two provider candidates visible | No comparison |

Chrome opened the PAY102 case, assigned it, moved it to review, added a note, resolved it, and reopened it through version 5. The downloaded report had four findings in persisted order, kept the negative delta, and used empty comparison fields for PAY103 and PAY104.

The two signed-in operator contexts read version 5. The first update returned 200 and saved version 6. The stale note returned `409 STALE_VERSION`, preserved the draft and required explicit acknowledgement. The deliberate retry returned 201 and saved version 7. Audit entries covered versions 0–7 with the expected actors. An invalid transition also returned 409. Database snapshots of imported rows and reconciled results matched before and after the case workflow.

A boundary fixture rendered `99,99,99,99,99,99,99,999.99 INR` and `-0.01 INR` on the second result page. The run excluded a record at the UTC end boundary. A completed empty run and a past-end page returned no findings.

Stopping the packaged backend produced an actual browser network failure. Restarting it preserved Flyway history and provided the prior batch, run result, case version and report after fresh sign-in. The browser also simulated report 404 and 500 responses and a delayed discovery request. The simulated errors produced safe messages without a download or raw backend detail, and Axios enforced its request deadline. Independent backend tests exercised expired and tampered tokens, throttled login, invalid parameters, unknown resources and transaction rollback against PostgreSQL.

## Accessibility and defects

Chrome checked the login, user management, imports, results, and investigation with audit history at 1440, 1280, 768 and 390 px. Those pages fit the viewport. Automated navigation assertions checked the mobile menu and keyboard focus on the first login field. Desktop axe checks against WCAG 2.0 and 2.1 A/AA rules returned zero violations on the five screens. These targeted checks do not establish full accessibility conformance.

Fixed the lost focus on ADMIN deactivation and the 768 px login overflow. The focus regression passed in the frontend suite, and Chrome verified the complete focus sequence and the login width correction. The browser produced ten screenshots in the ignored `.cache/release-verification-evidence` directory. [Defect register](defect-register.md)

## Deferred performance work

The existing reconciliation flow processes work synchronously and writes result rows individually. CSV export buffers projected rows and the generated file before returning it. The frontend build still reports its chunk-size advisory. Feature 15 covers representative 1,000- and 10,000-row measurements, query and memory analysis, and any changes justified by measurements.

## Reproduction commands

Run backend verification on the separate fresh `settleguard_test` database. Use the documented Java and Maven paths when the executables are unavailable on PATH.

```powershell
& $maven -B -ntp -f backend/pom.xml clean verify dependency:tree
Set-Location frontend
npm.cmd ci
npm.cmd run typecheck
npm.cmd run lint
npm.cmd test
npm.cmd run build
npm.cmd audit --audit-level=low
Set-Location ..
powershell.exe -NoProfile -File tests/system/Run-Release.ps1 -DatabasePort 55453
git diff --check
```

The optional browser tooling install and manual demo settings are in the [demo runbook](../demo-runbook.md). The [requirements map](requirements-traceability.md) lists detailed test references. The [defect register](defect-register.md) records release-scope corrections.
