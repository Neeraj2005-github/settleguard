# Feature 13 — Full-stack workflow integration

## Request and data flow

~~~mermaid
flowchart LR
    A[Administrator signs in] --> M[Account profile]
    M --> U[Provision active operators]
    O[Operator signs in] --> P[Account profile]
    P --> I[Upload original CSV bytes]
    I --> B[Discover persisted batches]
    B --> R[Submit UTC reconciliation window]
    R --> E[Inspect stored summary and evidence]
    E --> C[Open or retrieve an investigation]
    C --> L[Assign, review, note, resolve or reopen]
    L --> H[Read committed audit history]
    E --> D[Download authenticated CSV]
    L -->|Stale version| V[Reload and review current case]
    V -->|Explicit resubmission| L
~~~

The browser calls Spring Boot through a scoped Axios instance. Spring Security reloads the active user and enforces endpoint roles. Flyway-managed PostgreSQL stores import metadata and source rows, reconciliation evidence, case state and audit history. Discovery lists use the account organization, database counts and ordered pages. The run listing selects completed runs. Case listing fetches references for the current page in one scoped reconciliation query. The assignee directory returns active operator IDs and usernames.

The upload form builds `FormData` from the selected `File`. Original bytes determine the backend fingerprint. A 201 response identifies a newly stored batch or run, while 200 represents a replay. Upload and reconciliation have 60-second and 120-second client timeouts because the backend processes them synchronously. A timeout leaves the transaction outcome uncertain. Check the history or retry the exact request to use database idempotency.

Date fields in the run form are labeled UTC. The client validates the displayed values, builds explicit UTC timestamps and sends the start and exclusive end. PostgreSQL and Java retain `NUMERIC(19,2)` and `BigDecimal`. The API uses plain decimal strings. The browser groups the integer part with `BigInt` and preserves the fractional digits and sign verbatim. Empty comparison values display as a dash. Category totals come from the complete run response.

Case edits carry the version the operator reviewed. A 409 `STALE_VERSION` preserves the input, reloads the case, notes and audit, and blocks submission until the operator acknowledges a newer version. The new version is used only on an explicit submit. Successful requests refresh the affected case and list keys. Existing status, note and audit transactions enforce concurrent correctness in the database.

The report button requests a Blob with bearer authentication, verifies the CSV response type, uses a filename derived from the validated run UUID, and revokes the temporary URL. React renders note text and server details through normal text nodes. Browser navigation controls what is rendered. The API independently enforces role and ownership.

## Module walkthrough

| Module | Responsibility |
| --- | --- |
| `auth` backend and `AuthProvider.tsx` | Authenticated profile, role, per-session Axios client and cache cleanup. |
| `common/DiscoveryPage.java` | Validates allowed filters and page sizes, and bounds database paging. |
| `imports` backend and `ImportsPage.tsx` | Source-filtered batch history, multipart requests and replay or validation feedback. |
| `reconciliation` backend and `ReconciliationPages.tsx` | Completed-run list, UTC form, summary, paginated results and evidence. |
| `investigation` backend and `InvestigationsPages.tsx` | Scoped case and assignee pages, immutable finding, versioned case commands, notes and audit. |
| `api/workflow.ts` | Typed endpoint calls and query key families. |
| `components/Workflow.tsx` and `Evidence.tsx` | Query states, accessible tables and pages, lossless currency formatting, candidate groups. |
| `WorkspacePages.tsx`, `ReportsPage.tsx`, `UsersPage.tsx` | Recent activity, download actions and supported operator administration. |
| PostgreSQL integration tests and `workflow.test.tsx` | API boundaries and component behavior, supplemented by the real browser workflow. |

## Verification evidence

The backend passed 140 tests and the frontend passed 33 mocked component and API tests. Chrome exercised the real ADMIN and operator workflow, including CSV and run replays, a parsed four-row report, and discovery after a new sign-in. Two operator sessions read version 5. The first commit produced version 6. The stale request returned 409 and preserved the draft. The deliberate retry produced version 7, and database snapshots confirmed that the imported financial rows and reconciliation results retained their original values.

## Interview questions

1. **What state belongs in TanStack Query?** Responses that can be fetched again, including batches, runs, cases, notes and audit pages.
2. **What belongs in local component state?** Unsaved form inputs, pagination controls, the selected file and the case version under review.
3. **Why include filters and page numbers in query keys?** Each combination represents a different server result set and cache entry.
4. **Why use database pagination?** It bounds the rows read and returned, and filters against the full dataset.
5. **Why use a UUID tie-breaker?** Several rows can share a timestamp. The UUID supplies a unique ordering key.
6. **What does multipart upload preserve?** The actual file bytes used for the immutable import fingerprint.
7. **Why keep endpoint input validation in Spring?** Browser rules provide feedback and can be bypassed. The server owns business and storage correctness.
8. **Why use a deadline per endpoint?** File processing and synchronous reconciliation can take longer than ordinary reads.
9. **Why keep money as strings?** A JavaScript Number can lose significant digits in a PostgreSQL scale-two amount.
10. **How does currency grouping stay exact?** Group the integer with `BigInt`, then append the original two decimal digits and sign.
11. **What makes the reporting window unambiguous?** The form labels UTC and sends absolute timestamps with an inclusive start and exclusive end.
12. **Which layer detects a stale case edit?** PostgreSQL enforces the version predicate. The API maps the conflict to HTTP 409.
13. **Why require a deliberate retry?** A newer version can contain a different assignment, note or state transition that needs review.
14. **Why keep passwords out of the mutation cache?** Form state and the immediate HTTP request are enough to submit them.
15. **Why release object URLs?** They hold browser resources while the downloaded Blob remains referenced.
16. **What does a browser test add?** It exercises CORS, role guards, JWTs, real persistence, download behavior and two concurrent operator sessions together.
17. **What does an audit page establish?** It shows committed application changes in version order and attributes them to the authenticated actors.
