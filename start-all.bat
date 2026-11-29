@echo off
REM MNP Management System - build and start the combined API + website server.
REM Run from the project root: start-all.bat
setlocal

cd /d "%~dp0backend"
if not exist "lib\mysql-connector-j-8.4.0.jar" (
  echo [ERROR] lib\mysql-connector-j-8.4.0.jar not found.
  exit /b 1
)

if not exist "classes" mkdir classes

echo [1/2] Compiling...
javac -encoding UTF-8 -cp "lib\mysql-connector-j-8.4.0.jar;." -d classes *.java
if errorlevel 1 (
  echo [ERROR] Compilation failed.
  exit /b 1
)

echo [2/2] Starting server (website + API on one port)...
start "MNP-Server (8080)" java -cp "classes;lib\mysql-connector-j-8.4.0.jar" MnpApplication 8080 ..

echo Done. Website and API: http://localhost:8080/
echo Health: http://localhost:8080/api/health  DB health: http://localhost:8080/api/db-health
echo Set DB_URL / DB_USER / DB_PASS as environment variables, or create backend\config.properties.
endlocal
