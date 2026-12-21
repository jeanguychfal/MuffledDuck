#!/usr/bin/env bash
# CI helper: start a command in the background in one step and wait for it in a later one, so
# slow steps overlap (e.g. the Android build runs while the emulator boots).
#
#   scripts/ci/background.sh start <name> <command> [args...]   returns at once
#   scripts/ci/background.sh wait <name>                        prints the output; fails if it failed
set -uo pipefail

dir="${RUNNER_TEMP:-/tmp}/background"
mkdir -p "$dir"
action=${1:-}
name=${2:-}
if [[ -z "$name" ]]; then
    echo "usage: $0 start <name> <command> [args...] | wait <name>" >&2
    exit 2
fi
shift 2

case "$action" in
    start)
        rm -f "$dir/$name.status"
        nohup bash -c '"$@" > "$0.log" 2>&1; echo $? > "$0.status"' "$dir/$name" "$@" > /dev/null 2>&1 &
        ;;
    wait)
        while [[ ! -f "$dir/$name.status" ]]; do sleep 2; done
        cat "$dir/$name.log"
        exit "$(cat "$dir/$name.status")"
        ;;
    *)
        echo "usage: $0 start <name> <command> [args...] | wait <name>" >&2
        exit 2
        ;;
esac
