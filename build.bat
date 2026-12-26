@echo off
setlocal
cd /d "%~dp0"
call mvnw.cmd --batch-mode --no-transfer-progress clean verify %*
exit /b %errorlevel%
