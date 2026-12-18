# SettleGuard interview handbook

These 60 answers describe the implemented local synthetic-data application. Paths refer to `backend/src/main/java/com/settleguard/` unless another root is shown. Use the linked code and tests to defend each answer. Future designs are explicitly labeled.

## Core Java and money

1. **Why use `BigDecimal` instead of `double`?** Binary floating point cannot represent many decimal fractions exactly. `reconciliation/ReconciliationEngine.java` compares INR gross amounts as `BigDecimal`, and V3 stores `NUMERIC(19,2)`.
2. **What does a Java record contribute here?** `reconciliation/ReconciliationInput.java` and `imports/ValidatedImport.java` describe immutable transfer values with explicit fields. They help keep parser output and engine input separate from JPA entities.
3. **How are result collections protected from caller mutation?** `reconciliation/ReconciliationViews.java` copies lists and maps when constructing response values. `ReconciliationResultEntity#toView` exposes evidence as data rather than its managed entity.
4. **Where are enums useful?** `reconciliation/ReconciliationCategory.java`, `ReconciliationRule.java`, and `investigation/CaseStatus.java` constrain legal classifications and states. SQL checks reinforce persisted values.
5. **What is the money difference contract?** For a unique pair, the stored difference is provider gross minus internal gross in INR. PAY102 is `2400.00 − 2500.00 = −100.00`. The engine and V3 amount check enforce it.

## Spring Boot and boundaries

6. **Why a modular monolith?** One bounded demo workflow needs shared transactions and a small deployment surface. Packages for imports, reconciliation and investigation give explicit ownership within one application. See `ReconciliationService` and `InvestigationService`.
7. **Why not microservices?** The implemented operations cross related data and need one PostgreSQL transaction for each claim or case update. Splitting them would add coordination and operational work without an observed need.
8. **What does constructor injection help verify?** Services such as `investigation/InvestigationService.java` declare their repository and service dependencies in one constructor. Tests can see the boundary and dependencies explicitly.
9. **What belongs in a controller?** `imports/ImportController.java` receives multipart HTTP, uses the authenticated principal and maps response status. `ImportService#upload` and `ImportBatchWriter` own validation routing and persistence.
10. **What starts the app and schema?** `SettleGuardApplication#main` starts Boot. `application.yml` configures the dedicated datasource, Flyway and Hibernate validation. V1–V5 apply in order on an empty schema.

## Security

11. **How is the first ADMIN created?** `auth/AdminBootstrap#command` prompts locally and `#provision` stores a BCrypt hash. The normal API has no public registration route.
12. **How do route roles work?** `security/ApiSecurity.java` permits login and health, grants ADMIN user management and OPERATOR financial endpoints, then denies unmatched routes.
13. **Why does JWT authentication still query the database?** `ApiSecurity` validates signature and claims and reloads the active user plus credential version. Deactivation and password change therefore invalidate older bearers.
14. **What prevents an operator from choosing another organization?** `auth/AccountPrincipal.java` provides the one demo organization and actor to protected services. Scoped repository queries and composite foreign keys enforce the same organization in persisted links.
15. **Where is the browser token kept?** `frontend/src/auth/AuthProvider.tsx` keeps it in memory, cancels requests and clears TanStack Query state when the session ends. It is not persisted in browser storage.

## PostgreSQL and schema

16. **Why PostgreSQL instead of MySQL?** This project uses PostgreSQL's `ON CONFLICT`, JSONB evidence, composite scoped keys and measured `EXPLAIN (ANALYZE, BUFFERS)` plans. These are implementation reasons, not a claim that MySQL cannot support the workflow.
17. **Which constraints prevent duplicate uploads?** V2's `uq_import_batches_fingerprint` covers organization, source type and SHA-256 bytes. `imports/ImportBatchClaim#insert` uses the conflict outcome.
18. **Which constraint identifies a run?** V3's `uq_reconciliation_run_identity` covers organization, batch IDs, window and rule version. `reconciliation/RunIdentity.java` expresses that key.
19. **Why composite organization foreign keys?** V2–V5 use them to reject cross-organization references even if Java passes the wrong ID. This is defense for the single demo organization model.
20. **Which indexes were added after benchmarking?** None. The 20,000-reference plan used V3's ordinal and category indexes for scoped result reads. Small metadata scans were cheap. See the benchmark report.

