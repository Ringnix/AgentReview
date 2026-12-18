@echo off
call "%~dp0..\AgentReview.bat" -Component Frontend -Mode stop %*
exit /b %errorlevel%
