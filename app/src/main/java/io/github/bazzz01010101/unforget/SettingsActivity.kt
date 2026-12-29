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
import java.time.LocalTime

class SettingsActivity : LocalizedActivity() {
    private val preferences by lazy { Preferences(this) }
    private val store by lazy { ReminderStore(this) }
    private val deliveryRows = mutableListOf<ListLine>()
    private val retentionRows = mutableMapOf<EventList, ListLine>()
    private lateinit var melody: ListLine
    private lateinit var repeat: ListLine
    private lateinit var firstSnooze: ListLine
    private lateinit var secondSnooze: ListLine
    private lateinit var engine: ListLine
    private lateinit var pause: ListLine
    private lateinit var startSound: ListLine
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
            retentionRows[list] = line(getString(list.label), "") { chooseRetention(list) }
        }
        melody = line(getString(R.string.ringtone), "") { chooseSound() }
        repeat = line(getString(R.string.unanswered), "") {
            numberDialog(getString(R.string.retry_minutes), preferences.repeatMinutes, 1..720) {
                preferences.repeatMinutes = it
                refresh()
            }
        }
        firstSnooze = line(getString(R.string.first_action), "") {
            numberDialog(getString(R.string.first_minutes), preferences.firstSnooze, 1..720) {
                preferences.firstSnooze = it
                refresh()
            }
        }
        secondSnooze = line(getString(R.string.second_action), "") {
            numberDialog(getString(R.string.second_minutes), preferences.secondSnooze, 1..720) {
                preferences.secondSnooze = it
                refresh()
            }
        }
        dictation = line(getString(R.string.default_time), "") { chooseDefaultTime() }
        resetDictation = iconButton(R.drawable.ic_close, getString(R.string.clear_time), MUTED, onDark = false) {
            preferences.defaultTime = null
            refresh()
        }
        dictation.view.addView(resetDictation)
        driveBackup = line(getString(R.string.backup_methods), "") { startActivity(Intent(this, DriveActivity::class.java)) }
        waking = line(getString(R.string.waking), "") { chooseWaking() }

        val content = column().apply {
            setPadding(dp(12), 0, dp(12), dp(24))
            gap(12)
            fill(settingsCard(R.string.alert) {
                fill(switchLine(getString(R.string.sound), preferences.sound) {
                    preferences.sound = it
                    refresh()
                })
                addDivider(inset = 16)
                fill(melody.view)
                addDivider(inset = 16)
                fill(switchLine(getString(R.string.vibration), preferences.vibration) { preferences.vibration = it; refresh() })
            })
            gap(12)
            fill(settingsCard(R.string.repeat_section) { fill(repeat.view) })
            gap(12)
            fill(settingsCard(R.string.notification) {
                for (delivery in deliveryRows) {
                    fill(delivery.view)
                    addDivider(inset = 16)
                }
                fill(firstSnooze.view)
                addDivider(inset = 16)
                fill(secondSnooze.view)
            })
            gap(12)
            fill(settingsCard(R.string.appearance) {
                fill(switchLine(getString(R.string.dark_theme), preferences.darkTheme) {
                    preferences.darkTheme = it
                    recreate()
                })
            })
            gap(12)
            fill(settingsCard(R.string.language) {
                fill(languageRow(false).view)
                addDivider(inset = 16)
                fill(languageRow(true).view)
            })
            gap(12)
            fill(settingsCard(R.string.dictation) {
                val title = getString(R.string.voice_engine)
                engine = line(title, "") {
                    val options = arrayOf(getString(R.string.offline_voice), getString(R.string.system_voice))
                    AlertDialog.Builder(this@SettingsActivity).setTitle(title)
                        .setSingleChoiceItems(options, if (preferences.offlineVoice) 0 else 1) { dialog, index ->
                            preferences.offlineVoice = index == 0
                            dialog.dismiss()
                            refreshVoice()
                        }.show()
                }
                fill(engine.view)
                addDivider(inset = 16)
                pause = line(getString(R.string.voice_pause), "") { choosePause() }
                fill(pause.view)
                addDivider(inset = 16)
                startSound = line(getString(R.string.voice_cue), "") { chooseVoiceCue() }
                fill(startSound.view)
                addDivider(inset = 16)
                fill(dictation.view)
            })
            gap(12)
            fill(settingsCard(R.string.intraday) { fill(waking.view) })
            gap(12)
            fill(settingsCard(R.string.retention) {
                fill(retentionRows.getValue(EventList.COMPLETED).view)
                addDivider(inset = 16)
                fill(retentionRows.getValue(EventList.TRASH).view)
            })
            gap(12)
            fill(settingsCard(R.string.widgets) {
                fill(switchLine(getString(R.string.dark_icons), preferences.darkIcons) {
                    preferences.darkIcons = it
                    refreshWidgets()
                })
            })
            gap(12)
            fill(settingsCard(R.string.backup) {
                fill(driveBackup.view)
            })
            gap(12)
            fill(settingsCard(R.string.diagnostics) {
                fill(line(getString(R.string.practice), getString(R.string.practice_summary)) {
                    startActivity(Intent(this@SettingsActivity, DictationTestActivity::class.java))
                }.view)
                addDivider()
                fill(line(getString(R.string.share_log), getString(R.string.log_summary)) {
                    DeliveryLog.share(this@SettingsActivity)
                }.view)
            })
        }
        page(column().apply {
            setBackgroundColor(BG)
            fill(toolbar(getString(R.string.settings), iconButton(R.drawable.ic_back, getString(R.string.back)) { finish() }))
            addView(scroll(content).apply { id = R.id.settings_scroll }, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun languageRow(speech: Boolean): ListLine {
        val languages = AppLanguages(this)
        val title = getString(if (speech) R.string.speech_language else R.string.app_language)
        val tags = listOf("", "en", "ru")
        val names = arrayOf(getString(if (speech) R.string.follow_app else R.string.follow_system),
            java.util.Locale.ENGLISH.displayNameInOwnLanguage(), java.util.Locale.forLanguageTag("ru").displayNameInOwnLanguage())
        val selected = tags.indexOf(if (speech) languages.dictation else languages.selection).coerceAtLeast(0)
        return line(title, names[selected]) {
            AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(names, selected) { dialog, index ->
                dialog.dismiss()
                if (index != selected) {
                    if (speech) languages.dictation = tags[index] else languages.selection = tags[index]
                    if (!speech) applicationContext.refreshLanguage()
                    if (speech || android.os.Build.VERSION.SDK_INT < 33 || languages.locale == resources.configuration.locales[0])
                        recreate()
                }
            }.show()
        }
    }

    private fun java.util.Locale.displayNameInOwnLanguage() =
        getDisplayLanguage(this).replaceFirstChar { it.titlecase(this) }

    private fun refresh() {
        deliveryOptions().forEachIndexed { index, option ->
            deliveryRows[index].value = option.status
            deliveryRows[index].valueColor(if (option.allowed) MUTED else ALERT)
        }
        retentionRows.forEach { (list, row) -> row.value = retentionLabel(store.retention(list)) }
        melody.value = ringtoneTitle()
        melody.view.available(preferences.sound)
        refreshVoice()
        repeat.value = getString(R.string.after_duration, formats.duration(preferences.repeatMinutes.toLong()))
        firstSnooze.value = "+${formats.duration(preferences.firstSnooze.toLong())}"
        secondSnooze.value = "+${formats.duration(preferences.secondSnooze.toLong())}"
        waking.value = formats.window(preferences.waking)
        val time = preferences.defaultTime
        dictation.value = time?.format(formats.clock) ?: getString(R.string.no_default)
        resetDictation.visibility = if (time == null) View.GONE else View.VISIBLE
        driveBackup.value = getString(R.string.drive_summary, DriveBackup(this).status(this))
    }

    private fun refreshVoice() {
        val offline = preferences.offlineVoice
        engine.value = getString(if (offline) R.string.offline_voice else R.string.system_voice)
        pause.value = getString(R.string.pause_seconds, preferences.voicePause / 1000f)
        pause.view.available(offline)
        val cue = resources.getStringArray(R.array.voice_cues)[preferences.voiceCue]
        startSound.value = if (preferences.voiceCue == 0) cue else getString(R.string.cue_level, cue, preferences.cueVolume)
        startSound.view.available(offline)
    }

    private fun choosePause() {
        val pauses = listOf(1500, 2500, 4000)
        val choices = pauses.map { getString(R.string.pause_seconds, it / 1000f) }.toTypedArray()
        AlertDialog.Builder(this).setTitle(R.string.voice_pause)
            .setSingleChoiceItems(choices, pauses.indexOf(preferences.voicePause)) { dialog, index ->
                preferences.voicePause = pauses[index]
                dialog.dismiss()
                refreshVoice()
            }.show()
    }

    private fun chooseVoiceCue() {
        var cue = preferences.voiceCue
        val title = label("", SIZE_BODY)
        val slider = android.widget.SeekBar(this).apply {
            max = 100
            progress = preferences.cueVolume
            contentDescription = getString(R.string.cue_volume)
            minHeight = dp(48)
        }
        fun refreshVolume() {
            title.text = getString(R.string.cue_level, getString(R.string.cue_volume), slider.progress)
            slider.isEnabled = cue != 0
        }
        refreshVolume()
        slider.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(view: android.widget.SeekBar, progress: Int, user: Boolean) = refreshVolume()
            override fun onStartTrackingTouch(view: android.widget.SeekBar) {}
            override fun onStopTrackingTouch(view: android.widget.SeekBar) = VoiceCue.play(cue, view.progress)
        })
        AlertDialog.Builder(this).setTitle(R.string.voice_cue)
            .setSingleChoiceItems(R.array.voice_cues, cue) { _, index ->
                cue = index
                refreshVolume()
                VoiceCue.play(cue, slider.progress)
            }
            .setView(column().apply {
                setPadding(dp(24), dp(12), dp(24), 0)
                fill(title)
                fill(slider)
            })
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.done) { _, _ ->
                preferences.setVoiceCue(cue, slider.progress)
                refreshVoice()
            }.show()
    }

    private fun retentionLabel(days: Int) = when (days) {
        0 -> getString(R.string.forever)
        365 -> getString(R.string.one_year)
        else -> resources.getQuantityString(R.plurals.days, days, days)
    }

    private fun chooseRetention(list: EventList) {
        val options = ReminderStore.RETENTION_DAYS
        AlertDialog.Builder(this).setTitle(getString(list.label))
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
                else AlertDialog.Builder(this).setTitle(getString(R.string.shorten))
                    .setMessage(getString(R.string.remove_older, affected))
                    .setNegativeButton(getString(R.string.cancel), null).setPositiveButton(getString(R.string.delete)) { _, _ -> applyRetention() }.show()
            }.show()
    }

    private fun selectedSound(): Uri =
        preferences.ringtone?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)

    private fun ringtoneTitle(): String =
        runCatching { RingtoneManager.getRingtone(this, selectedSound())?.getTitle(this) }.getOrNull() ?: getString(R.string.default_sound)

    private fun chooseDefaultTime() {
        val time = preferences.defaultTime ?: LocalTime.NOON
        TimePickerDialog(this, { _, hour, minute ->
            preferences.defaultTime = LocalTime.of(hour, minute)
            refresh()
        }, time.hour, time.minute, android.text.format.DateFormat.is24HourFormat(this)).show()
    }

    /** The hours repeats within a day run in unless their own hours are set. */
    private fun chooseWaking() {
        val slider = HoursSlider(this, preferences.waking, waking = null)
        val reset = button(getString(R.string.reset_waking, formats.window(DayWindow.WAKING)), ButtonStyle.TEXT) { slider.set(DayWindow.WAKING) }
        reset.available(slider.window != DayWindow.WAKING)
        slider.onChange = { reset.available(it != DayWindow.WAKING) }
        val content = column().apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            fill(label(getString(R.string.waking_hint),
                SIZE_BODY, MUTED))
            addView(slider, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            addView(reset, LinearLayout.LayoutParams(-2, -2).apply { marginStart = -dp(12) })
        }
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.waking)).setView(scroll(content))
            .setNegativeButton(getString(R.string.cancel), null)
            .setPositiveButton(getString(R.string.save)) { _, _ ->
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
            message(getString(R.string.no_sound_picker))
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
    }
}
