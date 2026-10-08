import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.InetSocketAddress;
import java.sql.*;

public class LoginServlet {

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(8082), 0);
        server.createContext("/login", new LoginHandler());
        server.createContext("/health", exchange -> {
            addCorsHeaders(exchange);
            if (exchange.getRequestMethod().equals("OPTIONS")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            sendResponse(exchange, 200, "{\"status\":\"ok\",\"service\":\"login\"}");
        });
        server.setExecutor(null);
        server.start();
        System.out.println("LoginServlet running on port 8082");
    }

    static class LoginHandler implements HttpHandler {
        public void handle(HttpExchange exchange) throws IOException {
            addCorsHeaders(exchange);

            if (exchange.getRequestMethod().equals("OPTIONS")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }

            if (!exchange.getRequestMethod().equals("POST")) {
                sendResponse(exchange, 405, "Method Not Allowed");
                return;
            }

            String body = readBody(exchange);
            String email    = extractField(body, "email");
            String password = extractField(body, "password");

            if (email.isEmpty() || password.isEmpty()) {
                sendResponse(exchange, 400, "{\"error\":\"Email and password are required\"}");
                return;
            }
            if (!isValidEmail(email)) {
                sendResponse(exchange, 400, "{\"error\":\"Invalid email format\"}");
                return;
            }

            try (Connection conn = DatabaseConnection.getConnection()) {
                String sql = "SELECT id, full_name, password AS stored_pw FROM users WHERE email = ?";
                PreparedStatement ps = conn.prepareStatement(sql);
                ps.setString(1, email);
                ResultSet rs = ps.executeQuery();

                if (rs.next() && PasswordUtil.matches(password, rs.getString("stored_pw"))) {
                    int userId = rs.getInt("id");
                    String name = rs.getString("full_name");
                    // Transparent upgrade: migrate legacy plain-text password to hash
                    if (!PasswordUtil.isHashed(rs.getString("stored_pw"))) {
                        try (PreparedStatement up = conn.prepareStatement(
                                "UPDATE users SET password = ? WHERE id = ?")) {
                            up.setString(1, PasswordUtil.hash(password));
                            up.setInt(2, userId);
                            up.executeUpdate();
                        } catch (SQLException ignored) {}
                    }
                    String json = String.format(
                        "{\"message\":\"Login successful\",\"userId\":%d,\"fullName\":\"%s\"}",
                        userId, name.replace("\\", "").replace("\"", "").replace("\n", " ").replace("\r", " "));
                    sendResponse(exchange, 200, json);
                } else {
                    sendResponse(exchange, 401,
                        "{\"error\":\"Invalid email or password\"}");
                }

            } catch (SQLException e) {
                sendResponse(exchange, 500, "{\"error\":\"Database error\"}");
            }
        }
    }

    static String readBody(HttpExchange exchange) throws IOException {
        BufferedReader reader = new BufferedReader(
            new InputStreamReader(exchange.getRequestBody()));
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

    static boolean isValidEmail(String email) {
        if (email == null || email.length() < 5 || email.length() > 100) return false;
        return email.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    }

    static void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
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