#!/usr/bin/env bash
# Build libyoumotion_core.so for arm64-v8a + armeabi-v7a and stage it into
# app/src/main/jniLibs (override with YM_JNILIBS_DIR). Run before Gradle
# assemble; no build.gradle change is needed for jniLibs packaging.
#
# Requirements: rustup + Android NDK (ANDROID_NDK_HOME or ANDROID_NDK_ROOT
# or NDK_HOME). API level defaults to the app minSdk (29 / Android 10).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API="${YM_ANDROID_API:-29}"
JNILIBS_DIR="${YM_JNILIBS_DIR:-$SCRIPT_DIR/../app/src/main/jniLibs}"
PROFILE="${YM_PROFILE:-release}"

NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-${NDK_HOME:-}}}"
if [ -z "$NDK" ] || [ ! -d "$NDK" ]; then
  echo "error: set ANDROID_NDK_HOME to the Android NDK directory" >&2
  exit 1
fi
command -v cargo >/dev/null || { echo "error: cargo not found (install rustup)" >&2; exit 1; }

# Locate the NDK LLVM toolchain for this host.
HOST_TAG=""
for candidate in linux-x86_64 darwin-x86_64 darwin-arm64 windows-x86_64; do
  if [ -d "$NDK/toolchains/llvm/prebuilt/$candidate/bin" ]; then
    HOST_TAG="$candidate"
    break
  fi
done
[ -n "$HOST_TAG" ] || { echo "error: NDK LLVM toolchain not found under $NDK" >&2; exit 1; }
LLVM_BIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"

rustup target add aarch64-linux-android armv7-linux-androideabi

build_target() {
  local target="$1" abi="$2" clang_prefix="$3"
  local linker="$LLVM_BIN/${clang_prefix}${API}-clang"
  [ -x "$linker" ] || { echo "error: linker not found: $linker" >&2; exit 1; }

  echo "== $target ($abi, API $API, $PROFILE) =="
  local target_upper
  target_upper="$(echo "$target" | tr 'a-z-' 'A-Z_')"
  env \
    "CARGO_TARGET_${target_upper}_LINKER=$linker" \
    "CC_${target//-/_}=$linker" \
    "AR_${target//-/_}=$LLVM_BIN/llvm-ar" \
    "RANLIB_${target//-/_}=$LLVM_BIN/llvm-ranlib" \
    cargo build --manifest-path "$SCRIPT_DIR/Cargo.toml" \
      --features jni --target "$target" \
      $([ "$PROFILE" = "release" ] && echo --release)

  local src="$SCRIPT_DIR/target/$target/$PROFILE/libyoumotion_core.so"
  local dest_dir="$JNILIBS_DIR/$abi"
  mkdir -p "$dest_dir"
  cp "$src" "$dest_dir/libyoumotion_core.so"
  if [ -x "$LLVM_BIN/llvm-strip" ]; then
    "$LLVM_BIN/llvm-strip" --strip-unneeded "$dest_dir/libyoumotion_core.so"
  fi
  # Sanity: ELF machine must match the ABI, and JNI symbols must be exported.
  if command -v readelf >/dev/null; then
    readelf -h "$dest_dir/libyoumotion_core.so" | grep -E 'Class:|Machine:' || true
    readelf -Ws --dyn-syms "$dest_dir/libyoumotion_core.so" \
      | grep -c 'Java_com_youmotion_dev_RustBridge_' \
      | xargs -I{} echo "JNI symbols exported: {} (expect 7)"
  fi
  ls -lh "$dest_dir/libyoumotion_core.so"
  (cd "$dest_dir" && sha256sum libyoumotion_core.so)
}

build_target aarch64-linux-android arm64-v8a aarch64-linux-android
build_target armv7-linux-androideabi armeabi-v7a armv7a-linux-androideabi

echo "done: staged into $JNILIBS_DIR"
