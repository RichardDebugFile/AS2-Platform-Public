@echo off
setlocal
cd /d "%~dp0"
call "%~dp0scripts\win\java.bat"
if errorlevel 1 exit /b 1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\win\local.ps1" start
exit /b %ERRORLEVEL%
