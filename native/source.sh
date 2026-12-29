#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
dest="$PWD/Unforget-source.zip"
src=${TINYASR_SOURCE:-build/tinyasr}
test "$(git -C "$src" rev-parse HEAD)" = ded454fb883c967cbb970a866170ada4b7f85fc9
git archive --format=zip -o "$dest" HEAD
zip -q "$dest" app/src/main/assets/{en-ru-uk.tzf,silero_vad.onnx}.gz
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp/tinyasr"
cp -R "$src"/{src,include,LICENSE} "$tmp/tinyasr/"
(cd "$tmp" && zip -qr "$dest" tinyasr)
