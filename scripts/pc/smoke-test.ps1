# Smoke test of the packaged PC app on Windows (docs/adr/0007, "Tests"), run by the pc-windows CI job.
# Zips the app folder, extracts the zip and runs the extracted copy. Every check prints what it measured.
# For CI only: it moves the user's Music folder (and puts it back) and writes in the user's data folder.
param(
    [Parameter(Mandatory)] [string] $AppFolder,  # the MuffledDuck folder that createDistributable made
    [Parameter(Mandatory)] [string] $Zip,        # the zip to make, which the release publishes
    [Parameter(Mandatory)] [string] $Report      # pictures and report.txt files
)
$ErrorActionPreference = "Stop"
if (-not $env:CI) { throw "Only for CI: it changes this user's folders" }

#region Windows
Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
public static class AppWindows {
    private delegate bool EnumProc(IntPtr window, IntPtr param);
    [DllImport("user32.dll")] private static extern bool EnumWindows(EnumProc proc, IntPtr param);
    [DllImport("user32.dll")] private static extern bool IsWindowVisible(IntPtr window);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern int GetWindowText(IntPtr window, StringBuilder text, int max);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern int GetClassName(IntPtr window, StringBuilder text, int max);
    [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr window, uint message, IntPtr w, IntPtr l);
    /// "handle class" of each visible window of a Java program with this title.
    public static List<string> Find(string title) {
        var found = new List<string>();
        EnumWindows((window, param) => {
            var text = new StringBuilder(256);
            var type = new StringBuilder(256);
            GetWindowText(window, text, 256);
            GetClassName(window, type, 256);
            if (IsWindowVisible(window) && text.ToString() == title && type.ToString().StartsWith("SunAwt")) {
                found.Add(window.ToInt64() + " " + type);
            }
            return true;
        }, IntPtr.Zero);
        return found;
    }
}
'@

# The app's windows of one kind: SunAwtFrame is the app, SunAwtDialog a message.
function Find-Window([string] $Class) {
    @([AppWindows]::Find("MuffledDuck") | Where-Object { $_ -match " $Class$" } | ForEach-Object { [long]($_ -split " ")[0] })
}

# What the close button of the title bar sends.
function Close-Window([long] $Window) {
    $null = [AppWindows]::PostMessage([IntPtr]$Window, 0x10, [IntPtr]::Zero, [IntPtr]::Zero)
}

function Save-Screen([string] $File) {
    try {
        Add-Type -AssemblyName System.Windows.Forms, System.Drawing
        $area = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
        $picture = [System.Drawing.Bitmap]::new($area.Width, $area.Height)
        [System.Drawing.Graphics]::FromImage($picture).CopyFromScreen($area.Location, [System.Drawing.Point]::Empty, $area.Size)
        $picture.Save($File)
    } catch {
        Write-Output "no picture of the screen: $($_.Exception.Message)"
    }
}

$shellFolders = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer\User Shell Folders"
function Get-MusicSetting { (Get-Item $shellFolders).GetValue("My Music", $null, "DoNotExpandEnvironmentNames") }
function Set-MusicSetting($Value) {
    if ($null -eq $Value) {
        Remove-ItemProperty -Path $shellFolders -Name "My Music" -ErrorAction SilentlyContinue
    } else {
        Set-ItemProperty -Path $shellFolders -Name "My Music" -Value $Value -Type ExpandString
    }
}
#endregion

function Check([string] $What, [bool] $Passed, [string] $Measured) {
    Write-Output "CHECK $(if ($Passed) { 'ok    ' } else { 'FAILED' }) $What ($Measured)"
    if (-not $Passed) { throw "Check failed: $What ($Measured)" }
}

function Start-App([string] $Arguments) {
    Write-Host "start: MuffledDuck.exe $Arguments"
    $parameters = @{ FilePath = "$folder/MuffledDuck.exe"; PassThru = $true }
    if ($Arguments) { $parameters.ArgumentList = $Arguments }
    $app = Start-Process @parameters
    $null = $app.Handle  # without it, ExitCode stays empty
    $script:started += $app
    return $app
}

# Waits until $Condition gives something, and returns it. $null after $Seconds.
function Wait-For([scriptblock] $Condition, [int] $Seconds = 60) {
    $watch = [System.Diagnostics.Stopwatch]::StartNew()
    while ($watch.Elapsed.TotalSeconds -lt $Seconds) {
        $result = & $Condition
        if ($result) { return $result }
        Start-Sleep -Milliseconds 200
    }
    return $null
}

function Assert-Exit($App, [string] $Name, [int] $Seconds = 60) {
    $ended = $App.WaitForExit($Seconds * 1000)
    Check "${Name}: the app ends by itself" $ended "waited at most $Seconds s"
    Check "${Name}: exit code 0" ($App.ExitCode -eq 0) "exit_code=$($App.ExitCode)"
}

function Get-Log([string] $File) {
    if (-not (Test-Path $File)) { return @() }
    return @(Get-Content $File)
}

