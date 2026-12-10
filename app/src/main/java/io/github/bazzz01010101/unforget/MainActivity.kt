package io.github.bazzz01010101.unforget

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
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
        actions = toolbar()
        root.fill(actions)
        list = column().apply { setPadding(dp(16), dp(4), dp(16), dp(96)) }
        val content = FrameLayout(this)
        content.addView(scroll(list), FrameLayout.LayoutParams(-1, -1))
        val microphone = ImageButton(this).apply {
            setImageResource(R.drawable.ic_voice)
            imageTintList = ColorStateList.valueOf(WHITE)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Продиктовать напоминание"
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
        if (selected.isEmpty()) {
            actions.toolbarTitle("Unforget")
            actions.addView(iconButton(R.drawable.ic_add, "Новое напоминание") { startActivity(EditorActivity.intent(this)) })
            actions.addView(iconButton(R.drawable.ic_timer, "Быстрый таймер") {
                startActivity(Intent(this, QuickTimersActivity::class.java))
            })
            val menu = iconButton(R.drawable.ic_menu, "Меню") {}
            menu.setOnClickListener {
                PopupMenu(this, menu).apply {
                    menuItems(this)
                    show()
                }
            }
            actions.addView(menu)
        } else {
            actions.toolbarTitle("Выбрано: ${selected.size}", iconButton(R.drawable.ic_close, "Снять выделение") {
                selected.clear()
                draw()
            })
            actions.addView(iconButton(R.drawable.ic_next_day, "Перенести на день вперёд") { moveSelected(records) }
                .available(records.any { it.id in selected && !it.timer }))
            actions.addView(iconButton(R.drawable.ic_check, "Завершить") {
                records.filter { it.id in selected }.forEach(alarms::finish)
                selected.clear()
                draw()
            })
        }
        list.removeAllViews()
        countdowns.clear()
        signals.clear()
        val missing = missingDelivery()
        if (missing.isNotEmpty()) {
            list.addView(notice("Напоминания могут не прийти", "Нет доступа: ${missing.joinToString()}", "Настроить") {
                permissions()
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }
        if (records.isEmpty()) {
            list.fill(emptyState())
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

    private fun missingDelivery(): List<String> {
        val notifications = getSystemService(NotificationManager::class.java)
        return buildList {
            if (!notifications.areNotificationsEnabled()) add("уведомления")
            if (!alarms.hasExactAccess()) add("точные сигналы")
            if (Build.VERSION.SDK_INT >= 34 && !notifications.canUseFullScreenIntent()) add("полноэкранные сигналы")
        }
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
        fill(label("Пока нет напоминаний", SIZE_LARGE, INK, medium = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })
        fill(label("Нажми +, чтобы добавить напоминание, или продиктуй его кнопкой с микрофоном.", SIZE_BODY, MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })
    }

    private fun section(name: String, records: List<Reminder>) {
        list.fill(sectionHeader(name))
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
                background = ripple(surface(if (chosen) PALE else SURFACE, 12, edge), null)
                setOnClickListener { startActivity(AlertActivity.intent(this@MainActivity, reminder.id, fromList = true)) }
            }
            card.addView(CheckBox(this).apply {
                isChecked = chosen
                contentDescription = "Выбрать: ${reminder.title}"
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected.add(reminder.id) else selected.remove(reminder.id)
                    draw()
                }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            val summary = column().apply {
                setPadding(dp(4), 0, dp(8), 0)
                fill(label(reminder.title, SIZE_LARGE, INK).apply {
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
            if (reminder.timer) {
                card.addView(iconButton(R.drawable.ic_close, "Отменить таймер", MUTED, onDark = false) {
                    alarms.finish(reminder)
                })
            }
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun updateSignal(reminder: Reminder, view: TextView, now: Long) {
        val remaining = reminder.nextAlertAt - now
        val text = when {
            remaining in 1L until 60_000L -> "Сигнал меньше чем через минуту"
            remaining in 60_000L until 3_600_000L -> {
                val minutes = ((remaining + 59_999) / 60_000).coerceAtMost(59)
                "Сигнал через $minutes мин"
            }
            reminder.nextAlertAt != reminder.eventAt -> "Сигнал · ${Formats.dateTime(reminder.nextAlertAt)}"
            else -> null
        }
        view.visibility = if (text == null) View.GONE else View.VISIBLE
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
        if (missed > 0) {
            message("Сигнал уже прошёл у ${Formats.count(missed, "напоминания", "напоминаний", "напоминаний")}. Измени их по одному.")
        }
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
            PackageManager.PERMISSION_GRANTED && !getPreferences(MODE_PRIVATE).getBoolean("asked", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            return
        }
        val packageUri = Uri.parse("package:$packageName")
        val notifications = getSystemService(NotificationManager::class.java)
        val options = mutableListOf(Triple("Уведомления", notifications.areNotificationsEnabled(),
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)))
        if (Build.VERSION.SDK_INT >= 31) {
            options += Triple("Точные сигналы", alarms.hasExactAccess(),
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri))
        }
        if (Build.VERSION.SDK_INT >= 34) {
            options += Triple("Полноэкранные сигналы", notifications.canUseFullScreenIntent(),
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri))
        }
        val content = column().apply { setPadding(0, dp(8), 0, 0) }
        val dialog = AlertDialog.Builder(this).setTitle("Доставка напоминаний").setView(content)
            .setNegativeButton("Закрыть", null).create()
        for ((name, granted, settings) in options) {
            val line = line(name, if (granted) "Включено" else "Выключено") {
                dialog.dismiss()
                try { startActivity(settings) } catch (_: ActivityNotFoundException) {
                    message("Настройка недоступна на этом устройстве")
                }
            }
            line.view.setPadding(dp(24), dp(10), dp(24), dp(10))
            line.valueColor(if (granted) MUTED else ALERT)
            content.fill(line.view)
        }
        dialog.show()
    }
}
