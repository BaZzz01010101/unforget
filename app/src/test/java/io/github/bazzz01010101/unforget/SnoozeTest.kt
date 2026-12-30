package io.github.bazzz01010101.unforget

import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class SnoozeTest {
    private val at = ZonedDateTime.parse("2026-03-28T14:00+01:00[Europe/Madrid]")
    private val zone = at.zone
    private val now = at.toInstant()
    private val ms = now.toEpochMilli()
    private val tomorrow = at.plusDays(1).toInstant().toEpochMilli()
    private val daily = Reminder(1, "Call", ms, ms, recurrence = Recurrence.DAILY, scheduledZone = zone)
        .fireIfDue(ms, 5)!!

    @Test fun tomorrowKeepsTheNextDailyOccurrenceAndItsWarnings() {
        for (alerts in listOf(emptyList(), listOf(AlertRule()), listOf(AlertRule(15), AlertRule()))) {
            val current = daily.copy(alerts = alerts, alertIndex = alerts.lastIndex.coerceAtLeast(0))
            val next = current.snoozeOptions(now, zone).tomorrow!!
            assertEquals(current.nextInSeries(now, zone), next)
            assertEquals(tomorrow, next.eventAt)
            assertEquals(tomorrow - if (alerts.size == 2) 900_000 else 0, next.nextAlertAt)
            assertFalse(next.fired)
        }
    }

    @Test fun tomorrowAfterADelayUsesTheEventClockAndKeepsTheTwoDayCycleAcrossDst() {
        val alternate = daily.copy(recurrence = Recurrence(Frequency.DAYS, 2), advanceMinutes = 15)
        val later = now.plusSeconds(3 * 3600)
        val delayed = alternate.snooze(now, 180).fireIfDue(later.toEpochMilli(), 5)!!
        val moved = delayed.snoozeOptions(later, zone).tomorrow!!
        assertEquals(tomorrow, moved.nextAlertAt)
        assertEquals(tomorrow, moved.eventAt)
        assertEquals(at.toLocalDateTime(), moved.seriesAnchor)
        val next = moved.nextInSeries(at.plusDays(1).toInstant(), zone)!!
        assertEquals(at.plusDays(2).toInstant().toEpochMilli(), next.eventAt)
        assertEquals(next.eventAt - 900_000, next.nextAlertAt)
    }

    @Test fun intradayStopsBeforeTheNextSignalAndExpiresAtFiveMinutes() {
        val quarter = daily.copy(recurrence = Recurrence(Frequency.MINUTES, 15))
        val options = quarter.snoozeOptions(now, zone)
        assertEquals(14, options.maxMinutes)
        assertEquals(ms + 60_000, options.refreshAt)
        assertNull(options.tomorrow)
        assertEquals(5, quarter.snoozeOptions(now.plusMillis(599_999), zone).maxMinutes)
        for (seconds in listOf(600L, 900L, 1200L)) {
            assertEquals(0, quarter.snoozeOptions(now.plusSeconds(seconds), zone).maxMinutes)
        }
        val frequent = daily.copy(recurrence = Recurrence(Frequency.MINUTES, 5))
        assertEquals(0, frequent.snoozeOptions(now, zone).maxMinutes)
        assertNull(frequent.snoozeOptions(now, zone).tomorrow)
    }

    @Test fun bothCurrentAndNextWarningsLimitTheSlider() {
        val early = daily.copy(alerts = listOf(AlertRule(15), AlertRule()), alertIndex = 0)
        val before = early.snoozeOptions(now.minusSeconds(15 * 60), zone)
        assertEquals(14, before.maxMinutes)
        assertNull(before.tomorrow)
        val late = early.copy(alertIndex = 1).snoozeOptions(at.plusDays(1).minusMinutes(35).toInstant(), zone)
        assertEquals(19, late.maxMinutes)
        assertNull(late.tomorrow)
    }

    @Test fun oneTimeAndLongDelaysKeepTheUsualSliderRange() {
        val once = daily.copy(recurrence = Recurrence.ONCE)
        assertEquals(720, once.snoozeOptions(now, zone).maxMinutes)
        assertEquals(tomorrow, once.snoozeOptions(now, zone).tomorrow!!.eventAt)
        assertEquals(720, daily.snoozeOptions(now, zone).maxMinutes)
        assertNull(daily.snoozeOptions(at.plusDays(1).withHour(1).toInstant(), zone).tomorrow)
    }
}
