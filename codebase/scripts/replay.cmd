@echo off
rem Replay a run's log on Windows and compare it with the final World (T9).
rem   scripts\replay.cmd output\run-YYYYMMDD-HHMMSS
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0snowplow.ps1" replay %*
set "code=%ERRORLEVEL%"
set "clicked="
for %%x in (%cmdcmdline%) do if /i "%%~x"=="/c" set "clicked=1"
if defined clicked pause
exit /b %code%
