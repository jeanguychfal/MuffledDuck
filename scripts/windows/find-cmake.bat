@echo off
rem ---------------------------------------------------------------------------
rem  find-cmake.bat - sets CMAKE and CTEST for the calling script.
rem  Uses CMake from PATH, or else the copy bundled with Visual Studio.
rem  Usage (from another .bat):  call "%~dp0scripts\windows\find-cmake.bat" || goto :failed
rem ---------------------------------------------------------------------------
where cmake >nul 2>nul
if not errorlevel 1 (
    set "CMAKE=cmake"
    set "CTEST=ctest"
    exit /b 0
)

set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"
set "VS_CMAKE_DIR="
if exist "%VSWHERE%" (
    for /f "usebackq delims=" %%i in (`"%VSWHERE%" -latest -products * -property installationPath`) do (
        set "VS_CMAKE_DIR=%%i\Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin"
    )
)
if defined VS_CMAKE_DIR if exist "%VS_CMAKE_DIR%\cmake.exe" (
    set "CMAKE=%VS_CMAKE_DIR%\cmake.exe"
    set "CTEST=%VS_CMAKE_DIR%\ctest.exe"
    exit /b 0
)

echo ERROR: CMake not found. Install Visual Studio with "Desktop development with C++",
echo        or install CMake from https://cmake.org/download/ and add it to PATH.
exit /b 1
