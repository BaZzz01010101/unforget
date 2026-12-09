package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.content.res.ColorStateList
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.SeekBar
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

class AlertActivity : Activity() {
    private val store by lazy { ReminderStore(this) }
    private val alarms by lazy { ReminderAlarms(this) }
    private var revealed = false
    private val changes = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ReminderStore.RECORDS) draw()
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
        store.observe(changes)
    }

    override fun onStop() {
        store.stopObserving(changes)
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
            addView(toolbarAction(R.drawable.ic_close, "Закрыть") { finish() }.apply { background = ripple(DARK) })
        })
        val details = column().apply {
            setPadding(dp(20), dp(26), dp(20), dp(20))
            fill(label(reminder.title, 26f, INK, true).apply { setPadding(0, 0, 0, dp(12)) })
            fill(label(Formats.dateTime(reminder.eventAt), 22f, INK, true))
        }
        root.addView(scroll(details), LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = if (locked && !revealed) unlockBar() else row().apply {
            gravity = Gravity.CENTER
            setBackgroundColor(DARK)
            when {
                reminder.fired -> alertAction(R.drawable.ic_notification, "Отложить") { snooze() }
                !reminder.timer -> alertAction(R.drawable.ic_notification, "Перенести на день") { move(false) }
            }
            val cancelTimer = reminder.timer && !reminder.fired
            alertAction(if (cancelTimer) R.drawable.ic_close else R.drawable.ic_flag,
                if (cancelTimer) "Отменить таймер" else "Завершить") {
                current()?.let(alarms::finish)
                finish()
            }
            if (!reminder.timer) alertAction(R.drawable.ic_edit, "Изменить") {
                openEditor(EditorActivity.intent(this@AlertActivity, id = reminder.id))
            }
        }
        root.fill(bar)
        page(root)
    }

    private fun LinearLayout.alertAction(icon: Int, description: String, action: () -> Unit) {
        val button = toolbarAction(icon, description, action).apply {
            setPadding(dp(8), dp(12), dp(8), dp(12))
            background = ripple(DARK)
        }
        addView(button, LinearLayout.LayoutParams(0, dp(64), 1f))
    }

    private fun unlockBar() = column().apply {
        setBackgroundColor(DARK)
        setPadding(dp(20), dp(8), dp(20), dp(6))
        fill(label("Сдвиньте в любую сторону", 14f, WHITE).apply { gravity = Gravity.CENTER })
        fill(SeekBar(this@AlertActivity).apply {
            max = 200
            progress = 100
            minHeight = dp(44)
            thumbTintList = ColorStateList.valueOf(WHITE)
            progressTintList = ColorStateList.valueOf(0xff8292a5.toInt())
            contentDescription = "Показать действия напоминания"
            setAccessibilityDelegate(object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                }

                override fun performAccessibilityAction(host: View, action: Int, arguments: Bundle?): Boolean {
                    if (action != AccessibilityNodeInfo.ACTION_CLICK) {
                        return super.performAccessibilityAction(host, action, arguments)
                    }
                    reveal()
                    return true
                }
            })
            var startX = 0f
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> startX = event.x
                    MotionEvent.ACTION_UP -> {
                        if (abs(event.x - startX) >= dp(56)) {
                            view.performClick()
                            reveal()
                        }
                        post { progress = 100 }
                    }
                    MotionEvent.ACTION_CANCEL -> post { progress = 100 }
                }
                false
            }
        })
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
            showDurationPicker("Отложить сигнал", 20, "Отложить", (5..15).toList() + (20..720 step 5)) { delay(it.toLong()) }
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
