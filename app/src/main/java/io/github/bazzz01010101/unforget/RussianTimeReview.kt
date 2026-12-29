package io.github.bazzz01010101.unforget

/** Keep the first pass unless a second pass supplies a complete spoken time in the same slot. */
internal object RussianTimeReview {
    private const val ordinal = "(?:первого|второго|третьего|четвертого|пятого|шестого|седьмого|восьмого|девятого|десятого|одиннадцатого|двенадцатого)"
    private const val hour = "(?:час|два|три|четыре|пять|шесть|семь|восемь|девять|десять|одиннадцать|двенадцать|1[012]|[1-9])"
    private const val before = """без (?:пяти|десяти|четверти|двадцати|пятнадцати)"""
    private val clock = Regex("""\b(?:в )?\d{1,2}:(\d{2})\b""")
    private val lead = Regex("""\b(?:за|засеки|таймер на|через|обратный отсчет на) $""")
    private val length = Regex("""\b(?:четверть часа|полчаса|полтора часа|(?:пять|десять|пятнадцать|двадцать|тридцать|сорок|пятьдесят)(?: пять)? минут)\b""")
    private val minutes = Regex("""\bв (?:четверть|(${RussianVoiceParser.countPattern}) минут(?:у|ы)?) $ordinal\b""")
    private val half = Regex("""\bв пол(?:овине )?$ordinal\b""")
    private val until = Regex("""\b$before:? $hour\b""")
    private val missingHour = Regex("""\b$before (?=утра|дня|вечера|ночи)""")

    private fun fold(text: String) = text.map { it.lowercaseChar() }.joinToString("").replace('ё', 'е')

    fun review(first: String, decode: (Int) -> String): String {
        val text = fold(first)
        val times = clock.findAll(text).toList()
        if (times.isEmpty()) return first
        val spans = times.filter { lead.containsMatchIn(text.substring(0, it.range.first)) }
        val duration = spans.isNotEmpty()
        val slot = (if (duration) spans else times).singleOrNull() ?: return first
        val left = text.substring(0, slot.range.first)
        val right = text.substring(slot.range.last + 1)
        fun candidate(alt: String, pattern: Regex, expectedMinute: Int? = null): String? {
            val value = fold(alt)
            val hit = pattern.findAll(value).singleOrNull {
                !duration || lead.containsMatchIn(value.substring(0, it.range.first))
            } ?: return null
            if (expectedMinute != null) {
                val spoken = hit.groupValues[1]
                val minute = if (spoken.isEmpty()) 15 else RussianVoiceParser.numeric(spoken)
                if (minute != expectedMinute) return null
            }
            val prefix = value.substring(0, hit.range.first)
            if (duration) {
                if (lead.find(prefix)?.value != lead.find(left)?.value) return null
            } else if (prefix.trimEnd(' ', ',') != left.trimEnd(' ', ',')) return null
            val suffix = value.substring(hit.range.last + 1)
            // Preserve the task and other numbers from the first pass, even if a later word changed.
            fun anchor(s: String) = s.trim(' ', ',', '.', '!', '?').split(' ').take(2)
            if (anchor(suffix) != anchor(right)) return null
            return first.replaceRange(slot.range, alt.substring(hit.range).replace(": ", " "))
        }
        if (duration) return candidate(decode(3), length) ?: first
        val minute = slot.groupValues[1].toInt()
        if (minute in 1..29) return candidate(decode(100 + minute), minutes, minute) ?: first
        if (minute >= 60) return candidate(decode(6), minutes) ?: first
        if (minute == 30) candidate(decode(1), half)?.let { return it }
        if (minute in 30..59) {
            val alternative = decode(2)
            candidate(alternative, until)?.let { return it }
            // Competing "before" phrases sometimes displace the hour entirely.
            if (missingHour.containsMatchIn(fold(alternative))) {
                candidate(decode(4), until)?.let { return it }
            }
        }
        return first
    }
}
