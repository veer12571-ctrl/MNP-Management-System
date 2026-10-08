# MNP Management System (Mobile Number Portability)

Keep your mobile number while switching networks. Users register, submit port requests, and track status. Admins review and approve/reject/complete requests.

## Stack

- Frontend: plain HTML + CSS (`css/style.css`) + JS (`js/script.js`, `fetch` API, `localStorage` session)
- Backend: Java `HttpServer` (no framework), 4 services + JDBC
- DB: MySQL (`backend/database.sql`), connector in `backend/lib/`

## Project layout

```
index.html  login.html  register.html  dashboard.html
port-request.html  track-request.html
admin/admin-login.html  admin/admin-dashboard.html  admin/requests.html
css/style.css  js/script.js
backend/*.java  backend/database.sql  backend/lib/mysql-connector-j-8.4.0.jar
start-all.bat  start-all.sh  .gitignore
```

## Quick start

1. **Database:** run `backend/database.sql` in MySQL Workbench.
   Seeds: user `john@example.com / 123456`, admin `admin / admin123`.
   Passwords are stored as SHA-256 hex (legacy plain-text rows auto-upgrade on next login).
   If your MySQL password differs, edit `backend/DatabaseConnection.java` (`USER`/`PASS`).
2. **Backend (Windows):** double-click `start-all.bat` — compiles and opens 4 windows:
   `8081/register`, `8082/login`, `8083/port-request`, `8084/admin-*`.
   Linux/macOS: `sh start-all.sh`. Manual equivalent:
   `javac -cp "lib/mysql-connector-j-8.4.0.jar:." *.java`, then one `java ... <Servlet>` per port.
3. **Frontend:** serve the folder (VS Code Live Server) and open `index.html`.
   Do not rely on `file://` alone if fetches are blocked — use a local server.

## API

| Method | URL | Body / Query | Notes |
|---|---|---|---|
| POST | `:8081/register` | `{fullName,email,mobile,password}` | salted PBKDF2 hash; email + field validated server-side |
| POST | `:8082/login` | `{email,password}` | returns `{userId,fullName}`; migrates legacy passwords |
| POST | `:8083/port-request` | `{userId,mobile,currentNetwork,newNetwork,upc,notes}` | networks must differ, mobile 10–15 digits, UPC 4–30 alnum/dash, notes ≤1000; 409 on duplicate Pending |
| PUT | `:8083/port-request?requestId=&userId=` | `{newNetwork?,notes?}` | user edits own **Pending** request |
| GET | `:8083/port-request?userId=` | — | list own requests |
| GET | `:8083/port-request?requestId=&userId=` | — | single request; 403 if `userId` does not own it |
| DELETE | `:8083/port-request?requestId=&userId=` | — | user cancels own **Pending** request |
| POST | `:8084/admin-login` | `{username,password}` | staff only; returns `{fullName,adminToken}` (12h token) |
| GET | `:8084/admin-requests` | header `X-Admin-Token`, optional `?status=&search=&limit=&offset=` | 401 without token; search covers ID/mobile/name/UPC |
| POST | `:8084/admin-update` | header `X-Admin-Token`, `{requestId,status}` | `Pending/Approved/Rejected/Completed`; 401 without token |
| GET | `:8081/health`, `:8082/health`, `:8083/health`, `:8084/health` | — | `{status:"ok",service:...}` for uptime checks |

## Configuration

- DB is resolved as: env `DB_URL` / `DB_USER` / `DB_PASS` → `backend/config.properties` → defaults (`localhost:3306/mnp_system`, `root`/`root123`).
  Copy `backend/config.example.properties` to `backend/config.properties` to use a file (do not commit real passwords).
- Optional MySQL via Docker: `docker compose up -d` (exposes `3307`), then set `DB_URL=jdbc:mysql://localhost:3307/mnp_system DB_USER=mnp DB_PASS=mnp123`.
- New pages/files: `404.html`, `docker-compose.yml`, `backend/config.example.properties`.

## Security notes

- Passwords: salted PBKDF2WithHmacSHA256 (65k iterations, per-user 128-bit salt, no deps); legacy SHA-256-hex/plain rows auto-upgrade on next login.
- Validation: email regex + name/mobile/password lengths enforced in `RegisterServlet`/`LoginServlet`, not just frontend.
- Tables: all request tables wrapped in `.table-wrapper` (`overflow-x:auto`) so the 7–9 column admin tables scroll on mobile.
- Ownership: track/cancel enforce `userId` ownership (403/404 otherwise).
- XSS: frontend escapes all user data via `esc()` before `innerHTML`.
- Still intentionally simple (college project): `CORS *`, `localStorage` session, no rate limiting/HTTPS. Harden before any public deployment.
