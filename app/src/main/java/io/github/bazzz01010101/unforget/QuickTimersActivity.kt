package io.github.bazzz01010101.unforget

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.view.WindowManager
import java.time.Instant

class QuickTimersActivity : Activity() {
    private val preferences by lazy { Preferences(this) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        draw()
    }

    private fun draw() {
        val root = column().apply {
            fill(toolbar("Быстрый таймер"))
            val options = column().apply {
                setBackgroundColor(WHITE)
                TimerScale.defaults.indices.forEach { index ->
                    val minutes = preferences.preset(index)
                    val duration = Formats.duration(minutes.toLong())
                    fill(row().apply {
                        weight(label(duration, 17f).apply {
                            minHeight = dp(48)
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(18), 0, dp(8), 0)
                            background = ripple(WHITE)
                            setOnClickListener { startTimer(minutes) }
                        })
                        addView(toolbarAction(R.drawable.ic_edit, "Изменить пресет $duration") {
                            numberDialog("Длительность пресета в минутах", minutes, 1..720) {
                                preferences.savePreset(index, it)
                                draw()
                            }
                        }.apply {
                            setColorFilter(MUTED)
                            background = ripple(WHITE)
                        }, LinearLayout.LayoutParams(dp(48), dp(48)))
                    })
                    addView(android.view.View(this@QuickTimersActivity).apply {
                        setBackgroundColor(0xffe6e3dd.toInt())
                    }, LinearLayout.LayoutParams(-1, dp(1)))
                }
                fill(label("Своё время", 16f, ACCENT, true).apply {
                    minHeight = dp(50)
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(18), 0, dp(16), 0)
                    background = ripple(WHITE)
                    setOnClickListener { showDurationPicker("Своё время", 15, "Запустить", action = ::startTimer) }
                })
            }
            fill(scroll(options))
        }
        setContentView(root)
        window.setLayout(minOf(windowManager.currentWindowMetrics.bounds.width() - dp(22), dp(520)),
            WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun startTimer(minutes: Int) {
        val end = Instant.now().plusSeconds(minutes * 60L).toEpochMilli()
        val timer = ReminderStore(this).insert("Таймер · ${Formats.duration(minutes.toLong())}", end, end, timer = true)
        ReminderAlarms(this).schedule(timer)
        message("Таймер запущен · ${Formats.duration(minutes.toLong())}")
        finish()
    }
}
