@echo off
rem Run the automated tests on Windows (JUnit 5; a few minutes).
rem One test class:  scripts\test.cmd -Dtest=CommandParserTest
setlocal
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0snowplow.ps1" test %*
set "code=%ERRORLEVEL%"
set "clicked="
for %%x in (%cmdcmdline%) do if /i "%%~x"=="/c" set "clicked=1"
if defined clicked (
  if not "%code%"=="0" echo Something went wrong ^(exit code %code%^). See GET_STARTED.md, section "Troubleshooting".
  pause
)
exit /b %code%
