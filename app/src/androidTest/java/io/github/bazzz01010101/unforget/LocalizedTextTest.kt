package io.github.bazzz01010101.unforget

import androidx.test.platform.app.InstrumentationRegistry
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class LocalizedTextTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val formats = ReminderText(app.forLocale(Locale.forLanguageTag("ru")), true)
    private val Recurrence.label get() = formats.recurrence(this)
    private fun at(minutes: Double) = formats.countdown((minutes * 60_000).toLong())

    @Test fun alertHeadingsUseTheEventAndNeverAnnounceRetries() {
        val midnight = LocalDate.now().plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val r = Reminder(1, "Call", midnight + 600000, midnight + 900000, fired = true)
        assertEquals("Через 20 мин", formats.alertHeading(r, midnight - 600000))
        assertEquals("Завтра", formats.alertHeading(r, midnight - 5 * 3600000))
        assertEquals("20 мин назад", formats.alertHeading(r, r.eventAt + 1200000))
        assertNull(formats.alertHeading(r, r.eventAt))
        assertNull(formats.nextPlanned(r))
    }

    @Test fun alertListUsesCalendarDatesAndKeepsOnlyPendingSignals() {
        val zone = java.time.ZoneId.systemDefault()
        val at = LocalDate.of(2028, 1, 1).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val rules = listOf(AlertRule(2880), AlertRule(1380), AlertRule(180), AlertRule(15), AlertRule())
        val r = Reminder(1, "Call", at, at - 2880 * 60000L, alerts = rules)
        val labels = formats.alertLabels(r).map { it.text }
        assertTrue(labels.first().contains("30") && labels.first().contains("20:00") && !labels.first().contains("2027"))
        assertEquals(listOf("Накануне в 21:00", "−3ч", "−15м", "20:00"), labels.drop(1))
        val next = r.acknowledge()!!
        assertEquals(labels.drop(1), formats.alertLabels(next).map { it.text })
        val moved = next.snoozeUntil(at - 180 * 60000L)
        assertEquals(labels.drop(2), formats.alertLabels(moved).map { it.text })
        assertTrue(formats.alertLabels(r.copy(alerts = emptyList(), nextAlertAt = at - 180 * 60000L - 1)).single().text.contains("16:59"))
    }

    @Test fun compactDatesKeepTheDayAndOmitRepeatedMonths() {
        val day = LocalDate.of(2026, 12, 23)
        val at = day.atTime(18, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val r = Reminder(1, "Call", at, at - 360 * 60000L, alerts = listOf(AlertRule(360), AlertRule(240), AlertRule()))
        val labels = formats.alertLabels(r)
        assertFalse(formats.heading(day).contains("дек."))
        assertFalse(labels.first().text.contains("дек."))
        assertEquals(listOf("14:00", "18:00"), labels.drop(1).map { it.text })
        assertEquals("В момент события", labels.last().spoken)
    }

    @Test fun listTimesUseEventUntilItStartsAndSignalForTimers() {
        assertNull(formats.alertOffset(0))
        assertEquals("−1ч\u00a030м", formats.alertOffset(-90 * 60_000L)?.first)
        assertEquals("+20м", formats.alertOffset(20 * 60_000L)?.first)
        assertEquals("−15с", formats.alertOffset(-15_000)?.first)
        assertEquals("Сигнал через 3 мин", formats.listCountdown(600_000, 180_000, true))
        assertEquals("Через 1 мин", formats.listCountdown(89_999, 30_000, false))
        assertEquals("Через 59 с", formats.listCountdown(59_999, 900_000, false))
        assertEquals("Сигнал через 3 мин", formats.listCountdown(0, 180_000, false))
        assertEquals("Сигнал через 59 с", formats.listCountdown(-1, 59_999, false))
        assertNull(formats.listCountdown(-1, 0, false))
        assertNull(formats.listCountdown(86_400_000, 60_000, false))
        assertEquals("Сигнал через 1 д", formats.listCountdown(-1, 86_400_000, true))
    }

    @Test fun unansweredAlertsAccumulateFromEventTime() {
        val event = Reminder(1, "Call", 0L, 0L)
        val first = event.fireIfDue(0, 5)!!
        val second = first.fireIfDue(300_000, 5)!!
        assertEquals("+5м", formats.alertOffset(first.nextAlertAt - first.eventAt)?.first)
        assertEquals("+10м", formats.alertOffset(second.nextAlertAt - second.eventAt)?.first)
    }

    @Test fun overnightLabels() {
        val lateNights = Recurrence(Frequency.HOURS, 1, Recurrence.WORKWEEK,
            from = LocalTime.of(21, 0), until = LocalTime.of(1, 0))
        assertEquals("Каждый час · 21:00–01:00 · по будням", lateNights.label)
    }

    @Test
    fun minutesRoundToTheNearestWholeMinute() {
        assertEquals("2 мин", at(1.6))
        assertEquals("1 мин", at(1.4))
        assertEquals("2 мин", at(1.5))
        assertEquals("5 мин", at(4.5))
        assertEquals("59 мин", at(59.4))
    }

    @Test
    fun countdownPassesThroughOneMinuteBeforeSeconds() {
        assertEquals("2 мин", formats.countdown(90_000))
        assertEquals("1 мин", formats.countdown(89_999))
        assertEquals("1 мин", formats.countdown(60_000))
        assertEquals("59 с", formats.countdown(59_999))
        assertEquals("1 с", formats.countdown(1))
    }

    @Test
    fun countdownStopsAtADayAndWhenTheSignalIsDue() {
        assertEquals("1 ч", at(59.5))
        assertEquals("1 ч 30 мин", at(90.0))
        assertEquals("2 ч 30 мин", at(150.0))
        assertEquals("24 ч", at(1439.9))
        assertNull(at(1440.0))
        assertNull(formats.countdown(0))
        assertNull(formats.countdown(-5_000))
    }
    @Test fun labelsNameTheRule() {
        assertEquals("По будням", Recurrence.WEEKDAYS.label)
        assertEquals("Каждую неделю", Recurrence.WEEKLY.label)
        assertEquals("Последний день месяца", Recurrence.LAST.label)
        assertEquals("По выходным", Recurrence(Frequency.WEEKS, weekdays = Recurrence.WEEKEND).label)
        assertEquals("Каждые 2 недели · пн, пт", Recurrence(Frequency.WEEKS, 2, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)).label)
        assertEquals("Каждые 3 дня", Recurrence(Frequency.DAYS, 3).label)
        assertEquals("Каждый час · 09:00–18:00 · по будням",
            Recurrence(Frequency.HOURS, 1, Recurrence.WORKWEEK, from = LocalTime.of(9, 0), until = LocalTime.of(18, 0)).label)
        assertEquals("Каждые 30 минут · 08:15–24:00", Recurrence(Frequency.MINUTES, 30, from = LocalTime.of(8, 15)).label)
        assertEquals("Каждый месяц · первый понедельник",
            Recurrence(Frequency.MONTHS, 1, setOf(DayOfWeek.MONDAY), MonthRule.WEEKDAY, 1).label)
        assertEquals("Каждые 2 месяца · последняя пятница",
            Recurrence(Frequency.MONTHS, 2, setOf(DayOfWeek.FRIDAY), MonthRule.WEEKDAY, -1).label)
        assertEquals("Каждый месяц · третье воскресенье",
            Recurrence(Frequency.MONTHS, 1, setOf(DayOfWeek.SUNDAY), MonthRule.WEEKDAY, 3).label)
    }

    @Test fun durationLabelsKeepTheirAlignmentBoundary() {
        assertEquals("" to "9 мин", formats.durationParts(9))
        assertEquals("1" to "0 мин", formats.durationParts(10))
        assertEquals("1 ч " to "03 мин", formats.durationParts(63))
        assertEquals("1 д " to "00 ч", formats.durationParts(1440))
        assertEquals("7 д " to "02 ч", formats.durationParts(7 * 1440 + 120))
    }

    @Test fun groupsFollowLocalCalendarBoundaries() {
        val monday = LocalDate.parse("2026-11-30")
        assertEquals("Сегодня", formats.section(monday, monday))
        assertEquals("Завтра", formats.section(monday.plusDays(1), monday))
        assertEquals("На этой неделе", formats.section(monday.plusDays(6), monday))
        assertEquals("2026", formats.section(monday.plusDays(7), monday))
        assertEquals("Декабрь", formats.section(monday.plusDays(14), monday.plusDays(1)))
        assertEquals("2027", formats.section(LocalDate.parse("2027-01-05"), monday))
    }
}
