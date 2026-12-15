package io.github.bazzz01010101.unforget

import java.io.File
import java.time.ZonedDateTime
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class ResourceTest {
    private fun resources(language: String): Map<String, Element> {
        val dir = File("src/main/res/values" + if (language == "ru") "-ru" else "")
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        return listOf("strings", "voice_guide", "plurals").flatMap { file ->
            val nodes = parser.parse(File(dir, "$file.xml")).documentElement.childNodes
            (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
        }.filter { it.getAttribute("translatable") != "false" }.associateBy { it.getAttribute("name") }
    }

    private fun Element.items(): List<Element> {
        val items = getElementsByTagName("item")
        return (0 until items.length).map { items.item(it) as Element }
    }

    @Test fun translationsAndPlaceholdersMatch() {
        val en = resources("en")
        val ru = resources("ru")
        assertEquals(en.keys, ru.keys)
        fun arguments(text: String) = Regex("""%[0-9]+\$[ds]""").findAll(text).map { it.value }.sorted().toList()
        for ((key, base) in en) {
            val translated = ru.getValue(key)
            assertEquals(key, base.tagName, translated.tagName)
            assertFalse(key, translated.textContent.isBlank())
            when (base.tagName) {
                "plurals" -> {
                    assertEquals(key, setOf("one", "other"), base.items().map { it.getAttribute("quantity") }.toSet())
                    assertEquals(key, setOf("one", "few", "many", "other"), translated.items().map { it.getAttribute("quantity") }.toSet())
                    (base.items() + translated.items()).forEach {
                        assertEquals(key, arguments(base.items().first().textContent), arguments(it.textContent))
                    }
                }
                "string-array" -> assertEquals(key, base.items().size, translated.items().size)
                else -> assertEquals(key, arguments(base.textContent), arguments(translated.textContent))
            }
        }
        val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" && !it.name.startsWith("Russian") }
        sources.forEach { assertFalse(it.name, Regex("[А-Яа-яЁё]").containsMatchIn(it.readText())) }
    }

    @Test fun guideExamplesProduceEquivalentSchedules() {
        val now = ZonedDateTime.parse("2026-12-09T12:00+01:00[Europe/Madrid]")
        val russian = resources("ru")
        for ((key, group) in resources("en").filterKeys { it.startsWith("phrases_") }) {
            for ((en, ru) in group.items().zip(russian.getValue(key).items())) {
                val a = parserFor("en-US").parse(en.textContent, now, null)
                val b = parserFor("ru-RU").parse(ru.textContent, now, null)
                assertFalse(en.textContent, a.title.isBlank())
                assertNotNull(en.textContent, a.date)
                assertEquals(en.textContent, b.copy(title = a.title), a)
            }
        }
    }
}
