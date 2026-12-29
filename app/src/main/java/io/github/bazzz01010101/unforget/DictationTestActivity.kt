package io.github.bazzz01010101.unforget

import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.LinearLayout
import android.widget.ProgressBar
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.time.ZonedDateTime
import java.util.concurrent.Executors

internal fun Context.testPrompts(original: Boolean) =
    resources.openRawResource(if (original) R.raw.dictation_ru else R.raw.corpus_ru)
        .bufferedReader().useLines { lines -> lines.filter { it.isNotBlank() }.map(::DictationPrompt).toList() }

internal fun Context.corpus(total: Int) = VoiceCorpus(File(noBackupFilesDir, "corpus-ru-2"), total)

class DictationTestActivity : LocalizedActivity() {
    private val original by lazy { intent.getBooleanExtra(ORIGINAL, false) }
    private val prompts by lazy { testPrompts(original) }
    private val recordings by lazy { corpus(prompts.size) }
    private val session by lazy { DictationRun(File(noBackupFilesDir, "dictation-ru-1.json"), prompts.size) }
    private lateinit var content: LinearLayout
    @Volatile private var generation = 0

    override fun onDestroy() {
        generation++
        super.onDestroy()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        content = column().apply { setPadding(dp(16), dp(16), dp(16), dp(24)) }
        page(column().apply {
            setBackgroundColor(BG)
            fill(toolbar(getString(if (original) R.string.original_run else R.string.practice), iconButton(R.drawable.ic_back, getString(R.string.back)) { finish() }))
            addView(scroll(content), LinearLayout.LayoutParams(-1, 0, 1f))
        })
        refresh()
    }

    private fun refresh(change: () -> Unit = {}) {
        val token = ++generation
        content.removeAllViews()
        worker.execute {
            val result = runCatching { change(); if (original) session.snapshot() else recordings.snapshot() }
            runOnUiThread {
                if (isDestroyed || isFinishing || token != generation) return@runOnUiThread
                result.onSuccess { render(it) }.onFailure {
                    content.fill(label(getString(R.string.practice_failure), SIZE_BODY, ALERT))
                    content.fill(button(getString(R.string.practice_reload)) { refresh() })
                }
            }
        }
    }

    private fun display(field: String, raw: String): String {
        if (raw.isBlank()) return "—"
        return when (field) {
            "repeat" -> {
                val frequency = Frequency.valueOf(raw.substringBefore(':'))
                val interval = raw.substringAfter(':', "1").toInt()
                formats.recurrence(Recurrence(frequency, interval))
            }
            "alerts" -> raw.split(',').joinToString(", ") {
                when {
                    it == "0" -> getString(R.string.at_event)
                    it.startsWith("1@") -> getString(R.string.eve_at, it.substringAfter('@'))
                    it.startsWith("0@") -> it.substringAfter('@')
                    else -> formats.duration(it.toLong())
                }
            }
            else -> raw
        }
    }

