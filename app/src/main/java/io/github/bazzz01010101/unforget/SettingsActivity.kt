package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.Switch
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class SettingsActivity : Activity() {
    private val preferences by lazy { Preferences(this) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        draw()
    }

    private fun draw() {
        val root = column().apply { setBackgroundColor(BG) }
        root.fill(toolbar("Настройки").apply { addView(button("Назад") { finish() }) })
        val content = column().apply { setPadding(dp(15), dp(14), dp(15), dp(18)) }
        content.fill(group("Звук и вибрация") {
            fill(toggle("Звук", preferences.sound) { preferences.sound = it })
            fill(toggle("Вибрация", preferences.vibration) { preferences.vibration = it })
            fill(button("Выбрать звук") { chooseSound() })
        })
        content.fill(group("Интервалы в уведомлении") {
            fill(button("Первая кнопка · ${preferences.firstSnooze} мин") {
                numberDialog("Первая кнопка в минутах", preferences.firstSnooze, 1..720) {
                    preferences.firstSnooze = it
                    draw()
                }
            })
            fill(button("Вторая кнопка · ${preferences.secondSnooze} мин") {
                numberDialog("Вторая кнопка в минутах", preferences.secondSnooze, 1..720) {
                    preferences.secondSnooze = it
                    draw()
                }
            })
        })
        content.fill(group("Повтор без ответа") {
            fill(button("Через ${preferences.repeatMinutes} мин") {
                numberDialog("Повтор через сколько минут?", preferences.repeatMinutes, 1..720) {
                    preferences.repeatMinutes = it
                    draw()
                }
            })
        })
        content.fill(group("Время при диктовке даты без часа") {
            val current = preferences.defaultTime
            val value = current?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: "Запрашивать время"
            fill(button(value) {
                val time = current ?: LocalTime.NOON
                TimePickerDialog(this@SettingsActivity, { _, hour, minute ->
                    preferences.defaultTime = LocalTime.of(hour, minute)
                    draw()
                }, time.hour, time.minute, true).show()
            })
            if (current != null) fill(button("Запрашивать время") { preferences.defaultTime = null; draw() })
        })
        root.addView(scroll(content), LinearLayout.LayoutParams(-1, 0, 1f))
        page(root)
    }

    private fun group(title: String, children: LinearLayout.() -> Unit) = column().apply {
        setPadding(dp(10), dp(9), dp(10), dp(15))
        fill(label(title, 16f, ACCENT, true))
        children()
    }

    private fun toggle(title: String, on: Boolean, change: (Boolean) -> Unit) = Switch(this).apply {
        text = title
        textSize = 16f
        isChecked = on
        minHeight = dp(48)
        setOnCheckedChangeListener { _, checked -> change(checked) }
    }

    private fun chooseSound() {
        val selection = preferences.ringtone?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val picker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, selection)
        try {
            startActivityForResult(picker, RINGTONE)
        } catch (_: ActivityNotFoundException) {
            message("Выбор звука недоступен на этом устройстве")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RINGTONE && resultCode == RESULT_OK) {
            val picked: Uri? = data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            preferences.ringtone = picked?.toString()
        }
    }

    companion object { private const val RINGTONE = 1 }
}
