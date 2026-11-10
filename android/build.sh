#!/usr/bin/env bash
# Build orbit-core for Android (jniLibs + Kotlin bindings), then assemble the app.
# Usage: android/build.sh [debug|release|all]   (default: debug)
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"

if [[ -z "${JAVA_HOME:-}" ]]; then
  for j in /opt/homebrew/opt/openjdk@17 /usr/local/opt/openjdk@17 "$(/usr/libexec/java_home -v 17 2>/dev/null || true)"; do
    [[ -n "$j" && -x "$j/bin/java" ]] && { export JAVA_HOME="$j"; break; }
  done
fi
[[ -n "${JAVA_HOME:-}" ]] || { echo "JDK 17 not found; set JAVA_HOME" >&2; exit 1; }
[[ -f "$HERE/local.properties" ]] || echo "sdk.dir=${ANDROID_HOME:-$HOME/Library/Android/sdk}" > "$HERE/local.properties"

"$ROOT/scripts/build-android.sh"

cd "$HERE"
case "${1:-debug}" in
  debug) ./gradlew :app:assembleDebug ;;
  release) ./gradlew :app:assembleRelease ;;
  all) ./gradlew :app:assembleDebug :app:assembleRelease ;;
  *) echo "usage: $0 [debug|release|all]" >&2; exit 2 ;;
esac
ls -la app/build/outputs/apk/*/*.apk
