@echo off
rem Modo desarrollo: la base en Docker y los 6 servicios como JAR, con la consola en http://localhost:5173.
rem Compila antes si falta un JAR o el codigo es mas nuevo. Usuario admin / admin123.
rem Plataforma completa en Docker: start.bat en la raiz del repositorio.
setlocal
cd /d "%~dp0..\.."
call "%~dp0java.bat"
if errorlevel 1 goto :fin
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0local.ps1" start
:fin
set "AS2_RC=%ERRORLEVEL%"
echo %CMDCMDLINE% | findstr /i /c:"%~nx0" >nul && pause
exit /b %AS2_RC%
