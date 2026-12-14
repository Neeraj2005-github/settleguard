# SettleGuard requirements and architecture

## Purpose and scope

Finance operations teams compare internal payment records with a provider statement to investigate differences. Missing records can reflect timing and reporting windows. Duplicate references can make a one-to-one match unsafe, and comparing net settlement to gross charges can create false discrepancies. SettleGuard uses one synthetic provider, one INR gross comparison contract and one demo organization. The system supports inspection and investigation. Live integrations, movement of funds, refunds, fee accounting, fuzzy matching, multi-tenant administration, asynchronous batch processing, Docker, Kafka, Redis, Kubernetes, microservices and AI are outside the MVP.

## User journey

1. An ADMIN provisions an OPERATOR. The operator signs in.
2. The operator uploads internal and provider CSVs. A valid upload returns a batch ID and an exact replay returns the same ID.
3. The operator selects the two batches and a reporting window. The run returns reference-level category totals. The operator pages through results and inspects the source evidence.
4. The operator opens a case for an exception, assigns it, moves it to review, adds a note and resolves it with a reason. Reopening preserves earlier history. A second operator with a stale version gets a conflict and reloads.
5. The operator reviews the audit history and downloads a CSV report. Repeating the same run preserves the result IDs and counts. The state is available after restart.

## Functional requirements and acceptance checks

| Area | Required behavior | Acceptance check |
| --- | --- | --- |
| Accounts | ADMIN manages operators. OPERATOR executes reconciliation and investigations. | Sign in with a provisioned account. Missing/expired token gives 401; valid wrong role gives 403; inaccessible resource gives 404. Deactivation or password change invalidates previous tokens. Packaged app excludes the Gate 1 test launcher. |
| Imports | Validate bounded UTF-8 CSVs, retain row provenance and hash bytes scoped by organization/source. Reject invalid input atomically. | Reject wrong header, currency, timestamp, precision and one invalid row in a valid file. Force an insert failure and verify no batch survives. Concurrent same-file requests return one batch ID and one source row set. |
| Reconciliation | Exact deterministic reference matching within the window with versioned evidence. | Assert all PAY101–PAY104 outputs in the data contract. Test missing internal, duplicate-only side, both-side ambiguity, dual mismatch, empty runs and start/end boundaries. Concurrent identical requests produce one run; failed writes leave no partial results. Changing window, batch or rule version yields a separate run. |
| Investigation | Explicit case opening, optional assignment, guarded transitions, notes and immutable evidence. | Opening twice returns one case and one open event. Two concurrent notes or edits on the same version yield one success and one 409. An injected audit failure rolls back the parent write and note. Invalid transitions leave state intact. |
| Reporting and UI | Support import, run, summary, evidence, investigation and export workflows. | Run the scripted demo from a fresh synthetic database, verify pagination order and filters, inspect audit history after reopening, test CSV formula neutralization and verify persistence after restart. |

## Nonfunctional requirements

- **Integrity:** PostgreSQL is authoritative. Flyway owns schema changes. Use explicit service transactions, database uniqueness, and exact money arithmetic. Source records and reconciliation evidence are immutable once accepted.
- **Security:** enforce the organization boundary and roles in the backend. Use externally supplied secrets, bounded uploads, safe CSV export and sanitized error responses. Use synthetic data everywhere.
- **Operability:** a local PostgreSQL database and one Java 21/Spring Boot application are enough. Log trace IDs and outcome metadata. Keep the React/TypeScript client on HTTP DTOs.
- **Performance:** cap imports at 5 MiB and 10,000 rows. Use bounded synchronous processing and ordered pagination. Measure 1k and 10k scenarios later with documented input and hardware. No latency or throughput claim is established.
- **Testability:** use pure unit tests for normalization/classification and real PostgreSQL tests for constraints and transaction races. The API, data, database and security documents define the expected behavior.

## Component architecture

~~~mermaid
flowchart LR
    UI["React + TypeScript"] --> S["Spring Security"]
    subgraph APP["Spring Boot modular monolith"]
        S --> U["Auth and user API"]
        S --> I["Import API"]
        S --> R["Reconciliation API"]
        S --> V["Investigation API"]
        S --> X["Report API"]
        R --> I
        V --> R
        V --> A["Audit"]
        X --> R
    end
    U --> DB[("PostgreSQL")]
    I --> DB
    R --> DB
    V --> DB
    A --> DB
~~~

Packages live under `com.settleguard` and group controllers, DTOs, services and repositories with their feature. Use constructor injection and shared Problem Details handling.

| Package | Owns and exposes |
| --- | --- |
| auth, security | Account lifecycle, password verification, JWT and request principal. Provide scoped active OPERATOR lookup for assignment. |
| organization | Demo organization lookup and request ownership contract. |
| imports | File parsing, hashing, accepted batches and transaction orchestration. Exposes a scoped read service to reconciliation. |
| transactions, statements | Internal and provider row persistence respectively. Expose explicit scoped write/read operations to imports. |
| reconciliation | Run APIs, pure matching rules, result evidence and immutable reads. Reads inputs through imports and exposes result reads to investigation and reporting. |
| investigation | Case reads and writes, assignments, notes and version checks. Calls audit within its service transaction. |
| audit | Append and read case events for investigation. Has no dependency on investigation internals. |
| reporting | CSV export using reconciliation read contracts. |
| common | Error response types and small shared utilities with no feature dependencies. |

Controllers never return JPA entities. Cross-feature calls use services and immutable projections. Shared database foreign keys enforce ownership without requiring entity graph traversal. Introduce packages as their behavior is implemented.

## Import sequence

~~~mermaid
sequenceDiagram
    actor O as Operator
    participant I as Import service
    participant P as CSV parser
    participant D as PostgreSQL
    O->>I: Submit typed CSV
    I->>P: Hash and validate bounded input
    alt Invalid input
        P-->>I: Validation failure
        I-->>O: 413 or 422 Problem Details
    else Valid input
        P-->>I: Digest and normalized rows
        I->>D: Begin and claim fingerprint
        alt Identity already committed
            D-->>I: Existing batch
            I-->>O: 200 with existing batch
        else Claim won
            I->>D: Insert rows and commit
            I-->>O: 201 with new batch
        end
    end
~~~

## Reconciliation sequence

~~~mermaid
sequenceDiagram
    actor O as Operator
    participant R as Reconciliation service
    participant I as Import read service
    participant M as Matching engine
    participant D as PostgreSQL
    O->>R: Select batches and window
    R->>I: Verify scope and load immutable rows
    R->>M: Group, classify and order
    R->>D: Begin and claim run identity
    alt Identity already committed
        D-->>R: Existing completed run
        R-->>O: 200 with existing summary
    else Claim won
        R->>D: Insert results, mark complete and commit
        R-->>O: 201 with new summary
    end
~~~

## Investigation sequence

~~~mermaid
sequenceDiagram
    actor O as Operator
    participant I as Investigation service
    participant A as Audit service
    participant D as PostgreSQL
    O->>I: Patch case or add note with expectedVersion
    I->>D: Begin, scope case and validate version
    alt Stale version or lost update
        I->>D: Roll back
        I-->>O: 409 Conflict
    else Valid operation
        I->>D: Version-qualified write and optional note insert
        I->>A: Append event for new version
        A->>D: Insert audit event in same transaction
        I->>D: Commit
        I-->>O: Updated response
    end
~~~
