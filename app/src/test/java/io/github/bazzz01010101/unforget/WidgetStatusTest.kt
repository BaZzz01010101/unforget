package io.github.bazzz01010101.unforget

import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class WidgetStatusTest {
    private val morning = ZonedDateTime.parse("2026-03-29T00:30+01:00[Europe/Madrid]")
    private val zone = morning.zone
    private val now = morning.toInstant().toEpochMilli()
    private val midnight = morning.plusDays(1).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
    private val hour = 3_600_000L

    @Test fun countsActiveTasksOnceIncludingIndependentTimersAndAdvanceAlerts() {
        val daily = Reminder(1, "Call", now + 4 * hour, now + 3 * hour, recurrence = Recurrence.DAILY,
            alerts = listOf(AlertRule(60), AlertRule()))
        val timer = Reminder(2, "Timer", now + 2 * hour, now + 2 * hour, timer = true)
        val rows = listOf(daily, timer, timer.copy(id = 3), daily.copy(id = 4, list = EventList.COMPLETED),
            daily.copy(id = 5, nextAlertAt = midnight, eventAt = midnight + hour),
            daily.copy(id = 6, nextAlertAt = now + 1, list = EventList.TRASH, fired = true))
        assertEquals(WidgetStatus(today = 3, refreshAt = now + hour + 1), rows.widgetStatus(now, zone))
        assertEquals(WidgetStatus(), emptyList<Reminder>().widgetStatus(now, zone))
    }

    @Test fun countdownTakesPriorityAcrossMidnightAndUsesTheEarliestSignal() {
        val at = midnight + 15 * 60_000
        val reminder = Reminder(1, "Call", at + hour, at)
        val rows = listOf(reminder, reminder.copy(id = 2, nextAlertAt = at + hour))
        assertEquals(WidgetStatus(refreshAt = at - hour + 1), rows.widgetStatus(at - hour, zone))
        assertEquals(WidgetStatus(countdown = at, arcMinutes = 60, refreshAt = at - 59 * 60_000),
            rows.widgetStatus(at - hour + 1, zone))
        assertEquals(WidgetStatus(countdown = at, arcMinutes = 16, refreshAt = midnight),
            rows.widgetStatus(midnight - 1, zone))
        assertEquals(WidgetStatus(today = 2, countdown = at, arcMinutes = 1, refreshAt = at),
            rows.widgetStatus(at - 1, zone))
    }

    @Test fun theLocalDayStartsAtMidnightEvenOnShortDays() {
        val at = midnight + 3 * hour
        val rows = listOf(Reminder(1, "Call", at, at))
        assertEquals(WidgetStatus(refreshAt = midnight), rows.widgetStatus(now, zone))
        assertEquals(1, rows.widgetStatus(midnight, zone).today)
    }

    @Test fun anyUnansweredSignalHighlightsTheEarliestCountdownUntilHandled() {
        val fired = Reminder(1, "Call", now, now).fireIfDue(now, 120)!!
        val timer = Reminder(2, "Timer", now + 90_000, now + 90_000, timer = true)
        val longRetry = listOf(fired).widgetStatus(now, zone)
        assertTrue(longRetry.missed)
        assertEquals(fired.nextAlertAt, longRetry.countdown)
        assertEquals(0, longRetry.arcMinutes)
        val status = listOf(fired, timer).widgetStatus(now, zone)
        assertEquals(WidgetStatus(2, timer.nextAlertAt, true, 2, now + 30_000), status)
        val snoozed = fired.snooze(morning.toInstant(), 5)
        assertEquals(status.copy(missed = false), listOf(snoozed, timer).widgetStatus(now, zone))
        assertFalse(listOf(fired.archived(EventList.COMPLETED, now), timer).widgetStatus(now, zone).missed)
    }

    @Test fun lateDeliveryNeverStartsANegativeCountdown() {
        val overdue = Reminder(1, "Due", now, now)
        assertEquals(WidgetStatus(), listOf(overdue).widgetStatus(now, zone))
    }
}
