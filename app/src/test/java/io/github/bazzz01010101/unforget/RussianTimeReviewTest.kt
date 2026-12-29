package io.github.bazzz01010101.unforget

import org.junit.Assert.*
import org.junit.Test

class RussianTimeReviewTest {
    @Test fun ordinaryNumbersAndUnrelatedAlternativesStayIntact() {
        for (text in listOf("заказ 42", "в 18:00 встреча", "в 7:30 поезд и в 8:30 автобус")) {
            assertEquals(text, RussianTimeReview.review(text) { error("Unexpected review") })
        }
        val text = "Завтра в 7:30 утра поезд"
        for (alternative in listOf("", "Завтра в 8:30 утра поезд", "Сегодня в полвосьмого утра поезд",
            "Завтра в полвосьмого вечера поезд", "Завтра без пяти утра поезд")) {
            assertEquals(text, RussianTimeReview.review(text) { alternative })
        }
    }

    @Test fun recoverAnOrdinalOnlyInTheSameSlotWithTheSameMinute() {
        val first = "Завтра в 2:27 дня позвонить"
        val spoken = "Завтра в двадцать семь минут второго дня позвонить"
        assertEquals(spoken, reviewTime("ru", first) { assertEquals(127, it); spoken })
        assertEquals(first, reviewTime("ru", first) { "Завтра в пять минут второго дня позвонить" })
        assertEquals(first, reviewTime("ru", first) { "Завтра в 27 минут второго утра позвонить" })
        assertEquals(spoken, reviewTime("ru", "Завтра в 2:70 дня позвонить") { spoken })
        val quarter = "В четверть второго дня позвонить"
        assertEquals(quarter, reviewTime("ru", "В 9:15 дня позвонить") { quarter })
    }

    @Test fun incompleteBeforeHourGetsOneNarrowerCheck() {
        val passes = mutableListOf<Int>()
        val result = RussianTimeReview.review("Завтра 7:30 вечера урок гитары.") {
            passes.add(it)
            when (it) {
                2 -> "Завтра без пяти вечера урок гитары."
                4 -> "Завтра без двадцати: 8 вечера урок музыки."
                else -> ""
            }
        }
        assertEquals(listOf(1, 2, 4), passes)
        assertEquals("Завтра без двадцати 8 вечера урок гитары.", result)
    }

    @Test fun onlyReplaceTheDurationAfterItsCue() {
        assertEquals("В 9 часов 30 минут рейс, напомни за двадцать пять минут.",
            RussianTimeReview.review("В 9 часов 30 минут рейс, напомни за 2:50.") {
                "В 9 часов тридцать минут рейс, напомни за двадцать пять минут."
            })
        assertEquals("В 12:30 обед, за 1:15.", RussianTimeReview.review("В 12:30 обед, за 1:15.") {
            "В 12:30 обед, через четверть часа."
        })
    }
}
