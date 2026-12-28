#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tools="$ANDROID_HOME/build-tools/36.0.0"
version=$(sed -n 's/^ *versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
apk=Unforget-Beta-$version.apk
unsigned=app/build/outputs/apk/release/Unforget-Beta-$version-release-unsigned.apk
"$tools/apksigner" sign --ks "$BETA_KEYS/beta.p12" --ks-key-alias beta --ks-pass "file:$BETA_KEYS/password" --out "$apk" "$unsigned"
"$tools/apksigner" verify --print-certs "$apk"
"$tools/zipalign" -c -P 16 4 "$apk"
mkdir -p build
# Android Gradle expands .gz files while merging assets.
for item in en-ru-uk.tzf silero_vad.onnx; do
    unzip -p "$apk" "assets/$item" | cmp - <(gzip -dc "app/src/main/assets/$item.gz")
done
unzip -p "$apk" lib/arm64-v8a/libufvoice.so | cmp - app/src/main/jniLibs/arm64-v8a/libufvoice.so
"$tools/aapt" dump badging "$apk" > build/badging.txt
grep -F "package: name='io.github.bazzz01010101.unforget.beta'" build/badging.txt
grep -F "native-code: 'arm64-v8a'" build/badging.txt
if grep -q 'android.permission.INTERNET' build/badging.txt; then exit 1; fi
sha256sum "$apk" > SHA256SUMS
