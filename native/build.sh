#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
rev=39021c5372df3d311c9968583c60331e03ab097b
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
rustc --edition 2024 --crate-name tinyasr --crate-type rlib --target aarch64-linux-android \
  --cfg 'feature="std"' --cfg 'feature="c-api"' -C opt-level=3 -C panic=abort -C relocation-model=pic \
  "$src/src/lib.rs" -o build/libtinyasr.rlib
rustc --edition 2024 --crate-type staticlib --target aarch64-linux-android \
  --extern tinyasr=build/libtinyasr.rlib -C opt-level=3 -C panic=abort -C relocation-model=pic \
  native/review.rs -o build/aarch64-linux-android.a
native/link.sh "$src" build/aarch64-linux-android.a
native/models.sh
