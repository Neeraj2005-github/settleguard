# Feature 15 benchmark report

**Date** December 16, 2026, Asia/Calcutta. **Baseline commit** `8eb7df9`. The benchmark ran on Windows with a 12th Gen Intel Core i5-1235U, 10 cores, 12 logical processors and 15.7 GiB RAM. Software was Java 21.0.6, Spring Boot 4.2.0, PostgreSQL 17.4, Node 24.8.0 and Vite 8.4.3.

## Method

`tests/system/Run-Release.ps1 -Benchmark` provisions a fresh loopback SCRAM PostgreSQL cluster, starts the packaged JAR, bootstraps one synthetic administrator, and sends HTTP requests with a synthetic operator. It runs three fresh operations per size. Each repetition uses distinct CSV bytes and batch IDs. Both source files have 1,000, 5,000 or 10,000 rows. The last shape has 10,000 rows in each source and 20,000 distinct references. The ordinary shapes mix matches, missing records, mismatches and a duplicate provider reference. Each source file stays within 5 MiB and 10,000 data rows.

The reported API times are HTTP client elapsed milliseconds measured with Node's monotonic clock. Import timings include transfer, parsing, validation and persistence. Report timings include response transfer and consume the body. A first operation warms the JVM, pool and PostgreSQL caches, but it remains in the range and median. These are local observations, not production throughput or p95 estimates. Java heap peaks were not isolated reliably in this run. The maximum report body was 1,186,785 bytes.

`tests/system/ParserTiming.java` separately timed the existing CSV parser on three warm synthetic inputs per size. It used a fresh byte stream on each call and excluded application startup, transfer and database writes. The median and observed range were 49.96 ms (37.98–52.05) for 1,000 rows, 109.40 ms (87.71–125.61) for 5,000 rows, and 156.97 ms (132.17–225.18) for 10,000 rows. The parser implementation was unchanged, so these are standalone observations rather than a before-and-after result.

## Results

The following tables show the median with the observed three-run range in parentheses. Baseline and optimized runs used separate fresh clusters on the same machine. The generated values and case mix were deterministic.

| Scenario | Baseline internal import | Optimized internal import | Baseline reconciliation | Optimized reconciliation |
| --- | ---: | ---: | ---: | ---: |
| 1,000 rows | 540 (436–1,340) | 288 (250–787) | 697 (639–1,055) | 412 (410–544) |
| 5,000 rows | 1,801 (1,496–2,450) | 860 (773–1,015) | 2,648 (2,265–2,836) | 1,965 (1,731–2,024) |
| 10,000 rows | 2,883 (2,826–3,028) | 1,620 (1,501–1,631) | 4,720 (4,367–4,771) | 3,365 (3,365–3,519) |
| 20,000 references | 2,762 (2,652–3,555) | 1,609 (1,607–1,651) | 8,730 (8,535–10,548) | 5,907 (5,406–6,125) |

| Scenario | Baseline provider import | Optimized provider import | Baseline report | Optimized report |
| --- | ---: | ---: | ---: | ---: |
| 1,000 rows | 459 (447–703) | 331 (256–404) | 108 (43–261) | 100 (49–279) |
| 5,000 rows | 1,500 (1,337–1,908) | 836 (732–1,007) | 166 (163–182) | 197 (142–238) |
| 10,000 rows | 3,050 (2,820–3,083) | 1,657 (1,604–1,672) | 280 (274–308) | 246 (199–246) |
| 20,000 references | 2,925 (2,874–3,259) | 1,634 (1,605–1,675) | 463 (461–506) | 444 (409–475) |

| Scenario | Baseline upload replay | Optimized upload replay | Baseline run replay | Optimized run replay | Baseline page | Optimized page |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 1,000 rows | 42 (41–53) | 49 (42–72) | 20 (13–31) | 19 (14–23) | 22 (16–95) | 24 (18–126) |
| 5,000 rows | 81 (70–95) | 74 (65–133) | 15 (15–16) | 21 (17–31) | 19 (15–22) | 23 (22–32) |
| 10,000 rows | 165 (130–167) | 113 (95–136) | 18 (17–19) | 20 (16–28) | 16 (15–17) | 18 (18–36) |
| 20,000 references | 150 (122–179) | 160 (149–165) | 22 (18–25) | 28 (15–31) | 17 (17–22) | 18 (14–26) |

