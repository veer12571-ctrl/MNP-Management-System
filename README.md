# MNP Management System (Mobile Number Portability)

Keep your mobile number while switching networks. Users register, submit port requests, and track status. Admins review and approve/reject/complete requests.

## Stack

- Frontend: plain HTML + CSS (`css/style.css`) + JS (`js/script.js`, `fetch` API, `localStorage` session)
- Backend: Java `HttpServer`; production entry point is `backend/MnpApplication.java` (REST API + static site on one port)
- DB: MySQL (`backend/database.sql`), connector in `backend/lib/`
- Deployment: backend Docker image (`Dockerfile`), frontend static Vercel build (`vercel.json`, `scripts/build-frontend.js`)

## Project layout

```
index.html  login.html  register.html  dashboard.html
port-request.html  track-request.html  404.html
admin/admin-login.html  admin/admin-dashboard.html  admin/requests.html
css/style.css  js/config.js  js/script.js
backend/*.java  backend/database.sql  backend/migrations/001_upgrade.sql
backend/lib/mysql-connector-j-8.4.0.jar
Dockerfile  Dockerfile.vercel  docker-compose.yml  vercel.json  package.json
scripts/build-frontend.js  tests/ApiTests.java
start-all.bat  start-all.sh  .env.example  .gitignore
```

`RegisterServlet`, `LoginServlet`, `PortRequestServlet`, `AdminServlet`, and `FrontendServer` still contain their original standalone `main` methods for backwards compatibility. They are not used by `MnpApplication`, the Docker image, or the cloud deployment.

## Local development

1. **Database:** create the schema with `mysql -u root -p < backend/database.sql`, or run `backend/migrations/001_upgrade.sql` on an older database.
   Fresh installs seed `john@example.com / User@1234` and `admin / Admin@1234`. Existing databases keep their own credentials; legacy password rows are upgraded to PBKDF2 on the next successful login.
2. **Configuration:** copy `.env.example` to `.env` for local values, or export the variables in your shell. For a throwaway local properties file, copy `backend/config.example.properties` to `backend/config.properties`. Neither file is committed.
3. **Backend:** `sh start-all.sh` (Linux/macOS/Git Bash) or `start-all.bat` (Windows) compiles and starts the combined server. Defaults to `http://localhost:8080/`; set `PORT` to use another port.
4. **Frontend:** open `http://localhost:8080/` on the Java server. You can also serve the repository root with a static server; the default API base is the same-origin `/api`.

## Configuration

- `DB_URL`, `DB_USER`, `DB_PASS` are the production MySQL settings. They take precedence over `backend/config.properties`. Without any configuration the code falls back to `jdbc:mysql://localhost:3306/mnp_system`, user `root`, and an empty password; do not rely on that in production.
- `PORT` controls the HTTP listener (default `8080`). Hosting platforms usually inject it automatically; do not hard-code it in the container command.
- `WEB_ROOT` optionally overrides the static directory; the image sets it to `/app/web`.
- `CORS_ALLOW_ORIGIN` is a comma-separated allow-list. In production set it to the exact Vercel origin, for example `https://mnp-frontend.vercel.app`. The default `*` is local-development only.
- `MNP_API_BASE_URL` is the public backend API URL baked into the static Vercel build. Include the `/api` suffix, for example `https://mnp-api.onrender.com/api`. Leave it empty only when the Java server also serves the frontend from the same origin.
- Keep real passwords in environment variables or untracked local files. `.gitignore` excludes `.env`, `backend/config.properties`, `dist/`, and `node_modules/`; `.dockerignore` excludes them from backend images.

## API

The current API is served by `MnpApplication` under `/api`. Unprefixed paths are also registered for backwards compatibility.

