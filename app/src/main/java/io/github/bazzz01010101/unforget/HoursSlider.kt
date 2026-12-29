package io.github.bazzz01010101.unforget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.util.TypedValue
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import android.widget.Button
import android.widget.SeekBar
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A day from 04:00 to 04:00 the next morning with two handles: where repeats within a day start and where they end.
 * The day normally starts at 04:00 so evenings that run past midnight fit on it.
 * On the scale under the track a band marks the waking hours; a tap on it moves the handles there.
 * Each handle moves in steps of [DayWindow.STEP] minutes; the handles and the band are separate controls for TalkBack.
 */
@SuppressLint("ViewConstructor")
internal class HoursSlider(context: Context, initial: DayWindow, private val waking: DayWindow?) : View(context) {
    /** Where the handles are, as places on the scale. */
    private var origin = initial.sliderOrigin
    private var first = initial.rangeOn(origin).first
    private var last = initial.rangeOn(origin).last
    val window: DayWindow get() = DayWindow.fromScale(first, last)
    var onChange: (DayWindow) -> Unit = {}

    private val wakingRange get() = waking?.rangeOn(origin)?.takeIf { it.last <= origin + Recurrence.DAY_MINUTES }
    private val side = context.dp(18).toFloat()
    private val thumbRadius = context.dp(10).toFloat()
    private val bandRadius = context.dp(6).toFloat()
    private val track = paint(context.OUTLINE).apply { strokeWidth = context.dp(4).toFloat(); strokeCap = Paint.Cap.ROUND }
    private val active = paint(context.ACCENT).apply { strokeWidth = context.dp(6).toFloat(); strokeCap = Paint.Cap.ROUND }
    private val thumb = paint(context.ACCENT)
    private val ring = paint(context.ON_ACCENT).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2).toFloat() }
    private val focusRing = paint(context.ACCENT).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2).toFloat() }
    private val band = paint(context.PALE)
    private val bandPress = paint(if (context.isDarkTheme) PRESS_ON_DARK else PRESS)
    private val scaleText = text(SIZE_SMALL - 2, context.MUTED)
    private val midnightText = text(SIZE_SMALL - 2, context.INK).apply { typeface = MEDIUM }
    private val timeText = text(SIZE_SMALL, context.INK).apply { typeface = MEDIUM }
    private val labelHeight = timeText.descent() - timeText.ascent()
    private val timeBaseline = context.dp(2) - timeText.ascent()
    private var splitLabels = false
    private val trackY get() = labelHeight * (if (splitLabels) 2 else 1) + context.dp(19)
    private val bandTop get() = trackY + context.dp(16)
    private val bandBottom get() = bandTop + maxOf(context.dp(20).toFloat(),
        scaleText.descent() - scaleText.ascent() + context.dp(4))
    private val bandRect = RectF()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var dragging = NONE
    private var pressed = false
    private var downX = 0f
    private var downY = 0f
    private var focused = NONE

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = context.getString(R.string.repeat_hours)
    }

    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun text(size: Float, color: Int) = paint(color).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        // Reserve both lines throughout a drag, even if the labels start far apart.
        val sample = if (android.text.format.DateFormat.is24HourFormat(context)) "23:59" else "11:59 AM"
        splitLabels = timeText.measureText("$sample–$sample") + context.dp(8) > width
        setMeasuredDimension(width, kotlin.math.ceil(bandBottom).toInt() + context.dp(4))
    }

    private fun x(place: Int) = side + (place - origin).toFloat() / Recurrence.DAY_MINUTES * (width - 2 * side)

    private fun placeAt(x: Float): Int {
        val raw = origin + (x - side) / (width - 2 * side) * Recurrence.DAY_MINUTES
        return ((raw / DayWindow.STEP).roundToInt() * DayWindow.STEP)
            .coerceIn(origin, origin + Recurrence.DAY_MINUTES)
    }

    private fun value(handle: Int) = if (handle == START) first else last

    private fun label(handle: Int) = context.formats.boundary(if (handle == START) window.start else window.end)

    override fun onDraw(canvas: Canvas) {
        val range = wakingRange
        if (range != null) {
            bandRect.set(x(range.first), bandTop, x(range.last), bandBottom)
            canvas.drawRoundRect(bandRect, bandRadius, bandRadius, band)
            if (pressed) canvas.drawRoundRect(bandRect, bandRadius, bandRadius, bandPress)
            if (focused == WAKING) canvas.drawRoundRect(bandRect, bandRadius, bandRadius, focusRing)
        }
        canvas.drawLine(side, trackY, width - side, trackY, track)
        canvas.drawLine(x(first), trackY, x(last), trackY, active)
        // Hours every four; midnight stands out.
        val baseline = (bandTop + bandBottom) / 2 - (scaleText.descent() + scaleText.ascent()) / 2
        val tickStep = if (width - 2 * side < 6 * (scaleText.measureText("20") + context.dp(4))) 8 else 4
        for (hour in (origin + 59) / 60..origin / 60 + 24 step tickStep) {
            canvas.drawText((hour % 24).toString(), x(hour * 60), baseline, if (hour == 24) midnightText else scaleText)
        }
        drawTimes(canvas)
        for (handle in listOf(START, END)) {
            val center = x(value(handle))
            canvas.drawCircle(center, trackY, thumbRadius, thumb)
            canvas.drawCircle(center, trackY, thumbRadius, ring)
            if (handle == focused) canvas.drawCircle(center, trackY, thumbRadius + context.dp(4), focusRing)
        }
    }

    /** The times over the handles; handles close together share one label. */
    private fun drawTimes(canvas: Canvas) {
        val startLabel = label(START)
        val endLabel = label(END)
        val gap = context.dp(8)
        fun place(text: String, center: Float): Float {
            val half = timeText.measureText(text) / 2
            return if (2 * half >= width) width / 2f else center.coerceIn(half, width - half)
        }
        val startX = place(startLabel, x(first))
        val endX = place(endLabel, x(last))
        if (splitLabels) {
            canvas.drawText(startLabel, startX, timeBaseline, timeText)
            canvas.drawText(endLabel, endX, timeBaseline + labelHeight, timeText)
        } else if (endX - startX < (timeText.measureText(startLabel) + timeText.measureText(endLabel)) / 2 + gap) {
            val both = "$startLabel–$endLabel"
            canvas.drawText(both, place(both, (x(first) + x(last)) / 2), timeBaseline, timeText)
        } else {
            canvas.drawText(startLabel, startX, timeBaseline, timeText)
            canvas.drawText(endLabel, endX, timeBaseline, timeText)
        }
    }

    /** Whether a touch at [x], [y] is on the waking band rather than on the track. */
    private fun onBand(x: Float, y: Float): Boolean {
        val range = wakingRange ?: return false
        return y >= bandTop - context.dp(6) && x >= x(range.first) && x <= x(range.last)
    }

    /** The handle a touch at [x] takes: the nearer one; on top of each other they part in the direction of the touch. */
    private fun nearest(x: Float): Int {
        val startX = x(first)
        val endX = x(last)
        return when {
            abs(x - startX) < abs(x - endX) -> START
            abs(x - startX) > abs(x - endX) -> END
            x < startX -> START
            else -> END
        }
    }

    @SuppressLint("ClickableViewAccessibility") // The handles and the band are their own accessible controls below.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                if (onBand(event.x, event.y)) {
                    pressed = true
                    invalidate()
                } else {
                    dragging = nearest(event.x)
                    move(dragging, placeAt(event.x))
                }
            }
            MotionEvent.ACTION_MOVE -> when {
                dragging != NONE -> move(dragging, placeAt(event.x))
                // A slide that starts on the band moves a handle after all.
                pressed && (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) -> {
                    pressed = false
                    dragging = nearest(downX)
                    move(dragging, placeAt(event.x))
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pressed && event.actionMasked == MotionEvent.ACTION_UP) {
                    playSoundEffect(SoundEffectConstants.CLICK)
                    useWaking()
                }
                pressed = false
                dragging = NONE
                invalidate()
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    /** Speech may supply a window narrower than one slider step. */
    private fun move(handle: Int, place: Int) {
        val gap = minOf(DayWindow.STEP, last - first)
        if (handle == START) {
            val next = place.coerceIn(origin, last - gap)
            if (next == first) return
            first = next
        } else {
            val next = place.coerceIn(first + gap, origin + Recurrence.DAY_MINUTES)
            if (next == last) return
            last = next
        }
        invalidate()
        send(handle, AccessibilityEvent.TYPE_VIEW_SELECTED)
        onChange(window)
    }

    fun set(value: DayWindow, notify: Boolean = true) {
        if (value == window) return
        origin = value.sliderOrigin
        val range = value.rangeOn(origin)
        first = range.first
        last = range.last
        invalidate()
        if (notify) onChange(window)
    }

    private fun useWaking() {
        waking?.let(::set)
    }

    private fun send(id: Int, type: Int) {
        // Android refuses events while no accessibility service is on.
        val manager = context.getSystemService(AccessibilityManager::class.java)
        if (parent == null || manager?.isEnabled != true) return
        val event = AccessibilityEvent(type)
        event.setSource(this, id)
        event.packageName = context.packageName
        event.className = classOf(id)
        event.text.add(spoken(id))
        parent.requestSendAccessibilityEvent(this, event)
    }

    private fun classOf(id: Int): String = if (id == WAKING) Button::class.java.name else SeekBar::class.java.name

    private fun spoken(id: Int) = when (id) {
        START -> context.getString(R.string.window_from, label(START))
        END -> context.getString(R.string.window_to, label(END))
        else -> context.getString(R.string.window_hours, waking?.let(context.formats::window).orEmpty())
    }

    private val provider = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? {
            if (id == HOST_VIEW_ID) {
                return AccessibilityNodeInfo(this@HoursSlider).also { info ->
                    onInitializeAccessibilityNodeInfo(info)
                    info.addChild(this@HoursSlider, START)
                    info.addChild(this@HoursSlider, END)
                    if (wakingRange != null) info.addChild(this@HoursSlider, WAKING)
                }
            }
            val range = wakingRange
            if (id != START && id != END && (id != WAKING || range == null)) return null
            val info = AccessibilityNodeInfo(this@HoursSlider, id)
            info.setParent(this@HoursSlider)
            info.packageName = context.packageName
            info.className = classOf(id)
            info.isEnabled = isEnabled
            info.isFocusable = true
            info.isVisibleToUser = true
            if (focused == id) {
                info.isAccessibilityFocused = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
            } else {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS)
            }
            val screen = IntArray(2).also(::getLocationOnScreen)
            if (range != null && id == WAKING) {
                info.contentDescription = spoken(WAKING)
                info.isClickable = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                info.setBoundsInScreen(Rect(screen[0] + x(range.first).toInt(), screen[1] + bandTop.toInt(),
                    screen[0] + x(range.last).toInt(), screen[1] + bandBottom.toInt()))
                return info
            }
            info.contentDescription = if (id == START) context.getString(R.string.window_start) else context.getString(R.string.window_end)
            info.stateDescription = label(id)
            @Suppress("DEPRECATION") // The RangeInfo constructor needs API 33.
            info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                origin.toFloat(), (origin + Recurrence.DAY_MINUTES).toFloat(), value(id).toFloat())
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
            val center = x(value(id)).toInt()
            val reach = context.dp(24)
            info.setBoundsInScreen(Rect(screen[0] + center - reach, screen[1] + trackY.toInt() - reach,
                screen[0] + center + reach, screen[1] + trackY.toInt() + reach))
            return info
        }

        override fun performAction(id: Int, action: Int, arguments: Bundle?): Boolean {
            if (id == HOST_VIEW_ID) return performAccessibilityAction(action, arguments)
            if (id != START && id != END && (id != WAKING || wakingRange == null)) return false
            when (action) {
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                    if (focused == id) return false
                    focused = id
                    invalidate()
                    send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                }
                AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                    if (focused != id) return false
                    focused = NONE
                    invalidate()
                    send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                }
                AccessibilityNodeInfo.ACTION_CLICK -> if (id == WAKING) useWaking() else return false
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> if (id != WAKING) move(id, value(id) + DayWindow.STEP) else return false
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> if (id != WAKING) move(id, value(id) - DayWindow.STEP) else return false
                android.R.id.accessibilityActionSetProgress -> {
                    if (id == WAKING) return false
                    val target = arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE) ?: return false
                    move(id, (target / DayWindow.STEP).roundToInt() * DayWindow.STEP)
                }
                else -> return false
            }
            return true
        }
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = provider

    /** With touch exploration on, the band or the handle under the finger takes the accessibility focus. */
    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER || event.actionMasked == MotionEvent.ACTION_HOVER_MOVE) {
            val target = if (onBand(event.x, event.y)) WAKING else nearest(event.x)
            if (target != focused) provider.performAction(target, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
            return true
        }
        return super.dispatchHoverEvent(event)
    }

    private companion object {
        const val NONE = -1
        const val START = 0
        const val END = 1
        const val WAKING = 2
    }
}
