package io.github.bazzz01010101.unforget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleTest {
    @Test fun deliveryAndRecurrencePreserveManualEventHistory() {
        val event = Reminder(1, "Call", 60_000, 60_000, recurrence = Recurrence.DAILY,
            createdAt = 10_000, editedAt = 20_000)
        val fired = event.fireIfDue(event.eventAt, 5)!!
        val retried = fired.fireIfDue(fired.nextAlertAt, 5)!!
        val now = Instant.ofEpochMilli(retried.nextAlertAt)
        for (r in listOf(fired, retried, retried.snooze(now, 10), retried.nextInSeries(now, ZoneId.of("UTC"))!!,
            retried.archived(EventList.COMPLETED, now.toEpochMilli()))) {
            assertEquals(event.createdAt, r.createdAt)
            assertEquals(event.editedAt, r.editedAt)
        }
    }

    @Test fun futureMovesAreEditsButSnoozingUntilTomorrowIsNot() {
        val zone = ZoneId.of("UTC")
        val event = Reminder(1, "Call", 60_000, 60_000, createdAt = 10_000)
        val moved = event.movedBy(60, zone)
        assertEquals(event.createdAt, moved.createdAt)
        org.junit.Assert.assertTrue(moved.editedAt > event.createdAt)
        assertEquals(0L, event.moveToDay(LocalDate.of(2031, 3, 5), zone).editedAt)
    }

    @Test fun previewSkipsThisOccurrenceAndUsesTheMonthlyRule() {
        val zone = ZoneId.of("UTC")
        fun instant(date: String) = Instant.parse(date + "T18:00:00Z").toEpochMilli()
        val at = instant("2027-01-28")
        val event = Reminder(1, "Call", at, at)
        val rule = Recurrence(Frequency.MONTHS, 5, monthRule = MonthRule.PENULTIMATE_WORKDAY)
        val repeating = event.copy(recurrence = rule)
        val now = Instant.ofEpochMilli(at - 1000)
        assertEquals(emptyList<Long>(), event.upcomingEvents(now, zone))
        assertEquals(emptyList<Long>(), event.copy(timer = true).upcomingEvents(now, zone))
        assertEquals(listOf("2027-06-29", "2027-11-29", "2028-04-27").map(::instant),
            repeating.upcomingEvents(now, zone))
    }

    @Test fun sliderCanReopenWindowsThatCrossFourWithoutClippingThem() {
        for (start in 0 until 1440 step 5) for (width in listOf(1, 5, 360, 1439, 1440)) {
            val window = DayWindow(start, start + width)
            val origin = window.sliderOrigin
            val range = window.rangeOn(origin)
            assertEquals(true, range.first >= origin && range.last <= origin + 1440)
            assertEquals(window, DayWindow.fromScale(range.first, range.last))
        }
    }

    @Test fun changingClockShiftsOnlyPendingCountdownsAndKeepsNotificationActionsValid() {
        val event = Reminder(1, "Event", 4000000, 4000000)
        val timer = event.copy(timer = true)
        val shifted = timer.adjustTimer(-3600000)
        assertEquals(400000L, shifted.nextAlertAt)
        assertEquals(shifted.nextAlertAt, shifted.eventAt)
        assertEquals(null, timer.adjustTimer(3600000).fireIfDue(7400000, 5))
        assertEquals(event, event.adjustTimer(3600000))
        val fired = timer.fireIfDue(4000000, 5)!!
        assertEquals(fired.copy(nextAlertAt = 700000L), fired.adjustTimer(-3600000))
        val archived = timer.archived(EventList.TRASH, 1000)
        assertEquals(archived, archived.adjustTimer(3600000))
    }

    @Test fun oneWakeupIncludesAllDueActiveEventsAndIgnoresDuplicateDelivery() {
        val events = (1..501).map { Reminder(it, "Event", 10000, if (it <= 2) 10000 else 20000) }
        val due = (events + events.first().archived(EventList.TRASH, 9000)).mapNotNull { it.fireIfDue(10000, 5) }
        assertEquals(listOf(1, 2), due.map { it.id })
        assertEquals(emptyList<Reminder>(), due.mapNotNull { it.fireIfDue(10100, 5) })
        assertEquals(10000L, due.first().fireIfDue(310000, 5)!!.triggeredAt)
    }

    @Test fun travelUsesTheSameZonePolicyForPendingAndFollowingOccurrences() {
        val madrid = ZoneId.of("Europe/Madrid")
        val ny = ZoneId.of("America/New_York")
        val first = LocalDate.of(2026, 12, 16).atTime(16, 14)
        val ms = first.atZone(madrid).toInstant().toEpochMilli()
        val r = Reminder(1, "Daily", ms, ms - 3600000, 60, recurrence = Recurrence.DAILY,
            seriesAnchor = first, scheduledZone = madrid)
        for (local in listOf(true, false)) {
            val moved = r.copy(localTime = local).inZone(ny)
            val expected = first.atZone(if (local) ny else madrid).toInstant()
            assertEquals(expected.toEpochMilli(), moved.eventAt)
            assertEquals(moved.eventAt - 3600000, moved.nextAlertAt)
            assertEquals(expected.plusSeconds(86400).toEpochMilli(), moved.nextInSeries(expected, ny)!!.eventAt)
            assertEquals(moved, moved.inZone(ny))
        }
        val snoozed = r.snooze(Instant.ofEpochMilli(ms), 20)
        assertEquals(snoozed.nextAlertAt, snoozed.inZone(ny).nextAlertAt)
    }

    @Test fun archiveRequiresBothTimesInTheFutureForImmediateRestore() {
        val event = Reminder(1, "Встреча", 30_000, 20_000)
        for (list in listOf(EventList.COMPLETED, EventList.TRASH)) {
            val archived = event.archived(list, 10_000)
            assertEquals(true, archived.canReactivate(19_999))
            assertEquals(false, archived.canReactivate(20_000))
            assertEquals(false, archived.copy(eventAt = 19_000).canReactivate(19_000))
            assertEquals(10_000L + 7 * 86_400_000L, archived.expiresAt(7))
            assertEquals(null, archived.expiresAt(0))
            assertEquals(event.revision + 1, archived.revision)
        }
        assertEquals(null, event.expiresAt(7))
    }

    @Test fun unansweredRetryRestoresTheSignalThatActuallyFired() {
        val ringing = Reminder(1, "Встреча", 90_000, 60_000, fired = true, triggeredAt = 20_000)
        val archived = ringing.archived(EventList.TRASH, 40_000)
        assertEquals(20_000L, archived.nextAlertAt)
        assertEquals(false, archived.canReactivate(40_001))
    }

    @Test fun bareHourUsesAnEveningSlotThenNextMorning() {
        val noon = ZonedDateTime.parse("2026-12-09T12:00+01:00[Europe/Madrid]")
        assertEquals(22, nextTime(10, 0, false, noon).hour)
        assertEquals(10, nextTime(10, 0, false, noon.withHour(23)).hour)
        assertEquals(noon.toLocalDate().plusDays(1), nextTime(10, 0, false, noon.withHour(23)).toLocalDate())
        assertEquals(10, nextTime(10, 0, true, noon).hour)
    }

    @Test fun calendarMoveKeepsLocalEventTimeAndAdvanceAlertAcrossDst() {
        val zone = ZoneId.of("Europe/Madrid")
        val event = ZonedDateTime.parse("2026-03-28T09:00+01:00[Europe/Madrid]").toInstant()
        val reminder = Reminder(1, "Встреча", event.toEpochMilli(), event.minusSeconds(3600).toEpochMilli(), 60)
        val moved = reminder.snooze(event.minusSeconds(1800), 15).moveToDay(LocalDate.parse("2026-03-29"), zone)
        assertEquals(9, Instant.ofEpochMilli(moved.eventAt).atZone(zone).hour)
        assertEquals(8, Instant.ofEpochMilli(moved.nextAlertAt).atZone(zone).hour)
        assertEquals(23 * 3600000L, moved.eventAt - reminder.eventAt)
    }

    @Test fun quickTimerHasFortyDistinctMinuteValues() {
        val stops = TimerScale.stops(1..720, 40)
        assertEquals(40, stops.size)
        assertEquals(setOf(1, 5, 15, 30, 60), stops.zipWithNext { a, b -> b - a }.toSet())
        assertEquals(stops.distinct().sorted(), stops)
        assertEquals(1, stops.first())
        assertEquals(720, stops.last())
    }

    @Test fun durationPickerAdaptsToItsRangeAndPositionCount() {
        for ((range, count) in listOf(0..525600 to 80, 17..53 to 15, 3..4 to 40, 4..720 to 2)) {
            val stops = TimerScale.stops(range, count)
            assertEquals(minOf(count, range.count()), stops.size)
            assertEquals(stops.distinct().sorted(), stops)
            assertEquals(range.first, stops.first())
            assertEquals(range.last, stops.last())
        }
    }
}
