#!/usr/bin/env bash
# Build orbit-core for Android (arm64-v8a, x86_64; minSdk 26) and generate Kotlin bindings.
#
# Output:
#   android/app/src/main/jniLibs/<abi>/liborbit_core.so
#   android/app/src/main/java/uniffi/orbit_core/orbit_core.kt   (package uniffi.orbit_core)
#
# Requires: cargo-ndk (`cargo install cargo-ndk`), Android NDK (ANDROID_NDK_HOME or
# ~/Library/Android/sdk/ndk/<version>). The app needs `net.java.dev.jna:jna:5.17.0@aar`.
#
# Usage: scripts/build-android.sh [--debug]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

PROFILE=release
CARGO_FLAGS=(--release)
[[ "${1:-}" == "--debug" ]] && { PROFILE=debug; CARGO_FLAGS=(); }

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
  for base in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    if [[ -n "$base" && -d "$base/ndk" ]]; then
      ANDROID_NDK_HOME="$base/ndk/$(ls "$base/ndk" | sort -V | tail -1)"
      break
    fi
  done
fi
[[ -d "${ANDROID_NDK_HOME:-}" ]] || { echo "Android NDK not found; set ANDROID_NDK_HOME" >&2; exit 1; }
export ANDROID_NDK_HOME
echo "==> NDK: $ANDROID_NDK_HOME"

command -v cargo-ndk >/dev/null || cargo install cargo-ndk
for t in aarch64-linux-android x86_64-linux-android; do
  rustup target list --installed | grep -qx "$t" || rustup target add "$t"
done

JNI="$ROOT/android/app/src/main/jniLibs"
JAVA="$ROOT/android/app/src/main/java"
mkdir -p "$JNI" "$JAVA"

echo "==> cargo ndk build ($PROFILE)"
cargo ndk -t arm64-v8a -t x86_64 --platform 26 -o "$JNI" build -p orbit-core --lib "${CARGO_FLAGS[@]}"

echo "==> generating Kotlin bindings"
rm -rf "$JAVA/uniffi/orbit_core"
cargo run -q -p uniffi-bindgen -- generate \
  "$JNI/arm64-v8a/liborbit_core.so" \
  --language kotlin --out-dir "$JAVA" --no-format

# Strip after bindgen (it reads UniFFI metadata from the symbol table). Dynamic exports stay.
STRIP="$(ls -d "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip | head -1)"
if [[ "$PROFILE" == release && -x "$STRIP" ]]; then
  echo "==> stripping"
  for so in "$JNI"/*/liborbit_core.so; do "$STRIP" --strip-unneeded "$so"; done
fi

echo "==> done"
ls -la "$JNI"/*/liborbit_core.so
ls -la "$JAVA/uniffi/orbit_core/"
