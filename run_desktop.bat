@echo off
rem ---------------------------------------------------------------------------
rem  run_desktop.bat - starts the desktop tuner & spectrum (build it first: build.bat).
rem
rem  Usage:  run_desktop.bat                               microphone
rem          run_desktop.bat --synth 110 --timbre guitar   test tone, no microphone needed
rem          run_desktop.bat --wav recording.wav           a WAV file, looped
rem          run_desktop.bat --instrument tenor-sax --a4 442 --tab spectrum
rem ---------------------------------------------------------------------------
setlocal
set "ROOT=%~dp0"
set "APP=%ROOT%build\windows\apps\desktop\Release\muffledduck-desktop.exe"
if not exist "%APP%" set "APP=%ROOT%build\windows\apps\desktop\Debug\muffledduck-desktop.exe"
if not exist "%APP%" (
    echo ERROR: muffledduck-desktop.exe not found. Run build.bat first.
    if not defined CI pause
    exit /b 1
)
start "" "%APP%" %*
exit /b 0
