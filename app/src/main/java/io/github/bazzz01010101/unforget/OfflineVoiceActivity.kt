package io.github.bazzz01010101.unforget

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class OfflineVoiceActivity : LocalizedActivity() {
    private var job: VoiceJob? = null
    private lateinit var wave: VoiceWave
    private var hasWords = false
    private lateinit var words: TextView
    private lateinit var done: View
    private lateinit var fallback: Button
    private var resumed = false
    private var requested = false
    private var failed = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prompt = intent.getStringExtra(DictationTestActivity.TEST_PROMPT)
        wave = VoiceWave(this)
        words = label(getString(R.string.mic_starting), SIZE_LARGE, MUTED, medium = true).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            minLines = 3
            breakStrategy = android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fallback = button(getString(R.string.use_system_voice), ButtonStyle.FILLED) {
            setResult(RETRY_SYSTEM)
            finish()
        }.apply { visibility = View.GONE }
        val panel = column().apply {
            background = surface(SURFACE, 24)
            setPadding(dp(20), dp(24), dp(20), dp(44))
            if (prompt != null) {
                fill(label(prompt, SIZE_TITLE, INK, true))
                gap(12)
            }
            addView(wave, LinearLayout.LayoutParams(-1, dp(68)))
            gap(12)
            addView(scroll(words).apply {
                isVerticalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                words.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    scrollTo(0, words.height)
                }
            }, LinearLayout.LayoutParams(-1, words.lineHeight * 3))
            fill(fallback)
        }
        done = iconButton(R.drawable.ic_check, getString(R.string.done), WAVE_COLOR, onDark = false) {
            job?.stop()
        }.apply {
            background = ripple(surface(SURFACE, 30, WAVE_COLOR, 3), null)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setPadding(dp(13), dp(13), dp(13), dp(13))
            available(false)
        }
        val content = column().apply {
            fill(panel)
            addView(done, LinearLayout.LayoutParams(dp(60), dp(60)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = -dp(30)
            })
        }
        setContentView(scroll(content))
        val maxWidth = dp(if (prompt == null) 292 else 520)
        window.setLayout(minOf(windowManager.currentWindowMetrics.bounds.width() - dp(32), maxWidth),
            WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun showPartial(text: String) {
        if (text.isBlank()) return
        if (!hasWords) {
            hasWords = true
            words.setTextColor(INK)
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                words.alpha = 0.45f
                words.animate().alpha(1f).setDuration(120).start()
            }
        }
        words.text = text.takeLast(170)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        startIfReady()
    }

    private fun startIfReady() {
        if (!resumed || job != null || failed || isFinishing) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (!requested) {
                requested = true
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            }
            return
        }
        val language = intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)?.substringBefore('-') ?: "en"
        val number = intent.getIntExtra(DictationTestActivity.CORPUS_NUMBER, 0)
        val clip = if (number > 0) SpeechClip() else null
        val prefs = Preferences(this)
        val pause = prefs.voicePause
        job = VoiceJob(applicationContext, pause, clip,
            ready = { ui {
                words.setText(R.string.voice_listening)
                done.available(true)
                VoiceCue.play(prefs.voiceCue, prefs.cueVolume)
            } },
            level = { value -> ui { wave.level(value) } },
            partial = { text -> ui { showPartial(text) } },
            finishing = { ui {
                wave.finish()
                if (!hasWords) words.setText(R.string.voice_finalizing)
                done.available(false)
            } },
            complete = { text ->
                // The engine invokes this callback off the UI thread after draining the microphone.
                if (clip != null) {
                    val saved = runCatching {
                        val prompts = applicationContext.testPrompts(false)
                        val result = prompts[number - 1].evaluate(text, java.time.ZonedDateTime.now(),
                            prefs.defaultTime, prefs.waking, pause)
                        applicationContext.corpus(prompts.size).save(number, result, clip)
                    }
                    ui {
                        if (saved.isFailure) showError(R.string.practice_failure)
                        else { setResult(RESULT_OK); finish() }
                    }
                } else ui {
                    if (text.isBlank()) showError(R.string.no_voice)
                    else {
                        setResult(RESULT_OK, Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(text)))
                        finish()
                    }
                }
            },
            failed = { ui { showError(R.string.voice_error) } }
        ).also { it.start(language) }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 1) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startIfReady()
        else showError(R.string.mic_denied)
    }

    private fun ui(action: () -> Unit) = runOnUiThread {
        if (!isFinishing && !isDestroyed && !failed) action()
    }

    private fun showError(message: Int) {
        failed = true
        wave.visibility = View.GONE
        words.setTextColor(ALERT)
        words.setText(message)
        done.visibility = View.GONE
        if (!intent.hasExtra(DictationTestActivity.TEST_PROMPT)) {
            fallback.visibility = View.VISIBLE
        } else {
            fallback.setText(android.R.string.ok)
            fallback.setOnClickListener { finish() }
            fallback.visibility = View.VISIBLE
        }
    }

    override fun onPause() {
        resumed = false
        job?.cancel()
        if (job != null && !isFinishing) finish()
        super.onPause()
    }

    companion object { const val RETRY_SYSTEM = RESULT_FIRST_USER }
}
