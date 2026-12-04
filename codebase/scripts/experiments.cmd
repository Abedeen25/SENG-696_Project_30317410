@echo off
rem Run the experiment matrix on Windows (adaptive vs fixed, 3 and 6 plows, storm and calm control).
rem Options are passed on; see scripts\experiments.sh for examples.
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0snowplow.ps1" experiments %*
set "code=%ERRORLEVEL%"
set "clicked="
for %%x in (%cmdcmdline%) do if /i "%%~x"=="/c" set "clicked=1"
if defined clicked pause
exit /b %code%
