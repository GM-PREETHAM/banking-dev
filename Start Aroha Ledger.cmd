@echo off
setlocal
cd /d "%~dp0"
title Aroha Ledger - local demo
docker info >nul 2>&1
if errorlevel 1 (
  echo Starting Docker Desktop...
  docker desktop start --timeout 120 || goto failed
)
docker compose up -d --wait || goto failed
call :ready
if not errorlevel 1 goto open
echo Starting Aroha Ledger. Keep the new server window open.
start "Aroha Ledger server" powershell.exe -NoProfile -NoExit -File ".\start-api.ps1"
for /l %%i in (1,1,45) do (
  timeout /t 2 /nobreak >nul
  call :ready
  if not errorlevel 1 goto open
)
:failed
echo Startup failed. Check Docker Desktop and the server window.
pause
exit /b 1
:ready
curl.exe -fsS --max-time 3 http://127.0.0.1:18080/api/status 2>nul | findstr /c:"INR" >nul
exit /b %errorlevel%
:open
start "" "http://127.0.0.1:18080/"
exit /b 0
