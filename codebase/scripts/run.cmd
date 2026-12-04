@echo off
rem Start the snow-plowing MAS on Windows (sets up and builds first when needed).
rem Options are passed on, e.g.  scripts\run.cmd --tick-ms 300   or   scripts\run.cmd --help
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0snowplow.ps1" run %*
set "code=%ERRORLEVEL%"
set "clicked="
for %%x in (%cmdcmdline%) do if /i "%%~x"=="/c" set "clicked=1"
if defined clicked (
  if not "%code%"=="0" echo Something went wrong ^(exit code %code%^). See GET_STARTED.md, section "Troubleshooting".
  pause
)
exit /b %code%
