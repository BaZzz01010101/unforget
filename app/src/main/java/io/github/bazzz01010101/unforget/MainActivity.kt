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
import android.view.Menu
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.PopupMenu
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

class MainActivity : LocalizedActivity() {
    private val selected = linkedSetOf<Int>()
    private val countdowns = mutableMapOf<Reminder, TextView>()
    private val signals = mutableMapOf<Reminder, TextView>()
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
            countdowns.forEach { (timer, label) -> label.text = description(timer) }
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
        content.addView(scroll(list), FrameLayout.LayoutParams(-1, -1))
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
        content.addView(microphone, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(16)
            bottomMargin = dp(16)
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
            menu.setOnClickListener {
                PopupMenu(this, menu).apply {
                    setForceShowIcon(true)
                    this.menu.setGroupDividerEnabled(true)
                    menuItems(this)
                    show()
                }
            }
            actions.addView(menu)
        } else {
            actions.toolbarTitle(getString(R.string.selected, selected.size), iconButton(R.drawable.ic_close, getString(R.string.deselect)) {
                selected.clear()
                draw()
            })
            val move = iconButton(R.drawable.ic_next_day, getString(R.string.move)) {}
            move.setOnClickListener { showMovePanel(move) }
            actions.addView(move)
            // A repeating event finishes only this time; deleting it ends the whole series.
            actions.addView(iconButton(R.drawable.ic_check, getString(R.string.notification_finish)) {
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
        list.removeAllViews()
        countdowns.clear()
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
                setPadding(dp(4), 0, dp(8), 0)
                fill(label(formats.title(reminder), SIZE_LARGE, INK).apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                })
                val timing = label(description(reminder), SIZE_BODY, if (reminder.fired) ALERT else MUTED,
                    medium = reminder.fired).apply { setPadding(0, dp(2), 0, 0) }
                fill(timing)
                if (reminder.timer && !reminder.fired) countdowns[reminder] = timing
                if (!reminder.timer) {
                    val signal = label("", SIZE_SMALL, MUTED).apply { setPadding(0, dp(2), 0, 0) }
                    signals[reminder] = signal
                    updateSignal(reminder, signal, System.currentTimeMillis())
                    fill(signal)
                }
            }
            card.weight(summary)
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
    }

    private fun updateSignal(reminder: Reminder, view: TextView, now: Long) {
        val text = formats.countdown(reminder.nextAlertAt - now)?.let { getString(R.string.alert_in, it) }
            ?: getString(R.string.alert_at, formats.dateTime(reminder.nextAlertAt)).takeIf { reminder.nextAlertAt != reminder.eventAt }
        view.visibility = if (text == null) View.GONE else View.VISIBLE
        if (text != null && view.text != text) view.text = text
    }

    private fun description(reminder: Reminder): String {
        if (reminder.fired) return if (reminder.timer) getString(R.string.timer_rang) else formats.dateTime(reminder.eventAt)
        if (!reminder.timer) return listOfNotNull(formats.dateTime(reminder.eventAt),
            reminder.recurrence.takeUnless { it == Recurrence.ONCE }?.let(formats::recurrence)).joinToString(" · ")
        val remaining = reminder.nextAlertAt - System.currentTimeMillis()
        if (remaining in 1L until 60_000L) return getString(R.string.seconds_short, Formats.secondsLeft(remaining))
        val seconds = ceil(remaining / 1000.0).toLong().coerceAtLeast(0)
        return when (seconds) {
            0L -> getString(R.string.timer_expired)
            else -> "%02d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
        }
    }

    private fun showMovePanel(anchor: View) {
        val bounds = windowManager.currentWindowMetrics.bounds
        val popup = PopupWindow(this)
        popup.contentView = intervalPanel(IntervalMode.MOVE, 1440) { minutes ->
            popup.dismiss()
            moveSelected(store.all(), minutes)
        }
        popup.width = minOf(dp(320), bounds.width() - dp(16))
        val point = IntArray(2)
        anchor.getLocationOnScreen(point)
        popup.height = minOf(dp(420), (bounds.bottom - point[1] - anchor.height - dp(40)).coerceAtLeast(dp(96)))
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
            else if (alarms.update(it)) selected.remove(it.id)
        }
        if (missed > 0) {
            message(getString(R.string.missed, missed))
        }
        draw()
    }

    /** The overflow menu in three groups: the other lists, events in files, and the app itself. */
    private fun menuItems(popup: PopupMenu) {
        fun item(group: Int, title: String, icon: Int, action: () -> Unit) {
            popup.menu.add(group, Menu.NONE, Menu.NONE, title).apply {
                setIcon(icon)
                iconTintList = ColorStateList.valueOf(MUTED)
                setOnMenuItemClickListener { action(); true }
            }
        }
        item(LISTS, getString(EventList.COMPLETED.label), R.drawable.ic_check) { openList(EventList.COMPLETED) }
        item(LISTS, getString(EventList.TRASH.label), R.drawable.ic_delete) { openList(EventList.TRASH) }
        item(FILES, getString(R.string.export_events), R.drawable.ic_export) { files.export() }
        item(FILES, getString(R.string.import_events), R.drawable.ic_import) { files.import() }
        item(APP, getString(R.string.settings), R.drawable.ic_settings) { startActivity(Intent(this, SettingsActivity::class.java)) }
        item(APP, getString(R.string.commands), R.drawable.ic_voice, ::showVoiceCommands)
    }

    private fun openList(list: EventList) {
        startActivity(Intent(this, ArchiveActivity::class.java).putExtra("list", list.name))
    }

    private fun showVoiceCommands() {
        val examples = column().apply {
            setPadding(dp(20), 0, dp(20), dp(12))
            for ((heading, phrases) in listOf(
                getString(R.string.time) to listOf("Через 15 минут проверить почту", "Завтра в семь утра позвонить",
                    "Завтра вечером в 7 позвонить", "Через 3 дня в 10 позвонить", "Через два месяца в 10 продлить полис"),
                getString(R.string.advance) to listOf("Во вторник в 13:00 встреча, предупреди за полчаса"),
                "Повторы" to listOf("Каждое утро в 8 зарядка", "По будням в 18 проверить почту",
                    "По понедельникам и пятницам в 9 спорт", "По выходным в 10 рынок",
                    "Каждые 2 недели в субботу в 10 уборка", "Каждые 3 дня полить цветы",
                    "Каждый год 5 марта в 12 поздравить Анну"),
                "В течение дня" to listOf("Каждый час с 9 до 18 сделать перерыв",
                    "Каждые полчаса пить воду", "Принять таблетки в 13:00, повторять каждые 4 часа"),
                "Числа и дни месяца" to listOf("Каждое 15 число в 10 оплатить интернет",
                    "В первый понедельник месяца в 10 планёрка", "В последний день месяца в 18 снять показания",
                    "В предпоследний рабочий день месяца в 10 проверить счета")
            )) {
                fill(sectionHeader(heading))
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
