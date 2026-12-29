#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
rev=ded454fb883c967cbb970a866170ada4b7f85fc9
mkdir -p build
src=build/tinyasr
if [[ -f tinyasr/src/lib.rs ]]; then
    # Release source archive contains the pinned tree and model assets.
    src=tinyasr
else
    if [[ ! -d "$src/.git" ]]; then
        git init -q "$src"
        git -C "$src" remote add origin https://github.com/dkaraush/tinyasr.git
    fi
    git -C "$src" fetch --filter=blob:none --depth=1 origin "$rev"
    git -C "$src" sparse-checkout set --no-cone "/src/" "/include/" "/LICENSE"
    git -C "$src" checkout --detach "$rev"
fi
cmp "$src/LICENSE" app/src/main/assets/TinyASR-LICENSE.txt
build_voice() {
  local target=$1 abi=$2
  local flags=()
  # TinyASR uses NEON assembly on 32-bit ARM, as supported by Android 11.
  if [[ "$abi" == armeabi-v7a ]]; then flags=(-C target-feature=+neon); fi
  rustc --edition 2024 --crate-name tinyasr --crate-type rlib --target "$target" "${flags[@]}" \
    --cfg 'feature="std"' --cfg 'feature="c-api"' -C opt-level=3 -C panic=abort -C relocation-model=pic \
    "$src/src/lib.rs" -o build/libtinyasr.rlib
  rustc --edition 2024 --crate-type staticlib --target "$target" "${flags[@]}" \
    --extern tinyasr=build/libtinyasr.rlib -C opt-level=3 -C panic=abort -C relocation-model=pic \
    native/review.rs -o build/"$target".a
  native/link.sh "$src" "build/$target.a" "$abi" "$target"
}
build_voice aarch64-linux-android arm64-v8a
build_voice armv7-linux-androideabi armeabi-v7a
build_voice x86_64-linux-android x86_64
build_voice i686-linux-android x86
native/models.sh
