package io.github.bazzz01010101.unforget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatsTest {
    private fun at(minutes: Double) = Formats.countdown((minutes * 60_000).toLong())

    @Test
    fun titlesStartWithACapitalLetter() {
        assertEquals("Купить молоко", Formats.title("купить молоко"))
        assertEquals("Позвонить маме", Formats.title("Позвонить маме"))
        assertEquals("Ёлку нарядить", Formats.title("ёлку нарядить"))
        assertEquals("iPhone зарядить", Formats.title("iPhone зарядить"))
        assertEquals("5 яиц", Formats.title("5 яиц"))
        assertEquals("Я", Formats.title("я"))
        assertEquals("", Formats.title(""))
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
        assertEquals("2 мин", Formats.countdown(90_000))
        assertEquals("1 мин", Formats.countdown(89_999))
        assertEquals("1 мин", Formats.countdown(60_000))
        assertEquals("59 с", Formats.countdown(59_999))
        assertEquals("1 с", Formats.countdown(1))
    }

    @Test
    fun countdownStopsAtAnHourAndWhenTheSignalIsDue() {
        assertNull(at(59.5))
        assertNull(at(90.0))
        assertNull(Formats.countdown(0))
        assertNull(Formats.countdown(-5_000))
    }
}
