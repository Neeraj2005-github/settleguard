package com.settleguard;

import com.settleguard.auth.AuthenticatedTestApp;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import jakarta.persistence.EntityManagerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SettleGuardApplicationTests {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        String signingKey = AuthenticatedTestApp.newKey();
        registry.add("SETTLEGUARD_JWT_KEY", () -> signingKey);
        String user = requiredEnvironmentVariable("SETTLEGUARD_TEST_DB_USER");
        String password = requiredEnvironmentVariable("SETTLEGUARD_TEST_DB_PASSWORD");
        String portText = System.getenv().getOrDefault("SETTLEGUARD_TEST_DB_PORT", "5432");
        int databasePort = Integer.parseInt(portText);
        if (databasePort < 1 || databasePort > 65535) {
            throw new IllegalStateException("SETTLEGUARD_TEST_DB_PORT must be a TCP port");
        }
        String url = "jdbc:postgresql://127.0.0.1:" + databasePort + "/settleguard_test";
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> user);
        registry.add("spring.datasource.password", () -> password);
        registry.add("spring.flyway.url", () -> url);
        registry.add("spring.flyway.user", () -> user);
        registry.add("spring.flyway.password", () -> password);
    }

    @Test
    void migratesDedicatedPostgreSqlDatabaseAndUsesHibernateValidation() {
        assertEquals("settleguard_test", jdbc.queryForObject("SELECT current_database()", String.class));
        assertTrue(jdbc.queryForObject("SELECT version()", String.class).startsWith("PostgreSQL "));
        assertEquals("validate", entityManagerFactory.getProperties().get("hibernate.hbm2ddl.auto"));

        assertEquals(Map.of(
                "id", "00000000-0000-4000-8000-000000000001",
                "slug", "demo",
                "name", "SettleGuard Demo"),
                jdbc.queryForMap("SELECT id::text AS id, slug, name FROM public.organizations"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM public.flyway_schema_history
                WHERE version = '1' AND success
                """, Integer.class));
        assertEquals(4, jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'public.organizations'::regclass
                  AND conname IN ('pk_organizations', 'uq_organizations_slug',
                                  'ck_organizations_demo_slug', 'ck_organizations_name_nonblank')
                """, Integer.class));
    }

    @Test
    void servesMinimalHealthAndDoesNotExposeOtherActuatorEndpoints() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> health = get(client, "/actuator/health");
            assertEquals(200, health.statusCode());
            assertEquals("{\"status\":\"UP\"}", health.body());
            assertEquals(401, get(client, "/actuator/env").statusCode());
        }
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String requiredEnvironmentVariable(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + name + " for the dedicated PostgreSQL test database");
        }
        return value;
    }
}
