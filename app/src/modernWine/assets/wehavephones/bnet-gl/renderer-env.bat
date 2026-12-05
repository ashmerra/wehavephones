@echo off
if not exist "%~dp0opengl32sw.dll" exit /b 1
set "QT_QUICK_BACKEND=software"
set "QT_OPENGL=software"
set "QT_OPENGL_DLL=%~dp0opengl32sw.dll"
set "GALLIUM_DRIVER=llvmpipe"
set "QT_LOGGING_RULES=qt.qpa.gl=true"
exit /b 0
