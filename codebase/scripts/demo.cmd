@echo off
rem The guided demonstration (A2 section 12.5) on Windows: Calgary Beltline, six plows, JADE Sniffer.
rem Options are passed on, e.g.  scripts\demo.cmd --tick-ms 500
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0snowplow.ps1" demo %*
set "code=%ERRORLEVEL%"
set "clicked="
for %%x in (%cmdcmdline%) do if /i "%%~x"=="/c" set "clicked=1"
if defined clicked (
  if not "%code%"=="0" echo Something went wrong ^(exit code %code%^). See GET_STARTED.md, section "Troubleshooting".
  pause
)
exit /b %code%
