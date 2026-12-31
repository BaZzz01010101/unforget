# Unforget

Android reminders and quick timers with a home screen widget. Unforget runs on Android 11 and newer. Reminders live on the device, and Android backs them up to your Google account.

- Dictate a reminder in English or Russian and review it before saving. Try “Call tomorrow at six” or “Meeting on January 21, 2028 at 1:15 PM, remind me a day before”.
- Keep the event time visible when an advance alert is snoozed. Select a reminder in the list and use the one-day move option to move the event to the next calendar day.
- Open an event to see all its reminders and the next three occurrences in a series. Creation and edit times appear when known. Moving an event updates its edit time. Snoozing or repeating it leaves that time unchanged.
- Use the local time option to keep the same clock time when crossing time zones. It starts checked for recurring events and unchecked for one-time events. With it off, the schedule stays in the original zone.
- Start independent quick timers from six editable presets or choose a duration from one minute to twelve hours. Explicit commands like “Set a timer for five minutes” start immediately.
- Add a microphone shortcut, the three-button widget or the upcoming reminders widget. Resize the agenda to show up to three alerts. For light wallpapers, enable dark icons under **Settings → Widgets**.
- The three-button widget counts today's remaining tasks, including timers. In the last hour it shows the time to the next alert and a shrinking orange arc. An orange countdown background means an alert is still unanswered. Acknowledging or snoozing it clears the highlight unless another alert is unanswered.
- When several reminders ring together, swipe across the reminder to switch between them. The counter and segments show your position. Swipe the bottom bar separately to reveal actions on the lock screen. In the notification shade, expand the group and then an individual reminder to answer or snooze it.
- Snooze a recurring reminder only before its next signal. Snooze is hidden for repeats every five minutes or less and when five minutes or less remain. Tomorrow uses the original clock time. If that is the next occurrence, its scheduled alerts stay in place.
- An explicit move affects one occurrence. If it overlaps the next occurrence, the moved reminder appears separately.

## Language and dictation

Choose **Settings → Language → App language** for the interface and **Dictation language** for speech. For English menus and Russian voice commands, choose **English** and **Русский** respectively. The **Voice commands** guide shows examples in the dictation language. The microphone inside the title field only changes the title.

The interface follows the first supported device language and falls back to English. New installations default to dictating in the interface language. Upgrades with existing local data keep Russian dictation. Android 13 and newer also offer an app language setting in Android Settings.

Switch between light and dark themes under Settings → Appearance. Home screen widget icons have a separate setting.

Offline dictation is the default for English and Russian. Allow microphone access and speak after the short cue. Tap the check mark to finish early or use Back to discard. The live text may change while the app checks ambiguous times. Choose TinyASR or Android's system speech provider under Settings → Dictation → Speech recognition. The pause, recording start sound and volume controls are available only with TinyASR. Switching providers preserves these settings. Normal offline dictation keeps audio in memory only.

The optional dictation test under Diagnostics saves recordings locally until you reset the test or clear the app data. Its ZIP export contains your voice. Keep it private. See [speech testing](tools/speech) for local replay and synthetic tests.

Review the date and time after dictation. Use month names for spoken dates to avoid ambiguity.

See [Localization](docs/localization.md) for language resources, parsing rules and tests.

## Archived events and backups

Select events in the main list and tap the bin to delete them. The menu opens **Trash** and **Completed**. Each list keeps events for 30 days by default and has its own retention setting, including **Keep forever**. Restore returns an event to the active list. If the event or its alert is already due, first correct its time in the editor and save.

For optional automatic snapshots, open **Settings → Backup → Google Drive**. After authorization, event changes queue a background backup to hidden app storage. Restore lets you choose a snapshot before replacing all three lists and their retention periods. On a new phone you can restore before turning uploads on. Google Play services and [OAuth registration for the signed build](docs/google-drive.md) are required.

Android Auto Backup can also restore events and app preferences during installation when enabled in Android settings.

To keep a separate copy, open the main menu and use **Export** to save everything to one JSON file. **Import** asks before replacing local events and reschedules active reminders.

## Install and update

