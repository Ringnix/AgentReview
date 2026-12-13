@echo off
setlocal
set "PWSH=pwsh.exe"
where pwsh.exe >nul 2>&1
if errorlevel 1 (
    if exist "%ProgramFiles%\PowerShell\7\pwsh.exe" (
        set "PWSH=%ProgramFiles%\PowerShell\7\pwsh.exe"
    ) else (
        echo PowerShell 7.4 or later is required. Install it and try again.
        set "RESULT=1"
        goto hold
    )
)

"%PWSH%" -NoLogo -NoProfile -File %*
set "RESULT=%ERRORLEVEL%"
if "%RESULT%"=="0" (
    echo Command completed successfully.
) else (
    echo Command failed ^(exit code %RESULT%^). See the message above.
)

:hold
echo.
pause
exit /b %RESULT%
