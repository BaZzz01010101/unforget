package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class SettingsActivity : Activity() {
    private val preferences by lazy { Preferences(this) }
    private val store by lazy { ReminderStore(this) }
    private val deliveryRows = mutableListOf<ListLine>()
    private val retentionRows = mutableMapOf<EventList, ListLine>()
    private lateinit var melody: ListLine
    private lateinit var repeat: ListLine
    private lateinit var firstSnooze: ListLine
    private lateinit var secondSnooze: ListLine
    private lateinit var dictation: ListLine
    private lateinit var resetDictation: View
    private lateinit var driveBackup: ListLine
    private lateinit var waking: ListLine

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        deliveryOptions().forEachIndexed { index, option ->
            deliveryRows += line(option.label, option.status) { openDeliveryOption(deliveryOptions()[index]) }
        }
        for (list in listOf(EventList.COMPLETED, EventList.TRASH)) {
            retentionRows[list] = line(list.label, "") { chooseRetention(list) }
        }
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
        driveBackup = line("Google Диск", "") { explainDriveBackup() }
        waking = line("Время бодрствования", "") { chooseWaking() }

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
                fill(switchLine("Вибрация", preferences.vibration) { preferences.vibration = it; refresh() })
            })
            fill(sectionHeader("Повтор"))
            fill(group { fill(repeat.view) })
            fill(sectionHeader("Уведомление"))
            fill(group {
                for (delivery in deliveryRows) {
                    fill(delivery.view)
                    addDivider(inset = 16)
                }
                fill(firstSnooze.view)
                addDivider(inset = 16)
                fill(secondSnooze.view)
            })
            fill(sectionHeader("Диктовка"))
            fill(group { fill(dictation.view) })
            fill(sectionHeader("Повторы в течение дня"))
            fill(group { fill(waking.view) })
            fill(sectionHeader("Срок хранения"))
            fill(group {
                fill(retentionRows.getValue(EventList.COMPLETED).view)
                addDivider(inset = 16)
                fill(retentionRows.getValue(EventList.TRASH).view)
            })
            fill(sectionHeader("Резервная копия"))
            fill(group {
                fill(driveBackup.view)
            })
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
        refresh()
    }

    private fun refresh() {
        deliveryOptions().forEachIndexed { index, option ->
            deliveryRows[index].value = option.status
            deliveryRows[index].valueColor(if (option.allowed) MUTED else ALERT)
        }
        retentionRows.forEach { (list, row) -> row.value = retentionLabel(store.retention(list)) }
        melody.value = ringtoneTitle()
        melody.view.available(preferences.sound)
        repeat.value = "Через ${Formats.duration(preferences.repeatMinutes.toLong())}"
        firstSnooze.value = "+${Formats.duration(preferences.firstSnooze.toLong())}"
        secondSnooze.value = "+${Formats.duration(preferences.secondSnooze.toLong())}"
        waking.value = preferences.waking.label
        val time = preferences.defaultTime
        dictation.value = time?.format(CLOCK) ?: "Не подставлять"
        resetDictation.visibility = if (time == null) View.GONE else View.VISIBLE
        val backedUp = BackupStatus(this).lastBackupAt
        driveBackup.value = if (backedUp == 0L) "Автоматически · копии ещё не было"
            else "Автоматически · ${Formats.dateTime(backedUp)}"
    }

    private fun explainDriveBackup() {
        AlertDialog.Builder(this).setTitle("Копия на Google Диске")
            .setMessage("Android сам сохраняет события, списки и настройки Unforget примерно раз в сутки, " +
                "когда телефон заряжается и подключён к Wi-Fi. Копия лежит в скрытой папке приложения " +
                "на Google Диске: среди ваших файлов её не видно, и место на Диске она не занимает.\n\n" +
                "После переустановки Unforget с тем же аккаунтом Google события вернутся сами.\n\n" +
                "Нужно, чтобы в настройках Android было включено резервное копирование Google. " +
                "Там же можно запустить копирование вручную: после этого здесь появится время копии.\n\n" +
                "Отдельный файл с событиями можно сохранить в меню на главном экране: Экспорт.")
            .setNegativeButton("Закрыть", null)
            .setPositiveButton("Настройки Android") { _, _ -> openBackupSettings() }
            .show()
    }

    /**
     * Phones keep backup in different places, and some keep Google's screen closed to other apps:
     * the system's backup screen first, then Google's, then the settings themselves with directions.
     */
    private fun openBackupSettings() {
        val screens = listOf(Intent("com.android.settings.BACKUP_SETTINGS"),
            Intent("com.google.android.gms.backup.ACTION_BACKUP_SETTINGS"), Intent(Settings.ACTION_SETTINGS))
        for (screen in screens) {
            val opened = try {
                startActivity(screen)
                true
            } catch (_: ActivityNotFoundException) {
                false
            } catch (_: SecurityException) {
                false
            }
            if (opened) {
                if (screen.action == Settings.ACTION_SETTINGS) message("Найдите в настройках «Резервное копирование»")
                return
            }
        }
        message("Найдите в настройках Android «Резервное копирование»")
    }

    private fun retentionLabel(days: Int) = when (days) {
        0 -> "Хранить всегда"
        365 -> "1 год"
        else -> "$days дней"
    }

    private fun chooseRetention(list: EventList) {
        val options = ReminderStore.RETENTION_DAYS
        AlertDialog.Builder(this).setTitle(list.label)
            .setSingleChoiceItems(options.map(::retentionLabel).toTypedArray(), options.indexOf(store.retention(list))) { dialog, index ->
                dialog.dismiss()
                val days = options[index]
                val affected = store.all(list).count { (it.expiresAt(days) ?: Long.MAX_VALUE) <= System.currentTimeMillis() }
                fun applyRetention() {
                    store.setRetention(list, days)
                    ReminderAlarms(this).refreshArchiveExpiry()
                    refresh()
                }
                if (affected == 0) applyRetention()
                else AlertDialog.Builder(this).setTitle("Сократить срок хранения?")
                    .setMessage("События за пределами нового срока будут удалены: $affected.")
                    .setNegativeButton("Отмена", null).setPositiveButton("Удалить") { _, _ -> applyRetention() }.show()
            }.show()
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

    /** The hours repeats within a day run in unless their own hours are set. */
    private fun chooseWaking() {
        val slider = HoursSlider(this, preferences.waking, waking = null)
        val reset = button("Вернуть ${DayWindow.WAKING.label}", ButtonStyle.TEXT) { slider.set(DayWindow.WAKING) }
        reset.available(slider.window != DayWindow.WAKING)
        slider.onChange = { reset.available(it != DayWindow.WAKING) }
        val content = column().apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            fill(label("Повторы по часам и минутам идут в эти часы, если в голосовой команде или в повторе не указано другое.",
                SIZE_BODY, MUTED))
            addView(slider, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            addView(reset, LinearLayout.LayoutParams(-2, -2).apply { marginStart = -dp(12) })
        }
        val dialog = AlertDialog.Builder(this).setTitle("Время бодрствования").setView(content)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сохранить") { _, _ ->
                preferences.waking = slider.window
                refresh()
            }.show()
        sizePopup(dialog)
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
        if (resultCode != RESULT_OK) return
        if (requestCode == RINGTONE) {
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
