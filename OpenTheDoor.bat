@echo off
setlocal
cd /d "%~dp0"
if not exist "target\OpenTheDoor.jar" (
  call build.bat
  if errorlevel 1 (
    pause
    exit /b 1
  )
)
java --module-path "target\lib" --add-modules javafx.controls,javafx.swing -jar "target\OpenTheDoor.jar" %*
exit /b %errorlevel%
