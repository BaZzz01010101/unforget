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
import android.window.OnBackInvokedDispatcher
import androidx.core.animation.doOnEnd
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

// Full-screen notifications must never reuse the details activity beneath an open editor.
class RingingActivity : AlertActivity() {
    override fun onResume() {
        super.onResume()
        showing = true
    }

    override fun onPause() {
        showing = false
        super.onPause()
    }

    companion object {
        internal var showing = false
            private set
    }
}

open class AlertActivity : LocalizedActivity() {
    private val store by lazy { ReminderStore(this) }
    private val alarms by lazy { ReminderAlarms(this) }
    private var revealed = false
    private var snoozeOpen = false
    private var customMinutes = 5
    private var pageIds = emptyList<Int>()
    private var carousel: AlertCarousel? = null
    private var picker: SnoozeLayer? = null
    private var transition: ValueAnimator? = null
    private val refreshSnooze = Runnable { draw() }
    private val changes = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ReminderStore.RECORDS) draw(animate = true)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (this is RingingActivity) DeliveryLog.record(this, "ALERT_CREATED", intent.getIntExtra(EXTRA_ID, 0))
        revealed = state?.getBoolean("revealed") ?: false
        snoozeOpen = state?.getBoolean("snoozeOpen") ?: false
        customMinutes = state?.getInt("customMinutes", 5) ?: 5
        state?.getInt(EXTRA_ID)?.let { intent.putExtra(EXTRA_ID, it) }
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                if (snoozeOpen) closeSnooze() else { silence(); finish() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (this is RingingActivity) DeliveryLog.record(this, "ALERT_NEW_INTENT", intent.getIntExtra(EXTRA_ID, 0))
        // A system launch must not replace the page or the open snooze panel.
        // An explicit tap on a child notification should select that reminder.
        if (intent.action?.startsWith("ring:") == true &&
            (transition != null || pageIds.size > 1) && current()?.fired == true) {
            draw()
            return
        }
        cancelTransition()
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
        cancelTransition()
        window.decorView.removeCallbacks(refreshSnooze)
        store.stopObserving(changes)
        super.onStop()
        if (this is RingingActivity) DeliveryLog.record(this, "ALERT_STOPPED", intent.getIntExtra(EXTRA_ID, 0))
    }

    override fun onResume() {
        super.onResume()
        if (this is RingingActivity) DeliveryLog.record(this, "ALERT_RESUMED", intent.getIntExtra(EXTRA_ID, 0))
        draw()
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putInt(EXTRA_ID, intent.getIntExtra(EXTRA_ID, 0))
        state.putBoolean("revealed", revealed)
        state.putBoolean("snoozeOpen", snoozeOpen)
        state.putInt("customMinutes", customMinutes)
        super.onSaveInstanceState(state)
    }

    private fun current() = store.find(intent.getIntExtra(EXTRA_ID, 0))

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        transition != null || super.dispatchTouchEvent(event)

    private fun cancelTransition() {
        transition?.removeAllListeners()
        transition?.cancel()
        transition = null
    }

    private fun play(motion: ValueAnimator) {
        motion.doOnEnd {
            transition = null
            draw()
        }
        transition = motion
        motion.start()
    }

    private fun draw(animate: Boolean = false, opening: Boolean = false) {
        // A final draw reads the latest queue, including alerts received during the slide.
        if (transition != null) return
        window.decorView.removeCallbacks(refreshSnooze)
        val pages = if (this is RingingActivity) store.all().alertPages(pageIds) else emptyList()
        val id = intent.getIntExtra(EXTRA_ID, 0)
        val index = pages.indexOfFirst { it.id == id }.takeIf { it >= 0 }
            ?: minOf(pageIds.indexOf(id).coerceAtLeast(0), pages.lastIndex)
        val previous = pageIds
        pageIds = pages.map { it.id }
        val outgoing = carousel
        carousel = null
        val reminder = if (this is RingingActivity) pages.getOrNull(index) else current()
        if (reminder == null) {
            val layer = picker
            if (animate && this is RingingActivity && layer != null && layer.isShown &&
                ValueAnimator.areAnimatorsEnabled()) {
                snoozeOpen = false
                return play(layer.dismiss(restore = false))
            }
            finish()
            return
        }
        if (reminder.id != id) {
            intent.putExtra(EXTRA_ID, reminder.id)
            snoozeOpen = false
            if (animate && outgoing != null && outgoing.isShown && outgoing.width > 0 &&
                previous.getOrNull(outgoing.currentItem) == id && pageIds == previous - id &&
                ValueAnimator.areAnimatorsEnabled()) {
                outgoing.departure(picker)?.let { motion ->
                    outgoing.clearOnPageChangeListeners()
                    outgoing.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    return play(motion)
                }
            }
        }
        val options = if (reminder.fired) reminder.snoozeOptions(Instant.now(), ZoneId.systemDefault()) else null
        if (options?.maxMinutes == 0) snoozeOpen = false
        options?.refreshAt?.let {
            window.decorView.postDelayed(refreshSnooze, (it - System.currentTimeMillis()).coerceAtLeast(1))
        }
        val fromList = intent.getBooleanExtra("fromList", false)
        val locked = !fromList && getSystemService(KeyguardManager::class.java).isKeyguardLocked
        // A ringing reminder takes the whole screen in the dark bar colour; details stay light.
        val ringing = !fromList && reminder.fired
        val root = column().apply { setBackgroundColor(if (ringing) DARK else BG) }
        val header = toolbar(if (ringing) getString(R.string.reminder) else getString(R.string.details),
            iconButton(R.drawable.ic_close, getString(R.string.close)) { silence(); finish() })
        root.fill(header)
        val footer = object : FrameLayout(this) {
            var paging = false
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (paging && event.actionMasked == MotionEvent.ACTION_DOWN) return false
                return super.dispatchTouchEvent(event)
            }
        }
        fun showActions(item: Reminder, limits: SnoozeOptions?) {
            footer.removeAllViews()
            footer.addView(if (locked && !revealed) unlockBar {
                revealed = true
                showActions(item, limits)
            } else actionBar(item, limits))
        }
        showActions(reminder, options)
        picker = null
        val stage = FrameLayout(this).apply {
            if (pages.size > 1) {
                addView(AlertCarousel(this@AlertActivity, header, pages.size, index,
                    page = { scroll(details(pages[it], fromList = false, ringing = true)) },
                    moving = { footer.paging = it },
                    selected = { position ->
                        val item = pages[position]
                        intent.putExtra(EXTRA_ID, item.id)
                        window.decorView.removeCallbacks(refreshSnooze)
                        val limits = item.snoozeOptions(Instant.now(), ZoneId.systemDefault())
                        limits.refreshAt?.let {
                            window.decorView.postDelayed(refreshSnooze, (it - System.currentTimeMillis()).coerceAtLeast(1))
                        }
                        showActions(item, limits)
                    }).apply {
                        carousel = this
                    })
            } else {
                val viewport = scroll(details(reminder, fromList, ringing)).apply { isFillViewport = fromList }
                if (ringing) addView(AlertCard(viewport).apply { tag = index })
                else addView(viewport, FrameLayout.LayoutParams(-1, if (fromList) -1 else -2, Gravity.CENTER))
            }
            if (snoozeOpen && (!locked || revealed)) {
                getChildAt(0).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                val mode = if (reminder.fired) IntervalMode.SNOOZE else IntervalMode.MOVE
                val panel = intervalPanel(mode, customMinutes, onSlide = { customMinutes = it },
                    onTomorrow = { moveTomorrow(reminder, options?.tomorrow) }, snooze = options) {
                    if (!reminder.fired) moveCurrent(it)
                    else if (alarms.snooze(reminder, it)) afterAction() else draw()
                }
                val layer = SnoozeLayer(panel, if (ringing) index else null, opening, ::closeSnooze)
                picker = layer
                addView(layer)
            }
        }
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        if (ringing) root.addDivider(onDark = true)
        root.addView(footer, LinearLayout.LayoutParams(-1, dp(72)))
        page(root, bottom = DARK)
    }

    private fun details(reminder: Reminder, fromList: Boolean, ringing: Boolean) = if (fromList) eventDetails(reminder) else column().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(24), dp(32), dp(24), dp(32))
        if (ringing) addView(badge(), LinearLayout.LayoutParams(dp(72), dp(72)).apply { bottomMargin = dp(24) })
        if (ringing) formats.alertHeading(reminder)?.let { heading ->
            fill(label(heading.uppercase(), SIZE_TITLE,
                if (reminder.eventAt < System.currentTimeMillis()) 0xffffa69a.toInt() else ACCENT_ON_DARK, medium = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(12))
            })
        }
        fill(label(formats.title(reminder), SIZE_HEADLINE, if (ringing) WHITE else INK, medium = true).apply {
            gravity = Gravity.CENTER
        })
        fill(label(formats.dateTime(reminder.eventAt), SIZE_LARGE, if (ringing) ON_DARK_MUTED else MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        })
        if (reminder.recurrence != Recurrence.ONCE) fill(label(formats.recurrence(reminder.recurrence), SIZE_BODY,
            if (ringing) ON_DARK_MUTED else MUTED).apply { gravity = Gravity.CENTER })
        if (ringing) formats.nextPlanned(reminder)?.let { next ->
            fill(label(next, SIZE_BODY, ON_DARK_MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(24), 0, 0)
            })
        }
        if (!ringing && reminder.nextAlertAt != reminder.eventAt) {
            fill(label(getString(R.string.alert_at, formats.dateTime(reminder.nextAlertAt)), SIZE_BODY, MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            })
        }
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

    private fun actionBar(reminder: Reminder, options: SnoozeOptions?) = object : LinearLayout(this) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight) / childCount
            val labels = (0 until childCount).map {
                (getChildAt(it) as LinearLayout).getChildAt(1) as android.widget.TextView
            }
            val hide = labels.any { it.naturalWidth() + dp(2) > width }
            labels.forEach { it.visibility = if (hide) GONE else VISIBLE }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }.apply {
        setBackgroundColor(DARK)
        setPadding(dp(8), 0, dp(8), 0)
        when {
            options != null && options.maxMinutes > 0 -> barAction(R.drawable.ic_snooze, getString(R.string.snooze)) {
                silence()
                if (snoozeOpen) closeSnooze() else {
                    customMinutes = 5
                    snoozeOpen = true
                    draw(opening = true)
                }
            }
            !reminder.fired -> barAction(R.drawable.ic_next_day, getString(R.string.move)) {
                customMinutes = 1440
                snoozeOpen = !snoozeOpen
                draw()
            }
        }
        val intermediate = reminder.fired && reminder.followingAlert != null
        barAction(if (intermediate) R.drawable.ic_check else R.drawable.ic_finish,
            getString(if (intermediate) R.string.acknowledge else R.string.notification_finish)) {
            val latest = current() ?: return@barAction
            if (latest.id != reminder.id || latest.revision != reminder.revision) return@barAction
            if (this@AlertActivity is RingingActivity) silence()
            if (reminder.fired) alarms.answer(reminder) else alarms.finish(reminder)
            afterAction()
        }
        barAction(R.drawable.ic_edit, getString(R.string.edit)) {
            silence()
            openEditor(EditorActivity.intent(this@AlertActivity, id = reminder.id))
        }
    }

    /** One action of the bottom bar: an icon with its name under it. */
    private fun LinearLayout.barAction(icon: Int, text: String, description: String = text, action: () -> Unit) {
        addView(column().apply {
            gravity = Gravity.CENTER
            background = listPress(onDark = true)
            contentDescription = description
            tooltipText = description
            setOnClickListener { if (transition == null) action() }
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
            contentDescription = getString(R.string.swipe_hint)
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
        if (snoozeOpen) closeSnooze() else {
            silence()
            super.onBackPressed()
        }
    }

    /** Any answer to the alert stops its sound; the reminder still rings again if it stays unanswered. */
    private fun silence() {
        if (this is RingingActivity) Ringer.stop()
        else intent.getIntExtra(EXTRA_ID, 0).takeIf { it != 0 }?.let(Ringer::stop)
    }

    // The store observer advances a ringing screen, closing it only after the last answer.
    private fun afterAction() {
        if (this !is RingingActivity) finish()
    }

    private fun closeSnooze() {
        if (transition != null) return
        snoozeOpen = false
        val layer = picker
        if (this is RingingActivity && layer != null && ValueAnimator.areAnimatorsEnabled()) {
            play(layer.dismiss(restore = true))
        } else draw()
    }

    private fun moveTomorrow(reminder: Reminder, shown: Reminder?) {
        val zone = ZoneId.systemDefault()
        val tomorrow = reminder.snoozeOptions(Instant.now(), zone).tomorrow
        if (tomorrow == null || tomorrow != shown || current()?.revision != reminder.revision) {
            draw()
        } else if (reminder.recurrence.once) {
            applyMove(tomorrow, zone)
        } else if (alarms.update(tomorrow)) afterAction()
    }

    private fun moveCurrent(minutes: Int) {
        val zone = ZoneId.systemDefault()
        current()?.let { applyMove(it.movedBy(minutes, zone), zone) }
    }

    private fun applyMove(updated: Reminder, zone: ZoneId) {
        snoozeOpen = false
        if (updated.nextAlertAt <= System.currentTimeMillis()) {
            openEditor(EditorActivity.intent(this, id = updated.id,
                proposedEvent = Instant.ofEpochMilli(updated.eventAt).atZone(zone).toLocalDateTime()))
        } else if (alarms.postpone(updated)) afterAction()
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
            if (this is RingingActivity && store.all().any { it.fired }) {
                snoozeOpen = false
                draw()
                return
            }
            startActivity(Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            ))
            finish()
        }
    }

    companion object {
        private const val EDIT_REMINDER = 1

        internal fun intent(context: Context, id: Int, fromList: Boolean = false) =
            Intent(context, if (fromList) AlertActivity::class.java else RingingActivity::class.java)
                .putExtra(EXTRA_ID, id).putExtra("fromList", fromList).apply {
                    if (!fromList) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
    }
}
