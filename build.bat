@echo off
setlocal
cd /d "%~dp0"
echo ================================================================
echo   Plataforma AS2/EDI - Compilar todos los modulos
echo ================================================================
rem Maven corre con el JDK de JAVA_HOME: se apunta al Java 25 que encuentre java.bat.
call "%~dp0scripts\win\java.bat"
if errorlevel 1 exit /b 1
for %%F in ("%JAVA%") do set "JAVA_HOME=%%~dpF.."
echo Java: "%JAVA%"
echo.
call mvn -B clean package -DskipTests
if errorlevel 1 (
  echo.
  echo ERROR: la compilacion fallo. Revisa la salida de Maven.
  exit /b 1
)
echo.
echo Compilacion OK. Ahora puedes ejecutar start.bat
exit /b 0
