# Data and reconciliation contract

## CSV wire format

Each upload supplies one CSV. Exact headers, in order and case sensitive:

~~~text
reference,gross_amount,currency,payment_status,occurred_at
reference,gross_amount,currency,provider_status,settled_at
~~~

The first header is for internal transactions and the second for provider settlements. All five fields are required and nonempty. There are no optional columns in v1. Use strict UTF-8; accept one optional leading UTF-8 BOM. Use comma delimiters, double-quote escaping by doubled quotes, and LF or CRLF record endings. Accept a final record with or without a terminator. Reject blank records, multiline fields, extra or missing columns, malformed quotes and malformed UTF-8. Count logical CSV records starting at 1 for the header and 2 for the first data row.

| Field | Constraint |
| --- | --- |
| reference | Trim leading/trailing ASCII space and tab, require ASCII `[A-Za-z0-9][A-Za-z0-9_-]{0,63}`, then uppercase with `Locale.ROOT`. Matching is case insensitive for this alphabet. Keep both raw and canonical references. |
| gross_amount | Unsigned decimal text with 1–17 integer digits and optionally 1–2 fractional digits. Nonnegative, no grouping, sign, exponent, or rounding. Normalize to scale 2 and store as `NUMERIC(19,2)`. |
| currency | Exact uppercase `INR`. |
| payment_status | Exact `CAPTURED`, `FAILED`, or `PENDING`. |
| provider_status | Exact `SETTLED`, `REJECTED`, or `PENDING`. |
| occurred_at / settled_at | Offset datetime `YYYY-MM-DDTHH:mm:ss[.ffffff](Z or ±HH:mm)`, with 1–6 fractional digits when present. Validate calendar date and offset, reject leap seconds and years outside 0001–9999 including after UTC conversion. Normalize to UTC. |

No trimming beyond the reference rule. Compare the same gross charge basis in INR. Amount delta is **provider minus internal**, with fixed two decimals. The synthetic provider compatibility map is CAPTURED → SETTLED, FAILED → REJECTED, and PENDING → PENDING. Other combinations are status differences. No fees, net amounts, or status inference from timestamps.

## Import and provenance

- Require 1–10,000 data records and at most 5 MiB (5,242,880 bytes) of file content. Enforce byte limits while reading and cap error detail at the first 20 detectable errors in record order. Over byte limit returns 413. Invalid schema, encoding, rows, or row count returns 422. Never include raw field values in errors.
- Hash exact received file bytes with SHA-256 before removing any BOM or parsing. Persist the 32-byte digest and expose lowercase hex. Identity is organization + source type (`INTERNAL` or `PROVIDER`) + digest. The MVP has a single fixed provider context. Filename and uploader are outside identity. Reordering, line endings and other byte changes can produce distinct batches.
- Persist sanitized original filename, byte and row counts, commit metadata, normalized fields, decoded raw field values and source record number. The digest identifies original bytes, which are not retained by the service. Provenance identifies the original record even when several rows share the same reference.
- Reject the whole import on any invalid row or file. Insert batch and rows in one transaction. Failures leave no accepted batch or source rows. Preserve every valid duplicate reference, including repeated rows inside one upload. Distinct batches may contain the same references. Only the two selected batches participate in a run. Reusing an exact accepted upload returns its existing batch.
- `INVALID_RECORD` is reserved in response vocabulary and always has zero count in v1. Invalid records cannot enter a run. Unexpected stored invariant violations fail the run atomically and surface as a server error.

## Reconciliation v1

Require one accepted internal batch and one accepted provider batch for the authenticated organization. Apply the same UTC interval `[windowStart, windowEnd)` independently to internal `occurred_at` and provider `settled_at`. Require `windowStart < windowEnd`. Use the timestamp grammar above. A row outside the interval provides no candidate for this run. An empty selection completes with zero results.