Download `Unforget-<version>.apk` from [Releases](https://github.com/BaZzz01010101/unforget/releases/latest) and open it on the phone. Every release is signed with the same certificate, so a new one installs over the old one and keeps the events. `SHA256SUMS` lists the checksum of the APK.

To get updates automatically, install [Obtainium](https://github.com/ImranR98/Obtainium) and add `https://github.com/BaZzz01010101/unforget`. Obtainium checks the releases and installs new versions.

## Release

Raise `versionCode` and `versionName` in `app/build.gradle.kts`, commit, then push a tag with the same version:

```sh
git tag v0.1.44
git push origin main v0.1.44
```

The [Release workflow](.github/workflows/release.yml) checks that the tag matches `versionName`, runs the tests and lint, builds the release APK, signs it and publishes it on the Releases page. The signing key and its password are secrets of the `release` environment, which gives them only to runs for `v*` tags.

## Build and test

On Linux, install Rust 1.101.0 with the aarch64-linux-android, armv7-linux-androideabi, x86_64-linux-android and i686-linux-android targets. Set ANDROID_NDK_HOME to NDK 28.2.13676358. Run `native/build.sh` before Gradle to build the recognizer and verify the models. The release asset Unforget-source.zip includes the pinned source and models. A Git checkout fetches them on first build.

Install JDK 17, Android SDK Platform 36, and Android Build Tools 36.0.0. Set `ANDROID_HOME` to the SDK directory, or set `sdk.dir` in a local `local.properties`.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The test APK is written to `app/build/outputs/apk/debug/Unforget-<version>-debug.apk`, for example `Unforget-0.1.7-debug.apk`. Debug builds use a development signature.

## Reminder alerts

Choose **Add reminder** to schedule more alerts for the same event. Try “Meeting tomorrow at 8 PM, remind me an hour before and the day before at 9 PM”. Check the dates in the editor before saving. For repeating events, the previous evening stays at the chosen local time even across daylight saving changes.

Use **Got it** to silence an intermediate alert and keep the next scheduled one. An unanswered intermediate alert sounds up to three times. Snoozing cannot push it past the next planned alert. The final alert repeats until you act. **Done** completes the occurrence, and the flag in the main list lets you complete it early.

Unforget plays the alert sound and vibration itself, using the melody, sound and vibration set in **Settings → Alert**. Android notification settings control only how the alert is shown, so muting the Reminders notification category doesn't silence a reminder. Setting a sound for that category in Android plays it in addition to the Unforget melody.

## Delivery diagnostics

After a missed alert, open **Settings → Diagnostics → Share delivery log**. Choose a trusted app to receive a read-only UTF-8 text snapshot. The log includes local event IDs, times, system state and delivery stages. It excludes titles, speech, account details and sound paths. Neither automatic backup includes it. Cached snapshots older than a day are cleaned up on subsequent logging or export.

Entries use UTC and elapsed milliseconds since boot. Match the ID and revision across scheduling, receiver, service and playback stages. A playback sample reports Android's player state only. It cannot establish what was audible. Writes run in the background. Process termination, storage failures or a full queue can leave gaps. The journal keeps at most 5,000 entries and removes entries older than 30 days on write or export.

To investigate a late signal, compare `DUE lateMs` with the interval between `SERVICE_REQUEST` and `SERVICE_ENTER`. A large `lateMs` means the receiver was already late. `HANDOFF_TIMEOUT` means the service had not finished starting when the ten-second CPU wake lock expired. After `SERVICE_DENIED` or `FOREGROUND_FAILED`, look for `NOTIFY_RETURNED` and the playback entries to see how far the fallback got.

## Android permissions

Unforget briefly keeps the CPU awake while transferring an alarm to the ringing service (at most ten seconds). After restarting a phone, unlock it once to restore scheduled alerts.

On Android 13 and newer, enable notifications. In **Settings**, **Reminder delivery** opens Android notification settings. The main list warns when notifications are off or when the Reminders category can't pop up on screen. Android 12 and newer have a separate exact-alarm setting. Without exact alarms, alerts can arrive late, and the sound plays only while Android keeps Unforget running. Android 14 and newer also have a full-screen alert setting. When full-screen access is unavailable, Android can show the alert as a notification. Offline voice entry requires microphone permission.

## License

Unforget is released under the [MIT License](LICENSE). The following components have their own licenses.

- [TinyASR](https://github.com/dkaraush/tinyasr/tree/ded454fb883c967cbb970a866170ada4b7f85fc9) and the [multilingual model](https://huggingface.co/TelegramMessenger/TinyASR/tree/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models) are [Apache 2.0](app/src/main/assets/TinyASR-LICENSE.txt). The model was trained primarily on [YODAS v3](https://huggingface.co/datasets/espnet/yodas3) by ESPnet under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). See the dataset card for per-source attribution.
- [Silero VAD](https://github.com/snakers4/silero-vad) uses the [MIT license](app/src/main/assets/Silero-LICENSE.txt).
