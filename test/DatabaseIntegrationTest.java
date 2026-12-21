package test;

import database.ConnectionLogDAO;
import database.ConnectionLogDAO.ConnectionLogEntry;
import database.DatabaseConfig;
import database.DatabaseConnection;
import database.DuplicateUsernameException;
import database.MessageDAO;
import database.PasswordUtil;
import database.UserDAO;
import model.ChatMessage;
import model.Client;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * End-to-end PostgreSQL integration test suite covering database connectivity,
 * BCrypt registration and authentication, message persistence, and TCP/UDP
 * connection logging.
 *
 * <p>Requires a running PostgreSQL instance with {@code database/schema.sql} applied
 * and credentials configured via environment variables or {@code .env}.
 */
public class DatabaseIntegrationTest {

    public static void main(String[] args) throws Exception {
        DatabaseConfig liveConfig;
        try {
            liveConfig = DatabaseConfig.fromEnvironment();
        } catch (IllegalStateException e) {
            System.err.println("INTEGRATION TEST BLOCKED: " + e.getMessage());
            System.err.println("Configure DB_HOST, DB_PORT, DB_NAME, DB_USER, and DB_PASSWORD, "
                    + "apply database/schema.sql, and re-run.");
            System.exit(2);
            return;
        }

        DatabaseConnection liveDb = new DatabaseConnection(liveConfig);
        UserDAO userDAO = new UserDAO(liveDb);
        MessageDAO messageDAO = new MessageDAO(liveDb);
        ConnectionLogDAO logDAO = new ConnectionLogDAO(liveDb);

        List<Integer> createdUserIds = new ArrayList<>();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String aliceName = "it_alice_" + suffix;
        String bobName = "it_bob_" + suffix;

        try {
            // 1. DATABASE CONNECTIVITY TESTS
            assertTrue(liveDb.testConnection(), "Successful PostgreSQL connection");
            testNegativeDatabaseConnectivity(liveConfig);

            // 2. REGISTRATION TESTS
            Client alice = userDAO.registerUser(aliceName, "alicePass123");
            assertTrue(alice.getUserId() > 0, "Registered user receives positive DB ID");
            assertEq(aliceName, alice.getUsername(), "Registered username");
            createdUserIds.add(alice.getUserId());

            verifyStoredPasswordIsBCryptHash(liveDb, alice.getUserId(), "alicePass123");

            // Duplicate username (exact and case-insensitive)
            assertThrowsDuplicate(() -> userDAO.registerUser(aliceName, "anotherPass1"), "Exact duplicate username");
            assertThrowsDuplicate(
                    () -> userDAO.registerUser(aliceName.toUpperCase(), "anotherPass1"),
                    "Case-insensitive duplicate username"
            );

            // Invalid username and password
            assertThrowsIllegalArg(() -> userDAO.registerUser("ab", "validPass1"), "Invalid short username");
            assertThrowsIllegalArg(() -> userDAO.registerUser("bad|name", "validPass1"), "Invalid char in username");
            assertThrowsIllegalArg(() -> userDAO.registerUser("it_bad_" + suffix, "123"), "Invalid short password");

            Client bob = userDAO.registerUser(bobName, "bobPass456", "127.0.0.1", 51002, "UDP");
            assertTrue(bob.getUserId() > 0, "Second user registered");
            createdUserIds.add(bob.getUserId());

            // 3. AUTHENTICATION TESTS
            Client aliceLogin = userDAO.authenticateUser(aliceName, "alicePass123", "127.0.0.1", 51001, "TCP");
            assertTrue(aliceLogin != null, "Successful login returns Client");
            assertEq(alice.getUserId(), aliceLogin.getUserId(), "Login userId matches DB");
            assertEq(aliceName, aliceLogin.getUsername(), "Login username matches DB");

            assertTrue(userDAO.authenticateUser(aliceName, "wrongPassword") == null, "Incorrect password rejected");
            assertTrue(userDAO.authenticateUser("unknown_" + suffix, "alicePass123") == null, "Unknown user rejected");
            assertTrue(userDAO.authenticateUser("", "alicePass123") == null, "Empty username rejected");
            assertTrue(userDAO.authenticateUser(aliceName, "") == null, "Empty password rejected");

            // 4. MESSAGE PERSISTENCE TESTS
            ChatMessage m1 = messageDAO.saveMessage(alice.getUserId(), "First TCP message");
            ChatMessage m2 = messageDAO.saveMessage(bob.getUserId(), "Second UDP reply");
            ChatMessage m3 = messageDAO.saveMessage(alice.getUserId(), "Third message | with special chars");

            assertTrue(m1.getMessageId() > 0 && m2.getMessageId() > m1.getMessageId()
                    && m3.getMessageId() > m2.getMessageId(), "Persisted message IDs increase");
            assertEq(aliceName, m1.getSenderName(), "Sender association for Alice");
            assertEq(bobName, m2.getSenderName(), "Sender association for Bob");
            assertTrue(m1.getTimestamp() != null && m2.getTimestamp() != null, "Message timestamps populated");

            List<ChatMessage> recentTwo = messageDAO.getMessageHistory(2);
            assertEq(2, recentTwo.size(), "Limit=2 returns 2 latest messages");
            assertEq(m2.getMessageId(), recentTwo.get(0).getMessageId(), "Chronological order item 1");
            assertEq(m3.getMessageId(), recentTwo.get(1).getMessageId(), "Chronological order item 2");
            assertEq("Second UDP reply", recentTwo.get(0).getContent(), "Content preserved");
            assertEq("Third message | with special chars", recentTwo.get(1).getContent(), "Special chars preserved");

            // 5. CONNECTION LOGGING TESTS (TCP & UDP)
            int tcpConnectId = logDAO.saveConnectionLog(aliceLogin, ConnectionLogDAO.EVENT_CONNECT);
            int udpConnectId = logDAO.saveConnectionLog(bob, ConnectionLogDAO.EVENT_CONNECT);
            int tcpDisconnectId = logDAO.saveConnectionLog(aliceLogin, ConnectionLogDAO.EVENT_DISCONNECT);
            int udpDisconnectId = logDAO.saveConnectionLog(
                    bob.getUserId(), "192.168.1.42", 52002, "UDP", ConnectionLogDAO.EVENT_DISCONNECT
            );
            assertTrue(tcpConnectId > 0 && udpConnectId > 0 && tcpDisconnectId > 0 && udpDisconnectId > 0,
                    "All TCP and UDP connection logs persisted");

            List<ConnectionLogEntry> aliceLogs = logDAO.getLogsForUser(alice.getUserId(), 10);
            assertEq(2, aliceLogs.size(), "Alice has 2 connection log entries");
            assertEq("DISCONNECT", aliceLogs.get(0).getEvent(), "Most recent log is DISCONNECT");
            assertEq("TCP", aliceLogs.get(0).getProtocol(), "Alice protocol is TCP");
            assertEq("127.0.0.1", aliceLogs.get(0).getIpAddress(), "Alice IP logged");
            assertEq(51001, aliceLogs.get(0).getPort(), "Alice port logged");
            assertEq("CONNECT", aliceLogs.get(1).getEvent(), "Earlier log is CONNECT");

            List<ConnectionLogEntry> bobLogs = logDAO.getLogsForUser(bob.getUserId(), 10);
            assertEq(2, bobLogs.size(), "Bob has 2 connection log entries");
            assertEq("UDP", bobLogs.get(0).getProtocol(), "Bob disconnect protocol is UDP");
            assertEq("192.168.1.42", bobLogs.get(0).getIpAddress(), "Bob disconnect IP logged");
            assertEq(52002, bobLogs.get(0).getPort(), "Bob disconnect port logged");

            System.out.println("ALL POSTGRESQL INTEGRATION TESTS PASSED!");
        } finally {
            cleanupTestUsers(liveDb, createdUserIds);
        }
    }

