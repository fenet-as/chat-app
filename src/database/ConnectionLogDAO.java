package database;

import model.Client;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Objects;

/**
 * Data Access Object for auditing client {@code CONNECT} and {@code DISCONNECT}
 * events across both TCP and UDP services.
 */
public class ConnectionLogDAO {
    public static final String EVENT_CONNECT = "CONNECT";
    public static final String EVENT_DISCONNECT = "DISCONNECT";

    public static final String PROTOCOL_TCP = "TCP";
    public static final String PROTOCOL_UDP = "UDP";
    public static final String PROTOCOL_UNKNOWN = "UNKNOWN";

    private static final String INSERT_LOG_SQL =
            "INSERT INTO connection_logs (user_id, ip_address, port, protocol, event) "
                    + "VALUES (?, ?, ?, ?, ?) RETURNING id";

    private final DatabaseConnection dbConnection;

    public ConnectionLogDAO() {
        this(new DatabaseConnection());
    }

    public ConnectionLogDAO(DatabaseConnection dbConnection) {
        this.dbConnection = Objects.requireNonNull(dbConnection, "DatabaseConnection must not be null");
    }

    /**
     * Records a connection or disconnection event using fields from a shared {@link Client}.
     */
    public int saveConnectionLog(Client client, String event) throws SQLException {
        if (client == null) {
            throw new IllegalArgumentException("Client must not be null.");
        }
        return saveConnectionLog(
                client.getUserId(),
                client.getIpAddress(),
                client.getPort(),
                client.getProtocol(),
                event
        );
    }

    /**
     * Records a connection or disconnection event without specifying a protocol.
     */
    public int saveConnectionLog(int userId, String ipAddress, int port, String event) throws SQLException {
        return saveConnectionLog(userId, ipAddress, port, PROTOCOL_UNKNOWN, event);
    }

    /**
     * Records a connection or disconnection event in PostgreSQL and returns the log ID.
     *
     * @throws IllegalArgumentException if any argument violates schema constraints.
     * @throws SQLException             if database insertion fails.
     */
    public int saveConnectionLog(
            int userId,
            String ipAddress,
            int port,
            String protocol,
            String event
    ) throws SQLException {
        if (userId <= 0) {
            throw new IllegalArgumentException("User ID must be positive.");
        }
        if (ipAddress == null || ipAddress.trim().isEmpty()) {
            throw new IllegalArgumentException("IP address must not be empty.");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 1 and 65535.");
        }

        String normalizedProtocol = normalizeProtocol(protocol);
        String normalizedEvent = normalizeEvent(event);
        String cleanIp = ipAddress.trim();

        try (Connection conn = dbConnection.openConnection();
             PreparedStatement stmt = conn.prepareStatement(INSERT_LOG_SQL)) {
            stmt.setInt(1, userId);
            stmt.setString(2, cleanIp);
            stmt.setInt(3, port);
            stmt.setString(4, normalizedProtocol);
            stmt.setString(5, normalizedEvent);

            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Failed to retrieve generated connection log ID.");
                }
                return rs.getInt("id");
            }
        }
    }

    static String normalizeEvent(String event) {
        if (event == null || event.trim().isEmpty()) {
            throw new IllegalArgumentException("Connection event must not be empty.");
        }
        String normalized = event.trim().toUpperCase(Locale.ROOT);
        if (!EVENT_CONNECT.equals(normalized) && !EVENT_DISCONNECT.equals(normalized)) {
            throw new IllegalArgumentException(
                    "Invalid connection event '" + event + "'. Expected CONNECT or DISCONNECT."
            );
        }
        return normalized;
    }

    static String normalizeProtocol(String protocol) {
        if (protocol == null || protocol.trim().isEmpty()) {
            return PROTOCOL_UNKNOWN;
        }
        String normalized = protocol.trim().toUpperCase(Locale.ROOT);
        if (PROTOCOL_TCP.equals(normalized)
                || PROTOCOL_UDP.equals(normalized)
                || PROTOCOL_UNKNOWN.equals(normalized)) {
            return normalized;
        }
        throw new IllegalArgumentException(
                "Invalid protocol '" + protocol + "'. Expected TCP, UDP, or UNKNOWN."
        );
    }
}
