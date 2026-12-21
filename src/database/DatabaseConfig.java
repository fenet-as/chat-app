package database;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/**
 * Immutable PostgreSQL connection configuration loaded from environment variables
 * or an optional local {@code .env} file without hardcoding production credentials.
 */
public final class DatabaseConfig {
    public static final String DEFAULT_HOST = "localhost";
    public static final String DEFAULT_PORT = "5432";
    public static final String DEFAULT_DB_NAME = "chat_app";
    public static final String DEFAULT_USER = "postgres";
    public static final int DEFAULT_CONNECT_TIMEOUT_SECONDS = 5;

    private final String url;
    private final String username;
    private final String password;
    private final int connectTimeoutSeconds;

    private DatabaseConfig(String url, String username, String password, int connectTimeoutSeconds) {
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalArgumentException("JDBC URL must not be empty");
        }
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("Database username must not be empty");
        }
        if (password == null) {
            throw new IllegalArgumentException("Database password must not be null");
        }
        if (connectTimeoutSeconds <= 0) {
            throw new IllegalArgumentException("Connect timeout must be positive");
        }
        this.url = url.trim();
        this.username = username.trim();
        this.password = password;
        this.connectTimeoutSeconds = connectTimeoutSeconds;
    }

    /**
     * Creates an explicit configuration (primarily for programmatic setup and tests).
     */
    public static DatabaseConfig of(String url, String username, String password) {
        return new DatabaseConfig(url, username, password, DEFAULT_CONNECT_TIMEOUT_SECONDS);
    }

    /**
     * Creates an explicit configuration with a custom connection timeout in seconds.
     */
    public static DatabaseConfig of(String url, String username, String password, int connectTimeoutSeconds) {
        return new DatabaseConfig(url, username, password, connectTimeoutSeconds);
    }

    /**
     * Loads configuration from OS environment variables, falling back to {@code .env}
     * in the current working directory when present.
     */
    public static DatabaseConfig fromEnvironment() {
        return fromEnvironment(System.getenv(), Paths.get(".env"));
    }

    /**
     * Loads configuration from an explicit environment map and optional {@code .env} path.
     */
    public static DatabaseConfig fromEnvironment(Map<String, String> env, Path dotenvPath) {
        Map<String, String> safeEnv = (env != null) ? env : Collections.emptyMap();
        Map<String, String> dotenv = loadDotenv(dotenvPath);

        String explicitUrl = resolveValue("DB_URL", safeEnv, dotenv);
        String host = resolveValueOrDefault("DB_HOST", safeEnv, dotenv, DEFAULT_HOST);
        String port = resolveValueOrDefault("DB_PORT", safeEnv, dotenv, DEFAULT_PORT);
        String dbName = resolveValueOrDefault("DB_NAME", safeEnv, dotenv, DEFAULT_DB_NAME);
        String user = resolveValueOrDefault("DB_USER", safeEnv, dotenv, DEFAULT_USER);
        String password = resolveValue("DB_PASSWORD", safeEnv, dotenv);

        if (password == null) {
            throw new IllegalStateException(
                    "Database password is not configured. Set DB_PASSWORD as an environment variable or in .env."
            );
        }

        String url = (explicitUrl != null && !explicitUrl.isEmpty())
                ? explicitUrl
                : buildJdbcUrl(host, port, dbName);

        return new DatabaseConfig(url, user, password, DEFAULT_CONNECT_TIMEOUT_SECONDS);
    }

    public static String buildJdbcUrl(String host, String port, String dbName) {
        return "jdbc:postgresql://" + host.trim() + ":" + port.trim() + "/" + dbName.trim();
    }

    public String getUrl() {
        return url;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public int getConnectTimeoutSeconds() {
        return connectTimeoutSeconds;
    }

    /**
     * Converts credentials and timeout options into JDBC {@link Properties}.
     */
    public Properties toJdbcProperties() {
        Properties props = new Properties();
        props.setProperty("user", username);
        props.setProperty("password", password);
        props.setProperty("connectTimeout", String.valueOf(connectTimeoutSeconds));
        props.setProperty("loginTimeout", String.valueOf(connectTimeoutSeconds));
        return props;
    }

    static Map<String, String> loadDotenv(Path path) {
        if (path == null || !Files.isRegularFile(path)) {
            return Collections.emptyMap();
        }
        Map<String, String> values = new HashMap<>();
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            for (String rawLine : lines) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int eqIndex = line.indexOf('=');
                if (eqIndex <= 0) {
                    continue;
                }
                String key = line.substring(0, eqIndex).trim();
                String value = stripMatchingQuotes(line.substring(eqIndex + 1).trim());
                values.put(key, value);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read .env file at " + path + ": " + e.getMessage(), e);
        }
        return values;
    }

    private static String resolveValue(String key, Map<String, String> env, Map<String, String> dotenv) {
        String envValue = env.get(key);
        if (envValue != null) {
            return envValue;
        }
        return dotenv.get(key);
    }

    private static String resolveValueOrDefault(
            String key,
            Map<String, String> env,
            Map<String, String> dotenv,
            String defaultValue
    ) {
        String resolved = resolveValue(key, env, dotenv);
        if (resolved == null || resolved.trim().isEmpty()) {
            return defaultValue;
        }
        return resolved.trim();
    }

    private static String stripMatchingQuotes(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }

    @Override
    public String toString() {
        return "DatabaseConfig{url='" + url + "', username='" + username + "', password='***'}";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DatabaseConfig)) return false;
        DatabaseConfig other = (DatabaseConfig) o;
        return connectTimeoutSeconds == other.connectTimeoutSeconds
                && Objects.equals(url, other.url)
                && Objects.equals(username, other.username)
                && Objects.equals(password, other.password);
    }

    @Override
    public int hashCode() {
        return Objects.hash(url, username, password, connectTimeoutSeconds);
    }
}
