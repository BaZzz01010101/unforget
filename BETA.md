Android 11 or later, ARM64. SHA-256 signing certificate fingerprint: 37691402ccf07cfe74fef15e7607b48e3d8d632daa50f13a0a090287d5e9adec

## Changes

- Open Settings → Diagnostics → Dictation test for 100 new Russian prompts mixing times, reminders, timers and repeats. The new set starts separately. If you have earlier text results, open Original test to resume or export them.
- The new test saves your voice on this phone. Read each prompt as written. Repeat it if you misspeak. You can leave after any saved attempt and resume later.
- Save recordings and results (ZIP) writes a portable collection of WAV files and a matching manifest. It includes your voice and all saved attempts. Keep it private. Share results (JSON) exports only text.
- Start over deletes the current set on the phone. Exported copies remain. Ordinary dictation saves no audio. The tests never schedule events or timers.

## Using the beta

This separate Android app tests offline dictation with TinyASR and Silero VAD. It runs on 64-bit ARM phones with Android 11 or later. You can keep stable Unforget installed.

- Choose English or Russian for dictation independently of the interface. Tap the microphone in the app or on a Beta widget and allow microphone access.
- Speak when the listening prompt appears. Try “Set a timer for five minutes” and “Tomorrow at ten in the morning call the doctor” as separate commands. Timers start directly. Check reminder details in the editor before saving.
- Use Done to stop early or wait for a pause. Settings → Dictation offers 1.5, 2.5 and 4 seconds and a switch back to system dictation. Each recording is limited to about one minute.
- Compare the first command with a second one within a minute. Share the diagnostic log from Settings to report slow recognition. Include the phone model and Android version separately.

Beta has its own data, notification permissions, widgets and signing key. Google Drive and Android cloud backup are disabled. Keep live reminders in the stable app. Importing the same events into both apps can cause duplicate alarms. Removing Beta deletes its local events.
