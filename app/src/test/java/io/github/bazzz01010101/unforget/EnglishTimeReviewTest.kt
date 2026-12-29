package io.github.bazzz01010101.unforget

import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class EnglishTimeReviewTest {
    @Test fun recoverTheHourAndPreserveOriginalSpelling() {
        val result = reviewTime("en", "Tomorrow at 3:30 AM, call Sam.") {
            assertEquals(5, it)
            "Tomorrow, at half past six in the morning call sam"
        }
        assertEquals("Tomorrow at half past six in the morning, call Sam.", result)
        val now = ZonedDateTime.parse("2026-01-05T06:00Z")
        val draft = EnglishVoiceParser.parse(result, now, null)
        assertEquals("call Sam", draft.title)
        assertEquals(LocalTime.of(6, 30), draft.time)
        assertEquals("Call at quarter to four PM", reviewTime("en", "Call at 9:45 PM") {
            "Call at quarter to four PM"
        })
    }

    @Test fun conflictingMinutesNeedTwoMatchingSpokenReadings() {
        val first = "Tomorrow at 1:45 AM walk the dog."
        val spoken = "Tomorrow at quarter past six in the morning walk the dog."
        val result = reviewTime("en", first) {
            if (it == 5) spoken else "Tomorrow at Quarter Past Six AM walk the dog."
        }
        assertEquals(spoken, result)
        for (other in listOf(first, "Tomorrow at quarter past seven AM walk the dog.",
            "Tomorrow at quarter past six PM walk the dog.", "Tomorrow at quarter past six AM call home.")) {
            assertEquals(first, reviewTime("en", first) { if (it == 5) spoken else other })
        }
    }

    @Test fun ignoreUnrelatedOrConflictingHypotheses() {
        for (text in listOf("Call at 5 PM", "Call at 5:20", "Meet at 5:30 and leave at 6:00")) {
            assertEquals(text, reviewTime("en", text) { error("Unexpected review") })
        }
        val text = "Call at 8:15 AM"
        for (other in listOf("", "Call at 9:15 AM", "Call at quarter past ten PM",
            "Call at half past eight AM", "Run at quarter past ten AM", "Call at quarter past ten AM tomorrow")) {
            assertEquals(text, reviewTime("en", text) { other })
        }
    }
}
