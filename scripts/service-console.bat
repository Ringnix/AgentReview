@echo off
setlocal
set "PWSH="
for /f "delims=" %%I in ('where pwsh.exe 2^>nul') do if not defined PWSH set "PWSH=%%I"
if not defined PWSH if exist "%ProgramFiles%\PowerShell\7\pwsh.exe" set "PWSH=%ProgramFiles%\PowerShell\7\pwsh.exe"
if not defined PWSH for /f "delims=" %%I in ('powershell.exe -NoLogo -NoProfile -Command "foreach ($package in (Get-AppxPackage -Name 'OpenAI.CodexPrimaryRuntime*')) { $candidate = Join-Path $package.InstallLocation 'dependencies/native/powershell/pwsh.exe'; if (Test-Path -LiteralPath $candidate) { $candidate; break } }"') do if not defined PWSH set "PWSH=%%I"
if not defined PWSH (
    echo PowerShell 7.4 or later is required. Install it and try again.
    set "RESULT=1"
    goto hold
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
