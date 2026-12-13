@echo off
chcp 65001 >nul
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\open.ps1" -Profile demo
set "result=%errorlevel%"
if not "%result%"=="0" pause
exit /b %result%
