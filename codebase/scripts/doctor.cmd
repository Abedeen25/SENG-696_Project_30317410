@echo off
rem Check the installation on Windows and explain how to fix anything missing. Changes nothing.
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0snowplow.ps1" doctor %*
set "code=%ERRORLEVEL%"
set "clicked="
for %%x in (%cmdcmdline%) do if /i "%%~x"=="/c" set "clicked=1"
if defined clicked pause
exit /b %code%
