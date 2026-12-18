@echo off
call "%~dp0..\AgentReview.bat" -Component Backend -Mode start %*
exit /b %errorlevel%
