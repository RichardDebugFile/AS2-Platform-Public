@echo off
rem Detiene la plataforma de deploy/docker. Los datos (bases, carpetas de los socios) se conservan.
rem Modo desarrollo: scripts\win\dev-stop.bat
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\win\docker.ps1" stop
set "AS2_RC=%ERRORLEVEL%"
echo %CMDCMDLINE% | findstr /i /c:"%~nx0" >nul && pause
exit /b %AS2_RC%
