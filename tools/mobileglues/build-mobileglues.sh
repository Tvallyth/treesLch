#!/usr/bin/env bash
# Rebuild the bundled MobileGlues arm64 library from pinned upstream source.
#
# Why rebuild instead of shipping the official APK library: the official
# MobileGlues 2.0.1.1 arm64 libmobileglues.so has 4 KB ELF LOAD alignment
# (align 0x1000) and cannot load on 16 KB page-size devices. This script
# builds the exact corresponding source with 16 KB linker alignment and
# verifies the result. No upstream source files are modified; the only
# difference from the official build is the page-size linker flags.
#
# Corresponding source (LGPL-2.1):
#   Plugin 2.0.1.1: https://github.com/MobileGL-Dev/MobileGlues-plugin
#                   commit ed768fb3630ce01b37d0b6f52902a9c05fe64496
#   Core 2.0.1:     https://github.com/MobileGL-Dev/MobileGlues
#                   commit 99c5dbf69077621124bcd8ba97204aa295f7c955
#   Submodules at that commit: SPIRV-Cross a0fba56, glslang f5f664d,
#   xxhash c2866db, flat_hash_map 21c1cec (perfetto 40b5299 is not compiled:
#   upstream CMake option MOBILEGLUES_ENABLE_PROFILING defaults OFF).
#
# Requirements: git, cmake, ninja, Android NDK 27.3.13750724 (ANDROID_NDK_HOME).
# Output: $OUT_DIR/libmobileglues.so + build-info.txt (default ./out).
set -euo pipefail

CORE_COMMIT=99c5dbf69077621124bcd8ba97204aa295f7c955
NDK_VERSION=27.3.13750724
WORK_DIR="${WORK_DIR:-$(pwd)/mobileglues-build}"
OUT_DIR="${OUT_DIR:-$(pwd)/out}"
NDK="${ANDROID_NDK_HOME:-${ANDROID_HOME:-}/ndk/$NDK_VERSION}"

[ -d "$NDK" ] || { echo "NDK $NDK_VERSION not found at $NDK (set ANDROID_NDK_HOME)"; exit 1; }
mkdir -p "$WORK_DIR" "$OUT_DIR"

SRC="$WORK_DIR/MobileGlues"
if [ ! -d "$SRC/.git" ]; then
  git clone https://github.com/MobileGL-Dev/MobileGlues.git "$SRC"
fi
git -C "$SRC" fetch --quiet origin "$CORE_COMMIT" || git -C "$SRC" fetch --quiet origin
git -C "$SRC" checkout --quiet "$CORE_COMMIT"
# Only the submodules the core build actually compiles (skip perfetto).
git -C "$SRC" submodule update --init --depth 1 -- \
  MobileGlues-cpp/3rdparty/SPIRV-Cross MobileGlues-cpp/3rdparty/glslang \
  MobileGlues-cpp/3rdparty/xxhash MobileGlues-cpp/include/ska

cmake -S "$SRC/MobileGlues-cpp" -B "$WORK_DIR/build" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-21 \
  -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"
cmake --build "$WORK_DIR/build" --target mobileglues -j"$(nproc)"

LIB="$WORK_DIR/build/libmobileglues.so"
[ -f "$LIB" ] || LIB="$(find "$WORK_DIR/build" -name libmobileglues.so | head -1)"
cp "$LIB" "$OUT_DIR/libmobileglues.so"
# Match the official artifact: stripped of symtab/debug, build-id retained.
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" \
  --strip-unneeded "$OUT_DIR/libmobileglues.so"

python3 "$(dirname "$0")/verify-elf.py" "$OUT_DIR/libmobileglues.so" libmobileglues.so \
  | tee "$OUT_DIR/build-info.txt"
{
  echo "source=https://github.com/MobileGL-Dev/MobileGlues commit=$CORE_COMMIT"
  echo "plugin=https://github.com/MobileGL-Dev/MobileGlues-plugin commit=ed768fb3630ce01b37d0b6f52902a9c05fe64496 version=2.0.1.1"
  echo "ndk=$NDK_VERSION abi=arm64-v8a platform=android-21 stl=c++_static build=Release"
  echo "linker_flags=-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"
  echo "source_modifications=none"
} >> "$OUT_DIR/build-info.txt"
cat "$OUT_DIR/build-info.txt"
