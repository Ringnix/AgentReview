@echo off
call "%~dp0scripts\service-console.bat" "%~dp0scripts\local-runtime.ps1" %*
exit /b %errorlevel%
