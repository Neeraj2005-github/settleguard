package com.settleguarddev.imports;

import com.settleguard.imports.ImportService;
import com.settleguard.imports.SourceType;
import org.flywaydb.core.Flyway;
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
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.Duration;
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
class ImportIntegrationTests {
    private static final String HEADER = "reference,gross_amount,currency,payment_status,occurred_at\n";
    private static final String BOUNDARY = "settleguard-test-boundary";
    private static final long LOCK_KEY = 54433143;
    private ConfigurableApplicationContext app;
    private JdbcTemplate jdbc;
    private HttpClient http;
    private JsonMapper json;
    private int port;
    private String token;

    @BeforeAll
    void startGate() {
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        token = HexFormat.of().formatHex(secret);
        app = Gate1ImportLauncher.start(0, Gate1ImportLauncher.port("SETTLEGUARD_TEST_DB_PORT", 5432),
                Gate1ImportLauncher.required("SETTLEGUARD_TEST_DB_USER"),
                Gate1ImportLauncher.required("SETTLEGUARD_TEST_DB_PASSWORD"), token);
        jdbc = app.getBean(JdbcTemplate.class);
        json = app.getBean(JsonMapper.class);
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        port = app.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
        assertEquals("settleguard_test", jdbc.queryForObject("SELECT current_database()", String.class));
    }

    @AfterAll
    void stopGate() {
        if (http != null) {
            http.close();
        }
        if (app != null) {
            app.close();
        }
    }

    @Test
    void demoPersistsEightRowsAndReplaysOriginalMetadata() throws Exception {
        byte[] internalCsv = fixture("internal-payments.csv");
        byte[] providerCsv = fixture("provider-settlements.csv");
        int expectedInternal = fingerprintCount(SourceType.INTERNAL, internalCsv) == 0 ? 201 : 200;
        int expectedProvider = fingerprintCount(SourceType.PROVIDER, providerCsv) == 0 ? 201 : 200;

        var i = post("internal", "internal-payments.csv", internalCsv);
        var p = post("provider", "provider-settlements.csv", providerCsv);
        assertEquals(expectedInternal, i.statusCode(), i.body());
        assertEquals(expectedProvider, p.statusCode(), p.body());
        UUID internal = getId(i);
        UUID provider = getId(p);
        assertEquals("/api/v1/imports/" + internal, i.headers().firstValue("Location").orElseThrow());
        assertEquals(List.of("PAY101", "PAY102", "PAY103", "PAY104", "PAY101", "PAY102", "PAY104", "PAY104"),
                demoReferences(internal, provider));

        var internalReplay = post("internal", "renamed.csv", internalCsv);
        var providerReplay = post("provider", "provider-settlements.csv", providerCsv);
        assertEquals(200, internalReplay.statusCode(), internalReplay.body());
        assertEquals(200, providerReplay.statusCode(), providerReplay.body());
        assertEquals(json.readTree(i.body()), json.readTree(internalReplay.body()));
        assertEquals(json.readTree(p.body()), json.readTree(providerReplay.body()));
        assertEquals(1, fingerprintCount(SourceType.INTERNAL, internalCsv));
        assertEquals(1, fingerprintCount(SourceType.PROVIDER, providerCsv));
        assertEquals(8, demoReferences(internal, provider).size());
        assertEquals(2, count("SELECT count(*) FROM provider_statement_rows WHERE batch_id = ? AND reference = 'PAY104'",
                provider));

        var fetched = send(request("/api/v1/imports/" + provider).GET().build());
        var batch = json.readTree(fetched.body());
        assertEquals(200, fetched.statusCode());
        assertEquals(json.readTree(p.body()), batch);
        assertEquals(7, batch.size());
        assertEquals("PROVIDER", batch.path("sourceType").asString());
        assertEquals(4, batch.path("rowCount").asInt());
        assertEquals(providerCsv.length, batch.path("fileSize").asInt());
        assertEquals(HexFormat.of().formatHex(digest(providerCsv)), batch.path("fileSha256").asString());

        int before = count("SELECT count(*) FROM import_batches");
        problem(post("provider", "invalid.csv", bytes("bad,header\n")), 422, "INVALID_CSV");
        assertEquals(before, count("SELECT count(*) FROM import_batches"));
        System.out.printf("Import demo HTTP internal=%d provider=%d replays=%d/%d get=%d invalid=422; "
                        + "batches=%s,%s same batch IDs on replay; source rows=4+4 PAY104 provider rows=2%n",
                i.statusCode(), p.statusCode(), internalReplay.statusCode(), providerReplay.statusCode(),
                fetched.statusCode(), internal, provider);
    }

