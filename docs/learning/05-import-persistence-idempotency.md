# Import persistence and idempotency study notes

## Controller-to-database flow

1. The test launcher binds to IPv4 loopback and uses `settleguard_test`. Its filter checks a per-launch bearer token and supplies a server-chosen operator and organization.
2. The controller requires one multipart file part named `file`. `ImportService.upload` invokes the Feature 04 parser before opening a transaction. Invalid files never reach a batch insert.
3. The service calls the separate Spring-managed `ImportBatchWriter` bean. Its claim component verifies the demo organization and attempts an insert using the fingerprint constraint.
4. The winner persists every source row with JPA in the JDBC claim's transaction. Spring commits before returning the outcome to the service. The controller returns HTTP 201 with the batch Location.
5. A contender waits for the uncommitted fingerprint key. If the winner commits, the insert returns no ID. A fresh READ COMMITTED statement finds the committed batch and the controller returns HTTP 200 with the original metadata. If the winner rolls back, a contender can claim the key.
6. A database exception leaves the write transaction, rolling back the batch and its rows. The HTTP advice returns a safe Problem Details response. A new request can retry the same bytes.

## File-by-file walkthrough

| File | Role |
| --- | --- |
| [V2__create_import_tables.sql](../../backend/src/main/resources/db/migration/V2__create_import_tables.sql) | Defines accepted batches, source rows, ownership, typed foreign keys and indexes. |
| [CsvImportParser.java](../../backend/src/main/java/com/settleguard/imports/CsvImportParser.java) | Reused for exact-byte hashing, validation and normalization. |
| [ImportService.java](../../backend/src/main/java/com/settleguard/imports/ImportService.java) | Selects a parser, calls the writer bean and exposes scoped batch lookup. |
| [ImportBatchWriter.java](../../backend/src/main/java/com/settleguard/imports/ImportBatchWriter.java) | Defines the READ COMMITTED writes and the read-only lookup. |
| [ImportBatchClaim.java](../../backend/src/main/java/com/settleguard/imports/ImportBatchClaim.java) | Uses Spring JDBC for the demo organization lookup and atomic PostgreSQL insert. |
| [ImportBatchRepository.java](../../backend/src/main/java/com/settleguard/imports/ImportBatchRepository.java) | Spring Data JPA reads by organization plus ID or source and fingerprint. |
| [ImportBatchEntity.java](../../backend/src/main/java/com/settleguard/imports/ImportBatchEntity.java) and [ImportBatchView.java](../../backend/src/main/java/com/settleguard/imports/ImportBatchView.java) | Map batch storage and expose a separate immutable response with a hex digest. |
| [InternalTransactionEntity.java](../../backend/src/main/java/com/settleguard/transactions/InternalTransactionEntity.java) and [ProviderStatementRowEntity.java](../../backend/src/main/java/com/settleguard/statements/ProviderStatementRowEntity.java) | Map UUIDs, precision-19 scale-2 amounts, string enums, UTC instants and JSONB provenance. Scalar IDs keep persistence relationships simple. |
| [InternalTransactionStore.java](../../backend/src/main/java/com/settleguard/transactions/InternalTransactionStore.java) and [ProviderStatementRowStore.java](../../backend/src/main/java/com/settleguard/statements/ProviderStatementRowStore.java) | Call `EntityManager.persist` for source rows in the existing transaction. JPA writes are individual inserts. |
| [Gate1ImportLauncher.java](../../backend/src/test/java/com/settleguarddev/imports/Gate1ImportLauncher.java) and [Gate1ImportConfiguration.java](../../backend/src/test/java/com/settleguarddev/imports/Gate1ImportConfiguration.java) | Place temporary access on a test-only classpath with a loopback bind, bearer check and import-only allowlist. |
| [ImportController.java](../../backend/src/test/java/com/settleguarddev/imports/ImportController.java) and [ImportProblems.java](../../backend/src/test/java/com/settleguarddev/imports/ImportProblems.java) | Accept multipart uploads and metadata reads and translate errors into safe HTTP responses. |
| [ImportIntegrationTests.java](../../backend/src/test/java/com/settleguarddev/imports/ImportIntegrationTests.java) | Starts the real Gate 1 launcher, inspects PostgreSQL, forces rollback with a trigger and observes two independent transactions competing for the same fingerprint. |

The fingerprint key contains organization, source type and the 32-byte SHA-256 digest. Each typed batch foreign key requires the same organization, batch ID and source type in parent and child. Source row numbers are unique within a batch. Business references can repeat. An index with organization, batch and timestamp supports future reporting-window queries. A committed batch is accepted by definition.

## Interview questions and concise answers

1. **Where does atomicity come from?** Spring gives the batch claim and JPA inserts one PostgreSQL transaction, so both commit or roll back together.
2. **Why parse before the transaction?** Reading and validating the stream needs no database connection or locks.
3. **Why use a separate writer bean?** The call crosses Spring's `@Transactional` proxy. Self-invocation would bypass it.
4. **How do JDBC and JPA share a transaction?** The JPA transaction manager and Spring JDBC use transaction-aware connection retrieval for the same datasource.
5. **Why is checking before inserting inadequate?** Two requests can both see an empty result. The unique index arbitrates their inserts.
6. **What does a losing `ON CONFLICT DO NOTHING` return?** No ID. The next READ COMMITTED statement can see the winner's batch after commit.
7. **What does PostgreSQL do after a constraint violation?** It rejects subsequent SQL in that transaction until rollback. The service lets the exception cross the transaction boundary.
8. **Why include source type in the fingerprint key?** Internal and provider inputs have separate identity scopes. A filename change leaves byte identity unchanged.
9. **Why include source type in the foreign key?** A batch UUID alone cannot prove the batch has the correct organization and source.
10. **Why separate a DTO and an entity?** The DTO exposes only the public metadata contract. The entity handles mapping without serializing persistence fields.
11. **How is concurrent upload testing deterministic?** A trigger holds the winner at an advisory lock and the test observes the contender waiting on the fingerprint insert before releasing the lock.
12. **What does Problem Details provide?** A consistent error envelope with machine-readable codes, safe validation details, and an opaque trace ID.