# The bytes of a file that another process is writing: the folder's listing can be late on Windows.
function Get-Length([string] $File) {
    $stream = [System.IO.File]::Open($File, "Open", "Read", "ReadWrite, Delete")
    try { return $stream.Length } finally { $stream.Dispose() }
}

function Read-Wav([string] $File) {
    $bytes = [System.IO.File]::ReadAllBytes($File)
    $wav = @{ Bytes = $bytes.Length; Channels = 0; Rate = 0; Bits = 0; Seconds = 0.0; DataBytes = 0 }
    $at = 12
    while ($at + 8 -le $bytes.Length) {
        $id = [System.Text.Encoding]::ASCII.GetString($bytes, $at, 4)
        $size = [System.BitConverter]::ToUInt32($bytes, $at + 4)
        if ($id -eq "fmt ") {
            $wav.Channels = [System.BitConverter]::ToUInt16($bytes, $at + 10)
            $wav.Rate = [System.BitConverter]::ToUInt32($bytes, $at + 12)
            $wav.Bits = [System.BitConverter]::ToUInt16($bytes, $at + 22)
        }
        if ($id -eq "data" -and $wav.Rate) {
            $wav.DataBytes = $size
            $wav.Seconds = $size / ($wav.Rate * $wav.Channels * $wav.Bits / 8)
        }
        $at += 8 + $size + ($size % 2)
    }
    return $wav
}

# --- The zip: its size and what it holds -----------------------------------------------------------------------------
Compress-Archive -Path $AppFolder -DestinationPath $Zip -Force
$work = Join-Path ($env:RUNNER_TEMP ?? [System.IO.Path]::GetTempPath()) "muffledduck-smoke"
Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
Expand-Archive -Path $Zip -DestinationPath "$work/extracted"
$folder = "$work/extracted/MuffledDuck"
$Report = (New-Item -ItemType Directory -Path $Report -Force).FullName
$zipBytes = (Get-Item $Zip).Length
$folderBytes = (Get-ChildItem $folder -Recurse -File | Measure-Object -Property Length -Sum).Sum
Check "zip at most 120 MB" ($zipBytes -le 120e6) "zip_bytes=$zipBytes"
Check "extracted folder at most 300 MB" ($folderBytes -le 300e6) "folder_bytes=$folderBytes"
Check "the package has the native library" (Test-Path "$folder/app/resources/muffledduck_jni.dll") "app/resources"
$runtimeDlls = @(Get-ChildItem $folder -Recurse -File -Include "vcruntime*.dll", "msvcp*.dll" |
    ForEach-Object { $_.FullName.Substring((Get-Item $folder).FullName.Length + 1) })
Check "the package brings its Visual C++ files" (@($runtimeDlls -match "runtime.*vcruntime140\.dll$").Count -gt 0) ($runtimeDlls -join ", ")

