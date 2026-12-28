# Unforget Beta

This branch adds experimental offline dictation to Unforget 0.1.44. Read [the test guide](BETA.md) for installation, limitations and a quick test. The app ID is `io.github.bazzz01010101.unforget.beta`. It installs alongside [stable Unforget](https://github.com/BaZzz01010101/unforget/tree/main).

## Privacy and diagnostics

The bundled model processes 16 kHz mono audio in memory. Recording ends on cancellation or when the activity loses the foreground. The app caches extracted model weights in private storage and releases the in-memory model after about 60 seconds of inactivity. It has no Internet permission. Selecting the system recognizer delegates a new recording to the installed speech provider, which may use the network.

The optional Russian dictation test saves voice recordings, prompts, transcripts, parser output and settings in private local storage until you start over. Ordinary dictation and the original text-only test do not save audio. The JSON report contains no audio. Only the ZIP export includes your voice. Choose a trusted destination. Resetting a test does not delete exported files.

To replay the same inputs on a computer, open the ZIP and read the attempts in manifest.json. Each audio field names a mono WAV file (16 kHz, signed 16-bit little-endian PCM). Each prompt is the intended reading, not a verified transcript. The transcript is TinyASR output. The expected and actual fields describe the reminder or timer. Each retry has its own file. Review misread prompts before scoring. Keep recordings private and outside the repository.

The diagnostic log stays local until shared. Voice entries contain microphone readiness, cold or warm load, first text, audio duration, finalization, elapsed time, sampled native heap size, and reminder parsing timings. The heap sample covers the process. It is not a measurement of total RAM or model size. Voice log entries omit recordings and transcripts.

## Build on Linux

Install JDK 17, Android SDK 36 with build tools 36.0.0, NDK r28c, Rust 1.101.0, Git, curl, gzip, zip and unzip. Set ANDROID_HOME and JAVA_HOME. Run from the repository root.

```sh
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
rustup toolchain install 1.101.0 --profile minimal --target aarch64-linux-android
RUSTUP_TOOLCHAIN=1.101.0 native/build.sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest :app:assembleRelease
```

The native script builds the JNI library and verifies both models. It uses the TinyASR source and model files in the release source archive when present. A Git checkout fetches the pinned revisions. Always run the native step before Gradle. Use an ARM64 Android test device for connected tests. Use separate devices for debug and signed Beta installs because they use different certificates.

## Beta releases

Keep the beta key outside the repository. Set BETA_KEYS to a directory containing beta.p12 (alias beta) and password (a single line). Run `native/sign.sh` to sign and verify the APK, native library, model contents and page alignment. Run `native/source.sh` from the Git checkout after the native build to package corresponding sources.

A push to `feature/tinyasr` builds and tests the project without signing credentials. Only matching tags such as `v0.2.0-beta.1` run the signing job. Create a GitHub environment named `beta` in this repository, restrict deployments to the tag pattern `v*-beta.*` and configure two environment secrets.

- `BETA_KEYSTORE` holds the base64-encoded beta.p12 file.
- `BETA_PASSWORD` holds its password.

Use the original Beta signing certificate. Its SHA-256 fingerprint is `37691402ccf07cfe74fef15e7607b48e3d8d632daa50f13a0a090287d5e9adec`. Never use the stable signing key for this package.

For each subsequent beta, increment versionCode, update versionName and BETA.md, and wait for the branch build to pass before tagging the tested commit. The workflow verifies the signing certificate and publishes a GitHub prerelease with the APK, checksums and corresponding sources. Stable remains the latest release.

For Obtainium, enable prereleases and filter APK names with `^Unforget-Beta-.*[.]apk$`. Keep a separate entry for stable and leave prereleases disabled there.

## Licenses

The original Unforget code retains the [MIT notice](LICENSE). The new offline integration and combined Beta build are offered under [GPL-3.0-or-later](app/src/main/assets/TinyASR-LICENSE.txt).

- [TinyASR](https://github.com/dkaraush/tinyasr/tree/39021c5372df3d311c9968583c60331e03ab097b) and the [multilingual model](https://huggingface.co/TelegramMessenger/TinyASR/tree/7a22af6ecb5b28aab96afb92be6b528b079a4d7d/models) are GPL-3.0-or-later. The model was trained primarily on [YODAS v3](https://huggingface.co/datasets/espnet/yodas3) by ESPnet under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). See the dataset card for per-source attribution.
- [Silero VAD](https://github.com/snakers4/silero-vad) uses the [MIT license](app/src/main/assets/Silero-LICENSE.txt).
