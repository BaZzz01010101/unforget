package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class DictationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    private fun View.descendants(): Sequence<View> = sequence {
        yield(this@descendants)
        if (this@descendants is ViewGroup) {
            for (i in 0 until childCount) yieldAll(getChildAt(i).descendants())
        }
    }

    @Test fun englishEditorUsesRussianSpeechAndRedictatesOnlyTheTitle() {
        val languages = AppLanguages(app)
        languages.initialize()
        val previousUi = languages.selection
        val previousSpeech = languages.dictation
        val prefs = Preferences(app)
        val previousOffline = prefs.offlineVoice
        var activity: Activity? = null
        val requests = mutableListOf<Intent>()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != RecognizerIntent.ACTION_RECOGNIZE_SPEECH) return null
                requests += intent
                val words = if (requests.size == 1) "завтра в шесть зайти домой" else "в пятницу в десять"
                return Instrumentation.ActivityResult(Activity.RESULT_OK,
                    Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(words)))
            }
        }
        try {
            prefs.offlineVoice = false
            languages.selection = "en"
            languages.dictation = "ru"
            instrumentation.addMonitor(monitor)
            val editor = instrumentation.startActivitySync(EditorActivity.intent(app, voice = true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            activity = editor
            instrumentation.waitForIdleSync()
            val root = editor.window.decorView
            fun fields() = root.descendants().filterIsInstance<TextView>().filterNot { it is EditText }
                .map { it.text.toString() }.toList()
            var before = emptyList<String>()
            instrumentation.runOnMainSync {
                assertEquals("en", editor.resources.configuration.locales[0].language)
                assertEquals("Зайти домой", root.descendants().filterIsInstance<EditText>().first().text.toString())
                before = fields()
                assertTrue(before.contains("Save"))
                root.descendants().first { it.contentDescription == "Dictate title only" }.performClick()
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertEquals("В пятницу в десять", root.descendants().filterIsInstance<EditText>().first().text.toString())
                assertEquals(before, fields())
            }
            assertEquals(listOf("ru-RU", "ru-RU"), requests.map { it.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE) })
        } finally {
            instrumentation.removeMonitor(monitor)
            instrumentation.runOnMainSync { activity?.finish() }
            languages.selection = previousUi
            languages.dictation = previousSpeech
            prefs.offlineVoice = previousOffline
        }
    }

    @Test fun languagePairsAndSystemTimeFormats() {
        val languages = AppLanguages(app)
        val oldUi = languages.selection
        val oldSpeech = languages.dictation
        try {
            for (ui in listOf("en", "ru")) for (speech in listOf("en", "ru")) {
                languages.selection = ui
                languages.dictation = speech
                val context = app.localized()
                assertEquals(if (ui == "en") "Save" else "Сохранить", context.getString(R.string.save))
                assertEquals(speech, Locale.forLanguageTag(languages.recognitionTag).language)
                val guide = context.forLocale(Locale.forLanguageTag(languages.recognitionTag))
                assertEquals(speech == "en", guide.resources.getStringArray(R.array.phrases_time)[0].startsWith("Check"))
            }
        } finally {
            languages.selection = oldUi
            languages.dictation = oldSpeech
        }
        val en = app.forLocale(Locale.US)
        assertEquals("24:00", ReminderText(en, false).boundary(1440))
        assertEquals("12:00 AM", ReminderText(en, false).boundary(0))
        assertEquals("1:00 PM", java.time.LocalTime.of(13, 0).format(ReminderText(en, false).clock))
        assertEquals("13:00", java.time.LocalTime.of(13, 0).format(ReminderText(en, true).clock))
        val ru = app.forLocale(Locale.forLanguageTag("ru"))
        val numbers = listOf(1, 2, 5, 11, 14, 21, 22, 25)
        assertEquals(listOf("1 день", "2 дня", "5 дней", "11 дней", "14 дней", "21 день", "22 дня", "25 дней"),
            numbers.map { ru.resources.getQuantityString(R.plurals.days, it, it) })
    }
}
