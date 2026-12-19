#!/usr/bin/env bash
# Installs the debug app on a running emulator (or a USB phone), opens each tool in portrait and
# landscape and saves screenshots. Most use the built-in test tone (CI emulators have no real
# microphone); one run uses the microphone and checks in the log that the input stream opened.
#
#   cd android && ../scripts/android/emulator-screenshots.sh ../emulator-screenshots
set -euo pipefail

out=${1:-emulator-screenshots}
mkdir -p "$out"
apk=app/build/outputs/apk/debug/app-debug.apk
pkg=com.muffledduck.app

adb install -r -g "$apk" >/dev/null          # -g grants the microphone permission
adb shell settings put system accelerometer_rotation 0
adb logcat -c

# shot <tool> <rotation 0=portrait 1=landscape> <file name> [am start extras...]
shot() {
    local tool=$1 rotation=$2 name=$3
    shift 3
    adb shell settings put system user_rotation "$rotation"
    adb shell am start -S -W -n "$pkg/.MainActivity" --es tool "$tool" "$@" >/dev/null
    sleep 5
    adb exec-out screencap -p > "$out/$name.png"
    echo "saved $out/$name.png"
}

shot tuner    0 tuner_portrait     --ef testToneHz 110.0
shot tuner    1 tuner_landscape    --ef testToneHz 110.0
shot spectrum 0 spectrum_portrait  --ef testToneHz 233.08
shot spectrum 1 spectrum_landscape --ef testToneHz 233.08
shot piano    0 piano_portrait
shot piano    1 piano_landscape
shot settings 0 settings_portrait  --ef testToneHz 440.0
shot tuner    0 tuner_portrait_microphone

adb shell settings put system user_rotation 0
adb logcat -d -s MuffledDuck > "$out/logcat.txt"
cat "$out/logcat.txt"
# The microphone run must have opened the Oboe input stream.
grep -q "input started" "$out/logcat.txt"
