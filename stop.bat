@echo off
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\win\local.ps1" stop
exit /b %ERRORLEVEL%
