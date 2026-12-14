# SettleGuard Engineering Instructions

## Project and source of truth

SettleGuard is a learning-focused settlement discrepancy investigation platform. It imports synthetic internal payment records and synthetic provider statements, reconciles them deterministically, explains differences with evidence, and supports an auditable operator investigation workflow. It is not a payment processor, bank, refund service, or production finance system. Use synthetic financial data only.

Read `docs/SettleGuard_Master_Project_Handoff.md` before implementing a feature. Treat it as the product specification. Newer explicit user instructions supersede older workflow rules in that handoff.

## Stack and architecture

- Java 21, Spring Boot, Maven, PostgreSQL, Flyway, Spring Data JPA, Spring Security, and React with TypeScript.
- One modular monolith with PostgreSQL as the source of truth. Organize backend code by feature under `com.settleguard`.
- Model the MVP for one demo organization. Document its security boundary before implementing protected APIs, then enforce it consistently.
- Introduce only modules and dependencies needed by the authorized feature. Keep API DTOs separate from persistence entities. Access another feature through its public service boundary, not its internal persistence details.
- Do not add Docker, Kafka, Redis, Kubernetes, microservices, live payment integrations, or AI features to the MVP. Do not speculatively implement future features.

## Implementation rules

- Inspect relevant code and explain the feature plan before editing. Implement only the authorized feature or milestone; change related files together when necessary.
- Prefer clear names, small cohesive classes, constructor dependency injection, and interfaces where they serve a real boundary. Keep controllers focused on HTTP, services on business rules and transaction boundaries, and repositories on persistence.
- Validate external input and use centralized exception handling with consistent, meaningful HTTP errors. Never expose internal errors or credential values in responses or logs.
- Use `BigDecimal` and PostgreSQL `NUMERIC` for money. Define currency, scale, rounding, and the gross-amount comparison contract. Never use floating-point money arithmetic.
- Manage schema changes with Flyway. Enforce invariants through foreign keys, unique and check constraints, and appropriate indexes. Use `@Transactional` for atomic operations; Java prechecks alone do not ensure concurrent correctness.
- Match only unambiguous references with versioned deterministic rules. Preserve source-row provenance and immutable reconciliation evidence. Make imports idempotent with content fingerprints and database uniqueness. Define reconciliation rerun identity and behavior before implementing it.
- Protect investigation changes with optimistic locking and valid transitions. Record actor, time, and changes in append-only audit history. Resolving a case must not mutate imported source records.
- Use secure password hashing, authentication, role-based authorization, and organization scoping for protected operations. Treat uploaded files and exported CSV content as untrusted. Never hardcode secrets or commit credentials.
- Add relevant unit tests and real PostgreSQL integration tests for persistence, constraints, transaction failures, idempotency, authorization, and concurrency as those behaviors are implemented. Report actual test and performance results only.
- Update documentation and `docs/development-log.md` with completed work, design decisions, pending work, actual verification results, and known issues. Do not claim a feature is complete until its acceptance criteria are verified.

## Feature completion and manual commit checkpoint

1. Work on one explicitly authorized feature or milestone at a time. Related files may be created, modified, renamed, or removed within its scope. Do not stop for individual file approvals.
2. Run relevant verification, fix in-scope failures, and report verification blocked by the environment.
3. At the feature checkpoint, summarize changed files, decisions, commands, actual results, limitations, and a suggested commit message. Ask the user to review and manually commit.
4. Stop and wait for explicit user approval before starting the next feature. Silence is not approval.
5. Never run `git add`, `git commit`, `git push`, `git reset`, `git clean`, or deployment commands. The user handles all Git staging, commits, and pushes. Ask before other destructive changes or external deployment unless already authorized for the current milestone.

The user studies implementation concepts separately. Keep milestone handoffs practical, without quizzes or lengthy tutorials unless requested.
