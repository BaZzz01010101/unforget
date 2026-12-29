package io.github.bazzz01010101.unforget

import java.io.File
import java.time.ZonedDateTime
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DictationRunTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = ZonedDateTime.parse("2026-12-28T23:51:09+01:00[Europe/Madrid]")
    private val prompts = File("src/main/res/raw/dictation_ru.txt").readLines().map(::DictationPrompt)
    private fun reopen() = DictationRun(File(folder.root, "run.json"), prompts.size)
    private fun progress() = reopen().snapshot().getInt("completed")

    @Test fun resumeRetryFinishAndReset() {
        assertEquals(100, prompts.size)
        assertEquals(0, progress())
        prompts.forEachIndexed { index, p ->
            val result = p.evaluate(p.phrase, now, null, DayWindow.WAKING, 2500)
            assertFalse(result.getJSONObject("actual").has("error"))
            assertTrue(result.getJSONObject("expected").length() > 0)
            reopen().save(index + 1, result)
            if (index == 6) {
                val retry = p.evaluate("another attempt", now, null, DayWindow.WAKING, 2500)
                reopen().save(7, retry)
                val partial = reopen().snapshot().getJSONArray("attempts")
                assertEquals(8, partial.length())
                assertEquals("another attempt", partial.getJSONObject(7).getString("transcript"))
            }
            assertEquals(index + 1, progress())
        }
        assertEquals(101, reopen().snapshot().getJSONArray("attempts").length())
        assertThrows(IllegalArgumentException::class.java) { reopen().save(101, JSONObject()) }
        reopen().reset()
        assertEquals(0, progress())
        assertEquals(0, reopen().snapshot().getJSONArray("attempts").length())
    }

    @Test fun mismatchAndInterruptionKeepTheLastResult() {
        val p = prompts.first()
        val correct = p.evaluate(p.phrase, now, null, DayWindow.WAKING, 2500)
        assertEquals(0, correct.getJSONArray("differences").length())
        val wrong = p.evaluate("other", now, null, DayWindow.WAKING, 2500)
        assertTrue(wrong.getJSONArray("differences").length() > 0)
        reopen().save(1, wrong)
        File(folder.root, "session.tmp").writeText("{")
        assertThrows(IllegalArgumentException::class.java) { reopen().save(3, correct) }
        assertEquals(1, progress())
        assertEquals("other", reopen().snapshot().getJSONArray("attempts").getJSONObject(0).getString("transcript"))
    }
}
