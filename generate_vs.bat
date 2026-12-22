@echo off
rem ---------------------------------------------------------------------------
rem  generate_vs.bat - generates the Visual Studio solution from CMakeLists.txt
rem  and opens it.
rem
rem  Usage:  generate_vs.bat            generate and open in Visual Studio
rem          generate_vs.bat --no-open  generate only
rem  Output: build\windows\MuffledDuck.sln  (same folder as build.bat, so both share it)
rem
rem  The .sln is generated, never edited by hand or committed: to add a file or a
rem  project, change the CMakeLists.txt files and run this again (or just build in
rem  Visual Studio: it re-runs CMake by itself when a CMakeLists.txt changes).
rem ---------------------------------------------------------------------------
setlocal
set "ROOT=%~dp0"
set "BUILD_DIR=%ROOT%build\windows"
set "SLN=%BUILD_DIR%\MuffledDuck.sln"

call "%ROOT%scripts\windows\find-cmake.bat" || goto :failed

echo === Generating Visual Studio solution ===
"%CMAKE%" -S "%ROOT%." -B "%BUILD_DIR%" -A x64 || goto :failed

if not exist "%SLN%" (
    echo ERROR: %SLN% was not created. Is Visual Studio installed?
    goto :failed
)

echo.
echo Solution: %SLN%
echo   F5 runs muffledduck-cli under the debugger (arguments: project Properties ^> Debugging).
echo   Tests: Test ^> Test Explorer, or set md_tests_^<library^> as startup project.

if /i "%~1"=="--no-open" goto :done
if defined CI goto :done
start "" "%SLN%"

:done
call :maybe_pause
exit /b 0

:failed
echo.
echo GENERATION FAILED - see the messages above.
call :maybe_pause
exit /b 1

:maybe_pause
if defined CI exit /b 0
echo %cmdcmdline% | find /i "%~nx0" >nul && pause
exit /b 0
