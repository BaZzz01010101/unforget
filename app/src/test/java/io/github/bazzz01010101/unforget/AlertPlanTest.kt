package io.github.bazzz01010101.unforget

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class AlertPlanTest {
    private val event = ZonedDateTime.parse("2026-12-18T20:00+01:00[Europe/Madrid]")
    private val eve = AlertRule(clock = LocalTime.of(21, 0), days = 1)
    private val rules = listOf(AlertRule(90), eve)
    private val times = rules.deadlines(event)
    private val reminder = Reminder(1, "Call", event.toInstant().toEpochMilli(), times.first(), alerts = rules)

    @Test fun plannedAlertsSurviveSnoozeAndRetries() {
        val first = reminder.fireIfDue(times.first(), 5)!!
        assertEquals(times.last(), first.followingAlert)
        assertEquals(times.last(), first.acknowledge()!!.nextAlertAt)
        val delayed = first.snooze(Instant.ofEpochMilli(times.first()), 1440)
        assertEquals(times.last(), delayed.nextAlertAt)
        val second = first.fireIfDue(first.nextAlertAt, 5)!!
        val third = second.fireIfDue(second.nextAlertAt, 5)!!
        assertEquals(times.last(), third.nextAlertAt)
        for (r in listOf(reminder, third, delayed, first.acknowledge()!!)) {
            val last = r.fireIfDue(times.last(), 5)!!
            assertNull(last.followingAlert)
            assertNull(last.acknowledge())
            assertEquals(times.last() + 300000, last.nextAlertAt)
        }
    }

    @Test fun movingAFixedZoneEventKeepsItsWallClockAlertsInTheOriginalZone() {
        val ny = ZoneId.of("America/New_York")
        val future = event.withYear(2040)
        val fixed = reminder.copy(eventAt = future.toInstant().toEpochMilli(),
            nextAlertAt = rules.deadlines(future).first(), scheduledZone = future.zone)
        val shifted = fixed.movedBy(60, ny)
        assertEquals(eve.at(future.plusHours(1)).toInstant().toEpochMilli(), shifted.nextAlertAt)
        val tomorrow = fixed.moveToDay(future.toLocalDate().plusDays(1), ny)
        assertEquals(eve.at(future.plusDays(1)).toInstant().toEpochMilli(), tomorrow.nextAlertAt)
        for (moved in listOf(shifted, tomorrow)) assertEquals(moved.deadlines().first(), moved.nextAlertAt)
    }

    @Test fun travelAfterTheLastRetryDoesNotCreateAnotherRetry() {
        val ny = ZoneId.of("America/New_York")
        var pending = reminder.copy(localTime = true, scheduledZone = event.zone)
        repeat(3) { pending = pending.fireIfDue(pending.nextAlertAt, 5)!! }
        assertEquals(pending.followingAlert, pending.nextAlertAt)
        val moved = pending.inZone(ny)
        assertEquals(moved.followingAlert, moved.nextAlertAt)
        assertNull(moved.fireIfDue(pending.nextAlertAt, 5))
    }

    @Test fun wallClockAndSeriesReset() {
        val sunday = event.withMonth(3).withDayOfMonth(29)
        assertEquals(22, Duration.between(eve.at(sunday), sunday).toHours())
        val next = reminder.copy(recurrence = Recurrence.WEEKLY).acknowledge()!!
            .nextInSeries(event.toInstant(), event.zone)!!
        assertEquals(0, next.alertIndex)
        assertEquals(times.first() + 7 * 86400000L, next.nextAlertAt)
        assertEquals(times, (rules + AlertRule(1380)).deadlines(event))
    }

    @Test fun dictatedListsKeepTheEventTime() {
        for (suffix in listOf("накануне в 21 час", "с вечера в 21", "за день в 21:00", "накануне в девять вечера")) {
            val d = RussianVoiceParser.parse("18 декабря в 20 часов встреча с клиентом. Предупредить за полтора часа и $suffix", event.minusDays(2), null)
            assertEquals(suffix, rules, d.alerts)
            assertEquals(event.toLocalTime(), d.time)
            assertEquals("встреча с клиентом", d.title)
        }
        val en = EnglishVoiceParser.parse("Meeting tomorrow at 8 PM, remind me an hour and a half before and the day before at 9 PM", event.minusDays(1), null)
        assertEquals(rules, en.alerts)
        assertEquals(event.toLocalTime(), en.time)
        val d = RussianVoiceParser.parse("завтра в 20 встреча, напомни за неделю, за день и за час", event.minusDays(1), null)
        assertEquals(listOf(10080L, 1440L, 60L), d.alerts.map { it.minutes })
    }
}
