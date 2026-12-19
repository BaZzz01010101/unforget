package io.github.bazzz01010101.unforget

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    @Test fun malformedSchedulesAreRejectedInsteadOfSilentlyReset() {
        val reminder = Reminder(1, "Call", 1800000000000, 0, alerts = listOf(AlertRule(90), AlertRule(30)))
        val backup = EventBackup(listOf(reminder), 30, 30)
        for ((key, value) in listOf("alerts" to "invalid", "alerts" to JSONArray().put(30),
            "alertIndex" to "invalid", "attempts" to 0.5, "localTime" to "invalid",
            "createdAt" to "1000", "editedAt" to -1, "createdAt" to 253402300800000L)) {
            val json = JSONObject(backup.encode())
            json.getJSONArray("events").getJSONObject(0).put(key, value)
            assertTrue(key, runCatching { EventBackup.decode(json.toString()) }.isFailure)
        }
    }

    @Test fun answeredAlertsStayAnsweredAfterRestore() {
        val rules = listOf(AlertRule(clock = java.time.LocalTime.of(21, 0), days = 1), AlertRule(90), AlertRule(30))
        val r = Reminder(1, "Call", 1800000000000, 0, alerts = rules, scheduledZone = java.time.ZoneOffset.UTC)
        val answered = r.acknowledge()!!
        val backup = EventBackup(listOf(answered), 30, 30)
        val saved = EventBackup.decode(backup.encode()).events.single()
        assertEquals(answered, saved)
        assertEquals(r.eventAt - 90 * 60000, saved.nextAlertAt)
        assertEquals(r.eventAt - 30 * 60000, saved.followingAlert)
    }

    @Test fun legacyRecordsSurviveRoundTrip() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val backup = EventBackup.decode(assets.open("legacy.json").bufferedReader().use { it.readText() })
        assertEquals("Чай • Tea", backup.events[1].title)
        assertTrue(backup.events.all { it.createdAt == 0L && it.editedAt == 0L })
        assertEquals(backup, EventBackup.decode(backup.encode()))
    }

    @Test fun eventHistoryRoundTripsWithEitherTimestampUnknown() {
        val reminder = Reminder(1, "Call", 1800000000000, 1800000000000, createdAt = 1700000000000, editedAt = 1710000000000)
        val timer = reminder.copy(id = 2, timer = true, editedAt = 0)
        val editedLegacy = reminder.copy(id = 3, createdAt = 0)
        val backup = EventBackup(listOf(reminder, timer, editedLegacy), 30, 30)
        val json = backup.encode()
        val rows = JSONObject(json).getJSONArray("events")
        assertTrue(!rows.getJSONObject(1).has("editedAt"))
        assertTrue(!rows.getJSONObject(2).has("createdAt"))
        assertEquals(backup, EventBackup.decode(json))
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