Group eligible rows by canonical reference on each side. Use the union of keys and pick the first applicable rule below. Candidate counts include all eligible rows for that key.

| Priority | Condition | Category | Rule code |
| --- | --- | --- | --- |
| 1 | More than one candidate on both sides | AMBIGUOUS | MULTIPLE_CANDIDATES_BOTH |
| 2 | More than one internal candidate | DUPLICATE_REFERENCE | DUPLICATE_INTERNAL_REFERENCE |
| 3 | More than one provider candidate | DUPLICATE_REFERENCE | DUPLICATE_EXTERNAL_REFERENCE |
| 4 | No internal candidate | MISSING_INTERNAL | NO_INTERNAL_IN_WINDOW |
| 5 | No provider candidate | MISSING_EXTERNAL | NO_PROVIDER_IN_WINDOW |
| 6 | Unique pair, amounts differ | AMOUNT_MISMATCH | GROSS_AMOUNT_DIFFERS |
| 7 | Unique pair, statuses incompatible | STATUS_MISMATCH | STATUS_INCOMPATIBLE |
| 8 | Unique pair agrees | MATCHED | EXACT_AGREEMENT |

Currency mismatches are excluded by INR validation. When both amount and status differ, record one AMOUNT_MISMATCH with both `GROSS_AMOUNT` and `STATUS` in `mismatches` (in that order). For a single difference, include only its corresponding mismatch code. For unique pairs include internal expected amount, provider actual amount, expected provider status derived from the compatibility map, actual provider status, and amount delta, even when matched. For other results all pair comparison fields are null and mismatches is empty. Include every candidate on both sides ordered by source row number, with source UUID and record number. Duplicate precedence applies even when the other side has zero candidates.

Each result represents one reference. Counts sum to `totalReferences`; include zero counts for every category. `internalRows` and `providerRows` count eligible rows separately. Sort canonical references by ASCII order and assign 1-based ordinals for stable pagination/export. Average grouping and classification cost is O(n+m) time and memory for n and m eligible rows. Sorting k distinct references adds O(k log k) time. Read each batch in source row order to keep candidate lists stable without additional in-memory sorting. Exact matching has no fuzzy, split-payment, cross-currency, late-arrival or net-settlement logic.

Run identity is organization + internal batch + provider batch + normalized start + normalized end + server-selected rule version (`v1`). Identical requests return the committed run. A changed input or rule version creates a new immutable run. A failed transaction can be retried with the same identity.

## PAY101–PAY104 expected result

All rows use INR and timestamp `2026-12-14T00:00:00Z`. Run on `[2026-12-14T00:00:00Z, 2026-12-15T00:00:00Z)`. Internal status is CAPTURED and provider status SETTLED throughout.

| Ordinal | Reference | Internal record: gross | Provider record: gross | Category | Rule code | Delta |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | PAY101 | 2: 1000.00 | 2: 1000.00 | MATCHED | EXACT_AGREEMENT | 0.00 |
| 2 | PAY102 | 3: 2500.00 | 3: 2400.00 | AMOUNT_MISMATCH | GROSS_AMOUNT_DIFFERS | -100.00 |
| 3 | PAY103 | 4: 800.00 | — | MISSING_EXTERNAL | NO_PROVIDER_IN_WINDOW | null |
| 4 | PAY104 | 5: 1200.00 | 4 and 5: 1200.00 each | DUPLICATE_REFERENCE | DUPLICATE_EXTERNAL_REFERENCE | null |

Totals: 4 internal rows, 4 provider rows, 4 references. MATCHED, AMOUNT_MISMATCH, MISSING_EXTERNAL, and DUPLICATE_REFERENCE each have count 1. MISSING_INTERNAL, STATUS_MISMATCH, AMBIGUOUS, and INVALID_RECORD each have count 0. PAY102 has mismatches `["GROSS_AMOUNT"]`; all others have an empty list. The re-upload and identical run requests return the original IDs with unchanged source and result counts.