At 10,000 rows, internal import improved by 1,263 ms (43.8%), provider import by 1,393 ms (45.7%), and reconciliation by 1,355 ms (28.7%). At 20,000 references, reconciliation improved by 2,823 ms (32.3%). A 5,000 row report regressed by 31 ms (18.7%). Small replay and page medians shifted by a few milliseconds in both directions. Their ranges overlap, so those differences do not establish a reliable trend.

## PostgreSQL plans and decisions

The runner executes `ANALYZE` followed by `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)` for fingerprint, import discovery, source retrieval, run identity, result page, category page, investigation discovery, audit, and report retrieval. JSON plans are retained in the ignored `.cache` directory. The first full measurement used diagnostic page and report queries without the organization predicate. A subsequent fresh 20,000 reference run corrected that predicate and supplied the representative scoped plans in `.cache/performance-plans.json`. These plan timings are diagnostic and are not the HTTP benchmark timings.

| Scoped query | Observed plan on the 20,000 reference run | Execution time |
| --- | --- | ---: |
| Import fingerprint | Sequential scan of 1 metadata table | 0.19 ms |
| Import discovery | Small table scan and sort | 0.13 ms |
| Source retrieval | Sequential scan of one source table | 4.30 ms |
| Run identity | Small table scan | 0.10 ms |
| Results page | `uq_reconciliation_result_ordinal` index scan | 0.23 ms |
| Category page | `ix_reconciliation_results_category_ordinal` index scan | 0.32 ms |
| Investigation discovery | Small table scan and sort | 0.15 ms |
| Audit history | Small table scan and sort | 0.10 ms |
| Full report | `uq_reconciliation_result_ordinal` index scan | 20.37 ms |

The existing result indexes cover the costly ordered reads. Small metadata tables are appropriately scanned. No new index was justified by these plans. Since the schema and indexes did not change, there is no index plan improvement to attribute to batching.

## Changes and limits

Hibernate batches up to 50 result inserts per flush and clears its first level cache after each batch. A separate 1,000 row synthetic trace produced 1,100 results and logged **22 executions of 50 result inserts** under `org.hibernate.orm.jdbc.batch`. The same trace showed 40 source row insert batches. The trace is in ignored `.cache/performance-batches.log` and is disabled in normal operation. The run claim, all findings and the completion marker remain in one transaction. Frontend routes load their page modules on demand. Report projection and CSV output stay buffered within the 20,000 reference bound. The frontend base chunk decreases, while the total generated JavaScript grows slightly because route chunks carry module boundaries.

| Frontend output | Baseline | Route split | Difference |
| --- | ---: | ---: | ---: |
| Initial JavaScript chunk | 540,288 bytes | 493,719 bytes | −46,569 bytes (−8.6%) |
| All generated JavaScript | 540,288 bytes | 546,427 bytes | +6,139 bytes (+1.1%) |

The build's 500 kB chunk advisory is resolved. The initial chunk still contains React and shared application infrastructure. The route chunks load when visited. No bundle threshold was raised.

The optimized build passed a clean isolated Maven verification with 140 tests, including 96 unit and 44 PostgreSQL integration tests. Frontend type checking, linting, 34 tests and the production build passed. The packaged Chrome system workflow passed on the optimized backend and route split frontend. It covered persisted findings, report download, concurrent case versions, audit, and restart. `git diff --check` is the final workspace gate.

## Reproduce

Build the packaged backend, then run `powershell.exe -NoProfile -File tests/system/Run-Release.ps1 -DatabasePort 55461 -Benchmark` from the repository root. Set `SETTLEGUARD_BENCHMARK_OUTPUT` to an ignored `.cache` JSON path for each run. Use another available port for the next fresh cluster. `-VerifyBackend` on the same script creates a dedicated test database and runs `mvn clean verify`. The parser timing source is `tests/system/ParserTiming.java`, using `backend/target/classes` and the installed Commons CSV, IO and Codec JARs on the classpath. Run the existing browser path by omitting both switches.
