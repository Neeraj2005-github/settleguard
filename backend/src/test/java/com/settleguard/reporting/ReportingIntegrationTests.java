package com.settleguard.reporting;

import com.settleguard.auth.AuthenticatedTestApp;
import com.settleguard.auth.AccountPrincipal;
import com.settleguard.imports.ImportService;
import com.settleguard.reconciliation.ReconciliationFailure;
import com.settleguard.reconciliation.ReconciliationService;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static com.settleguard.reporting.ReconciliationCsvTests.DOWNLOAD;
import static com.settleguard.reporting.ReconciliationCsvTests.HEADER;
import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReportingIntegrationTests {
    private static final String WINDOW_START = "2026-12-14T00:00:00Z";
    private static final String WINDOW_END = "2026-12-15T00:00:00Z";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private ConfigurableApplicationContext app;
    private JsonMapper json;
    private JdbcTemplate jdbc;
    private int port;
    private String token;
    private UUID internal;
    private UUID provider;
    private UUID run;

    @BeforeAll
    void start() throws Exception {
        app = AuthenticatedTestApp.start(AuthenticatedTestApp.newKey());
        json = app.getBean(JsonMapper.class);
        jdbc = app.getBean(JdbcTemplate.class);
        assertEquals("settleguard_test", jdbc.queryForObject("SELECT current_database()", String.class));
        port = app.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
        token = AuthenticatedTestApp.operatorToken(app, http);
        internal = upload("internal", fixture("internal-payments.csv"));
        provider = upload("provider", fixture("provider-settlements.csv"));
        run = run(internal, provider, WINDOW_START, WINDOW_END);
    }

    @AfterAll
    void stop() {
        if (app != null) {
            app.close();
        }
        http.close();
    }

    @Test
    void downloadsTheFourSignatureResultsWithoutMutatingSourceRunResultsOrInvestigation() throws Exception {
        assertEquals("UP", json(get("/actuator/health", null), 200).path("status").asString());
        assertEquals(4, json(get(runPath(run), token), 200).path("totalReferences").asInt());
        var findings = json(get(runPath(run) + "/results", token), 200).path("items");
        var duplicates = findings.get(3).path("providerCandidates");
        assertEquals(2, duplicates.size());
        assertNotEquals(duplicates.get(0).path("id"), duplicates.get(1).path("id"));
        assertEquals(4, duplicates.get(0).path("rowNumber").asInt());
        assertEquals(5, duplicates.get(1).path("rowNumber").asInt());
        assertEquals(0, findings.get(2).path("providerCandidates").size());

        var opened = json(post("/api/v1/investigations", Map.of("resultId", findings.get(1).path("id").asString())), 201);
        UUID caseId = UUID.fromString(opened.path("id").asString());
        json(post("/api/v1/investigations/" + caseId + "/notes",
                Map.of("expectedVersion", 0, "body", "Synthetic export verification")), 201);
        var before = snapshot(caseId);

        var downloaded = get(reportPath(run), token);
        assertDownload(downloaded, run);
        String content = new String(downloaded.body(), StandardCharsets.UTF_8);
        assertEquals(HEADER + "\r\n"
                + "1,PAY101,MATCHED,EXACT_AGREEMENT,1000.00,1000.00,0.00,SETTLED,SETTLED\r\n"
                + "2,PAY102,AMOUNT_MISMATCH,GROSS_AMOUNT_DIFFERS,2500.00,2400.00,-100.00,SETTLED,SETTLED\r\n"
                + "3,PAY103,MISSING_EXTERNAL,NO_PROVIDER_IN_WINDOW,,,,,\r\n"
                + "4,PAY104,DUPLICATE_REFERENCE,DUPLICATE_EXTERNAL_REFERENCE,,,,,\r\n", content);
        assertMatchesDatabase(run, content);
        assertArrayEquals(downloaded.body(), get(reportPath(run), token).body());
        assertEquals(before, snapshot(caseId));
        assertEquals(findings, json(get(runPath(run) + "/results", token), 200).path("items"));
        assertProblem(get(reportPath(run), null), 401, "UNAUTHENTICATED");
        System.out.println("Signature report: imports and run 201, summary and both exports 200, anonymous 401; "
                + "four CSV rows, PAY102 -100.00 INR, two PAY104 provider candidates in JSON, identical replay");
    }

    @Test
    void exportsAllOrdinalsBeyondTheJsonPageLimitsIncludingAmbiguousEvidence() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        var internalCsv = new StringBuilder("reference,gross_amount,currency,payment_status,occurred_at\n");
        var providerCsv = new StringBuilder("reference,gross_amount,currency,provider_status,settled_at\n");
        for (int number = 300; number >= 1; number--) {
            String reference = "R" + String.format(Locale.ROOT, "%03d", number) + suffix;
            append(internalCsv, reference, "100.00", "CAPTURED");
            append(providerCsv, reference, "99.00", "SETTLED");
        }
        for (int duplicate = 0; duplicate < 2; duplicate++) {
            append(internalCsv, "Z" + suffix, "1.00", "CAPTURED");
            append(providerCsv, "Z" + suffix, "1.00", "SETTLED");
        }
        UUID large = run(upload("internal", internalCsv.toString()), upload("provider", providerCsv.toString()),
                WINDOW_START, WINDOW_END);
        var firstPage = json(get(runPath(large) + "/results", token), 200);
        assertEquals(25, firstPage.path("items").size());
        assertEquals(301, firstPage.path("totalElements").asInt());
        var ambiguous = json(get(runPath(large) + "/results?category=AMBIGUOUS", token), 200).path("items").get(0);
        assertEquals(2, ambiguous.path("internalCandidates").size());
        assertEquals(2, ambiguous.path("providerCandidates").size());
        var response = get(reportPath(large), token);
        assertDownload(response, large);
        String content = new String(response.body(), StandardCharsets.UTF_8);
        assertMatchesDatabase(large, content);
        try (var parsed = CSVParser.parse(content, DOWNLOAD)) {
            var rows = parsed.getRecords();
            assertEquals(301, rows.size());
            for (int index = 0; index < 300; index++) {
                assertEquals(index + 1, Integer.parseInt(rows.get(index).get("ordinal")));
                assertEquals("R" + String.format(Locale.ROOT, "%03d", index + 1) + suffix, rows.get(index).get("reference"));
            }
            var last = rows.getLast();
            assertEquals(List.of("301", "Z" + suffix, "AMBIGUOUS", "MULTIPLE_CANDIDATES_BOTH", "", "", "", "", ""), last.toList());
        }
        System.out.println("Large report HTTP 200: all 301 results in ordinal order; JSON default page returned 25");
    }

    @Test
    void returnsAHeaderOnlyForAnEmptyCompletedRun() throws Exception {
        UUID empty = run(internal, provider, "2026-12-15T00:00:00Z", "2026-12-16T00:00:00Z");
        var response = get(reportPath(empty), token);
        assertDownload(response, empty);
        assertEquals(HEADER + "\r\n", new String(response.body(), StandardCharsets.UTF_8));
    }

    @Test
    void hidesUnavailableRunsAndRejectsClientOwnershipAndFilters() throws Exception {
        UUID unfinished = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO reconciliation_runs(id, organization_id, internal_batch_id, provider_batch_id,
                    window_start, window_end, rule_version, internal_rows, provider_rows)
                SELECT ?, organization_id, internal_batch_id, provider_batch_id,
                    window_start - interval '2 days', window_end - interval '2 days', rule_version, 0, 0
                FROM reconciliation_runs WHERE id = ?
                """, unfinished, run);
        try {
            assertProblem(get(reportPath(unfinished), token), 404, "RUN_NOT_FOUND");
        } finally {
            jdbc.update("DELETE FROM reconciliation_runs WHERE id = ? AND completed_at IS NULL", unfinished);
        }
        UUID foreignOrganization = UUID.randomUUID();
        assertProblem(get(reportPath(UUID.randomUUID()), token), 404, "RUN_NOT_FOUND");
        assertProblem(get(reportPath(run) + "?organizationId=" + foreignOrganization, token), 400, "INVALID_REQUEST");
        assertProblem(get(reportPath(run) + "?category=MATCHED", token), 400, "INVALID_REQUEST");
        assertProblem(get("/api/v1/reports/reconciliations/1-1-1-1-1.csv", token), 400, "INVALID_RUN_ID");
        assertProblem(get(reportPath(run), "invalid-bearer"), 401, "UNAUTHENTICATED");
        var spoofedHeader = request(reportPath(run), token).header("X-Organization-Id", foreignOrganization.toString());
        var spoofed = http.send(spoofedHeader.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertDownload(spoofed, run);
        assertArrayEquals(get(reportPath(run), token).body(), spoofed.body());
        var failure = assertThrows(ReconciliationFailure.class,
                () -> app.getBean(ReconciliationService.class).reportRows(foreignOrganization, run));
        assertEquals(ReconciliationFailure.Code.RUN_NOT_FOUND, failure.code());
    }

    @Test
    void discoversScopedImportsAndCompletedRunsWithDeterministicDatabasePages() throws Exception {
        var importsPath = "/api/v1/imports?sourceType=INTERNAL&size=1";
        assertDatabaseOrder(importsPath, jdbc.queryForList("""
                SELECT id FROM import_batches WHERE organization_id=? AND source_type='INTERNAL'
                ORDER BY created_at DESC, id DESC
                """, UUID.class, AccountPrincipal.DEMO_ORGANIZATION));
        assertEquals("INTERNAL", json(get(importsPath, token), 200).path("items").get(0).path("sourceType").asString());
        assertDatabaseOrder("/api/v1/reconciliations?size=1", jdbc.queryForList("""
                SELECT id FROM reconciliation_runs WHERE organization_id=? AND completed_at IS NOT NULL
                ORDER BY completed_at DESC, id DESC
                """, UUID.class, AccountPrincipal.DEMO_ORGANIZATION));
        assertProblem(get("/api/v1/imports?sourceType=unsupported", token), 400, "INVALID_SOURCE_TYPE");
        assertProblem(get("/api/v1/reconciliations?size=101", token), 400, "INVALID_PAGINATION");
        assertProblem(get("/api/v1/imports?organizationId=" + UUID.randomUUID(), token), 400, "INVALID_PAGINATION");
        assertEquals(0, json(get("/api/v1/imports?page=2147483647", token), 200).path("items").size());
        UUID foreign = UUID.randomUUID();
        var page = PageRequest.of(0, 25);
        assertEquals(0, app.getBean(ImportService.class).list(foreign, null, page).totalElements());
        assertEquals(0, app.getBean(ReconciliationService.class).list(foreign, page).totalElements());
    }

    @Test
    void discoversCasesAndIncludesScopedEvidenceOnlyWhenRequested() throws Exception {
        var results = json(get(runPath(run) + "/results", token), 200).path("items");
        var resultId = results.get(3).path("id").asString();
        var response = post("/api/v1/investigations", Map.of("resultId", resultId));
        var opened = json(response, response.statusCode());
        assertTrue(response.statusCode() == 200 || response.statusCode() == 201);
        String id = opened.path("id").asString();
        var result = json(get("/api/v1/investigations/" + id + "?includeEvidence=true", token), 200).path("finding");
        assertEquals(run.toString(), result.path("runId").asString());
        assertEquals(2, result.path("result").path("providerCandidates").size());
        assertFalse(result.path("result").path("explanation").asString().isBlank());
        assertEquals(opened, json(get("/api/v1/investigations/" + id, token), 200));
        assertDatabaseOrder("/api/v1/investigations?status=OPEN&size=1", jdbc.queryForList("""
                SELECT id FROM investigation_cases WHERE organization_id=? AND status='OPEN' ORDER BY updated_at DESC, id DESC
                """, UUID.class, AccountPrincipal.DEMO_ORGANIZATION));
        var listed = json(get("/api/v1/investigations?status=OPEN&size=1", token), 200).path("items").get(0);
        assertEquals("PAY104", listed.path("reference").asString());
        assertFalse(listed.has("finding"));
        assertProblem(get("/api/v1/investigations?status=unsupported", token), 400, "INVALID_CASE_STATUS");
        assertProblem(get("/api/v1/investigations?page=1&page=2", token), 400, "INVALID_PAGINATION");
    }

    private void assertDatabaseOrder(String path, List<UUID> ordered) throws Exception {
        assertFalse(ordered.isEmpty());
        for (int page = 0; page < Math.min(2, ordered.size()); page++) {
            var result = json(get(path + "&page=" + page, token), 200);
            assertEquals(ordered.size(), result.path("totalElements").asInt());
            assertEquals(1, result.path("items").size());
            assertEquals(ordered.get(page).toString(), result.path("items").get(0).path("id").asString());
        }
    }

    private List<List<String>> snapshot(UUID caseId) {
        return List.of(
                jdbc.queryForList("SELECT to_jsonb(r)::text FROM reconciliation_runs r WHERE id=?", String.class, run),
                jdbc.queryForList("SELECT to_jsonb(r)::text FROM reconciliation_results r WHERE run_id=? ORDER BY ordinal", String.class, run),
                jdbc.queryForList("SELECT to_jsonb(r)::text FROM internal_transactions r WHERE batch_id=? ORDER BY source_row_number", String.class, internal),
                jdbc.queryForList("SELECT to_jsonb(r)::text FROM provider_statement_rows r WHERE batch_id=? ORDER BY source_row_number", String.class, provider),
                jdbc.queryForList("SELECT to_jsonb(c)::text FROM investigation_cases c WHERE id=?", String.class, caseId),
                jdbc.queryForList("SELECT to_jsonb(n)::text FROM case_notes n WHERE case_id=? ORDER BY id", String.class, caseId),
                jdbc.queryForList("SELECT to_jsonb(a)::text FROM audit_events a WHERE case_id=? ORDER BY case_version", String.class, caseId));
    }

    private void assertMatchesDatabase(UUID runId, String content) throws Exception {
        var stored = jdbc.query("""
                SELECT ordinal, reference, category, rule_code, COALESCE(expected_amount::text, ''),
                    COALESCE(actual_amount::text, ''), COALESCE(amount_delta::text, ''),
                    COALESCE(evidence_json ->> 'expectedStatus', ''), COALESCE(evidence_json ->> 'actualStatus', '')
                FROM reconciliation_results WHERE run_id = ? ORDER BY ordinal
                """, (result, row) -> List.of(result.getString(1), result.getString(2), result.getString(3),
                result.getString(4), result.getString(5), result.getString(6), result.getString(7),
                result.getString(8), result.getString(9)), runId);
        try (var parsed = CSVParser.parse(content, DOWNLOAD)) {
            assertEquals(List.of(HEADER.split(",")), parsed.getHeaderNames());
            assertEquals(stored, parsed.stream().map(record -> record.toList()).toList());
        }
    }

    private static void assertDownload(HttpResponse<byte[]> response, UUID runId) {
        assertEquals(200, response.statusCode(), () -> new String(response.body(), StandardCharsets.UTF_8));
        var headers = response.headers();
        assertEquals(new MediaType("text", "csv", StandardCharsets.UTF_8),
                MediaType.parseMediaType(headers.firstValue("Content-Type").orElseThrow()));
        var attachment = ContentDisposition.parse(headers.firstValue("Content-Disposition").orElseThrow());
        assertEquals("attachment", attachment.getType());
        assertEquals("reconciliation-" + runId + ".csv", attachment.getFilename());
        assertTrue(headers.firstValue("Cache-Control").orElseThrow().contains("no-store"));
        assertEquals("nosniff", headers.firstValue("X-Content-Type-Options").orElseThrow());
    }

    private void assertProblem(HttpResponse<byte[]> response, int status, String code) throws Exception {
        assertEquals(code, json(response, status).path("code").asString());
        assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElseThrow());
        assertTrue(response.headers().firstValue("Content-Disposition").isEmpty());
    }

    private UUID upload(String side, String csv) throws Exception {
        String boundary = UUID.randomUUID().toString();
        String body = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"synthetic.csv\""
                + "\r\nContent-Type: text/csv\r\n\r\n" + csv + "\r\n--" + boundary + "--\r\n";
        var request = request("/api/v1/imports/" + side, token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return UUID.fromString(json(http.send(request, HttpResponse.BodyHandlers.ofByteArray()), 201).path("id").asString());
    }

    private static String fixture(String name) throws Exception {
        try (var input = ReportingIntegrationTests.class.getResourceAsStream("/imports/" + name)) {
            String csv = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            String fingerprintPadding = UUID.randomUUID().toString().replace("-", "").chars()
                    .mapToObj(digit -> "\t".repeat(Character.digit(digit, 16)) + " ").reduce("", String::concat);
            return csv.replaceFirst("\nPAY101", "\n" + fingerprintPadding + "PAY101");
        }
    }

    private static void append(StringBuilder csv, String reference, String amount, String status) {
        csv.append(reference).append(',').append(amount).append(",INR,").append(status)
                .append(',').append(WINDOW_START).append('\n');
    }

    private UUID run(UUID internalId, UUID providerId, String start, String end) throws Exception {
        return UUID.fromString(json(post("/api/v1/reconciliations", Map.of("internalBatchId", internalId,
                "providerBatchId", providerId, "windowStart", start, "windowEnd", end)), 201).path("id").asString());
    }

    private HttpResponse<byte[]> post(String path, Map<String, ?> body) throws Exception {
        return http.send(request(path, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> get(String path, String bearer) throws Exception {
        return http.send(request(path, bearer).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpRequest.Builder request(String path, String bearer) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(30));
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        return request;
    }

    private JsonNode json(HttpResponse<byte[]> response, int status) throws Exception {
        assertEquals(status, response.statusCode(), () -> new String(response.body(), StandardCharsets.UTF_8));
        return json.readTree(response.body());
    }

    private static String runPath(UUID id) {
        return "/api/v1/reconciliations/" + id;
    }

    private static String reportPath(UUID id) {
        return "/api/v1/reports/reconciliations/" + id + ".csv";
    }
}
