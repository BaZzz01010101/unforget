package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.widget.LinearLayout
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

class AlertActivity : Activity() {
    private val store by lazy { ReminderStore(this) }
    private val alarms by lazy { ReminderAlarms(this) }
    private var revealed = false
    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = draw()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        revealed = state?.getBoolean("revealed") ?: false
        if (!intent.getBooleanExtra("fromList", false)) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        revealed = false
        draw()
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(changes, IntentFilter(ACTION_REFRESH), RECEIVER_NOT_EXPORTED)
        else registerReceiver(changes, IntentFilter(ACTION_REFRESH))
    }

    override fun onStop() {
        unregisterReceiver(changes)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        draw()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putBoolean("revealed", revealed)
        super.onSaveInstanceState(state)
    }

    private fun current() = store.find(intent.getIntExtra(EXTRA_ID, 0))

    private fun draw() {
        val reminder = current()
        if (reminder == null) {
            finish()
            return
        }
        val fromList = intent.getBooleanExtra("fromList", false)
        val locked = !fromList && getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val root = column().apply { setBackgroundColor(BG) }
        root.fill(toolbar(if (reminder.fired) "Напоминание" else "Детали").apply {
            if (!locked || revealed) addView(button("Закрыть") { finish() })
        })
        val details = column().apply {
            setPadding(dp(20), dp(26), dp(20), dp(20))
            fill(label(if (reminder.timer) "Быстрый таймер" else "Время события", 13f, MUTED, true))
            fill(label(Formats.dateTime(reminder.eventAt), 29f, INK, true))
            if (reminder.nextAlertAt != reminder.eventAt) {
                fill(label("Следующий сигнал · ${Formats.dateTime(reminder.nextAlertAt)}", 16f, TEAL))
            }
            fill(label(reminder.title, 24f, INK, true).apply { setPadding(0, dp(22), 0, 0) })
        }
        root.addView(scroll(details), LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = row().apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(8))
            setBackgroundColor(DARK)
        }
        if (locked && !revealed) {
            val swipe = button("↔  Свайпните для действий") { reveal() }
            var start = 0f
            swipe.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { start = event.rawX; true }
                    MotionEvent.ACTION_MOVE -> true
                    MotionEvent.ACTION_UP -> {
                        if (abs(event.rawX - start) >= dp(56)) swipe.performClick()
                        true
                    }
                    else -> true
                }
            }
            bar.weight(swipe)
        } else {
            if (reminder.fired) bar.weight(button("Отложить") { snooze() })
            else if (!reminder.timer) bar.weight(button("+1 день") { move(false) })
            bar.weight(button(if (reminder.timer && !reminder.fired) "Отмена" else "⚑ Завершить", true) {
                current()?.let(alarms::finish)
                finish()
            })
            if (!reminder.timer) bar.weight(button("Изменить") {
                openEditor(EditorActivity.intent(this, id = reminder.id))
            })
        }
        root.fill(bar)
        page(root)
    }

    private fun reveal() {
        revealed = true
        draw()
    }

    private fun snooze() {
        val reminder = current() ?: return
        val body = column().apply { setPadding(dp(18), 0, dp(18), dp(8)) }
        val dialog = AlertDialog.Builder(this).setTitle("Отложить сигнал").setView(scroll(body))
            .setNegativeButton("Отмена", null).create()
        listOf(5, 20, 30, 60, 120, 360).chunked(3).forEach { group ->
            body.fill(row().apply {
                group.forEach { minutes ->
                    weight(button(Formats.duration(minutes.toLong())) {
                        dialog.dismiss()
                        delay(minutes.toLong())
                    })
                }
            })
        }
        if (!reminder.timer) body.fill(button("Завтра в исходное время") { dialog.dismiss(); move(true) })
        body.fill(button("Свой интервал") {
            dialog.dismiss()
            showDurationPicker("Отложить сигнал", 20, "Отложить") { delay(it.toLong()) }
        })
        dialog.show()
        sizePopup(dialog)
    }

    private fun delay(minutes: Long) {
        val reminder = current() ?: return
        if (alarms.update(reminder.snooze(Instant.now(), minutes))) finish()
    }

    private fun move(tomorrow: Boolean) {
        val reminder = current() ?: return
        val zone = ZoneId.systemDefault()
        val base = if (tomorrow) LocalDate.now(zone) else Instant.ofEpochMilli(reminder.eventAt).atZone(zone).toLocalDate()
        val date = base.plusDays(1)
        val updated = reminder.moveToDay(date, zone)
        if (updated.nextAlertAt <= System.currentTimeMillis()) {
            openEditor(EditorActivity.intent(this, id = reminder.id, proposedDate = date))
        } else if (alarms.update(updated)) {
            finish()
        }
    }

    private fun openEditor(editor: Intent) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            startActivity(editor)
            return
        }
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { startActivity(editor) }
        })
    }

    companion object {
        internal fun intent(context: Context, id: Int, fromList: Boolean = false) =
            Intent(context, AlertActivity::class.java).putExtra(EXTRA_ID, id).putExtra("fromList", fromList)
    }
}
