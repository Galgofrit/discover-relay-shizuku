#!/usr/bin/env bash
# Pull the installed Google app (all splits) into apks/<versionName>/.
# Usage: scripts/pull-gsa.sh            (uses the only connected device)
#        ANDROID_SERIAL=xyz scripts/pull-gsa.sh
set -euo pipefail
PKG=com.google.android.googlequicksearchbox
cd "$(dirname "$0")/.."

ver=$(adb shell dumpsys package "$PKG" | sed -n 's/^ *versionName=//p' | head -1 | tr -d '\r')
code=$(adb shell dumpsys package "$PKG" | sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p' | head -1 | tr -d '\r')
[ -n "$ver" ] || { echo "Google app not found on device" >&2; exit 1; }

out="apks/${ver}_${code}"
mkdir -p "$out"
adb shell pm path "$PKG" | tr -d '\r' | sed 's/^package://' | while read -r p; do
  adb pull "$p" "$out/" >/dev/null
done
# Also capture the overlay-related service declarations as the device sees them.
adb shell dumpsys package "$PKG" > "$out/dumpsys-package.txt"
adb shell getprop ro.debuggable > "$out/ro.debuggable.txt"
echo "Saved $(ls "$out" | wc -l | tr -d ' ') files to $out"
