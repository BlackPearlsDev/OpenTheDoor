@echo off
setlocal
cd /d "%~dp0" || exit /b 1
if not exist build mkdir build || exit /b 1
javac --release 21 -encoding UTF-8 -cp "lib/*" -d build src/main/java/ServerMain.java src/main/java/ServerTest.java || exit /b 1
java -cp "build;lib/*" ServerTest
exit /b %errorlevel%
