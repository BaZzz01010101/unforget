package io.github.bazzz01010101.unforget

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import java.time.Instant

class QuickTimersActivity : LocalizedActivity() {
    private val preferences by lazy { Preferences(this) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        draw()
    }

    private fun draw() {
        val options = column().apply { setPadding(0, 0, 0, dp(8)) }
        TimerScale.defaults.indices.forEach { index ->
            val minutes = preferences.preset(index)
            val duration = formats.duration(minutes.toLong())
            if (index > 0) options.addDivider(inset = 24)
            options.fill(row().apply {
                minimumHeight = dp(56)
                setPadding(dp(24), 0, dp(8), 0)
                background = listPress()
                setOnClickListener { startTimer(minutes) }
                weight(label(duration, SIZE_LARGE, INK))
                addView(iconButton(R.drawable.ic_edit, getString(R.string.edit_preset, duration), MUTED, onDark = false) {
                    showDurationPicker(getString(R.string.timer_duration), minutes, getString(R.string.save)) {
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
            weight(label(getString(R.string.custom_time_option), SIZE_LARGE, ACCENT, medium = true))
            setOnClickListener { showDurationPicker(getString(R.string.custom_time), 15, getString(R.string.start), action = ::startTimer) }
        })
        popup(column().apply {
            fill(popupTitle(getString(R.string.widget_timer)))
            addView(scroll(options), LinearLayout.LayoutParams(-1, -2, 1f))
        })
    }

    private fun startTimer(minutes: Int) {
        val end = Instant.now().plusSeconds(minutes * 60L).toEpochMilli()
        ReminderStore(this).insert(getString(R.string.timer_title, formats.duration(minutes.toLong())), end, end, timer = true, generatedTimerMinutes = minutes)
        ReminderAlarms(this).scheduleNext()
        message(getString(R.string.timer_started, formats.duration(minutes.toLong())))
        finish()
    }
}