| Method | URL | Body / Query | Notes |
|---|---|---|---|
| POST | `/api/register` | `{fullName,email,mobile,password}` | salted PBKDF2 hash; validated server-side |
| POST | `/api/login` | `{email,password}` | returns `{userId,fullName,token}`; migrates legacy passwords |
| POST | `/api/logout` | header `X-User-Token` | revokes the server-side session |
| POST | `/api/port-request` | `{userId,mobile,currentNetwork,newNetwork,upc,notes}` | networks must differ, mobile 10–15 digits, UPC 4–30 alnum/dash, notes ≤1000; 409 on duplicate Pending |
| PUT | `/api/port-request?requestId=&userId=` | `{newNetwork?,notes?}` | user edits own **Pending** request |
| GET | `/api/port-request?userId=` | — | list own requests |
| GET | `/api/port-request?requestId=&userId=` | — | single request; 403 if `userId` does not own it |
| DELETE | `/api/port-request?requestId=&userId=` | — | user cancels own **Pending** request |
| POST | `/api/admin-login` | `{username,password}` | staff only; returns `{fullName,adminToken}` (12h token) |
| POST | `/api/admin-logout` | header `X-Admin-Token` | revokes the admin session |
| GET | `/api/admin-requests` | header `X-Admin-Token`, optional `?status=&search=&limit=&offset=` | 401 without token; search covers ID/mobile/name/UPC |
| POST | `/api/admin-update` | header `X-Admin-Token`, `{requestId,status}` | `Pending/Approved/Rejected/Completed`; 401 without token |
| GET | `/api/admin-history?requestId=` | header `X-Admin-Token` | status history |
| GET | `/api/health` | — | `{success:true,status:"ok",service:"mnp-api"}` for uptime checks |
| GET | `/api/db-health` | — | returns 503 and a sanitized message if MySQL is unreachable |

## Backend Docker deployment

Build and run anywhere Docker is available (Render, Railway, Fly.io, a VPS, etc.):

```sh
docker build -t mnp-backend .
docker run -d --name mnp-backend \
  -p 8080:8080 \
  -e PORT=8080 \
  -e DB_URL='jdbc:mysql://db-host:3306/mnp_system' \
  -e DB_USER='mnp' \
  -e DB_PASS='your-database-password' \
  -e CORS_ALLOW_ORIGIN='https://your-project.vercel.app' \
  mnp-backend
```

On platforms that inject `PORT`, omit `-e PORT=8080` and map/expose the injected port. The container runs as a non-root user, uses a JRE-only runtime image, reads MySQL settings only from the environment, and serves static files from `/app/web` as a fallback.

`backend/database.sql` must be applied to the managed MySQL instance once before first use. The legacy `docker-compose.yml` is only for a local MySQL container and binds it to `127.0.0.1`.

## Vercel static frontend deployment

1. Deploy the backend first and note its public base URL, including `/api`.
2. In the Vercel project, add the build-time environment variable `MNP_API_BASE_URL`, for example `https://mnp-api.onrender.com/api`. This value is public by design; never put DB credentials in it.
3. Import the GitHub repository. `vercel.json` sets Framework to "Other", runs `npm run build`, and publishes `dist/`. The build copies only HTML/CSS/JS/admin assets and writes `dist/js/config.js` with the configured API base.
4. Set `CORS_ALLOW_ORIGIN` on the backend to the exact Vercel domain, including preview URLs you intend to use, then redeploy the backend.
5. Verify `https://your-project.vercel.app/` loads and `https://your-backend/api/health` returns `status:"ok"`.

For a local preview of the static build: `npm install` then `npm run build`; serve `dist/` with any static file server. `npm install` has no dependencies to fetch.

The optional `Dockerfile.vercel` remains available if you prefer Vercel's container runtime for a combined API + frontend deployment instead of the static setup above.

## Tests

With MySQL available and the server running on `http://localhost:8080/api`:

```sh
javac -encoding UTF-8 -cp "backend/lib/mysql-connector-j-8.4.0.jar" -d /tmp/mnp-classes backend/*.java
javac -encoding UTF-8 -cp "/tmp/mnp-classes:backend/lib/mysql-connector-j-8.4.0.jar" -d /tmp/mnp-tests tests/ApiTests.java
java -cp "/tmp/mnp-tests:/tmp/mnp-classes:backend/lib/*" ApiTests http://localhost:8080/api
```

On Windows replace `:` with `;` in classpaths. For older seeded databases, pass `MNP_TEST_ADMIN_USER=admin` and `MNP_TEST_ADMIN_PASS=<your-admin-password>`; the built-in test default matches the fresh schema. `MNP_TEST_BASE_URL` can replace the command-line base URL.

## Security notes

- Passwords: salted PBKDF2WithHmacSHA256 (150,000 iterations, 128-bit salt); legacy SHA-256-hex/plain rows auto-upgrade on next login.
- Validation: email, name, mobile, and password limits are enforced server-side as well as in the browser.
- Ownership: track/cancel enforce `userId` ownership (403/404 otherwise).
- XSS: the frontend escapes user data via `esc()` before `innerHTML`.
- Set a restrictive `CORS_ALLOW_ORIGIN`, serve HTTPS, and change the seeded admin password before any public deployment. This is still a college project: sessions use `localStorage` and there is no rate limiting.
