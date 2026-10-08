@echo off
REM MNP Management System - build + start all 4 backend services
REM Run from the project root: start-all.bat
setlocal

cd /d "%~dp0backend"
if not exist "lib\mysql-connector-j-8.4.0.jar" (
  echo [ERROR] lib\mysql-connector-j-8.4.0.jar not found. Run from project root.
  exit /b 1
)

echo [1/2] Compiling...
javac -cp "lib/mysql-connector-j-8.4.0.jar;." DatabaseConnection.java PasswordUtil.java RegisterServlet.java LoginServlet.java PortRequestServlet.java AdminServlet.java FrontendServer.java
if errorlevel 1 (
  echo [ERROR] Compilation failed.
  exit /b 1
)

echo [2/2] Starting services (each in its own window)...
start "MNP-register (8081)" java -cp "lib/mysql-connector-j-8.4.0.jar;." RegisterServlet
start "MNP-login (8082)" java -cp "lib/mysql-connector-j-8.4.0.jar;." LoginServlet
start "MNP-port (8083)" java -cp "lib/mysql-connector-j-8.4.0.jar;." PortRequestServlet
start "MNP-admin (8084)" java -cp "lib/mysql-connector-j-8.4.0.jar;." AdminServlet
start "MNP-website (8000)" java -cp "lib/mysql-connector-j-8.4.0.jar;." FrontendServer 8000 ..

echo Done. Website: http://localhost:8000/index.html
echo Services: 8081/register 8082/login 8083/port-request 8084/admin-*
endlocal
