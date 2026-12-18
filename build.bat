@echo off
rem ---------------------------------------------------------------------------
rem  build.bat - builds MuffledDuck on Windows and runs the unit tests.
rem
rem  Needs: Visual Studio 2022 (or Build Tools) with "Desktop development with C++".
rem  CMake is taken from PATH, or else from the copy that ships with Visual Studio.
rem
rem  Usage:  build.bat            Release build (default)
rem          build.bat Debug      Debug build
rem  Output: build\windows\apps\cli\<Config>\muffledduck-cli.exe
rem ---------------------------------------------------------------------------
setlocal
set "ROOT=%~dp0"
set "BUILD_DIR=%ROOT%build\windows"
set "CONFIG=%~1"
if "%CONFIG%"=="" set "CONFIG=Release"

call :find_cmake || goto :failed

echo.
echo === [1/3] Configure (%CONFIG%) ===
"%CMAKE%" -S "%ROOT%." -B "%BUILD_DIR%" || goto :failed

echo.
echo === [2/3] Build ===
"%CMAKE%" --build "%BUILD_DIR%" --config %CONFIG% --parallel || goto :failed

echo.
echo === [3/3] Unit tests ===
"%CTEST%" --test-dir "%BUILD_DIR%" -C %CONFIG% --output-on-failure || goto :failed

echo.
echo BUILD OK: %BUILD_DIR%\apps\cli\%CONFIG%\muffledduck-cli.exe
echo Next: run.bat
call :maybe_pause
exit /b 0

:failed
echo.
echo BUILD FAILED - see the messages above.
call :maybe_pause
exit /b 1

rem --- Locate cmake.exe / ctest.exe -------------------------------------------
:find_cmake
where cmake >nul 2>nul
if not errorlevel 1 (
    set "CMAKE=cmake"
    set "CTEST=ctest"
    exit /b 0
)
set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"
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
echo ERROR: CMake not found. Install Visual Studio 2022 with "Desktop development with C++",
echo        or install CMake from https://cmake.org/download/ and add it to PATH.
exit /b 1

rem --- Keep the window open when started by double-click (not in CI) ----------
:maybe_pause
if defined CI exit /b 0
echo %cmdcmdline% | find /i "%~nx0" >nul && pause
exit /b 0
