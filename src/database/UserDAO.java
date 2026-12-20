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

    private static boolean usernameExists(Connection conn, String username) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(EXISTS_BY_USERNAME_SQL)) {
            stmt.setString(1, username);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next();
            }
        }
    }
}
