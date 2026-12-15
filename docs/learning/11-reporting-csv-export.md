# Feature 11 — Reconciliation reporting and secure CSV export

## Request to download

1. `ApiSecurity` validates the bearer JWT and reloads the active account and current role. It allows only an OPERATOR through to `GET /api/v1/reports/reconciliations/{id}.csv`.
2. `ReportingController.download` validates the canonical run UUID and rejects query parameters. It takes the organization from the authenticated principal.
3. `ReconciliationService.reportRows` delegates to a read-only transaction. The transaction checks run ID, organization, and `completed_at`, then retrieves the nine report fields ordered by `ordinal`.
4. `ReconciliationCsv.write` passes each field to Apache Commons CSV. An output writer encodes the document as UTF-8 without a BOM. The RFC 4180 format uses CRLF to separate records and doubles quotes inside quoted cells. A newline inside a field stays inside that field when parsed as CSV.
5. After generation succeeds, the controller returns HTTP 200 with `Content-Type: text/csv;charset=UTF-8`, an attachment name made from the run UUID and `Cache-Control: no-store`. Spring Security supplies `X-Content-Type-Options: nosniff`. Failures use the existing Problem Details format.

## Output security and financial integrity

Input validation constrains uploaded references to ASCII and requires a letter or digit first. Output encoding protects text at the point where software interprets CSV cells. The serializer inspects leading code points and prefixes risk-bearing text with an apostrophe. That includes formula markers `=`, `+`, `-`, `@`, full-width equivalents, and leading controls or Unicode format characters. It scans through leading whitespace so a hidden marker still triggers the prefix. The apostrophe becomes part of the exported cell. Commons CSV then keeps embedded delimiters, quotes and newlines inside their original cell. CSV quoting alone leaves a separate formula interpretation step to the spreadsheet. A CSV parser verifies the emitted bytes. Spreadsheet applications can strip the prefix during import or when resaving CSV. [OWASP CSV injection testing guidance](https://wstg.owasp.org/latest/11-Injection/18-CSV_Injection/)

Money comes from PostgreSQL `NUMERIC(19,2)` as `BigDecimal`. `setScale(2, UNNECESSARY)` rejects an unexpected loss of precision, and `toPlainString()` keeps fixed decimal notation. Trusted numeric cells bypass text encoding, so `-100.00` stays numeric in the CSV. Spreadsheet display and arithmetic may use their own precision. Pay attention to import settings when exact digits matter.

The report uses immutable stored categories, rule codes and amounts. Expected and actual status come from stored evidence. Missing, duplicate and ambiguous references still produce one row each and leave the five unique-pair fields empty. The results JSON retains every candidate ID and source record number. Investigation notes and audit history stay in the investigation APIs.

## Query and buffering trade-offs

JSON results use count queries, pagination, and an optional category filter. The export uses two scoped selects to verify the completed run and load an ordered projection. The result query extracts only two scalar JSON fields. Even a reference with 10,000 candidates from each source contributes just one CSV row. With at most 10,000 records per source and one result per distinct reference, the projection is bounded at 20,000 rows. Canonical ASCII references use at most 64 bytes, and the remaining fields have bounded enum lengths and numeric widths. Allowing 256 bytes per row conservatively bounds the CSV body below 5 MiB for valid stored values. This bound applies to the file size. The query projection, DTOs and byte buffers also occupy heap. An empty projection produces the header.

Rows and serialized bytes are held in memory. Space grows with result count and concurrent downloads, and serialization can temporarily hold two byte buffers during the final copy. Buffering allows errors before success headers and releases the database transaction before the client receives the bytes. Database streaming would keep resources open or require explicit page iteration and failure handling after response commitment. PostgreSQL’s unique `(organization_id, run_id, ordinal)` key supports the stable result order.

## File walkthrough

| File | Role |
| --- | --- |
| `reporting/ReportingController.java` | Authenticated principal, request validation, file name and download response. |
| `reporting/ReconciliationCsv.java` | CSV format, spreadsheet text encoding and fixed-scale amounts. |
| `reconciliation/ReconciliationService.java` | Public read boundary from reporting into reconciliation. |
| `reconciliation/ReconciliationTransactions.java` | Read-only transaction and completed-run check. Materializes report DTOs before returning. |
| `reconciliation/ReconciliationResultRepository.java` | Ordered organization/run projection of stored report fields. |
| `reconciliation/ReconciliationViews.java` | Report row DTO with typed monetary fields. |
| `security/ApiSecurity.java` and `common/ApiProblems.java` | OPERATOR-only authorization and safe Problem Details for report requests. |
| `reporting/ReconciliationCsvTests.java` | Exact headers, output encoding, money and text safety tests. |
| `reporting/ReportingIntegrationTests.java` and `auth/AuthenticationIntegrationTests.java` | Real JWTs and PostgreSQL checks for results, access and unchanged financial and investigation state. |

## Verification evidence

The focused Maven run passed 20 serializer and four PostgreSQL integration tests. The full build passed 137 tests, including the previous 113. The PAY101–PAY104 downloads both returned HTTP 200 with identical bytes, and PAY102 retained its -100.00 INR amount difference. A larger run exported 301 rows against a 25-result default JSON page. The integration tests checked the complete CSV against persisted financial values and compared source, reconciliation and investigation snapshots across downloads.

## Interview questions

1. **How does a browser know the download format?** `Content-Type` identifies CSV and its UTF-8 charset. `Content-Disposition` asks the client to save the file and proposes a filename.
2. **Why generate the filename from a UUID?** A canonical UUID has a fixed safe character set. It cannot supply a path segment or inject response headers.
3. **What does quoting protect?** It keeps commas, quote characters and embedded newlines within the original CSV field.
4. **Why also encode potentially dangerous text?** A spreadsheet removes CSV quotes during parsing and may then interpret the field as a formula.
5. **Why prefix text with an apostrophe?** Spreadsheet applications can recognize the apostrophe as a text marker, and the exported bytes preserve the original value after the prefix.
6. **Why handle negative numbers differently?** A typed `BigDecimal` has numeric content generated by the server. The sign is part of the financial value.
7. **What does `toPlainString()` guarantee?** It emits decimal notation without an exponent. The explicit scale supplies exactly two fractional digits.
8. **How is ownership enforced?** Security reloads the account, and the run and result reads scope by its organization.
9. **Why use a projection?** It avoids loading evidence arrays and managed entities for fields the CSV does not consume.
10. **Why is the API’s default page size irrelevant to downloads?** The download query independently retrieves the full bounded, ordered result set.
11. **What does buffering buy?** The application can complete the read and serialization before sending success and release database resources before the client consumes the bytes.
12. **How do repeat downloads stay equivalent?** Immutable rows, stored ordinal order, fixed headers and deterministic field serialization produce identical bytes when the run is unchanged.
