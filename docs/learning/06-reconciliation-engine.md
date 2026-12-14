# Deterministic reconciliation engine study notes

The engine consumes normalized rows from one internal batch and one provider batch. The caller supplies each UUID and source record number. It returns a reproducible comparison in memory. Batch ownership checks, run identity, storage and HTTP belong to the next feature.

## File-by-file walkthrough

| File | Role |
| --- | --- |
| [ReconciliationInput.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationInput.java) | Takes an immutable snapshot of both source lists and wraps each existing payment or settlement model with its source UUID and record number. |
| [ReportingWindow.java](../../backend/src/main/java/com/settleguard/reconciliation/ReportingWindow.java) | Validates UTC boundaries and tests eligibility using an inclusive start and exclusive end. |
| [RuleVersion.java](../../backend/src/main/java/com/settleguard/reconciliation/RuleVersion.java) | Gives the implemented rules their stable `v1` identifier. |
| [ReconciliationCategory.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationCategory.java) | Defines summary categories, including the reserved INVALID_RECORD count. |
| [ReconciliationRule.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationRule.java) | Maps each exact rule code to a category and a human-readable explanation. |
| [ReconciliationEngine.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationEngine.java) | Groups eligible candidates, applies precedence, compares unique pairs, and aggregates ordered results. |
| [ReconciliationResult.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationResult.java) | Holds a reference, ordinal, rule and evidence. Evidence includes ordered candidate UUIDs and record numbers, mismatch codes and optional pair values. |
| [ReconciliationOutput.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationOutput.java) | Returns results and an immutable summary with separate source-row and reference counts. |
| [ReconciliationEngineTests.java](../../backend/src/test/java/com/settleguard/reconciliation/ReconciliationEngineTests.java) | Tests the domain without a Spring context. It reuses the two synthetic CSV fixtures and assigns deterministic source UUIDs in the test adapter. |

## Follow one reconciliation

1. `reconcile` applies `ReportingWindow.contains` to internal `occurredAt` and provider `settledAt`. Out-of-window rows cannot change a result. An eligible row that violates the normalized data invariants fails the call.
2. Eligible records go into a `HashMap<String, Candidates>`. Each value has separate lists for internal and provider candidates. Both inputs populate the same map, so its key set already represents the union of references. An alternative using two maps could combine their keys with a `HashSet`. A set of source rows would lose the multiplicity the rules need.
3. The engine sorts canonical ASCII references and assigns ordinals. `classify` handles both-side duplicates first, then one-side duplicates, then missing counterparts. It calls `compare` only on a unique pair.
4. `compare` produces exact scale-2 amounts, subtracts internal gross from provider gross, and uses the internal status to derive the expected provider status. Amount mismatch takes precedence over status mismatch. If both differ, the evidence records both in that order.
5. `orderedEvidence` keeps candidate UUIDs and record numbers. It sorts only groups that arrived out of order, using record number and then UUID. Results for duplicates and missing rows have no pair comparison. The summary tallies every result once and initializes all categories to zero.

Let N be the total number of input rows scanned, E the eligible rows, K the distinct eligible references, and d the size of an out-of-order candidate list for one reference and source. Average scanning, grouping, and classification take O(N + E) time. Sorting references takes O(K log K) and sorting candidate lists adds O(Σ d log d) for lists that need it. With input already in source row order, candidate evidence is built and checked in O(E) time without a sort. Engine space including its output is O(E + K). Creating the immutable input itself can additionally copy O(N) row references. These are algorithm bounds rather than measured performance.

## PAY101–PAY104 dry run

Window is `[2026-12-14T00:00:00Z, 2026-12-15T00:00:00Z)`. All fixture rows are eligible. Source record numbers include the CSV header as record 1.

| Reference | Candidate records | Decision and evidence |
| --- | --- | --- |
| PAY101 | Internal 2, provider 2 | MATCHED with EXACT_AGREEMENT. Expected and actual are 1000.00 INR, the delta is 0.00, and CAPTURED maps to SETTLED. |
| PAY102 | Internal 3, provider 3 | AMOUNT_MISMATCH with GROSS_AMOUNT_DIFFERS. Expected 2500.00, actual 2400.00, delta -100.00, mismatch GROSS_AMOUNT. |
| PAY103 | Internal 4 | MISSING_EXTERNAL with NO_PROVIDER_IN_WINDOW. No eligible provider candidate and no pair comparison. |
| PAY104 | Internal 5, provider 4 and 5 | DUPLICATE_REFERENCE with DUPLICATE_EXTERNAL_REFERENCE. Both provider UUIDs and record numbers are retained. No pair comparison. |

The summary is four internal rows, four provider rows, and four references. Each displayed category contributes one result. The other four categories have zero counts.

## Interview questions and short answers

1. **Why use a HashMap?** Expected constant-time lookups let records accumulate under their canonical references during one scan.
2. **Why store lists as map values?** A single value would overwrite one candidate and hide ambiguity. Lists preserve the input evidence.
3. **Would a HashSet help?** It could compute the union of keys from two maps. A single map populated by both sides already provides that union.
4. **Why sort the results?** HashMap traversal order is unspecified. Sorting ASCII references fixes the result order and ordinals.
5. **Why compare money using BigDecimal?** Decimal amounts and subtraction remain exact. Numeric equality via compareTo ignores differences such as 2500 and 2500.00.
6. **Why normalize the delta to two decimals?** The INR display and eventual NUMERIC(19,2) persistence use a consistent scale. A negative value means provider gross is lower.
7. **Why use a half-open window?** A row at a shared boundary belongs to the next adjacent window and is counted once.
8. **What makes the output immutable?** Java records give final fields, and the model copies collections so mutable lists and maps cannot alter returned evidence.
9. **Why use enums for rules and categories?** They express a closed set of approved identifiers. Several exact rules can share a single category for reporting.
10. **Why is a missing row different from a financial loss?** It describes the selected batches and interval. The other record might arrive later or exist outside the window.
11. **What does the evidence preserve for duplicates?** Every candidate UUID and source record number, with no misleading pair amounts or status comparison.
12. **Why separate the engine from persistence?** Pure comparison logic can be tested with normalized records. The application can later load batches and persist an immutable snapshot without changing the matching rules.
