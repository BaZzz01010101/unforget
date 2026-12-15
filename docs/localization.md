# Localization and voice entry

## Language selection

The interface and voice commands can use different languages. The interface controls menus, date formatting, notifications and feedback. The speech setting controls the recognition request, grammar and examples in the voice guide. Voice commands use Russian (ru-RU) or a matching English device region, falling back to en-US for English.

On Android 13 and later, Android owns the interface override through `LocaleManager`. Clearing the selection restores the system preference. On Android 11 and 12, `AppLanguages` stores the override in the existing preferences file. `LocalizedActivity` applies a configuration context at attachment. Widgets and alarms resolve their own contexts because they can start before any Activity. An older override is migrated once after an Android upgrade. Both translations ship together.

An installation with existing reminder data or preferences and no saved speech choice starts with Russian dictation. Other installations follow the interface until the user chooses a language. App preferences participate in Android Auto Backup. The manual event export contains events and retention periods.

## From speech to a reminder

The widget and list microphone open the same voice editor. The editor saves the requested language tag across recreation and parses the returned text using that tag. A title-only request bypasses scheduling. The device speech provider controls audio recognition and may require a language pack or network access.

The two parsers return a Kotlin `Draft`. Each grammar handles its own word forms and identifies task text. Shared code resolves the calendar, checks early hours, finds the first occurrence and computes a single advance alert. The editor confirms the result before saving.

| Phrase | Interpretation |
|---|---|
| Watch a movie at 10:05 | At 21:52, select 22:05 today. At 23:00, select 10:05 tomorrow. |
| Call tomorrow at six | Show 06:00 and an AM review hint. Explicit morning wording removes that hint. |
| Call in two months at 10 | Advance by calendar months and use 10:00. |
| Meeting on March 5 at noon, remind me an hour before | Keep noon as the event and set one alert for 11:00. |
| Check invoices on the last working day of every month at 10 | Recalculate the final Monday–Friday date each month. |
| Take a break every two hours from 9 PM to 1 AM | Include the overnight part of the window. |

The parser handles a defined set of phrases. For ambiguous numeric dates, use a named month or the editor. Without an explicit time, a named day can use the configured default. A title alone stays untimed.

## Display and persistence

- English is in `app/src/main/res/values` and Russian in `values-ru`. Keep complete phrases, positional arguments and quantity resources together. Calendar dates follow locale conventions and clocks use the Android 12/24-hour preference. The end of a daily window uses 24:00.
- Event names remain user data. New timers store the optional original duration in `generatedTimerMinutes` alongside a fallback title. Renaming a timer clears this metadata. Older timers keep their saved names. A snoozed deadline cannot recover an original timer duration.
- Never translate enum names, recurrence keys, identifiers, ISO values, zones or notification actions. Keep the existing notification channel and user preferences. A currently ringing foreground alert can retain its original wording until its next render to avoid another alert.

## Adding another language

1. Add the locale to `xml/locales_config.xml`, the supported language selection and Settings choices. Keep English fallback resources complete. Include short and full weekdays in Monday-first order and ordinal phrases in first, second, third, fourth and last groups.
2. Translate the resources, including accessibility descriptions, notification text and quantity forms. Use the Android plural categories for the language. Check local date and clock conventions and text fit at increased font sizes.
3. For voice support, register a recognition tag, implement `VoiceParser`, update `parserFor` and provide working guide examples. Reuse shared event logic. Allow only supported dictation languages in the selector.
4. Extend `ResourceTest`, language fallback cases, parser parity fixtures and device checks. Confirm that old backups load and title-only requests leave schedules intact.

## Verification

Run the following on an isolated test device with JDK 17 and Android SDK 36. Device tests change language preferences temporarily.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
./gradlew :app:connectedDebugAndroidTest
```

The JVM tests compare the schedules produced by paired guide examples at a fixed instant. Device tests exercise Android resources, backup compatibility and the voice popup using simulated recognition results. Separately test a real provider, the launcher widget, lock-screen alerts, foreground retries, language switching during delivery and Android's system language picker on API 33 or later.