## JPA and Hibernate

21. **Why separate entities from response DTOs?** `ReconciliationResultEntity#toView` produces `ReconciliationViews.Result`. The API gets stable values without exposing managed state or persistence internals.
22. **What does `@Version` do?** `investigation/InvestigationCase.java` has a version field. Hibernate detects a competing update at flush and the API maps it to a stale-version conflict.
23. **Why call `EntityManager.flush()` before audit append?** `InvestigationService#update` forces the optimistic database update first. Only a successful version advance gets a matching audit event.
24. **Why clear the persistence context every 50 results?** `ReconciliationTransactions#persist` bounds managed result entities during a large run while Hibernate executes compatible 50-row JDBC batches.
25. **How was JDBC batching verified?** The Feature 15 trace logged 22 executions of 50 `ReconciliationResultEntity#INSERT` statements for 1,100 findings. The 10,000-row median also fell from 4,720 to 3,365 ms. See `docs/performance/benchmark-report.md`.

## REST APIs and validation

26. **How are HTTP errors kept consistent?** `common/ApiProblems.java` maps domain failures to structured problem responses with codes. Controllers avoid returning raw internal exceptions.
27. **Why distinguish 201 from 200 on POST?** A new import or run returns 201. An identical replay returns 200 with the same ID. The response communicates whether durable work was created.
28. **What protects multipart import inputs?** `imports/CsvImportParser.java` checks byte and row limits, UTF-8, exact headers, field formats, statuses, timestamps and amount precision before persistence.
29. **How is result pagination bounded?** `ReconciliationService#results` validates page size at 1–100. `ReconciliationTransactions#page` reads stored results in ordinal order.
30. **How is CSV export made safer?** `reporting/ReconciliationCsv.java` prefixes formula-like text before RFC4180 quoting. `ReportingController` builds an attachment name from the run UUID and requires OPERATOR scope.

## Transactions and failure

31. **What happens when import persistence fails halfway?** `ImportBatchWriter` writes the batch and all rows in one transaction, so the claim and rows roll back. The PostgreSQL integration suite injects a later-row failure and retries.
32. **What happens when reconciliation persistence fails halfway?** `ReconciliationTransactions#persist` claims a run, inserts findings and marks completion in one transaction. An insert failure rolls back the earlier inserts and claim. The integration test retries the same identity.
33. **Why can two requests compute a reconciliation but persist only one run?** The computation occurs before the database claim. V3's unique identity arbitrates persistence, and the loser reads the committed winner's run.
34. **Why is audit in the business transaction?** `AuditService#append` uses mandatory transaction propagation. A failed audit insert rolls back the case or note mutation instead of leaving an unaudited change.
35. **What does `READ_COMMITTED` mean here?** The claim path can see the winner after a uniqueness wait in a later statement. It does not make Java prechecks concurrency-safe by themselves.

## Concurrent investigation work

36. **How does PostgreSQL prevent lost updates?** The JPA version predicate or conditional note update allows one expected version to advance. The losing request sees a conflict rather than overwriting the winner.
37. **Why must adding a note advance the parent case version?** Otherwise a second operator could submit a note based on stale case context without noticing. `InvestigationService#addNote` uses `CaseRepository#advanceForNote` and appends the new audit version.
38. **What does the stale browser flow do?** `frontend/src/pages/InvestigationsPages.tsx` preserves the draft, refreshes case and audit state, and requires explicit acknowledgement before resubmitting.
39. **Can a resolved case change the original finding?** No. The case points to a result, and `InvestigationService` changes only case metadata, notes and audit rows. The Chrome and database snapshot checks verified source/result immutability.
40. **What order is audit history in?** `AuditService#history` reads by case version. V5's `uq_audit_case_version` prevents two events from claiming the same organization, case and version.

