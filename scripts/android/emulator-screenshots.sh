#!/usr/bin/env bash
# Installs the debug app on a running emulator (or a USB phone), opens each tool in portrait and
# landscape and saves screenshots, and the menu and dialogs of a recording. Most use the built-in test tone (CI emulators have no real
# microphone); one run uses the microphone and checks in the log that the input stream opened.
# On a phone it keeps the recordings: it adds one under a name of its own, and removes that one only.
#
#   cd android && ../scripts/android/emulator-screenshots.sh ../emulator-screenshots
set -euo pipefail

out=${1:-emulator-screenshots}
mkdir -p "$out"
apk=app/build/outputs/apk/debug/app-debug.apk
pkg=com.muffledduck.app
# Names that nothing else on the device has.
id=screenshot_$(date +%s)_$$
recording=files/recordings/$id.wav
dump=/sdcard/$id.xml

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

# tap <text|content-desc> <value>: taps the middle of the first element on screen that has it.
tap() {
    local xml node
    adb shell rm -f "$dump"
    adb shell uiautomator dump "$dump" >/dev/null
    xml=$(adb exec-out cat "$dump")
    node=$(grep -m1 -F "$1=\"$2\"" <<<"${xml//>/$'>\n'}")
    [[ $node =~ bounds=\"\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]\" ]]
    adb shell input tap $(((BASH_REMATCH[1] + BASH_REMATCH[3]) / 2)) $(((BASH_REMATCH[2] + BASH_REMATCH[4]) / 2))
    sleep 2
}

capture() {
    adb exec-out screencap -p > "$out/$1.png"
    echo "saved $out/$1.png"
}

# Removes what this script made, however it ends. (Not possible once the device is unplugged.)
cleanup() {
    adb shell am force-stop "$pkg" || true
    adb shell run-as "$pkg" rm -f "$recording" || true
    adb shell rm -f "$dump" || true
}

# A recording for the Record tab: 3 s of silence.
if adb shell run-as "$pkg" test -e "$recording"; then
    echo "$recording is on the device already" >&2
    exit 1
fi
trap cleanup EXIT
trap 'exit 130' INT TERM HUP
wav=$(mktemp)
python3 - "$wav" <<'PY'
import sys, wave
with wave.open(sys.argv[1], "wb") as recording:
    recording.setnchannels(1)
    recording.setsampwidth(2)
    recording.setframerate(48000)
    recording.writeframes(bytes(2 * 48000 * 3))
PY
# set -C: never over a file that is there.
adb exec-in "run-as $pkg sh -c 'mkdir -p files/recordings && set -C && cat > $recording'" < "$wav"
rm "$wav"

menu="More actions for $id"
shot record 0 record_portrait
tap content-desc "$menu"
capture record_menu_portrait
tap text Rename
capture record_rename_portrait
shot record 0 record_portrait
tap content-desc "$menu"
tap text Delete
capture record_delete_portrait
# The user_rotation setting that shot() writes does not turn this emulator: ask the window manager.
adb shell wm user-rotation lock 1
shot record 1 record_landscape
tap content-desc "$menu"
tap text Rename
capture record_rename_landscape
adb shell wm user-rotation lock 0

# The device tests that follow start without it.
cleanup

adb shell settings put system user_rotation 0
adb logcat -d -s MuffledDuck > "$out/logcat.txt"
cat "$out/logcat.txt"
# The microphone run must have opened the Oboe input stream.
grep -q "input started" "$out/logcat.txt"
