import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.InetSocketAddress;
import java.sql.*;
import java.util.*;

public class PortRequestServlet {

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(8083), 0);
        server.createContext("/port-request", new PortRequestHandler());
        server.createContext("/health", exchange -> {
            addCorsHeaders(exchange);
            if (exchange.getRequestMethod().equalsIgnoreCase("OPTIONS")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            sendResponse(exchange, 200, "{\"status\":\"ok\",\"service\":\"port-request\"}");
        });
        server.setExecutor(null);
        server.start();
        System.out.println("PortRequestServlet running on port 8083");
    }

    static boolean isValidUpc(String upc) {
        return upc != null && upc.matches("[A-Za-z0-9-]{4,30}");
    }

    static class PortRequestHandler implements HttpHandler {
        public void handle(HttpExchange exchange) throws IOException {
            addCorsHeaders(exchange);

            if (exchange.getRequestMethod().equalsIgnoreCase("OPTIONS")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }

            try {
                if (exchange.getRequestMethod().equalsIgnoreCase("POST")) {
                    handlePost(exchange);
                } else if (exchange.getRequestMethod().equalsIgnoreCase("GET")) {
                    handleGet(exchange);
                } else if (exchange.getRequestMethod().equalsIgnoreCase("PUT")) {
                    handlePut(exchange);
                } else if (exchange.getRequestMethod().equalsIgnoreCase("DELETE")) {
                    handleDelete(exchange);
                } else {
                    sendResponse(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
                }
            } catch (Exception e) {
                e.printStackTrace();
                sendResponse(exchange, 500, "{\"error\":\"Internal server error\"}");
            }
        }

        private void handlePost(HttpExchange exchange) throws IOException {
            String body = readBody(exchange);

            String userIdRaw   = extractField(body, "userId");
            String mobile      = extractField(body, "mobile");
            String current     = extractField(body, "currentNetwork");
            String newNetwork  = extractField(body, "newNetwork");
            String upc         = extractField(body, "upc");
            String notes       = extractField(body, "notes");

            int userId;
            try {
                userId = Integer.parseInt(userIdRaw.trim());
            } catch (NumberFormatException e) {
                sendResponse(exchange, 400, "{\"error\":\"Invalid or missing userId. Please login again.\"}");
                return;
            }

            if (mobile.isEmpty() || current.isEmpty() || newNetwork.isEmpty() || upc.isEmpty()) {
                sendResponse(exchange, 400, "{\"error\":\"Mobile, networks and UPC code are required\"}");
                return;
            }
            if (!mobile.matches("[0-9]{10,15}")) {
                sendResponse(exchange, 400, "{\"error\":\"Invalid mobile number (10-15 digits required)\"}");
                return;
            }
            if (current.equals(newNetwork)) {
                sendResponse(exchange, 400, "{\"error\":\"Current and new network must be different\"}");
                return;
            }
            if (current.length() > 50 || newNetwork.length() > 50) {
                sendResponse(exchange, 400, "{\"error\":\"Network names must be 50 characters or less\"}");
                return;
            }
            if (!isValidUpc(upc)) {
                sendResponse(exchange, 400, "{\"error\":\"Invalid UPC code (4-30 letters/digits/dash)\"}");
                return;
            }
            if (notes.length() > 1000) {
                sendResponse(exchange, 400, "{\"error\":\"Notes must be 1000 characters or less\"}");
                return;
            }

            try (Connection conn = DatabaseConnection.getConnection()) {
                // Duplicate guard: same user + mobile + route already Pending
                try (PreparedStatement dup = conn.prepareStatement(
                        "SELECT 1 FROM mnp_requests WHERE user_id = ? AND mobile = ? " +
                        "AND current_network = ? AND new_network = ? AND status = 'Pending' LIMIT 1")) {
                    dup.setInt(1, userId);
                    dup.setString(2, mobile);
                    dup.setString(3, current);
                    dup.setString(4, newNetwork);
                    ResultSet drs = dup.executeQuery();
                    if (drs.next()) {
                        sendResponse(exchange, 409,
                            "{\"error\":\"You already have a Pending request for this number and route\"}");
                        return;
                    }
                }

                // Insert with retry on request_id collision (max 5 attempts)
                SQLException lastErr = null;
                for (int attempt = 0; attempt < 5; attempt++) {
                    String requestId = "MNP-" + (1000 + new Random().nextInt(9000))
                        + (System.currentTimeMillis() % 10000);
                    // Keep within VARCHAR(20): e.g. MNP-12345678 (12 chars)
                    requestId = requestId.substring(0, Math.min(requestId.length(), 20));
                    try {
                        String sql = "INSERT INTO mnp_requests " +
                            "(request_id, user_id, mobile, current_network, new_network, upc_code, notes) " +
                            "VALUES (?, ?, ?, ?, ?, ?, ?)";
                        PreparedStatement ps = conn.prepareStatement(sql);
                        ps.setString(1, requestId);
                        ps.setInt(2, userId);
                        ps.setString(3, mobile);
                        ps.setString(4, current);
                        ps.setString(5, newNetwork);
                        ps.setString(6, upc);
                        ps.setString(7, notes.isEmpty() ? null : notes);
                        ps.executeUpdate();
                        sendResponse(exchange, 200,
                            "{\"message\":\"Request submitted\",\"requestId\":\"" + escape(requestId) + "\"}");
                        return;
                    } catch (SQLException e) {
                        String m = e.getMessage() == null ? "" : e.getMessage();
                        if (m.contains("Duplicate") && m.contains("request_id")) {
                            lastErr = e; // retry with a fresh id
                            continue;
                        }
                        throw e;
                    }
                }
                if (lastErr != null) lastErr.printStackTrace();
                sendResponse(exchange, 500, "{\"error\":\"Could not generate a unique request ID, please retry\"}");
                return;

            } catch (SQLException e) {
                e.printStackTrace();
                if (e.getMessage() != null && e.getMessage().contains("foreign key")) {
                    sendResponse(exchange, 400, "{\"error\":\"Invalid user. Please login again.\"}");
                } else {
                    sendResponse(exchange, 500, "{\"error\":\"Database error\"}");
                }
            }
        }

        private void handleGet(HttpExchange exchange) throws IOException {
            Map<String, String> params = queryParams(exchange.getRequestURI().getRawQuery());
            String userIdParam = params.get("userId");
            String requestIdParam = params.get("requestId");

            try (Connection conn = DatabaseConnection.getConnection()) {
                if (requestIdParam != null && !requestIdParam.isEmpty()) {
                    String sql = "SELECT request_id, user_id, mobile, current_network, new_network, upc_code, notes, status, submitted_at " +
                                 "FROM mnp_requests WHERE request_id = ?";
                    PreparedStatement ps = conn.prepareStatement(sql);
                    ps.setString(1, requestIdParam);
                    ResultSet rs = ps.executeQuery();
                    if (rs.next()) {
                        // Ownership check: if caller supplies userId, it must own the request
                        if (userIdParam != null && !userIdParam.isEmpty()) {
                            int callerId = Integer.parseInt(userIdParam);
                            if (rs.getInt("user_id") != callerId) {
                                sendResponse(exchange, 403, "{\"error\":\"Not authorized to view this request\"}");
                                return;
                            }
                        }
                        sendResponse(exchange, 200, rowToJson(rs));
                    } else {
                        sendResponse(exchange, 404, "{\"error\":\"Request ID not found\"}");
                    }
                } else if (userIdParam != null && !userIdParam.isEmpty()) {
                    int userId = Integer.parseInt(userIdParam);
                    String sql = "SELECT request_id, user_id, mobile, current_network, new_network, upc_code, notes, status, submitted_at " +
                                 "FROM mnp_requests WHERE user_id = ? ORDER BY submitted_at DESC";
                    PreparedStatement ps = conn.prepareStatement(sql);
                    ps.setInt(1, userId);
                    ResultSet rs = ps.executeQuery();
                    StringBuilder sb = new StringBuilder("[");
                    boolean first = true;
                    while (rs.next()) {
                        if (!first) sb.append(",");
                        sb.append(rowToJson(rs));
                        first = false;
                    }
                    sb.append("]");
                    sendResponse(exchange, 200, sb.toString());
                } else {
                    sendResponse(exchange, 400, "{\"error\":\"Provide ?userId= or ?requestId=\"}");
                }
            } catch (NumberFormatException e) {
                try { sendResponse(exchange, 400, "{\"error\":\"Invalid userId\"}"); } catch (IOException ignored) {}
            } catch (SQLException e) {
                e.printStackTrace();
                sendResponse(exchange, 500, "{\"error\":\"Database error\"}");
            }
        }

        /** PUT /port-request?requestId=X&userId=Y {newNetwork?, notes?} — edit own Pending request. */
        private void handlePut(HttpExchange exchange) throws IOException {
            Map<String, String> params = queryParams(exchange.getRequestURI().getRawQuery());
            String requestIdParam = params.get("requestId");
            String userIdParam = params.get("userId");
            if (requestIdParam == null || requestIdParam.isEmpty()
                    || userIdParam == null || userIdParam.isEmpty()) {
                sendResponse(exchange, 400, "{\"error\":\"requestId and userId are required\"}");
                return;
            }
            String body = readBody(exchange);
            String newNetwork = extractField(body, "newNetwork");
            String notes = extractField(body, "notes");
            if (newNetwork.isEmpty() && notes.isEmpty() && !body.contains("notes")) {
                sendResponse(exchange, 400, "{\"error\":\"Nothing to update (send newNetwork and/or notes)\"}");
                return;
            }
            if (!newNetwork.isEmpty() && newNetwork.length() > 50) {
                sendResponse(exchange, 400, "{\"error\":\"New network must be 50 characters or less\"}");
                return;
            }
            if (notes.length() > 1000) {
                sendResponse(exchange, 400, "{\"error\":\"Notes must be 1000 characters or less\"}");
                return;
            }
            try (Connection conn = DatabaseConnection.getConnection()) {
                int userId = Integer.parseInt(userIdParam);
                PreparedStatement check = conn.prepareStatement(
                    "SELECT status, current_network FROM mnp_requests WHERE request_id = ? AND user_id = ?");
                check.setString(1, requestIdParam);
                check.setInt(2, userId);
                ResultSet rs = check.executeQuery();
                if (!rs.next()) {
                    sendResponse(exchange, 404, "{\"error\":\"Request not found\"}");
                    return;
                }
                if (!"Pending".equals(rs.getString("status"))) {
                    sendResponse(exchange, 409, "{\"error\":\"Only Pending requests can be edited\"}");
                    return;
                }
                if (!newNetwork.isEmpty() && newNetwork.equals(rs.getString("current_network"))) {
                    sendResponse(exchange, 400, "{\"error\":\"Current and new network must be different\"}");
                    return;
                }
                if (!newNetwork.isEmpty()) {
                    PreparedStatement up = conn.prepareStatement(
                        "UPDATE mnp_requests SET new_network = ?, notes = ? WHERE request_id = ? AND user_id = ?");
                    up.setString(1, newNetwork);
                    up.setString(2, notes.isEmpty() ? null : notes);
                    up.setString(3, requestIdParam);
                    up.setInt(4, userId);
                    up.executeUpdate();
                } else {
                    PreparedStatement up = conn.prepareStatement(
                        "UPDATE mnp_requests SET notes = ? WHERE request_id = ? AND user_id = ?");
                    up.setString(1, notes.isEmpty() ? null : notes);
                    up.setString(2, requestIdParam);
                    up.setInt(3, userId);
                    up.executeUpdate();
                }
                sendResponse(exchange, 200, "{\"message\":\"Request updated\"}");
            } catch (NumberFormatException e) {
                sendResponse(exchange, 400, "{\"error\":\"Invalid userId\"}");
            } catch (SQLException e) {
                e.printStackTrace();
                sendResponse(exchange, 500, "{\"error\":\"Database error\"}");
            }
        }

        /** DELETE /port-request?requestId=X&userId=Y — user cancels own Pending request. */
        private void handleDelete(HttpExchange exchange) throws IOException {
            Map<String, String> params = queryParams(exchange.getRequestURI().getRawQuery());
            String requestIdParam = params.get("requestId");
            String userIdParam = params.get("userId");
            if (requestIdParam == null || requestIdParam.isEmpty()
                    || userIdParam == null || userIdParam.isEmpty()) {
                sendResponse(exchange, 400, "{\"error\":\"requestId and userId are required\"}");
                return;
            }
            try (Connection conn = DatabaseConnection.getConnection()) {
                int userId = Integer.parseInt(userIdParam);
                PreparedStatement check = conn.prepareStatement(
                    "SELECT status FROM mnp_requests WHERE request_id = ? AND user_id = ?");
                check.setString(1, requestIdParam);
                check.setInt(2, userId);
                ResultSet rs = check.executeQuery();
                if (!rs.next()) {
                    sendResponse(exchange, 404, "{\"error\":\"Request not found\"}");
                    return;
                }
                if (!"Pending".equals(rs.getString("status"))) {
                    sendResponse(exchange, 409, "{\"error\":\"Only Pending requests can be cancelled\"}");
                    return;
                }
                PreparedStatement del = conn.prepareStatement(
                    "DELETE FROM mnp_requests WHERE request_id = ? AND user_id = ?");
                del.setString(1, requestIdParam);
                del.setInt(2, userId);
                del.executeUpdate();
                sendResponse(exchange, 200, "{\"message\":\"Request cancelled\"}");
            } catch (NumberFormatException e) {
                sendResponse(exchange, 400, "{\"error\":\"Invalid userId\"}");
            } catch (SQLException e) {
                e.printStackTrace();
                sendResponse(exchange, 500, "{\"error\":\"Database error\"}");
            }
        }
    }

    static String rowToJson(ResultSet rs) throws SQLException {
        String submitted = rs.getTimestamp("submitted_at") != null
                ? rs.getTimestamp("submitted_at").toString() : "";
        String notes = rs.getString("notes");
        if (notes == null) notes = "";
        return String.format(
            "{\"requestId\":\"%s\",\"userId\":%d,\"mobile\":\"%s\",\"currentNetwork\":\"%s\"," +
            "\"newNetwork\":\"%s\",\"upc\":\"%s\",\"upcCode\":\"%s\",\"notes\":\"%s\"," +
            "\"status\":\"%s\",\"submittedAt\":\"%s\"}",
            escape(rs.getString("request_id")),
            rs.getInt("user_id"),
            escape(rs.getString("mobile")),
            escape(rs.getString("current_network")),
            escape(rs.getString("new_network")),
            escape(rs.getString("upc_code")),
            escape(rs.getString("upc_code")),
            escape(notes),
            escape(rs.getString("status")),
            escape(submitted));
    }

    static Map<String, String> queryParams(String rawQuery) {
        Map<String, String> map = new HashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) return map;
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            try {
                if (idx > 0) {
                    String k = java.net.URLDecoder.decode(pair.substring(0, idx), "UTF-8");
                    String v = java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8");
                    map.put(k, v);
                }
            } catch (Exception ignored) {}
        }
        return map;
    }

    static String readBody(HttpExchange exchange) throws IOException {
        BufferedReader reader = new BufferedReader(
            new InputStreamReader(exchange.getRequestBody(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) sb.append(line);
        return sb.toString();
    }

    /** Robust extractor: handles "field": "value", "field": 123, and spaces. */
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
                if (c == '\\' && i + 1 < json.length()) {
                    sb.append(json.charAt(i + 1));
                    i += 2;
                } else if (c == '"') {
                    break;
                } else {
                    sb.append(c);
                    i++;
                }
            }
            return sb.toString().trim();
        } else {
            // number / boolean / null until , or }
            int j = i;
            while (j < json.length() && json.charAt(j) != ',' && json.charAt(j) != '}') j++;
            String val = json.substring(i, j).trim();
            if (val.startsWith("\"")) val = val.substring(1);
            if (val.endsWith("\"")) val = val.substring(0, val.length() - 1);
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
        exchange.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        exchange.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type");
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
