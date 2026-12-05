@echo off
rem Builds WeHavePhones Touch for Windows with the Visual Studio C++ tools.
rem   build.cmd        builds build\WeHavePhonesTouch.exe and build\selftest.exe
rem   build.cmd test   also runs the self-test
rem   build.cmd e2e    also runs the end-to-end check with synthetic touches over a stand-in game
setlocal
cd /d "%~dp0"
where cl >nul 2>nul
if errorlevel 1 call :vcvars
where cl >nul 2>nul
if errorlevel 1 (
  echo The Visual Studio C++ build tools were not found. Install "Desktop development with C++".
  exit /b 1
)
if not exist build mkdir build
if not exist build\obj mkdir build\obj
if not exist build\test mkdir build\test

set FLAGS=/nologo /EHsc /O2 /std:c++17 /W3 /utf-8 /MT /DUNICODE /D_UNICODE /wd4244 /wd4267

pushd src
rc /nologo /fo ..\build\obj\app.res app.rc || (popd & exit /b 1)
popd

cl %FLAGS% /Fo:build\obj\ /Fe:build\WeHavePhonesTouch.exe src\*.cpp build\obj\app.res ^
  /link /SUBSYSTEM:WINDOWS user32.lib gdi32.lib d2d1.lib dwrite.lib shell32.lib ole32.lib advapi32.lib || exit /b 1

cl %FLAGS% /Fo:build\test\ /Fe:build\selftest.exe tests\selftest.cpp src\TouchInput.cpp src\TouchLayout.cpp ^
  src\AddonSetup.cpp src\Config.cpp /link /SUBSYSTEM:CONSOLE user32.lib shell32.lib ole32.lib advapi32.lib || exit /b 1

cl %FLAGS% /Fo:build\test\ /Fe:build\e2e.exe tests\e2e.cpp src\TouchInput.cpp src\TouchLayout.cpp ^
  /link /SUBSYSTEM:CONSOLE user32.lib gdi32.lib || exit /b 1

if /i "%~1"=="test" build\selftest.exe || exit /b 1
rem The end-to-end check drives the desktop: it takes the foreground and the mouse pointer for a few seconds.
if /i "%~1"=="e2e" build\e2e.exe build\WeHavePhonesTouch.exe || exit /b 1
echo Built build\WeHavePhonesTouch.exe
exit /b 0

:vcvars
set VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe
if exist "%VSWHERE%" (
  for /f "usebackq delims=" %%i in (`"%VSWHERE%" -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath`) do (
    if exist "%%i\VC\Auxiliary\Build\vcvars64.bat" call "%%i\VC\Auxiliary\Build\vcvars64.bat" >nul & exit /b 0
  )
)
for %%e in (BuildTools Community Professional Enterprise) do (
  if exist "%ProgramFiles(x86)%\Microsoft Visual Studio\2022\%%e\VC\Auxiliary\Build\vcvars64.bat" (
    call "%ProgramFiles(x86)%\Microsoft Visual Studio\2022\%%e\VC\Auxiliary\Build\vcvars64.bat" >nul & exit /b 0
  )
  if exist "%ProgramFiles%\Microsoft Visual Studio\2022\%%e\VC\Auxiliary\Build\vcvars64.bat" (
    call "%ProgramFiles%\Microsoft Visual Studio\2022\%%e\VC\Auxiliary\Build\vcvars64.bat" >nul & exit /b 0
  )
)
exit /b 0
