# API contract

All paths use the `/api/v1` prefix. JSON uses camelCase, UUID strings, UTC ISO timestamps, and two-decimal strings for money. Send `application/json` for JSON requests. Reject unknown request properties. The packaged app uses JWT bearer authentication and scoped roles. [Security model](security-model.md)

## Common responses and validation

- 400 for malformed JSON/UUIDs, missing request fields, invalid enum/query values, invalid window bounds, or a missing/multiple multipart file part. 415 for unsupported request content type. See the data contract for CSV-specific 413 and 422 responses.
- 401 for failed authentication, 403 for a wrong role, and 404 for unknown or out-of-scope resources. 409 represents a domain conflict. 500 represents an unexpected failure and contains no internal details.
- Errors use `application/problem+json` with `type`, `title`, `status`, `detail`, `instance`, machine-readable `code`, and `traceId`. Field errors optionally include ordered `errors` with `field`, `code`, and for CSV errors `row`. Never include rejected values. Example:

~~~json
{"type":"urn:settleguard:problem:stale-version","title":"Conflict","status":409,"detail":"Reload the case before retrying.","instance":"/api/v1/investigations/00000000-0000-4000-8000-000000000005","code":"STALE_VERSION","traceId":"9a2177"}
~~~

- Lists use zero-based `page` default 0 and `size` default 25, range 1–100. Return `items`, `page`, `size`, `totalElements`, `totalPages`. Past-end pages return empty items. No client-defined sort in v1. Examples below use `<user>`, `<batch>` and similar quoted placeholders for UUIDs, and named payloads reused across endpoints.

## Identity and user management

| Method and path | Role | Request and validation | Success example | Specific errors |
| --- | --- | --- | --- | --- |
| POST /auth/login | Public | `{"username":"operator1","password":"<password>"}`; username/password format per security model | 200 `{"accessToken":"<jwt>","tokenType":"Bearer","expiresIn":900}`; Cache-Control no-store | 401 INVALID_CREDENTIALS; 429 LOGIN_THROTTLED |
| POST /auth/password | ADMIN or OPERATOR | `{"currentPassword":"<password>","newPassword":"<newPassword>"}`; validate password lengths and require a different password | 204, empty body; invalidate existing tokens | 409 CURRENT_PASSWORD_INVALID or CREDENTIALS_CHANGED when a concurrent write wins |
| POST /users | ADMIN | `{"username":"operator1","password":"<password>"}`; role and organization server assigned | 201 User payload and Location /api/v1/users/{id} | 409 USERNAME_EXISTS |
| GET /auth/me | ADMIN or OPERATOR | Bearer token for the active account | 200 `{id,username,role,organizationId}` with `Cache-Control: no-store` | 401 UNAUTHENTICATED |
| GET /users | ADMIN | Page and size; username order; includes active and inactive accounts | 200 page of User payloads | 400 INVALID_PAGINATION |
| GET /users/{id} | ADMIN | Scoped UUID | 200 User payload | 404 USER_NOT_FOUND |
| PATCH /users/{id} | ADMIN | `{"active":false}`; only false is supported and target must be OPERATOR | 200 User payload with active false; already inactive returns same state | 404 USER_NOT_FOUND; 409 USER_NOT_OPERATOR |

User example: `{"id":"<user>","username":"operator1","role":"OPERATOR","active":true,"createdAt":"2026-12-14T00:00:00Z","updatedAt":"2026-12-14T00:00:00Z"}`. No hashes or password fields ever appear in a response.

## Imports and reconciliation

