package io.github.bazzz01010101.unforget

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.content.res.ColorStateList
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.window.OnBackInvokedDispatcher
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

class AlertActivity : Activity() {
    private val store by lazy { ReminderStore(this) }
    private val alarms by lazy { ReminderAlarms(this) }
    private var revealed = false
    private var snoozeOpen = false
    private var customMinutes = 5
    private val changes = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ReminderStore.RECORDS) draw()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        revealed = state?.getBoolean("revealed") ?: false
        snoozeOpen = state?.getBoolean("snoozeOpen") ?: false
        customMinutes = state?.getInt("customMinutes", 5) ?: 5
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                if (snoozeOpen) closeSnooze() else finish()
            }
        }
        if (!intent.getBooleanExtra("fromList", false)) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        revealed = false
        snoozeOpen = false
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
        state.putBoolean("snoozeOpen", snoozeOpen)
        state.putInt("customMinutes", customMinutes)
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
            fill(label(reminder.title, 28f).apply {
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(14))
            })
            fill(label(Formats.dateTime(reminder.eventAt), 18f, MUTED).apply {
                gravity = Gravity.CENTER
            })
        }
        val stage = FrameLayout(this).apply {
            addView(scroll(details), FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            if (snoozeOpen && reminder.fired && (!locked || revealed)) {
                addView(View(this@AlertActivity).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setOnClickListener { closeSnooze() }
                }, FrameLayout.LayoutParams(-1, -1))
                addView(snoozePanel(reminder), FrameLayout.LayoutParams(
                    minOf(dp(300), (windowManager.currentWindowMetrics.bounds.width() * 0.82f).toInt()),
                    minOf(dp(360), (windowManager.currentWindowMetrics.bounds.height() * 0.57f).toInt()),
                    Gravity.BOTTOM or Gravity.START
                ).apply { topMargin = dp(8); bottomMargin = dp(8) })
            }
        }
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = if (locked && !revealed) unlockBar() else row().apply {
            gravity = Gravity.CENTER
            setBackgroundColor(DARK)
            when {
                reminder.fired -> alertAction(R.drawable.ic_notification, "Отложить") {
                    if (snoozeOpen) closeSnooze() else {
                        customMinutes = 5
                        snoozeOpen = true
                        draw()
                    }
                }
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

    private fun unlockBar() = row().apply {
        minimumHeight = dp(64)
        gravity = Gravity.CENTER
        setPadding(dp(18), 0, dp(18), 0)
        background = ripple(DARK)
        addView(label("↔", 34f, WHITE).apply {
            setPadding(0, 0, dp(16), 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        addView(label("Свайп для действий", 18f, WHITE).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        contentDescription = "Смахните влево или вправо, чтобы показать действия"
        setOnClickListener { reveal() }
        var startX = 0f
        var startY = 0f
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = event.x; startY = event.y }
                MotionEvent.ACTION_UP -> {
                    val distance = abs(event.x - startX)
                    if (distance >= dp(56) && distance > abs(event.y - startY)) view.performClick()
                }
            }
            true
        }
    }

    private fun reveal() {
        revealed = true
        draw()
    }

    @SuppressLint("GestureBackNavigation") // Android 11–12 use this callback.
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (snoozeOpen) closeSnooze() else super.onBackPressed()
    }

    private fun closeSnooze() {
        snoozeOpen = false
        draw()
    }

    private fun snoozePanel(reminder: Reminder) = row().apply {
        gravity = Gravity.BOTTOM
        setBackgroundColor(DARK)
        elevation = dp(4).toFloat()
        isClickable = true
        val presets = column().apply {
            if (!reminder.timer) fill(snoozeOption("Завтра") { closeSnooze(); move(true) })
            for (minutes in listOf(360L, 120L, 60L, 30L, 20L, 5L)) {
                fill(snoozeOption(Formats.duration(minutes)) { delay(minutes) })
            }
        }
        addView(scroll(presets), LinearLayout.LayoutParams(0, -1, 1f))
        val scale = TimerScale.values.filter { it >= 5 }
        val value = label(Formats.duration(customMinutes.toLong()), 16f, WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        val slider = SeekBar(this@AlertActivity).apply {
            max = scale.lastIndex
            progress = scale.indexOf(customMinutes).coerceAtLeast(0)
            rotation = -90f
            thumbTintList = ColorStateList.valueOf(0xff8bcdf3.toInt())
            progressTintList = thumbTintList
            contentDescription = "Длительность отсрочки"
            stateDescription = value.text
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
                    customMinutes = scale[progress]
                    val duration = Formats.duration(customMinutes.toLong())
                    value.text = duration
                    view.stateDescription = duration
                }

                override fun onStartTrackingTouch(view: SeekBar) = Unit
                override fun onStopTrackingTouch(view: SeekBar) = Unit
            })
        }
        addView(column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(0xff33465a.toInt())
            fill(value)
            addView(object : FrameLayout(this@AlertActivity) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val width = MeasureSpec.getSize(widthMeasureSpec)
                    val height = MeasureSpec.getSize(heightMeasureSpec)
                    slider.measure(MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY))
                    setMeasuredDimension(width, height)
                }

                override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                    val x = (width - slider.measuredWidth) / 2
                    val y = (height - slider.measuredHeight) / 2
                    slider.layout(x, y, x + slider.measuredWidth, y + slider.measuredHeight)
                }
            }.apply {
                clipChildren = false
                addView(slider)
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(toolbarAction(R.drawable.ic_check, "Отложить на выбранное время") {
                delay(customMinutes.toLong())
            }.apply { background = ripple(0xff33465a.toInt()) })
        }, LinearLayout.LayoutParams(dp(82), -1))
    }

    private fun snoozeOption(text: String, action: () -> Unit) = label(text, 18f, WHITE).apply {
        minHeight = dp(48)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), 0, dp(12), 0)
        background = ripple(DARK)
        setOnClickListener { action() }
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
