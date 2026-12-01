#!/usr/bin/env bash
# Build orbit-core for the Windows / desktop app (Compose Multiplatform Desktop, desktop/) and
# generate its Kotlin bindings.
#
# Output:
#   desktop/appResources/<os>-<arch>/<native lib>      bundled by jpackage, loaded via JNA
#       windows-x64/orbit_core.dll
#       macos-arm64/liborbit_core.dylib  (or macos-x64)
#       linux-x64/liborbit_core.so
#   desktop/src/generated/kotlin/uniffi/orbit_core/orbit_core.kt   (package uniffi.orbit_core)
#
# Usage:
#   scripts/build-desktop.sh              build for the host OS (on Windows: Git Bash / MSYS)
#   scripts/build-desktop.sh --windows    also cross-build the Windows DLL from macOS/Linux
#                                         (needs `cargo install cargo-xwin`)
#   scripts/build-desktop.sh --windows-only   only the cross-built DLL (+ bindings from it)
#   add --debug for a debug build
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

PROFILE=release
CARGO_FLAGS=(--release)
WINDOWS=0
HOST=1
for a in "$@"; do
  case "$a" in
    --debug) PROFILE=debug; CARGO_FLAGS=() ;;
    --windows) WINDOWS=1 ;;
    --windows-only) WINDOWS=1; HOST=0 ;;
    *) echo "unknown option $a" >&2; exit 2 ;;
  esac
done

RES="$ROOT/desktop/appResources"
GEN="$ROOT/desktop/src/generated/kotlin"
mkdir -p "$RES" "$GEN"

case "$(uname -s)" in
  Darwin) OS=macos; LIB=liborbit_core.dylib ;;
  Linux) OS=linux; LIB=liborbit_core.so ;;
  MINGW*|MSYS*|CYGWIN*) OS=windows; LIB=orbit_core.dll ;;
  *) echo "unsupported host $(uname -s)" >&2; exit 1 ;;
esac
case "$(uname -m)" in
  arm64|aarch64) ARCH=arm64 ;;
  *) ARCH=x64 ;;
esac

BINDGEN_LIB=""
# Link the MSVC C runtime statically so orbit_core.dll has no vcruntime140.dll dependency.
export CARGO_TARGET_X86_64_PC_WINDOWS_MSVC_RUSTFLAGS="${CARGO_TARGET_X86_64_PC_WINDOWS_MSVC_RUSTFLAGS:-} -C target-feature=+crt-static"

if [[ "$HOST" == 1 ]]; then
  echo "==> cargo build orbit-core ($PROFILE, host $OS-$ARCH)"
  cargo build -p orbit-core --lib "${CARGO_FLAGS[@]}"
  OUT="$RES/$OS-$ARCH"
  mkdir -p "$OUT"
  cp "target/$PROFILE/$LIB" "$OUT/$LIB"
  BINDGEN_LIB="target/$PROFILE/$LIB"
fi

if [[ "$WINDOWS" == 1 && "$OS" != windows ]]; then
  command -v cargo-xwin >/dev/null || { echo "cargo-xwin missing: cargo install cargo-xwin" >&2; exit 1; }
  rustup target list --installed | grep -qx x86_64-pc-windows-msvc || rustup target add x86_64-pc-windows-msvc
  echo "==> cargo xwin build orbit-core ($PROFILE, x86_64-pc-windows-msvc)"
  cargo xwin build -p orbit-core --lib "${CARGO_FLAGS[@]}" --target x86_64-pc-windows-msvc
  mkdir -p "$RES/windows-x64"
  cp "target/x86_64-pc-windows-msvc/$PROFILE/orbit_core.dll" "$RES/windows-x64/orbit_core.dll"
  [[ -n "$BINDGEN_LIB" ]] || BINDGEN_LIB="target/x86_64-pc-windows-msvc/$PROFILE/orbit_core.dll"
fi

echo "==> generating Kotlin bindings from $BINDGEN_LIB"
rm -rf "$GEN/uniffi/orbit_core"
cargo run -q -p uniffi-bindgen -- generate "$BINDGEN_LIB" \
  --language kotlin --out-dir "$GEN" --no-format

echo "==> done"
find "$RES" -type f \( -name '*.dll' -o -name '*.dylib' -o -name '*.so' \) -exec ls -la {} \;
ls -la "$GEN/uniffi/orbit_core/"
