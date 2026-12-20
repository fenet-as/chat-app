package test;

import database.ConnectionLogDAO;
import database.DatabaseConfig;
import database.DatabaseConnection;
import database.MessageDAO;
import database.PasswordUtil;
import database.UserDAO;
import model.ChatMessage;
import model.Client;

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
        testBCryptHashingAndVerification();
        testPasswordValidationRejectsInvalidInputs();
        testUsernameValidationRules();
        testAuthenticateReturnsNullOnEmptyCredentialsWithoutDbCall();
        testMessageDaoValidationRules();
        testConnectionLogDaoValidationRules();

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

    private static void testBCryptHashingAndVerification() {
        String hash1 = PasswordUtil.hashPassword("secret123");
        String hash2 = PasswordUtil.hashPassword("secret123");

        assertTrue(PasswordUtil.isBCryptHash(hash1), "Hash uses BCrypt modular format");
        assertTrue(!hash1.equals("secret123"), "Hash does not equal plain text");
        assertTrue(!hash1.equals(hash2), "Each BCrypt hash uses a unique random salt");
        assertTrue(PasswordUtil.verifyPassword("secret123", hash1), "Correct password verifies");
        assertTrue(!PasswordUtil.verifyPassword("wrong_pass", hash1), "Wrong password rejected");
        assertTrue(!PasswordUtil.verifyPassword(null, hash1), "Null password rejected");
        assertTrue(!PasswordUtil.verifyPassword("secret123", "not-a-bcrypt-hash"), "Malformed hash rejected safely");
    }

    private static void testPasswordValidationRejectsInvalidInputs() {
        assertThrowsIllegalArg(() -> PasswordUtil.hashPassword(null), "Null password");
        assertThrowsIllegalArg(() -> PasswordUtil.hashPassword("   "), "Blank password");
        assertThrowsIllegalArg(() -> PasswordUtil.hashPassword("123"), "Too-short password");
        assertThrowsIllegalArg(() -> PasswordUtil.hashPassword("a".repeat(73)), "Password > 72 bytes");
    }

    private static void testUsernameValidationRules() {
        assertEq("alice_01", UserDAO.validateUsername("  alice_01  "), "Trimmed valid username");
        assertThrowsIllegalArg(() -> UserDAO.validateUsername(null), "Null username");
        assertThrowsIllegalArg(() -> UserDAO.validateUsername("ab"), "Too-short username");
        assertThrowsIllegalArg(() -> UserDAO.validateUsername("a".repeat(31)), "Too-long username");
        assertThrowsIllegalArg(() -> UserDAO.validateUsername("bad|name"), "Pipe character in username");
        assertThrowsIllegalArg(() -> UserDAO.validateUsername("bad name"), "Space in username");
    }

    private static void testAuthenticateReturnsNullOnEmptyCredentialsWithoutDbCall() throws SQLException {
        DatabaseConnection unreachable = new DatabaseConnection(
                DatabaseConfig.of("jdbc:postgresql://127.0.0.1:59999/chat_app", "u", "p", 1)
        );
        UserDAO dao = new UserDAO(unreachable);

        Client emptyUser = dao.authenticateUser("", "secret123");
        Client emptyPass = dao.authenticateUser("alice", "");
        Client nullUser = dao.authenticateUser(null, "secret123");

        assertTrue(emptyUser == null && emptyPass == null && nullUser == null,
                "Empty credentials short-circuit to null");
    }

    private static void testMessageDaoValidationRules() {
        DatabaseConnection unreachable = new DatabaseConnection(
                DatabaseConfig.of("jdbc:postgresql://127.0.0.1:59999/chat_app", "u", "p", 1)
        );
        MessageDAO dao = new MessageDAO(unreachable);

        assertThrowsIllegalArg(() -> {
            try {
                dao.saveMessage(0, "Hello");
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Non-positive senderId");

        assertThrowsIllegalArg(() -> {
            try {
                dao.saveMessage(1, "   ");
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Blank message content");

        assertThrowsIllegalArg(() -> {
            try {
                dao.saveMessage((ChatMessage) null);
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Null ChatMessage");

        assertThrowsIllegalArg(() -> {
            try {
                dao.getMessageHistory(0);
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Non-positive history limit");
    }

    private static void testConnectionLogDaoValidationRules() {
        DatabaseConnection unreachable = new DatabaseConnection(
                DatabaseConfig.of("jdbc:postgresql://127.0.0.1:59999/chat_app", "u", "p", 1)
        );
        ConnectionLogDAO dao = new ConnectionLogDAO(unreachable);

        assertThrowsIllegalArg(() -> {
            try {
                dao.saveConnectionLog((Client) null, ConnectionLogDAO.EVENT_CONNECT);
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Null Client");

        assertThrowsIllegalArg(() -> {
            try {
                dao.saveConnectionLog(0, "127.0.0.1", 5000, "TCP", "CONNECT");
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Non-positive userId");

        assertThrowsIllegalArg(() -> {
            try {
                dao.saveConnectionLog(1, "   ", 5000, "TCP", "CONNECT");
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Empty IP address");

        assertThrowsIllegalArg(() -> {
            try {
                dao.saveConnectionLog(1, "127.0.0.1", 70000, "TCP", "CONNECT");
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Out-of-range port");

        assertThrowsIllegalArg(() -> {
            try {
                dao.saveConnectionLog(1, "127.0.0.1", 5000, "HTTP", "CONNECT");
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Unsupported protocol");

        assertThrowsIllegalArg(() -> {
            try {
                dao.saveConnectionLog(1, "127.0.0.1", 5000, "TCP", "PING");
            } catch (SQLException e) {
                throw new AssertionError("Unexpected SQLException before validation: " + e.getMessage());
            }
        }, "Unsupported connection event");
    }

    private static void assertThrowsIllegalArg(Runnable action, String label) {
        try {
            action.run();
            throw new AssertionError("Expected IllegalArgumentException for: " + label);
        } catch (IllegalArgumentException expected) {
            // Expected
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
