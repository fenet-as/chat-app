package database;

import model.Client;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Data Access Object for user registration and authentication backed by PostgreSQL.
 *
 * <p>Uses {@link PreparedStatement} for all queries and BCrypt via {@link PasswordUtil}
 * so plain-text passwords are never persisted or logged.
 */
public class UserDAO {
    public static final int MIN_USERNAME_LENGTH = 3;
    public static final int MAX_USERNAME_LENGTH = 30;
    private static final String POSTGRES_UNIQUE_VIOLATION = "23505";
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]+$");

    private static final String INSERT_USER_SQL =
            "INSERT INTO users (username, password_hash) VALUES (?, ?) RETURNING id";

    private static final String EXISTS_BY_USERNAME_SQL =
            "SELECT 1 FROM users WHERE LOWER(username) = LOWER(?)";

    private static final String FIND_FOR_AUTH_SQL =
            "SELECT id, username, password_hash FROM users WHERE LOWER(username) = LOWER(?)";

    private static final String FIND_ID_BY_USERNAME_SQL =
            "SELECT id FROM users WHERE LOWER(username) = LOWER(?)";

    private final DatabaseConnection dbConnection;

    public UserDAO() {
        this(new DatabaseConnection());
    }

    public UserDAO(DatabaseConnection dbConnection) {
        this.dbConnection = Objects.requireNonNull(dbConnection, "DatabaseConnection must not be null");
    }

    /**
     * Validates username syntax rules and returns the trimmed username.
     *
     * @throws IllegalArgumentException if null, outside 3-30 chars, or containing unsupported chars.
     */
    public static String validateUsername(String username) {
        if (username == null) {
            throw new IllegalArgumentException("Username must not be null.");
        }
        String trimmed = username.trim();
        if (trimmed.length() < MIN_USERNAME_LENGTH || trimmed.length() > MAX_USERNAME_LENGTH) {
            throw new IllegalArgumentException(
                    "Username must be between " + MIN_USERNAME_LENGTH + " and "
                            + MAX_USERNAME_LENGTH + " characters."
            );
        }
        if (!USERNAME_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException(
                    "Username may only contain letters, digits, underscores, dots, and hyphens."
            );
        }
        return trimmed;
    }

    /**
     * Registers a new user account in PostgreSQL with a BCrypt-hashed password.
     *
     * @return a {@link Client} populated with the generated {@code userId} and stored {@code username}.
     * @throws IllegalArgumentException   if username or password fails validation.
     * @throws DuplicateUsernameException if the username already exists (case-insensitive).
     * @throws SQLException               if a database error occurs.
     */
    public Client registerUser(String username, String password) throws SQLException {
        return registerUser(username, password, null, 0, null);
    }

    /**
     * Registers a new user account and populates endpoint metadata on the returned {@link Client}.
     */
    public Client registerUser(
            String username,
            String password,
            String ipAddress,
            int port,
            String protocol
    ) throws SQLException {
        String cleanUsername = validateUsername(username);
        String passwordHash = PasswordUtil.hashPassword(password);

        try (Connection conn = dbConnection.openConnection()) {
            if (usernameExists(conn, cleanUsername)) {
                throw new DuplicateUsernameException(
                        "Username '" + cleanUsername + "' is already taken."
                );
            }

            try (PreparedStatement stmt = conn.prepareStatement(INSERT_USER_SQL)) {
                stmt.setString(1, cleanUsername);
                stmt.setString(2, passwordHash);

                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("Failed to retrieve generated user ID after registration.");
                    }
                    int userId = rs.getInt("id");
                    return new Client(userId, cleanUsername, ipAddress, port, protocol);
                }
            }
        } catch (SQLException e) {
            if (POSTGRES_UNIQUE_VIOLATION.equals(e.getSQLState())
                    && !(e instanceof DuplicateUsernameException)) {
                throw new DuplicateUsernameException(
                        "Username '" + cleanUsername + "' is already taken.",
                        e
                );
            }
            throw e;
        }
    }

    /**
     * Authenticates an existing user by verifying the plain-text password against
     * the stored BCrypt hash.
     *
     * @return a populated {@link Client} if credentials are valid, or {@code null} if
     *         credentials are empty, the user does not exist, or the password is wrong.
     * @throws SQLException if a database connectivity or query error occurs.
     */
    public Client authenticateUser(String username, String password) throws SQLException {
        return authenticateUser(username, password, null, 0, null);
    }

    /**
     * Authenticates an existing user and attaches endpoint metadata to the returned {@link Client}.
     */
    public Client authenticateUser(
            String username,
            String password,
            String ipAddress,
            int port,
            String protocol
    ) throws SQLException {
        if (username == null || username.trim().isEmpty() || password == null || password.isEmpty()) {
            return null;
        }
        String cleanUsername = username.trim();

        try (Connection conn = dbConnection.openConnection();
             PreparedStatement stmt = conn.prepareStatement(FIND_FOR_AUTH_SQL)) {
            stmt.setString(1, cleanUsername);

            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                int userId = rs.getInt("id");
                String storedUsername = rs.getString("username");
                String storedHash = rs.getString("password_hash");

                if (!PasswordUtil.verifyPassword(password, storedHash)) {
                    return null;
                }
                return new Client(userId, storedUsername, ipAddress, port, protocol);
            }
        }
    }

    /**
     * Checks whether a username is already registered (case-insensitive).
     */
    public boolean usernameExists(String username) throws SQLException {
        if (username == null || username.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = dbConnection.openConnection()) {
            return usernameExists(conn, username.trim());
        }
    }

    /**
     * Looks up a user's database ID by username (case-insensitive), or returns {@code -1} if absent.
     */
    public int findUserId(String username) throws SQLException {
        if (username == null || username.trim().isEmpty()) {
            return -1;
        }
        try (Connection conn = dbConnection.openConnection();
             PreparedStatement stmt = conn.prepareStatement(FIND_ID_BY_USERNAME_SQL)) {
            stmt.setString(1, username.trim());
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getInt("id") : -1;
            }
        }
    }

    private static boolean usernameExists(Connection conn, String username) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(EXISTS_BY_USERNAME_SQL)) {
            stmt.setString(1, username);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }
}