    private static void testNegativeDatabaseConnectivity(DatabaseConfig liveConfig) {
        String baseUrl = liveConfig.getUrl();
        int lastSlash = baseUrl.lastIndexOf('/');
        String prefix = (lastSlash > 0) ? baseUrl.substring(0, lastSlash + 1) : "jdbc:postgresql://localhost:5432/";

        DatabaseConfig invalidCredentials = DatabaseConfig.of(
                baseUrl, "invalid_chat_user_" + System.currentTimeMillis(), "wrong_password", 3
        );
        assertThrowsSql(() -> DatabaseConnection.testConnection(invalidCredentials), "Invalid credentials");

        DatabaseConfig missingDatabase = DatabaseConfig.of(
                prefix + "nonexistent_chat_db_" + System.currentTimeMillis(),
                liveConfig.getUsername(),
                liveConfig.getPassword(),
                3
        );
        assertThrowsSql(() -> DatabaseConnection.testConnection(missingDatabase), "Missing database");

        DatabaseConfig unreachableServer = DatabaseConfig.of(
                "jdbc:postgresql://127.0.0.1:59999/chat_app",
                liveConfig.getUsername(),
                liveConfig.getPassword(),
                2
        );
        assertThrowsSql(() -> DatabaseConnection.testConnection(unreachableServer), "Unreachable DB port");
    }

