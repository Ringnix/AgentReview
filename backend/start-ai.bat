@echo off
call "%~dp0..\AgentReview.bat" -Component Backend -Mode start -WithAi %*
exit /b %errorlevel%
