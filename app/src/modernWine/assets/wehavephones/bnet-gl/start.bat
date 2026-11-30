@echo off
setlocal
call "%~dp0renderer-env.bat"
if errorlevel 1 exit /b 1
call C:\bnet.bat
endlocal
