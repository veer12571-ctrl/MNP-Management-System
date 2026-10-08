import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.InetSocketAddress;
import java.sql.*;
import java.util.*;

public class AdminServlet {

    private static final Set<String> VALID_STATUSES = new HashSet<>(
        Arrays.asList("Pending", "Approved", "Rejected", "Completed"));

    /** Simple in-memory admin sessions: token -> expiry epoch millis (12h). */
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> ADMIN_TOKENS =
        new java.util.concurrent.ConcurrentHashMap<>();
    private static final long ADMIN_SESSION_MS = 12L * 60 * 60 * 1000;

    static String issueAdminToken() {
        String token = java.util.UUID.randomUUID().toString() + java.util.UUID.randomUUID().toString().replace("-", "");
        ADMIN_TOKENS.put(token, System.currentTimeMillis() + ADMIN_SESSION_MS);
        return token;
    }

    static boolean isAuthorized(HttpExchange exchange) {
        String token = exchange.getRequestHeaders().getFirst("X-Admin-Token");
        if (token == null || token.isEmpty()) {
            // Fallback: ?adminToken= query param (for simple fetch calls)
            String raw = exchange.getRequestURI().getRawQuery();
            if (raw != null) {
                for (String pair : raw.split("&")) {
                    int idx = pair.indexOf('=');
                    if (idx > 0) {
                        try {
                            String k = java.net.URLDecoder.decode(pair.substring(0, idx), "UTF-8");
                            if (k.equals("adminToken")) {
                                token = java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8");
                                break;
                            }
                        } catch (Exception ignored) {}
                    }
                }
            }
        }
        if (token == null || token.isEmpty()) return false;
        Long exp = ADMIN_TOKENS.get(token);
        if (exp == null) return false;
        if (System.currentTimeMillis() > exp) {
            ADMIN_TOKENS.remove(token);
            return false;
        }
        return true;
    }

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(8084), 0);
        server.createContext("/admin-login", new AdminLoginHandler());
        server.createContext("/admin-requests", new AdminListHandler());
        server.createContext("/admin-update", new AdminUpdateHandler());
        server.createContext("/health", exchange -> {
            addCorsHeaders(exchange);
            if (exchange.getRequestMethod().equalsIgnoreCase("OPTIONS")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            sendResponse(exchange, 200, "{\"status\":\"ok\",\"service\":\"admin\"}");
        });
        server.setExecutor(null);
        server.start();
        System.out.println("AdminServlet running on port 8084");
    }

    // ---------- POST /admin-login {username, password} ----------
    static class AdminLoginHandler implements HttpHandler {
        public void handle(HttpExchange exchange) throws IOException {
            addCorsHeaders(exchange);
            if (exchange.getRequestMethod().equalsIgnoreCase("OPTIONS")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!exchange.getRequestMethod().equalsIgnoreCase("POST")) {
                sendResponse(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
                return;
            }
            String body = readBody(exchange);
            String username = extractField(body, "username");
            String password = extractField(body, "password");

            if (username.isEmpty() || password.isEmpty()) {
                sendResponse(exchange, 400, "{\"error\":\"Username and password are required\"}");
                return;
            }

            try (Connection conn = DatabaseConnection.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "SELECT full_name, password AS stored_pw FROM admin WHERE username = ?");
                ps.setString(1, username);
                ResultSet rs = ps.executeQuery();
                if (rs.next() && PasswordUtil.matches(password, rs.getString("stored_pw"))) {
                    String name = rs.getString("full_name");
                    if (!PasswordUtil.isHashed(rs.getString("stored_pw"))) {
                        try (PreparedStatement up = conn.prepareStatement(
                                "UPDATE admin SET password = ? WHERE username = ?")) {
                            up.setString(1, PasswordUtil.hash(password));
                            up.setString(2, username);
                            up.executeUpdate();
                        } catch (SQLException ignored) {}
                    }
                    sendResponse(exchange, 200,
                        "{\"message\":\"Admin login successful\",\"fullName\":\"" + escape(name) +
                        "\",\"adminToken\":\"" + issueAdminToken() + "\"}");
                } else {
                    sendResponse(exchange, 401, "{\"error\":\"Invalid admin credentials\"}");
                }
            } catch (SQLException e) {
                e.printStackTrace();
                sendResponse(exchange, 500, "{\"error\":\"Database error\"}");
            }
        }
    }

    // ---------- GET /admin-requests -> all requests with user name ----------
    static class AdminListHandler implements HttpHandler {
        public void handle(HttpExchange exchange) throws IOException {
            addCorsHeaders(exchange);
            if (exchange.getRequestMethod().equalsIgnoreCase("OPTIONS")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!exchange.getRequestMethod().equalsIgnoreCase("GET")) {
                sendResponse(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
                return;
            }
            if (!isAuthorized(exchange)) {
                sendResponse(exchange, 401, "{\"error\":\"Admin login required\"}");
                return;
            }
            try (Connection conn = DatabaseConnection.getConnection()) {
                // Optional filters: ?status=Pending&search=mnp&limit=100&offset=0
                String rawQuery = exchange.getRequestURI().getRawQuery();
                String statusFilter = paramValue(rawQuery, "status");
                String search = paramValue(rawQuery, "search");
                int limit = parseLimit(paramValue(rawQuery, "limit"), 200);
                int offset = parseLimit(paramValue(rawQuery, "offset"), 0);
                StringBuilder sql = new StringBuilder(
                    "SELECT r.request_id, r.user_id, u.full_name AS user_name, " +
                    "r.mobile, r.current_network, r.new_network, r.upc_code, r.notes, " +
                    "r.status, r.submitted_at " +
                    "FROM mnp_requests r LEFT JOIN users u ON r.user_id = u.id");
                java.util.List<String> conds = new java.util.ArrayList<>();
                java.util.List<String> strParams = new java.util.ArrayList<>();
                if (statusFilter != null && VALID_STATUSES.contains(statusFilter)) {
                    conds.add("r.status = ?");
                    strParams.add(statusFilter);
                }
                if (search != null && !search.trim().isEmpty()) {
                    conds.add("(r.request_id LIKE ? OR r.mobile LIKE ? OR u.full_name LIKE ? OR r.upc_code LIKE ?)");
                    String like = "%" + search.trim() + "%";
                    strParams.add(like); strParams.add(like); strParams.add(like); strParams.add(like);
                }
                if (!conds.isEmpty()) sql.append(" WHERE ").append(String.join(" AND ", conds));
                sql.append(" ORDER BY r.submitted_at DESC LIMIT ? OFFSET ?");
                PreparedStatement ps = conn.prepareStatement(sql.toString());
                int i = 1;
                for (String p : strParams) ps.setString(i++, p);
                ps.setInt(i++, limit);
                ps.setInt(i, offset);
                ResultSet rs = ps.executeQuery();
                StringBuilder sb = new StringBuilder("[");
                boolean first = true;
                while (rs.next()) {
                    if (!first) sb.append(",");
                    String submitted = rs.getTimestamp("submitted_at") != null
                            ? rs.getTimestamp("submitted_at").toString() : "";
                    String notes = rs.getString("notes");
                    if (notes == null) notes = "";
                    String userName = rs.getString("user_name");
                    if (userName == null) userName = "";
                    sb.append(String.format(
                        "{\"requestId\":\"%s\",\"userId\":%d,\"userName\":\"%s\"," +
                        "\"mobile\":\"%s\",\"currentNetwork\":\"%s\",\"newNetwork\":\"%s\"," +
                        "\"upc\":\"%s\",\"upcCode\":\"%s\",\"notes\":\"%s\"," +
                        "\"status\":\"%s\",\"submittedAt\":\"%s\"}",
                        escape(rs.getString("request_id")),
                        rs.getInt("user_id"),
                        escape(userName),
                        escape(rs.getString("mobile")),
                        escape(rs.getString("current_network")),
                        escape(rs.getString("new_network")),
                        escape(rs.getString("upc_code")),
                        escape(rs.getString("upc_code")),
                        escape(notes),
                        escape(rs.getString("status")),
                        escape(submitted)));
                    first = false;
                }
                sb.append("]");
                sendResponse(exchange, 200, sb.toString());
            } catch (SQLException e) {
                e.printStackTrace();
                sendResponse(exchange, 500, "{\"error\":\"Database error\"}");
            }
        }
    }

    // ---------- POST /admin-update {requestId, status} ----------
    static class AdminUpdateHandler implements HttpHandler {
        public void handle(HttpExchange exchange) throws IOException {
            addCorsHeaders(exchange);
            if (exchange.getRequestMethod().equalsIgnoreCase("OPTIONS")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!exchange.getRequestMethod().equalsIgnoreCase("POST")) {
                sendResponse(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
                return;
            }
            String body = readBody(exchange);
            String requestId = extractField(body, "requestId");
            String status = extractField(body, "status");

            if (requestId.isEmpty() || status.isEmpty()) {
                sendResponse(exchange, 400, "{\"error\":\"requestId and status are required\"}");
                return;
            }
            if (!VALID_STATUSES.contains(status)) {
                sendResponse(exchange, 400, "{\"error\":\"Invalid status. Use Pending/Approved/Rejected/Completed\"}");
                return;
            }

            // Auth check comes after parsing so error messages stay stable, but before any write.
            if (!isAuthorized(exchange)) {
                sendResponse(exchange, 401, "{\"error\":\"Admin login required\"}");
                return;
            }

            try (Connection conn = DatabaseConnection.getConnection()) {
                PreparedStatement ps = conn.prepareStatement(
                    "UPDATE mnp_requests SET status = ? WHERE request_id = ?");
                ps.setString(1, status);
                ps.setString(2, requestId);
                int updated = ps.executeUpdate();
                if (updated > 0) {
                    sendResponse(exchange, 200, "{\"message\":\"Status updated to " + escape(status) + "\"}");
                } else {
                    sendResponse(exchange, 404, "{\"error\":\"Request ID not found\"}");
                }
            } catch (SQLException e) {
                e.printStackTrace();
                sendResponse(exchange, 500, "{\"error\":\"Database error\"}");
            }
        }
    }

    static String paramValue(String rawQuery, String key) {
        if (rawQuery == null || rawQuery.isEmpty()) return null;
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                try {
                    String k = java.net.URLDecoder.decode(pair.substring(0, idx), "UTF-8");
                    if (k.equals(key)) {
                        return java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8");
                    }
                } catch (Exception ignored) {}
            }
        }
        return null;
    }

    static int parseLimit(String raw, int def) {
        try {
            int v = Integer.parseInt(raw);
            if (v < 0) return def;
            return Math.min(v, 500);
        } catch (Exception e) {
            return def;
        }
    }

    static String readBody(HttpExchange exchange) throws IOException {        BufferedReader reader = new BufferedReader(
            new InputStreamReader(exchange.getRequestBody(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) sb.append(line);
        return sb.toString();
    }

    static String extractField(String json, String field) {
        if (json == null) return "";
        String key = "\"" + field + "\"";
        int idx = json.indexOf(key);
        if (idx < 0) return "";
        int colon = json.indexOf(":", idx + key.length());
        if (colon < 0) return "";
        int i = colon + 1;
        while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
        if (i >= json.length()) return "";
        if (json.charAt(i) == '"') {
            i++;
            StringBuilder sb = new StringBuilder();
            while (i < json.length()) {
                char c = json.charAt(i);
                if (c == '\\' && i + 1 < json.length()) { sb.append(json.charAt(i + 1)); i += 2; }
                else if (c == '"') break;
                else { sb.append(c); i++; }
            }
            return sb.toString().trim();
        } else {
            int j = i;
            while (j < json.length() && json.charAt(j) != ',' && json.charAt(j) != '}') j++;
            String val = json.substring(i, j).trim();
            if (val.equals("null")) return "";
            return val.trim();
        }
    }

    static String escape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", " ").replace("\r", " ");
    }

    static void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type, X-Admin-Token");
    }

    static void sendResponse(HttpExchange exchange, int status, String response) throws IOException {
        byte[] bytes = response.getBytes("UTF-8");
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        OutputStream os = exchange.getResponseBody();
        os.write(bytes);
        os.close();
    }
}
