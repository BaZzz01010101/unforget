package io.github.bazzz01010101.unforget

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

class MainActivity : Activity() {
    private val selected = linkedSetOf<Int>()
    private val countdowns = mutableMapOf<Reminder, TextView>()
    private val signals = mutableMapOf<Reminder, TextView>()
    private lateinit var list: LinearLayout
    private lateinit var actions: LinearLayout
    private val store by lazy { ReminderStore(this) }
    private val alarms by lazy { ReminderAlarms(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            countdowns.forEach { (timer, label) -> label.text = description(timer) }
            val now = System.currentTimeMillis()
            signals.forEach { (reminder, view) -> updateSignal(reminder, view, now) }
            handler.postDelayed(this, if (countdowns.isEmpty()) 5_000 else 1_000)
        }
    }
    private val changes = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ReminderStore.RECORDS) draw()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        state?.getIntegerArrayList("selected")?.let(selected::addAll)
        val root = column().apply { setBackgroundColor(BG) }
        actions = toolbar("Unforget")
        root.fill(actions)
        list = column().apply { setPadding(dp(9), dp(4), dp(9), dp(82)) }
        val content = android.widget.FrameLayout(this)
        content.addView(scroll(list), android.widget.FrameLayout.LayoutParams(-1, -1))
        val microphone = toolbarAction(R.drawable.ic_voice, "Диктовать напоминание") {
            startActivity(EditorActivity.intent(this, voice = true))
        }.apply {
            background = ripple(ACCENT, 18)
            elevation = dp(3).toFloat()
        }
        content.addView(microphone, android.widget.FrameLayout.LayoutParams(dp(54), dp(54),
            Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(16)
            bottomMargin = dp(16)
        })
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        page(root)
        alarms.restore()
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
        super.onSaveInstanceState(state)
    }

    private fun draw() {
        val records = store.all()
        selected.retainAll(records.map { it.id }.toSet())
        actions.removeAllViews()
        val heading = if (selected.isEmpty()) "Unforget" else "Выбрано: ${selected.size}"
        actions.addView(label(heading, if (selected.isEmpty()) 22f else 15f, WHITE, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (selected.isEmpty()) {
            actions.addView(toolbarAction(R.drawable.ic_add, "Новая задача") { startActivity(EditorActivity.intent(this)) })
            actions.addView(toolbarAction(R.drawable.ic_notification, "Быстрый таймер") {
                startActivity(Intent(this, QuickTimersActivity::class.java))
            })
            val menu = toolbarAction(R.drawable.ic_menu, "Меню") {}
            menu.setOnClickListener {
                PopupMenu(this, menu).apply {
                    menuItems(this)
                    show()
                }
            }
            actions.addView(menu)
        } else {
            actions.addView(button("+1 день") { moveSelected(records) }.apply {
                isEnabled = records.any { it.id in selected && !it.timer }
            })
            actions.addView(button("⚑ Завершить") {
                records.filter { it.id in selected }.forEach(alarms::finish)
                selected.clear()
                draw()
            })
            actions.addView(toolbarAction(R.drawable.ic_close, "Снять выделение") { selected.clear(); draw() })
        }
        list.removeAllViews()
        countdowns.clear()
        signals.clear()
        val notifications = getSystemService(NotificationManager::class.java)
        val fullScreenAccess = Build.VERSION.SDK_INT < 34 || notifications.canUseFullScreenIntent()
        if (!alarms.hasExactAccess() || !notifications.areNotificationsEnabled() || !fullScreenAccess) {
            list.fill(button("Настроить доставку напоминаний") { permissions() })
        }
        if (records.isEmpty()) {
            list.fill(label("Пока нет напоминаний", 19f, MUTED).apply {
                setPadding(dp(5), dp(20), 0, 0)
            })
            return
        }
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val sorted = records.sortedWith(compareBy<Reminder>({ !it.fired }, { it.eventAt }))
        val current = sorted.filter { it.timer || it.fired || !Instant.ofEpochMilli(it.eventAt).atZone(zone).toLocalDate().isAfter(today) }
        val later = sorted.filterNot { it in current }
        if (current.isNotEmpty()) section("Ближайшие", current)
        if (later.isNotEmpty()) section("Позже", later)
    }

    private fun section(name: String, records: List<Reminder>) {
        list.fill(label(name, 13f, MUTED, true).apply { setPadding(dp(5), dp(10), 0, dp(5)) })
        records.forEach { reminder ->
            val card = row().apply {
                setPadding(dp(4), dp(6), dp(8), dp(6))
                background = surface(if (reminder.id in selected) PALE else WHITE)
            }
            val checkbox = CheckBox(this).apply {
                isChecked = reminder.id in selected
                contentDescription = "Выбрать: ${reminder.title}"
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected.add(reminder.id) else selected.remove(reminder.id)
                    draw()
                }
            }
            card.addView(checkbox, LinearLayout.LayoutParams(dp(44), dp(48)))
            val summary = column().apply {
                fill(label(reminder.title, 18f, INK))
                val timing = label(description(reminder), 14f, MUTED)
                fill(timing)
                if (reminder.timer && !reminder.fired) countdowns[reminder] = timing
                if (!reminder.timer) {
                    val signal = label("", 13f, ACCENT)
                    signals[reminder] = signal
                    updateSignal(reminder, signal, System.currentTimeMillis())
                    fill(signal)
                }
                setOnClickListener { startActivity(AlertActivity.intent(this@MainActivity, reminder.id, fromList = true)) }
            }
            card.weight(summary)
            if (reminder.timer) card.addView(button("Отмена") { alarms.finish(reminder) })
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) })
        }
    }

    private fun updateSignal(reminder: Reminder, view: TextView, now: Long) {
        val remaining = reminder.nextAlertAt - now
        val text = when {
            remaining in 1L until 60_000L -> "Следующий сигнал меньше чем через минуту"
            remaining in 60_000L until 3_600_000L -> {
                val minutes = ((remaining + 59_999) / 60_000).coerceAtMost(59)
                "Следующий сигнал через $minutes мин"
            }
            reminder.nextAlertAt != reminder.eventAt -> "Следующий сигнал · ${Formats.dateTime(reminder.nextAlertAt)}"
            else -> null
        }
        view.visibility = if (text == null) android.view.View.GONE else android.view.View.VISIBLE
        if (text != null && view.text != text) view.text = text
    }

    private fun description(reminder: Reminder): String {
        if (reminder.fired) return if (reminder.timer) "Таймер сработал" else Formats.dateTime(reminder.eventAt)
        if (!reminder.timer) return Formats.dateTime(reminder.eventAt)
        val seconds = ceil((reminder.nextAlertAt - System.currentTimeMillis()) / 1000.0).toLong().coerceAtLeast(0)
        return if (seconds == 0L) "Таймер истёк" else "%02d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    }

    private fun moveSelected(records: List<Reminder>) {
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val changes = records.filter { it.id in selected && !it.timer }.map {
            val current = Instant.ofEpochMilli(it.eventAt).atZone(zone).toLocalDate()
            it.moveToDay(current.plusDays(1), zone)
        }
        if (changes.size == 1 && changes.single().nextAlertAt <= now.toEpochMilli()) {
            val moved = changes.single()
            startActivity(EditorActivity.intent(this, id = moved.id, proposedDate = Instant.ofEpochMilli(moved.eventAt).atZone(zone).toLocalDate()))
            return
        }
        var missed = 0
        changes.forEach {
            if (it.nextAlertAt <= now.toEpochMilli()) missed++
            else if (alarms.update(it)) selected.remove(it.id)
        }
        if (missed > 0) message("У ${missed} задач сигнал уже прошёл. Измени время по одной.")
        draw()
    }

    private fun menuItems(popup: PopupMenu) {
        popup.menu.add("Настройки").setOnMenuItemClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }
        popup.menu.add("Доставка напоминаний").setOnMenuItemClickListener { permissions(); true }
    }

    private fun permissions() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED && !getPreferences(MODE_PRIVATE).getBoolean("asked", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            return
        }
        val packageUri = Uri.parse("package:$packageName")
        val notifications = getSystemService(NotificationManager::class.java)
        val options = mutableListOf("Уведомления" to Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        if (Build.VERSION.SDK_INT >= 31) {
            options += "Точные напоминания" to Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)
        }
        if (Build.VERSION.SDK_INT >= 34 && !notifications.canUseFullScreenIntent()) {
            options += "Полноэкранные напоминания" to Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri)
        }
        AlertDialog.Builder(this).setTitle("Доставка напоминаний")
            .setItems(options.map { it.first }.toTypedArray()) { _, index ->
                try { startActivity(options[index].second) } catch (_: android.content.ActivityNotFoundException) {
                    message("Настройка недоступна на этом устройстве")
                }
            }.setNegativeButton("Закрыть", null).show()
    }
}
