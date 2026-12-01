#!/usr/bin/env bash
# Build Orbit.app for macOS.
#
#   mac/build.sh              release build → mac/build/Orbit.app (ad-hoc signed)
#   mac/build.sh --debug      debug build
#   mac/build.sh --core       force rebuilding the Rust core bindings first
#   ORBIT_VERSION=1.2.3 mac/build.sh  override CFBundleShortVersionString (default: Cargo.toml workspace version)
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
# App version: $ORBIT_VERSION if set, else the workspace version in Cargo.toml (same as scripts/package.sh).
VERSION="${ORBIT_VERSION:-$(grep -m1 -E '^version *= *"' "$ROOT/Cargo.toml" | sed -E 's/.*"(.*)".*/\1/')}"
[[ -n "$VERSION" ]] || { echo "couldn't read version from $ROOT/Cargo.toml" >&2; exit 1; }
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
# Universal: build each arch separately and lipo the binaries. (Older SwiftPM routes multi-`--arch`
# builds through XCBuild, which fails to link the static xcframework.)
if [[ "${ORBIT_UNIVERSAL:-0}" == 1 ]]; then
  BIN_DIR="$OUT/.universal"
  rm -rf "$BIN_DIR" && mkdir -p "$BIN_DIR"
  SLICES=()
  for arch in arm64 x86_64; do
    echo "==> swift build -c $CONFIG ($arch)"
    swift build -c "$CONFIG" --package-path "$PKG" --arch "$arch"
    cp "$(swift build -c "$CONFIG" --package-path "$PKG" --arch "$arch" --show-bin-path)/Orbit" "$BIN_DIR/Orbit-$arch"
    SLICES+=("$BIN_DIR/Orbit-$arch")
  done
  lipo -create "${SLICES[@]}" -output "$BIN_DIR/Orbit"
else
  echo "==> swift build -c $CONFIG"
  swift build -c "$CONFIG" --package-path "$PKG"
  BIN_DIR="$(swift build -c "$CONFIG" --package-path "$PKG" --show-bin-path)"
fi

# 3. Icon (cached)
ICON_DIR="$OUT/.icon"
ICNS="$ICON_DIR/AppIcon.icns"
ICON_SRC="$ROOT/design/icon/mac-1024.png"
if [[ ! -f "$ICNS" || "$ICON_SRC" -nt "$ICNS" ]]; then
  echo "==> building app icon"
  rm -rf "$ICON_DIR" && mkdir -p "$ICON_DIR/AppIcon.iconset"
  cp "$ICON_SRC" "$ICON_DIR/icon_1024.png"
  for s in 16 32 128 256 512; do
    sips -z $s $s "$ICON_DIR/icon_1024.png" --out "$ICON_DIR/AppIcon.iconset/icon_${s}x${s}.png" >/dev/null
    d=$((s * 2))
    sips -z $d $d "$ICON_DIR/icon_1024.png" --out "$ICON_DIR/AppIcon.iconset/icon_${s}x${s}@2x.png" >/dev/null
  done
  iconutil -c icns "$ICON_DIR/AppIcon.iconset" -o "$ICNS"
fi

# 4. Bundle
echo "==> assembling $APP (version $VERSION)"
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$BIN_DIR/Orbit" "$APP/Contents/MacOS/Orbit"
sed -e "s/__VERSION__/$VERSION/" -e "s/__BUILD__/$BUILD_NUM/" "$PKG/Support/Info.plist" > "$APP/Contents/Info.plist"
cp "$ICNS" "$APP/Contents/Resources/AppIcon.icns"
# Full-bleed icon tile, used for the in-app brand mark.
sips -z 512 512 "$ROOT/design/icon/tile-1024.png" --out "$APP/Contents/Resources/OrbitTile.png" >/dev/null
cp "$ROOT/design/icon/glyph-44.png" "$APP/Contents/Resources/MenuBarGlyph.png"
# Outfit (OFL) — registered at launch from Contents/Resources.
cp "$ROOT"/design/fonts/Outfit-*.ttf "$APP/Contents/Resources/"
cp "$ROOT/design/fonts/OFL.txt" "$APP/Contents/Resources/Outfit-OFL.txt"
printf 'APPL????' > "$APP/Contents/PkgInfo"
plutil -lint "$APP/Contents/Info.plist" >/dev/null

# 5. Ad-hoc signature
echo "==> codesign (ad-hoc)"
codesign --force --sign - --entitlements "$PKG/Support/Orbit.entitlements" --timestamp=none "$APP"
codesign --verify --strict "$APP"

echo "==> done: $APP"
echo "    run:  open \"$APP\"      logs: tail -f ~/Library/Application\\ Support/Orbit/orbit.log"
