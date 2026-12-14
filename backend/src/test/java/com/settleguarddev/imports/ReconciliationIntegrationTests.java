package com.settleguarddev.imports;

import com.settleguard.reconciliation.ReconciliationFailure;
import com.settleguard.reconciliation.ReconciliationService;
import com.settleguard.reconciliation.ReportingWindow;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static com.settleguarddev.imports.Gate1ImportConfiguration.DEMO_ORG;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class ReconciliationIntegrationTests {
    private static final String PATH = "/api/v1/reconciliations";
    private static final String START = "2026-12-14T00:00:00Z";
    private static final String END = "2026-12-15T00:00:00Z";
    private static final String INTERNAL_HEADER = "reference,gross_amount,currency,payment_status,occurred_at\n";
    private static final String PROVIDER_HEADER = "reference,gross_amount,currency,provider_status,settled_at\n";
    private static final long LOCK_KEY = 54433147;
    private ConfigurableApplicationContext context;
    private JdbcTemplate jdbc;
    private HttpClient http;
    private JsonMapper json;
    private String token;
    private int port;

    @BeforeAll
    void start() {
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        token = HexFormat.of().formatHex(random);
        context = Gate1ImportLauncher.start(0, Gate1ImportLauncher.port("SETTLEGUARD_TEST_DB_PORT", 5432),
                Gate1ImportLauncher.required("SETTLEGUARD_TEST_DB_USER"),
                Gate1ImportLauncher.required("SETTLEGUARD_TEST_DB_PASSWORD"), token);
        jdbc = context.getBean(JdbcTemplate.class);
        json = context.getBean(JsonMapper.class);
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    }

    @AfterAll
    void stop() {
        if (http != null) {
            http.close();
            http = null;
        }
        if (context != null) {
            context.close();
            context = null;
        }
    }

    @Test
    void signatureDemoPersistsFourResultsWithStableEvidenceAndPages() throws Exception {
        var inputs = new Batches(upload("internal", fixture("internal-payments.csv")),
                upload("provider", fixture("provider-settlements.csv")));
        long previous = runCount(inputs);
        var response = create(inputs);
        assertEquals(previous == 0 ? 201 : 200, response.statusCode(), response.body());
        JsonNode run = json.readTree(response.body());
        UUID id = id(run);
        assertEquals(PATH + "/" + id, response.headers().firstValue("Location").orElseThrow());
        assertEquals(inputs.internal().toString(), run.path("internalBatchId").asString());
        assertEquals(inputs.provider().toString(), run.path("providerBatchId").asString());
        assertEquals(START, run.path("windowStart").asString());
        assertEquals(END, run.path("windowEnd").asString());
        assertEquals("v1", run.path("ruleVersion").asString());
        assertFalse(run.path("completedAt").asString().isBlank());
        assertEquals(4, run.path("internalRows").asInt());
        assertEquals(4, run.path("providerRows").asInt());
        assertEquals(4, run.path("totalReferences").asInt());
        assertEquals(json.readTree("""
                {"MATCHED":1,"AMOUNT_MISMATCH":1,"MISSING_EXTERNAL":1,"DUPLICATE_REFERENCE":1,
                 "MISSING_INTERNAL":0,"STATUS_MISMATCH":0,"AMBIGUOUS":0,"INVALID_RECORD":0}
                """), run.path("counts"));
        assertEquals(run, okGet(PATH + "/" + id));

        String results = PATH + "/" + id + "/results";
        var first = okGet(results + "?page=0&size=2");
        var last = okGet(results + "?page=1&size=2");
        assertPage(first, 0, 2, 4, 2, 2);
        assertPage(last, 1, 2, 4, 2, 2);
        assertPage(okGet(results + "?page=2147483647&size=1"), Integer.MAX_VALUE, 1, 4, 4, 0);
        var all = okGet(results);
        assertPage(all, 0, 25, 4, 1, 4);
        for (int i = 0; i < 4; i++) {
            assertEquals(i + 1, all.path("items").get(i).path("ordinal").asInt());
            assertEquals(all.path("items").get(i), (i < 2 ? first : last).path("items").get(i % 2));
        }
        var match = first.path("items").get(0);
        var mismatch = first.path("items").get(1);
        var missing = last.path("items").get(0);
        var duplicate = last.path("items").get(1);
        assertFinding(match, "PAY101", "MATCHED", "EXACT_AGREEMENT", "0.00");
        assertFinding(mismatch, "PAY102", "AMOUNT_MISMATCH", "GROSS_AMOUNT_DIFFERS", "-100.00");
        assertEquals("2500.00", mismatch.path("expectedAmount").asString());
        assertEquals("2400.00", mismatch.path("actualAmount").asString());
        assertEquals("GROSS_AMOUNT", mismatch.path("mismatches").get(0).asString());
        assertFinding(missing, "PAY103", "MISSING_EXTERNAL", "NO_PROVIDER_IN_WINDOW", null);
        assertEquals(0, missing.path("providerCandidates").size());
        assertFinding(duplicate, "PAY104", "DUPLICATE_REFERENCE", "DUPLICATE_EXTERNAL_REFERENCE", null);
        assertTrue(duplicate.path("expectedStatus").isNull());
        var candidateIds = jdbc.queryForList("""
                SELECT id FROM provider_statement_rows WHERE batch_id=? AND reference='PAY104' ORDER BY source_row_number
                """, UUID.class, inputs.provider());
        assertEquals(2, candidateIds.size());
        for (int i = 0; i < candidateIds.size(); i++) {
            var candidate = duplicate.path("providerCandidates").get(i);
            assertEquals(candidateIds.get(i).toString(), candidate.path("id").asString());
            assertEquals(i + 4, candidate.path("rowNumber").asInt());
        }

        var filtered = okGet(results + "?category=AMOUNT_MISMATCH&size=1");
        assertPage(filtered, 0, 1, 1, 1, 1);
        assertEquals(mismatch, filtered.path("items").get(0));
        assertPage(okGet(results + "?category=INVALID_RECORD"), 0, 25, 0, 0, 0);

        var replay = post(PATH, requestBody(inputs, "2026-12-14T05:30:00+05:30", END));
        assertEquals(200, replay.statusCode(), replay.body());
        assertEquals(run, json.readTree(replay.body()));
        assertEquals(1, runCount(inputs));
        assertEquals(4, resultCount(id));
        assertEquals(new BigDecimal("-100.00"), jdbc.queryForObject(
                "SELECT amount_delta FROM reconciliation_results WHERE run_id=? AND reference='PAY102'", BigDecimal.class, id));
        var stored = json.readTree(jdbc.queryForObject("""
                SELECT evidence_json::text FROM reconciliation_results WHERE run_id=? AND reference='PAY104'
                """, String.class, id));
        assertEquals(2, stored.path("providerCandidateCount").asInt());
        assertEquals(duplicate.path("providerCandidates"), stored.path("providerCandidates"));
        assertFalse(stored.path("explanation").asString().isBlank());
        System.out.printf("Reconciliation demo: run=%s POST=%d replay=%d GET/page/filter=200; committed runs=1 results=4; "
                        + "PAY101 delta=0.00 PAY102 delta=-100.00 PAY103 missing external PAY104 provider candidates=2%n",
                id, response.statusCode(), replay.statusCode());
    }

    @Test
    void windowAndBatchIdentityPreserveHistoryAndExcludeEndBoundary() throws Exception {
        var batch = inputs("WINDOW", false);
        var first = created(create(batch));
        var originalPage = okGet(PATH + "/" + first + "/results");
        assertEquals(1, originalPage.path("totalElements").asInt());
        var broad = created(post(PATH, requestBody(batch, START, "2026-12-16T00:00:00Z")));
        assertNotEquals(first, broad);
        assertEquals(2, okGet(PATH + "/" + broad).path("internalRows").asInt());

        var alternate = inputs("OTHER", false);
        var changedPair = created(create(new Batches(alternate.internal(), batch.provider())));
        assertNotEquals(first, changedPair);
        assertEquals(originalPage, okGet(PATH + "/" + first + "/results"));

        var empty = created(post(PATH, requestBody(batch, "2026-12-16T00:00:00Z", "2026-12-17T00:00:00Z")));
        assertPage(okGet(PATH + "/" + empty + "/results"), 0, 25, 0, 0, 0);
        assertEquals(0, okGet(PATH + "/" + empty).path("totalReferences").asInt());

        new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx -> {
            assertEquals(1, jdbc.update("""
                    INSERT INTO reconciliation_runs(id,organization_id,internal_batch_id,provider_batch_id,
                        window_start,window_end,rule_version,internal_rows,provider_rows)
                    SELECT ?,organization_id,internal_batch_id,provider_batch_id,window_start,window_end,
                        'test-v2',internal_rows,provider_rows FROM reconciliation_runs WHERE id=?
                    """, UUID.randomUUID(), first));
            tx.setRollbackOnly();
        });
        assertEquals(3, runCount(batch));
        assertEquals(1, resultCount(first));
    }

    @Test
    void exactPairMoneyAndBothMismatchesSurviveJsonbRoundTrip() throws Exception {
        String reference = reference("PRECISION");
        var inputs = new Batches(upload("internal", INTERNAL_HEADER
                + line(reference, "99999999999999999.99", "CAPTURED", START)),
                upload("provider", PROVIDER_HEADER
                + line(reference, "99999999999999999.98", "REJECTED", START)));
        var id = created(create(inputs));
        var result = okGet(PATH + "/" + id + "/results").path("items").get(0);
        assertFinding(result, reference, "AMOUNT_MISMATCH", "GROSS_AMOUNT_DIFFERS", "-0.01");
        assertEquals("99999999999999999.99", result.path("expectedAmount").asString());
        assertEquals("99999999999999999.98", result.path("actualAmount").asString());
        assertEquals("SETTLED", result.path("expectedStatus").asString());
        assertEquals("REJECTED", result.path("actualStatus").asString());
        assertEquals(json.readTree("[\"GROSS_AMOUNT\",\"STATUS\"]"), result.path("mismatches"));
        var money = jdbc.queryForMap("SELECT expected_amount, actual_amount, amount_delta FROM reconciliation_results WHERE run_id=?", id);
        assertEquals(new BigDecimal("99999999999999999.99"), money.get("expected_amount"));
        assertEquals(new BigDecimal("99999999999999999.98"), money.get("actual_amount"));
        var evidence = json.readTree(jdbc.queryForObject(
                "SELECT evidence_json::text FROM reconciliation_results WHERE run_id=?", String.class, id));
        assertEquals("CAPTURED", evidence.path("internalStatus").asString());
        assertEquals(result.path("mismatches"), evidence.path("mismatches"));
        assertEquals(result.path("internalCandidates"), evidence.path("internalCandidates"));
        assertEquals(result.path("providerCandidates"), evidence.path("providerCandidates"));
    }

    @Test
    void rejectsInvalidRequestsAndEnforcesOwnershipAndTypedBatchForeignKeys() throws Exception {
        var batches = inputs("SCOPE", false);
        UUID id = created(create(batches));
        var anonymous = send(HttpRequest.newBuilder(uri(PATH + "/" + id + "/results")).GET().build());
        problem(anonymous, 401, "UNAUTHENTICATED");
        assertEquals("Bearer", anonymous.headers().firstValue("WWW-Authenticate").orElseThrow());
        problem(send(request(PATH + "/" + id).header("Origin", "http://localhost:5173").GET().build()),
                403, "ORIGIN_FORBIDDEN");
        problem(create(new Batches(batches.provider(), batches.internal())), 400, "WRONG_BATCH_TYPE");
        problem(create(new Batches(UUID.randomUUID(), batches.provider())), 404, "BATCH_NOT_FOUND");
        problem(post(PATH, requestBody(batches, END, START)), 400, "INVALID_WINDOW");
        problem(post(PATH, requestBody(batches, START.replace("Z", ""), END)), 400, "INVALID_WINDOW");
        problem(post(PATH, requestBody(batches, START.replace("Z", ".0000001Z"), END)), 400, "INVALID_WINDOW");
        problem(post(PATH, requestBody(batches, START, END).replace(batches.internal().toString(), "bad")), 400, "INVALID_BATCH_ID");
        problem(post(PATH, requestBody(batches, START, END).replaceFirst("\\{", "{\"ruleVersion\":\"v2\",")), 400, "INVALID_REQUEST");
        problem(post(PATH, "{"), 400, "INVALID_REQUEST");
        problem(send(request(PATH + "/bad").GET().build()), 400, "INVALID_RUN_ID");
        problem(send(request(PATH + "/" + UUID.randomUUID()).GET().build()), 404, "RUN_NOT_FOUND");
        problem(send(request(PATH + "/" + UUID.randomUUID() + "/results").GET().build()), 404, "RUN_NOT_FOUND");
        for (String query : List.of("page=-1", "page=2147483648", "size=101", "size=0", "page=0&page=1", "sort=reference")) {
            problem(send(request(PATH + "/" + id + "/results?" + query).GET().build()), 400, "INVALID_PAGINATION");
        }
        problem(send(request(PATH + "/" + id + "/results?category=matched").GET().build()), 400, "INVALID_CATEGORY");

        var service = context.getBean(ReconciliationService.class);
        var otherOrg = UUID.randomUUID();
        var window = new ReportingWindow(Instant.parse(START), Instant.parse(END));
        assertEquals(ReconciliationFailure.Code.BATCH_NOT_FOUND,
                assertThrows(ReconciliationFailure.class,
                        () -> service.run(otherOrg, batches.internal(), batches.provider(), window)).code());
        assertEquals(ReconciliationFailure.Code.RUN_NOT_FOUND,
                assertThrows(ReconciliationFailure.class, () -> service.get(otherOrg, id)).code());
        assertEquals(ReconciliationFailure.Code.RUN_NOT_FOUND,
                assertThrows(ReconciliationFailure.class, () -> service.results(otherOrg, id, null, 0, 25)).code());
        assertEquals("23503", state(assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE reconciliation_runs SET internal_batch_id=? WHERE id=?", batches.provider(), id))));
        assertEquals("23503", state(assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("UPDATE reconciliation_runs SET organization_id=? WHERE id=?", otherOrg, id))));
        assertEquals(1, runCount(batches));
    }

    @Test
    void rollsBackClaimAndEarlierResultThenRetriesIdenticalRequest() throws Exception {
        var inputs = inputs("ROLL", true);
        jdbc.execute("""
                CREATE FUNCTION test_reject_reconciliation_result() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.reference LIKE 'ROLL%B' THEN
                        IF NOT EXISTS (SELECT 1 FROM reconciliation_results WHERE run_id=NEW.run_id AND ordinal=1)
                           OR NOT EXISTS (SELECT 1 FROM reconciliation_runs WHERE id=NEW.run_id AND completed_at IS NULL) THEN
                            RAISE EXCEPTION 'Expected earlier writes inside this transaction' USING ERRCODE='P0002';
                        END IF;
                        RAISE EXCEPTION 'Test rejection after claim and first result' USING ERRCODE='23514';
                    END IF;
                    RETURN NEW;
                END; $$
                """);
        try {
            jdbc.execute("""
                    CREATE TRIGGER test_reject_reconciliation_result BEFORE INSERT ON reconciliation_results
                    FOR EACH ROW EXECUTE FUNCTION test_reject_reconciliation_result()
                    """);
            try {
                var service = context.getBean(ReconciliationService.class);
                var exception = assertThrows(RuntimeException.class, () -> service.run(DEMO_ORG, inputs.internal(),
                        inputs.provider(), new ReportingWindow(Instant.parse(START), Instant.parse(END))));
                assertEquals("23514", state(exception), exception.toString());
                int resultTotal = count("SELECT count(*) FROM reconciliation_results");
                var failed = create(inputs);
                problem(failed, 500, "RECONCILIATION_FAILED");
                assertFalse(failed.body().contains("Test rejection"));
                assertEquals(0, runCount(inputs));
                assertEquals(resultTotal, count("SELECT count(*) FROM reconciliation_results"));
            } finally {
                jdbc.execute("DROP TRIGGER test_reject_reconciliation_result ON reconciliation_results");
            }
        } finally {
            jdbc.execute("DROP FUNCTION test_reject_reconciliation_result()");
        }
        UUID retry = created(create(inputs));
        assertEquals(1, runCount(inputs));
        assertEquals(2, resultCount(retry));
        System.out.println("Reconciliation rollback SQLSTATE=23514 after first result; HTTP=500; committed run/result delta=0/0;"
                + " identical retry HTTP=201; committed runs/results=1/2");
    }

    @Test
    void concurrentRequestsWaitOnTheRunIdentityAndShareOneCompletedRun() throws Exception {
        var inputs = inputs("RACE", false);
        jdbc.execute("""
                CREATE FUNCTION test_hold_reconciliation_result() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.reference LIKE 'RACE%' THEN PERFORM pg_advisory_xact_lock(54433147); END IF;
                    RETURN NEW;
                END; $$
                """);
        try {
            jdbc.execute("""
                    CREATE TRIGGER test_hold_reconciliation_result BEFORE INSERT ON reconciliation_results
                    FOR EACH ROW EXECUTE FUNCTION test_hold_reconciliation_result()
                    """);
            try (var executor = Executors.newFixedThreadPool(2);
                 var connection = context.getBean(DataSource.class).getConnection();
                 var statement = connection.createStatement()) {
                statement.execute("SELECT pg_advisory_lock(" + LOCK_KEY + ")");
                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                var one = executor.submit(() -> racingRequest(inputs, ready, start));
                var two = executor.submit(() -> racingRequest(inputs, ready, start));
                try {
                    assertTrue(ready.await(5, TimeUnit.SECONDS));
                    start.countDown();
                    awaitCompetingTransactions();
                    assertEquals(0, runCount(inputs));
                } finally {
                    start.countDown();
                    statement.execute("SELECT pg_advisory_unlock(" + LOCK_KEY + ")");
                }
                var first = one.get(20, TimeUnit.SECONDS);
                var second = two.get(20, TimeUnit.SECONDS);
                assertEquals(200, Math.min(first.statusCode(), second.statusCode()), first.body() + second.body());
                assertEquals(201, Math.max(first.statusCode(), second.statusCode()), first.body() + second.body());
                assertEquals(json.readTree(first.body()), json.readTree(second.body()));
                var id = id(json.readTree(first.body()));
                assertEquals(1, runCount(inputs));
                assertEquals(1, resultCount(id));
                assertEquals(1, count("SELECT count(*) FROM reconciliation_runs WHERE id=? AND completed_at IS NOT NULL", id));
                System.out.printf("Concurrent reconciliation HTTP %d/%d; same run ID=%s; committed runs=1 results=1%n",
                        first.statusCode(), second.statusCode(), id);
            } finally {
                jdbc.execute("DROP TRIGGER test_hold_reconciliation_result ON reconciliation_results");
            }
        } finally {
            jdbc.execute("DROP FUNCTION test_hold_reconciliation_result()");
        }
    }

    @Test
    void restartKeepsV3AndPreviouslyCommittedRunAndEvidence() throws Exception {
        var inputs = inputs("RESTART", false);
        var id = created(create(inputs));
        var run = okGet(PATH + "/" + id);
        var page = okGet(PATH + "/" + id + "/results");
        var history = v3History();
        stop();
        start();
        assertEquals(history, v3History());
        assertEquals(run, okGet(PATH + "/" + id));
        assertEquals(page, okGet(PATH + "/" + id + "/results"));
        assertEquals(200, create(inputs).statusCode());
        assertEquals(1, runCount(inputs));
        assertEquals(1, resultCount(id));
        System.out.println("Gate 1 restart: V3 history unchanged, persisted run and result HTTP 200, replay HTTP 200");
    }

    private java.util.Map<String, Object> v3History() {
        return jdbc.queryForMap("""
                SELECT installed_rank, installed_on, checksum FROM flyway_schema_history
                WHERE version='3' AND success
                """);
    }

    private void awaitCompetingTransactions() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < deadline) {
            if (count("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname=current_database() AND wait_event_type='Lock'
                      AND ((wait_event='advisory' AND query ILIKE '%insert into reconciliation_results%')
                        OR (wait_event='transactionid' AND query ILIKE '%insert into reconciliation_runs%'))
                    """) == 2) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Expected winner waiting at the result trigger and contender waiting on the run key");
    }

    private HttpResponse<String> racingRequest(Batches batch, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        assertTrue(start.await(5, TimeUnit.SECONDS));
        return create(batch);
    }

    private Batches inputs(String prefix, boolean twoInWindow) throws Exception {
        String reference = reference(prefix);
        String secondTime = twoInWindow ? START : END;
        return new Batches(upload("internal", INTERNAL_HEADER + line(reference + "A", "10.00", "CAPTURED", START)
                + line(reference + "B", "20.00", "CAPTURED", secondTime)),
                upload("provider", PROVIDER_HEADER + line(reference + "A", "10.00", "SETTLED", START)
                + line(reference + "B", "20.00", "SETTLED", secondTime)));
    }

    private UUID upload(String source, String csv) throws Exception {
        String boundary = "settleguard-reconciliation-test";
        var response = send(request("/api/v1/imports/" + source)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString("--" + boundary
                        + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"fixture.csv\""
                        + "\r\nContent-Type: text/csv\r\n\r\n" + csv + "\r\n--" + boundary + "--\r\n")).build());
        assertTrue(response.statusCode() == 200 || response.statusCode() == 201, response.body());
        return id(json.readTree(response.body()));
    }

    private HttpResponse<String> create(Batches ids) throws Exception {
        return post(PATH, requestBody(ids, START, END));
    }

    private static String requestBody(Batches ids, String start, String end) {
        return """
                {"internalBatchId":"%s","providerBatchId":"%s","windowStart":"%s","windowEnd":"%s"}
                """.formatted(ids.internal(), ids.provider(), start, end);
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return send(request(path).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    private JsonNode okGet(String path) throws Exception {
        var response = send(request(path).GET().build());
        assertEquals(200, response.statusCode(), response.body());
        return json.readTree(response.body());
    }

    private void problem(HttpResponse<String> response, int status, String code) {
        assertEquals(status, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("application/problem+json"));
        var body = json.readTree(response.body());
        assertEquals(status, body.path("status").asInt());
        assertEquals(code, body.path("code").asString());
        for (String field : List.of("type", "title", "detail", "instance", "traceId")) {
            assertFalse(body.path(field).asString().isBlank(), field);
        }
    }

    private UUID created(HttpResponse<String> response) {
        assertEquals(201, response.statusCode(), response.body());
        return id(json.readTree(response.body()));
    }

    private int runCount(Batches batches) {
        return count("SELECT count(*) FROM reconciliation_runs WHERE internal_batch_id=? AND provider_batch_id=?",
                batches.internal(), batches.provider());
    }

    private int resultCount(UUID run) {
        return count("SELECT count(*) FROM reconciliation_results WHERE run_id=?", run);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(25)).header("Authorization", "Bearer " + token);
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static UUID id(JsonNode body) {
        return UUID.fromString(body.path("id").asString());
    }

    private static void assertPage(JsonNode body, int page, int size, int total, int pages, int items) {
        assertEquals(page, body.path("page").asInt());
        assertEquals(size, body.path("size").asInt());
        assertEquals(total, body.path("totalElements").asInt());
        assertEquals(pages, body.path("totalPages").asInt());
        assertEquals(items, body.path("items").size());
    }

    private static void assertFinding(JsonNode result, String reference, String category, String rule, String delta) {
        assertEquals(reference, result.path("reference").asString());
        assertEquals(category, result.path("category").asString());
        assertEquals(rule, result.path("ruleCode").asString());
        if (delta == null) {
            assertTrue(result.path("amountDelta").isNull());
        } else {
            assertEquals(delta, result.path("amountDelta").asString());
        }
    }

    private static String state(Throwable exception) {
        for (var cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    private static String line(String reference, String amount, String status, String at) {
        return String.join(",", reference, amount, "INR", status, at) + "\n";
    }

    private static String reference(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").toUpperCase(java.util.Locale.ROOT);
    }

    private static String fixture(String name) throws IOException {
        try (var stream = Objects.requireNonNull(ReconciliationIntegrationTests.class.getResourceAsStream("/imports/" + name))) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private record Batches(UUID internal, UUID provider) {
    }
}
