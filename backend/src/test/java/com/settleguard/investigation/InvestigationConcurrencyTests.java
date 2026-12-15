package com.settleguard.investigation;

import com.nimbusds.jwt.SignedJWT;
import com.settleguard.auth.AccountPrincipal;
import com.settleguard.auth.AuthenticatedTestApp;
import com.settleguard.auth.Role;
import com.settleguard.common.ApiFailure;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Execution(ExecutionMode.SAME_THREAD)
class InvestigationConcurrencyTests {
    private static final String CASES = "/api/v1/investigations";
    private ConfigurableApplicationContext app;
    private HttpClient http;
    private JdbcTemplate jdbc;
    private JsonMapper json;
    private int port;
    private Operator first;
    private Operator second;
    private UUID internalBatch;
    private UUID providerBatch;
    private int window;

    @BeforeAll
    void start() throws Exception {
        app = AuthenticatedTestApp.start(AuthenticatedTestApp.newKey());
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        jdbc = app.getBean(JdbcTemplate.class);
        json = app.getBean(JsonMapper.class);
        port = app.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
        assertEquals("settleguard_test", jdbc.queryForObject("SELECT current_database()", String.class));
        assertEquals("read committed", jdbc.queryForObject("SHOW transaction_isolation", String.class));
        first = operator();
        second = operator();
        assertNotEquals(first.id(), second.id());
        String distinctPadding = padding();
        internalBatch = upload("internal", "internal-payments.csv", distinctPadding);
        providerBatch = upload("provider", "provider-settlements.csv", distinctPadding);
    }

    @AfterAll
    void stop() {
        if (http != null) {
            http.close();
        }
        if (app != null) {
            app.close();
        }
    }

