# CSV import validation study notes

## Follow one import through the code

1. Call `CsvImportParser.parseInternal` or `parseProvider` with an `InputStream` and an optional display filename. The caller closes the stream. `readNBytes` reads at most 5 MiB plus one byte to distinguish a full-size valid input from an oversized stream without trusting a reported length.
2. `sha256` hashes the original bytes and renders the 32-byte digest as 64 lowercase hex characters. `decode` uses a UTF-8 decoder that reports invalid input. The parser removes one leading BOM from the decoded view after hashing.
3. `parse` checks record width, quote syntax and the exact source header. `strictColumnCount` checks the v1 grammar before Commons CSV decodes each record. This rejects bare quotes, text or spaces after a closing quote, bare CR endings, and multiline fields. Quoted values and doubled quotes are decoded by Commons CSV.
4. `validateRow` checks fields in header order, trims only ASCII space and tab around references, uppercases valid references with `Locale.ROOT`, and makes exact scale-2 `BigDecimal` amounts. `readTimestamp` checks the lexical form and uses `OffsetDateTime` for date and offset validity before storing an `Instant`. Source-specific status enums reject unknown and cross-source values.
5. `ValidatedImport` returns typed rows and metadata only when the whole file passes. A validation exception contains at most 20 safe details. Schema-level failures and malformed record boundaries stop parsing because subsequent rows cannot be attributed reliably. Stream I/O failures remain `IOException`, which lets a caller distinguish bad data from a read failure.

## File-by-file walkthrough

| File | Role |
| --- | --- |
| [pom.xml](../../backend/pom.xml) | Adds Apache Commons CSV for comma delimiters, quoted fields, and doubled quote decoding. |
| [CsvImportParser.java](../../backend/src/main/java/com/settleguard/imports/CsvImportParser.java) | Implements byte limits, strict parsing, validation, hashing, and typed row creation. |
| [SourceType.java](../../backend/src/main/java/com/settleguard/imports/SourceType.java) | Lists the two import kinds and their ordered headers. |
| [SourceRow.java](../../backend/src/main/java/com/settleguard/imports/SourceRow.java) | Retains decoded field text and the logical record number. The header is record 1, so data starts at record 2. A multiline field is rejected at the record where it starts. |
| [ValidatedImport.java](../../backend/src/main/java/com/settleguard/imports/ValidatedImport.java) | Holds metadata plus the ordered typed row and provenance pairs. The row list and raw field maps are defensive immutable copies. |
| [ImportValidationException.java](../../backend/src/main/java/com/settleguard/imports/ImportValidationException.java) | Supplies file error codes and safe ordered details with optional row and field. Later HTTP code can map oversized input to 413 and invalid CSV to 422. |
| [InternalPayment.java](../../backend/src/main/java/com/settleguard/transactions/InternalPayment.java) | Models a validated internal payment and its approved status vocabulary. |
| [ProviderSettlement.java](../../backend/src/main/java/com/settleguard/statements/ProviderSettlement.java) | Models a validated provider settlement and its separate status vocabulary. |
| [CsvImportParserTests.java](../../backend/src/test/java/com/settleguard/imports/CsvImportParserTests.java) | Exercises parsing, provenance, rejection, fingerprints, and exact limits without a Spring context. |
| [Internal CSV](../../backend/src/test/resources/imports/internal-payments.csv) and [provider CSV](../../backend/src/test/resources/imports/provider-settlements.csv) | Provide the synthetic PAY101–PAY104 scenario, including both provider PAY104 records. |

Let B be the number of bytes read and R the number of scanned records. Time is O(B + R) for reading, hashing, decoding, checking, and parsing with five columns per record. Peak space is O(B + R) for bounded original bytes, decoded text, and the retained values and provenance. Error detail space is capped at 20. The implementation deliberately keeps one bounded file in memory. Generated tests exercise the exact byte limit, one byte beyond it, 10,000 data records and the next record.

## Interview questions and answers

1. **Why read one extra byte?** An input exactly at the allowed limit is valid. The extra byte proves the stream exceeds the limit without reading the rest.
2. **Why use a CSV library and a syntax check?** The library decodes quoted and escaped content. The syntax check enforces SettleGuard's restricted grammar before the library allocates parsed fields.
3. **What makes these records immutable?** Records provide final component references. Defensive copies are still necessary for mutable collections such as lists and maps.
4. **Why separate the two status enums?** Each enum reflects the approved vocabulary of that source. This lets the compiler distinguish statuses without applying reconciliation rules during import.
5. **Why use `BigDecimal`?** Decimal amounts are represented exactly. The lexical check rejects overprecision before scale is set.
6. **Why normalize timestamps to `Instant`?** Two offset strings can represent the same moment. An instant gives a common value for future window comparisons while the raw field keeps the source representation.
7. **Why hash before decoding?** Idempotency later identifies exact bytes. A BOM, different newline convention, or different reference spelling can change the fingerprint even when normalized rows are equal.
8. **Why keep duplicate references and reject invalid files atomically?** Duplicate rows are valid evidence for later reconciliation. Invalid records would make a partial result misleading, so the parser withholds the entire response on validation failure.
