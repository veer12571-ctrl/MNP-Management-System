import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.InetSocketAddress;
import java.sql.*;

public class RegisterServlet {

    public static void main(String[] args) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(8081), 0);
        server.createContext("/register", new RegisterHandler());
        server.createContext("/health", exchange -> {
            addCorsHeaders(exchange);
            if (exchange.getRequestMethod().equals("OPTIONS")) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            sendResponse(exchange, 200, "{\"status\":\"ok\",\"service\":\"register\"}");
        });
        server.setExecutor(null);
        server.start();
        System.out.println("RegisterServlet running on port 8081");
    }

    static class RegisterHandler implements HttpHandler {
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

            String fullName = extractField(body, "fullName");
            String email    = extractField(body, "email");
            String mobile   = extractField(body, "mobile");
            String password = extractField(body, "password");

            if (fullName.isEmpty() || email.isEmpty() || mobile.isEmpty() || password.isEmpty()) {
                sendResponse(exchange, 400, "{\"error\":\"All fields are required\"}");
                return;
            }
            if (fullName.length() < 2 || fullName.length() > 100) {
                sendResponse(exchange, 400, "{\"error\":\"Full name must be 2-100 characters\"}");
                return;
            }
            if (!isValidEmail(email)) {
                sendResponse(exchange, 400, "{\"error\":\"Invalid email format\"}");
                return;
            }
            if (!mobile.matches("[0-9]{10,15}")) {
                sendResponse(exchange, 400, "{\"error\":\"Invalid mobile number (10-15 digits required)\"}");
                return;
            }
            if (password.length() < 4 || password.length() > 128) {
                sendResponse(exchange, 400, "{\"error\":\"Password must be 4-128 characters\"}");
                return;
            }

            try (Connection conn = DatabaseConnection.getConnection()) {
                String sql = "INSERT INTO users (full_name, email, mobile, password) VALUES (?, ?, ?, ?)";
                PreparedStatement ps = conn.prepareStatement(sql);
                ps.setString(1, fullName);
                ps.setString(2, email);
                ps.setString(3, mobile);
                ps.setString(4, PasswordUtil.hash(password));
                ps.executeUpdate();

                sendResponse(exchange, 200, "{\"message\":\"Registration successful\"}");

            } catch (SQLException e) {
                String msg = e.getMessage();
                if (msg.contains("Duplicate")) {
                    sendResponse(exchange, 409, "{\"error\":\"Email already registered\"}");
                } else {
                    sendResponse(exchange, 500, "{\"error\":\"Database error\"}");
                }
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