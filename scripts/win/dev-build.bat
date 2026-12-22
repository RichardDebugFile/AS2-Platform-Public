@echo off
rem Compila los 6 servicios (sin pruebas) para el modo desarrollo. dev-start.bat ya lo hace solo cuando
rem hace falta; este script sirve para forzar una compilacion completa.
setlocal
cd /d "%~dp0..\.."
echo ================================================================
echo   Plataforma AS2/EDI - Compilar todos los modulos
echo ================================================================
rem Maven corre con el JDK de JAVA_HOME: se apunta al Java 25 que encuentre java.bat.
call "%~dp0java.bat"
if errorlevel 1 goto :fin
for %%F in ("%JAVA%") do set "JAVA_HOME=%%~dpF.."
echo Java: "%JAVA%"
echo.
call mvn -B clean package -DskipTests
if errorlevel 1 (
  echo.
  echo ERROR: la compilacion fallo. Revisa la salida de Maven.
  goto :fin
)
echo.
echo Compilacion OK. Ahora puedes ejecutar scripts\win\dev-start.bat
:fin
set "AS2_RC=%ERRORLEVEL%"
echo %CMDCMDLINE% | findstr /i /c:"%~nx0" >nul && pause
exit /b %AS2_RC%
