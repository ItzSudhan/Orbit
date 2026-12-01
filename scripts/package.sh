#!/usr/bin/env bash
# Builds release artifacts into dist/:
#   dist/Orbit-<version>.dmg   (macOS app, ad-hoc signed)
#   dist/Orbit-<version>.apk   (Android, sideload)
# Usage: scripts/package.sh [--mac-only|--android-only]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DIST="$ROOT/dist"
VERSION="${ORBIT_VERSION:-$(grep -m1 -E '^version *= *"' "$ROOT/Cargo.toml" | sed -E 's/.*"(.*)".*/\1/')}"
export ORBIT_VERSION="$VERSION"
mkdir -p "$DIST"

build_mac() {
  echo "==> Building Orbit.app"
  "$ROOT/mac/build.sh"
  local app="$ROOT/mac/build/Orbit.app"
  [ -d "$app" ] || { echo "Orbit.app not found at $app" >&2; exit 1; }

  echo "==> Creating DMG"
  local stage
  stage="$(mktemp -d)"
  cp -R "$app" "$stage/"
  ln -s /Applications "$stage/Applications"
  local dmg="$DIST/Orbit-$VERSION.dmg"
  rm -f "$dmg"
  hdiutil create -volname "Orbit" -srcfolder "$stage" -ov -format UDZO "$dmg" >/dev/null
  rm -rf "$stage"
  echo "    $dmg"
}

build_android() {
  echo "==> Building Android APK"
  export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
  "$ROOT/scripts/build-android.sh"
  (cd "$ROOT/android" && ./gradlew --no-daemon -q assembleRelease)
  local apk
  apk="$(ls -t "$ROOT"/android/app/build/outputs/apk/release/*.apk 2>/dev/null | head -1 || true)"
  if [ -z "$apk" ]; then
    echo "    release APK missing, falling back to debug"
    (cd "$ROOT/android" && ./gradlew --no-daemon -q assembleDebug)
    apk="$(ls -t "$ROOT"/android/app/build/outputs/apk/debug/*.apk | head -1)"
  fi
  cp "$apk" "$DIST/Orbit-$VERSION.apk"
  echo "    $DIST/Orbit-$VERSION.apk"
}

case "${1:-}" in
  --mac-only) build_mac ;;
  --android-only) build_android ;;
  *) build_mac; build_android ;;
esac
