#!/usr/bin/env bash
# Opens Galleon Dev, a separate app, on a phone connected over adb and applies code changes on every save.
# Ctrl-C stops it. With more than one phone connected, set ANDROID_SERIAL.
#
# Live reload talks to this computer, so this build asks for network access, unlike all others.
# If changes don't arrive on GrapheneOS, allow Network for Galleon Dev in its app settings.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

if [[ -z "${GALLEON_DEV_SHELL:-}" ]]; then
    exec nix develop --command bash ./dev.sh "$@"
fi

if ! error=$(adb get-state 2>&1 >/dev/null); then
    echo "Can't use the phone: $error" >&2
    echo "Connect one with USB debugging on, and unlock it to allow this computer." >&2
    exit 1
fi

app=io.github.first_uninteresting_username.galleon.dev
# A copy that is already open would look like the new one having started.
adb shell am force-stop "$app"

# Reload in the background whenever a source file is saved, once the app is running.
(
    until adb shell pidof "$app" >/dev/null; do sleep 1; done
    exec ./gradlew --continuous :app:reload -PhotReload --console=plain
) &
reloader=$!
trap 'kill "$reloader" 2>/dev/null || true' EXIT

./gradlew :app:hotRun -PhotReload --console=plain
