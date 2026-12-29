package io.github.bazzz01010101.unforget

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class OfflineSpeechTest {
    @Test fun startCuesAreShortDistinctAndTaperedAtBothEnds() {
        assertTrue(VoiceCue.samples(0).isEmpty())
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val names = app.resources.getStringArray(R.array.voice_cues)
        assertEquals(VoiceCue.COUNT + 1, names.size)
        val sounds = (1..VoiceCue.COUNT).map(VoiceCue::samples)
        for (samples in sounds) {
            assertTrue(samples.size in 1200..3600)
            assertEquals(0, samples.first().toInt())
            assertEquals(0, samples.last().toInt())
            assertTrue(samples.any { it > 5000 })
        }
        assertEquals(VoiceCue.COUNT, sounds.map { it.toList() }.distinct().size)
    }

    @Test fun recordingOptionsPersistAndCanBeMuted() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = Preferences(app)
        val originalCue = prefs.voiceCue
        val originalVolume = prefs.cueVolume
        try {
            prefs.setVoiceCue(3, 64)
            assertEquals(3, Preferences(app).voiceCue)
            assertEquals(64, Preferences(app).cueVolume)
            prefs.setVoiceCue(VoiceCue.COUNT, 35)
            assertEquals(VoiceCue.COUNT, Preferences(app).voiceCue)
            prefs.setVoiceCue(0, 0)
            assertEquals(0, Preferences(app).voiceCue)
            assertEquals(0, Preferences(app).cueVolume)
        } finally {
            prefs.setVoiceCue(originalCue, originalVolume)
        }
    }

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

    @Test fun spokenHoursAndIntervalsOnAndroid() {
        val now = java.time.ZonedDateTime.parse("2026-01-05T06:00Z")
        val english = reviewTime("en", "Tomorrow at 3:30 AM, call Sam.") {
            "Tomorrow at half past six in the morning call Sam."
        }
        val call = parserFor("en").parse(english, now, null)
        assertEquals(java.time.LocalTime.of(6, 30), call.time)
        assertEquals("call Sam", call.title)
        assertEquals(java.time.LocalTime.of(13, 27),
            parserFor("en").parse("Call tomorrow at 127PM", now, null).time)
        val russian = reviewTime("ru", "Завтра в 2:27 дня позвонить.") {
            "Завтра в двадцать семь минут второго дня позвонить."
        }
        assertEquals(java.time.LocalTime.of(13, 27), parserFor("ru").parse(russian, now, null).time)
        assertEquals(75, parserFor("ru").timerMinutes("Поставь таймер на час, 15 минут."))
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
            for (kind in listOf(1, 2, 3, 4, 5, 6, 7, 101, 115, 127, 129, 135, 140, 145, 150, 155)) assertEquals("", TinyNative.review(handle, FloatArray(16000), kind).decodeToString())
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
