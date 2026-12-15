package io.github.bazzz01010101.unforget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatsTest {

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
