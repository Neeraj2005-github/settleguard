# Reconciliation persistence and APIs study notes

## From request to committed response

1. The Gate 1 filter verifies the temporary bearer token and supplies the demo organization. The controller checks the two batch UUIDs and UTC-normalized half-open window. The server chooses rule version v1.
2. The service looks up both committed import batches for that organization. Their source types must match their roles. It checks for an identical completed run before loading rows.
3. Source readers use organization, batch and timestamp to load only eligible rows. They return row UUIDs, record numbers and normalized values in source order. No write transaction is held while the in-memory engine compares those immutable inputs.
4. A separate transactional bean tries `INSERT ... ON CONFLICT ... DO NOTHING RETURNING id` under READ COMMITTED. The winner inserts every result with JPA, flushes them, stamps completion and commits. If a row fails, the transaction rolls back the claim and any earlier results.
5. A duplicate claim waits for the competing transaction. After a commit, a fresh READ COMMITTED statement sees the original completed run and returns it. If the first transaction rolls back, the contender can claim the identity. Concurrent requests can both compute results. Only one completed run is stored.
6. The API returns metadata and counts derived from committed results. Page reads check the scoped run, count matching records and use a bounded SQL page ordered by ordinal. The DTO has fixed-scale amount strings and the approved evidence fields.

## File walkthrough

| File | Role |
| --- | --- |
| [V3__create_reconciliation_tables.sql](../../backend/src/main/resources/db/migration/V3__create_reconciliation_tables.sql) | Adds typed batch references, run identity, result uniqueness, money checks, category/rule constraints and paging indexes. |
| [InternalPaymentReader.java](../../backend/src/main/java/com/settleguard/transactions/InternalPaymentReader.java), [ProviderSettlementReader.java](../../backend/src/main/java/com/settleguard/statements/ProviderSettlementReader.java) | Read scoped immutable input values from PostgreSQL without loading raw fields or navigating JPA relationships. |
| [ReconciliationService.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationService.java), [RunIdentity.java](../../backend/src/main/java/com/settleguard/reconciliation/RunIdentity.java) | Validate batch types and scope, select v1, orchestrate reads and the unchanged engine, and pass the identity to persistence. |
| [ReconciliationFailure.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationFailure.java) | Reports expected missing resources or wrong batch types without leaking persistence errors. |
| [ReconciliationRunClaim.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationRunClaim.java), [ReconciliationTransactions.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationTransactions.java) | Claim the run with JDBC, write results with JPA, stamp completion, and handle scoped summaries and pages. |
| [ReconciliationRunEntity.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationRunEntity.java), [ReconciliationResultEntity.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationResultEntity.java) | Map UUIDs, timestamps, exact decimals, enums, and structured JSONB evidence. |
| [ReconciliationRunRepository.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationRunRepository.java), [ReconciliationResultRepository.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationResultRepository.java) | Use Spring Data JPA for completed-run identity, aggregate category counts, and scoped ordinal pages. |
| [ReconciliationViews.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationViews.java) | Defines immutable run, result, and page API DTOs separate from entities. |
| [ReconciliationController.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationController.java), [ApiSecurity.java](../../backend/src/main/java/com/settleguard/security/ApiSecurity.java), [ApiProblems.java](../../backend/src/main/java/com/settleguard/common/ApiProblems.java) | The historical test-source routes and loopback bearer gate were superseded by protected production routes and the shared safe error shape. |
| [ReconciliationIntegrationTests.java](../../backend/src/test/java/com/settleguarddev/imports/ReconciliationIntegrationTests.java) | Exercises the signature fixtures, SQL constraints, money and JSONB round trips, a verified database lock race, rollback and retry, and restart. |

The unique run key supports replay lookup. The unique organization/run ordinal index supports unfiltered pages, and organization/run/category/ordinal supports filtered pages and category counts. The organization/ID run key supports scoped lookup. A result has one relational reference per canonical business key. Candidate UUIDs, record numbers, counts, mismatch codes, statuses, and the explanation live in JSONB. Amounts live in `NUMERIC(19,2)` columns. The run carries the rule version. Missing and duplicate results have null pair amounts and statuses.

## Interview questions and answers

1. **Why separate the engine from the application service?** The engine knows business rules. The service knows authorization scope, transactions, and the repositories.
2. **Why scope both the source and result queries?** A valid UUID alone does not prove ownership. Including organization and parent identity in every query prevents accidental exposure.
3. **Why load inputs before the write transaction?** Accepted source rows are immutable. Loading and comparing them first keeps locks and connections free while the engine computes.
4. **Where is the atomic boundary?** The Spring proxy on the transaction bean wraps claim, result flush, and completion. An error rolls all three back.
5. **Why use both JDBC and JPA?** JDBC expresses PostgreSQL's atomic claim directly. JPA maps result rows and provides scoped read queries. Spring binds both to one transaction.
6. **What makes an identical run?** The organization, both selected batches, normalized start and end, and the rule version.
7. **What happens to a competing insert?** It waits on the unique key. It can claim after rollback or see the committed run in its next READ COMMITTED statement.
8. **Why distinguish 201 and 200?** The first confirms creation. A replay returns the same resource and Location without creating another stored run.
9. **Why put evidence in JSONB?** Candidate lists vary in length. JSONB preserves ordered candidates and typed fields without needing a separate relational row for every candidate in this MVP.
10. **Why put money in relational decimal columns?** PostgreSQL enforces precision and the delta check, and Java can read the values as exact BigDecimal values.
11. **Why use ordinal paging?** The immutable run has a stable unique ordinal for every finding, so consecutive pages are reproducible.
12. **How do these queries avoid N+1?** A page loads the result rows and their evidence together, with separate scoped existence and count queries. It never dereferences a JPA relationship for each result.
13. **How do the tests prove concurrency and rollback?** PostgreSQL reports both lock waits before the test releases an advisory lock. A separate trigger rejects the second result only after observing the unfinished run and first result, then the test checks committed state and retries.