    @Test
    void persistsExactMoneyProvenanceAndDistinctBytes() throws Exception {
        String ref = reference("EXACT");
        byte[] first = bytes(HEADER + "\" " + ref.toLowerCase(java.util.Locale.ROOT)
                + " \",99999999999999999.99,INR,CAPTURED,2026-12-14T05:30:00+05:30");
        byte[] second = bytes(new String(first, StandardCharsets.UTF_8) + "\n");
        var a = post("internal", "exact.csv", first);
        var b = post("internal", "exact.csv", second);
        assertEquals(201, a.statusCode(), a.body());
        assertEquals(201, b.statusCode(), b.body());
        UUID id = getId(a);
        assertNotEquals(id, getId(b));
        var money = jdbc.queryForObject("SELECT gross_amount FROM internal_transactions WHERE batch_id = ?",
                BigDecimal.class, id);
        assertEquals(new BigDecimal("99999999999999999.99"), money);
        var state = jdbc.queryForMap("""
                SELECT reference, raw_reference, raw_fields->>'gross_amount' AS raw_amount, source_row_number,
                       to_char(occurred_at AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI:SS') AS utc
                FROM internal_transactions WHERE batch_id = ?
                """, id);
        assertEquals(ref, state.get("reference"));
        assertEquals(" " + ref.toLowerCase(java.util.Locale.ROOT) + " ", state.get("raw_reference"));
        assertEquals("99999999999999999.99", state.get("raw_amount"));
        assertEquals(2, state.get("source_row_number"));
        assertEquals("2026-12-14 00:00:00", state.get("utc"));
    }

    @Test
    void mapsFailuresAndRestrictsGateToAuthorizedImportRequests() throws Exception {
        var anonymous = send(HttpRequest.newBuilder(uri("/api/v1/imports/" + UUID.randomUUID())).GET().build());
        problem(anonymous, 401, "UNAUTHENTICATED");
        assertEquals("Bearer", anonymous.headers().firstValue("WWW-Authenticate").orElseThrow());
        problem(send(HttpRequest.newBuilder(uri("/api/v1/imports/internal"))
                .POST(HttpRequest.BodyPublishers.noBody()).build()), 401, "UNAUTHENTICATED");
        problem(send(request("/api/v1/imports/" + UUID.randomUUID()).header("Origin", "http://localhost:5173")
                .GET().build()), 403, "ORIGIN_FORBIDDEN");
        problem(send(request("/actuator/health").GET().build()), 404, "NOT_FOUND");
        problem(send(request("/api/v1/imports/not-a-uuid").GET().build()), 400, "INVALID_BATCH_ID");
        problem(send(request("/api/v1/imports/" + UUID.randomUUID()).GET().build()), 404, "BATCH_NOT_FOUND");
        problem(send(request("/api/v1/imports/internal").header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("text")).build()), 415, "UNSUPPORTED_MEDIA_TYPE");
        problem(send(request("/api/v1/imports/internal").header("Content-Type", "multipart/form-data")
                .POST(HttpRequest.BodyPublishers.ofString("missing boundary")).build()), 400, "INVALID_MULTIPART");

