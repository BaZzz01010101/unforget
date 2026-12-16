package io.github.bazzz01010101.unforget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatsTest {
    @Test fun alertRowsOnlyDropWholeEntries() {
        val labels = listOf("aaaa", "bb", "ccc").map { AlertLabel(it, it) }
        fun fit(width: Int) = fitAlerts(labels) { it.length <= width }
        assertEquals("aaaa, bb, ccc", fit(13))
        assertEquals("aaaa, bb, …", fit(12))
        assertEquals("aaaa, …", fit(10))
        assertEquals("aaaa, …", fit(7))
        assertEquals("…", fit(6))
        assertEquals("short, …", fitAlerts(listOf(AlertLabel("very long", "", "short"), labels[1])) { it.length <= 8 })
    }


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
}
