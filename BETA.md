Android 11 or later, ARM64. SHA-256 signing certificate fingerprint: 37691402ccf07cfe74fef15e7607b48e3d8d632daa50f13a0a090287d5e9adec

## Changes

- Russian offline dictation now checks ambiguous clock times and durations against the same audio. It can recover spoken forms such as half past, minutes before the hour and advance alerts. This may add a short delay. Check the time before saving.
- Improved parsing of Russian clock times, fractional hours, timers, advance alerts and the first day of a repeating reminder.
- In Settings → Diagnostics → Dictation test, choose Recheck saved recordings to run the new recognizer on existing recordings. Keep the screen open. No new dictation is needed. The original recordings and results stay intact. The summary counts the last attempt per prompt.
- Share the new JSON report from the summary screen before going back. It contains text and processing times for all attempts, without audio. Exported ZIP files still include voice recordings and should be kept private. Normal dictation stores no audio on disk.
- Install over the previous beta to keep your data. The stable app remains separate.

## Using the beta

This separate Android app tests offline dictation with TinyASR and Silero VAD. It runs on 64-bit ARM phones with Android 11 or later. You can keep stable Unforget installed.

- Choose English or Russian for dictation independently of the interface. Tap the microphone in the app or on a Beta widget and allow microphone access.
- Speak when the listening prompt appears. Try “Set a timer for five minutes” and “Tomorrow at ten in the morning call the doctor” as separate commands. Timers start directly. Check reminder details in the editor before saving.
- Use Done to stop early or wait for a pause. Settings → Dictation offers 1.5, 2.5 and 4 seconds and a switch back to system dictation. Each recording is limited to about one minute.
- Compare the first command with a second one within a minute. Share the diagnostic log from Settings to report slow recognition. Include the phone model and Android version separately.

Beta has its own data, notification permissions, widgets and signing key. Google Drive and Android cloud backup are disabled. Keep live reminders in the stable app. Importing the same events into both apps can cause duplicate alarms. Removing Beta deletes its local events.
