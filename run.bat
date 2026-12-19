@echo off
rem ---------------------------------------------------------------------------
rem  run.bat - runs the locally built muffledduck-cli (build it first: build.bat).
rem
rem  Usage:  run.bat                         Demo: makes a tone, makes a quieter copy,
rem                                          opens the output folder
rem          run.bat <cli arguments...>      Passes arguments to muffledduck-cli, e.g.
rem          run.bat --gain-db -6 in.wav out.wav
rem          run.bat --tone 440 --seconds 2 tone.wav
rem ---------------------------------------------------------------------------
setlocal
set "ROOT=%~dp0"
set "CLI=%ROOT%build\windows\apps\cli\Release\muffledduck-cli.exe"
if not exist "%CLI%" set "CLI=%ROOT%build\windows\apps\cli\Debug\muffledduck-cli.exe"
if not exist "%CLI%" (
    echo ERROR: muffledduck-cli.exe not found. Run build.bat first.
    call :maybe_pause
    exit /b 1
)

if not "%~1"=="" (
    "%CLI%" %*
    exit /b %errorlevel%
)

rem --- Demo -------------------------------------------------------------------
set "OUT=%ROOT%build\windows\demo"
if not exist "%OUT%" mkdir "%OUT%"

echo Generating a 2 s, 440 Hz test tone...
"%CLI%" --tone 440 --seconds 2 "%OUT%\tone.wav" || goto :failed

echo Applying -12 dB gain...
"%CLI%" --gain-db -12 "%OUT%\tone.wav" "%OUT%\tone_minus12dB.wav" || goto :failed

echo.
echo Done. Play tone.wav, then tone_minus12dB.wav: the second one should be clearly quieter.
if not defined CI start "" "%OUT%"
call :maybe_pause
exit /b 0

:failed
echo RUN FAILED - see the messages above.
call :maybe_pause
exit /b 1

:maybe_pause
if defined CI exit /b 0
echo %cmdcmdline% | find /i "%~nx0" >nul && pause
exit /b 0