## Idempotency and algorithms

41. **What happens when two identical uploads arrive concurrently?** `ImportBatchClaim#insert` attempts the V2 unique fingerprint. One transaction commits, the other waits and returns the existing batch ID after the conflict resolves.
42. **Why hash file bytes instead of parsed rows?** The approved replay contract is byte-identical content within organization and source. `CsvImportParser` calculates the SHA-256 fingerprint from bounded original bytes.
43. **How does reconciliation handle duplicate references?** `ReconciliationEngine#reconcile` groups candidates by canonical reference. Multiple candidates are retained and classified before one-to-one comparison.
44. **Why sort references?** A stable stored ordinal makes result pages and CSV reports reproducible for the same batches, window and rule version. The engine sorts the union of canonical references.
45. **What is the complexity of matching?** Grouping and lookup are average linear in eligible rows. Sorting distinct references adds `O(k log k)`. The bounded engine and result list use `O(n + m)` space.

## Testing and evidence

46. **Why test against real PostgreSQL?** The unique conflicts, scoped foreign keys, transaction rollback and optimistic version behavior depend on database semantics. The latest gate passed 44 PostgreSQL integration tests.
47. **What does the full automated gate cover?** It passed 96 backend unit tests, 44 PostgreSQL integration tests and 34 frontend unit/component tests. The packaged Chrome workflow passed separately.
48. **What did the Chrome workflow verify?** Two roles, CSV validation and replay, PAY101–PAY104, report download, two-operator conflict, audit history, responsive layouts and persistence after restart.
49. **Why use isolated databases for tests?** Test configuration points at a dedicated `settleguard_test` database. The release runner provisions a separate fresh cluster and random local credentials.
50. **Which failure proves atomic import?** The import integration test makes a later row fail, verifies neither the claim nor earlier row remains, then retries the same file successfully.

## Performance engineering

51. **What are the benchmark limits?** Three fresh local executions per size yield medians and observed ranges. They do not establish production throughput, p95, or reliable Java heap peaks.
52. **What was measured at 20,000 references?** With 10,000 source rows on each side, median reconciliation API latency changed from 8,730 to 5,907 ms. This is a synthetic local result.
53. **Why retain buffered reports?** The supported run is bounded to 20,000 references. The largest measured CSV body was about 1.19 MB and the observed report latency was modest. Concurrent Java heap peaks remain unmeasured.
54. **What did route splitting change?** `frontend/src/app/AppRoutes.tsx` lazily loads page modules. The initial JavaScript chunk fell from 540,288 to 493,719 bytes, while total emitted JavaScript rose 1.1%.
55. **What does `EXPLAIN (ANALYZE, BUFFERS)` show?** It executes the query and reports actual plan nodes, times and buffer usage. Feature 15 observed existing result indexes serving scoped pages and reports.

## System design and future questions

56. **Why not Kafka or Redis?** The implemented bounded synchronous workflow needs durable PostgreSQL constraints and transactions. There is no measured queue or cache requirement in this local MVP.
57. **What changes for one million records?** Hypothetically, use measured chunking or an asynchronous job model, resumable state, streaming output and redesigned pagination after specifying atomicity and operational requirements. The current 10,000-row-per-source limit remains in force.
58. **What would multi-organization support require?** Hypothetically, provision organization membership and administration, test all scoped joins and authorization paths, and harden operations. The current app fixes one demo organization.
59. **What does a missing provider row prove?** Only that no eligible provider record exists in the chosen batches and UTC window. It does not prove money was lost or that a provider failed settlement.
60. **What would production readiness require?** Hypothetically, TLS, managed secrets, stronger token lifecycle and login throttling, deployment operations, monitoring and compliance review. SettleGuard has not been deployed or certified for real financial use.

[Architecture](../architecture.md) · [Learning roadmap](../learning/00-study-roadmap.md) · [Tests and browser evidence](../verification/system-verification-report.md) · [Benchmark methods](../performance/benchmark-report.md)
