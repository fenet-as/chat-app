package database;

import model.ChatMessage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Data Access Object for persisting and retrieving shared public chat messages
 * across both TCP and UDP services.
 */
public class MessageDAO {
    public static final int DEFAULT_HISTORY_LIMIT = 50;

    private static final String INSERT_MESSAGE_SQL =
            "WITH inserted AS ("
                    + " INSERT INTO messages (sender_id, content) VALUES (?, ?)"
                    + " RETURNING id, sender_id, content, created_at"
                    + ") "
                    + "SELECT i.id, i.sender_id, u.username AS sender_name, i.content, i.created_at "
                    + "FROM inserted i "
                    + "INNER JOIN users u ON i.sender_id = u.id";

    private static final String SELECT_HISTORY_SQL =
            "SELECT id, sender_id, sender_name, content, created_at "
                    + "FROM ("
                    + " SELECT m.id, m.sender_id, u.username AS sender_name, m.content, m.created_at "
                    + " FROM messages m "
                    + " INNER JOIN users u ON m.sender_id = u.id "
                    + " ORDER BY m.created_at DESC, m.id DESC "
                    + " LIMIT ?"
                    + ") recent "
                    + "ORDER BY created_at ASC, id ASC";

    private static final String COUNT_MESSAGES_SQL =
            "SELECT COUNT(*) FROM messages";

    private final DatabaseConnection dbConnection;

    public MessageDAO() {
        this(new DatabaseConnection());
    }

    public MessageDAO(DatabaseConnection dbConnection) {
        this.dbConnection = Objects.requireNonNull(dbConnection, "DatabaseConnection must not be null");
    }

    /**
     * Persists a new chat message sent by {@code senderId} and returns the stored
     * {@link ChatMessage} with its generated ID, sender username, and timestamp.
     *
     * @throws IllegalArgumentException if {@code senderId <= 0} or {@code content} is empty.
     * @throws SQLException             if persistence fails or {@code senderId} does not exist.
     */
    public ChatMessage saveMessage(int senderId, String content) throws SQLException {
        if (senderId <= 0) {
            throw new IllegalArgumentException("Sender ID must be positive.");
        }
        if (content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("Message content must not be empty.");
        }

        try (Connection conn = dbConnection.openConnection();
             PreparedStatement stmt = conn.prepareStatement(INSERT_MESSAGE_SQL)) {
            stmt.setInt(1, senderId);
            stmt.setString(2, content);

            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Failed to retrieve persisted message details.");
                }
                return mapRow(rs);
            }
        }
    }

    /**
     * Persists a {@link ChatMessage} using its {@code senderId} and {@code content},
     * updating its {@code messageId}, {@code senderName}, and {@code timestamp} from PostgreSQL.
     */
    public ChatMessage saveMessage(ChatMessage message) throws SQLException {
        if (message == null) {
            throw new IllegalArgumentException("ChatMessage must not be null.");
        }
        ChatMessage persisted = saveMessage(message.getSenderId(), message.getContent());
        message.setMessageId(persisted.getMessageId());
        message.setSenderName(persisted.getSenderName());
        message.setTimestamp(persisted.getTimestamp());
        return persisted;
    }

    /**
     * Retrieves the most recent {@link #DEFAULT_HISTORY_LIMIT} chat messages in chronological order
     * (oldest first, newest last), joined with sender usernames.
     */
    public List<ChatMessage> getMessageHistory() throws SQLException {
        return getMessageHistory(DEFAULT_HISTORY_LIMIT);
    }

    /**
     * Retrieves up to {@code limit} most recent chat messages in chronological order
     * (oldest first, newest last), joined with sender usernames.
     *
     * @throws IllegalArgumentException if {@code limit <= 0}.
     * @throws SQLException             if a database query error occurs.
     */
    public List<ChatMessage> getMessageHistory(int limit) throws SQLException {
        if (limit <= 0) {
            throw new IllegalArgumentException("History limit must be positive.");
        }

        List<ChatMessage> history = new ArrayList<>();
        try (Connection conn = dbConnection.openConnection();
             PreparedStatement stmt = conn.prepareStatement(SELECT_HISTORY_SQL)) {
            stmt.setInt(1, limit);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    history.add(mapRow(rs));
                }
            }
        }
        return history;
    }

    /**
     * Returns the total number of persisted chat messages.
     */
    public int getMessageCount() throws SQLException {
        try (Connection conn = dbConnection.openConnection();
             PreparedStatement stmt = conn.prepareStatement(COUNT_MESSAGES_SQL);
             ResultSet rs = stmt.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static ChatMessage mapRow(ResultSet rs) throws SQLException {
        int id = rs.getInt("id");
        int senderId = rs.getInt("sender_id");
        String senderName = rs.getString("sender_name");
        String content = rs.getString("content");
        Timestamp createdAt = rs.getTimestamp("created_at");
        return new ChatMessage(id, senderId, senderName, content, createdAt);
    }
}
