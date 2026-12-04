#!/usr/bin/env bash
# Builds the Jam library and puts it where Gradle picks up native code.
# Needs ANDROID_NDK_HOME (or NDK_HOME) and the two Rust targets.
set -euo pipefail
cd "$(dirname "$0")"
NDK="${ANDROID_NDK_HOME:-${NDK_HOME:?set ANDROID_NDK_HOME to an installed NDK}}"
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) HOST=windows-x86_64 EXT=.cmd EXE=.exe; NDK="$(cygpath -m "$NDK")" ;;
  Darwin) HOST=darwin-x86_64 EXT= EXE= ;;
  *) HOST=linux-x86_64 EXT= EXE= ;;
esac
BIN="$NDK/toolchains/llvm/prebuilt/$HOST/bin"
for pair in "aarch64-linux-android:arm64-v8a" "x86_64-linux-android:x86_64"; do
  target="${pair%%:*}" abi="${pair##*:}"
  upper="$(echo "$target" | tr 'a-z-' 'A-Z_')"
  clang="$BIN/${target}24-clang$EXT"
  env "CC_${target//-/_}=$clang" "AR_${target//-/_}=$BIN/llvm-ar$EXE" "CARGO_TARGET_${upper}_LINKER=$clang" \
    cargo build --release --target "$target"
  mkdir -p "../app/src/main/jniLibs/$abi"
  cp "target/$target/release/liboxide_jam_android.so" "../app/src/main/jniLibs/$abi/"
done
