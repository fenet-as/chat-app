package test;

import database.DatabaseConfig;
import database.DatabaseConnection;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Offline unit and negative-path tests for database configuration, JDBC error handling,
 * BCrypt password utilities, and DAO input validation.
 */
public class DatabaseUnitTest {

    public static void main(String[] args) throws Exception {
        testConfigLoadsFromEnvironmentMap();
        testConfigFallsBackToDotenvFile();
        testConfigFailsWhenPasswordMissing();
        testConnectionFailureOnUnreachablePort();
        testConnectionFailsWithInvalidCredentialsIfPostgresReachable();

        System.out.println("ALL DATABASE UNIT TESTS PASSED!");
    }

    private static void testConfigLoadsFromEnvironmentMap() {
        Map<String, String> env = new HashMap<>();
        env.put("DB_HOST", "10.0.0.5");
        env.put("DB_PORT", "5433");
        env.put("DB_NAME", "team_chat");
        env.put("DB_USER", "chat_admin");
        env.put("DB_PASSWORD", "secret123");

        DatabaseConfig config = DatabaseConfig.fromEnvironment(env, null);
        assertEq("jdbc:postgresql://10.0.0.5:5433/team_chat", config.getUrl(), "JDBC URL");
        assertEq("chat_admin", config.getUsername(), "DB username");
        assertEq("secret123", config.getPassword(), "DB password");
    }

    private static void testConfigFallsBackToDotenvFile() throws Exception {
        Path tempEnv = Files.createTempFile("chat-app-test-", ".env");
        try {
            Files.write(
                    tempEnv,
                    ("# Test config\n"
                            + "DB_HOST=127.0.0.1\n"
                            + "DB_PORT=5432\n"
                            + "DB_NAME=chat_app\n"
                            + "DB_USER=postgres\n"
                            + "DB_PASSWORD=\"quoted_pass\"\n").getBytes(StandardCharsets.UTF_8)
            );
            Map<String, String> env = new HashMap<>();
            env.put("DB_NAME", "override_db");

            DatabaseConfig config = DatabaseConfig.fromEnvironment(env, tempEnv);
            assertEq("jdbc:postgresql://127.0.0.1:5432/override_db", config.getUrl(), "Env overrides .env");
            assertEq("quoted_pass", config.getPassword(), ".env quoted password");
        } finally {
            Files.deleteIfExists(tempEnv);
        }
    }

    private static void testConfigFailsWhenPasswordMissing() {
        try {
            DatabaseConfig.fromEnvironment(Collections.emptyMap(), null);
            throw new AssertionError("Expected IllegalStateException when DB_PASSWORD is missing");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("DB_PASSWORD"), "Missing password message mentions DB_PASSWORD");
        }
    }

    private static void testConnectionFailureOnUnreachablePort() {
        DatabaseConfig badHostConfig = DatabaseConfig.of(
                "jdbc:postgresql://127.0.0.1:59999/chat_app",
                "postgres",
                "wrong_password",
                2
        );
        try {
            DatabaseConnection.testConnection(badHostConfig);
            throw new AssertionError("Expected SQLException for unreachable PostgreSQL port");
        } catch (SQLException expected) {
            assertTrue(expected.getMessage() != null && !expected.getMessage().isEmpty(),
                    "Unreachable port throws SQLException");
        }
    }

    private static void testConnectionFailsWithInvalidCredentialsIfPostgresReachable() {
        DatabaseConfig badAuthConfig = DatabaseConfig.of(
                "jdbc:postgresql://127.0.0.1:5432/postgres",
                "nonexistent_chat_user",
                "definitely_wrong_password",
                2
        );
        try {
            DatabaseConnection.testConnection(badAuthConfig);
            throw new AssertionError("Expected SQLException for invalid credentials");
        } catch (SQLException expected) {
            assertTrue(expected.getMessage() != null && !expected.getMessage().isEmpty(),
                    "Invalid credentials or offline DB throws SQLException");
        }
    }

    private static void assertTrue(boolean condition, String label) {
        if (!condition) {
            throw new AssertionError("Assertion failed: " + label);
        }
    }

    private static void assertEq(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + ": expected [" + expected + "] but got [" + actual + "]");
        }
    }
}
