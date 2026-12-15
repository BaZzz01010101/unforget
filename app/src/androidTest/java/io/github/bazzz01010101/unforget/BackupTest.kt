package io.github.bazzz01010101.unforget

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupTest {
    @Test fun legacyRecordsSurviveRoundTrip() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val backup = EventBackup.decode(assets.open("legacy.json").bufferedReader().use { it.readText() })
        assertEquals("Чай • Tea", backup.events[1].title)
        assertEquals(backup, EventBackup.decode(backup.encode()))
    }

    @Test fun onlyGeneratedTimerNamesFollowTheInterface() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val english = app.forLocale(java.util.Locale.US).formats
        val russian = app.forLocale(java.util.Locale.forLanguageTag("ru")).formats
        val timer = Reminder(1, "Timer · 15 min", 100, 100, timer = true, generatedTimerMinutes = 15)
        val restored = EventBackup.decode(EventBackup(listOf(timer), 30, 30).encode()).events.single()
        assertEquals("Timer · 15 min", english.title(restored))
        assertEquals("Таймер · 15 мин", russian.title(restored))
        val named = restored.copy(title = "Tea", generatedTimerMinutes = null)
        assertEquals("Tea", russian.title(named))
    }
}
