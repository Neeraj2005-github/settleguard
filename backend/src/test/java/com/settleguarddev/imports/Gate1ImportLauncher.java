package com.settleguarddev.imports;

import com.settleguard.SettleGuardApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

public final class Gate1ImportLauncher {
    private Gate1ImportLauncher() {
    }

    public static void main(String[] args) {
        start(port("SETTLEGUARD_GATE1_PORT", 8081), port("SETTLEGUARD_TEST_DB_PORT", 5432),
                required("SETTLEGUARD_TEST_DB_USER"), required("SETTLEGUARD_TEST_DB_PASSWORD"),
                required("SETTLEGUARD_GATE1_TOKEN"));
    }

    static ConfigurableApplicationContext start(int httpPort, int databasePort, String user,
                                                 String password, String token) {
        if (!token.matches("[a-fA-F0-9]{64}")) {
            throw new IllegalStateException("SETTLEGUARD_GATE1_TOKEN must encode 32 random bytes as hex");
        }
        String url = "jdbc:postgresql://127.0.0.1:" + databasePort + "/settleguard_test";
        var local = Map.<String, Object>of(
                "server.address", "127.0.0.1",
                "server.port", httpPort,
                "spring.datasource.url", url,
                "spring.datasource.username", user,
                "spring.datasource.password", password,
                "spring.flyway.url", url,
                "spring.flyway.user", user,
                "spring.flyway.password", password,
                "settleguard.gate1.token", token);
        return new SpringApplicationBuilder(SettleGuardApplication.class, Gate1ImportConfiguration.class)
                .initializers(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new MapPropertySource("gate1-loopback-only", local)))
                .run();
    }

    static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Set " + name + " before starting the Gate 1 launcher");
        }
        return value;
    }

    static int port(String name, int defaultPort) {
        String value = System.getenv(name);
        int port = value == null ? defaultPort : Integer.parseInt(value);
        if (port < 1 || port > 65535) {
            throw new IllegalStateException(name + " must be a valid TCP port");
        }
        return port;
    }
}
