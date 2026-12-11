package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class SettingsActivity : Activity() {
    private val preferences by lazy { Preferences(this) }
    private lateinit var delivery: ListLine
    private lateinit var melody: ListLine
    private lateinit var repeat: ListLine
    private lateinit var firstSnooze: ListLine
    private lateinit var secondSnooze: ListLine
    private lateinit var dictation: ListLine
    private lateinit var resetDictation: View

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        delivery = line("Доставка напоминаний", "") { showDeliverySettings() }
        melody = line("Мелодия", "") { chooseSound() }
        repeat = line("Повтор, если нет ответа", "") {
            numberDialog("Повтор через сколько минут?", preferences.repeatMinutes, 1..720) {
                preferences.repeatMinutes = it
                refresh()
            }
        }
        firstSnooze = line("Первая кнопка отсрочки", "") {
            numberDialog("Первая кнопка, минут", preferences.firstSnooze, 1..720) {
                preferences.firstSnooze = it
                refresh()
            }
        }
        secondSnooze = line("Вторая кнопка отсрочки", "") {
            numberDialog("Вторая кнопка, минут", preferences.secondSnooze, 1..720) {
                preferences.secondSnooze = it
                refresh()
            }
        }
        dictation = line("Время, если час не назван", "") { chooseDefaultTime() }
        resetDictation = iconButton(R.drawable.ic_close, "Не подставлять время", MUTED, onDark = false) {
            preferences.defaultTime = null
            refresh()
        }
        dictation.view.addView(resetDictation)

        val content = column().apply {
            setPadding(dp(16), dp(4), dp(16), dp(24))
            fill(sectionHeader("Сигнал"))
            fill(group {
                fill(switchLine("Звук", preferences.sound) {
                    preferences.sound = it
                    refresh()
                })
                addDivider(inset = 16)
                fill(melody.view)
                addDivider(inset = 16)
                fill(switchLine("Вибрация", preferences.vibration) { preferences.vibration = it })
            })
            fill(sectionHeader("Повтор"))
            fill(group { fill(repeat.view) })
            fill(sectionHeader("Уведомление"))
            fill(group {
                fill(delivery.view)
                addDivider(inset = 16)
                fill(firstSnooze.view)
                addDivider(inset = 16)
                fill(secondSnooze.view)
            })
            fill(sectionHeader("Диктовка"))
            fill(group { fill(dictation.view) })
        }
        page(column().apply {
            setBackgroundColor(BG)
            fill(toolbar("Настройки", iconButton(R.drawable.ic_back, "Назад") { finish() }))
            addView(scroll(content), LinearLayout.LayoutParams(-1, 0, 1f))
        })
        refresh()
    }

    override fun onResume() {
        super.onResume()
        delivery.value = missingDelivery().takeIf { it.isNotEmpty() }?.joinToString() ?: "Всё включено"
    }

    private fun refresh() {
        melody.value = ringtoneTitle()
        melody.view.available(preferences.sound)
        repeat.value = "Через ${Formats.duration(preferences.repeatMinutes.toLong())}"
        firstSnooze.value = "+${Formats.duration(preferences.firstSnooze.toLong())}"
        secondSnooze.value = "+${Formats.duration(preferences.secondSnooze.toLong())}"
        val time = preferences.defaultTime
        dictation.value = time?.format(CLOCK) ?: "Не подставлять"
        resetDictation.visibility = if (time == null) View.GONE else View.VISIBLE
    }

    private fun selectedSound(): Uri =
        preferences.ringtone?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

    private fun ringtoneTitle(): String =
        runCatching { RingtoneManager.getRingtone(this, selectedSound())?.getTitle(this) }.getOrNull() ?: "По умолчанию"

    private fun chooseDefaultTime() {
        val time = preferences.defaultTime ?: LocalTime.NOON
        TimePickerDialog(this, { _, hour, minute ->
            preferences.defaultTime = LocalTime.of(hour, minute)
            refresh()
        }, time.hour, time.minute, true).show()
    }

    private fun chooseSound() {
        val picker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, selectedSound())
        try {
            startActivityForResult(picker, RINGTONE)
        } catch (_: ActivityNotFoundException) {
            message("Выбор звука недоступен на этом устройстве")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RINGTONE && resultCode == RESULT_OK) {
            @Suppress("DEPRECATION") // The typed overload needs API 33.
            val picked: Uri? = data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            preferences.ringtone = picked?.toString()
            refresh()
        }
    }

    companion object {
        private const val RINGTONE = 1
        private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
    }
}
