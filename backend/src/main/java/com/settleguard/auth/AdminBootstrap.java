package com.settleguard.auth;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.UUID;

public final class AdminBootstrap {
    private AdminBootstrap() {
    }

    /** Offline entry point, invoked before the web application starts. */
    public static void command(String username) {
        var console = System.console();
        if (console == null) {
            throw new IllegalStateException("Administrator bootstrap requires an interactive console.");
        }
        char[] password = console.readPassword("Password for initial administrator: ");
        if (password == null) {
            throw new IllegalStateException("Administrator bootstrap cancelled.");
        }
        try {
            Passwords.username(username);
            Passwords.require(new String(password));
            String port = System.getenv().getOrDefault("SETTLEGUARD_DB_PORT", "5432");
            int number = Integer.parseInt(port);
            if (number < 1 || number > 65535) {
                throw new IllegalArgumentException("Invalid local database port.");
            }
            var dataSource = new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:" + number + "/settleguard",
                    required("SETTLEGUARD_DB_USER"), required("SETTLEGUARD_DB_PASSWORD"));
            Flyway.configure().dataSource(dataSource).cleanDisabled(true).load().migrate();
            System.out.println(provision(dataSource, username, password)
                    ? "Initial administrator created." : "An administrator already exists. Credentials were unchanged.");
        } catch (SQLException e) {
            throw new IllegalStateException("Administrator bootstrap could not complete.");
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    public static boolean provision(DataSource dataSource, String username, char[] password) throws SQLException {
        String normalized = Passwords.username(username);
        String plaintext = new String(password);
        Passwords.require(plaintext);
        String hash = Passwords.encoder().encode(plaintext);
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(java.sql.Connection.TRANSACTION_READ_COMMITTED);
            try (var lock = connection.prepareStatement("SELECT id FROM organizations WHERE slug='demo' FOR UPDATE");
                 var insert = connection.prepareStatement("""
                         INSERT INTO users (id, organization_id, username, password_hash, role)
                         SELECT ?, ?, ?, ?, 'ADMIN' WHERE NOT EXISTS (
                             SELECT 1 FROM users WHERE organization_id = ? AND role = 'ADMIN'
                         )
                         """)) {
                UUID org;
                try (var row = lock.executeQuery()) {
                    if (!row.next()) {
                        throw new IllegalStateException("Demo organization is unavailable.");
                    }
                    org = row.getObject("id", UUID.class);
                }
                insert.setObject(1, UUID.randomUUID());
                insert.setObject(2, org);
                insert.setString(3, normalized);
                insert.setString(4, hash);
                insert.setObject(5, org);
                boolean created = insert.executeUpdate() == 1;
                connection.commit();
                return created;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Required database configuration is missing.");
        }
        return value;
    }
}
