#!/usr/bin/env bash
# Build Orbit.app for macOS.
#
#   mac/build.sh              release build → mac/build/Orbit.app (ad-hoc signed)
#   mac/build.sh --debug      debug build
#   mac/build.sh --core       force rebuilding the Rust core bindings first
#   ORBIT_UNIVERSAL=1 mac/build.sh   universal arm64+x86_64 app (the core is always built universal
#                                    unless ORBIT_ARM64_ONLY=1)
#
# The Rust core (mac/OrbitCore) is (re)built with scripts/build-apple.sh when it's missing or
# older than core/src.
set -euo pipefail

MAC="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$MAC/.." && pwd)"
PKG="$MAC/Orbit"
OUT="$MAC/build"
APP="$OUT/Orbit.app"
CONFIG=release
FORCE_CORE=0
VERSION="1.0.0"
BUILD_NUM="$(date +%Y%m%d%H%M)"

for arg in "$@"; do
  case "$arg" in
    --debug) CONFIG=debug ;;
    --core) FORCE_CORE=1 ;;
    *) echo "unknown option $arg" >&2; exit 2 ;;
  esac
done

# 1. Core bindings
LIB="$(ls "$MAC"/OrbitCore/OrbitCoreFFI.xcframework/macos-*/Headers/orbit_coreFFI.h 2>/dev/null | head -1 || true)"
BINDINGS="$MAC/OrbitCore/Sources/OrbitCore/orbit_core.swift"
need_core=$FORCE_CORE
if [[ -z "$LIB" || ! -f "$BINDINGS" ]]; then
  need_core=1
elif [[ -n "$(find "$ROOT/core/src" "$ROOT/core/Cargo.toml" -newer "$BINDINGS" -type f 2>/dev/null | head -1)" ]]; then
  echo "==> core sources changed since the last bindings build"
  need_core=1
fi
if [[ $need_core == 1 ]]; then
  CORE_ARGS=()
  # Universal by default (same as scripts/build-apple.sh); ORBIT_ARM64_ONLY=1 for a faster arm64-only core.
  if [[ "${ORBIT_ARM64_ONLY:-0}" == 1 ]]; then CORE_ARGS+=(--arm64-only); fi
  echo "==> building Rust core: scripts/build-apple.sh ${CORE_ARGS[*]:-}"
  "$ROOT/scripts/build-apple.sh" ${CORE_ARGS[@]+"${CORE_ARGS[@]}"}
fi

# 2. Swift app
ARCH_ARGS=()
if [[ "${ORBIT_UNIVERSAL:-0}" == 1 ]]; then ARCH_ARGS=(--arch arm64 --arch x86_64); fi
echo "==> swift build -c $CONFIG"
swift build -c "$CONFIG" --package-path "$PKG" ${ARCH_ARGS[@]+"${ARCH_ARGS[@]}"}
BIN_DIR="$(swift build -c "$CONFIG" --package-path "$PKG" ${ARCH_ARGS[@]+"${ARCH_ARGS[@]}"} --show-bin-path)"

# 3. Icon (cached)
ICON_DIR="$OUT/.icon"
ICNS="$ICON_DIR/AppIcon.icns"
if [[ ! -f "$ICNS" || "$PKG/Support/make-icon.swift" -nt "$ICNS" ]]; then
  echo "==> rendering app icon"
  rm -rf "$ICON_DIR" && mkdir -p "$ICON_DIR/AppIcon.iconset"
  swift "$PKG/Support/make-icon.swift" "$ICON_DIR/icon_1024.png" >/dev/null
  for s in 16 32 128 256 512; do
    sips -z $s $s "$ICON_DIR/icon_1024.png" --out "$ICON_DIR/AppIcon.iconset/icon_${s}x${s}.png" >/dev/null
    d=$((s * 2))
    sips -z $d $d "$ICON_DIR/icon_1024.png" --out "$ICON_DIR/AppIcon.iconset/icon_${s}x${s}@2x.png" >/dev/null
  done
  iconutil -c icns "$ICON_DIR/AppIcon.iconset" -o "$ICNS"
fi

# 4. Bundle
echo "==> assembling $APP"
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$BIN_DIR/Orbit" "$APP/Contents/MacOS/Orbit"
sed -e "s/__VERSION__/$VERSION/" -e "s/__BUILD__/$BUILD_NUM/" "$PKG/Support/Info.plist" > "$APP/Contents/Info.plist"
cp "$ICNS" "$APP/Contents/Resources/AppIcon.icns"
printf 'APPL????' > "$APP/Contents/PkgInfo"
plutil -lint "$APP/Contents/Info.plist" >/dev/null

# 5. Ad-hoc signature
echo "==> codesign (ad-hoc)"
codesign --force --sign - --entitlements "$PKG/Support/Orbit.entitlements" --timestamp=none "$APP"
codesign --verify --strict "$APP"

echo "==> done: $APP"
echo "    run:  open \"$APP\"      logs: tail -f ~/Library/Application\\ Support/Orbit/orbit.log"