        String part = part("other", "test.csv");
        problem(multipart("internal", HttpRequest.BodyPublishers.ofString(part + "test\r\n--" + BOUNDARY + "--\r\n")),
                400, "INVALID_FILE_PART");
        String doubleFile = part("file", "one.csv") + "one\r\n" + part("file", "two.csv")
                + "two\r\n--" + BOUNDARY + "--\r\n";
        problem(multipart("internal", HttpRequest.BodyPublishers.ofString(doubleFile)), 400, "INVALID_FILE_PART");
        problem(post("internal", "empty.csv", new byte[0]), 422, "INVALID_CSV");
        problem(post("internal", "large.csv", new byte[5 * 1024 * 1024 + 1]), 413, "FILE_TOO_LARGE");
        var invalid = post("internal", "invalid.csv", bytes(HEADER + "PAY,raw-secret,INR,CAPTURED,2026-12-14T00:00:00Z"));
        var error = problem(invalid, 422, "INVALID_CSV").path("errors").get(0);
        assertEquals(2, error.path("row").asInt());
        assertEquals("gross_amount", error.path("field").asString());
        assertFalse(invalid.body().contains("raw-secret"));
    }

    @Test
    void databaseEnforcesTypedOwnershipAndSourceScopedFingerprints() throws Exception {
        byte[] internalCsv = bytes(HEADER + row(reference("FK")));
        UUID internal = getId(post("internal", "fk.csv", internalCsv));
        String providerReference = reference("FKPROVIDER");
        byte[] providerCsv = bytes("reference,gross_amount,currency,provider_status,settled_at\n"
                + providerReference + ",1.25,INR,SETTLED,2026-12-14T00:00:00Z\n"
                + providerReference + ",1.25,INR,SETTLED,2026-12-14T00:00:00Z");
        UUID provider = getId(post("provider", "foreign-keys.csv", providerCsv));
        UUID unrelated = UUID.randomUUID();
        assertTrue(app.getBean(ImportService.class).find(unrelated, internal).isEmpty());
        assertSqlState("23503", () -> jdbc.update("UPDATE import_batches SET organization_id = ? WHERE id = ?",
                unrelated, internal));
        assertSqlState("23503", () -> jdbc.update("UPDATE internal_transactions SET batch_id = ? WHERE batch_id = ?",
                provider, internal));
        assertSqlState("23503", () -> jdbc.update("UPDATE provider_statement_rows SET batch_id = ? WHERE batch_id = ?",
                internal, provider));
        assertSqlState("23505", () -> jdbc.update("""
                UPDATE provider_statement_rows SET source_row_number = 2
                WHERE batch_id = ? AND source_row_number = 3
                """, provider));
        assertSqlState("23514", () -> jdbc.update("UPDATE internal_transactions SET gross_amount = -1 WHERE batch_id = ?",
                internal));
        new TransactionTemplate(app.getBean(PlatformTransactionManager.class)).executeWithoutResult(tx -> {
            assertEquals(1, jdbc.update("""
                    INSERT INTO import_batches (id, organization_id, source_type, file_sha256,
                                                original_name, file_size, row_count)
                    SELECT ?, organization_id, 'PROVIDER', file_sha256, original_name, file_size, row_count
                    FROM import_batches WHERE id = ?
                    """, UUID.randomUUID(), internal));
            tx.setRollbackOnly();
        });
    }

    @Test
    void rollsBackBatchAndFirstRowWhenTheSecondRowFailsAndAllowsRetry() throws Exception {
        String first = reference("ROLLBACKFIRST");
        String fail = reference("ROLLBACKFAIL");
        byte[] csv = bytes(HEADER + row(first) + "\n" + row(fail));
        jdbc.execute("""
                CREATE FUNCTION test_reject_import_row() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.reference = '%s' THEN
                        IF NOT EXISTS (SELECT 1 FROM internal_transactions
                                       WHERE batch_id = NEW.batch_id AND reference = '%s') THEN
                            RAISE EXCEPTION 'Expected first source row to be present during transaction' USING ERRCODE = 'P0002';
                        END IF;
                        RAISE EXCEPTION 'Test source row rejection after earlier insert' USING ERRCODE = '23514';
                    END IF;
                    RETURN NEW;
                END; $$
                """.formatted(fail, first));
        try {
            jdbc.execute("""
                    CREATE TRIGGER test_reject_import_row BEFORE INSERT ON internal_transactions
                    FOR EACH ROW EXECUTE FUNCTION test_reject_import_row()
                    """);
            try {
                var service = app.getBean(ImportService.class);
                var rejection = assertThrows(RuntimeException.class, () -> service.upload(DEMO_ORG,
                        SourceType.INTERNAL, new ByteArrayInputStream(csv), "rollback.csv"));
                assertEquals("23514", sqlState(rejection), rejection.toString());
                var response = post("internal", "rollback.csv", csv);
                problem(response, 500, "IMPORT_FAILED");
                assertFalse(response.body().contains("Test source row rejection"));
                assertEquals(0, fingerprintCount(SourceType.INTERNAL, csv));
                assertEquals(0, count("SELECT count(*) FROM internal_transactions WHERE reference IN (?, ?)", first, fail));
            } finally {
                jdbc.execute("DROP TRIGGER test_reject_import_row ON internal_transactions");
            }
        } finally {
            jdbc.execute("DROP FUNCTION test_reject_import_row()");
        }
        var retry = post("internal", "rollback.csv", csv);
        assertEquals(201, retry.statusCode(), retry.body());
        assertEquals(1, fingerprintCount(SourceType.INTERNAL, csv));
        assertEquals(2, count("SELECT count(*) FROM internal_transactions WHERE batch_id = ?", getId(retry)));
        System.out.println("Rollback proof SQLSTATE=23514 after first row insert; HTTP=500; committed batches/rows=0/0;"
                + " retry HTTP=201; committed batches/rows=1/2");
    }

    @Test
    void concurrentUploadsWaitOnTheFingerprintAndReturnOneCommittedBatch() throws Exception {
        String ref = reference("CONCURRENT");
        byte[] csv = bytes(HEADER + row(ref));
        jdbc.execute("""
                CREATE FUNCTION test_hold_import_row() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.reference = '%s' THEN
                        PERFORM pg_advisory_xact_lock(%d);
                    END IF;
                    RETURN NEW;
                END; $$
                """.formatted(ref, LOCK_KEY));
        try {
            jdbc.execute("""
                    CREATE TRIGGER test_hold_import_row BEFORE INSERT ON internal_transactions
                    FOR EACH ROW EXECUTE FUNCTION test_hold_import_row()
                    """);
            try (var executor = Executors.newFixedThreadPool(2);
                 var connection = app.getBean(DataSource.class).getConnection();
                 var statement = connection.createStatement()) {
                statement.execute("SELECT pg_advisory_lock(" + LOCK_KEY + ")");
                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                var one = executor.submit(() -> raceUpload(ready, start, csv, "one.csv"));
                var two = executor.submit(() -> raceUpload(ready, start, csv, "two.csv"));
                try {
                    assertTrue(ready.await(5, TimeUnit.SECONDS));
                    start.countDown();
                    awaitBothDatabaseWaits();
                    assertEquals(0, fingerprintCount(SourceType.INTERNAL, csv));
                } finally {
                    start.countDown();
                    statement.execute("SELECT pg_advisory_unlock(" + LOCK_KEY + ")");
                }
                var first = one.get(20, TimeUnit.SECONDS);
                var second = two.get(20, TimeUnit.SECONDS);
                assertEquals(List.of(200, 201), List.of(Math.min(first.statusCode(), second.statusCode()),
                        Math.max(first.statusCode(), second.statusCode())));
                UUID id = getId(first);
                assertEquals(id, getId(second));
                assertEquals(1, fingerprintCount(SourceType.INTERNAL, csv));
                assertEquals(1, count("SELECT count(*) FROM internal_transactions WHERE batch_id = ?", id));
                System.out.printf("Concurrent upload HTTP %d/%d; same ID=%s; committed batches=1 rows=1%n",
                        first.statusCode(), second.statusCode(), id);
            } finally {
                jdbc.execute("DROP TRIGGER test_hold_import_row ON internal_transactions");
            }
        } finally {
            jdbc.execute("DROP FUNCTION test_hold_import_row()");
        }
    }

    @Test
    void validatesV2AndDoesNotReapplyItOnSubsequentMigrate() {
        var installed = jdbc.queryForMap("""
                SELECT installed_rank, installed_on, checksum FROM flyway_schema_history
                WHERE version = '2' AND success
                """);
        assertEquals(0, app.getBean(Flyway.class).migrate().migrationsExecuted);
        assertEquals(installed, jdbc.queryForMap("""
                SELECT installed_rank, installed_on, checksum FROM flyway_schema_history
                WHERE version = '2' AND success
                """));
        assertEquals(1, count("SELECT count(*) FROM flyway_schema_history WHERE version = '2'"));
    }

    private void awaitBothDatabaseWaits() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < deadline) {
            int waiters = count("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'
                      AND ((wait_event = 'advisory' AND query ILIKE '%insert into internal_transactions%')
                        OR (wait_event = 'transactionid' AND query ILIKE '%insert into import_batches%'))
                    """);
            if (waiters == 2) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Expected the winner on the advisory lock and the replay on the unique key");
    }

    private HttpResponse<String> raceUpload(CountDownLatch ready, CountDownLatch start, byte[] csv, String name)
            throws Exception {
        ready.countDown();
        assertTrue(start.await(5, TimeUnit.SECONDS));
        return post("internal", name, csv);
    }

    private List<String> demoReferences(UUID internal, UUID provider) {
        return jdbc.queryForList("""
                SELECT reference FROM (
                    SELECT 0 AS side, source_row_number, reference FROM internal_transactions WHERE batch_id = ?
                    UNION ALL
                    SELECT 1 AS side, source_row_number, reference FROM provider_statement_rows WHERE batch_id = ?
                ) AS rows ORDER BY side, source_row_number
                """, String.class, internal, provider);
    }

    private int fingerprintCount(SourceType type, byte[] bytes) throws Exception {
        return count("SELECT count(*) FROM import_batches WHERE organization_id = ? AND source_type = ? AND file_sha256 = ?",
                DEMO_ORG, type.name(), digest(bytes));
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private static void assertSqlState(String expected, Runnable write) {
        assertEquals(expected, sqlState(assertThrows(DataIntegrityViolationException.class, write::run)));
    }

    private static String sqlState(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException e) {
                return e.getSQLState();
            }
        }
        return null;
    }

    private JsonNode problem(HttpResponse<String> response, int status, String code) {
        assertEquals(status, response.statusCode(), response.body());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("application/problem+json"));
        var body = json.readTree(response.body());
        assertEquals(status, body.path("status").asInt());
        assertEquals(code, body.path("code").asString());
        for (String field : List.of("type", "title", "detail", "instance", "traceId")) {
            assertFalse(body.path(field).asString().isBlank(), field);
        }
        return body;
    }

    private UUID getId(HttpResponse<String> response) {
        return UUID.fromString(json.readTree(response.body()).path("id").asString());
    }

    private HttpResponse<String> post(String source, String filename, byte[] csv) throws Exception {
        return multipart(source, HttpRequest.BodyPublishers.concat(
                HttpRequest.BodyPublishers.ofString(part("file", filename)),
                HttpRequest.BodyPublishers.ofByteArray(csv),
                HttpRequest.BodyPublishers.ofString("\r\n--" + BOUNDARY + "--\r\n")));
    }

    private HttpResponse<String> multipart(String source, HttpRequest.BodyPublisher body) throws Exception {
        return send(request("/api/v1/imports/" + source).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                .POST(body).build());
    }

    private static String part(String name, String filename) {
        return "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + name + "\"; filename=\""
                + filename + "\"\r\nContent-Type: text/csv\r\n\r\n";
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

    private static byte[] digest(byte[] bytes) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(bytes);
    }

    private static byte[] fixture(String name) throws IOException {
        try (var input = Objects.requireNonNull(ImportIntegrationTests.class.getResourceAsStream("/imports/" + name))) {
            return input.readAllBytes();
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String row(String reference) {
        return reference + ",1.25,INR,CAPTURED,2026-12-14T00:00:00Z";
    }

    private static String reference(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").toUpperCase(java.util.Locale.ROOT);
    }
}
