#!/usr/bin/env bash
# Checks the signed release build and puts it, its checksum and its release notes into build/.
# Used by the release workflow: ./prepare-release.sh v1.2.3
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

version=${1#v}
apk=app/build/outputs/apk/release/app-release.apk
tools=$(printf '%s\n' "$ANDROID_HOME"/build-tools/* | tail -n 1)

if [[ ! -f $apk ]]; then
    echo "There is no signed release build. Was GALLEON_KEYSTORE set?" >&2
    exit 1
fi
"$tools/apksigner" verify --print-certs "$apk"

built=$("$tools/aapt2" dump badging "$apk" | sed -n "s/^package:.* versionName='\([^']*\)'.*/\1/p")
if [[ $built != "$version" ]]; then
    echo "The tag is for $version, but versionName is $built." >&2
    exit 1
fi

rm -rf build/release
mkdir -p build/release
cp "$apk" "build/release/galleon-$version.apk"
(cd build/release && sha256sum "galleon-$version.apk" > "galleon-$version.apk.sha256")

# The part of the changelog below this version's heading.
awk -v heading="## $version" '
    /^## / { found = ($0 == heading); next }
    found
' CHANGELOG.md > build/release-notes.md
if ! grep -q '[^[:space:]]' build/release-notes.md; then
    echo "CHANGELOG.md has no notes for $version." >&2
    exit 1
fi
