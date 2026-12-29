package io.github.bazzz01010101.unforget

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class VoiceParserTest {
    @Test fun punctuationAndRecognitionVariantsRemainBounded() {
        assertEquals(75, RussianVoiceParser.timerMinutes("Поставь таймер на час, 15 минут."))
        assertEquals(7, RussianVoiceParser.timerMinutes("Засейки, пожалуйста, семь минут."))
        assertNull(RussianVoiceParser.timerMinutes("Засейки, пожалуйста, семь минут до поезда"))
        fun parse(text: String) = RussianVoiceParser.parse(text, noon, null)
        val alerts = parse("Завтра в час ночи закончить работу, предупредить за 1,5 часа и за 15 минут.")
        assertEquals(listOf(90L, 15L), alerts.alerts.map { it.minutes })
        assertEquals("закончить работу", alerts.title)
        assertEquals(parse("В субботу в полдень шахматы"), parse("Субботу, в полдень шахматы."))
        assertEquals(parse("послезавтра в полдень обед"), parse("после завтра в полдень обед"))
        assertEquals("перенести на субботу", parse("перенести на субботу завтра в семь").title)
        assertEquals(LocalTime.of(0, 27), parse("Выйти завтра в 0,27.").time)
        assertEquals(LocalTime.of(0, 5), parse("Выйти послезавтра в 005").time)
        assertEquals("Купить сок в 0,25 литра", parse("Купить сок в 0,25 литра завтра в полдень").title)
    }

    @Test fun spokenClockFormsAndDurations() {
        for ((words, expected) in listOf(
            "в час ночи" to "01:00", "в час дня" to "13:00",
            "в час двадцать дня" to "13:20", "в час сорок пять ночи" to "01:45",
            "в 14 часов пять минут" to "14:05", "в двадцать один ноль семь" to "21:07",
            "в четверть третьего дня" to "14:15", "в полвосьмого вечера" to "19:30",
            "в десять минут первого дня" to "12:10", "в девять тридцать" to "09:30"
        )) {
            val draft = RussianVoiceParser.parse("завтра $words встреча", noon, null)
            assertEquals(words, LocalTime.parse(expected), draft.time)
            assertEquals(words, "встреча", draft.title)
        }
        assertEquals(15, RussianVoiceParser.timerMinutes("Засеки, пожалуйста, четверть часа."))
        assertEquals(150, RussianVoiceParser.timerMinutes("Обратный отчет на два с половиной часа"))
        assertNull(RussianVoiceParser.timerMinutes("Засеки 2:50"))
        val task = RussianVoiceParser.parse("через час, половиной напомнить врачу про рецепт", noon, null)
        assertEquals("напомнить врачу про рецепт", task.title)
        assertEquals(LocalTime.of(13, 30), task.time)
    }

    @Test fun spokenAlertsAndStartDate() {
        val draft = RussianVoiceParser.parse(
            "каждые три дня, начиная с завтрашнего дня, в 18 осмотр, предупредит меня за четверть часа", noon, null)
        assertEquals(noon.toLocalDate().plusDays(1), draft.date)
        assertEquals(15L, draft.advanceMinutes)
        assertEquals("осмотр", draft.title)
        assertEquals(150L, RussianVoiceParser.parse("завтра в 15 рейс напомни, за два с половиной часа", noon, null).advanceMinutes)
        val task = RussianVoiceParser.parse("в 17 узнать кто предупредит за час", noon, null)
        assertEquals("узнать кто предупредит за час", task.title)
        assertEquals(0L, task.advanceMinutes)
    }

    @Test fun explicitWindowsAreIndependentOfSliderOrigin() {
        for ((words, expected) in listOf(
            "с 9 до 00:00" to DayWindow(540, 1440),
            "с 00:00 до 06:00" to DayWindow(0, 360),
            "с 23 до 5 утра" to DayWindow(1380, 1740),
            "с 9 до 6" to DayWindow(540, 1080)
        )) {
            val r = RussianVoiceParser.parse("каждый час $words проверить", noon, null).recurrence
            assertEquals(words, expected, DayWindow.of(r.from, r.until))
        }
    }

    @Test fun invalidMonthlyOrdinalsAreLeftForReview() {
        for (freq in listOf("каждый месяц", "каждые 2 месяца")) {
            for (day in listOf("0-го", "32-го", "99го")) {
                val draft = RussianVoiceParser.parse("$freq $day в 10 позвонить", noon, null)
                assertTrue(draft.recurrence.once)
                assertTrue(draft.title.contains(day))
            }
        }
    }

    private val noon = ZonedDateTime.parse("2026-12-09T12:00+01:00[Europe/Madrid]")

    @Test fun nestedRepeatCuesPreserveTheTask() {
        for (text in listOf("пить воду с 9 каждый час до 18", "с 9 каждый час до 18 пить воду")) {
            assertEquals(RussianVoiceParser.parse("каждый час с 9 до 18 пить воду", noon, null),
                RussianVoiceParser.parse(text, noon, null))
        }
    }

    @Test fun omittedDayUsesNextMatchingTime() {
        assertEquals(LocalTime.of(10, 0), RussianVoiceParser.parse("в десять позвонить", noon.withHour(9), null).time)
        assertEquals(LocalTime.of(22, 0), RussianVoiceParser.parse("в десять позвонить", noon, null).time)
        val draft = RussianVoiceParser.parse("в десять позвонить", noon.withHour(23), null)
        assertEquals(LocalDate.of(2026, 12, 10), draft.date)
        assertEquals(LocalTime.of(10, 0), draft.time)
        assertEquals("позвонить", draft.title)
    }

    @Test fun recognizedMinutesDoNotMakeAnUnqualifiedHourUnambiguous() {
        val evening = noon.withHour(21).withMinute(52)
        val today = evening.toLocalDate()
        assertEquals(Draft("посмотреть фильм", today, LocalTime.of(22, 0)),
            RussianVoiceParser.parse("посмотреть фильм в 10", evening, null))
        assertEquals(Draft("посмотреть фильм", today, LocalTime.of(22, 5)),
            RussianVoiceParser.parse("посмотреть фильм в 10:05", evening, null))
        assertEquals(Draft("посмотреть фильм", today, LocalTime.of(22, 0)),
            RussianVoiceParser.parse("сегодня в 10:00 посмотреть фильм", evening, null))
        assertEquals(Draft("посмотреть фильм", today.plusDays(1), LocalTime.of(10, 5)),
            RussianVoiceParser.parse("завтра в 10:05 посмотреть фильм", evening, null))
        assertEquals(Draft("посмотреть фильм", today.plusDays(1), LocalTime.of(10, 5)),
            RussianVoiceParser.parse("в 10:05 утра посмотреть фильм", evening, null))
        assertEquals(Draft("посмотреть фильм", today.plusDays(1), LocalTime.of(10, 5)),
            RussianVoiceParser.parse("в 10:05 посмотреть фильм", evening.withHour(23), null))
    }

    @Test fun explicitDayUsesTheSpokenHourWithoutEveningGuess() {
        val draft = RussianVoiceParser.parse("завтра в шесть зайти домой", noon, null)
        assertEquals(Draft("зайти домой", noon.toLocalDate().plusDays(1), LocalTime.of(6, 0), checkMorning = true), draft)
        assertEquals(LocalTime.of(21, 0), RussianVoiceParser.parse("Позвонить в 9 вечера", noon, null).time)
        assertEquals(LocalDate.of(2026, 12, 10), RussianVoiceParser.parse("В четверг в 13 часов встреча", noon, null).date)
    }

    @Test fun preservesEventAndAdvanceSeparately() {
        val draft = RussianVoiceParser.parse("21 января 2028 года в 13:15 встреча, предупреди за один день", noon, null)
        assertEquals(Draft("встреча", LocalDate.of(2028, 1, 21), LocalTime.of(13, 15), 1440), draft)
        assertEquals(LocalDate.of(2027, 3, 5), RussianVoiceParser.parse("пятого марта в 9 утра позвонить", noon, null).date)
        assertEquals(60L, RussianVoiceParser.parse("в 13 встреча, напомни за час", noon, null).advanceMinutes)
        assertEquals(LocalTime.of(12, 15), RussianVoiceParser.parse("через 15 минут позвонить", noon, null).time)
    }

    @Test fun onlyUsesDefaultTimeWhenADayIsRecognized() {
        val default = LocalTime.NOON
        assertEquals(Draft("позвонить"), RussianVoiceParser.parse("позвонить", noon, default))
        assertEquals(default, RussianVoiceParser.parse("завтра позвонить", noon, default).time)
        assertNull(RussianVoiceParser.parse("завтра позвонить", noon, null).time)
        assertNull(RussianVoiceParser.parse("31 февраля 2027 в 10 позвонить", noon, default).date)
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
                RussianVoiceParser.parse("через $words продлить полис", noon, LocalTime.of(9, 0)))
        }
    }

    @Test fun calendarOffsetsHandleMonthEndsLeapDaysAndClockChanges() {
        val jan31 = ZonedDateTime.parse("2028-01-31T14:35+01:00[Europe/Madrid]")
        val feb29 = jan31.plusMonths(1)
        assertEquals(Draft("оплатить", feb29.toLocalDate(), LocalTime.of(9, 15)),
            RussianVoiceParser.parse("оплатить через месяц в 9:15", jan31, null))
        assertEquals(LocalDate.of(2029, 2, 28), RussianVoiceParser.parse("через год оплатить", feb29, null).date)
        val march = ZonedDateTime.parse("2026-03-26T14:35+01:00[Europe/Madrid]")
        assertEquals(Draft("встреча", march.toLocalDate().plusWeeks(1), LocalTime.of(14, 35), 7 * 1440L - 60),
            RussianVoiceParser.parse("через неделю встреча, напомни за неделю", march, null))
    }

    @Test fun earlyVoiceTimeNeedsReviewOnlyWhenItsPeriodWasImplicit() {
        for (clock in listOf("0:01", "семь", "08:00")) {
            assertTrue(clock, RussianVoiceParser.parse("завтра в $clock позвонить", noon, null).checkMorning)
        }
        for (phrase in listOf("завтра в 0:00", "завтра в 8:01", "завтра в 7 вечера",
            "завтра в семь утра", "завтра в семь часов утра", "завтра в два ночи",
            "завтра утром в семь", "утром в семь", "завтра 07:10 утра", "завтра в 7 утром")) {
            val parsed = RussianVoiceParser.parse("$phrase позвонить", noon, null)
            assertFalse(phrase, parsed.checkMorning)
            assertEquals(phrase, "позвонить", parsed.title)
        }
        for (phrase in listOf("утром позвонить в семь", "позвонить в семь утром", "позвонить завтра в семь утром")) {
            val parsed = RussianVoiceParser.parse(phrase, noon, null)
            assertFalse(phrase, parsed.checkMorning)
            assertEquals(phrase, LocalTime.of(7, 0), parsed.time)
            assertEquals(phrase, "позвонить", parsed.title)
        }
        assertTrue(RussianVoiceParser.parse("завтра в 7 приготовить завтрак на утро", noon, null).checkMorning)
        assertTrue(RussianVoiceParser.parse("через 15 минут позвонить", noon.withHour(6), null).checkMorning)
        assertTrue(RussianVoiceParser.parse("завтра позвонить", noon, LocalTime.of(7, 30)).checkMorning)
        assertFalse(RussianVoiceParser.parse("завтра утром позвонить", noon, LocalTime.of(7, 30)).checkMorning)
    }

    /** Wednesday 16 December 2026, 15:00:37. */
    private val wednesday = ZonedDateTime.parse("2026-12-16T15:00:37+01:00[Europe/Madrid]")

    private fun check(phrase: String, title: String, date: String?, time: LocalTime?, now: ZonedDateTime = wednesday,
                      advance: Long = 0, repeat: Recurrence = Recurrence.ONCE) {
        val draft = RussianVoiceParser.parse(phrase, now, LocalTime.of(9, 0))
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

    @Test fun repeatsOnChosenDays() {
        val monFri = Recurrence(Frequency.WEEKS, 1, setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY))
        check("по понедельникам и пятницам в 9:00 спорт", "спорт", "2026-12-18", LocalTime.of(9, 0), repeat = monFri)
        check("спорт в 9:00 по понедельникам и пятницам", "спорт", "2026-12-18", LocalTime.of(9, 0), repeat = monFri)
        check("в 9:00 спорт каждый понедельник и пятницу", "спорт", "2026-12-18", LocalTime.of(9, 0), repeat = monFri)
        check("спорт в 9:00 по понедельникам, средам и пятницам", "спорт", "2026-12-18", LocalTime.of(9, 0),
            repeat = Recurrence(Frequency.WEEKS, 1, setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)))
        check("каждый вторник и четверг в 19:00 английский", "английский", "2026-12-17", LocalTime.of(19, 0),
            repeat = Recurrence(Frequency.WEEKS, 1, setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY)))
        check("по выходным в 10:00 рынок", "рынок", "2026-12-19", LocalTime.of(10, 0),
            repeat = Recurrence(Frequency.WEEKS, weekdays = Recurrence.WEEKEND))
        check("рынок каждые выходные в 10:00", "рынок", "2026-12-19", LocalTime.of(10, 0),
            repeat = Recurrence(Frequency.WEEKS, weekdays = Recurrence.WEEKEND))
        check("каждые 2 недели в субботу в 10:00 уборка", "уборка", "2026-12-19", LocalTime.of(10, 0),
            repeat = Recurrence(Frequency.WEEKS, 2, setOf(DayOfWeek.SATURDAY)))
        check("бассейн раз в две недели по средам в 18:00", "бассейн", "2026-12-16", LocalTime.of(18, 0),
            repeat = Recurrence(Frequency.WEEKS, 2, setOf(DayOfWeek.WEDNESDAY)))
        check("каждые 3 дня полить цветы", "полить цветы", "2026-12-19", LocalTime.of(9, 0),
            repeat = Recurrence(Frequency.DAYS, 3))
        // A weekday or weekend without a repeat cue selects one day.
        check("в выходные съездить на дачу", "в выходные съездить на дачу", null, null)
    }

    @Test fun repeatsOnDaysOfTheMonth() {
        val firstMonday = Recurrence(Frequency.MONTHS, 1, setOf(DayOfWeek.MONDAY), MonthRule.WEEKDAY, 1)
        check("в первый понедельник месяца в 10:00 планёрка", "планёрка", "2027-01-04", LocalTime.of(10, 0), repeat = firstMonday)
        check("планёрка каждый месяц в первый понедельник в 10:00", "планёрка", "2027-01-04", LocalTime.of(10, 0), repeat = firstMonday)
        check("в 1-й понедельник месяца в 10:00 планёрка", "планёрка", "2027-01-04", LocalTime.of(10, 0), repeat = firstMonday)
        check("в последнюю пятницу каждого месяца в 17:00 отчёт", "отчёт", "2026-12-25", LocalTime.of(17, 0),
            repeat = Recurrence(Frequency.MONTHS, 1, setOf(DayOfWeek.FRIDAY), MonthRule.WEEKDAY, -1))
        for (phrase in listOf("каждое 15 число в 10:00 оплатить интернет", "оплатить интернет каждого 15 числа в 10:00",
            "в 10:00 оплатить интернет 15 числа каждого месяца", "каждый месяц 15-го в 10:00 оплатить интернет",
            "ежемесячно 15 числа в 10:00 оплатить интернет")) {
            check(phrase, "оплатить интернет", "2027-01-15", LocalTime.of(10, 0), repeat = Recurrence.MONTHLY)
        }
        check("оплатить интернет 20 числа каждого месяца", "оплатить интернет", "2026-12-20", LocalTime.of(9, 0),
            repeat = Recurrence.MONTHLY)
        check("каждые 3 месяца 20 числа поверить счётчик", "поверить счётчик", "2026-12-20", LocalTime.of(9, 0),
            repeat = Recurrence(Frequency.MONTHS, 3))
        // A day of the month without a repeat word is the next such day.
        check("15 числа позвонить", "позвонить", "2027-01-15", LocalTime.of(9, 0))
        check("20 числа в 10:00 позвонить", "позвонить", "2026-12-20", LocalTime.of(10, 0))
        check("16 числа в 10:00 позвонить", "позвонить", "2027-01-16", LocalTime.of(10, 0))
    }

    @Test fun repeatsWithinADay() {
        fun hourly(phrase: String, title: String, time: LocalTime, rule: Recurrence, advance: Long = 0) {
            val draft = RussianVoiceParser.parse(phrase, wednesday, LocalTime.of(9, 0))
            assertEquals(phrase, Draft(title, wednesday.toLocalDate(), time, advance, false, rule, wednesday.toLocalDate()), draft)
        }
        val nine = LocalTime.of(9, 0)
        val six = LocalTime.of(18, 0)
        hourly("каждый час с 9 до 18 сделать перерыв", "сделать перерыв", LocalTime.of(16, 0),
            Recurrence(Frequency.HOURS, from = nine, until = six))
        hourly("сделать перерыв с 9:00 до 18:00, повторять каждый час", "сделать перерыв", LocalTime.of(16, 0),
            Recurrence(Frequency.HOURS, from = nine, until = six))
        hourly("сделать перерыв каждый час с 9 утра до 6 вечера", "сделать перерыв", LocalTime.of(16, 0),
            Recurrence(Frequency.HOURS, from = nine, until = six))
        // Without named hours the waking hours apply, and the times count from their start.
        val ten = LocalTime.of(22, 0)
        hourly("сделать перерыв, повторять каждый час", "сделать перерыв", LocalTime.of(16, 0),
            Recurrence(Frequency.HOURS, from = nine, until = ten))
        hourly("по будням с 9 до 18 каждые 2 часа размяться", "размяться", LocalTime.of(17, 0),
            Recurrence(Frequency.HOURS, 2, Recurrence.WORKWEEK, from = nine, until = six))
        hourly("принять таблетки в 13:00, повторять каждые 4 часа, предупреди за 10 минут", "принять таблетки",
            LocalTime.of(17, 0), Recurrence(Frequency.HOURS, 4, from = nine, until = ten), advance = 10)
        hourly("каждые полчаса пить воду", "пить воду", LocalTime.of(15, 30),
            Recurrence(Frequency.MINUTES, 30, from = nine, until = ten))
        hourly("пить воду каждые 2 часа до 20:00", "пить воду", LocalTime.of(17, 0),
            Recurrence(Frequency.HOURS, 2, from = nine, until = LocalTime.of(20, 0)))
        hourly("каждый час пить воду до конца дня", "пить воду", LocalTime.of(16, 0),
            Recurrence(Frequency.HOURS, from = nine))
        hourly("каждый час с 23 смотреть на звёзды", "смотреть на звёзды", LocalTime.of(23, 0),
            Recurrence(Frequency.HOURS, from = LocalTime.of(23, 0)))
        // A named hour is one of the times: every 3 hours from 13:00 is 10, 13, 16, 19 and 22.
        hourly("в 13:00 каждые 3 часа выпить воды", "выпить воды", LocalTime.of(16, 0),
            Recurrence(Frequency.HOURS, 3, from = nine, until = ten))
        // An hour before the waking hours stretches them.
        hourly("в 7:00 каждые 2 часа таблетки", "таблетки", LocalTime.of(17, 0),
            Recurrence(Frequency.HOURS, 2, from = LocalTime.of(7, 0), until = ten))
        hourly("каждые 15 минут с 15:00 до 16:00 проверить духовку", "проверить духовку", LocalTime.of(15, 15),
            Recurrence(Frequency.MINUTES, 15, from = LocalTime.of(15, 0), until = LocalTime.of(16, 0)))
        // Explicit night and midnight cues extend the window past midnight.
        val one = LocalTime.of(1, 0)
        hourly("каждый час до часу ночи читать", "читать", LocalTime.of(16, 0),
            Recurrence(Frequency.HOURS, from = nine, until = one))
        hourly("каждые 2 часа с 8 вечера до 2 ночи дежурство", "дежурство", LocalTime.of(20, 0),
            Recurrence(Frequency.HOURS, 2, from = LocalTime.of(20, 0), until = LocalTime.of(2, 0)))
        hourly("каждый час с 22 до 2 проверить сервер", "проверить сервер", LocalTime.of(22, 0),
            Recurrence(Frequency.HOURS, from = ten, until = LocalTime.of(2, 0)))
        hourly("каждый час до полуночи пить воду", "пить воду", LocalTime.of(16, 0),
            Recurrence(Frequency.HOURS, from = nine))
        hourly("каждый час с полудня до 11 ночи пить воду", "пить воду", LocalTime.of(16, 0),
            Recurrence(Frequency.HOURS, from = LocalTime.NOON, until = LocalTime.of(23, 0)))
        // A named hour after midnight stretches the waking hours into the night.
        hourly("в 0:30 каждый час проверить тесто", "проверить тесто", LocalTime.of(15, 30),
            Recurrence(Frequency.HOURS, from = nine, until = LocalTime.of(0, 30)))
        // A window that has closed for today starts tomorrow.
        val late = RussianVoiceParser.parse("каждый час с 9 до 12 сделать перерыв", wednesday, null)
        assertEquals(LocalDate.of(2026, 12, 17), late.date)
        assertEquals(nine, late.time)
        // The waking hours come from the settings.
        val own = RussianVoiceParser.parse("каждые 2 часа пить воду", wednesday, null, DayWindow(8 * 60, 20 * 60))
        assertEquals(Recurrence(Frequency.HOURS, 2, from = LocalTime.of(8, 0), until = LocalTime.of(20, 0)), own.recurrence)
        assertEquals(LocalTime.of(16, 0), own.time)
        val owl = RussianVoiceParser.parse("каждый час пить воду", wednesday, null, DayWindow(10 * 60, 26 * 60))
        assertEquals(Recurrence(Frequency.HOURS, from = LocalTime.of(10, 0), until = LocalTime.of(2, 0)), owl.recurrence)
    }
}