    @Test
    void twoOperatorSignatureDemoKeepsOnlyTheWinningResolutionAndAllowsAnIntentionalRetry() throws Exception {
        Finding finding = finding();
        var sources = sourceSnapshot();
        UUID id = open(finding);
        ok(send(first, "PATCH", path(id), Map.of("expectedVersion", 0, "status", "IN_REVIEW")), 200);
        assertEquals(1, get(first, path(id)).path("version").asLong());
        assertEquals(1, get(second, path(id)).path("version").asLong());
        var winner = compete(id, 1, Mutation.RESOLVE, Mutation.RESOLVE);
        assertEquals(2, winner.detail().path("version").asLong());
        assertEquals("RESOLVED", winner.detail().path("status").asString());
        assertEquals("Resolution " + winner.label(), winner.detail().path("resolutionReason").asString());
        assertEquals("IN_REVIEW", winner.event().path("beforeState").path("status").asString());
        assertEquals("Resolution " + winner.label(), winner.event().path("afterState").path("reason").asString());
        assertEquals(0, noteCount(id));

        var refreshed = get(winner.actor(), path(id));
        var added = ok(send(winner.actor(), "POST", path(id) + "/notes",
                Map.of("expectedVersion", refreshed.path("version").asLong(), "body", "Follow-up after reloading.")), 201);
        assertEquals(3, added.path("caseVersion").asLong());
        var reopened = ok(send(first, "PATCH", path(id),
                Map.of("expectedVersion", 3, "status", "REOPENED", "reason", "Review further evidence.")), 200);
        assertEquals(4, reopened.path("version").asLong());
        assertTrue(reopened.path("resolutionReason").isNull());
        var history = history(id).path("items");
        assertEquals(5, history.size());
        assertEquals(winner.event(), history.get(2));
        assertEquals("Resolution " + winner.label(), history.get(4).path("beforeState").path("resolutionReason").asString());
        var collected = new ArrayList<JsonNode>();
        for (int page = 0; page < 3; page++) {
            var slice = get(first, path(id) + "/audit?page=" + page + "&size=2");
            assertEquals(5, slice.path("totalElements").asInt());
            assertEquals(3, slice.path("totalPages").asInt());
            slice.path("items").forEach(collected::add);
        }
        assertEquals(history.size(), collected.size());
        for (int i = 0; i < collected.size(); i++) {
            assertEquals(history.get(i), collected.get(i));
            assertEquals(i, collected.get(i).path("caseVersion").asInt());
        }
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO audit_events(id, organization_id, case_id, actor_id, action, case_version, before_state, after_state)
                SELECT ?, organization_id, case_id, actor_id, action, case_version, before_state, after_state
                FROM audit_events WHERE case_id=? AND case_version=2
                """, UUID.randomUUID(), id));
        assertEquals(5, auditCount(id));
        assertEquals(1, noteCount(id));
        assertEquals(sources, sourceSnapshot());
        assertFindingUnchanged(finding);
        System.out.println("Two-operator PAY102: both read v1, resolution HTTP 200/409, v2 and one winning event;"
                + " refreshed note HTTP 201 v3, reopen HTTP 200 v4, 1 note, 5 audit events, -100.00 INR unchanged");
    }

    @ParameterizedTest
    @CsvSource({"ASSIGN,ASSIGN", "NOTE,NOTE", "ASSIGN,REVIEW", "NOTE,REVIEW", "NOTE,ASSIGN"})
    void competingMutationsShareTheSameVersionPredicate(Mutation left, Mutation right) throws Exception {
        UUID id = open(finding());
        var winner = compete(id, 0, left, right);
        assertEquals(1, winner.detail().path("version").asLong());
        assertEquals("OPEN", winner.event().path("beforeState").path("status").asString());
        assertTrue(winner.event().path("beforeState").path("assigneeId").isNull());
        assertEquals(winner.detail().path("status"), winner.event().path("afterState").path("status"));
        assertEquals(winner.detail().path("assigneeId"), winner.event().path("afterState").path("assigneeId"));
        if (winner.mutation() == Mutation.NOTE) {
            assertEquals(1, noteCount(id));
            var note = get(first, path(id) + "/notes").path("items").get(0);
            assertEquals("Note " + winner.label(), note.path("body").asString());
            assertEquals(winner.actor().id().toString(), note.path("authorId").asString());
            assertEquals(note.path("id"), winner.event().path("afterState").path("noteId"));
            assertEquals("OPEN", winner.detail().path("status").asString());
            assertTrue(winner.detail().path("assigneeId").isNull());
        } else {
            assertEquals(0, noteCount(id));
            if (winner.mutation() == Mutation.ASSIGN) {
                assertEquals(winner.actor().id().toString(), winner.detail().path("assigneeId").asString());
                assertEquals("OPEN", winner.detail().path("status").asString());
            } else {
                assertEquals("IN_REVIEW", winner.detail().path("status").asString());
                assertTrue(winner.detail().path("assigneeId").isNull());
            }
        }
        if (left == Mutation.NOTE && right == Mutation.NOTE) {
            var follow = ok(send(second, "POST", path(id) + "/notes",
                    Map.of("expectedVersion", 1, "body", "Note after reloading")), 201);
            assertEquals(2, follow.path("caseVersion").asLong());
            assertEquals(2, get(first, path(id)).path("version").asLong());
            var reviewed = ok(send(first, "PATCH", path(id), Map.of("expectedVersion", 2, "status", "IN_REVIEW")), 200);
            assertEquals(3, reviewed.path("version").asLong());
            assertEquals(2, noteCount(id));
            assertEquals(4, auditCount(id));
        }
    }

    @Test
    void concurrentCreationUsesTheUniqueResultKeyAndWritesOneOpeningEvent() throws Exception {
        Finding finding = finding();
        var pair = race(connection -> {
            try (var statement = connection.createStatement()) {
                statement.execute("LOCK TABLE audit_events IN SHARE MODE");
            }
        }, () -> awaitBlocked(true),
                () -> send(first, "POST", CASES, Map.of("resultId", finding.id())),
                () -> send(second, "POST", CASES, Map.of("resultId", finding.id())));
        boolean leftCreated = pair.left().statusCode() == 201;
        var inserted = ok(leftCreated ? pair.left() : pair.right(), 201);
        assertEquals(inserted, ok(leftCreated ? pair.right() : pair.left(), 200));
        UUID id = id(inserted);
        assertEquals(path(id), (leftCreated ? pair.left() : pair.right()).headers().firstValue("Location").orElseThrow());
        assertEquals(1, count("SELECT count(*) FROM investigation_cases WHERE result_id=?", finding.id()));
        assertEquals(0, inserted.path("version").asInt());
        assertEquals(0, noteCount(id));
        assertEquals(1, auditCount(id));
        var opening = event(id, 0);
        assertEquals("CASE_OPENED", opening.path("action").asString());
        assertEquals((leftCreated ? first : second).id().toString(), opening.path("actorId").asString());
        assertTrue(opening.path("beforeState").isNull());
        assertFindingUnchanged(finding);
        System.out.println("Concurrent opening HTTP 201/200; same case UUID, version 0, no notes, one opening event");
    }

    @Test
    void failedAssignmentAndNoteAuditRestoreTheCompleteStateAndRetryWithoutGaps() throws Exception {
        UUID id = open(finding());
        ok(send(first, "PATCH", path(id), Map.of("expectedVersion", 0, "status", "IN_REVIEW")), 200);
        var resolved = ok(send(first, "PATCH", path(id),
                Map.of("expectedVersion", 1, "status", "RESOLVED", "reason", "Keep this reason.")), 200);
        var originalAudit = history(id);
        jdbc.execute("""
                ALTER TABLE audit_events ADD CONSTRAINT test_reject_version_three
                CHECK (case_id <> '%s'::uuid OR case_version <> 3) NOT VALID
                """.formatted(id));
        try {
            problem(send(second, "PATCH", path(id), Map.of("expectedVersion", 2, "assigneeId", second.id())),
                    500, "REQUEST_FAILED");
            assertEquals(resolved, get(first, path(id)));
            problem(send(second, "POST", path(id) + "/notes", Map.of("expectedVersion", 2, "body", "Discarded by rollback")),
                    500, "REQUEST_FAILED");
            assertEquals(resolved, get(first, path(id)));
            assertEquals(originalAudit, history(id));
            assertEquals(0, noteCount(id));
            assertEquals(3, auditCount(id));
        } finally {
            jdbc.execute("ALTER TABLE audit_events DROP CONSTRAINT test_reject_version_three");
        }
        var success = ok(send(second, "PATCH", path(id), Map.of("expectedVersion", 2, "assigneeId", second.id())), 200);
        assertEquals(3, success.path("version").asLong());
        assertEquals(second.id().toString(), success.path("assigneeId").asString());
        assertEquals("Keep this reason.", success.path("resolutionReason").asString());
        assertEquals(second.id().toString(), event(id, 3).path("actorId").asString());
        var note = ok(send(second, "POST", path(id) + "/notes", Map.of("expectedVersion", 3, "body", "Retry after rollback")), 201);
        assertEquals(4, note.path("caseVersion").asLong());
        assertEquals(5, auditCount(id));
        assertEquals(1, noteCount(id));
        assertEquals(note.path("note").path("id"), event(id, 4).path("afterState").path("noteId"));
        System.out.println("Assignment and note audit failures returned 500 and rolled back version 3;"
                + " retries reached v4 with 1 note and 5 events, no gaps");
    }

    @Test
    void staleRequestAndOutOfScopeReadsDoNotExposeOrChangeCases() throws Exception {
        UUID id = open(finding());
        ok(send(first, "PATCH", path(id), Map.of("expectedVersion", 0, "status", "IN_REVIEW")), 200);
        problem(send(second, "PATCH", path(id), Map.of("expectedVersion", 0, "assigneeId", second.id())), 409, "STALE_VERSION");
        problem(send(second, "POST", path(id) + "/notes",
                Map.of("expectedVersion", 1, "body", "Forged actor", "authorId", first.id())), 400, "INVALID_REQUEST");
        var service = app.getBean(InvestigationService.class);
        var outsider = new AccountPrincipal(second.id(), UUID.randomUUID(), Role.OPERATOR, 0);
        assertEquals("CASE_NOT_FOUND", assertThrows(ApiFailure.class, () -> service.get(outsider, id)).code());
        assertEquals("CASE_NOT_FOUND", assertThrows(ApiFailure.class,
                () -> service.notes(outsider, id, PageRequest.of(0, 25))).code());
        assertEquals("CASE_NOT_FOUND", assertThrows(ApiFailure.class,
                () -> service.audit(outsider, id, PageRequest.of(0, 25))).code());
        assertEquals(2, auditCount(id));
        assertEquals(0, noteCount(id));
    }

    private Winner compete(UUID id, long initialVersion, Mutation left, Mutation right) throws Exception {
        int previousEvents = auditCount(id);
        var pair = race(connection -> {
            try (var lock = connection.prepareStatement("SELECT id FROM investigation_cases WHERE id=? FOR NO KEY UPDATE")) {
                lock.setObject(1, id);
                try (var row = lock.executeQuery()) {
                    assertTrue(row.next());
                }
            }
        }, () -> awaitBlocked(false), () -> mutate(first, id, initialVersion, left, "A"),
                () -> mutate(second, id, initialVersion, right, "B"));
        boolean leftWon = pair.left().statusCode() < 300;
        Operator actor = leftWon ? first : second;
        Mutation mutation = leftWon ? left : right;
        String label = leftWon ? "A" : "B";
        var committed = ok(leftWon ? pair.left() : pair.right(), mutation == Mutation.NOTE ? 201 : 200);
        problem(leftWon ? pair.right() : pair.left(), 409, "STALE_VERSION");
        long committedVersion = initialVersion + 1;
        var detail = get(actor, path(id));
        assertEquals(committedVersion, detail.path("version").asLong());
        assertEquals(committedVersion, jdbc.queryForObject("SELECT version FROM investigation_cases WHERE id=?", Long.class, id));
        if (mutation == Mutation.NOTE) {
            assertEquals(committedVersion, committed.path("caseVersion").asLong());
        } else {
            assertEquals(detail, committed);
        }
        assertEquals(previousEvents + 1, auditCount(id));
        var event = event(id, committedVersion);
        assertEquals(actor.id().toString(), event.path("actorId").asString());
        assertEquals(mutation == Mutation.NOTE ? "NOTE_ADDED" : "CASE_UPDATED", event.path("action").asString());
        assertEquals(committedVersion, event.path("caseVersion").asLong());
        var stored = jdbc.queryForMap("SELECT organization_id, case_id, actor_id, created_at FROM audit_events WHERE id=?", id(event));
        assertEquals(AccountPrincipal.DEMO_ORGANIZATION, stored.get("organization_id"));
        assertEquals(id, stored.get("case_id"));
        assertEquals(actor.id(), stored.get("actor_id"));
        assertEquals(((java.sql.Timestamp) stored.get("created_at")).toInstant(), Instant.parse(event.path("createdAt").asString()));
        System.out.printf("Race %s/%s HTTP %d/%d; v%d -> v%d, one committed event, notes=%d%n",
                left, right, pair.left().statusCode(), pair.right().statusCode(), initialVersion, committedVersion, noteCount(id));
        return new Winner(actor, label, mutation, detail, event);
    }

    private void awaitBlocked(boolean opening) throws Exception {
        String predicate = opening
                ? "(lower(query) LIKE 'insert into audit_events%' OR lower(query) LIKE 'insert into investigation_cases%')"
                : "lower(query) LIKE 'update investigation_cases%where%version%'";
        String sql = """
                SELECT count(*) FROM pg_stat_activity
                WHERE datname = current_database() AND wait_event_type = 'Lock'
                  AND cardinality(pg_blocking_pids(pid)) > 0 AND
                """ + predicate;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < deadline) {
            if (jdbc.queryForObject(sql, Integer.class) == 2) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Both competing database writes must be blocked before the test releases its lock.");
    }

    private Pair race(SqlLock lock, CheckedAction observe, java.util.concurrent.Callable<HttpResponse<String>> left,
                      java.util.concurrent.Callable<HttpResponse<String>> right) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2);
             var blocker = app.getBean(DataSource.class).getConnection()) {
            blocker.setAutoCommit(false);
            var ready = new CountDownLatch(2);
            var start = new CountDownLatch(1);
            try {
                lock.acquire(blocker);
                var a = pool.submit(() -> coordinated(ready, start, left));
                var b = pool.submit(() -> coordinated(ready, start, right));
                try {
                    assertTrue(ready.await(5, TimeUnit.SECONDS));
                    start.countDown();
                    observe.run();
                } finally {
                    start.countDown();
                    blocker.rollback();
                }
                return new Pair(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
            } finally {
                pool.shutdownNow();
            }
        }
    }

    private static HttpResponse<String> coordinated(CountDownLatch ready, CountDownLatch start,
            java.util.concurrent.Callable<HttpResponse<String>> operation) throws Exception {
        ready.countDown();
        assertTrue(start.await(5, TimeUnit.SECONDS));
        return operation.call();
    }

    private HttpResponse<String> mutate(Operator actor, UUID id, long version, Mutation mutation, String label)
            throws Exception {
        return switch (mutation) {
            case ASSIGN -> send(actor, "PATCH", path(id), Map.of("expectedVersion", version, "assigneeId", actor.id()));
            case NOTE -> send(actor, "POST", path(id) + "/notes", Map.of("expectedVersion", version, "body", "Note " + label));
            case REVIEW -> send(actor, "PATCH", path(id), Map.of("expectedVersion", version, "status", "IN_REVIEW"));
            case RESOLVE -> send(actor, "PATCH", path(id),
                    Map.of("expectedVersion", version, "status", "RESOLVED", "reason", "Resolution " + label));
        };
    }

    private Finding finding() throws Exception {
        var run = ok(send(first, "POST", "/api/v1/reconciliations", Map.of(
                "internalBatchId", internalBatch, "providerBatchId", providerBatch,
                "windowStart", Instant.parse("2026-12-13T22:00:00Z").plusSeconds(window++).toString(),
                "windowEnd", "2026-12-15T00:00:00Z")), 201);
        String results = "/api/v1/reconciliations/" + id(run) + "/results?category=AMOUNT_MISMATCH";
        var evidence = get(first, results).path("items").get(0);
        assertEquals("PAY102", evidence.path("reference").asString());
        assertEquals("-100.00", evidence.path("amountDelta").asString());
        return new Finding(id(evidence), results, evidence);
    }

    private void assertFindingUnchanged(Finding finding) throws Exception {
        assertEquals(finding.evidence(), get(second, finding.resultsPath()).path("items").get(0));
    }

    private List<Map<String, Object>> sourceSnapshot() {
        return jdbc.queryForList("""
                SELECT id, to_jsonb(t)::text AS data FROM internal_transactions t WHERE batch_id=?
                UNION ALL
                SELECT id, to_jsonb(t)::text AS data FROM provider_statement_rows t WHERE batch_id=?
                ORDER BY id
                """, internalBatch, providerBatch);
    }

    private UUID open(Finding finding) throws Exception {
        return id(ok(send(first, "POST", CASES, Map.of("resultId", finding.id())), 201));
    }

    private JsonNode history(UUID id) throws Exception {
        return get(first, path(id) + "/audit");
    }

    private JsonNode event(UUID id, long version) throws Exception {
        return get(first, path(id) + "/audit?page=" + version + "&size=1").path("items").get(0);
    }

    private int auditCount(UUID id) {
        return count("SELECT count(*) FROM audit_events WHERE case_id=?", id);
    }

    private int noteCount(UUID id) {
        return count("SELECT count(*) FROM case_notes WHERE case_id=?", id);
    }

    private int count(String sql, UUID id) {
        return jdbc.queryForObject(sql, Integer.class, id);
    }

    private Operator operator() throws Exception {
        String token = AuthenticatedTestApp.operatorToken(app, http);
        return new Operator(UUID.fromString(SignedJWT.parse(token).getJWTClaimsSet().getSubject()), token);
    }

    private UUID upload(String kind, String filename, String padding) throws Exception {
        try (var resource = Objects.requireNonNull(getClass().getResourceAsStream("/imports/" + filename))) {
            String csv = new String(resource.readAllBytes(), StandardCharsets.UTF_8).replace("PAY101,", padding + "PAY101,");
            String boundary = "settleguard-competing-mutations";
            String body = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                    + "\"\r\nContent-Type: text/csv\r\n\r\n" + csv + "\r\n--" + boundary + "--\r\n";
            return id(ok(http.send(request(first, "/api/v1/imports/" + kind)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString()), 201));
        }
    }

    private static String padding() {
        // Unique raw bytes, same normalized business reference.
        var value = new StringBuilder();
        for (char hex : UUID.randomUUID().toString().replace("-", "").toCharArray()) {
            for (int bit = 3; bit >= 0; bit--) {
                value.append((Character.digit(hex, 16) & (1 << bit)) == 0 ? ' ' : '\t');
            }
        }
        return value.toString();
    }

    private JsonNode get(Operator actor, String path) throws Exception {
        return ok(send(actor, "GET", path, null), 200);
    }

    private HttpResponse<String> send(Operator actor, String method, String path, Object data) throws Exception {
        var request = request(actor, path);
        if (data != null) {
            request.header("Content-Type", "application/json");
        }
        return http.send(request.method(method, data == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(data))).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(Operator actor, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", "Bearer " + actor.token()).timeout(Duration.ofSeconds(25));
    }

    private JsonNode ok(HttpResponse<String> response, int status) {
        assertEquals(status, response.statusCode(), response.body());
        return json.readTree(response.body());
    }

    private void problem(HttpResponse<String> response, int status, String code) {
        var details = ok(response, status);
        assertEquals(code, details.path("code").asString());
        assertEquals(status, details.path("status").asInt());
        assertEquals("urn:settleguard:problem:" + code.toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
                details.path("type").asString());
        for (String key : List.of("detail", "traceId", "instance", "title")) {
            assertFalse(details.path(key).asString().isBlank());
        }
        assertFalse(details.has("stackTrace"));
        assertFalse(details.has("exception"));
        assertFalse(response.body().contains("investigation_cases"));
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("application/problem+json"));
    }

    private static UUID id(JsonNode node) {
        return UUID.fromString(node.path("id").asString());
    }

    private static String path(UUID id) {
        return CASES + "/" + id;
    }

    private enum Mutation { ASSIGN, NOTE, REVIEW, RESOLVE }

    private record Operator(UUID id, String token) {
        @Override
        public String toString() {
            return id.toString();
        }
    }

    private record Finding(UUID id, String resultsPath, JsonNode evidence) { }
    private record Pair(HttpResponse<String> left, HttpResponse<String> right) { }
    private record Winner(Operator actor, String label, Mutation mutation, JsonNode detail, JsonNode event) { }

    private interface SqlLock {
        void acquire(Connection connection) throws Exception;
    }

    private interface CheckedAction {
        void run() throws Exception;
    }
}
