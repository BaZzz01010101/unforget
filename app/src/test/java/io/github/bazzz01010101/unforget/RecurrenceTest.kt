package io.github.bazzz01010101.unforget

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class RecurrenceTest {
    @Test fun firstTwoWeekdaysSkipWeekendsAndRespectTheMonthInterval() {
        val first = Recurrence.MONTHLY.copy(monthRule = MonthRule.FIRST_WEEKDAY)
        val second = first.copy(monthRule = MonthRule.SECOND_WEEKDAY)
        val friday = LocalDate.of(2027, 1, 1)
        val saturday = LocalDate.of(2027, 5, 1)
        assertEquals(friday, first.onOrAfter(friday, friday))
        assertEquals(friday.plusDays(3), second.onOrAfter(friday, friday))
        assertEquals(saturday.plusDays(2), first.onOrAfter(saturday, saturday))
        assertEquals(saturday.plusDays(3), second.onOrAfter(saturday, saturday))
        assertEquals(LocalDate.of(2027, 7, 2), second.copy(interval = 2).onOrAfter(saturday.plusDays(4), saturday))
        for (rule in listOf(first, second)) assertEquals(rule, Recurrence.parse(rule.encode()))
    }

    @Test fun dailySliderHasNoGapOverFiveDays() {
        val stops = Recurrence.intervalStops(Frequency.DAYS)
        assertEquals((1..30).toList(), stops.take(30))
        assertTrue(270 in stops)
        assertEquals(365, stops.last())
        assertTrue(stops.zipWithNext().all { (a, b) -> b - a in 1..5 })
    }

    @Test fun delaysPreserveDailyTimeEvenWithoutALegacyAnchor() {
        val ms = now.toInstant().toEpochMilli()
        val first = Reminder(1, "Call", ms, ms, recurrence = Recurrence.DAILY)
        val moved = first.movedBy(60, zone).movedBy(30, zone)
        assertEquals(ms + 90 * 60000L, moved.eventAt)
        assertNull(first.continuationAfterMove(moved, now.toInstant(), zone))
        val tomorrow = now.plusDays(1).toInstant().toEpochMilli()
        assertEquals(tomorrow, moved.nextInSeries(now.toInstant(), zone)!!.eventAt)
        for (later in listOf(first.movedBy(1500, zone), first.snooze(now.toInstant(), 1500))) {
            assertEquals(tomorrow, first.continuationAfterMove(later, now.toInstant(), zone)!!.eventAt)
        }
    }
    @Test fun overnightGridSurvivesSavingTheFirstSlotAfterMidnight() {
        val rule = Recurrence(Frequency.HOURS, 5, from = LocalTime.of(20, 0), until = LocalTime.of(2, 0))
        val evening = ZonedDateTime.parse("2026-12-16T22:00+01:00[Europe/Madrid]")
        val first = rule.firstAt(evening.withHour(20).toLocalDateTime(), evening)
        assertEquals(1, first.hour)
        assertEquals(first.withHour(20), rule.next(first, first.toLocalDateTime()))
    }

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
            val result = RussianVoiceParser.parse("$words в 9 оплатить", now, null)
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
        val phrase = RussianVoiceParser.parse("в последние два рабочих дня месяца в 16 отчёт", now, null)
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

    @Test fun everyFewDaysWeeksMonthsAndYearsCountFromTheAnchor() {
        val wednesday = LocalDate.parse("2026-12-16")
        assertEquals(LocalDate.parse("2026-12-19"), Recurrence(Frequency.DAYS, 3).onOrAfter(wednesday.plusDays(1), wednesday))
        val monFri = Recurrence(Frequency.WEEKS, 2, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))
        assertEquals(LocalDate.parse("2026-12-18"), monFri.onOrAfter(wednesday, wednesday))
        assertEquals(LocalDate.parse("2026-12-28"), monFri.onOrAfter(LocalDate.parse("2026-12-19"), wednesday))
        val everyOtherMonth = Recurrence(Frequency.MONTHS, 2)
        val jan = LocalDate.parse("2026-01-31")
        assertEquals(LocalDate.parse("2026-03-31"), everyOtherMonth.onOrAfter(jan.plusDays(1), jan))
        assertEquals(LocalDate.parse("2026-05-31"), everyOtherMonth.onOrAfter(LocalDate.parse("2026-04-01"), jan))
        val leap = LocalDate.parse("2024-02-29")
        assertEquals(LocalDate.parse("2026-02-28"), Recurrence(Frequency.YEARS, 2).onOrAfter(leap.plusDays(1), leap))
        val firstMonday = Recurrence(Frequency.MONTHS, 1, setOf(DayOfWeek.MONDAY), MonthRule.WEEKDAY, 1)
        assertEquals(LocalDate.parse("2027-01-04"), firstMonday.onOrAfter(wednesday, wednesday))
        val lastFriday = Recurrence(Frequency.MONTHS, 1, setOf(DayOfWeek.FRIDAY), MonthRule.WEEKDAY, -1)
        assertEquals(LocalDate.parse("2026-12-25"), lastFriday.onOrAfter(wednesday, wednesday))
        assertEquals(LocalDate.parse("2027-01-29"), lastFriday.onOrAfter(LocalDate.parse("2026-12-26"), wednesday))
    }

    @Test fun springGapDoesNotShiftIntradaySlotsPastTheNextValidTime() {
        val sunday = LocalDate.of(2026, 3, 29)
        val rule = Recurrence(Frequency.MINUTES, 45, from = LocalTime.of(1, 0), until = LocalTime.of(4, 0))
        val before = sunday.atTime(1, 45).atZone(zone)
        val next = sunday.atTime(3, 15).atZone(zone)
        assertEquals(next, rule.next(before, sunday.atTime(1, 0)))
        assertEquals(next, rule.firstAt(sunday.atTime(2, 30), before))
    }

    @Test fun springGapCanSkipAnEntireWeeklyWindow() {
        val previous = LocalDate.of(2026, 3, 22).atTime(2, 0).atZone(zone)
        val rule = Recurrence(Frequency.HOURS, 1, setOf(DayOfWeek.SUNDAY),
            from = LocalTime.of(2, 0), until = LocalTime.of(2, 15))
        assertEquals(previous.plusWeeks(2), rule.next(previous, previous.toLocalDateTime()))
    }

    @Test fun repeatsWithinADayStayInsideTheirWindowAndDays() {
        val nineToSix = Recurrence(Frequency.HOURS, 2, Recurrence.WORKWEEK, from = LocalTime.of(9, 0), until = LocalTime.of(18, 0))
        val anchor = LocalDate.parse("2026-12-16").atTime(9, 0)
        fun at(text: String) = ZonedDateTime.parse("${text}+01:00[Europe/Madrid]")
        assertEquals(at("2026-12-16T11:00"), nineToSix.next(at("2026-12-16T10:00"), anchor))
        assertEquals(at("2026-12-17T09:00"), nineToSix.next(at("2026-12-16T17:00"), anchor))
        assertEquals(at("2026-12-21T09:00"), nineToSix.next(at("2026-12-18T17:30"), anchor))
        val quarters = Recurrence(Frequency.MINUTES, 45, from = LocalTime.of(9, 0), until = LocalTime.of(10, 30))
        assertEquals(at("2026-12-16T10:30"), quarters.next(at("2026-12-16T09:45"), anchor))
        assertEquals(at("2026-12-17T09:00"), quarters.next(at("2026-12-16T10:30"), anchor))
        // Without an end the slots run to midnight and start again at the window's start.
        val evening = Recurrence(Frequency.HOURS, 5, from = LocalTime.of(9, 0))
        assertEquals(at("2026-12-17T09:00"), evening.next(at("2026-12-16T19:00"), anchor))

        // The times fall on a grid through the series' own time, inside the window.
        val everyThree = Recurrence(Frequency.HOURS, 3, from = LocalTime.of(9, 0), until = LocalTime.of(22, 0))
        val atOne = LocalDate.parse("2026-12-16").atTime(13, 0)
        assertEquals(at("2026-12-16T16:00"), everyThree.next(at("2026-12-16T13:00"), atOne))
        assertEquals(at("2026-12-16T22:00"), everyThree.next(at("2026-12-16T19:00"), atOne))
        assertEquals(at("2026-12-17T10:00"), everyThree.next(at("2026-12-16T22:00"), atOne))
        assertEquals(at("2026-12-17T13:00"), everyThree.firstAt(LocalDate.parse("2026-12-17").atTime(13, 0), at("2026-12-16T15:00")))
        // A window narrower than a step keeps its opening time.
        val narrow = Recurrence(Frequency.HOURS, 2, from = LocalTime.of(9, 0), until = LocalTime.of(9, 30))
        assertEquals(at("2026-12-17T09:00"), narrow.next(at("2026-12-16T15:00"), atOne))
        assertEquals("09:00–22:00", DayWindow.WAKING.label)
        assertEquals(DayWindow(0, Recurrence.DAY_MINUTES), DayWindow.of(null, null))
        assertNull(DayWindow(9 * 60, Recurrence.DAY_MINUTES).until)

        // A window past midnight: its night times belong to the day it opened.
        val lateNights = Recurrence(Frequency.HOURS, 1, Recurrence.WORKWEEK, from = LocalTime.of(21, 0), until = LocalTime.of(1, 0))
        assertEquals(at("2026-12-17T00:00"), lateNights.next(at("2026-12-16T23:30"), anchor))
        assertEquals(at("2026-12-19T00:00"), lateNights.next(at("2026-12-18T23:00"), anchor))
        assertEquals(at("2026-12-19T01:00"), lateNights.next(at("2026-12-19T00:00"), anchor))
        assertEquals(at("2026-12-21T21:00"), lateNights.next(at("2026-12-19T01:00"), anchor))
        // Sunday's night is not a weekday's: Monday's times start in the evening.
        assertEquals(at("2026-12-21T21:00"), lateNights.next(at("2026-12-20T23:30"), anchor))
        assertEquals(DayWindow(21 * 60, 25 * 60), DayWindow.of(LocalTime.of(21, 0), LocalTime.of(1, 0)))
        assertEquals(LocalTime.of(1, 0), DayWindow(21 * 60, 25 * 60).until)
        assertEquals("21:00–01:00", DayWindow(21 * 60, 25 * 60).label)

        // The scale runs from 04:00 to 04:00: a window after midnight sits in the night, one that does not fit is cut.
        assertEquals(540..1320, DayWindow.WAKING.onScale)
        assertEquals(1500..1620, DayWindow(60, 180).onScale)
        assertEquals(DayWindow(60, 180), DayWindow.fromScale(1500, 1620))
        assertEquals(DayWindow(4 * 60, 28 * 60), DayWindow.of(null, null).fitted)
        assertEquals(DayWindow(4 * 60, 10 * 60), DayWindow(2 * 60, 10 * 60).fitted)
        assertEquals(DayWindow(9 * 60, 25 * 60), DayWindow.WAKING.including(LocalTime.of(1, 0)))
        assertEquals(DayWindow(7 * 60, 22 * 60), DayWindow.WAKING.including(LocalTime.of(7, 0)))
        assertEquals(DayWindow.WAKING, DayWindow.WAKING.including(LocalTime.of(13, 0)))

        val ms = at("2026-12-16T17:00").toInstant().toEpochMilli()
        val reminder = Reminder(1, "Размяться", ms, ms - 600000, 10, recurrence = nineToSix, seriesAnchor = anchor)
        val next = reminder.nextInSeries(at("2026-12-16T17:00").toInstant(), zone)!!
        assertEquals(at("2026-12-17T09:00").toInstant().toEpochMilli(), next.eventAt)
        assertEquals(next.eventAt - 600000, next.nextAlertAt)
    }

    @Test fun storedRulesKeepTheOldNamesAndReadBackTheNewOnes() {
        assertEquals("WEEKDAYS", Recurrence.WEEKDAYS.encode())
        assertEquals("LAST_TWO_WORKDAYS", Recurrence.LAST_TWO_WORKDAYS.encode())
        assertEquals("ONCE", Recurrence.ONCE.encode())
        for (rule in listOf(
            Recurrence(Frequency.WEEKS, 2, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)),
            Recurrence(Frequency.WEEKS, weekdays = Recurrence.WEEKEND),
            Recurrence(Frequency.DAYS, 3),
            Recurrence(Frequency.MONTHS, 3, monthRule = MonthRule.LAST_WORKDAY),
            Recurrence(Frequency.MONTHS, 1, setOf(DayOfWeek.FRIDAY), MonthRule.WEEKDAY, -1),
            Recurrence(Frequency.HOURS, 2, Recurrence.WORKWEEK, from = LocalTime.of(9, 0), until = LocalTime.of(18, 0)),
            Recurrence(Frequency.MINUTES, 30, from = LocalTime.of(8, 15)),
            Recurrence(Frequency.HOURS, 1, from = LocalTime.of(18, 0), until = LocalTime.of(2, 0))
        )) assertEquals(rule.encode(), rule, Recurrence.parse(rule.encode()))
        for (key in Recurrence.LEGACY_NAMES) assertEquals(key, key, Recurrence.parse(key)!!.encode())
        assertEquals(Recurrence(Frequency.WEEKS, 2, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)), Recurrence.parse("WEEKS:2;days=1,5"))
        for (bad in listOf("", "SOMETIMES", "DAYS:0", "HOURS:1;from=25:00", "WEEKS:1;days=9", "MONTHS:1;month=WEEKDAY"))
            assertNull(bad, Recurrence.parse(bad))
        assertEquals(Recurrence.ONCE, Recurrence.decode(null))
    }
}
