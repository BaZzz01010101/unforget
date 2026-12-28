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
import android.text.Editable
import android.text.TextWatcher
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

open class EditorActivity : LocalizedActivity() {
    protected open val compact = false

    private val zone get() = ZoneId.systemDefault()
    private val store by lazy { ReminderStore(this) }
    private val alarms by lazy { ReminderAlarms(this) }
    private val reminderId get() = intent.getIntExtra(EXTRA_ID, 0)
    private val sourceList by lazy { EventList.valueOf(intent.getStringExtra("sourceList") ?: EventList.ACTIVE.name) }
    private fun existing() = store.find(reminderId, sourceList)?.takeIf {
        sourceList == EventList.ACTIVE || it.revision == intent.getLongExtra(EXTRA_REVISION, 0)
    }
    private var localChoice: Boolean? = null
    private var timer = false
    private var original: Reminder? = null
    private lateinit var upcoming: TextView
    private lateinit var upcomingHeading: TextView
    private val useLocalTime get() = !timer && (localChoice ?: !draft.recurrence.once)
    private lateinit var localBox: android.widget.CheckBox
    private var openedRevision = 0L
    private var draft = Draft()
    private var repeatStart: LocalDate? = null
    private lateinit var singleAlert: android.widget.LinearLayout
    private lateinit var alertRows: android.widget.LinearLayout
    private lateinit var addAlert: View
    private var planIndex = 0
    private var awaitingSpeech = false
    private var recognitionTag = ""
    private var signalPoint = EditorPoint()
    private var eventOffset: java.time.ZoneOffset? = null
    private val eventPoint get() = EditorPoint(draft.date, draft.time, eventOffset)
    private lateinit var confirm: View
    private val refresh = Runnable { updateFields() }
    private lateinit var titleField: EditText
    private lateinit var dateField: PickerField
    private lateinit var timeField: PickerField
    private lateinit var repeatField: PickerField
    private lateinit var advanceField: PickerField
    private lateinit var signalDateField: PickerField
    private lateinit var signalTimeField: PickerField
    private lateinit var morningHint: TextView
    private lateinit var summary: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // Widgets already on the home screen may still target the previous voice entry point.
        if (!compact && intent.getBooleanExtra("voice", false)) {
            startActivity(intent(this, voice = true))
            finish()
            return
        }