    private fun render(state: JSONObject) = with(content) {
        val count = state.getInt("completed")
        val attempts = state.getJSONArray("attempts")
        val latest = (0 until attempts.length()).map { attempts.getJSONObject(it) }.associateBy { it.getInt("number") }
        val matches = latest.values.count { it.getJSONArray("differences").length() == 0 }
        fill(label(getString(R.string.practice_count, count, prompts.size, matches), SIZE_BODY, ACCENT, true))
        fill(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = prompts.size
            progress = count
        })
        gap(14)
        if (!original) {
            fill(label(getString(R.string.audio_notice), SIZE_BODY, MUTED))
            gap(12)
        }
        if (count < prompts.size) {
            fill(label(prompts[count].phrase, SIZE_TITLE, INK, true))
            gap(12)
            fill(button(getString(R.string.practice_read, count + 1), ButtonStyle.FILLED) { record(count + 1) })
        } else fill(label(getString(R.string.practice_complete), SIZE_TITLE, INK, true))
        gap(12)
        if (count > 0) {
            val last = latest.getValue(count)
            val actual = last.getJSONObject("actual")
            val expected = last.getJSONObject("expected")
            val diff = last.getJSONArray("differences")
            fill(group {
                setPadding(dp(14), dp(12), dp(14), dp(12))
                fill(label(getString(R.string.practice_last, count), SIZE_SMALL, MUTED))
                fill(label(last.getString("transcript").ifBlank { getString(R.string.no_voice) }, SIZE_LARGE, INK, true))
                gap(8)
                fill(label(getString(if (diff.length() == 0) R.string.practice_match else R.string.practice_diff),
                    SIZE_BODY, if (diff.length() == 0) ACCENT else ALERT, true))
                val fields = listOf("title", "date", "time", "alerts", "repeat", "timerMinutes")
                val names = resources.getStringArray(R.array.practice_fields)
                fields.forEachIndexed { index, field ->
                    if (expected.has(field) || actual.has(field)) {
                        val value = display(field, actual.optString(field))
                        val want = display(field, expected.optString(field))
                        val mismatch = (0 until diff.length()).any { diff.getString(it) == field }
                        val detail = if (mismatch) getString(R.string.practice_expected, value, want) else value
                        fill(label(names[index] + "  " + detail, SIZE_BODY, if (mismatch) ALERT else MUTED))
                    }
                }
            })
            gap(8)
            fill(button(getString(R.string.practice_again, count)) { record(count) })
            gap(8)
            if (!original) {
                fill(button(getString(R.string.replay_audio)) { replay(attempts) })
                fill(button(getString(R.string.save_corpus), ButtonStyle.FILLED) {
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/zip"
                        putExtra(Intent.EXTRA_TITLE, "Unforget-ru-2-$count.zip")
                    }, EXPORT)
                })
            }
            fill(button(getString(R.string.practice_share)) { share() })
        }
        gap(12)
        fill(label(getString(if (original) R.string.practice_note else R.string.audio_note), SIZE_SMALL, MUTED))
        if (!original && File(noBackupFilesDir, "dictation-ru-1.json").exists()) {
            fill(button(getString(R.string.original_run)) {
                startActivity(Intent(this@DictationTestActivity, DictationTestActivity::class.java)
                    .putExtra(ORIGINAL, true))
            })
        }
        if (count > 0) fill(button(getString(R.string.practice_reset), ButtonStyle.TEXT) {
            AlertDialog.Builder(this@DictationTestActivity).setMessage(if (original) R.string.practice_confirm else R.string.audio_reset)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.practice_reset) { _, _ -> refresh { if (original) session.reset() else recordings.reset() } }.show()
        })
        post { (parent as? android.widget.ScrollView)?.scrollTo(0, 0) }
    }

    private fun record(number: Int) {
        startActivityForResult(Intent(this, OfflineVoiceActivity::class.java)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru")
            .putExtra(CORPUS_NUMBER, if (original) 0 else number)
            .putExtra(TEST_PROMPT, prompts[number - 1].phrase), number)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        if (requestCode == EXPORT) {
            val uri = data?.data ?: return
            content.removeAllViews()
            content.fill(label(getString(R.string.audio_exporting), SIZE_BODY))
            worker.execute {
                val exported = runCatching {
                    checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { recordings.export(it) }
                }
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        message(getString(if (exported.isSuccess) R.string.audio_saved else R.string.log_share_failed))
                        refresh()
                    }
                }
            }
            return
        }
        if (requestCode !in 1..prompts.size) return
        if (!original) {
            refresh()
            return
        }
        val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
        if (text.isBlank()) return
        val now = ZonedDateTime.now()
        val prefs = Preferences(this)
        refresh {
            val result = prompts[requestCode - 1].evaluate(text, now, prefs.defaultTime, prefs.waking, prefs.voicePause)
            session.save(requestCode, result)
        }
    }

    private fun replay(attempts: org.json.JSONArray) {
        val token = ++generation
        val total = attempts.length()
        val progress = label(getString(R.string.replay_progress, 0, total), SIZE_BODY, ACCENT, true)
        content.removeAllViews()
        content.keepScreenOn = true
        content.fill(progress)
        content.fill(button(getString(R.string.cancel)) {
            content.keepScreenOn = false
            refresh()
        })
        worker.execute {
            val result = runCatching {
                val report = ReplayReport(prompts)
                for (i in 0 until total) {
                    if (token != generation) return@execute
                    val row = attempts.getJSONObject(i)
                    val pcm = recordings.readSamples(row.getString("audio"))
                    val (first, review) = TinyEngine.replay(applicationContext, pcm) { token != generation }
                    report.add(row, first, review)
                    runOnUiThread {
                        if (token == generation) progress.text = getString(R.string.replay_progress, i + 1, total)
                    }
                }
                report
            }
            runOnUiThread {
                if (token != generation || isFinishing || isDestroyed) return@runOnUiThread
                content.keepScreenOn = false
                content.removeAllViews()
                result.onSuccess { report ->
                    content.fill(label(getString(R.string.replay_result, report.correct, report.count, report.exact),
                        SIZE_BODY, INK, true))
                    content.fill(button(getString(R.string.practice_share)) { share(report) })
                }.onFailure {
                    content.fill(label(getString(R.string.practice_failure), SIZE_BODY, ALERT))
                }
                content.fill(button(getString(R.string.back)) { refresh() })
            }
        }
    }

    private fun share(report: ReplayReport? = null) {
        worker.execute {
            val result = runCatching {
                val dir = File(cacheDir, "shared-diagnostics").apply { mkdirs() }
                val file = File.createTempFile("Unforget-dictation-", ".json", dir)
                file.writeText((report?.json() ?: if (original) session.snapshot() else recordings.snapshot()).toString(2))
                val uri = FileProvider.getUriForFile(this, "${packageName}.diagnostics", file)
                Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri("Unforget", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            runOnUiThread {
                if (!isDestroyed && !isFinishing) runCatching {
                    startActivity(Intent.createChooser(result.getOrThrow(), getString(R.string.practice_share)))
                }.onFailure { message(getString(R.string.log_share_failed)) }
            }
        }
    }

    companion object {
        private const val ORIGINAL = "originalRun"
        private const val EXPORT = 900
        const val CORPUS_NUMBER = "corpusNumber"
        const val TEST_PROMPT = "testPrompt"
        private val worker = Executors.newSingleThreadExecutor()
    }
}
