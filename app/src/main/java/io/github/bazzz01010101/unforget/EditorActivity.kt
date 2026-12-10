package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

open class EditorActivity : Activity() {
    protected open val compact = false

    private val zone get() = ZoneId.systemDefault()
    private val store by lazy { ReminderStore(this) }
    private val alarms by lazy { ReminderAlarms(this) }
    private val reminderId get() = intent.getIntExtra(EXTRA_ID, 0)
    private var draft = Draft()
    private var awaitingSpeech = false
    private var triedToSave = false
    private lateinit var titleField: EditText
    private lateinit var dateField: PickerField
    private lateinit var timeField: PickerField
    private lateinit var advanceField: PickerField
    private lateinit var signalField: PickerField
    private lateinit var summary: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // Widgets already on the home screen may still target the previous voice entry point.
        if (!compact && intent.getBooleanExtra("voice", false)) {
            startActivity(intent(this, voice = true))
            finish()
            return
        }

        val existing = store.find(reminderId)
        if (reminderId > 0 && existing == null) {
            finish()
            return
        }
        val proposed = intent.getStringExtra("date")?.let(LocalDate::parse)
        draft = if (state != null) {
            Draft(state.getString("title").orEmpty(), state.getString("date")?.let(LocalDate::parse),
                state.getString("time")?.let(LocalTime::parse), state.getLong("advance"))
        } else if (existing != null) {
            val event = Instant.ofEpochMilli(existing.eventAt).atZone(zone)
            Draft(existing.title, proposed ?: event.toLocalDate(), event.toLocalTime(), existing.advanceMinutes)
        } else {
            Draft(date = if (compact) null else LocalDate.now(zone))
        }
        awaitingSpeech = compact && (state?.getBoolean("awaitingSpeech") ?: true)
        if (awaitingSpeech) {
            if (state == null && !speak(FULL_SPEECH)) {
                awaitingSpeech = false
                showForm()
            }
        } else {
            showForm()
        }
    }

    private fun showForm() {
        val body = column().apply {
            isFocusableInTouchMode = true
            setPadding(dp(16), dp(if (compact) 4 else 16), dp(16), dp(8))
        }
        titleField = EditText(this).apply {
            hint = "Что напомнить?"
            setText(draft.title)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
            textSize = SIZE_LARGE
            setTextColor(INK)
            setHintTextColor(MUTED)
            background = null
            setPadding(dp(16), dp(14), dp(4), dp(14))
        }
        val titleBox = row().apply {
            background = fieldBackground(focused = false)
            weight(titleField)
            addView(iconButton(R.drawable.ic_voice, "Продиктовать только название", ACCENT, onDark = false) {
                speak(TITLE_SPEECH)
            })
        }
        titleField.setOnFocusChangeListener { _, focused -> titleBox.background = fieldBackground(focused) }
        body.fill(titleBox)

        body.fill(sectionHeader("Событие"))
        dateField = field("Дата") {
            chooseDate(draft.date ?: LocalDate.now(zone)) { draft = draft.copy(date = it); updateFields() }
        }
        timeField = field("Время") {
            chooseTime(draft.time ?: LocalTime.now(zone)) { draft = draft.copy(time = it); updateFields() }
        }
        body.fill(row().apply {
            addView(dateField.view, LinearLayout.LayoutParams(0, -2, 3f))
            gap(12)
            addView(timeField.view, LinearLayout.LayoutParams(0, -2, 2f))
        })

        body.fill(sectionHeader("Напоминание"))
        advanceField = field("Заранее") { editAdvance() }
        signalField = field("Сигнал") { editSignal() }
        signalField.value.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        body.fill(advanceField.view)
        body.gap(8)
        body.fill(signalField.view)
        summary = label("", SIZE_SMALL, MUTED).apply {
            setPadding(dp(4), dp(8), dp(4), 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        body.fill(summary)

        val footer = row().apply {
            setPadding(dp(16), dp(12), dp(16), dp(16))
            weight(button("Отмена", ButtonStyle.OUTLINED) { finish() })
            gap(12)
            weight(button("Сохранить", ButtonStyle.FILLED) { save() })
        }
        updateFields()

        val heading = if (reminderId == 0) "Новое напоминание" else "Редактирование"
        if (compact) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(0.45f)
            popup(column().apply {
                fill(popupTitle(heading))
                // The weight lets the form shrink and scroll, so the buttons stay on screen.
                addView(scroll(body), LinearLayout.LayoutParams(-1, -2, 1f))
                fill(footer)
            }, maxWidth = 560)
        } else {
            page(column().apply {
                setBackgroundColor(BG)
                fill(toolbar(heading))
                addView(scroll(body), LinearLayout.LayoutParams(-1, 0, 1f))
                addDivider()
                fill(footer)
            })
        }
        body.requestFocus()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putBoolean("awaitingSpeech", awaitingSpeech)
        if (::titleField.isInitialized) {
            state.putString("title", titleField.text.toString())
            state.putString("date", draft.date?.toString())
            state.putString("time", draft.time?.toString())
            state.putLong("advance", draft.advanceMinutes)
        }
        super.onSaveInstanceState(state)
    }

    private fun speak(request: Int): Boolean {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, if (request == FULL_SPEECH) "Что и когда напомнить?" else "Что напомнить?")
        return try {
            startActivityForResult(intent, request)
            true
        } catch (_: ActivityNotFoundException) {
            message("Распознавание речи недоступно. Заполни поля вручную.")
            false
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val spoken = if (resultCode == RESULT_OK) {
            data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        } else null
        when (requestCode) {
            TITLE_SPEECH -> if (spoken != null) titleField.setText(spoken)
            FULL_SPEECH -> if (awaitingSpeech) {
                awaitingSpeech = false
                if (spoken != null) {
                    draft = VoiceParser.parse(spoken, ZonedDateTime.now(zone), Preferences(this).defaultTime)
                }
                showForm()
            }
        }
    }

    private fun event(): ZonedDateTime? {
        val date = draft.date ?: return null
        val time = draft.time ?: return null
        val local = date.atTime(time)
        return local.atZone(zone).takeIf { it.toLocalDateTime() == local }
    }

    private fun signal(event: ZonedDateTime) = event.toInstant().minus(Duration.ofMinutes(draft.advanceMinutes))

    private fun updateFields() {
        val date = draft.date
        val time = draft.time
        // A dash keeps empty values short enough for the narrow time field at large font sizes.
        dateField.show(date?.let(Formats::date) ?: "—", if (date == null) MUTED else INK,
            if (date == null) "Дата не задана" else null)
        timeField.show(time?.format(CLOCK) ?: "—", if (time == null) MUTED else INK,
            if (time == null) "Время не задано" else null)
        advanceField.show(if (draft.advanceMinutes == 0L) "В момент события" else "За ${Formats.duration(draft.advanceMinutes)}")
        val alert = event()?.let(::signal)
        val missing = date == null || time == null
        val passed = alert != null && !alert.isAfter(Instant.now())
        signalField.show(alert?.let { Formats.dateTime(it.toEpochMilli()) } ?: "—",
            when {
                passed -> ALERT
                alert == null -> MUTED
                else -> INK
            }, if (alert == null) "Сигнал не задан" else null)
        val problem = when {
            missing -> "Выбери дату и время события."
            alert == null -> "Это местное время недоступно. Выбери другое."
            passed -> "Сигнал уже прошёл. Измени время сигнала или события."
            else -> null
        }
        summary.text = problem.orEmpty()
        summary.visibility = if (problem == null) View.GONE else View.VISIBLE
        summary.setTextColor(if (missing && !triedToSave) MUTED else ALERT)
    }

    private fun chooseDate(initial: LocalDate, change: (LocalDate) -> Unit) {
        DatePickerDialog(this, { _, year, month, day -> change(LocalDate.of(year, month + 1, day)) },
            initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
    }

    private fun chooseTime(initial: LocalTime, change: (LocalTime) -> Unit) {
        TimePickerDialog(this, { _, hour, minute -> change(LocalTime.of(hour, minute)) },
            initial.hour, initial.minute, true).show()
    }

    private fun editAdvance() {
        val amounts = listOf(0L, 15, 30, 60, 120, 1440)
        val labels = listOf("В момент события") + amounts.drop(1).map { "За ${Formats.duration(it)}" } + "Свой интервал…"
        val current = amounts.indexOf(draft.advanceMinutes).takeIf { it >= 0 } ?: amounts.size
        AlertDialog.Builder(this).setTitle("Напомнить заранее")
            .setSingleChoiceItems(labels.toTypedArray(), current) { dialog, index ->
                dialog.dismiss()
                if (index < amounts.size) {
                    draft = draft.copy(advanceMinutes = amounts[index])
                    updateFields()
                } else {
                    numberDialog("За сколько минут напомнить?", draft.advanceMinutes.coerceAtMost(525600).toInt(), 0..525600) {
                        draft = draft.copy(advanceMinutes = it.toLong())
                        updateFields()
                    }
                }
            }.show()
    }

    private fun editSignal() {
        val event = event()
        if (event == null) {
            message("Сначала выбери дату и время события")
            return
        }
        val initial = signal(event).atZone(zone)
        chooseDate(maxOf(LocalDate.now(zone), initial.toLocalDate())) { day ->
            chooseTime(initial.toLocalTime()) { time ->
                val candidate = day.atTime(time).atZone(zone)
                if (candidate.toLocalDateTime() != day.atTime(time) ||
                    !candidate.toInstant().isAfter(Instant.now()) || candidate.isAfter(event)) {
                    message("Выбери время в будущем, до события или в момент события")
                } else {
                    draft = draft.copy(advanceMinutes = Duration.between(candidate, event).toMinutes())
                    updateFields()
                }
            }
        }
    }

    private fun save() {
        val title = titleField.text.toString().trim()
        if (title.isBlank()) {
            titleField.error = "Введи название"
            titleField.requestFocus()
            return
        }
        val event = event()
        if (event == null) {
            triedToSave = true
            updateFields()
            return
        }
        val alert = signal(event)
        val current = store.find(reminderId)
        val sameSchedule = current != null && current.eventAt == event.toInstant().toEpochMilli() &&
            current.advanceMinutes == draft.advanceMinutes
        if (!sameSchedule && !alert.isAfter(Instant.now())) {
            triedToSave = true
            updateFields()
            return
        }
        if (current != null) {
            if (sameSchedule) {
                store.rename(current.id, title)
            } else {
                alarms.update(current.copy(title = title, advanceMinutes = draft.advanceMinutes).withEvent(event))
            }
        } else if (reminderId == 0) {
            alarms.schedule(store.insert(title, event.toInstant().toEpochMilli(), alert.toEpochMilli(), draft.advanceMinutes))
        }
        finish()
    }

    companion object {
        private const val FULL_SPEECH = 1
        private const val TITLE_SPEECH = 2
        private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

        internal fun intent(context: Context, voice: Boolean = false, id: Int = 0, proposedDate: LocalDate? = null) =
            Intent(context, if (voice) VoiceEditorActivity::class.java else EditorActivity::class.java)
                .putExtra(EXTRA_ID, id)
                .putExtra("date", proposedDate?.toString())
    }
}

class VoiceEditorActivity : EditorActivity() {
    override val compact = true
}
