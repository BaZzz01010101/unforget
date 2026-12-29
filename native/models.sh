#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
dest=app/src/main/assets
mkdir -p "$dest"
base=https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models
fetch() {
  local file="$dest/$1" sum="$2"
  if echo "$sum  $file" | sha256sum --check --status 2>/dev/null; then return; fi
  curl -fsSL --retry 3 "$base/$1" -o "$file.part"
  echo "$sum  $file.part" | sha256sum -c -
  mv "$file.part" "$file"
}
fetch en-ru-uk.tzf.gz 5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53
fetch silero_vad.onnx.gz 4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13
