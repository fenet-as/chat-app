package database;

import java.sql.SQLException;

/**
 * Thrown when attempting to register a username that already exists in PostgreSQL
 * (including case-insensitive matches).
 */
public class DuplicateUsernameException extends SQLException {
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

    public DuplicateUsernameException(String message) {
        super(message, UNIQUE_VIOLATION_SQL_STATE);
    }

    public DuplicateUsernameException(String message, Throwable cause) {
        super(message, UNIQUE_VIOLATION_SQL_STATE, cause);
    }
}
