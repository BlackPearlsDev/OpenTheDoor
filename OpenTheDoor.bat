@echo off
setlocal
cd /d "%~dp0"
set "OTD_BUILD=target"
if exist "target\windows-release\OpenTheDoor.jar" set "OTD_BUILD=target\windows-release"
if not exist "%OTD_BUILD%\OpenTheDoor.jar" (
  call build.bat
  if errorlevel 1 (
    pause
    exit /b 1
  )
)
java --module-path "%OTD_BUILD%\lib" --add-modules javafx.controls,javafx.swing -jar "%OTD_BUILD%\OpenTheDoor.jar" %*
exit /b %errorlevel%
