# Unforget Beta

Private offline voice experiment based on Unforget 0.1.44. Read [the test guide](BETA.md) for installation, limitations and a quick test. The app ID is `io.github.bazzz01010101.unforget.beta`. No updates go to the stable repository.

## Privacy and diagnostics

The bundled model processes 16 kHz mono audio in memory. Recording ends on cancellation or when the activity loses the foreground. The app caches extracted model weights in private storage and releases the in-memory model after about 60 seconds of inactivity. It has no Internet permission. Selecting the system recognizer delegates a new recording to the installed speech provider, which may use the network.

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

## Private releases

Keep the beta key outside the repository. Set BETA_KEYS to a directory containing beta.p12 (alias beta) and password (a single line). Run `native/sign.sh` to sign and verify the APK, native library, model contents and page alignment. Run `native/source.sh` from the Git checkout after the native build to package corresponding sources.

For private GitHub Actions releases, configure BETA_KEYSTORE with the base64-encoded beta.p12 and BETA_PASSWORD with its password. Use only a private repository. Increment versionCode, update versionName and BETA.md, then push a matching tag such as v0.2.0-beta.1. The workflow publishes a prerelease with the APK, checksum and source archive. Obtainium needs access to that private repository and prereleases enabled.

## Licenses

The original Unforget code retains the [MIT notice](LICENSE). The new offline integration and combined Beta build are offered under [GPL-3.0-or-later](app/src/main/assets/TinyASR-LICENSE.txt).

- [TinyASR](https://github.com/dkaraush/tinyasr/tree/39021c5372df3d311c9968583c60331e03ab097b) and the [multilingual model](https://huggingface.co/TelegramMessenger/TinyASR/tree/7a22af6ecb5b28aab96afb92be6b528b079a4d7d/models) are GPL-3.0-or-later. The model was trained primarily on [YODAS v3](https://huggingface.co/datasets/espnet/yodas3) by ESPnet under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). See the dataset card for per-source attribution.
- [Silero VAD](https://github.com/snakers4/silero-vad) uses the [MIT license](app/src/main/assets/Silero-LICENSE.txt).
