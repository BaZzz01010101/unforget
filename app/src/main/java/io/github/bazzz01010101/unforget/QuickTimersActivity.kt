package io.github.bazzz01010101.unforget

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import java.time.Instant

class QuickTimersActivity : Activity() {
    private val preferences by lazy { Preferences(this) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        draw()
    }

    private fun draw() {
        val options = column().apply { setPadding(0, 0, 0, dp(8)) }
        TimerScale.defaults.indices.forEach { index ->
            val minutes = preferences.preset(index)
            val duration = Formats.duration(minutes.toLong())
            if (index > 0) options.addDivider(inset = 24)
            options.fill(row().apply {
                minimumHeight = dp(56)
                setPadding(dp(24), 0, dp(8), 0)
                background = listPress()
                setOnClickListener { startTimer(minutes) }
                weight(label(duration, SIZE_LARGE, INK))
                addView(iconButton(R.drawable.ic_edit, "Изменить пресет $duration", MUTED, onDark = false) {
                    showDurationPicker("Длительность таймера", minutes, "Сохранить", manualMinutes = true) {
                        preferences.savePreset(index, it)
                        draw()
                    }
                })
            })
        }
        options.addDivider()
        options.fill(row().apply {
            minimumHeight = dp(56)
            setPadding(dp(24), 0, dp(24), 0)
            background = listPress()
            weight(label("Своё время…", SIZE_LARGE, ACCENT, medium = true))
            setOnClickListener { showDurationPicker("Своё время", 15, "Запустить", action = ::startTimer) }
        })
        popup(column().apply {
            fill(popupTitle("Быстрый таймер"))
            addView(scroll(options), LinearLayout.LayoutParams(-1, -2, 1f))
        })
    }

    private fun startTimer(minutes: Int) {
        val end = Instant.now().plusSeconds(minutes * 60L).toEpochMilli()
        val timer = ReminderStore(this).insert("Таймер · ${Formats.duration(minutes.toLong())}", end, end, timer = true)
        ReminderAlarms(this).schedule(timer)
        message("Таймер запущен · ${Formats.duration(minutes.toLong())}")
        finish()
    }
}
