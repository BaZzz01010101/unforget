package io.github.bazzz01010101.unforget

/** Only replace a single anchored time. Keep every other word from streaming recognition. */
internal object EnglishTimeReview {
    private val digital = Regex("""\b\d{1,2}:\d\d(?!\d)""")
    private const val period = """(?:\s*(a\.?m\.?|p\.?m\.?|in the (?:morning|afternoon|evening)))?"""
    private val slot = EnglishWords.words("""at (\d{1,2}):(15|30|45|55)$period""")
    private val fraction = EnglishWords.words(
        """at (half past|quarter past|quarter to) (one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)$period"""
    )

    private fun halfDay(text: String) = when (text.lowercase().replace(".", "")) {
        "am", "in the morning" -> "am"
        "pm", "in the afternoon", "in the evening" -> "pm"
        else -> ""
    }

    fun review(first: String, decode: (Int) -> String): String {
        val time = slot.find(first) ?: return first
        if (digital.findAll(first).singleOrNull() == null) return first
        val alternative = decode(5)
        val spoken = fraction.findAll(alternative).singleOrNull() ?: return first
        val expected = when (time.groupValues[2]) {
            "15" -> "quarter past"
            "30" -> "half past"
            else -> "quarter to"
        }
        if (halfDay(time.groupValues[3]) != halfDay(spoken.groupValues[3])) return first
        fun context(text: String, hit: MatchResult): Pair<String, String> {
            fun clean(value: String) = value.trim(' ', ',', '.', '!', '?').lowercase()
            return clean(text.substring(0, hit.range.first)) to clean(text.substring(hit.range.last + 1))
        }
        if (context(first, time) != context(alternative, spoken)) return first
        if (!spoken.groupValues[1].equals(expected, true)) {
            // A quarter can be transcribed on the other side of the hour. Require
            // the same fraction and hour with the weaker, unanchored hints too.
            if (!spoken.groupValues[1].startsWith("quarter", true)) return first
            val second = decode(7)
            val confirmation = fraction.findAll(second).singleOrNull() ?: return first
            if (context(first, time) != context(second, confirmation) ||
                !confirmation.groupValues[1].equals(spoken.groupValues[1], true) ||
                !confirmation.groupValues[2].equals(spoken.groupValues[2], true) ||
                halfDay(confirmation.groupValues[3]) != halfDay(time.groupValues[3])) return first
        }
        return first.replaceRange(time.range, spoken.value)
    }
}