# The packaged app must start alone: no Java and nothing but Windows on the PATH.
$env:PATH = "$env:SystemRoot\System32;$env:SystemRoot"
Remove-Item Env:JAVA_HOME -ErrorAction SilentlyContinue
$started = @()
$musicBefore = Get-MusicSetting
try {
    # --- Test tone and drawing. The time between frames is printed only (ADR 0006, "Result"). ------------------------
    $p95 = @()
    foreach ($run in "tuner", "auto1", "auto2", "auto3", "software") {
        if ($run -eq "software") { $env:SKIKO_RENDER_API = "SOFTWARE" }
        $tool = if ($run -eq "tuner") { "tuner" } else { "spectrum" }
        $out = Join-Path $Report $run
        $app = Start-App "--tool $tool --test-tone 440 --seconds 12 --report `"$out`" --data `"$out/data`""
        $ended = $app.WaitForExit(120000)
        Get-Log "$out/data/muffledduck.log"
        Check "run ${run}: the app ends by itself" $ended "waited at most 120 s"
        Check "run ${run}: exit code 0" ($app.ExitCode -eq 0) "exit_code=$($app.ExitCode)"
        $lines = Get-Content "$out/report.txt"
        $reading = [string]($lines -match "^reading ")
        $frames = [string]($lines -match "^frames=")
        Write-Output "DRAWING run=$run $frames"
        $cents = if ($reading -match "note=A4 midi=69 cents=(-?[0-9.]+)") { [double]$Matches[1] } else { $null }
        Check "run ${run}: the 440 Hz tone reads A4 within 1 cent" ($null -ne $cents -and [math]::Abs($cents) -le 1) $reading
        if ($tool -eq "spectrum") { Check "run ${run}: the spectrum has data" ($reading -match "spectrum=true") $reading }
        if ($run -like "auto*" -and $frames -match "p95_ms=([0-9.]+)") { $p95 += [double]$Matches[1] }
    }
    Remove-Item Env:SKIKO_RENDER_API -ErrorAction SilentlyContinue
    Write-Output "RESULT median_run_p95_ms=$(($p95 | Sort-Object)[1])"

    # --- A take, a second copy, the window closed during the take, a restart. With the user's own folders. ----------
    $data = if ($env:LOCALAPPDATA) { Join-Path $env:LOCALAPPDATA "MuffledDuck" } else { "$HOME/.local/share/MuffledDuck" }
    Check "no data of an earlier run" (-not (Test-Path $data)) $data
    # The Music folder moved, to a path with accents and a space. It must exist, or Windows does not give it.
    $music = (New-Item -ItemType Directory -Path "$work/Musique été" -Force).FullName
    Set-MusicSetting $music
    $takes = Join-Path $music "MuffledDuck"
    $log = Join-Path $data "muffledduck.log"
    $previousLog = Join-Path $data "muffledduck.previous.log"

    $first = Start-App "--test-tone 440 --record"
    $part = Wait-For { @(Get-ChildItem $takes -Filter "*.wav.part" -ErrorAction SilentlyContinue)[0] }
    $sinceTake = [System.Diagnostics.Stopwatch]::StartNew()
    if (-not $part) { Get-Log $log }
    Check "a take starts in MuffledDuck in the moved Music folder" ($null -ne $part) $takes
    $window = Wait-For { @(Find-Window "SunAwtFrame")[0] }
    Check "the window is open" ($null -ne $window) "window=$window"
    Start-Sleep -Seconds 4

    $second = Start-App ""
    $message = Wait-For { @(Find-Window "SunAwtDialog")[0] }
    Check "a second copy shows a message" ($null -ne $message) "dialogs=$(@(Find-Window 'SunAwtDialog').Count)"
    Start-Sleep -Seconds 1
    Save-Screen (Join-Path $Report "second-copy.png")
    Close-Window $message
    Assert-Exit $second "second copy" 30
    Check "the second copy did not rotate the log" (-not (Test-Path $previousLog)) "previous log there: $(Test-Path $previousLog)"
    $before = Get-Length $part.FullName
    Start-Sleep -Seconds 2
    $after = Get-Length $part.FullName
    Check "the take of the first copy goes on" (-not $first.HasExited -and $after -gt $before) "bytes=$before then $after"

    $recorded = $sinceTake.Elapsed.TotalSeconds
    $closing = [System.Diagnostics.Stopwatch]::StartNew()
    Close-Window $window
    $ended = $first.WaitForExit(30000)
    $closingSeconds = $closing.Elapsed.TotalSeconds
    Get-Log $log
    Check "closing the window during the take ends the app" $ended ("closing_s={0:N2}" -f $closingSeconds)
    Check "it ends in 10 s at most" ($closingSeconds -le 10) ("closing_s={0:N2}" -f $closingSeconds)
    Check "exit code 0 after closing" ($first.ExitCode -eq 0) "exit_code=$($first.ExitCode)"
    $wavs = @(Get-ChildItem $takes -Filter "*.wav")
    $parts = @(Get-ChildItem $takes -Filter "*.part")
    Check "one take, saved" ($wavs.Count -eq 1 -and $parts.Count -eq 0) "wav=$($wavs.Count) part=$($parts.Count)"
    $wav = Read-Wav $wavs[0].FullName
    Check "the take is a whole mono 24-bit WAV" ($wav.Channels -eq 1 -and $wav.Bits -eq 24 -and $wav.DataBytes -gt 0 -and
        $wav.DataBytes -le $wav.Bytes - 44) "channels=$($wav.Channels) bits=$($wav.Bits) rate=$($wav.Rate) data_bytes=$($wav.DataBytes) file_bytes=$($wav.Bytes)"
    Check "the take is complete to within 1 s" ($wav.Seconds -ge $recorded - 1) ("take_s={0:N2} recorded_s={1:N2}" -f $wav.Seconds, $recorded)

    $out = Join-Path $Report "after-restart"
    $third = Start-App "--tool record --seconds 3 --report `"$out`""
    $ended = $third.WaitForExit(60000)
    $lines = @(Get-Log $log)
    $lines
    Check "restart: the app ends by itself" $ended "waited at most 60 s"
    Check "restart: exit code 0" ($third.ExitCode -eq 0) "exit_code=$($third.ExitCode)"
    Check "restart: the log of the run that recorded says the take was saved" (
        @(Get-Log $previousLog | Where-Object { $_ -match "take ended: left the app.*saved: true" }).Count -eq 1) $previousLog
    # A notice after a start only comes from a take that was recovered.
    Check "restart: nothing to recover, so no notice" (@($lines -match "recovery").Count -eq 0) "log lines=$($lines.Count)"
    $wavs = @(Get-ChildItem $takes -Filter "*.wav")
    Check "restart: the same one take" ($wavs.Count -eq 1 -and (Read-Wav $wavs[0].FullName).DataBytes -eq $wav.DataBytes) "wav=$($wavs.Count)"
} finally {
    Set-MusicSetting $musicBefore
    foreach ($app in $started) {
        if (-not $app.HasExited) {
            Write-Output "still running, stopped by the test: process $($app.Id)"
            $app.Kill($true)
        }
    }
}
Write-Output "SMOKE TEST PASSED"
