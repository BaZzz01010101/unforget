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
        if (!spoken.groupValues[1].equals(expected, true)) return first
        if (halfDay(time.groupValues[3]) != halfDay(spoken.groupValues[3])) return first
        fun context(text: String, hit: MatchResult): Pair<String, String> {
            fun clean(value: String) = value.trim(' ', ',', '.', '!', '?').lowercase()
            return clean(text.substring(0, hit.range.first)) to clean(text.substring(hit.range.last + 1))
        }
        if (context(first, time) != context(alternative, spoken)) return first
        return first.replaceRange(time.range, spoken.value)
    }
}
