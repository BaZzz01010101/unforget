# Unforget

Android reminders and quick timers with a home screen widget. Unforget runs on Android 11 and newer and keeps reminders on the device.

- Dictate a reminder in Russian and review the result before saving. For example, you can ask to stop by home tomorrow at six or schedule a meeting for January 21, 2028 at 13:15 with a reminder one day in advance.
- Keep the event time visible when an advance alert is snoozed. Select a reminder in the list and use the one-day move option to move the event to the next calendar day.
- Start independent quick timers from six editable presets or choose a duration from one minute to twelve hours.

## Build and test

Install JDK 17, Android SDK Platform 36, and Android Build Tools 36.0.0. Set `ANDROID_HOME` to the SDK directory, or set `sdk.dir` in a local `local.properties`.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The test APK is written to `app/build/outputs/apk/debug/Unforget-<version>-debug.apk`, for example `Unforget-0.1.7-debug.apk`. Debug builds use a development signature.

## Android permissions

On Android 13 and newer, enable notifications. Use **Reminder delivery** in the app menu to review exact alarm access and, on Android 14 and newer, full-screen alert access. When full-screen access is unavailable, Android can show the alert as a notification. Voice entry uses the device's speech recognition provider.
