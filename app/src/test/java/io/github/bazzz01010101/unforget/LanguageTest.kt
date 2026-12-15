package io.github.bazzz01010101.unforget

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class LanguageTest {
    @Test fun orderedFallbackAndIndependentSpeech() {
        val choices = listOf(Locale.FRANCE, Locale.forLanguageTag("ru-RU"))
        assertEquals("ru", supportedLocale(choices).language)
        assertEquals("en", supportedLocale(listOf(Locale.FRANCE)).language)
        assertEquals("ru-RU", speechTag("ru", Locale.US, choices))
        assertEquals("en-GB", speechTag("en", choices.last(), listOf(Locale.UK)))
        assertEquals("en-US", speechTag("", Locale.US, choices))
    }
}
