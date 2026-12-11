package io.github.bazzz01010101.unforget

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class RecurrenceTest {
    private val zone = ZoneId.of("Europe/Madrid")
    private val now = ZonedDateTime.parse("2026-04-30T12:00+02:00[Europe/Madrid]")

    @Test fun spokenRulesChooseTheFirstCalendarOccurrenceAndStripTheCommand() {
        for ((words, expected, date) in listOf(
            Triple("в последний день месяца", Recurrence.LAST, "2026-05-31"),
            Triple("в предпоследний день месяца", Recurrence.PENULTIMATE, "2026-05-30"),
            Triple("последний рабочий день каждого месяца", Recurrence.LAST_WORKDAY, "2026-05-29"),
            Triple("каждый предпоследний рабочий день месяца", Recurrence.PENULTIMATE_WORKDAY, "2026-05-28"),
            Triple("каждый месяц в последний рабочий день", Recurrence.LAST_WORKDAY, "2026-05-29"),
            Triple("пятнадцатого числа каждого месяца", Recurrence.MONTHLY, "2026-05-15"),
            Triple("по будням", Recurrence.WEEKDAYS, "2026-05-01"),
            Triple("по понедельникам", Recurrence.WEEKLY, "2026-05-04"),
            Triple("каждую пятницу", Recurrence.WEEKLY, "2026-05-01"),
            Triple("каждый месяц 15 числа", Recurrence.MONTHLY, "2026-05-15"),
            Triple("31 числа каждого месяца", Recurrence.MONTHLY, "2026-05-31"),
            Triple("каждый год 5 марта", Recurrence.YEARLY, "2027-03-05"),
            Triple("ежедневно", Recurrence.DAILY, "2026-05-01")
        )) {
            val result = VoiceParser.parse("$words в 9 оплатить", now, null)
            assertEquals(words, expected, result.recurrence)
            assertEquals(words, LocalDate.parse(date), result.date)
            assertEquals(words, LocalTime.of(9, 0), result.time)
            assertEquals(words, "оплатить", result.title)
        }
    }

    @Test fun monthEndAndLeapDayDoNotDriftAfterShorterMonths() {
        val jan = LocalDate.parse("2028-01-31")
        val feb = Recurrence.MONTHLY.onOrAfter(jan.plusDays(1), jan)
        assertEquals(LocalDate.parse("2028-02-29"), feb)
        assertEquals(LocalDate.parse("2028-03-31"), Recurrence.MONTHLY.onOrAfter(feb.plusDays(1), jan))
        assertEquals(LocalDate.parse("2029-02-28"), Recurrence.YEARLY.onOrAfter(feb.plusDays(1), feb))
        assertEquals(LocalDate.parse("2032-02-29"), Recurrence.YEARLY.onOrAfter(LocalDate.parse("2032-01-01"), feb))
    }

    @Test fun postponingOneOccurrenceKeepsSeriesTimeAndAdvanceAcrossDst() {
        val first = ZonedDateTime.parse("2026-03-27T09:00+01:00[Europe/Madrid]")
        val ms = first.toInstant().toEpochMilli()
        val r = Reminder(1, "Отчёт", ms, ms - 3600000, 60, recurrence = Recurrence.WEEKLY,
            seriesAnchor = first.toLocalDateTime())
        val moved = r.movedBy(2 * 1440 + 180, zone)
        val delayed = moved.snooze(first.plusDays(3).toInstant(), 20)
        val next = delayed.nextInSeries(first.plusDays(3).toInstant(), zone)!!
        val expected = first.plusWeeks(1).toInstant().toEpochMilli()
        assertEquals(expected, next.eventAt)
        assertEquals(expected - 3600000, next.nextAlertAt)
        assertFalse(next.fired)
        assertEquals(delayed.revision + 1, next.revision)
        assertNull(r.copy(recurrence = Recurrence.ONCE).nextInSeries(first.toInstant(), zone))
        assertEquals(first.plusWeeks(9).toInstant().toEpochMilli(),
            r.nextInSeries(first.plusWeeks(8).toInstant(), zone)!!.eventAt)
    }

    @Test fun bothFinalDaysCanFormOneSeries() {
        val phrase = VoiceParser.parse("в последние два рабочих дня месяца в 16 отчёт", now, null)
        assertEquals(Recurrence.LAST_TWO_WORKDAYS, phrase.recurrence)
        assertEquals("отчёт", phrase.title)
        val start = LocalDate.parse("2026-05-01")
        val first = phrase.recurrence.onOrAfter(start, start)
        val second = phrase.recurrence.onOrAfter(first.plusDays(1), start)
        assertEquals(LocalDate.parse("2026-05-28"), first)
        assertEquals(LocalDate.parse("2026-05-29"), second)
        assertEquals(LocalDate.parse("2026-06-29"), phrase.recurrence.onOrAfter(second.plusDays(1), start))
    }

    @Test fun longLeadDoesNotSkipAnUpcomingOccurrence() {
        val anchor = now.toLocalDateTime()
        val ms = now.toInstant().toEpochMilli()
        val daily = Reminder(1, "Отчёт", ms, ms, 2880, recurrence = Recurrence.DAILY, seriesAnchor = anchor)
        val next = daily.nextInSeries(now.toInstant(), zone)!!
        assertEquals(now.plusDays(1).toInstant().toEpochMilli(), next.eventAt)
        assertEquals(ms, next.nextAlertAt)
        assertEquals(2880, next.advanceMinutes)
    }

    @Test fun durationLabelsKeepTheirAlignmentBoundary() {
        assertEquals("" to "9 мин", Formats.durationParts(9))
        assertEquals("1" to "0 мин", Formats.durationParts(10))
        assertEquals("1 ч " to "03 мин", Formats.durationParts(63))
        assertEquals("1 д " to "00 ч", Formats.durationParts(1440))
        assertEquals("7 д " to "02 ч", Formats.durationParts(7 * 1440 + 120))
    }
}
