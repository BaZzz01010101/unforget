Android 11 or later, ARM64. SHA-256 signing certificate fingerprint: 37691402ccf07cfe74fef15e7607b48e3d8d632daa50f13a0a090287d5e9adec

## Changes

- Test offline dictation with 100 Russian prompts in Settings → Diagnostics → Dictation test.
- Read the displayed prompt when listening starts. The test compares the result with an answer key without scheduling reminders or starting timers.
- Leave after any saved phrase. Reopen the test to continue, even after restarting the phone. Cancelled recordings leave the current phrase available.
- Repeat the last phrase or share a partial or complete JSON report. The score uses the latest attempt for each phrase. The report includes all test transcripts, parser results and timing settings. Review it before sharing.
- Start over clears the local test history after confirmation. The test saves no audio and leaves ordinary dictation unchanged.

## Using the beta

This separate Android app tests offline dictation with TinyASR and Silero VAD. It runs on 64-bit ARM phones with Android 11 or later. You can keep stable Unforget installed.

- Choose English or Russian for dictation independently of the interface. Tap the microphone in the app or on a Beta widget and allow microphone access.
- Speak when the listening prompt appears. Try “Set a timer for five minutes” and “Tomorrow at ten in the morning call the doctor” as separate commands. Timers start directly. Check reminder details in the editor before saving.
- Use Done to stop early or wait for a pause. Settings → Dictation offers 1.5, 2.5 and 4 seconds and a switch back to system dictation. Each recording is limited to about one minute.
- Compare the first command with a second one within a minute. Share the diagnostic log from Settings to report slow recognition. Include the phone model and Android version separately.

Beta has its own data, notification permissions, widgets and signing key. Google Drive and Android cloud backup are disabled. Keep live reminders in the stable app. Importing the same events into both apps can cause duplicate alarms. Removing Beta deletes its local events.
