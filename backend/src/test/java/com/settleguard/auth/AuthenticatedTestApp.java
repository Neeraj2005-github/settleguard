package com.settleguard.auth;

import com.settleguard.SettleGuardApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

public final class AuthenticatedTestApp {
    private AuthenticatedTestApp() {
    }

    public static String newKey() {
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        return Base64.getEncoder().encodeToString(secret);
    }

    public static ConfigurableApplicationContext start(String key) {
        int port = Integer.parseInt(System.getenv().getOrDefault("SETTLEGUARD_TEST_DB_PORT", "5432"));
        if (port < 1 || port > 65535) {
            throw new IllegalStateException("SETTLEGUARD_TEST_DB_PORT must be a port");
        }
        String url = "jdbc:postgresql://127.0.0.1:" + port + "/settleguard_test";
        String user = required("SETTLEGUARD_TEST_DB_USER");
        String password = required("SETTLEGUARD_TEST_DB_PASSWORD");
        var properties = Map.<String, Object>of("server.port", 0, "server.address", "127.0.0.1",
                "spring.datasource.url", url, "spring.datasource.username", user, "spring.datasource.password", password,
                "spring.flyway.url", url, "spring.flyway.user", user, "spring.flyway.password", password,
                "SETTLEGUARD_JWT_KEY", key, "SETTLEGUARD_CORS_ORIGINS", "http://localhost:5174");
        return new SpringApplicationBuilder(SettleGuardApplication.class)
                .initializers(env -> env.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("isolated-postgres-test", properties))).run();
    }

    public static String operatorToken(ConfigurableApplicationContext app, HttpClient http) throws Exception {
        String username = "regression_" + UUID.randomUUID().toString().replace("-", "");
        String password = UUID.randomUUID().toString();
        app.getBean(JdbcTemplate.class).update("""
                INSERT INTO users (id, organization_id, username, password_hash, role)
                VALUES (?, ?, ?, ?, 'OPERATOR')
                """, UUID.randomUUID(), AccountPrincipal.DEMO_ORGANIZATION, username, Passwords.encoder().encode(password));
        int port = app.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
        var response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/login"))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(app.getBean(JsonMapper.class)
                        .writeValueAsString(Map.of("username", username, "password", password))))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return app.getBean(JsonMapper.class).readTree(response.body()).path("accessToken").asString();
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Test database environment is required: " + name);
        }
        return value;
    }
}
