package io.github.bazzz01010101.unforget

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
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
                setPadding(dp(12), dp(8), dp(12), dp(9))
                TimerScale.defaults.indices.forEach { index ->
                    val minutes = preferences.preset(index)
                    fill(row().apply {
                        weight(button(Formats.duration(minutes.toLong())) { startTimer(minutes) })
                        addView(button("✎") {
                            numberDialog("Длительность пресета в минутах", minutes, 1..720) {
                                preferences.savePreset(index, it)
                                draw()
                            }
                        }.apply { contentDescription = "Изменить пресет ${Formats.duration(minutes.toLong())}" })
                    })
                }
                fill(button("Своё время", true) {
                    showDurationPicker("Своё время", 15, "Запустить", ::startTimer)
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
        sendBroadcast(android.content.Intent(ACTION_REFRESH).setPackage(packageName))
        message("Таймер запущен · ${Formats.duration(minutes.toLong())}")
        finish()
    }
}
