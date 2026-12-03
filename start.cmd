@echo off
setlocal
cd /d "%~dp0"

REM Windows PowerShell blocks .ps1 files by default (ExecutionPolicy Restricted).
REM This wrapper starts the setup script in a process-scoped Bypass policy without
REM changing the machine or current-user policy.
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0start.ps1"
set "EXIT_CODE=%ERRORLEVEL%"

if not "%EXIT_CODE%"=="0" (
  echo.
  echo Startup failed with exit code %EXIT_CODE%.
  echo If Docker is not installed or Docker Desktop is not running, fix that first.
  pause
)

exit /b %EXIT_CODE%
