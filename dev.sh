#!/usr/bin/env bash
# Opens Galleon in an emulator and applies code changes on every save.
# Ctrl-C stops the app; the emulator window stays open for the next run.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

if [[ -z "${GALLEON_DEV_SHELL:-}" ]]; then
    exec nix develop --command bash ./dev.sh "$@"
fi

avd=galleon
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
export ANDROID_SERIAL=emulator-5580

log=build/emulator.log
emulator_pid=
if ! adb get-state >/dev/null 2>&1; then
    if [[ ! -e "$ANDROID_AVD_HOME/$avd.ini" ]]; then
        mkdir -p "$ANDROID_AVD_HOME"
        echo no | avdmanager create avd -n "$avd" -d medium_phone \
            -k "system-images;android-37.2;google_apis_ps16k;x86_64"
    fi
    echo "Starting the emulator..."
    mkdir -p build
    setsid emulator -avd "$avd" -port 5580 -gpu swiftshader_indirect >"$log" 2>&1 &
    emulator_pid=$!
fi

# adb can lose the device for a moment during boot, so keep asking.
SECONDS=0
until [[ "$(adb shell getprop sys.boot_completed 2>/dev/null)" == 1 ]]; do
    if [[ -n "$emulator_pid" ]] && ! kill -0 "$emulator_pid" 2>/dev/null; then
        echo "The emulator failed to start:" >&2
        grep -E "FATAL|ERROR" "$log" >&2 || tail -n 5 "$log" >&2
        exit 1
    fi
    if ((SECONDS > 180)); then
        echo "The emulator did not finish starting within 3 minutes. See $log." >&2
        exit 1
    fi
    sleep 1
done

# Reload in the background whenever a source file is saved, once the app is running.
(
    until adb shell pidof io.github.first_uninteresting_username.galleon >/dev/null; do sleep 1; done
    exec ./gradlew --continuous :app:reload -PhotReload --console=plain
) &
reloader=$!
trap 'kill "$reloader" 2>/dev/null || true' EXIT

./gradlew :app:hotRun -PhotReload --console=plain
