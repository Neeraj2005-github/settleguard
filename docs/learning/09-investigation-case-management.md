# Investigation case management study notes

A case records an operator's decision about an immutable reconciliation exception. Its `resultId` identifies the original finding. The existing reconciliation results API supplies its amounts, candidate rows and rule evidence.

## Request to commit

1. Spring Security admits an authenticated OPERATOR. The controller takes actor and organization from the principal and rejects unexpected fields.
2. For creation, the service checks the completed result in that organization and rejects matched results. PostgreSQL's unique organization/result key arbitrates creation. The winner inserts an OPEN case and its CASE_OPENED event at version zero. A repeated request reads the existing case.
3. For a patch or note, the service reads the scoped case and checks the expected version. The transition matrix governs status changes. A supplied assignee is validated under a user row lock, which serializes assignment with account deactivation.
4. For a patch, Hibernate detects changed fields and checks the existing version when it flushes. For a note, a dedicated version-qualified update advances the parent before writing the child. The service rereads the parent after clearing the persistence context.
5. The audit service appends one event using the resulting version. The same transaction commits case changes, notes and audit. A persistence failure rolls all of them back.

## File walkthrough

| File | Responsibility |
| --- | --- |
| [V5 migration](../../backend/src/main/resources/db/migration/V5__create_investigation_tables.sql) | Creates scoped case, note and audit tables, ownership constraints and paging keys. |
| [InvestigationController.java](../../backend/src/main/java/com/settleguard/investigation/InvestigationController.java) | Implements six routes, strict request fields, bounded text, versions and pagination. |
| [InvestigationService.java](../../backend/src/main/java/com/settleguard/investigation/InvestigationService.java) | Coordinates result checks, case creation, assignment, versioning, notes and audit transactions. |
| [CaseStatus.java](../../backend/src/main/java/com/settleguard/investigation/CaseStatus.java), [CaseTransitions.java](../../backend/src/main/java/com/settleguard/investigation/CaseTransitions.java) | Define the lifecycle and require resolution and reopening reasons. |
| [InvestigationCase.java](../../backend/src/main/java/com/settleguard/investigation/InvestigationCase.java), [CaseRepository.java](../../backend/src/main/java/com/settleguard/investigation/CaseRepository.java) | Map case state and `@Version`, scope JPA queries and explicitly advance the parent for note creation. |
| [CaseNote.java](../../backend/src/main/java/com/settleguard/investigation/CaseNote.java), [NoteRepository.java](../../backend/src/main/java/com/settleguard/investigation/NoteRepository.java) | Map append-only notes and read them by timestamp then ID. |
| [InvestigationViews.java](../../backend/src/main/java/com/settleguard/investigation/InvestigationViews.java) | Exposes immutable case, note and page DTOs. |
| [AuditAction.java](../../backend/src/main/java/com/settleguard/audit/AuditAction.java), [AuditEvent.java](../../backend/src/main/java/com/settleguard/audit/AuditEvent.java), [AuditView.java](../../backend/src/main/java/com/settleguard/audit/AuditView.java) | Define event types, scoped identity, version, and JSONB snapshots. |
| [AuditService.java](../../backend/src/main/java/com/settleguard/audit/AuditService.java) | Requires a caller transaction for writes and pages events by version. |
| [UserService.java](../../backend/src/main/java/com/settleguard/auth/UserService.java), [ReconciliationService.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationService.java) | Expose narrow cross-feature operations for assignee validation and scoped completed-result eligibility. |
| [ApiSecurity.java](../../backend/src/main/java/com/settleguard/security/ApiSecurity.java), [ApiProblems.java](../../backend/src/main/java/com/settleguard/common/ApiProblems.java) | Enforce operator authority and map optimistic-lock failures to a safe 409. |
| [CaseTransitionsTests.java](../../backend/src/test/java/com/settleguard/investigation/CaseTransitionsTests.java), [InvestigationIntegrationTests.java](../../backend/src/test/java/com/settleguard/investigation/InvestigationIntegrationTests.java) | Exercise the transition matrix and real PostgreSQL constraints, rollback and authenticated endpoints. |

## Interview questions

1. **Why model transitions explicitly?** An enum defines valid states. A state machine also defines which movement is valid from the current state.
2. **How does case creation avoid races?** The database serializes competing inserts on the unique organization/result key. The loser reads the committed case.
3. **Why are the foreign keys scoped?** A matching UUID is insufficient when its parent belongs to a different organization.
4. **How do entities differ from DTOs?** Entities track database state. DTOs expose a specific response contract without exposing relationships or internal fields.
5. **What does dirty checking do?** Hibernate compares tracked entity fields against their loaded state and writes changes at flush.
6. **Why check expectedVersion twice?** The first check rejects a stale client promptly. The version in the SQL predicate protects the interval between the read and the write.
7. **Why explicitly advance the parent when adding a note?** Inserting a note is a child write. It need not dirty the parent entity, so the application executes a version-qualified parent update.
8. **Why clear the persistence context after the parent update?** A bulk update bypasses Hibernate's tracked entity. Clearing makes the next read pick up the real version.
9. **What prevents duplicate audit events?** Each case version has one allowed audit row, enforced by a unique database key.
10. **What happens if audit storage fails?** The transaction rolls back the parent and any child writes. The previous case version stays visible.
11. **Why lock a user for assignment?** It orders the eligibility check with a concurrent deactivation of that user.
12. **What proves rollback in an integration test?** PostgreSQL rejects a required write, then a separate read verifies that attempted changes and their version did not commit.
13. **How are financial records preserved?** The case refers to a completed reconciliation result. Case mutation code writes only the case, note and audit tables.
