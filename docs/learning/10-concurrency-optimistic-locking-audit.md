# Investigation concurrency and audit integrity

## What a case mutation does

The controller derives operator identity from the JWT-authenticated account. The transactional service reads a case by organization and ID, validates the client's expected version and business transition, then issues a conditional write. Audit is part of that same transaction. The Spring transaction proxy commits before the endpoint can return a success.

For PATCH, Hibernate dirty-checks the managed case and flushes a versioned update. Simplified SQL:

~~~sql
UPDATE investigation_cases
SET status = ?, assignee_id = ?, resolution_reason = ?, updated_at = ?, version = ?
WHERE id = ? AND version = ?;
~~~

A stale writer matches zero rows and Hibernate raises an optimistic-lock exception. The scoped SELECT establishes ownership before Hibernate updates the globally unique primary key. The explicit JPQL note update also includes organization and ID in its predicate:

~~~sql
UPDATE investigation_cases
SET version = version + 1, updated_at = ?
WHERE organization_id = ? AND id = ? AND version = ?;
~~~

Adding a child note alone would not mark the managed parent dirty. After the version bump, Spring Data clears the persistence context. The service reloads the parent, uses the resulting version in the audit and response, and persists the note. A failed note or audit write rolls everything back, including the parent version.

Under PostgreSQL READ COMMITTED, ordinary reads use MVCC snapshots. Both operators can read the same committed version. When their writes contend, PostgreSQL waits on the row lock, then rechecks the update predicate against the latest committed row. Checking the version only in Java would leave a race after the read. Global transaction isolation is unchanged. The existing pessimistic assignee lock serializes eligibility with account deactivation. Case creation uses the organization/result unique key and a conflict-targeted insert. [PostgreSQL READ COMMITTED](https://www.postgresql.org/docs/17/transaction-iso.html#XACT-READ-COMMITTED)

## Two operators resolve one case

~~~mermaid
sequenceDiagram
    participant A as Operator A
    participant B as Operator B
    participant P as PostgreSQL
    A->>P: Read IN_REVIEW, version 1 through API
    B->>P: Read IN_REVIEW, version 1 through API
    A->>P: UPDATE WHERE version = 1
    B->>P: UPDATE WHERE version = 1, wait for A
    A->>P: Append CASE_UPDATED for version 2 and commit
    P-->>A: HTTP 200, RESOLVED at version 2
    P-->>B: Predicate matches zero rows, rollback
    Note over B: HTTP 409 STALE_VERSION, no audit event
    B->>P: Reload case version 2 through API
    B->>P: Explicitly choose next action using version 2
~~~

Either operator may win. A business conflict requires a fresh read and an intentional action. The client never automatically retries with the new version. Audit history has one row per committed version via the database uniqueness constraint. The application exposes append and read operations only. A privileged database operator can still change rows.

## File walkthrough

| File | Role |
| --- | --- |
| [InvestigationCase.java](../../backend/src/main/java/com/settleguard/investigation/InvestigationCase.java) | Managed case entity and Hibernate `@Version` field. |
| [InvestigationService.java](../../backend/src/main/java/com/settleguard/investigation/InvestigationService.java) | Scoped reads, expected-version precheck, dirty checking and flush, transaction boundary, snapshots and audit calls. |
| [CaseRepository.java](../../backend/src/main/java/com/settleguard/investigation/CaseRepository.java) | Version-qualified note update and persistence-context clearing. |
| [ApiProblems.java](../../backend/src/main/java/com/settleguard/common/ApiProblems.java) | Problem Details for stale optimistic writes, including commit-time wrappers. |
| [AuditService.java](../../backend/src/main/java/com/settleguard/audit/AuditService.java) | Appends within a mandatory existing transaction and pages history by version. |
| [V5 migration](../../backend/src/main/resources/db/migration/V5__create_investigation_tables.sql) | Enforces case identity, scoped associations, and case-version audit uniqueness. |
| [InvestigationConcurrencyTests.java](../../backend/src/test/java/com/settleguard/investigation/InvestigationConcurrencyTests.java) | Real JWT sessions, PostgreSQL-observed races, audit and rollback checks. |
| [InvestigationConflictMappingTests.java](../../backend/src/test/java/com/settleguard/investigation/InvestigationConflictMappingTests.java) | MVC regression for a nested optimistic exception during transaction completion. |

## How the tests coordinate

Two JVM executor tasks rendezvous with latches and make independent HTTP requests, each using an operator's JWT. An independent PostgreSQL transaction holds the case row lock. The test polls PostgreSQL for both blocked version-qualified UPDATE statements before releasing the lock. The polling interval allows PostgreSQL to report the wait. The observed condition decides when to proceed. The opening test instead blocks audit insertion with a test-only table lock so a second creation contends for the unique key. The suite releases locks and workers in cleanup, gives each run distinct synthetic import bytes, and reads committed state separately from the racing requests.

## Test evidence

The nine PostgreSQL integration tests passed in each of five independent Maven runs, followed by a full build with 76 passing unit tests and 37 passing PostgreSQL integration tests. Each paired mutation committed one new version and one audit event while its competitor returned `409 STALE_VERSION`. Two concurrent case-opening requests returned 201 and 200 with the same case ID and one version-0 audit event. Forced audit failures rolled back the assignment or note and the parent version, and deliberate retries succeeded. The tests checked ordered audit pages and actor, timestamp, and case-version integrity. The MVC tests separately simulated an optimistic-lock cause wrapped by a commit exception and verified the sanitized 409 response.

For PAY102, both operators read version 1. One resolution returned 200 and advanced the case to version 2. The other returned 409. A subsequent note returned 201 at version 3, and reopening returned 200 at version 4. The case ended with one note and five audit events. The source rows and reconciliation result retained their original values, including the -100.00 INR difference.

## Interview questions

1. **What is a lost update?** A later writer overwrites an earlier write based on state that both read before either committed.
2. **Why is a SELECT followed by an unconditional UPDATE unsafe?** The state can change between the read and write. The unconditional write still succeeds after it waits.
3. **How does ACID apply here?** Atomicity joins case, note and audit writes. Constraints enforce consistency, isolation governs concurrent visibility, and PostgreSQL persists committed changes.
4. **What is MVCC?** PostgreSQL keeps row versions so readers see an appropriate committed snapshot while writers update data.
5. **What does READ COMMITTED mean?** Ordinary statements see a snapshot of what committed before that statement began.
6. **What does `@Version` do?** Hibernate includes the loaded version in the update predicate and advances it when the update succeeds.
7. **Why also validate the version in the service?** It avoids doing business work for clients already stale at the initial read.
8. **Why flush the case before appending audit?** It detects stale writes and supplies the new version for the audit event.
9. **Can a successful flush still roll back?** Yes. Flush sends SQL. Commit makes the transaction durable, and later writes can still fail.
10. **Why advance the parent explicitly for notes?** A child INSERT does not inherently dirty the case entity.
11. **Why clear the persistence context after the note update?** Bulk JPQL does not synchronize managed objects, so the cached version would otherwise be stale.
12. **How do optimistic and pessimistic locking differ?** Optimistic writes detect competing changes with a predicate. Pessimistic locks reserve a resource and block incompatible work.
13. **Why does the service use a transaction proxy?** The proxy starts the transaction, commits before returning, or rolls back on failure.
14. **Why return 409?** The request was valid against an earlier version. The operator must review the current state before choosing another update.
15. **Why use constraints for case creation?** Multiple workers or processes can see no existing case. Only the database can enforce uniqueness across all of them.
16. **Why append audit in the same transaction?** A separate transaction could record a change that rolled back or omit a change that committed.
17. **Why isn't a synchronized Java block enough?** It only coordinates threads in one JVM. Database constraints and predicates apply to every client.
18. **How do these tests rule out a lucky timing result?** They verify the exact database lock waits before permitting either write to finish, then check committed versions, notes, and audit rows.
