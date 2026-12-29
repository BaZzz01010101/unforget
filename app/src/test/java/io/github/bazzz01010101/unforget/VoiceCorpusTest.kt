package io.github.bazzz01010101.unforget

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.ZonedDateTime
import java.util.zip.ZipInputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceCorpusTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = ZonedDateTime.parse("2026-12-28T23:51:09+01:00[Europe/Madrid]")
    private val prompts = File("src/main/res/raw/corpus_ru.txt").readLines().map(::DictationPrompt)
    private fun reopen() = VoiceCorpus(File(folder.root, "clips"), prompts.size)
    private fun clip(value: Short) = SpeechClip().apply {
        append(shortArrayOf(Short.MIN_VALUE, value, 13), 2)
        append(shortArrayOf(Short.MAX_VALUE), 1)
    }

    @Test fun allPromptsCanBeScoredAcrossMidnightAndLeapYears() {
        assertEquals(100, prompts.size)
        assertEquals(100, prompts.map { it.phrase }.distinct().size)
        val answers = prompts.map { prompt ->
            val row = prompt.evaluate(prompt.phrase, now, null, DayWindow.WAKING, 2500)
            assertFalse(row.getJSONObject("actual").has("error"))
            row.getJSONObject("expected")
        }
        assertEquals("09:30", answers[2].getString("time"))
        assertEquals("2027-04-23", answers[2].getString("date"))
        assertEquals("2026-12-29", answers[1].getString("date"))
        assertEquals("2027-01-01", answers[5].getString("date"))
        assertEquals("2028-02-29", answers[37].getString("date"))
    }

    @Test fun replayUsesOriginalTimeAndLeavesSavedAttemptsAlone() {
        val corpus = reopen()
        val row = prompts[0].evaluate("test", now, null, DayWindow.WAKING, 2500)
        corpus.save(1, row, clip(16384))
        val before = corpus.snapshot().getJSONArray("attempts")
        val item = before.getJSONObject(0)
        assertArrayEquals(floatArrayOf(-1f, 0.5f, 32767 / 32768f),
            corpus.readSamples(item.getString("audio")), 0f)
        assertThrows(IllegalArgumentException::class.java) { corpus.readSamples("../sample.wav") }
        val report = ReplayReport(prompts)
        report.add(item, "test", TinyEngine.Review("test", 0, 0))
        report.add(item, "test", TinyEngine.Review(prompts[0].phrase, 1, 50))
        assertEquals(1, report.correct)
        assertEquals(1, report.exact)
        assertEquals(2, report.json().getJSONArray("attempts").length())
        val saved = corpus.snapshot().getJSONArray("attempts")
        assertEquals(1, saved.length())
        assertEquals("test", saved.getJSONObject(0).getString("transcript"))
    }

    @Test fun retryAndRestartKeepEachRecordingPairedWithItsOwnTranscript() {
        val old = DictationRun(File(folder.root, "old.json"), 100)
        old.save(1, JSONObject())
        listOf(1, 1, 2).forEachIndexed { index, number ->
            val row = prompts[number - 1].evaluate("test $index", now, null, DayWindow.WAKING, 1500)
            reopen().save(number, row, clip(index.toShort()))
        }
        assertThrows(IllegalArgumentException::class.java) { reopen().save(4, JSONObject(), clip(4)) }
        assertThrows(IllegalArgumentException::class.java) { reopen().save(3, JSONObject(), SpeechClip()) }
        val out = ByteArrayOutputStream()
        reopen().export(out)
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(out.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                files[entry.name] = zip.readBytes()
            }
        }
        assertEquals(4, files.size)
        val state = JSONObject(files.getValue("manifest.json").decodeToString())
        assertEquals("ru-2", state.getString("set"))
        assertEquals(2, state.getInt("completed"))
        for (i in 0..2) {
            val row = state.getJSONArray("attempts").getJSONObject(i)
            assertEquals("test $i", row.getString("transcript"))
            val wav = ByteBuffer.wrap(files.getValue(row.getString("audio"))).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(16000, wav.getInt(24))
            assertEquals(6, wav.getInt(40))
            assertEquals(Short.MIN_VALUE, wav.getShort(44))
            assertEquals(i.toShort(), wav.getShort(46))
            assertEquals(Short.MAX_VALUE, wav.getShort(48))
        }
        reopen().reset()
        assertTrue(File(folder.root, "clips").listFiles()!!.isEmpty())
        assertEquals(1, old.snapshot().getInt("completed"))
    }
}