| Method and path | Role | Request and validation | Success example | Specific errors |
| --- | --- | --- | --- | --- |
| POST /imports/internal | OPERATOR | Multipart `file`; internal CSV schema and limits | 201 Batch or 200 existing Batch; Location /api/v1/imports/{id} in both cases | 413 FILE_TOO_LARGE; 422 INVALID_CSV |
| POST /imports/provider | OPERATOR | Multipart `file`; provider CSV schema and limits | 201 Batch or 200 existing Batch; same Location rule | 413 FILE_TOO_LARGE; 422 INVALID_CSV |
| GET /imports/{id} | OPERATOR | Scoped UUID | 200 Batch | 404 BATCH_NOT_FOUND |
| GET /imports | OPERATOR | Page and size, optional `sourceType` INTERNAL or PROVIDER | 200 page of batch metadata, `createdAt` then UUID descending | 400 INVALID_PAGINATION or INVALID_SOURCE_TYPE |
| POST /reconciliations | OPERATOR | `{"internalBatchId":"<internal>","providerBatchId":"<provider>","windowStart":"2026-12-14T00:00:00Z","windowEnd":"2026-12-15T00:00:00Z"}`; enforce source types and data contract bounds | 201 Run or 200 existing Run; Location /api/v1/reconciliations/{id} | 400 INVALID_WINDOW or WRONG_BATCH_TYPE; 404 BATCH_NOT_FOUND |
| GET /reconciliations/{id} | OPERATOR | Scoped run UUID | 200 Run | 404 RUN_NOT_FOUND |
| GET /reconciliations | OPERATOR | Page and size | 200 page of completed runs with IDs, batch IDs, window, rule version and completion time, ordered by `completedAt` then UUID descending | 400 INVALID_PAGINATION |
| GET /reconciliations/{id}/results | OPERATOR | Scoped run UUID, optional `category`, page and size; ordinal order | 200 page of Result payloads | 400 INVALID_CATEGORY or INVALID_PAGINATION; 404 RUN_NOT_FOUND |
| GET /reports/reconciliations/{id}.csv | OPERATOR | Scoped, completed run UUID; all result rows in ordinal order; no query parameters | 200 UTF-8 text/csv attachment `reconciliation-<run>.csv` | 400 INVALID_RUN_ID or INVALID_REQUEST; 404 RUN_NOT_FOUND |

Batch example: `{"id":"<internal>","sourceType":"INTERNAL","originalName":"internal-payments.csv","fileSha256":"<64 lowercase hex digits>","fileSize":220,"rowCount":4,"createdAt":"2026-12-14T00:00:00Z"}`. A replay returns the original metadata including filename. Concurrent exact retries never create a second batch.

Run example:

~~~json
{"id":"<run>","internalBatchId":"<internal>","providerBatchId":"<provider>","windowStart":"2026-12-14T00:00:00Z","windowEnd":"2026-12-15T00:00:00Z","ruleVersion":"v1","createdAt":"2026-12-14T01:00:00Z","completedAt":"2026-12-14T01:00:01Z","internalRows":4,"providerRows":4,"totalReferences":4,"counts":{"MATCHED":1,"MISSING_INTERNAL":0,"MISSING_EXTERNAL":1,"AMOUNT_MISMATCH":1,"STATUS_MISMATCH":0,"DUPLICATE_REFERENCE":1,"AMBIGUOUS":0,"INVALID_RECORD":0}}
~~~

Result example, returned within the page:

~~~json
{"id":"<result>","ordinal":2,"reference":"PAY102","category":"AMOUNT_MISMATCH","ruleCode":"GROSS_AMOUNT_DIFFERS","expectedAmount":"2500.00","actualAmount":"2400.00","amountDelta":"-100.00","expectedStatus":"SETTLED","actualStatus":"SETTLED","mismatches":["GROSS_AMOUNT"],"internalCandidates":[{"id":"<source>","rowNumber":3}],"providerCandidates":[{"id":"<source>","rowNumber":3}]}
~~~

For non-pairs use null for amounts and statuses. Candidate arrays include every eligible candidate on each side, possibly empty. The run supplies rule version and input batches. CSV output headers are `ordinal,reference,category,rule_code,expected_amount,actual_amount,amount_delta,expected_status,actual_status`. Nulls export as empty cells. The JSON results endpoint carries full candidate evidence. For example, the second CSV data record is `2,PAY102,AMOUNT_MISMATCH,GROSS_AMOUNT_DIFFERS,2500.00,2400.00,-100.00,SETTLED,SETTLED`.

The report uses UTF-8 without a BOM, comma delimiters, RFC 4180 quoting and CRLF record separators. A completed run with no eligible references returns the header only. Amounts use two decimal places in INR. The CSV has no timestamp fields. The response sets `Content-Type: text/csv;charset=UTF-8`, `Content-Disposition: attachment` with the canonical run UUID in the filename, and `Cache-Control: no-store`. Spreadsheet-risk text cells receive an apostrophe prefix before CSV quoting. The current source contract already limits references to a safe ASCII pattern. Numeric cells keep their exact representation.

