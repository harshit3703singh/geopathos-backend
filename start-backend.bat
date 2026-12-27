@echo off
setlocal enabledelayedexpansion
title GeoPathos Spring Boot Backend (Port 8000)
echo ======================================================
echo   GeoPathos AI Health Monitor — Spring Boot Backend
echo   Dashboard: http://localhost:8000
echo   API Docs:  http://localhost:8000/api-docs.html
echo   ESP32 API: http://192.168.4.2:8000/predict
echo   Storage:   PostgreSQL (default; loads ..\.env — use memory profile to run offline)
echo ======================================================
cd /d "%~dp0backend"
if exist "target\geopathos-backend-1.0.0.jar" (
    echo Launching prebuilt JAR...
    java -jar "target\geopathos-backend-1.0.0.jar"
    goto :end
)

set "MVN_CMD="
where mvn >nul 2>nul && set "MVN_CMD=mvn"
if not defined MVN_CMD (
    for /d %%D in ("%USERPROFILE%\.m2\wrapper\dists\apache-maven-*") do (
        for /d %%H in ("%%D\*") do (
            if exist "%%H\bin\mvn.cmd" set "MVN_CMD=%%H\bin\mvn.cmd"
        )
    )
)
if not defined MVN_CMD (
    echo ERROR: Maven not found. Install Maven or add it to PATH, then run:
    echo   mvn spring-boot:run
    pause
    exit /b 1
)
echo Using Maven: %MVN_CMD%
call "%MVN_CMD%" spring-boot:run
:end
pause