    private static void verifyStoredPasswordIsBCryptHash(
            DatabaseConnection db,
            int userId,
            String plainPassword
    ) throws SQLException {
        String sql = "SELECT password_hash FROM users WHERE id = ?";
        try (Connection conn = db.openConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, userId);
            try (ResultSet rs = stmt.executeQuery()) {
                assertTrue(rs.next(), "Registered user exists in users table");
                String storedHash = rs.getString("password_hash");
                assertTrue(PasswordUtil.isBCryptHash(storedHash), "Stored password is a BCrypt hash");
                assertTrue(!plainPassword.equals(storedHash), "Stored password is not plain text");
                assertTrue(PasswordUtil.verifyPassword(plainPassword, storedHash), "Stored hash verifies password");
            }
        }
    }

    private static void cleanupTestUsers(DatabaseConnection db, List<Integer> userIds) {
        if (userIds.isEmpty()) {
            return;
        }
        String sql = "DELETE FROM users WHERE id = ?";
        try (Connection conn = db.openConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (Integer id : userIds) {
                stmt.setInt(1, id);
                stmt.addBatch();
            }
            stmt.executeBatch();
        } catch (SQLException e) {
            System.err.println("Warning: failed to clean up test users: " + e.getMessage());
        }
    }

    @FunctionalInterface
    private interface SqlAction {
        void run() throws Exception;
    }

    private static void assertThrowsSql(SqlAction action, String label) {
        try {
            action.run();
            throw new AssertionError("Expected SQLException for: " + label);
        } catch (SQLException expected) {
            // Expected
        } catch (Exception e) {
            throw new AssertionError("Expected SQLException for " + label + " but got " + e, e);
        }
    }

    private static void assertThrowsDuplicate(SqlAction action, String label) {
        try {
            action.run();
            throw new AssertionError("Expected DuplicateUsernameException for: " + label);
        } catch (DuplicateUsernameException expected) {
            // Expected
        } catch (Exception e) {
            throw new AssertionError("Expected DuplicateUsernameException for " + label + " but got " + e, e);
        }
    }

    private static void assertThrowsIllegalArg(SqlAction action, String label) {
        try {
            action.run();
            throw new AssertionError("Expected IllegalArgumentException for: " + label);
        } catch (IllegalArgumentException expected) {
            // Expected
        } catch (Exception e) {
            throw new AssertionError("Expected IllegalArgumentException for " + label + " but got " + e, e);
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
