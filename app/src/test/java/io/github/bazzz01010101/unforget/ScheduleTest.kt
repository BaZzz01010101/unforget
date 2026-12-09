package io.github.bazzz01010101.unforget

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class ScheduleTest {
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
        assertEquals(40, TimerScale.values.size)
        assertEquals(TimerScale.values.distinct().sorted(), TimerScale.values)
        assertEquals(1, TimerScale.values.first())
        assertEquals(720, TimerScale.values.last())
    }
}
