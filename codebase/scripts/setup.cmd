@echo off
rem One-time setup on Windows: JDK 17, Maven, JADE and the build, all inside the codebase folder.
rem Safe to run again: finished steps are skipped.
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0snowplow.ps1" setup %*
set "code=%ERRORLEVEL%"
set "clicked="
for %%x in (%cmdcmdline%) do if /i "%%~x"=="/c" set "clicked=1"
if defined clicked (
  if not "%code%"=="0" echo Something went wrong ^(exit code %code%^). See GET_STARTED.md, section "Troubleshooting".
  pause
)
exit /b %code%