Each JSON result includes the stored `explanation`. INR amounts use scale-two strings. JSON clients preserve these strings for the full `NUMERIC(19,2)` range.

## Investigations

| Method and path | Role | Request and validation | Success example | Specific errors |
| --- | --- | --- | --- | --- |
| POST /investigations | OPERATOR | `{"resultId":"<result>"}`; scoped nonmatched result | 201 Case with Location /api/v1/investigations/{id}; 200 Case when already opened | 404 RESULT_NOT_FOUND; 409 RESULT_NOT_INVESTIGABLE |
| GET /investigations | OPERATOR | Page and size, optional `status` | 200 page with case ID, canonical reference, status, assignee ID, version and latest update, ordered by `updatedAt` then UUID descending | 400 INVALID_PAGINATION or INVALID_CASE_STATUS |
| GET /investigations/assignees | OPERATOR | Page and size | 200 page of `{id,username}` for active OPERATOR accounts in username order | 400 INVALID_PAGINATION |
| GET /investigations/{id} | OPERATOR | Scoped case UUID, optional `includeEvidence=true` | 200 Case and optional `finding` containing `{runId,ruleVersion,result}` | 400 INVALID_REQUEST; 404 CASE_NOT_FOUND |
| PATCH /investigations/{id} | OPERATOR | `{"expectedVersion":0,"status":"IN_REVIEW","assigneeId":"<user>","reason":"Begin review"}`; partial update rules below | 200 Case with updated fields and incremented version | 404 CASE_NOT_FOUND or ASSIGNEE_NOT_FOUND; 409 STALE_VERSION, INVALID_TRANSITION or ASSIGNEE_INACTIVE |
| POST /investigations/{id}/notes | OPERATOR | `{"expectedVersion":1,"body":"Checked the provider fixture."}`; 1–2000 characters after trim | 201 with a `note` using the Note payload below and `"caseVersion":2` | 404 CASE_NOT_FOUND; 409 STALE_VERSION |
| GET /investigations/{id}/notes | OPERATOR | Scoped case UUID, page and size; createdAt then ID ascending | 200 page of Note payloads | 400 INVALID_PAGINATION; 404 CASE_NOT_FOUND |
| GET /investigations/{id}/audit | OPERATOR | Scoped case UUID, page and size; caseVersion ascending | 200 page of Audit payloads | 400 INVALID_PAGINATION; 404 CASE_NOT_FOUND |

Case example: `{"id":"<case>","resultId":"<result>","status":"OPEN","assigneeId":null,"resolutionReason":null,"version":0,"createdAt":"2026-12-14T01:01:00Z","updatedAt":"2026-12-14T01:01:00Z"}`.

Note example: `{"id":"<note>","authorId":"<user>","body":"Checked the provider fixture.","createdAt":"2026-12-14T01:03:00Z"}`.

Audit example: `{"id":"<event>","actorId":"<user>","action":"NOTE_ADDED","caseVersion":2,"beforeState":{"status":"IN_REVIEW"},"afterState":{"status":"IN_REVIEW","noteId":"<note>"},"createdAt":"2026-12-14T01:03:00Z"}`.

| Current status | Allowed new status | Rules |
| --- | --- | --- |
| OPEN | IN_REVIEW | Case creation always starts OPEN. |
| IN_REVIEW | RESOLVED | A reason of 1–500 characters after trim is required and becomes resolutionReason. |
| RESOLVED | REOPENED | A reason of 1–500 characters after trim is required. Clear current resolutionReason and keep it in audit history. |
| REOPENED | IN_REVIEW | Review resumes before another resolution. |

All other status changes, including an explicit same-status transition, return 409. PATCH requires at least one of status or assigneeId. Omit assigneeId to leave it unchanged, send null to unassign, or supply an active scoped OPERATOR ID. Return 409 ASSIGNEE_INACTIVE if found but inactive or not an OPERATOR. A reason is allowed only with status, must be nonblank and ≤500 characters when sent, and is audited. Assignment-only changes and notes are allowed in any status. Reject a patch with no effective changes as 400 NO_CHANGES. Require a nonnegative signed 64-bit whole expectedVersion for PATCH and note creation. Check stale version before transition or assignment state checks on existing cases. Both operations increment the case version by one and append one audit event in the same transaction. No case operation updates an imported row or reconciliation result.
