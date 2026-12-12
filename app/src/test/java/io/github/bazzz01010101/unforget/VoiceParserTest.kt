package io.github.bazzz01010101.unforget

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class VoiceParserTest {
    private val noon = ZonedDateTime.parse("2026-12-09T12:00+01:00[Europe/Madrid]")

    @Test fun omittedDayUsesNextMatchingTime() {
        assertEquals(LocalTime.of(10, 0), VoiceParser.parse("в десять позвонить", noon.withHour(9), null).time)
        assertEquals(LocalTime.of(22, 0), VoiceParser.parse("в десять позвонить", noon, null).time)
        val draft = VoiceParser.parse("в десять позвонить", noon.withHour(23), null)
        assertEquals(LocalDate.of(2026, 12, 10), draft.date)
        assertEquals(LocalTime.of(10, 0), draft.time)
        assertEquals("позвонить", draft.title)
    }

    @Test fun recognizedMinutesDoNotMakeAnUnqualifiedHourUnambiguous() {
        val evening = noon.withHour(21).withMinute(52)
        val today = evening.toLocalDate()
        assertEquals(Draft("посмотреть фильм", today, LocalTime.of(22, 0)),
            VoiceParser.parse("посмотреть фильм в 10", evening, null))
        assertEquals(Draft("посмотреть фильм", today, LocalTime.of(22, 5)),
            VoiceParser.parse("посмотреть фильм в 10:05", evening, null))
        assertEquals(Draft("посмотреть фильм", today, LocalTime.of(22, 0)),
            VoiceParser.parse("сегодня в 10:00 посмотреть фильм", evening, null))
        assertEquals(Draft("посмотреть фильм", today.plusDays(1), LocalTime.of(10, 5)),
            VoiceParser.parse("завтра в 10:05 посмотреть фильм", evening, null))
        assertEquals(Draft("посмотреть фильм", today.plusDays(1), LocalTime.of(10, 5)),
            VoiceParser.parse("в 10:05 утра посмотреть фильм", evening, null))
        assertEquals(Draft("посмотреть фильм", today.plusDays(1), LocalTime.of(10, 5)),
            VoiceParser.parse("в 10:05 посмотреть фильм", evening.withHour(23), null))
    }

    @Test fun explicitDayUsesTheSpokenHourWithoutEveningGuess() {
        val draft = VoiceParser.parse("завтра в шесть зайти домой", noon, null)
        assertEquals(Draft("зайти домой", noon.toLocalDate().plusDays(1), LocalTime.of(6, 0), checkMorning = true), draft)
        assertEquals(LocalTime.of(21, 0), VoiceParser.parse("Позвонить в 9 вечера", noon, null).time)
        assertEquals(LocalDate.of(2026, 12, 10), VoiceParser.parse("В четверг в 13 часов встреча", noon, null).date)
    }

    @Test fun preservesEventAndAdvanceSeparately() {
        val draft = VoiceParser.parse("21 января 2028 года в 13:15 встреча, предупреди за один день", noon, null)
        assertEquals(Draft("встреча", LocalDate.of(2028, 1, 21), LocalTime.of(13, 15), 1440), draft)
        assertEquals(LocalDate.of(2027, 3, 5), VoiceParser.parse("пятого марта в 9 утра позвонить", noon, null).date)
        assertEquals(60L, VoiceParser.parse("в 13 встреча, напомни за час", noon, null).advanceMinutes)
        assertEquals(LocalTime.of(12, 15), VoiceParser.parse("через 15 минут позвонить", noon, null).time)
    }

    @Test fun onlyUsesDefaultTimeWhenADayIsRecognized() {
        val default = LocalTime.NOON
        assertEquals(Draft("позвонить"), VoiceParser.parse("позвонить", noon, default))
        assertEquals(default, VoiceParser.parse("завтра позвонить", noon, default).time)
        assertNull(VoiceParser.parse("завтра позвонить", noon, null).time)
        assertNull(VoiceParser.parse("31 февраля 2027 в 10 позвонить", noon, default).date)
    }

    @Test fun calendarIntervalsSupportSpokenAndNumericCounts() {
        for ((words, date) in listOf(
            "неделю" to noon.plusWeeks(1), "две недели" to noon.plusWeeks(2),
            "5 недель" to noon.plusWeeks(5), "месяц" to noon.plusMonths(1),
            "два месяца" to noon.plusMonths(2), "11 месяцев" to noon.plusMonths(11),
            "год" to noon.plusYears(1), "три года" to noon.plusYears(3),
            "25 лет" to noon.plusYears(25), "двадцать один год" to noon.plusYears(21),
            "год и два месяца" to noon.plusMonths(14)
        )) {
            assertEquals(words, Draft("продлить полис", date.toLocalDate(), noon.toLocalTime()),
                VoiceParser.parse("через $words продлить полис", noon, LocalTime.of(9, 0)))
        }
    }

    @Test fun calendarOffsetsHandleMonthEndsLeapDaysAndClockChanges() {
        val jan31 = ZonedDateTime.parse("2028-01-31T14:35+01:00[Europe/Madrid]")
        val feb29 = jan31.plusMonths(1)
        assertEquals(Draft("оплатить", feb29.toLocalDate(), LocalTime.of(9, 15)),
            VoiceParser.parse("оплатить через месяц в 9:15", jan31, null))
        assertEquals(LocalDate.of(2029, 2, 28), VoiceParser.parse("через год оплатить", feb29, null).date)
        val march = ZonedDateTime.parse("2026-03-26T14:35+01:00[Europe/Madrid]")
        assertEquals(Draft("встреча", march.toLocalDate().plusWeeks(1), LocalTime.of(14, 35), 7 * 1440L - 60),
            VoiceParser.parse("через неделю встреча, напомни за неделю", march, null))
    }

    @Test fun earlyVoiceTimeNeedsReviewOnlyWhenItsPeriodWasImplicit() {
        for (clock in listOf("0:01", "семь", "08:00")) {
            assertTrue(clock, VoiceParser.parse("завтра в $clock позвонить", noon, null).checkMorning)
        }
        for (phrase in listOf("завтра в 0:00", "завтра в 8:01", "завтра в 7 вечера",
            "завтра в семь утра", "завтра в семь часов утра", "завтра в два ночи",
            "завтра утром в семь", "утром в семь", "завтра 07:10 утра", "завтра в 7 утром")) {
            val parsed = VoiceParser.parse("$phrase позвонить", noon, null)
            assertFalse(phrase, parsed.checkMorning)
            assertEquals(phrase, "позвонить", parsed.title)
        }
        for (phrase in listOf("утром позвонить в семь", "позвонить в семь утром", "позвонить завтра в семь утром")) {
            val parsed = VoiceParser.parse(phrase, noon, null)
            assertFalse(phrase, parsed.checkMorning)
            assertEquals(phrase, LocalTime.of(7, 0), parsed.time)
            assertEquals(phrase, "позвонить", parsed.title)
        }
        assertTrue(VoiceParser.parse("завтра в 7 приготовить завтрак на утро", noon, null).checkMorning)
        assertTrue(VoiceParser.parse("через 15 минут позвонить", noon.withHour(6), null).checkMorning)
        assertTrue(VoiceParser.parse("завтра позвонить", noon, LocalTime.of(7, 30)).checkMorning)
        assertFalse(VoiceParser.parse("завтра утром позвонить", noon, LocalTime.of(7, 30)).checkMorning)
    }

    /** Wednesday 16 December 2026, 15:00:37. */
    private val wednesday = ZonedDateTime.parse("2026-12-16T15:00:37+01:00[Europe/Madrid]")

    private fun check(phrase: String, title: String, date: String?, time: LocalTime?, now: ZonedDateTime = wednesday,
                      advance: Long = 0, repeat: Recurrence = Recurrence.ONCE) {
        val draft = VoiceParser.parse(phrase, now, LocalTime.of(9, 0))
        assertEquals(phrase, title, draft.title)
        assertEquals(phrase, date?.let(LocalDate::parse), draft.date)
        assertEquals(phrase, time, draft.time)
        assertEquals(phrase, advance, draft.advanceMinutes)
        assertEquals(phrase, repeat, draft.recurrence)
    }

    /** Phrases exactly as Google speech recognition wrote them down on a phone, December 2026. */
    @Test fun dictatedPhrases() {
        check("завтра вечером в 7:00 позвонить ", "позвонить", "2026-12-17", LocalTime.of(19, 0))
        check("во вторник в 10:00 совещание ", "совещание", "2026-12-22", LocalTime.of(10, 0))
        check("каждое утро в 8:00 зарядка ", "зарядка", "2026-12-17", LocalTime.of(8, 0), repeat = Recurrence.DAILY)
        check("через 3 дня в 10:00 позвонить ", "позвонить", "2026-12-19", LocalTime.of(10, 0))
        check("в 11:00 ночи выключить свет ", "выключить свет", "2026-12-16", LocalTime.of(23, 0))
        check("5 марта в 10:00 позвонить ", "позвонить", "2027-03-05", LocalTime.of(10, 0))
        check("в половине восьмого позвонить ", "позвонить", "2026-12-16", LocalTime.of(19, 30))
        check("забронировать столик на четыре человека ", "забронировать столик на четыре человека", null, null)
        check("в 1:00 дня обед ", "обед", "2026-12-17", LocalTime.of(13, 0))
        check("в 5:30 позвонить ", "позвонить", "2026-12-16", LocalTime.of(17, 30))
        check("встреча в 13:00 предупреди за полчаса ", "встреча", "2026-12-17", LocalTime.of(13, 0), advance = 30)
        check("через полгода заменить фильтр", "заменить фильтр", "2027-06-16", LocalTime.of(15, 0))
    }

    @Test fun partsOfTheDayWithoutAnHour() {
        check("сегодня вечером позвонить", "позвонить", "2026-12-16", LocalTime.of(19, 0))
        check("сегодня вечером позвонить", "позвонить", "2026-12-16", null, now = wednesday.withHour(21))
        check("сегодня позвонить", "позвонить", "2026-12-16", null)
        check("завтра днём позвонить", "позвонить", "2026-12-17", LocalTime.of(13, 0))
        check("через 2 дня утром позвонить", "позвонить", "2026-12-18", LocalTime.of(9, 0))
        check("каждый вечер таблетки", "таблетки", "2026-12-16", LocalTime.of(19, 0), repeat = Recurrence.DAILY)
        check("в полдень обед", "обед", "2026-12-17", LocalTime.NOON)
    }

    @Test fun todaysWeekdayThatHasPassedMeansNextWeek() {
        check("в среду в 10:00 совещание", "совещание", "2026-12-23", LocalTime.of(10, 0))
        check("в среду в 18:00 совещание", "совещание", "2026-12-16", LocalTime.of(18, 0))
        check("в среду совещание", "совещание", "2026-12-23", LocalTime.of(9, 0))
        check("в пятницу 18 декабря в 10:00 встреча", "встреча", "2026-12-18", LocalTime.of(10, 0))
    }

    @Test fun countsAreNotHours() {
        check("завтра переговорка на 2 часа", "переговорка на 2 часа", "2026-12-17", LocalTime.of(9, 0))
        check("пить в 2 раза больше воды", "пить в 2 раза больше воды", null, null)
        check("на 10:00 записаться к врачу", "записаться к врачу", "2026-12-16", LocalTime.of(22, 0))
    }

    @Test fun advanceWarningPhrasings() {
        check("встреча в 13:00, напомни мне за час", "встреча", "2026-12-17", LocalTime.of(13, 0), advance = 60)
        check("встреча в 13:00, предупреди за день заранее", "встреча", "2026-12-17", LocalTime.of(13, 0), advance = 1440)
        check("встреча в 13:00, за 15 минут до начала напомни", "встреча", "2026-12-17", LocalTime.of(13, 0), advance = 15)
        check("через пару часов позвонить", "позвонить", "2026-12-16", LocalTime.of(17, 0, 37))
    }

    @Test fun commandWordsAndRepeatsLeaveOnlyTheTask() {
        check("Напомни мне, пожалуйста, завтра в 10:00 позвонить", "позвонить", "2026-12-17", LocalTime.of(10, 0))
        check("поставь напоминание завтра в 10:00 позвонить", "позвонить", "2026-12-17", LocalTime.of(10, 0))
        check("напомни, что надо купить молоко", "надо купить молоко", null, null)
        check("каждый будний день в 9:00 стендап", "стендап", "2026-12-17", LocalTime.of(9, 0), repeat = Recurrence.WEEKDAYS)
        check("раз в неделю в 10:00 уборка", "уборка", "2026-12-23", LocalTime.of(10, 0), repeat = Recurrence.WEEKLY)
    }
}
