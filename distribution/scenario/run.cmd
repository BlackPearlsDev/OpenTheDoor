@echo off
setlocal
cd /d "%~dp0" || exit /b 1
java -cp "build;lib/*" ServerMain --serve 300
exit /b %errorlevel%
