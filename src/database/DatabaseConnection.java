package database;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;

/**
 * Central JDBC connection manager for PostgreSQL.
 *
 * <p>Only the central server uses this class; chat clients never connect directly
 * to PostgreSQL. Connections are created per operation and closed via
 * try-with-resources in the DAO classes.
 */
public class DatabaseConnection {
    private static final String POSTGRES_DRIVER_CLASS = "org.postgresql.Driver";

    static {
        try {
            Class.forName(POSTGRES_DRIVER_CLASS);
        } catch (ClassNotFoundException e) {
            throw new ExceptionInInitializerError(
                    "PostgreSQL JDBC driver not found on classpath (" + POSTGRES_DRIVER_CLASS + "). "
                            + "Ensure lib/postgresql-42.7.3.jar is included on the classpath."
            );
        }
    }

    private final DatabaseConfig explicitConfig;

    /**
     * Creates a connection manager that reads configuration dynamically from
     * environment variables or {@code .env}.
     */
    public DatabaseConnection() {
        this.explicitConfig = null;
    }

    /**
     * Creates a connection manager bound to a specific {@link DatabaseConfig}.
     */
    public DatabaseConnection(DatabaseConfig config) {
        this.explicitConfig = Objects.requireNonNull(config, "DatabaseConfig must not be null");
    }

    /**
     * Opens a new PostgreSQL JDBC connection using environment/.env settings.
     */
    public static Connection getConnection() throws SQLException {
        DatabaseConfig config;
        try {
            config = DatabaseConfig.fromEnvironment();
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new SQLException("Database configuration error: " + e.getMessage(), e);
        }
        return getConnection(config);
    }

    /**
     * Opens a new PostgreSQL JDBC connection using the supplied configuration.
     */
    public static Connection getConnection(DatabaseConfig config) throws SQLException {
        Objects.requireNonNull(config, "DatabaseConfig must not be null");
        DriverManager.setLoginTimeout(config.getConnectTimeoutSeconds());
        return DriverManager.getConnection(config.getUrl(), config.toJdbcProperties());
    }

    /**
     * Opens a new connection using this instance's configured settings (or environment if unset).
     */
    public Connection openConnection() throws SQLException {
        if (explicitConfig != null) {
            return getConnection(explicitConfig);
        }
        return getConnection();
    }

    /**
     * Verifies database connectivity and credentials using a lightweight {@code SELECT 1} query.
     */
    public boolean testConnection() throws SQLException {
        try (Connection conn = openConnection()) {
            return verifyConnection(conn);
        }
    }

    /**
     * Verifies connectivity and credentials for a specific {@link DatabaseConfig}.
     */
    public static boolean testConnection(DatabaseConfig config) throws SQLException {
        try (Connection conn = getConnection(config)) {
            return verifyConnection(conn);
        }
    }

    private static boolean verifyConnection(Connection conn) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("SELECT 1");
             ResultSet rs = stmt.executeQuery()) {
            return rs.next() && rs.getInt(1) == 1;
        }
    }
}
