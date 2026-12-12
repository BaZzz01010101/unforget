package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class SettingsActivity : Activity() {
    private val preferences by lazy { Preferences(this) }
    private val store by lazy { ReminderStore(this) }
    private val deliveryRows = mutableListOf<ListLine>()
    private val retentionRows = mutableMapOf<EventList, ListLine>()
    private var pendingImport: Uri? = null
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
                addDivider(inset = 16)
                fill(line("Сохранить в файл", "Отдельная копия всех событий") { pickBackup(create = true) }.view)
                addDivider(inset = 16)
                fill(line("Восстановить из файла", "Заменить события на устройстве") { pickBackup(create = false) }.view)
            })
        }
        page(column().apply {
            setBackgroundColor(BG)
            fill(toolbar("Настройки", iconButton(R.drawable.ic_back, "Назад") { finish() }))
            addView(scroll(content), LinearLayout.LayoutParams(-1, 0, 1f))
        })
        refresh()
        state?.getString("pendingImport")?.let { readBackup(Uri.parse(it)) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("pendingImport", pendingImport?.toString())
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
                "Нужно, чтобы в настройках Android было включено резервное копирование Google.")
            .setNegativeButton("Закрыть", null)
            .setPositiveButton("Настройки Android") { _, _ -> openBackupSettings() }
            .show()
    }

    private fun openBackupSettings() {
        try {
            startActivity(Intent("com.google.android.gms.backup.ACTION_BACKUP_SETTINGS"))
        } catch (_: ActivityNotFoundException) {
            message("Откройте Настройки Android → Google → Резервное копирование")
        }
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

    private fun pickBackup(create: Boolean) {
        val action = if (create) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT
        val picker = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
        if (create) picker.putExtra(Intent.EXTRA_TITLE, "Unforget-${LocalDate.now()}.json")
        try {
            startActivityForResult(picker, if (create) EXPORT else IMPORT)
        } catch (_: ActivityNotFoundException) {
            message("Выбор файлов недоступен")
        }
    }

    private fun exportBackup(uri: Uri) {
        val snapshot = store.snapshot()
        val app = applicationContext
        Thread {
            val result = runCatching {
                val bytes = snapshot.encode().toByteArray(Charsets.UTF_8)
                require(bytes.size <= MAX_BACKUP_BYTES)
                requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            }
            runOnUiThread { app.message(if (result.isSuccess) "Копия сохранена" else "Не удалось записать копию") }
        }.start()
    }

    private fun readBackup(uri: Uri) {
        pendingImport = uri
        Thread {
            val parsed = runCatching {
                requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                    val buffer = ByteArray(8192)
                    val output = java.io.ByteArrayOutputStream()
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= MAX_BACKUP_BYTES)
                        output.write(buffer, 0, count)
                    }
                    EventBackup.decode(output.toString("UTF-8"))
                }
            }
            runOnUiThread {
                if (isDestroyed || isFinishing || uri != pendingImport) return@runOnUiThread
                val backup = parsed.getOrNull()
                if (backup == null) {
                    pendingImport = null
                    message("Не удалось прочитать копию Unforget")
                    return@runOnUiThread
                }
                val counts = EventList.entries.joinToString("\n") { list ->
                    "${list.label}: ${backup.events.count { it.list == list }}"
                }
                AlertDialog.Builder(this).setTitle("Заменить события из копии?")
                    .setMessage("$counts\n\nТекущие списки и сроки хранения будут заменены.")
                    .setNegativeButton("Отмена") { _, _ -> pendingImport = null }
                    .setOnCancelListener { pendingImport = null }
                    .setPositiveButton("Восстановить") { _, _ ->
                        pendingImport = null
                        ReminderAlarms(this).restoreBackup(backup)
                        refresh()
                        message("События восстановлены")
                    }.show()
            }
        }.start()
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
        if (requestCode == EXPORT || requestCode == IMPORT) {
            val uri = data?.data ?: return
            if (requestCode == EXPORT) exportBackup(uri) else readBackup(uri)
            return
        }
        if (requestCode == RINGTONE) {
            @Suppress("DEPRECATION") // The typed overload needs API 33.
            val picked: Uri? = data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            preferences.ringtone = picked?.toString()
            refresh()
        }
    }

    companion object {
        private const val RINGTONE = 1
        private const val EXPORT = 2
        private const val IMPORT = 3
        private const val MAX_BACKUP_BYTES = 16 * 1024 * 1024
        private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
    }
}
