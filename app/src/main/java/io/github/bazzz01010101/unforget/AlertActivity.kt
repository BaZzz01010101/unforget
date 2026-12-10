package io.github.bazzz01010101.unforget

import android.graphics.drawable.AnimatedVectorDrawable
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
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
        // A ringing reminder takes the whole screen in the dark bar colour; details stay light.
        val ringing = reminder.fired
        val root = column().apply { setBackgroundColor(if (ringing) DARK else BG) }
        root.fill(toolbar(if (ringing) "Напоминание" else "Детали", iconButton(R.drawable.ic_close, "Закрыть") { finish() }))
        val details = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(32), dp(24), dp(32))
            if (ringing) addView(badge(), LinearLayout.LayoutParams(dp(72), dp(72)).apply { bottomMargin = dp(24) })
            fill(label(reminder.title, SIZE_HEADLINE, if (ringing) WHITE else INK, medium = true).apply {
                gravity = Gravity.CENTER
            })
            fill(label(Formats.dateTime(reminder.eventAt), SIZE_LARGE, if (ringing) ON_DARK_MUTED else MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, 0)
            })
            if (!ringing && reminder.nextAlertAt != reminder.eventAt) {
                fill(label("Сигнал · ${Formats.dateTime(reminder.nextAlertAt)}", SIZE_BODY, MUTED).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(4), 0, 0)
                })
            }
        }
        val stage = FrameLayout(this).apply {
            addView(scroll(details), FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
            if (snoozeOpen && reminder.fired && (!locked || revealed)) {
                addView(View(this@AlertActivity).apply {
                    setBackgroundColor(SCRIM)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setOnClickListener { closeSnooze() }
                }, FrameLayout.LayoutParams(-1, -1))
                val bounds = windowManager.currentWindowMetrics.bounds
                addView(snoozePanel(reminder), FrameLayout.LayoutParams(
                    minOf(dp(300), (bounds.width() * 0.82f).toInt()),
                    minOf(dp(360), (bounds.height() * 0.57f).toInt()),
                    Gravity.BOTTOM or Gravity.START
                ).apply {
                    leftMargin = dp(16)
                    topMargin = dp(16)
                    bottomMargin = dp(16)
                })
            }
        }
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        if (ringing) root.addDivider(onDark = true)
        val footer = FrameLayout(this)
        footer.addView(if (locked && !revealed) unlockBar {
            revealed = true
            footer.removeAllViews()
            footer.addView(actionBar(reminder))
        } else actionBar(reminder))
        root.addView(footer, LinearLayout.LayoutParams(-1, dp(72)))
        page(root, bottom = DARK)
    }

    private fun badge() = FrameLayout(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(DARK_RAISED)
        }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(ImageView(this@AlertActivity).apply {
            setImageResource(R.drawable.ic_notification)
            imageTintList = ColorStateList.valueOf(ACCENT_ON_DARK)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
    }

    private fun actionBar(reminder: Reminder) = row().apply {
        setBackgroundColor(DARK)
        setPadding(dp(8), 0, dp(8), 0)
        when {
            reminder.fired -> barAction(R.drawable.ic_snooze, "Отложить") {
                if (snoozeOpen) closeSnooze() else {
                    customMinutes = 5
                    snoozeOpen = true
                    draw()
                }
            }
            else -> barAction(R.drawable.ic_next_day, "+1 день", "Перенести на день вперёд") { move(false) }
        }
        barAction(R.drawable.ic_check, "Завершить") {
            current()?.let(alarms::finish)
            finish()
        }
        barAction(R.drawable.ic_edit, "Изменить") {
            openEditor(EditorActivity.intent(this@AlertActivity, id = reminder.id))
        }
    }

    /** One action of the bottom bar: an icon with its name under it. */
    private fun LinearLayout.barAction(icon: Int, text: String, description: String = text, action: () -> Unit) {
        addView(column().apply {
            gravity = Gravity.CENTER
            background = listPress(onDark = true)
            contentDescription = description
            setOnClickListener { action() }
            addView(ImageView(context).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(WHITE)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(label(text, SIZE_SMALL, WHITE, medium = true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(4), dp(6), dp(4), 0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
        }, LinearLayout.LayoutParams(0, dp(72), 1f))
    }

    /** On the lock screen the actions sit behind a swipe, so a pocket touch cannot dismiss the alert. */
    @SuppressLint("ClickableViewAccessibility") // The track also reacts to clicks, which TalkBack uses.
    private fun unlockBar(onReveal: () -> Unit) = FrameLayout(this).apply {
        setBackgroundColor(DARK)
        setPadding(dp(16), dp(8), dp(16), dp(8))
        val hint = ImageView(this@AlertActivity).apply {
            setImageResource(R.drawable.ic_swipe)
            scaleType = ImageView.ScaleType.CENTER
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val motion = hint.drawable as AnimatedVectorDrawable
        hint.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                if (ValueAnimator.areAnimatorsEnabled()) motion.start()
            }
            override fun onViewDetachedFromWindow(view: View) = motion.stop()
        })
        fun returnToCenter() {
            hint.animate().translationX(0f).withEndAction {
                if (hint.isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) motion.start()
            }.start()
        }
        val track = FrameLayout(this@AlertActivity).apply {
            background = surface(DARK_RAISED, 28)
            contentDescription = "Смахни влево или вправо, чтобы показать действия"
            addView(hint, FrameLayout.LayoutParams(-1, -1))
            setOnClickListener { onReveal() }
            var startX = 0f
            var startY = 0f
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        motion.stop()
                        hint.animate().cancel()
                        startX = event.x
                        startY = event.y
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val limit = view.width / 3f
                        hint.translationX = (event.x - startX).coerceIn(-limit, limit)
                    }
                    MotionEvent.ACTION_UP -> {
                        val distance = abs(event.x - startX)
                        if (distance >= dp(56) && distance > abs(event.y - startY)) view.performClick()
                        else returnToCenter()
                    }
                    MotionEvent.ACTION_CANCEL -> returnToCenter()
                }
                true
            }
        }
        addView(track, FrameLayout.LayoutParams(-1, dp(56)))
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
        background = surface(DARK_RAISED, 16)
        clipToOutline = true
        elevation = dp(8).toFloat()
        isClickable = true
        val presets = column().apply {
            setPadding(0, dp(8), 0, dp(8))
            fill(snoozeOption("Завтра") { closeSnooze(); move(true) })
            for (minutes in listOf(360L, 120L, 60L, 30L, 20L, 5L)) {
                fill(snoozeOption(Formats.duration(minutes)) { delay(minutes) })
            }
        }
        addView(scroll(presets), LinearLayout.LayoutParams(0, -1, 1f))
        addView(divider(onDark = true), LinearLayout.LayoutParams(dp(1), -1))
        val scale = (5..15).toList() + (20..720 step 5)
        val value = label(Formats.duration(customMinutes.toLong()), SIZE_BODY, ACCENT_ON_DARK, medium = true).apply {
            gravity = Gravity.CENTER
        }
        val slider = SeekBar(this@AlertActivity).apply {
            max = scale.lastIndex
            progress = scale.indexOf(customMinutes).coerceAtLeast(0)
            rotation = -90f
            thumbTintList = ColorStateList.valueOf(ACCENT_ON_DARK)
            progressTintList = thumbTintList
            progressBackgroundTintList = ColorStateList.valueOf(ON_DARK_MUTED)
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
            setPadding(0, dp(12), 0, dp(12))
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
            addView(button("ОК", ButtonStyle.FILLED, onDark = true) { delay(customMinutes.toLong()) }.apply {
                contentDescription = "Отложить на выбранное время"
            }, LinearLayout.LayoutParams(-2, dp(48)))
        }, LinearLayout.LayoutParams(dp(88), -1))
    }

    private fun snoozeOption(text: String, action: () -> Unit) = label(text, SIZE_LARGE, WHITE).apply {
        minHeight = dp(48)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), 0, dp(12), 0)
        background = listPress(onDark = true)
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
            startActivityForResult(editor, EDIT_REMINDER)
            return
        }
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { startActivityForResult(editor, EDIT_REMINDER) }
        })
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == EDIT_REMINDER && resultCode == RESULT_OK) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            ))
            finish()
        }
    }

    companion object {
        private const val EDIT_REMINDER = 1
        private const val SCRIM = 0x66000000

        internal fun intent(context: Context, id: Int, fromList: Boolean = false) =
            Intent(context, AlertActivity::class.java).putExtra(EXTRA_ID, id).putExtra("fromList", fromList)
    }
}
