#!/bin/sh
# MNP Management System - build + start all 4 backend services (macOS/Linux/Git Bash)
# Usage: sh start-all.sh
set -e
cd "$(dirname "$0")/backend"

if [ ! -f "lib/mysql-connector-j-8.4.0.jar" ]; then
  echo "[ERROR] lib/mysql-connector-j-8.4.0.jar not found."
  exit 1
fi

echo "[1/2] Compiling..."
javac -cp "lib/mysql-connector-j-8.4.0.jar:." DatabaseConnection.java PasswordUtil.java RegisterServlet.java LoginServlet.java PortRequestServlet.java AdminServlet.java FrontendServer.java

echo "[2/2] Starting services in background..."
java -cp "lib/mysql-connector-j-8.4.0.jar:." RegisterServlet > register.log 2>&1 &
java -cp "lib/mysql-connector-j-8.4.0.jar:." LoginServlet > login.log 2>&1 &
java -cp "lib/mysql-connector-j-8.4.0.jar:." PortRequestServlet > port.log 2>&1 &
java -cp "lib/mysql-connector-j-8.4.0.jar:." AdminServlet > admin.log 2>&1 &
java -cp "lib/mysql-connector-j-8.4.0.jar:." FrontendServer 8000 .. > frontend.log 2>&1 &

echo "Done. Website: http://localhost:8000/index.html  Ports: 8081 8082 8083 8084. Logs: backend/*.log"
