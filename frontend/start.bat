@echo off
call "%~dp0..\AgentReview.bat" -Component Frontend -Mode start %*
exit /b %errorlevel%
