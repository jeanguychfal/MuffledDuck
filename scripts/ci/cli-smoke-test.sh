#!/usr/bin/env bash
# Runs the command line program on test tones and checks what it answers.
#
#     scripts/ci/cli-smoke-test.sh path/to/muffledduck-cli
set -euo pipefail

cli=$(realpath "$1")
cd "$(mktemp -d)"

"$cli" --tone 440 --seconds 1 tone.wav
"$cli" --gain-db -6 tone.wav quieter.wav
# Pitch of instrument-like test tones, through the same engine as the live tuner.
"$cli" --tone 82.41 --timbre guitar --seconds 2 guitar_E2.wav
"$cli" pitch --instrument guitar guitar_E2.wav | tee pitch.txt
grep -q "E2 " pitch.txt
"$cli" --tone 233.08 --timbre sax --seconds 1 sax.wav
"$cli" pitch --instrument tenor-sax sax.wav | tee pitch.txt
grep -q "written C5" pitch.txt
# Live tuner on a test tone (no microphone on CI machines).
"$cli" tuner --synth 110 --timbre guitar --seconds 1 --lines | tee tuner.txt
grep -q "A2 " tuner.txt
