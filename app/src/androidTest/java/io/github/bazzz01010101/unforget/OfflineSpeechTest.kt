package io.github.bazzz01010101.unforget

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class OfflineSpeechTest {
    @Test fun partialWordsAreReplacedAndOnlyCommittedTextReachesParser() {
        val transcript = Transcript()
        val words = """[{"text":"За","end":0.5},{"text":"час","end":1.0}]"""
        assertEquals("За час", transcript.accept("""[{"type":"partial","open":$words,"tail":[]}]"""))
        assertEquals("", transcript.finalText())
        assertEquals("За час", transcript.accept("""[{"type":"commit","words":$words}]"""))
        assertEquals(1000L, transcript.lastWordMs)
        assertEquals("За час", transcript.finalText())
    }

    @Test fun russianReviewAndAlertParsingOnAndroid() {
        val text = RussianTimeReview.review("Завтра 7:30 вечера урок, предупредит за четверть часа.") {
            when (it) {
                2 -> "Завтра без пяти вечера урок, предупредит за четверть часа."
                4 -> "Завтра без двадцати 8 вечера урок, предупредит за четверть часа."
                else -> ""
            }
        }
        val draft = RussianVoiceParser.parse(text, java.time.ZonedDateTime.now(), null)
        assertEquals(java.time.LocalTime.of(19, 40), draft.time)
        assertEquals(15L, draft.advanceMinutes)
        assertEquals("урок", draft.title)
    }

    @Test fun packagedModelAcceptsBothLanguagesAndSilenceCreatesNoEvent() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        fun expand(name: String): File {
            val file = File.createTempFile("voice", null, ctx.cacheDir)
            ctx.assets.open(name).use { stream ->
                file.outputStream().use { stream.copyTo(it) }
            }
            return file
        }
        val model = expand("en-ru-uk.tzf")
        val vad = expand("silero_vad.onnx")
        val handle = try { TinyNative.load(model.path, vad.path) } finally { model.delete(); vad.delete() }
        assertNotEquals(0L, handle)
        try {
            for (kind in 1..4) assertEquals("", TinyNative.review(handle, FloatArray(16000), kind).decodeToString())
            for (lang in listOf("en", "ru")) {
                val session = TinyNative.start(handle, lang)
                assertNotEquals(0L, session)
                try {
                    val text = Transcript()
                    repeat(10) { text.accept(TinyNative.step(session, FloatArray(1600)).decodeToString()) }
                    text.accept(TinyNative.step(session, null).decodeToString())
                    assertEquals("", text.finalText())
                } finally { TinyNative.close(session) }
            }
        } finally { TinyNative.unload(handle) }
    }
}
