package com.settleguard.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AuthenticationIntegrationTests {
    private final String key = AuthenticatedTestApp.newKey();
    private final String adminPassword = UUID.randomUUID().toString();
    private ConfigurableApplicationContext app;
    private HttpClient http;
    private JdbcTemplate jdbc;
    private JsonMapper json;
    private int port;
    private UUID adminId;

    @BeforeAll
    void start() {
        app = AuthenticatedTestApp.start(key);
        http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        jdbc = app.getBean(JdbcTemplate.class);
        json = app.getBean(JsonMapper.class);
        port = app.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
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
    @Order(1)
    void offlineBootstrapSerializesConcurrentAttemptsAndStoresOnlyABcryptHash() throws Exception {
        assertEquals("settleguard_test", jdbc.queryForObject("SELECT current_database()", String.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE version='4' AND success", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM users WHERE role='ADMIN'", Integer.class),
                "Use a fresh dedicated PostgreSQL test database for bootstrap verification");
        var ds = app.getBean(DataSource.class);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var ready = new CountDownLatch(2);
            var go = new CountDownLatch(1);
            var a = executor.submit(() -> provisionAfterBarrier(ds, ready, go));
            var b = executor.submit(() -> provisionAfterBarrier(ds, ready, go));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
        assertFalse(AdminBootstrap.provision(ds, "another_admin", UUID.randomUUID().toString().toCharArray()));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM users WHERE role='ADMIN'", Integer.class));
        var hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE username='test_admin'", String.class);
        assertTrue(hash != null && hash.startsWith("$2b$12$") && hash.length() == 60);
        assertTrue(Passwords.encoder().matches(adminPassword, hash));
        assertFalse(hash.equals(adminPassword));
        adminId = jdbc.queryForObject("SELECT id FROM users WHERE username='test_admin'", UUID.class);
        assertEquals(200, login("TEST_ADMIN", adminPassword).statusCode());
        System.out.println("Offline bootstrap: two competing attempts created one administrator; duplicate preserved the hash");
    }

    @Test
    @Order(2)
    void administratorManagesOperatorsWithoutMassAssignment() throws Exception {
        String admin = admin();
        var account = operator(admin);
        String user = account.id().toString();
        assertProblem(post("/api/v1/users", admin, Map.of("username", account.username(), "password", account.password())),
                409, "USERNAME_EXISTS");
        assertProblem(post("/api/v1/users", admin, Map.of("username", "fake_admin", "password", account.password(), "role", "ADMIN")),
                400, "INVALID_REQUEST");
        assertProblem(post("/api/v1/users", admin, Map.of("username", "fake_org", "password", account.password(),
                "organizationId", UUID.randomUUID().toString())), 400, "INVALID_REQUEST");
        assertProblem(patch("/api/v1/users/" + adminId, admin, Map.of("active", false)), 409, "USER_NOT_OPERATOR");
        assertProblem(patch("/api/v1/users/" + user, admin, Map.of("active", true)), 400, "INVALID_REQUEST");
        assertProblem(get("/api/v1/users/" + UUID.randomUUID(), admin), 404, "USER_NOT_FOUND");
        var view = body(get("/api/v1/users/" + user, admin), 200);
        assertEquals("OPERATOR", view.path("role").asString());
        assertFalse(view.has("passwordHash"));
        assertFalse(view.has("credentialVersion"));
        assertEquals(1, body(get("/api/v1/users?size=1", admin), 200).path("items").size());
        assertProblem(get("/api/v1/users?size=101", admin), 400, "INVALID_PAGINATION");
        assertProblem(get("/api/v1/users", account.token()), 403, "FORBIDDEN");
        assertProblem(post("/api/v1/users", account.token(), Map.of("username", "other_operator", "password", account.password())),
                403, "FORBIDDEN");
        assertProblem(post("/api/v1/imports/internal", admin, Map.of()), 403, "FORBIDDEN");
        assertProblem(post("/api/v1/investigations", admin, Map.of("resultId", UUID.randomUUID())), 403, "FORBIDDEN");
        assertProblem(get("/api/v1/investigations/" + UUID.randomUUID() + "/audit", admin), 403, "FORBIDDEN");
        assertProblem(get("/api/v1/reports/reconciliations/" + UUID.randomUUID() + ".csv", admin), 403, "FORBIDDEN");
        assertProblem(post("/api/v1/auth/register", account.token(), Map.of()), 403, "FORBIDDEN");
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE users SET role='OWNER' WHERE id=?", account.id()));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("UPDATE users SET organization_id=? WHERE id=?",
                UUID.randomUUID(), account.id()));
    }

    @Test
    @Order(3)
    void rejectsUnsignedMalformedExpiredTamperedWrongKeyAndWrongClaims() throws Exception {
        var account = operator(admin());
        String url = "/api/v1/imports/" + UUID.randomUUID();
        assertProblem(get(url, null), 401, "UNAUTHENTICATED");
        assertProblem(get(url, "invalid.jwt"), 401, "UNAUTHENTICATED");
        String valid = account.token();
        int startOfSignature = valid.lastIndexOf('.') + 1;
        String tampered = valid.substring(0, startOfSignature)
                + (valid.charAt(startOfSignature) == 'A' ? 'B' : 'A') + valid.substring(startOfSignature + 1);
        assertProblem(get(url, tampered), 401, "UNAUTHENTICATED");
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        var unsigned = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8))
                + "." + valid.split("\\.")[1] + ".";
        assertProblem(get(url, unsigned), 401, "UNAUTHENTICATED");
        assertProblem(get(url, signed(AuthenticatedTestApp.newKey(), account, "settleguard", "settleguard-api",
                AccountPrincipal.DEMO_ORGANIZATION, now, now.plusSeconds(900))), 401, "UNAUTHENTICATED");
        assertProblem(get(url, signed(key, account, "settleguard", "settleguard-api",
                AccountPrincipal.DEMO_ORGANIZATION, now.minusSeconds(960), now.minusSeconds(60))), 401, "UNAUTHENTICATED");
        assertProblem(get(url, signed(key, account, "bad-issuer", "settleguard-api",
                AccountPrincipal.DEMO_ORGANIZATION, now, now.plusSeconds(900))), 401, "UNAUTHENTICATED");
        assertProblem(get(url, signed(key, account, "settleguard", "bad-audience",
                AccountPrincipal.DEMO_ORGANIZATION, now, now.plusSeconds(900))), 401, "UNAUTHENTICATED");
        assertProblem(get(url, signed(key, account, "settleguard", "settleguard-api", UUID.randomUUID(),
                now, now.plusSeconds(900))), 401, "UNAUTHENTICATED");
        assertProblem(get(url, signed(key, account, "settleguard", "settleguard-api", AccountPrincipal.DEMO_ORGANIZATION,
                now.plusSeconds(61), now.plusSeconds(900))), 401, "UNAUTHENTICATED");
        assertProblem(get(url, signed(key, account, "settleguard", "settleguard-api", AccountPrincipal.DEMO_ORGANIZATION,
                now, now.plusSeconds(901))), 401, "UNAUTHENTICATED");
        assertProblem(get(url, valid), 404, "BATCH_NOT_FOUND");
    }

    @Test
    @Order(4)
    void provisionedOperatorRunsTheAuthenticatedSignatureDemo() throws Exception {
        var account = operator(admin());
        String bearer = account.token();
        var internal = uploadFixture(bearer, "internal", "internal-payments.csv");
        var provider = uploadFixture(bearer, "provider", "provider-settlements.csv");
        var args = Map.of("internalBatchId", internal.path("id").asString(),
                "providerBatchId", provider.path("id").asString(),
                "windowStart", "2026-12-14T00:00:00Z", "windowEnd", "2026-12-15T00:00:00Z");
        var run = body(post("/api/v1/reconciliations", bearer, args), 201);
        String path = "/api/v1/reconciliations/" + run.path("id").asString();
        assertEquals(run, body(get(path, bearer), 200));
        var results = body(get(path + "/results?size=4", bearer), 200).path("items");
        assertEquals(4, results.size());
        assertEquals("MATCHED", results.get(0).path("category").asString());
        assertEquals("AMOUNT_MISMATCH", results.get(1).path("category").asString());
        assertEquals("-100.00", results.get(1).path("amountDelta").asString());
        assertEquals("MISSING_EXTERNAL", results.get(2).path("category").asString());
        assertEquals("DUPLICATE_REFERENCE", results.get(3).path("category").asString());
        assertEquals(2, results.get(3).path("providerCandidates").size());
        assertEquals(1, body(get(path + "/results?category=AMOUNT_MISMATCH", bearer), 200)
                .path("totalElements").asInt());
        assertEquals(run, body(post("/api/v1/reconciliations", bearer, args), 200));
        assertProblem(get("/api/v1/users", bearer), 403, "FORBIDDEN");
        assertProblem(get(path, null), 401, "UNAUTHENTICATED");
        assertProblem(get(path, "bad.token"), 401, "UNAUTHENTICATED");
        System.out.println("Authenticated signature demo: ADMIN provisioned OPERATOR; uploads 201/201; run 201, "
                + "summary and filter 200, same run on replay 200, unauthorized access 401/403");
    }

    @Test
    @Order(5)
    void changePasswordAndDeactivationInvalidatePreviouslyIssuedTokens() throws Exception {
        String admin = admin();
        var operator = operator(admin);
        String replacement = UUID.randomUUID().toString();
        assertProblem(post("/api/v1/auth/password", operator.token(), Map.of("currentPassword", replacement, "newPassword",
                UUID.randomUUID().toString())), 409, "CURRENT_PASSWORD_INVALID");
        assertProblem(post("/api/v1/auth/password", operator.token(), Map.of("currentPassword", operator.password(), "newPassword",
                operator.password())), 400, "INVALID_REQUEST");
        assertEquals(204, post("/api/v1/auth/password", operator.token(),
                Map.of("currentPassword", operator.password(), "newPassword", replacement)).statusCode());
        assertProblem(get("/api/v1/imports/" + UUID.randomUUID(), operator.token()), 401, "UNAUTHENTICATED");
        assertProblem(login(operator.username(), operator.password()), 401, "INVALID_CREDENTIALS");
        String newer = body(login(operator.username(), replacement), 200).path("accessToken").asString();
        var deactivated = body(patch("/api/v1/users/" + operator.id(), admin, Map.of("active", false)), 200);
        assertFalse(deactivated.path("active").asBoolean());
        assertEquals(deactivated, body(patch("/api/v1/users/" + operator.id(), admin, Map.of("active", false)), 200));
        assertProblem(get("/api/v1/imports/" + UUID.randomUUID(), newer), 401, "UNAUTHENTICATED");
        assertProblem(login(operator.username(), replacement), 401, "INVALID_CREDENTIALS");
        assertProblem(login("unknown_operator", replacement), 401, "INVALID_CREDENTIALS");
        assertEquals(2L, jdbc.queryForObject("SELECT credential_version FROM users WHERE id=?", Long.class, operator.id()));
    }

    @Test
    @Order(7)
    void loginResponseIsMinimalAndFailureMessagesDoNotEnumerateUsers() throws Exception {
        var wrongMedia = send(request("/api/v1/auth/login", null).header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("invalid")).build());
        assertEquals("Use an application/json request.",
                assertProblem(wrongMedia, 415, "UNSUPPORTED_MEDIA_TYPE").path("detail").asString());
        var response = login("test_admin", adminPassword);
        var payload = body(response, 200);
        assertEquals(3, payload.size());
        assertEquals("Bearer", payload.path("tokenType").asString());
        assertEquals(900, payload.path("expiresIn").asInt());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertTrue(response.headers().firstValue("Set-Cookie").isEmpty());
        String wrongPassword = UUID.randomUUID().toString();
        var incorrect = assertProblem(login("test_admin", wrongPassword), 401, "INVALID_CREDENTIALS");
        var unknown = assertProblem(login("unknown_admin", wrongPassword), 401, "INVALID_CREDENTIALS");
        assertEquals(incorrect.path("detail"), unknown.path("detail"));
    }

    @Test
    @Order(8)
    void rateLimitsAfterFiveFailuresAndDoesNotExposeActuator() throws Exception {
        var response = login("unknown_admin", UUID.randomUUID().toString());
        assertProblem(response, 429, "LOGIN_THROTTLED");
        assertEquals("60", response.headers().firstValue("Retry-After").orElseThrow());
        assertEquals(200, get("/actuator/health", null).statusCode());
        assertProblem(get("/actuator/env", null), 401, "UNAUTHENTICATED");
    }

    @Test
    @Order(9)
    void corsPreflightAllowsOnlyTheConfiguredOrigin() throws Exception {
        var allowed = preflight("http://localhost:5174");
        assertEquals(200, allowed.statusCode());
        assertEquals("http://localhost:5174", allowed.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
        assertTrue(allowed.headers().firstValue("Access-Control-Allow-Credentials").isEmpty());
        var rejected = preflight("http://localhost:5173");
        assertProblem(rejected, 403, "ORIGIN_FORBIDDEN");
        assertTrue(rejected.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
    }

    private boolean provisionAfterBarrier(DataSource ds, CountDownLatch ready, CountDownLatch go) throws Exception {
        ready.countDown();
        assertTrue(go.await(5, TimeUnit.SECONDS));
        char[] secret = adminPassword.toCharArray();
        try {
            return AdminBootstrap.provision(ds, "TEST_ADMIN", secret);
        } finally {
            java.util.Arrays.fill(secret, '\0');
        }
    }

    @Test
    @Order(6)
    void authenticatedProfilesAndAssignmentDirectoryRespectScopeAndRoles() throws Exception {
        String administrator = admin();
        var operator = operator(administrator);
        var inactive = operator(administrator);
        String bearer = body(login(operator.username(), operator.password()), 200).path("accessToken").asString();
        assertEquals(200, patch("/api/v1/users/" + inactive.id(), administrator, Map.of("active", false)).statusCode());
        var adminProfile = body(get("/api/v1/auth/me", administrator), 200);
        var profile = body(get("/api/v1/auth/me", bearer), 200);
        assertEquals("ADMIN", adminProfile.path("role").asString());
        assertEquals("OPERATOR", profile.path("role").asString());
        assertEquals(operator.username(), profile.path("username").asString());
        assertEquals(operator.id().toString(), profile.path("id").asString());
        assertEquals(AccountPrincipal.DEMO_ORGANIZATION.toString(), profile.path("organizationId").asString());
        assertEquals(Set.of("id", "username", "role", "organizationId"), Set.copyOf(profile.propertyNames()));
        assertProblem(get("/api/v1/auth/me", null), 401, "UNAUTHENTICATED");
        assertProblem(get("/api/v1/investigations/assignees", administrator), 403, "FORBIDDEN");
        for (String path : List.of("imports", "reconciliations", "investigations")) {
            assertProblem(get("/api/v1/" + path, administrator), 403, "FORBIDDEN");
        }
        var directory = body(get("/api/v1/investigations/assignees?size=100", bearer), 200).path("items");
        assertTrue(directory.toString().contains(operator.id().toString()));
        assertFalse(directory.toString().contains(inactive.id().toString()));
        assertFalse(directory.toString().contains(adminId.toString()));
        directory.forEach(item -> assertEquals(Set.of("id", "username"), Set.copyOf(item.propertyNames())));
    }

    private static String signed(String key, Operator operator, String issuer, String audience, UUID org,
                                 Instant issued, Instant expires) {
        var encoder = new NimbusJwtEncoder(new ImmutableSecret<>(
                new SecretKeySpec(Base64.getDecoder().decode(key), "HmacSHA256")));
        var claims = JwtClaimsSet.builder().issuer(issuer).audience(java.util.List.of(audience))
                .subject(operator.id().toString()).claim("organizationId", org.toString())
                .claim("credentialVersion", 0).issuedAt(issued).expiresAt(expires).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private String admin() throws Exception {
        return body(login("test_admin", adminPassword), 200).path("accessToken").asString();
    }

    private Operator operator(String admin) throws Exception {
        String username = "test_" + UUID.randomUUID().toString().replace("-", "");
        String password = UUID.randomUUID().toString();
        var response = post("/api/v1/users", admin, Map.of("username", username, "password", password));
        var data = body(response, 201);
        UUID id = UUID.fromString(data.path("id").asString());
        assertEquals("/api/v1/users/" + id, response.headers().firstValue("Location").orElseThrow());
        return new Operator(id, username, password, body(login(username, password), 200).path("accessToken").asString());
    }

    private HttpResponse<String> login(String username, String password) throws Exception {
        return post("/api/v1/auth/login", null, Map.of("username", username, "password", password));
    }

    private JsonNode uploadFixture(String token, String source, String filename) throws Exception {
        try (var csv = java.util.Objects.requireNonNull(getClass().getResourceAsStream("/imports/" + filename))) {
            // Use the approved BOM form to give this scenario its own upload identity.
            String content = "\uFEFF" + new String(csv.readAllBytes(), StandardCharsets.UTF_8);
            String boundary = "settleguard-auth-demo";
            String multipart = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                    + filename + "\"\r\nContent-Type: text/csv\r\n\r\n" + content + "\r\n--" + boundary + "--\r\n";
            var response = send(request("/api/v1/imports/" + source, token)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofString(multipart)).build());
            return body(response, 201);
        }
    }

    private HttpResponse<String> preflight(String origin) throws Exception {
        return send(request("/api/v1/users", null).header("Origin", origin)
                .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "Authorization")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build());
    }

    private HttpResponse<String> patch(String path, String token, Map<String, ?> payload) throws Exception {
        return send(request(path, token).header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build());
    }

    private HttpResponse<String> post(String path, String token, Map<String, ?> payload) throws Exception {
        return send(request(path, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build());
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        return send(request(path, token).GET().build());
    }

    private HttpRequest.Builder request(String path, String token) {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10));
        return token == null ? builder : builder.header("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(HttpRequest request) throws Exception {
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode assertProblem(HttpResponse<String> response, int status, String code) {
        var data = body(response, status);
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("application/problem+json"));
        assertEquals(code, data.path("code").asString());
        assertFalse(data.path("traceId").asString().isBlank());
        return data;
    }

    private JsonNode body(HttpResponse<String> response, int status) {
        assertEquals(status, response.statusCode());
        return json.readTree(response.body());
    }

    private record Operator(UUID id, String username, String password, String token) {
        @Override
        public String toString() {
            return "Operator[test credentials redacted]";
        }
    }
}
