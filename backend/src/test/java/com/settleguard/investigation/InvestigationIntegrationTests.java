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
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InvestigationIntegrationTests {
    private static final String CASES = "/api/v1/investigations";
    private ConfigurableApplicationContext context;
    private HttpClient http;
    private JdbcTemplate jdbc;
    private JsonMapper json;
    private String token;
    private UUID operator;
    private UUID run;
    private int port;

    @BeforeAll
    void start() throws Exception {
        context = AuthenticatedTestApp.start(AuthenticatedTestApp.newKey());
        http = HttpClient.newHttpClient();
        jdbc = context.getBean(JdbcTemplate.class);
        json = context.getBean(JsonMapper.class);
        port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
        token = AuthenticatedTestApp.operatorToken(context, http);
        operator = subject(token);
        UUID internal = upload("internal", "internal-payments.csv");
        UUID provider = upload("provider", "provider-settlements.csv");
        var runResponse = call("POST", "/api/v1/reconciliations", Map.of("internalBatchId", internal,
                "providerBatchId", provider, "windowStart", "2026-12-14T00:00:00Z", "windowEnd", "2026-12-15T00:00:00Z"));
        assertTrue(List.of(200, 201).contains(runResponse.statusCode()));
        run = id(json.readTree(runResponse.body()));
    }

    @AfterAll
    void stop() {
        if (http != null) http.close();
        if (context != null) context.close();
    }

    @Test
    void authenticatedPay102LifecyclePreservesEvidenceAndVersions() throws Exception {
        var original = result("PAY102");
        var sourceBefore = financialSnapshot();
        UUID resultId = id(original);
        var opened = call("POST", CASES, Map.of("resultId", resultId));
        var detail = read(opened, 201);
        UUID caseId = id(detail);
        var otherOrganization = new AccountPrincipal(UUID.randomUUID(), UUID.randomUUID(), Role.OPERATOR, 0);
        var service = context.getBean(InvestigationService.class);
        assertEquals(0, service.list(otherOrganization, null, PageRequest.of(0, 25)).totalElements());
        assertEquals("CASE_NOT_FOUND", assertThrows(ApiFailure.class, () -> service.detail(otherOrganization, caseId)).code());
        String path = CASES + "/" + caseId;
        assertEquals(path, opened.headers().firstValue("Location").orElseThrow());
        assertStatus(detail, "OPEN", 0);
        assertEquals(detail, read(call("POST", CASES, Map.of("resultId", resultId)), 200));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO investigation_cases(id,organization_id,result_id)
                SELECT ?,organization_id,result_id FROM investigation_cases WHERE id=?
                """, UUID.randomUUID(), caseId));
        assertEquals(1, count("SELECT count(*) FROM audit_events WHERE case_id=?", caseId));

        UUID assignee = subject(AuthenticatedTestApp.operatorToken(context, http));
        var assigned = patch(path, Map.of("expectedVersion", 0, "assigneeId", assignee), 200);
        assertEquals(assignee.toString(), assigned.path("assigneeId").asString());
        assertStatus(assigned, "OPEN", 1);
        assertStatus(patch(path, Map.of("expectedVersion", 1, "status", "IN_REVIEW"), 200), "IN_REVIEW", 2);
        var added = read(call("POST", path + "/notes", Map.of("expectedVersion", 2, "body", "  Checked provider statement.  ")), 201);
        assertEquals(3, added.path("caseVersion").asLong());
        assertEquals(operator.toString(), added.path("note").path("authorId").asString());
        assertEquals("Checked provider statement.", added.path("note").path("body").asString());
        var resolved = patch(path, Map.of("expectedVersion", 3, "status", "RESOLVED", "reason", "Compared gross amounts."), 200);
        assertStatus(resolved, "RESOLVED", 4);
        assertEquals("Compared gross amounts.", resolved.path("resolutionReason").asString());
        var reopened = patch(path, Map.of("expectedVersion", 4, "status", "REOPENED", "reason", "Review again."), 200);
        assertStatus(reopened, "REOPENED", 5);
        assertTrue(reopened.path("resolutionReason").isNull());
        var review = patch(path, Map.of("expectedVersion", 5, "status", "IN_REVIEW"), 200);
        assertStatus(review, "IN_REVIEW", 6);
        problem(call("PATCH", path, Map.of("expectedVersion", 6, "status", "OPEN")), 409, "INVALID_TRANSITION");
        problem(call("PATCH", path, Map.of("expectedVersion", 6, "status", "RESOLVED")), 400, "INVALID_REQUEST");
        problem(call("PATCH", path, Map.of("expectedVersion", 3, "status", "REOPENED")), 409, "STALE_VERSION");
        assertEquals(review, read(call("GET", path, null), 200));
        problem(send("GET", path, null, null), 401, "UNAUTHENTICATED");
        var audit = read(call("GET", path + "/audit", null), 200).path("items");
        assertEquals(7, audit.size());
        for (int i = 0; i < 7; i++) {
            assertEquals(i, audit.get(i).path("caseVersion").asInt());
            assertEquals(operator.toString(), audit.get(i).path("actorId").asString());
        }
        assertEquals("CASE_OPENED", audit.get(0).path("action").asString());
        assertTrue(audit.get(0).path("beforeState").isNull());
        assertTrue(audit.get(1).path("beforeState").path("assigneeId").isNull());
        assertEquals(assignee.toString(), audit.get(1).path("afterState").path("assigneeId").asString());
        assertEquals("NOTE_ADDED", audit.get(3).path("action").asString());
        assertEquals(added.path("note").path("id"), audit.get(3).path("afterState").path("noteId"));
        assertEquals("Compared gross amounts.", audit.get(5).path("beforeState").path("resolutionReason").asString());
        assertEquals("Review again.", audit.get(5).path("afterState").path("reason").asString());
        assertEquals(added.path("note"), read(call("GET", path + "/notes?size=1", null), 200).path("items").get(0));
        assertEquals(0, read(call("GET", path + "/audit?page=2147483647&size=100", null), 200).path("items").size());
        assertEquals(7, count("SELECT count(*) FROM audit_events WHERE case_id=?", caseId));
        assertEquals(original, result("PAY102"));
        assertEquals(sourceBefore, financialSnapshot());
        assertEquals(new BigDecimal("-100.00"), jdbc.queryForObject(
                "SELECT amount_delta FROM reconciliation_results WHERE id=?", BigDecimal.class, resultId));
        System.out.println("PAY102 investigation: create/replay 201/200; assigned and reviewed; note 201; resolved/reopened/reviewed 200; "
                + "version 6 with seven audit events; invalid transition 409; anonymous 401; discrepancy unchanged at -100.00 INR");
    }

    @Test
    void rejectsUninvestigableUnknownAndOutOfScopeResources() throws Exception {
        problem(call("POST", CASES, Map.of("resultId", id(result("PAY101")))), 409, "RESULT_NOT_INVESTIGABLE");
        UUID missing = UUID.randomUUID();
        problem(call("POST", CASES, Map.of("resultId", missing)), 404, "RESULT_NOT_FOUND");
        problem(call("GET", CASES + "/" + missing, null), 404, "CASE_NOT_FOUND");
        UUID resultId = id(result("PAY103"));
        var detail = read(call("POST", CASES, Map.of("resultId", resultId)), 201);
        var appService = context.getBean(InvestigationService.class);
        var wrongOrg = new AccountPrincipal(operator, UUID.randomUUID(), Role.OPERATOR, 0);
        assertEquals("CASE_NOT_FOUND", assertThrows(ApiFailure.class, () -> appService.get(wrongOrg, id(detail))).code());
        assertEquals("RESULT_NOT_FOUND", assertThrows(ApiFailure.class, () -> appService.open(wrongOrg, resultId)).code());
        problem(call("POST", CASES, Map.of("resultId", resultId, "organizationId", wrongOrg.organizationId())),
                400, "INVALID_REQUEST");
    }

    @Test
    void rejectsInvalidAssigneesAndNotesAndRetainsPreviousNotes() throws Exception {
        String path = CASES + "/" + id(read(call("POST", CASES, Map.of("resultId", id(result("PAY104")))), 201));
        problem(call("PATCH", path, Map.of("expectedVersion", 0, "assigneeId", UUID.randomUUID())), 404, "ASSIGNEE_NOT_FOUND");
        UUID inactive = subject(AuthenticatedTestApp.operatorToken(context, http));
        jdbc.update("UPDATE users SET active=false WHERE id=?", inactive);
        problem(call("PATCH", path, Map.of("expectedVersion", 0, "assigneeId", inactive)), 409, "ASSIGNEE_INACTIVE");
        problem(call("PATCH", path, Map.of("expectedVersion", 0, "assigneeId", operator, "actorId", UUID.randomUUID())),
                400, "INVALID_REQUEST");
        problem(call("POST", path + "/notes", Map.of("expectedVersion", 0, "body", "   ")), 400, "INVALID_REQUEST");
        problem(call("POST", path + "/notes", Map.of("expectedVersion", 0, "body", "x".repeat(2001))), 400, "INVALID_REQUEST");
        problem(call("POST", path + "/notes", Map.of("expectedVersion", 0, "body", "note", "authorId", inactive)),
                400, "INVALID_REQUEST");
        problem(call("POST", path + "/notes", Map.of("expectedVersion", -1, "body", "note")), 400, "INVALID_REQUEST");
        assertStatus(read(call("GET", path, null), 200), "OPEN", 0);
        var first = read(call("POST", path + "/notes", Map.of("expectedVersion", 0, "body", "First")), 201);
        problem(call("POST", path + "/notes", Map.of("expectedVersion", 0, "body", "Stale")), 409, "STALE_VERSION");
        var second = read(call("POST", path + "/notes", Map.of("expectedVersion", 1, "body", "Second")), 201);
        assertEquals(1, first.path("caseVersion").asInt());
        assertEquals(2, second.path("caseVersion").asInt());
        var page = read(call("GET", path + "/notes?size=1&page=0", null), 200);
        assertEquals(2, page.path("totalElements").asInt());
        assertEquals(first.path("note"), page.path("items").get(0));
        assertEquals(second.path("note"), read(call("GET", path + "/notes?size=1&page=1", null), 200).path("items").get(0));
        patch(path, Map.of("expectedVersion", 2, "assigneeId", operator), 200);
        assertTrue(patch(path, json.readTree("{\"expectedVersion\":3,\"assigneeId\":null}"), 200).path("assigneeId").isNull());
        problem(call("PATCH", path, json.readTree("{\"expectedVersion\":4,\"assigneeId\":null}")), 400, "NO_CHANGES");
    }

    @Test
    void rollsBackCaseAndNoteMutationsOnRealDatabaseFailures() throws Exception {
        UUID resultId = id(result("PAY102"));
        // An approved BOM changes the upload identity without changing normalized fixture values.
        UUID internal = upload("internal", "internal-payments.csv", true);
        UUID provider = upload("provider", "provider-settlements.csv", true);
        var other = read(call("POST", "/api/v1/reconciliations", Map.of(
                "internalBatchId", internal,
                "providerBatchId", provider,
                "windowStart", "2026-12-13T23:00:00Z", "windowEnd", "2026-12-15T00:00:00Z")), 201);
        var alternateItems = read(call("GET", "/api/v1/reconciliations/" + id(other) + "/results?category=AMOUNT_MISMATCH", null), 200);
        UUID alternate = id(alternateItems.path("items").get(0));
        assertFalse(resultId.equals(alternate));
        jdbc.execute("ALTER TABLE audit_events ADD CONSTRAINT test_reject_case_open CHECK (action <> 'CASE_OPENED') NOT VALID");
        try {
            problem(call("POST", CASES, Map.of("resultId", alternate)), 500, "REQUEST_FAILED");
            assertEquals(0, count("SELECT count(*) FROM investigation_cases WHERE result_id=?", alternate));
        } finally {
            jdbc.execute("ALTER TABLE audit_events DROP CONSTRAINT test_reject_case_open");
        }
        UUID id = id(read(call("POST", CASES, Map.of("resultId", alternate)), 201));
        String path = CASES + "/" + id;
        jdbc.execute("ALTER TABLE audit_events ADD CONSTRAINT test_reject_case_changes CHECK (case_version = 0) NOT VALID");
        try {
            problem(call("PATCH", path, Map.of("expectedVersion", 0, "status", "IN_REVIEW")), 500, "REQUEST_FAILED");
            problem(call("POST", path + "/notes", Map.of("expectedVersion", 0, "body", "Audit insert fails")), 500, "REQUEST_FAILED");
            assertStatus(read(call("GET", path, null), 200), "OPEN", 0);
            assertEquals(1, count("SELECT count(*) FROM audit_events WHERE case_id=?", id));
            assertEquals(0, count("SELECT count(*) FROM case_notes WHERE case_id=?", id));
        } finally {
            jdbc.execute("ALTER TABLE audit_events DROP CONSTRAINT test_reject_case_changes");
        }
        jdbc.execute("ALTER TABLE case_notes ADD CONSTRAINT test_reject_note CHECK (body <> 'Test failure') NOT VALID");
        try {
            problem(call("POST", path + "/notes", Map.of("expectedVersion", 0, "body", "Test failure")), 500, "REQUEST_FAILED");
            assertStatus(read(call("GET", path, null), 200), "OPEN", 0);
            assertEquals(0, count("SELECT count(*) FROM case_notes WHERE case_id=?", id));
            assertEquals(1, count("SELECT count(*) FROM audit_events WHERE case_id=?", id));
        } finally {
            jdbc.execute("ALTER TABLE case_notes DROP CONSTRAINT test_reject_note");
        }
        assertStatus(patch(path, Map.of("expectedVersion", 0, "status", "IN_REVIEW"), 200), "IN_REVIEW", 1);
        assertEquals(2, count("SELECT count(*) FROM audit_events WHERE case_id=?", id));
        System.out.println("Investigation rollback: forced audit failures rolled back case creation, transition and note; "
                + "forced note failure rolled back parent version; retry committed version 1 and its audit event");
    }

    private List<Map<String, Object>> financialSnapshot() {
        return jdbc.queryForList("""
                SELECT t.id, t.gross_amount, t.reference FROM internal_transactions t JOIN reconciliation_runs r ON t.batch_id=r.internal_batch_id WHERE r.id=?
                UNION ALL
                SELECT t.id, t.gross_amount, t.reference FROM provider_statement_rows t JOIN reconciliation_runs r ON t.batch_id=r.provider_batch_id WHERE r.id=?
                ORDER BY id
                """, run, run);
    }

    private JsonNode result(String reference) throws Exception {
        var items = read(call("GET", "/api/v1/reconciliations/" + run + "/results", null), 200).path("items");
        for (var item : items) {
            if (item.path("reference").asString().equals(reference)) {
                return item;
            }
        }
        throw new AssertionError("Demo result not found.");
    }

    private UUID upload(String type, String file) throws Exception {
        return upload(type, file, false);
    }

    private UUID upload(String type, String file, boolean prependBom) throws Exception {
        String boundary = "settleguard-case-fixture";
        try (var input = Objects.requireNonNull(getClass().getResourceAsStream("/imports/" + file))) {
            String body = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + file
                    + "\"\r\nContent-Type: text/csv\r\n\r\n" + (prependBom ? "\uFEFF" : "")
                    + new String(input.readAllBytes(), StandardCharsets.UTF_8)
                    + "\r\n--" + boundary + "--\r\n";
            var request = HttpRequest.newBuilder(uri("/api/v1/imports/" + type))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            assertTrue(List.of(200, 201).contains(response.statusCode()));
            return id(json.readTree(response.body()));
        }
    }

    private static UUID subject(String jwt) throws Exception {
        return UUID.fromString(SignedJWT.parse(jwt).getJWTClaimsSet().getSubject());
    }

    private HttpResponse<String> call(String method, String path, Object body) throws Exception {
        return send(method, path, body, token);
    }

    private HttpResponse<String> send(String method, String path, Object body, String auth) throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(15));
        if (auth != null) request.header("Authorization", "Bearer " + auth);
        if (body != null) request.header("Content-Type", "application/json");
        return http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private JsonNode patch(String path, Object body, int status) throws Exception {
        return read(call("PATCH", path, body), status);
    }

    private JsonNode read(HttpResponse<String> response, int status) {
        assertEquals(status, response.statusCode(), response.body());
        return json.readTree(response.body());
    }

    private void problem(HttpResponse<String> response, int status, String code) {
        var error = read(response, status);
        assertEquals(status, error.path("status").asInt());
        assertEquals(code, error.path("code").asString());
        assertFalse(error.path("traceId").asString().isBlank());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("application/problem+json"));
    }

    private int count(String sql, UUID id) {
        return jdbc.queryForObject(sql, Integer.class, id);
    }

    private static UUID id(JsonNode data) {
        return UUID.fromString(data.path("id").asString());
    }

    private static void assertStatus(JsonNode detail, String status, long version) {
        assertEquals(status, detail.path("status").asString());
        assertEquals(version, detail.path("version").asLong());
    }
}
