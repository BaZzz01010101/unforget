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
import android.widget.TextView

class OfflineVoiceActivity : LocalizedActivity() {
    private var job: VoiceJob? = null
    private lateinit var status: TextView
    private lateinit var words: TextView
    private lateinit var done: View
    private lateinit var fallback: Button
    private var resumed = false
    private var requested = false
    private var failed = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        status = label(getString(R.string.mic_starting), SIZE_LARGE, ACCENT, medium = true).apply {
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            val mic = getDrawable(R.drawable.ic_voice)!!.mutate()
            mic.setBounds(0, 0, dp(40), dp(40))
            setCompoundDrawablesRelative(null, mic, null, null)
            compoundDrawableTintList = android.content.res.ColorStateList.valueOf(ACCENT)
            compoundDrawablePadding = dp(8)
        }
        words = label("", SIZE_BODY).apply {
            gravity = Gravity.CENTER
            minLines = 2
            maxLines = 4
            ellipsize = android.text.TextUtils.TruncateAt.START
        }
        val prompt = intent.getStringExtra(DictationTestActivity.TEST_PROMPT)
        popup(scroll(column().apply {
            setPadding(dp(20), dp(20), dp(20), dp(16))
            if (prompt != null) {
                fill(label(prompt, SIZE_TITLE, INK, true))
                gap(12)
            }
            fill(status)
            gap(10)
            fill(words)
            gap(12)
            done = iconButton(R.drawable.ic_check, getString(R.string.done)) { job?.stop() }.apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(dp(60), dp(60)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                background = ripple(android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(0xFF178456.toInt())
                }, null, onDark = true)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                setPadding(dp(13), dp(13), dp(13), dp(13))
                available(false)
            }
            addView(done)
            fallback = button(getString(R.string.use_system_voice), ButtonStyle.FILLED) {
                setResult(RETRY_SYSTEM)
                finish()
            }
            fallback.visibility = View.GONE
            fill(fallback)
        }), maxWidth = if (prompt == null) 320 else 520)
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
                status.setText(R.string.voice_listening)
                done.available(true)
                VoiceCue.play(prefs.voiceCue, prefs.cueVolume)
            } },
            partial = { text -> ui { words.text = text.takeLast(170) } },
            finishing = { ui { status.setText(R.string.voice_finalizing); done.available(false) } },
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
        status.setTextColor(ALERT)
        status.setText(message)
        words.text = ""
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
