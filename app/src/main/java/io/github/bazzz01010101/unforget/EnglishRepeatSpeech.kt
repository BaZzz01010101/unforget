package io.github.bazzz01010101.unforget

import java.time.LocalDate
import io.github.bazzz01010101.unforget.EnglishWords.words

internal object EnglishRepeatSpeech {
    private val weekday = EnglishWords.weekdays
    private val monthEnd = """(last two|last 2|second[- ]to[- ]last|penultimate|last) (?:(working|business) )?days?"""
    private val ordinal = """(first|second|third|fourth|last|1st|2nd|3rd|4th) ($weekday)"""
    private val monthly = words("""(?:on )?(?:the )?(?:$monthEnd|$ordinal|(${EnglishWords.day})) of (?:every|each|the) month""")
    private val monthlyPrefix = words("""(?:(?:on )?(?:the )?(?:$monthEnd|$ordinal)|(?:on (?:the )?|the )(${EnglishWords.day})(?![:\d]))""")
    private val eachDate = words("""(?:every|each) (\d{1,2})(?:st|nd|rd|th)""")
    private val frequency = words("""(?:(?:repeat )?(?:every|each|once a) (?:(other|${EnglishWords.count}|half an|half) )?(minutes?|hours?|days?|weeks?|months?|years?)|(?:repeat )?(hourly|daily|weekly|monthly|yearly|annually))""")
    private val daySet = words("""(?:(?:on|every|each) )?(weekdays?|weekends?|working days|business days)""")
    private val names = """(?:$weekday)s?(?:(?:,\s*(?:and )?| and )(?:$weekday)s?)*"""
    private val byName = words("""(?:every |each |on )?(other )?($names)""")
    private val name = words("""($weekday)s?""")
    private val window = words("""from (${EnglishWords.clock}) (?:to|until|through) (${EnglishWords.clock})""")
    private val daily = words("""(?:every|each) (morning|evening|afternoon|night)""")

    fun find(phrase: EnglishPhrase, today: LocalDate, waking: DayWindow): SpokenRepeat? {
        // Consume a complete monthly expression before the generic "every month" cue.
        var month = phrase.take(monthly)
        val cue = phrase.take(frequency)
        val count = cue?.groupValues?.get(1)?.lowercase().orEmpty()
        val unit = cue?.groupValues?.drop(2)?.joinToString("")?.lowercase()?.removeSuffix("s")
        var interval = when (count) {
            "" -> 1
            "other" -> 2
            "half", "half an" -> 30
            else -> EnglishWords.number(count)
        }
        var frequency = when (unit) {
            "minute" -> Frequency.MINUTES
            "hour", "hourly" -> if (count.startsWith("half")) Frequency.MINUTES else Frequency.HOURS
            "day", "daily" -> Frequency.DAYS
            "week", "weekly" -> Frequency.WEEKS
            "month", "monthly" -> Frequency.MONTHS
            "year", "yearly", "annually" -> Frequency.YEARS
            else -> null
        }
        if (frequency == Frequency.MONTHS && month == null) month = phrase.take(monthlyPrefix)
        val monthDay = phrase.take(eachDate)
        if (month != null || monthDay != null) {
            if (interval !in Recurrence.intervals(Frequency.MONTHS)) return null
            val parts = month?.groupValues
            val rule = Recurrence(Frequency.MONTHS, interval)
            val ending = parts?.get(1)?.lowercase().orEmpty()
            if (ending.isNotEmpty()) {
                val work = !parts?.get(2).isNullOrEmpty()
                val mode = when (ending) {
                    "last" -> if (work) MonthRule.LAST_WORKDAY else MonthRule.LAST
                    "last two", "last 2" -> if (work) MonthRule.LAST_TWO_WORKDAYS else MonthRule.LAST_TWO
                    else -> if (work) MonthRule.PENULTIMATE_WORKDAY else MonthRule.PENULTIMATE
                }
                return SpokenRepeat(rule.copy(monthRule = mode), emptyList())
            }
            if (parts != null && parts[3].isNotEmpty()) {
                val week = if (parts[3].equals("last", true)) -1 else EnglishWords.number(parts[3])
                val day = EnglishWords.weekday(parts[4])
                return SpokenRepeat(rule.copy(weekdays = setOf(day), monthRule = MonthRule.WEEKDAY, week = week), emptyList())
            }
            val day = EnglishWords.number(monthDay?.groupValues?.get(1) ?: requireNotNull(parts)[5])
            if (day !in 1..31) return null
            return SpokenRepeat(rule, emptyList(), monthAnchor(day, rule, today))
        }

        val period = phrase.take(daily)?.groupValues?.get(1)?.lowercase().orEmpty()
        if (period.isNotEmpty() && frequency == null) frequency = Frequency.DAYS
        val group = phrase.take(daySet)
        var days = when {
            group == null -> emptySet()
            group.value.contains("weekend", true) -> Recurrence.WEEKEND
            else -> Recurrence.WORKWEEK
        }
        if (days.isEmpty()) {
            val hit = byName.find(phrase.text)
            if (hit != null && (frequency in setOf(Frequency.WEEKS, Frequency.MINUTES, Frequency.HOURS) ||
                hit.value.startsWith("every ", true) || hit.value.startsWith("each ", true) ||
                hit.value.endsWith("s", true) || name.findAll(hit.value).count() > 1)) {
                phrase.remove(hit)
                if (hit.groupValues[1].isNotEmpty()) interval = 2
                days = name.findAll(hit.groupValues[2]).map { EnglishWords.weekday(it.value) }.toSet()
            }
        }
        if (days.isNotEmpty() && (frequency == null || frequency == Frequency.DAYS)) frequency = Frequency.WEEKS
        val unitType = frequency ?: return null
        if (interval !in Recurrence.intervals(unitType)) return null
        var rule = Recurrence(unitType, interval, days)
        var anchor: LocalDate? = null
        if (rule.intraday) {
            val bounds = phrase.take(window)
            var hours = waking
            if (bounds != null) {
                val start = EnglishWords.time(bounds.groupValues[1]) ?: return null
                val end = EnglishWords.time(bounds.groupValues[2]) ?: return null
                val close = if (!end.fixed && end.value <= start.value && end.value.plusHours(12) > start.value)
                    end.value.plusHours(12) else end.value
                hours = DayWindow.of(start.value, close)
            }
            rule = rule.copy(from = hours.from, until = hours.until)
        } else if (unitType == Frequency.WEEKS && days.size == 1 && interval == 1) {
            rule = Recurrence.WEEKLY
            anchor = today.with(days.single())
        }
        return SpokenRepeat(rule, emptyList(), anchor, period)
    }
}
