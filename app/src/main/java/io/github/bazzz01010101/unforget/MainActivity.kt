package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : LocalizedActivity() {
    private val selected = linkedSetOf<Int>()
    private val signals = mutableMapOf<Reminder, TextView>()
    private val signalFormatter by lazy { formats }
    private lateinit var tips: EventTips
    private var dismissingTip = false
    private lateinit var list: LinearLayout
    private lateinit var actions: LinearLayout
    private val store by lazy { ReminderStore(this) }
    private val alarms by lazy { ReminderAlarms(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val files = FileTransfer(this) { draw() }
    private var displayedDay = LocalDate.now()
    private val ticker = object : Runnable {
        override fun run() {
            if (displayedDay != LocalDate.now()) draw()
            val now = System.currentTimeMillis()
            signals.forEach { (reminder, view) -> updateSignal(reminder, view, now) }
            handler.postDelayed(this, 1_000)
        }
    }
    private val changes = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ReminderStore.RECORDS) draw()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        state?.getIntegerArrayList("selected")?.let(selected::addAll)
        val root = column().apply { setBackgroundColor(BG) }
        actions = toolbar()
        root.fill(actions)
        list = column().apply { setPadding(dp(6), dp(4), dp(6), dp(96)) }
        val content = FrameLayout(this)
        content.addView(scroll(list).apply {
            setOnScrollChangeListener { _, _, _, _, _ -> tips.fadeOut() }
        }, FrameLayout.LayoutParams(-1, -1))
        val microphone = ImageButton(this).apply {
            setImageResource(R.drawable.ic_voice)
            imageTintList = ColorStateList.valueOf(WHITE)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = getString(R.string.widget_voice)
            tooltipText = contentDescription
            background = ripple(surface(ACCENT, 16), null, onDark = true)
            elevation = dp(6).toFloat()
            setOnClickListener { startActivity(EditorActivity.intent(this@MainActivity, voice = true)) }
        }
        tips = EventTips(content, microphone)
        // Keep the overflow control beside a recurring event reachable on narrow screens.
        val compact = resources.configuration.screenWidthDp < 360
        val size = dp(if (compact) 48 else 56)
        content.addView(microphone, FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = dp(if (compact) 8 else 16)
            bottomMargin = dp(if (compact) 12 else 16)
        })
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        page(root)
        alarms.restore()
        files.restore(state)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        files.onResult(requestCode, resultCode, data)
    }

    override fun onStart() {
        super.onStart()
        store.observe(changes)
        draw()
        handler.post(ticker)
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            dismissingTip = tips.dismissOutside(event.x, event.y)
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onPause() {
        tips.dismiss()
        super.onPause()
    }

    override fun onStop() {
        handler.removeCallbacks(ticker)
        store.stopObserving(changes)
        super.onStop()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putIntegerArrayList("selected", ArrayList(selected))
        files.save(state)
        super.onSaveInstanceState(state)
    }

    private fun draw() {
        displayedDay = LocalDate.now()
        val records = store.all()
        selected.retainAll(records.map { it.id }.toSet())
        actions.removeAllViews()
        if (selected.isEmpty()) {
            actions.toolbarTitle(formats.heading(displayedDay))
            actions.addView(iconButton(R.drawable.ic_add, getString(R.string.new_reminder)) { startActivity(EditorActivity.intent(this)) })
            actions.addView(iconButton(R.drawable.ic_timer, getString(R.string.widget_timer)) {
                startActivity(Intent(this, QuickTimersActivity::class.java))
            })
            val menu = iconButton(R.drawable.ic_menu, getString(R.string.menu)) {}
            menu.setOnClickListener { showMenu(menu) }
            actions.addView(menu)
        } else {
            actions.toolbarTitle(getString(R.string.selected, selected.size), iconButton(R.drawable.ic_close, getString(R.string.deselect)) {
                selected.clear()
                draw()
            })
            (actions.getChildAt(1) as TextView).apply {
                contentDescription = text
                text = selected.size.toString()
            }
            val move = iconButton(R.drawable.ic_next_day, getString(R.string.move)) {}
            move.setOnClickListener { showMovePanel(move) }
            actions.addView(move)
            // A repeating event finishes only this time; deleting it ends the whole series.
            actions.addView(iconButton(R.drawable.ic_finish, getString(R.string.notification_finish)) {
                records.filter { it.id in selected }.forEach(alarms::finish)
                selected.clear()
                draw()
            })
            actions.addView(iconButton(R.drawable.ic_delete, getString(R.string.trash_action)) {
                val chosen = records.filter { it.id in selected }
                chosen.forEach { alarms.archive(it, EventList.TRASH) }
                selected.clear()
                draw()
            })
        }
        tips.dismiss()
        list.removeAllViews()
        signals.clear()
        val missing = missingDelivery()
        if (missing.isNotEmpty()) {
            list.addView(notice(getString(R.string.warning_title), getString(R.string.missing, missing.joinToString()), getString(R.string.configure)) {
                showDeliverySettings()
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        if (records.isEmpty()) {
            list.fill(emptyState())
            return
        }
        val zone = ZoneId.systemDefault()
        records.sortedBy { it.eventAt }.groupBy {
            formats.section(Instant.ofEpochMilli(it.eventAt).atZone(zone).toLocalDate(), displayedDay)
        }.forEach { (name, entries) -> section(name, entries.sortedByDescending { it.fired }) }
    }

    private fun emptyState() = column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(24), dp(72), dp(24), dp(24))
        addView(ImageView(this@MainActivity).apply {
            setImageResource(R.drawable.ic_notification)
            imageTintList = ColorStateList.valueOf(FIELD_EDGE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(56), dp(56)))
        fill(label(getString(R.string.empty_list), SIZE_LARGE, INK, medium = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })
        fill(label(getString(R.string.add_hint), SIZE_BODY, MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })
    }

    private fun section(name: String, records: List<Reminder>) {
        list.fill(sectionHeader(name).apply { setPadding(dp(8), paddingTop, dp(8), paddingBottom) })
        records.forEach { reminder ->
            val chosen = reminder.id in selected
            val edge = when {
                chosen -> ACCENT
                reminder.fired -> ALERT
                else -> OUTLINE
            }
            val card = row().apply {
                minimumHeight = dp(72)
                setPadding(dp(4), dp(8), dp(4), dp(8))
                background = ripple(surface(if (chosen) PALE else SURFACE, 8, edge), null)
                // Child controls handle taps first. Only the card itself skips the dismissal tap.
                setOnTouchListener { _, _ -> dismissingTip }
                setOnClickListener { startActivity(AlertActivity.intent(this@MainActivity, reminder.id, fromList = true)) }
            }
            card.addView(CheckBox(this).apply {
                isChecked = chosen
                contentDescription = getString(R.string.select_item, formats.title(reminder))
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected.add(reminder.id) else selected.remove(reminder.id)
                    draw()
                }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            val summary = column().apply {
                setPadding(dp(4), 0, if (!reminder.recurrence.once || reminder.timer) 0 else dp(8), 0)
                fill(label(formats.title(reminder), SIZE_LARGE, INK).apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
                if (!reminder.timer) {
                    fill(label(signalFormatter.dateTime(reminder.eventAt), SIZE_BODY, MUTED))
                }
                val signal = label("", SIZE_BODY, MUTED).apply { setPadding(0, dp(2), 0, 0) }
                signals[reminder] = signal
                updateSignal(reminder, signal, System.currentTimeMillis())
                fill(signal)
                val alerts = signalFormatter.alertLabels(reminder)
                if (alerts.isNotEmpty()) {
                    val color = if (reminder.nextAlertAt > reminder.eventAt) ALERT else ACCENT
                    fill(AlertLine(this@MainActivity, alerts, color) { anchor ->
                        tips.toggle(anchor, card, getString(R.string.alert_list), alerts.map { it.spoken })
                    })
                }
            }
            card.weight(summary)
            if (reminder.timer || !reminder.recurrence.once) {
                card.addView(column().apply {
                    if (reminder.timer) {
                        addView(ImageView(this@MainActivity).apply {
                            setImageResource(R.drawable.ic_timer)
                            imageTintList = ColorStateList.valueOf(ACCENT)
                            contentDescription = getString(R.string.widget_timer)
                            tooltipText = contentDescription
                        }, LinearLayout.LayoutParams(dp(36), dp(20)))
                    }
                    if (!reminder.recurrence.once) {
                        val period = formats.recurrence(reminder.recurrence)
                        addView(ImageView(this@MainActivity).apply {
                            setImageResource(R.drawable.ic_repeat)
                            imageTintList = ColorStateList.valueOf(ACCENT)
                            setPadding(dp(8), dp(8), dp(8), dp(8))
                            contentDescription = period
                            background = listPress()
                            setOnClickListener { anchor ->
                                val now = Instant.now()
                                val zone = ZoneId.systemDefault()
                                val dates = generateSequence(reminder) { it.nextInSeries(now, zone) }
                                    .drop(1).take(3).map { signalFormatter.dateTime(it.eventAt) }.toList()
                                tips.toggle(anchor, card, period, dates)
                            }
                        }, LinearLayout.LayoutParams(dp(36), dp(36)))
                    }
                })
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
    }

    private fun updateSignal(reminder: Reminder, view: TextView, now: Long) {
        val text = signalFormatter.listCountdown(reminder.eventAt - now, reminder.nextAlertAt - now, reminder.timer)
        view.visibility = if (text == null) View.GONE else View.VISIBLE
        if (text != null && view.text != text) view.text = text
    }

    private fun showMovePanel(anchor: View) {
        val popup = PopupWindow(this)
        popup.contentView = intervalPanel(IntervalMode.MOVE, 1440) { minutes ->
            popup.dismiss()
            moveSelected(store.all(), minutes)
        }
        popup.width = minOf(dp(320), actions.width - dp(16))
        popup.height = minOf(dp(420), popup.getMaxAvailableHeight(anchor))
        popup.isFocusable = true
        popup.isOutsideTouchable = true
        popup.setBackgroundDrawable(surface(DARK_RAISED, 16))
        popup.elevation = dp(8).toFloat()
        popup.showAsDropDown(anchor, 0, 0, Gravity.END)
    }

    private fun moveSelected(records: List<Reminder>, minutes: Int) {
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val changes = records.filter { it.id in selected }.map {
            it.movedBy(minutes, zone)
        }
        if (changes.size == 1 && changes.single().nextAlertAt <= now.toEpochMilli()) {
            val moved = changes.single()
            startActivity(EditorActivity.intent(this, id = moved.id, proposedEvent = Instant.ofEpochMilli(moved.eventAt).atZone(zone).toLocalDateTime()))
            return
        }
        var missed = 0
        changes.forEach {
            if (it.nextAlertAt <= now.toEpochMilli()) missed++
            else if (alarms.postpone(it)) selected.remove(it.id)
        }
        if (missed > 0) {
            message(getString(R.string.missed, missed))
        }
        draw()
    }

    /** The overflow menu in three groups: the other lists, events in files, and the app itself. */
    private fun showMenu(anchor: View) {
        val options = column().apply { setPadding(0, dp(8), 0, dp(8)) }
        val popup = PopupWindow(scroll(options), 0, -2, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(surface(SURFACE, 12))
            elevation = dp(8).toFloat()
        }
        var previousGroup = -1
        fun item(group: Int, title: String, icon: Int, action: () -> Unit) {
            if (previousGroup != -1 && previousGroup != group) options.addDivider()
            previousGroup = group
            options.fill(row().apply {
                minimumHeight = dp(48)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = listPress()
                isFocusable = true
                addView(ImageView(context).apply {
                    setImageResource(icon)
                    imageTintList = ColorStateList.valueOf(MUTED)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, dp(24), dp(24))
                gap(12)
                weight(label(title, SIZE_LARGE))
                setOnClickListener { popup.dismiss(); action() }
            })
        }
        item(LISTS, getString(EventList.COMPLETED.label), R.drawable.ic_check) { openList(EventList.COMPLETED) }
        item(LISTS, getString(EventList.TRASH.label), R.drawable.ic_delete) { openList(EventList.TRASH) }
        item(FILES, getString(R.string.export_events), R.drawable.ic_export) { files.export() }
        item(FILES, getString(R.string.import_events), R.drawable.ic_import) { files.import() }
        item(APP, getString(R.string.settings), R.drawable.ic_settings) { startActivity(Intent(this, SettingsActivity::class.java)) }
        item(APP, getString(R.string.commands), R.drawable.ic_voice, ::showVoiceCommands)
        val available = (actions.width - dp(16)).coerceAtLeast(1)
        options.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        popup.width = minOf(available, options.measuredWidth.coerceIn(dp(208), dp(360)))
        options.measure(View.MeasureSpec.makeMeasureSpec(popup.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.UNSPECIFIED)
        popup.height = minOf(options.measuredHeight, popup.getMaxAvailableHeight(anchor))
        popup.showAsDropDown(anchor, 0, 0, Gravity.END)
    }

    private fun openList(list: EventList) {
        startActivity(Intent(this, ArchiveActivity::class.java).putExtra("list", list.name))
    }

    private fun showVoiceCommands() {
        val examples = column().apply {
            setPadding(dp(20), 0, dp(20), dp(12))
            val locale = java.util.Locale.forLanguageTag(AppLanguages(this@MainActivity).recognitionTag)
            val guide = forLocale(locale).resources
            fill(label(locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }, SIZE_BODY, MUTED))
            for ((heading, group) in voiceSections) {
                val phrases = guide.getStringArray(group)
                fill(sectionHeader(getString(heading)))
                phrases.forEach { fill(label(it, SIZE_BODY, INK).apply { setPadding(0, dp(4), 0, dp(6)) }) }
            }
        }
        AlertDialog.Builder(this).setTitle(getString(R.string.commands)).setView(scroll(examples))
            .setPositiveButton(getString(R.string.close), null).show()
    }

    private companion object {
        const val LISTS = 1
        const val FILES = 2
        const val APP = 3
    }
}
