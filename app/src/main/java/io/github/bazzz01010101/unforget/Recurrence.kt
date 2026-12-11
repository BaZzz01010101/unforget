package io.github.bazzz01010101.unforget

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

internal enum class Recurrence(val label: String) {
    ONCE("Один раз"), DAILY("Каждый день"), WEEKDAYS("По будням"), WEEKLY("Каждую неделю"),
    MONTHLY("Каждый месяц"), YEARLY("Каждый год"), LAST("Последний день месяца"),
    PENULTIMATE("Предпоследний день месяца"), LAST_WORKDAY("Последний рабочий день месяца"),
    PENULTIMATE_WORKDAY("Предпоследний рабочий день месяца"),
    LAST_TWO("Последние два дня месяца"), LAST_TWO_WORKDAYS("Последние два рабочих дня месяца");

    fun onOrAfter(start: LocalDate, anchor: LocalDate): LocalDate {
        fun monthly(month: YearMonth): LocalDate {
            val end = month.atEndOfMonth()
            return when (this) {
                LAST -> end
                PENULTIMATE -> end.minusDays(1)
                LAST_WORKDAY -> end.previousWorkdayOrSame()
                PENULTIMATE_WORKDAY -> end.previousWorkdayOrSame().minusDays(1).previousWorkdayOrSame()
                LAST_TWO, LAST_TWO_WORKDAYS -> {
                    val last = if (this == LAST_TWO) end else end.previousWorkdayOrSame()
                    val prior = if (this == LAST_TWO) end.minusDays(1) else last.minusDays(1).previousWorkdayOrSame()
                    if (prior < start) last else prior
                }
                else -> month.atDay(minOf(anchor.dayOfMonth, month.lengthOfMonth()))
            }
        }
        return when (this) {
            ONCE, DAILY -> start
            WEEKDAYS -> when (start.dayOfWeek) {
                DayOfWeek.SATURDAY -> start.plusDays(2)
                DayOfWeek.SUNDAY -> start.plusDays(1)
                else -> start
            }
            WEEKLY -> start.with(TemporalAdjusters.nextOrSame(anchor.dayOfWeek))
            YEARLY -> anchor.withYear(start.year).takeUnless { it < start } ?: anchor.withYear(start.year + 1)
            else -> {
                val month = YearMonth.from(start)
                monthly(month).takeUnless { it < start } ?: monthly(month.plusMonths(1))
            }
        }
    }

    private fun LocalDate.previousWorkdayOrSame() = when (dayOfWeek) {
        DayOfWeek.SATURDAY -> minusDays(1)
        DayOfWeek.SUNDAY -> minusDays(2)
        else -> this
    }

    companion object {
        fun decode(key: String?) = entries.firstOrNull { it.name == key } ?: ONCE
    }
}

internal data class SpokenRepeat(val rule: Recurrence, val range: IntRange, val anchor: LocalDate? = null)

internal object RepeatSpeech {
    private fun words(pattern: String) = Regex("""(?<![\p{L}\d])(?:$pattern)(?![\p{L}\d])""")
    private const val endOfMonth = """(предпоследний|последний)\s+(рабочий\s+)?день"""
    private val lastPair = words("""(?:в\s+)?(?:последние\s+(?:два|2)\s+(рабочих\s+)?дня|(?:последний и предпоследний|предпоследний и последний)\s+(рабочий\s+)?день)\s+(?:каждого\s+)?месяца""")
    private val lastDays = listOf(
        words("""(?:(?:в|каждый)\s+)?$endOfMonth\s+(?:каждого\s+)?месяца"""),
        words("""(?:каждый месяц|ежемесячно)\s+(?:в\s+)?$endOfMonth""")
    )
    private val weekdays = listOf("понедельник|понедельникам", "вторник|вторникам", "среду|средам",
        "четверг|четвергам", "пятницу|пятницам", "субботу|субботам", "воскресенье|воскресеньям")
    private val weeklyDay = words("""(?:кажд(?:ый|ую|ое)|по)\s+(${weekdays.joinToString("|")})""")
    private val dayNumber = """(\d{1,2}|${VoiceParser.spokenDay})(?:-?(?:го|е))?\s+(?:числа|число)"""
    private val monthDays = listOf(words("""$dayNumber\s+каждого\s+месяца"""),
        words("""(?:каждый месяц|ежемесячно)\s+$dayNumber"""))
    private val phrases = mapOf(
        Recurrence.DAILY to "ежедневно|каждый день",
        Recurrence.WEEKDAYS to "по будням|каждый рабочий день",
        Recurrence.WEEKLY to "еженедельно|каждую неделю",
        Recurrence.MONTHLY to "ежемесячно|каждый месяц",
        Recurrence.YEARLY to "ежегодно|каждый год"
    ).mapValues { (_, text) -> Regex("""\b(?:$text)\b""") }

    fun find(text: String, today: LocalDate): SpokenRepeat? {
        val phrase = text.map { it.lowercaseChar() }.joinToString("").replace('ё', 'е')
        lastPair.find(phrase)?.let {
            val business = it.groupValues.drop(1).any(String::isNotEmpty)
            return SpokenRepeat(if (business) Recurrence.LAST_TWO_WORKDAYS else Recurrence.LAST_TWO, it.range)
        }
        lastDays.firstNotNullOfOrNull { it.find(phrase) }?.let {
            val last = it.groupValues[1] == "последний"
            val work = it.groupValues[2].isNotEmpty()
            val rule = if (work) {
                if (last) Recurrence.LAST_WORKDAY else Recurrence.PENULTIMATE_WORKDAY
            } else if (last) Recurrence.LAST else Recurrence.PENULTIMATE
            return SpokenRepeat(rule, it.range)
        }
        weeklyDay.find(phrase)?.let {
            val index = weekdays.indexOfFirst { forms -> it.groupValues[1] in forms.split('|') }
            return SpokenRepeat(Recurrence.WEEKLY, it.range, today.with(DayOfWeek.of(index + 1)))
        }
        monthDays.firstNotNullOfOrNull { it.find(phrase) }?.let {
            val day = VoiceParser.dayOfMonth(it.groupValues[1])
            if (day in 1..31) return SpokenRepeat(Recurrence.MONTHLY, it.range, LocalDate.of(today.year, 1, day))
        }
        for ((rule, regex) in phrases) regex.find(phrase)?.let { return SpokenRepeat(rule, it.range) }
        return null
    }
}
