#!/usr/bin/env bash
# CI helper: boots an Android emulator in the background so that it starts while Gradle builds.
#
#   scripts/android/ci-emulator.sh start   download the system image, create the AVD, launch the
#                                          emulator; returns at once (work goes on in the background)
#   scripts/android/ci-emulator.sh wait    waits until the emulator has booted (fails if it could not)
#
# Same device as reactivecircus/android-emulator-runner's defaults (no device profile, 2 cores,
# 2 GB data partition), with audio on: the microphone tests need it.
set -euo pipefail

package="system-images;android-34;google_apis;x86_64"
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
state="${RUNNER_TEMP:-/tmp}/ci-emulator"
mkdir -p "$state"
export PATH="$ANDROID_HOME/platform-tools:$PATH"

boot() {
    yes | "$tools/sdkmanager" "$package" emulator platform-tools >/dev/null
    echo no | "$tools/avdmanager" create avd --force -n test --abi google_apis/x86_64 --package "$package"
    printf 'hw.cpu.ncore=2\ndisk.dataPartition.size=2048M\n' >> "$HOME/.android/avd/test.avd/config.ini"
    nohup "$ANDROID_HOME/emulator/emulator" -port 5554 -avd test -no-window -gpu swiftshader_indirect \
        -no-snapshot -no-boot-anim -camera-back none > "$state/emulator.log" 2>&1 &
    adb wait-for-device
    until [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]]; do sleep 2; done
    adb shell settings put global window_animation_scale 0
    adb shell settings put global transition_animation_scale 0
    adb shell settings put global animator_duration_scale 0
    adb shell input keyevent 82
}

case "${1:-}" in
    start)
        # The inner subshell stops at the first failing command; the outer one records its status.
        ( set +e; ( boot ) > "$state/boot.log" 2>&1; echo $? > "$state/status" ) &
        ;;
    wait)
        for _ in $(seq 1 300); do   # 10 minutes at most
            [[ -f "$state/status" ]] && break
            sleep 2
        done
        cat "$state/boot.log" || true
        if [[ "$(cat "$state/status" 2>/dev/null)" != "0" ]]; then
            echo "::error::The emulator did not boot."
            tail -n 50 "$state/emulator.log" || true
            exit 1
        fi
        # Later CI steps (screenshots, device tests) call adb too.
        [[ -n "${GITHUB_PATH:-}" ]] && echo "$ANDROID_HOME/platform-tools" >> "$GITHUB_PATH"
        echo "Emulator booted."
        ;;
    *)
        echo "usage: $0 start|wait" >&2
        exit 2
        ;;
esac
