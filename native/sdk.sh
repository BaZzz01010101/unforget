#!/usr/bin/env bash
# GitHub's Ubuntu runners install the Android command-line tools outside PATH.
set -euo pipefail
for sdkmanager in "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "$ANDROID_HOME"/cmdline-tools/*/bin/sdkmanager; do
    if [[ -x "$sdkmanager" ]]; then
        exec "$sdkmanager" --sdk_root="$ANDROID_HOME" "$@"
    fi
done
exec sdkmanager --sdk_root="$ANDROID_HOME" "$@"