        val existing = existing()
        original = existing
        timer = existing?.timer == true
        localChoice = if (state == null) existing?.localTime else state.getString("local")?.toBoolean()
        openedRevision = state?.getLong("openedRevision") ?: existing?.revision ?: 0L
        if (reminderId > 0 && existing == null) {
            finish()
            return
        }
        val proposed = intent.getStringExtra("proposedEvent")?.let(java.time.LocalDateTime::parse)
        eventOffset = if (state != null) state.getString("eventOffset")?.let(java.time.ZoneOffset::of)
            else existing?.let { Instant.ofEpochMilli(it.eventAt).atZone(zone).offset }
        draft = if (state != null) {
            Draft(if (state.getBoolean("generatedTitle") && existing != null) formats.title(existing)
                else state.getString("title").orEmpty(), state.getString("date")?.let(LocalDate::parse),
                state.getString("time")?.let(LocalTime::parse), state.getLong("advance"), state.getBoolean("checkMorning"),
                Recurrence.decode(state.getString("recurrence")), state.getString("anchorDate")?.let(LocalDate::parse))
        } else if (existing != null) {
            val event = Instant.ofEpochMilli(existing.eventAt).atZone(zone)
            Draft(formats.title(existing), proposed?.toLocalDate() ?: event.toLocalDate(), proposed?.toLocalTime() ?: event.toLocalTime(),
                existing.advanceMinutes, recurrence = existing.recurrence, anchorDate = existing.seriesAnchor?.toLocalDate())
        } else {
            Draft()
        }
        repeatStart = state?.getString("repeatStart")?.let(LocalDate::parse)
        draft = draft.copy(alerts = state?.getStringArrayList("alerts")?.map(::restoreDraftAlert)
            ?: existing?.alerts.orEmpty())
        if (state != null) {
            signalPoint = EditorPoint(state.getString("signalDate")?.let(LocalDate::parse),
                state.getString("signalTime")?.let(LocalTime::parse),
                state.getString("signalOffset")?.let(java.time.ZoneOffset::of))
        } else if (existing != null && proposed == null && (!existing.fired || sourceList != EventList.ACTIVE)) {
            val scheduled = Instant.ofEpochMilli(existing.nextAlertAt).atZone(zone)
            signalPoint = EditorPoint(scheduled)
        } else {
            applyAdvance()
        }
        recognitionTag = state?.getString("recognitionTag").orEmpty()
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
            hint = getString(R.string.title_hint)
            setText(Formats.title(draft.title))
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
            addView(iconButton(R.drawable.ic_voice, getString(R.string.title_voice), ACCENT, onDark = false) {
                speak(TITLE_SPEECH)
            })
        }
        titleField.setOnFocusChangeListener { _, focused -> titleBox.background = fieldBackground(focused) }
        body.fill(titleBox)

        body.fill(sectionHeader(getString(R.string.event)))
        dateField = field(getString(R.string.date)) {
            chooseDate(draft.date ?: LocalDate.now(zone)) { picked ->
                repeatStart = picked
                draft = draft.copy(date = draft.recurrence.onOrAfter(picked, picked), anchorDate = picked)
                eventEdited()
            }
        }
        timeField = field(getString(R.string.time)) {
            chooseTime(draft.time ?: LocalTime.now(zone)) { draft = draft.copy(date = draft.date ?: LocalDate.now(zone), time = it, checkMorning = false); eventEdited() }
        }
        body.fill(dateTimeRow(dateField, timeField))

        morningHint = label("", SIZE_SMALL, MUTED).apply {
            setPadding(dp(4), dp(6), dp(4), 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        body.fill(morningHint)
        repeatField = field(getString(R.string.repeat_action)) {
            val base = repeatStart ?: draft.date ?: LocalDate.now(zone)
            // Without a time, repeats within a day start on the next whole hour.
            val start = base.atTime(draft.time ?: LocalTime.now(zone).truncatedTo(ChronoUnit.HOURS).plusHours(1))
            editRecurrence(draft.recurrence, start) { rule ->
                if (rule != draft.recurrence) {
                    repeatStart = base
                    draft = if (rule.once) draft.copy(recurrence = rule, anchorDate = base) else {
                        val first = rule.firstAt(start, ZonedDateTime.now(zone))
                        // Repeats within a day set the hour too; the others keep the hour as it was.
                        draft.copy(recurrence = rule, date = first.toLocalDate(),
                            time = if (rule.intraday) first.toLocalTime() else draft.time,
                            anchorDate = if (rule.intraday) first.toLocalDate() else base)
                    }
                    localBox.isChecked = useLocalTime
                    eventEdited()
                }
            }
        }
        body.gap(8)
        body.fill(repeatField.view)
        localBox = android.widget.CheckBox(this).apply {
            text = getString(R.string.local_time)
            tooltipText = getString(R.string.local_time_hint)
            isChecked = useLocalTime
            setOnClickListener { localChoice = isChecked; updateFields() }
            visibility = if (timer) View.GONE else View.VISIBLE
        }
        body.fill(localBox)

        body.fill(sectionHeader(getString(if (timer) R.string.reminder else R.string.alert_list)))
        advanceField = field(getString(R.string.advance)) { editAdvance() }
        signalDateField = field(getString(R.string.date)) {
            chooseDate(signalPoint.date ?: draft.date ?: LocalDate.now(zone)) {
                signalPoint = signalPoint.copy(date = it)
                signalEdited()
            }
        }
        signalTimeField = field(getString(R.string.time)) {
            chooseTime(signalPoint.time ?: draft.time ?: LocalTime.now(zone)) {
                signalPoint = EditorPoint(signalPoint.date ?: draft.date ?: LocalDate.now(zone), it)
                signalEdited()
            }
        }
        singleAlert = column().apply {
            fill(advanceField.view)
            gap(8)
            fill(dateTimeRow(signalDateField, signalTimeField))
        }
        body.fill(singleAlert)
        alertRows = column()
        body.fill(alertRows)
        addAlert = button(getString(R.string.add_alert), ButtonStyle.TEXT) { editPlannedAlert(null) }
        body.fill(addAlert)
        summary = validationWarning().apply { setPadding(dp(16), dp(8), dp(16), 0) }
        upcomingHeading = sectionHeader(getString(R.string.upcoming))
        upcoming = label("", SIZE_BODY).apply {
            setPadding(dp(4), 0, dp(4), dp(4))
            setLineSpacing(dp(4).toFloat(), 1f)
        }
        body.fill(upcomingHeading)
        body.fill(upcoming)

        val actions = AdaptiveRow(this, dp(12)).apply {
            setPadding(dp(16), dp(12), dp(16), dp(16))
            weight(button(getString(R.string.cancel), ButtonStyle.OUTLINED) { finish() })
            confirm = button(getString(R.string.save), ButtonStyle.FILLED) { save() }
            weight(confirm)
        }
        val footer = column().apply {
            fill(summary)
            fill(actions)
        }
        titleField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateFields()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        updateFields()

        val heading = when {
            sourceList != EventList.ACTIVE -> getString(R.string.restore_event)
            reminderId == 0 -> getString(R.string.new_reminder)
            else -> getString(R.string.edit_event)
        }
        val header = if (compact) popupTitle(heading) else toolbar(heading)
        val form = editorSheet(header, body, footer)
        if (compact) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(0.45f)
            popup(form, maxWidth = 560)
        } else {
            form.setBackgroundColor(BG)
            page(form)
        }
        body.requestFocus()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putString("repeatStart", repeatStart?.toString())
        state.putStringArrayList("alerts", ArrayList(draft.alerts.map { it.encode() }))
        state.putString("local", localChoice?.toString())
        state.putLong("openedRevision", openedRevision)
        state.putBoolean("awaitingSpeech", awaitingSpeech)
        state.putString("recognitionTag", recognitionTag)
        state.putString("eventOffset", eventOffset?.id)
        state.putString("signalOffset", signalPoint.offset?.id)
        state.putString("signalDate", signalPoint.date?.toString())
        state.putString("signalTime", signalPoint.time?.toString())
        if (::titleField.isInitialized) {
            state.putString("title", titleField.text.toString())
            state.putBoolean("generatedTitle", existing()?.let { it.generatedTimerMinutes != null &&
                titleField.text.toString() == formats.title(it) } == true)
            state.putString("date", draft.date?.toString())
            state.putString("time", draft.time?.toString())
            state.putBoolean("checkMorning", draft.checkMorning)
            state.putString("recurrence", draft.recurrence.encode())
            state.putString("anchorDate", draft.anchorDate?.toString())
            state.putLong("advance", draft.advanceMinutes)
        }
        super.onSaveInstanceState(state)
    }

    private fun speak(request: Int, system: Boolean = false): Boolean {
        recognitionTag = AppLanguages(this).recognitionTag
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, recognitionTag)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, if (request == FULL_SPEECH) getString(R.string.speech_prompt) else getString(R.string.title_hint))
        return try {
            if (!system && Preferences(this).offlineVoice) intent.setClass(this, OfflineVoiceActivity::class.java)
            startActivityForResult(intent, request)
            true
        } catch (_: ActivityNotFoundException) {
            message(getString(R.string.speech_unavailable))
            false
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == OfflineVoiceActivity.RETRY_SYSTEM && speak(requestCode, system = true)) return
        val spoken = if (resultCode == RESULT_OK) {
            data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        } else null
        when (requestCode) {
            TITLE_SPEECH -> if (spoken != null) titleField.setText(Formats.title(spoken))
            FULL_SPEECH -> if (awaitingSpeech) {
                awaitingSpeech = false
                if (spoken == null && resultCode == RESULT_CANCELED && Preferences(this).offlineVoice) {
                    finish()
                    return
                }
                if (spoken != null) {
                    val preferences = Preferences(this)
                    val parser = parserFor(recognitionTag)
                    parser.timerMinutes(spoken)?.let {
                        startTimer(it)
                        return
                    }
                    val start = android.os.SystemClock.elapsedRealtime()
                    draft = parser.parse(spoken, ZonedDateTime.now(zone), preferences.defaultTime, preferences.waking)
                    DeliveryLog.record(this, "VOICE_PARSE parserMs=${android.os.SystemClock.elapsedRealtime() - start}")
                    window.decorView.post {
                        DeliveryLog.record(this, "VOICE_EDITOR resultToUiMs=${android.os.SystemClock.elapsedRealtime() - start}")
                    }
                    applyAdvance()
                }
                showForm()
            }
        }
    }

    private fun applyAdvance() {
        val event = eventPoint.at(zone) ?: return
        val signal = event.minusMinutes(draft.advanceMinutes)
        signalPoint = EditorPoint(signal)
    }

    /** Moving the event moves the reminder with it, as far ahead as it was; a half-set reminder only gets its gaps filled. */
    private fun eventEdited() {
        signalPoint = signalPoint.afterEventEdit(eventPoint, draft.advanceMinutes, zone)
        updateFields()
    }

    private fun signalEdited() {
        val filled = eventPoint.fillFrom(signalPoint)
        eventOffset = filled.offset
        draft = draft.copy(date = filled.date, time = filled.time)
        updateFields()
    }

    private fun updateFields() {
        val event = eventPoint.at(zone)
        val planProblem = updatePlan(event)
        val signal = signalPoint.at(zone)
        val early = draft.time?.takeIf { compact && draft.checkMorning }
        morningHint.visibility = if (early == null) View.GONE else View.VISIBLE
        if (early != null) morningHint.text = getString(R.string.check_morning, early.format(formats.clock), early.plusHours(12).format(formats.clock))
        repeatField.show(formats.recurrence(draft.recurrence))
        dateField.show(draft.date?.let(formats::date) ?: "—")
        timeField.show(draft.time?.format(formats.clock) ?: "—")
        signalDateField.show(signalPoint.date?.let(formats::date) ?: "—")
        signalTimeField.show(signalPoint.time?.format(formats.clock) ?: "—")
        val advance = if (event != null && signal != null) Duration.between(signal, event).toMinutes()
            else draft.advanceMinutes
        draft = draft.copy(advanceMinutes = advance)
        addAlert.available(draft.alerts.isNotEmpty() || (event != null && signal != null &&
            !signal.isAfter(event) && advance in 0L..MAX_ADVANCE_MINUTES.toLong()))
        if (draft.alerts.isEmpty()) advanceField.show(when {
            signal != null && event != null && signal > event -> "—"
            advance == 0L -> getString(R.string.at_event)
            else -> getString(R.string.before_event, formats.duration(advance))
        })
        val now = Instant.now()
        preview(event, now)
        val legacy = if (advance <= MAX_ADVANCE_MINUTES) null else existing()?.takeIf {
            it.advanceMinutes == advance && it.nextAlertAt == signal?.toInstant()?.toEpochMilli()
        }
        val expiredHint = if (sourceList == EventList.ACTIVE) null else when {
            event != null && !event.toInstant().isAfter(now) -> getString(R.string.event_passed)
            signal != null && !signal.toInstant().isAfter(now) -> getString(R.string.alert_passed)
            else -> null
        }
        val timing = when {
            event == null -> eventPoint.missingHint(isEvent = true)
            signal == null -> signalPoint.missingHint(isEvent = false)
            else -> timingHint(event, signal, now)
        }
        val problem = expiredHint ?: planProblem ?: timing?.let { getString(it) } ?: when {
            advance > MAX_ADVANCE_MINUTES && legacy == null -> getString(R.string.max_advance)
            titleField.text.isBlank() -> getString(R.string.title_required)
            else -> null
        }
        if (summary.text != problem.orEmpty()) summary.text = problem.orEmpty()
        summary.visibility = if (problem == null) View.GONE else View.VISIBLE
        confirm.available(problem == null)
        summary.removeCallbacks(refresh)
        if (problem == null && signal != null) {
            summary.postDelayed(refresh, Duration.between(now, signal).toMillis().coerceAtLeast(1L))
        }
    }

    override fun onResume() {
        super.onResume()
        // Handler delays use uptime, which stops in deep sleep. Recheck wall-clock deadlines.
        if (::summary.isInitialized) updateFields()
    }

    override fun onDestroy() {
        if (::summary.isInitialized) summary.removeCallbacks(refresh)
        super.onDestroy()
    }

    private fun chooseDate(initial: LocalDate, change: (LocalDate) -> Unit) {
        DatePickerDialog(this, { _, year, month, day -> change(LocalDate.of(year, month + 1, day)) },
            initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
    }

    private fun chooseTime(initial: LocalTime, change: (LocalTime) -> Unit) {
        TimePickerDialog(this, { _, hour, minute -> change(LocalTime.of(hour, minute)) },
            initial.hour, initial.minute, android.text.format.DateFormat.is24HourFormat(this)).show()
    }

    private fun alertCaption(rule: AlertRule): String = when {
        rule.clock != null -> getString(if (rule.days == 1) R.string.eve_at else R.string.same_day_at,
            rule.clock.format(formats.clock))
        rule.minutes == 0L -> formats.atEvent()
        else -> formats.beforeEvent(rule.minutes)
    }

    private fun updatePlan(event: ZonedDateTime?): String? {
        val rules = draft.alerts
        singleAlert.visibility = if (rules.isEmpty()) View.VISIBLE else View.GONE
        addAlert.visibility = if (timer || event == null) View.GONE else View.VISIBLE
        alertRows.removeAllViews()
        planIndex = 0
        if (rules.isEmpty()) return null
        if (event == null) {
            // Dictation can specify alert rules before the event time is known.
            for (rule in rules) alertRows.fill(label(alertCaption(rule), SIZE_BODY, INK).apply {
                setPadding(dp(4), dp(4), dp(4), dp(4))
            })
            return null
        }
        val current = original?.takeIf { it.eventAt == event.toInstant().toEpochMilli() && sourceList == EventList.ACTIVE }
        val base = if (current?.localTime == false && !useLocalTime) event.withZoneSameInstant(current.scheduledZone ?: zone) else event
        val times = rules.deadlines(base)
        val consumed = current?.let { it.deadlines().take(it.alertIndex) }.orEmpty()
        planIndex = times.takeWhile { it in consumed }.size.coerceAtMost(times.lastIndex)
        val unchanged = current != null && current.alerts == rules
        val pending = if (unchanged && !current.fired) current.nextAlertAt else times[planIndex]
        signalPoint = EditorPoint(Instant.ofEpochMilli(pending).atZone(zone))
        var problem: String? = null
        for (rule in rules.sortedBy { it.at(base).toInstant() }) {
            val at = rule.at(base).withZoneSameInstant(zone)
            val index = times.indexOf(at.toInstant().toEpochMilli())
            val handled = index < planIndex
            val error = when {
                handled -> null
                at.isAfter(event) -> R.string.after_event
                Duration.between(at, event).toMinutes() > MAX_ADVANCE_MINUTES -> R.string.max_advance
                !at.toInstant().isAfter(Instant.now()) && !(unchanged && pending > System.currentTimeMillis() && index == planIndex) -> R.string.past_signal
                else -> null
            }
            if (error != null && problem == null) problem = getString(error)
            val caption = if (handled) getString(R.string.elapsed_alert) else alertCaption(rule)
            alertRows.fill(row().apply {
                val field = field(caption) { editPlannedAlert(rule) }
                val instant = if (unchanged && !current.fired && index == planIndex) pending else at.toInstant().toEpochMilli()
                field.show(formats.dateTime(instant), if (error != null) ALERT else if (handled) MUTED else INK)
                weight(field.view)
                if (rules.size > 1) addView(iconButton(R.drawable.ic_close, getString(R.string.remove_alert), MUTED, false) {
                    setAlerts(rules - rule)
                })
            })
            alertRows.gap(6)
        }
        return problem
    }

    private fun setAlerts(rules: List<AlertRule>) {
        val single = rules.singleOrNull()?.takeIf { it.clock == null }
        draft = if (single == null) draft.copy(alerts = rules)
            else draft.copy(alerts = emptyList(), advanceMinutes = single.minutes)
        if (single != null) applyAdvance()
        updateFields()
    }

    private fun editPlannedAlert(previous: AlertRule?) {
        val event = eventPoint.at(zone) ?: return
        val rules = draft.alerts.ifEmpty { listOf(AlertRule(draft.advanceMinutes)) }
        fun set(rule: AlertRule) {
            val others = if (previous == null) rules else rules - previous
            if (others.any { it.at(event).isEqual(rule.at(event)) }) {
                message(getString(R.string.duplicate_alert))
                return
            }
            setAlerts(others + rule)
        }
        val amounts = listOf(0L, 15, 30, 60, 90, 120, 1440)
        val labels = listOf(getString(R.string.at_event)) +
            amounts.drop(1).map { getString(R.string.before_event, formats.duration(it)) } +
            listOf(getString(R.string.eve_alert), getString(R.string.same_day_alert), getString(R.string.custom_interval_option))
        AlertDialog.Builder(this).setTitle(getString(R.string.reminder)).setItems(labels.toTypedArray()) { _, index ->
            when (index) {
                amounts.size -> chooseTime(previous?.clock ?: LocalTime.of(21, 0)) { set(AlertRule(clock = it, days = 1)) }
                amounts.size + 1 -> chooseTime(previous?.clock ?: LocalTime.of(9, 0)) { set(AlertRule(clock = it)) }
                labels.lastIndex -> showDurationPicker(getString(R.string.early_alert),
                    (previous?.minutes ?: 60).toInt().coerceIn(0, MAX_ADVANCE_MINUTES), getString(R.string.choose),
                    0..MAX_ADVANCE_MINUTES, 80) { set(AlertRule(it.toLong())) }
                else -> set(AlertRule(amounts[index]))
            }
        }.show()
    }

    private fun editAdvance() {
        val amounts = listOf(0L, 15, 30, 60, 120, 1440)
        val labels = listOf(getString(R.string.at_event)) + amounts.drop(1).map { getString(R.string.before_event, formats.duration(it)) } + getString(R.string.custom_interval_option)
        val current = amounts.indexOf(draft.advanceMinutes).takeIf { it >= 0 } ?: amounts.size
        AlertDialog.Builder(this).setTitle(getString(R.string.early_alert))
            .setSingleChoiceItems(labels.toTypedArray(), current) { dialog, index ->
                dialog.dismiss()
                if (index < amounts.size) {
                    draft = draft.copy(advanceMinutes = amounts[index])
                    applyAdvance()
                    updateFields()
                } else {
                    showDurationPicker(getString(R.string.early_alert), draft.advanceMinutes.coerceIn(0, MAX_ADVANCE_MINUTES.toLong()).toInt(), getString(R.string.choose), 0..MAX_ADVANCE_MINUTES, 80) {
                        draft = draft.copy(advanceMinutes = it.toLong())
                        applyAdvance()
                        updateFields()
                    }
                }
            }.show()
    }

    private fun seriesTiming(current: Reminder?, event: ZonedDateTime): SeriesTiming {
        val moving = intent.getStringExtra("proposedEvent") != null &&
            current != null && current.recurrence == draft.recurrence && current.localTime == useLocalTime
        val anchor = if (draft.recurrence.once) null else if (moving) {
            current.seriesAnchor ?: Instant.ofEpochMilli(current.eventAt).atZone(zone).toLocalDateTime()
        } else {
            val previousEvent = current?.let { Instant.ofEpochMilli(it.eventAt).atZone(zone).toLocalTime() }
            val time = if (current?.recurrence == draft.recurrence && current.localTime == useLocalTime &&
                previousEvent == event.toLocalTime() && (useLocalTime || current.scheduledZone == zone ||
                    current.eventAt == event.toInstant().toEpochMilli()))
                current.seriesAnchor?.toLocalTime() ?: event.toLocalTime() else event.toLocalTime()
            (draft.anchorDate ?: event.toLocalDate()).atTime(time)
        }
        val unchangedEvent = current != null && current.eventAt == event.toInstant().toEpochMilli() &&
            current.recurrence == draft.recurrence && current.localTime == useLocalTime
        val seriesZone = if (unchangedEvent) current?.scheduledZone ?: zone else zone
        return SeriesTiming(moving, anchor, unchangedEvent, seriesZone)
    }

    private data class SeriesTiming(val moving: Boolean, val anchor: java.time.LocalDateTime?,
        val unchangedEvent: Boolean, val seriesZone: ZoneId)

    private fun preview(event: ZonedDateTime?, now: Instant) {
        val visible = event != null && !draft.recurrence.once
        upcomingHeading.visibility = if (visible) View.VISIBLE else View.GONE
        upcoming.visibility = upcomingHeading.visibility
        if (!visible) return
        val timing = seriesTiming(original, event)
        val anchor = timing.anchor ?: return
        val seriesZone = if (useLocalTime) zone else timing.seriesZone
        val first = if (event.toInstant() > now) event.withZoneSameInstant(seriesZone)
            else draft.recurrence.next(now.atZone(seriesZone), anchor)
        val dates = generateSequence(first) { draft.recurrence.next(it, anchor) }
            .take(3).joinToString("\n") { formats.dateTime(it.toInstant().toEpochMilli()) }
        if (upcoming.text != dates) upcoming.text = dates
    }

    private fun save() {
        updateFields()
        if (!confirm.isEnabled) return
        val title = Formats.title(titleField.text.toString().trim())
        val event = eventPoint.at(zone) ?: return
        val alert = signalPoint.at(zone)?.toInstant() ?: return
        val current = existing()
        if (reminderId != 0 && current == null) {
            message(getString(R.string.unavailable))
            finish()
            return
        }
        if (current != null && current.revision != openedRevision) {
            AlertDialog.Builder(this).setTitle(getString(R.string.changed))
                .setMessage(getString(R.string.replace_schedule, formats.dateTime(current.eventAt)))
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.replace)) { _, _ ->
                    openedRevision = current.revision
                    save()
                }.show()
            return
        }
        val (moving, anchor, unchangedEvent, seriesZone) = seriesTiming(current, event)
        val renamed = current != null && title != formats.title(current)
        val editedTitle = if (renamed || current == null) title else current.title
        val generated = if (renamed) null else current?.generatedTimerMinutes
        // Older series derive their anchor from the first event. Saving an untouched form isn't an edit.
        val sameAnchor = current?.seriesAnchor == anchor || (current?.seriesAnchor == null && anchor == event.toLocalDateTime())
        val sameSchedule = current != null && unchangedEvent && current.alerts == draft.alerts &&
            current.nextAlertAt == alert.toEpochMilli() && sameAnchor
        if (current != null && sourceList != EventList.ACTIVE) {
            val edited = current.copy(title = editedTitle, generatedTimerMinutes = generated, eventAt = event.toInstant().toEpochMilli(),
                editedAt = if (renamed || !sameSchedule) System.currentTimeMillis() else current.editedAt,
                nextAlertAt = alert.toEpochMilli(), advanceMinutes = draft.advanceMinutes,
                alerts = draft.alerts, alertIndex = planIndex, attempts = 0,
                recurrence = draft.recurrence, seriesAnchor = anchor, localTime = useLocalTime, scheduledZone = seriesZone)
            if (!alarms.reactivate(current, edited)) {
                updateFields()
                return
            }
            message(getString(R.string.restored))
        } else if (current != null) {
            if (sameSchedule) {
                if (renamed) store.rename(current.id, title)
            } else {
                val updated = current.copy(title = editedTitle, generatedTimerMinutes = generated, advanceMinutes = draft.advanceMinutes,
                    recurrence = draft.recurrence, seriesAnchor = anchor, localTime = useLocalTime,
                    scheduledZone = seriesZone).withEvent(event)
                val saved = updated.copy(nextAlertAt = alert.toEpochMilli(), alerts = draft.alerts, alertIndex = planIndex,
                    attempts = 0, editedAt = System.currentTimeMillis())
                if (!(if (moving) alarms.postpone(saved) else alarms.update(saved))) return
            }
        } else if (reminderId == 0) {
            store.insert(title, event.toInstant().toEpochMilli(), alert.toEpochMilli(), draft.advanceMinutes,
                recurrence = draft.recurrence, seriesAnchor = anchor, localTime = useLocalTime, alerts = draft.alerts)
            alarms.scheduleNext()
        }
        setResult(RESULT_OK)
        finish()
    }

    companion object {
        private const val FULL_SPEECH = 1
        private const val TITLE_SPEECH = 2

        internal fun intent(context: Context, voice: Boolean = false, id: Int = 0, proposedEvent: java.time.LocalDateTime? = null) =
            Intent(context, if (voice) VoiceEditorActivity::class.java else EditorActivity::class.java)
                .putExtra(EXTRA_ID, id)
                .putExtra("proposedEvent", proposedEvent?.toString())
    }
}

class VoiceEditorActivity : EditorActivity() {
    override val compact = true
}
