import java.io.FileInputStream;
import java.io.InputStream;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;

/** JDBC connection factory. Credentials come from env vars or an untracked local properties file. */
public final class DatabaseConnection {

    private static final String URL;
    private static final String USER;
    private static final String PASS;

    static {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new ExceptionInInitializerError("MySQL JDBC driver not found on classpath");
        }

        Properties props = new Properties();
        String[] candidates = {"config.properties", "backend/config.properties"};
        for (String candidate : candidates) {
            try (InputStream in = new FileInputStream(candidate)) {
                props.load(in);
                break;
            } catch (Exception ignored) {
                // Try the next location.
            }
        }

        String rawUrl = firstNonEmpty(env("DB_URL"), env("MNP_DB_URL"), props.getProperty("db.url"),
                "jdbc:mysql://localhost:3306/mnp_system");
        URL = withConnectionParams(rawUrl);
        USER = firstNonEmpty(env("DB_USER"), env("MNP_DB_USER"), props.getProperty("db.user"), "root");
        PASS = firstNonEmpty(env("DB_PASS"), env("MNP_DB_PASS"), props.getProperty("db.pass"), "");
    }

    private DatabaseConnection() {}

    public static Connection getConnection() throws SQLException {
        Connection connection = DriverManager.getConnection(URL, USER, PASS);
        try (Statement statement = connection.createStatement()) {
            statement.execute("SET SESSION sql_mode = CONCAT(@@sql_mode, ',STRICT_ALL_TABLES')");
        } catch (SQLException ignored) {
            // Some managed MySQL services restrict session sql_mode changes.
        }
        return connection;
    }

    /** Used by the /api/db-health endpoint. Returns null when the database is reachable. */
    public static String check() {
        try (Connection connection = DriverManager.getConnection(URL, USER, PASS);
             Statement statement = connection.createStatement()) {
            statement.executeQuery("SELECT 1").close();
            return null;
        } catch (SQLException e) {
            return safeMessage(e);
        }
    }

    static String withConnectionParams(String url) {
        if (url == null || url.trim().isEmpty()) return url;
        String base = url.trim();
        if (!base.contains("?")) {
            return base + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
                    + "&characterEncoding=utf8&connectTimeout=5000";
        }
        StringBuilder sb = new StringBuilder(base);
        String[] required = {"allowPublicKeyRetrieval=true", "serverTimezone=UTC", "connectTimeout=5000"};
        for (String param : required) {
            if (!base.contains(param)) sb.append('&').append(param);
        }
        return sb.toString();
    }

    /** Never log credentials or a full JDBC URL that may embed them. */
    static String safeMessage(SQLException e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        String safe = message.replace(URL, "[jdbc-url]");
        return USER == null || USER.isEmpty() ? safe : safe.replace(USER, "[user]");
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null || value.trim().isEmpty() ? null : value.trim();
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) return value.trim();
        }
        return "";
    }
}
