import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class DatabaseConnection {

    private static final String URL;
    private static final String USER;
    private static final String PASS;

    static {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new RuntimeException("MySQL JDBC driver not found", e);
        }
        // Priority: env vars -> backend/config.properties -> built-in defaults.
        // Env names: DB_URL, DB_USER, DB_PASS (also MNP_DB_URL etc. accepted).
        java.util.Properties props = new java.util.Properties();
        try (java.io.InputStream in = new java.io.FileInputStream("config.properties")) {
            props.load(in);
        } catch (Exception ignored) {
            try (java.io.InputStream in = new java.io.FileInputStream("backend/config.properties")) {
                props.load(in);
            } catch (Exception ignored2) {}
        }
        String rawUrl = firstNonEmpty(env("DB_URL"), env("MNP_DB_URL"), props.getProperty("db.url"),
                "jdbc:mysql://localhost:3306/mnp_system");
        URL  = appendConnectionParams(rawUrl);
        USER = firstNonEmpty(env("DB_USER"), env("MNP_DB_USER"), props.getProperty("db.user"), "root");
        PASS = firstNonEmpty(env("DB_PASS"), env("MNP_DB_PASS"), props.getProperty("db.pass"), "root123");
    }

    /** Ensure MySQL 8 connection params so plain localhost setups just work. */
    static String appendConnectionParams(String url) {
        if (url == null) return url;
        if (url.contains("?")) return url; // caller supplied explicit params
        return url + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
    }

    public static Connection getConnection() throws SQLException {
        try {
            return DriverManager.getConnection(URL, USER, PASS);
        } catch (SQLException e) {
            System.err.println("[DB] Connection failed: url=" + URL + " user=" + USER + " -> " + e.getMessage());
            System.err.println("[DB] Hint: check backend/config.properties or env DB_URL/DB_USER/DB_PASS, "
                + "and ensure MySQL is running with database mnp_system (run backend/database.sql).");
            throw e;
        }
    }

    private static String env(String name) {
        String v = System.getenv(name);
        return (v == null || v.trim().isEmpty()) ? null : v.trim();
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }
}