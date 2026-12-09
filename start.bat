@echo off
rem Plataforma completa (deploy/docker): servicios, consola, proxy TLS y OpenAS2 como socio de prueba.
rem Abre la consola en https://localhost al terminar. Se puede repetir sin riesgo.
rem Modo desarrollo (servicios como JAR + consola en Vite): scripts\win\dev-start.bat
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\win\docker.ps1" start
set "AS2_RC=%ERRORLEVEL%"
rem Con doble clic la ventana se cerraria sin dejar leer el resultado.
echo %CMDCMDLINE% | findstr /i /c:"%~nx0" >nul && pause
exit /b %AS2_RC%
