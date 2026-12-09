@echo off
rem Detiene el modo desarrollo (servicios y base local) de este checkout. Los datos se conservan.
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0local.ps1" stop
set "AS2_RC=%ERRORLEVEL%"
echo %CMDCMDLINE% | findstr /i /c:"%~nx0" >nul && pause
exit /b %AS2_RC%
