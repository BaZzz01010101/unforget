# Unforget

Android reminders and quick timers with a home screen widget. Unforget runs on Android 11 and newer. Reminders live on the device, and Android backs them up to your Google account.

- Dictate a reminder in Russian and review the result before saving. For example, you can ask to stop by home tomorrow at six or schedule a meeting for January 21, 2028 at 13:15 with a reminder one day in advance.
- Keep the event time visible when an advance alert is snoozed. Select a reminder in the list and use the one-day move option to move the event to the next calendar day.
- Start independent quick timers from six editable presets or choose a duration from one minute to twelve hours.

## Archived events and backups

Select events in the main list and tap the bin to delete them. The menu opens **Trash** and **Completed**. Each list keeps events for 30 days by default and has its own retention setting, including **Keep forever**. Restore returns an event to the active list. If the event or its alert is already due, first correct its time in the editor and save.

Android backs up all three lists, their retention periods and the app settings automatically, about once a day while the phone is charging on Wi-Fi. The copy goes to a hidden app folder in Google Drive: it doesn't appear among your Drive files or count toward your storage. When you reinstall Unforget with the same Google account, Android restores the events and Unforget reschedules their alerts. This needs Google backup turned on in Android settings. **Settings → Backup → Google Drive** shows when the last copy was made.

To keep a separate copy, use **Save to file** to export everything to one JSON file. **Restore from file** asks before replacing local events and reschedules active reminders.

## Build and test

Install JDK 17, Android SDK Platform 36, and Android Build Tools 36.0.0. Set `ANDROID_HOME` to the SDK directory, or set `sdk.dir` in a local `local.properties`.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The test APK is written to `app/build/outputs/apk/debug/Unforget-<version>-debug.apk`, for example `Unforget-0.1.7-debug.apk`. Debug builds use a development signature.

## Reminder alerts

Unforget plays the alert sound and vibration itself, using the melody, sound and vibration set in **Settings → Alert**. Android notification settings control only how the alert is shown, so muting the Reminders notification category doesn't silence a reminder. Setting a sound for that category in Android plays it in addition to the Unforget melody.

## Android permissions

On Android 13 and newer, enable notifications. In **Settings**, **Reminder delivery** opens Android notification settings. The main list warns when notifications are off or when the Reminders category can't pop up on screen. Android 12 and newer have a separate exact-alarm setting. Without exact alarms, alerts can arrive late, and the sound plays only while Android keeps Unforget running. Android 14 and newer also have a full-screen alert setting. When full-screen access is unavailable, Android can show the alert as a notification. Voice entry uses the device's speech recognition provider.
