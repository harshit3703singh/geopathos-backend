@echo off
title GeoPathos AI/ML Bridge Service (Port 8001)
echo ======================================================
echo   GeoPathos AI/ML Bridge Service (FastAPI)
echo   Health:  http://127.0.0.1:8001/health
echo   Predict: http://127.0.0.1:8001/predict
echo ======================================================
cd /d "%~dp0ml-service"
set "PY_CMD=python"
if exist "%LOCALAPPDATA%\Programs\Python\Python311\python.exe" (
    set "PY_CMD=%LOCALAPPDATA%\Programs\Python\Python311\python.exe"
)
echo Using Python: %PY_CMD%
"%PY_CMD%" -m uvicorn main:app --host 127.0.0.1 --port 8001
pause
