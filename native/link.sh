#!/usr/bin/env bash
set -euo pipefail
out=app/src/main/jniLibs/arm64-v8a
mkdir -p "$out"
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" --target=aarch64-linux-android30 \
  -shared -fPIC -O2 -Wl,-soname,libufvoice.so,-z,max-page-size=16384,--gc-sections,--exclude-libs,ALL,--no-undefined \
  -I"$1/include" native/bridge.c "$2" -ldl -llog -lm -s -o "$out/libufvoice.so"
