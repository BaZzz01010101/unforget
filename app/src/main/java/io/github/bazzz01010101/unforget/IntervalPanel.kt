package io.github.bazzz01010101.unforget

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar

internal enum class IntervalMode(val heading: Int, val presets: List<Int>) {
    SNOOZE(R.string.snooze, listOf(5, 10, 20, 30, 60, 120, 360)),
    MOVE(R.string.move, listOf(480, 720, 1440, 2880, 4320, 10080))
}

internal fun Context.intervalPanel(
    mode: IntervalMode, initial: Int, onSlide: (Int) -> Unit = {},
    onTomorrow: () -> Unit = {}, snooze: SnoozeOptions? = null, choose: (Int) -> Unit
): View = object : FrameLayout(this) {
    private var compact: Boolean? = null
    private var minutes = initial

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val short = MeasureSpec.getSize(heightMeasureSpec) < dp(290) ||
            MeasureSpec.getSize(widthMeasureSpec) < dp(256) ||
            resources.configuration.fontScale > 1.6f
        if (compact != short) {
            compact = short
            removeAllViews()
            addView(context.intervalContent(mode, minutes, short, {
                minutes = it
                onSlide(it)
            }, onTomorrow, snooze, choose), LayoutParams(-1, -1))
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

private fun Context.intervalContent(
    mode: IntervalMode, initial: Int, compact: Boolean, onSlide: (Int) -> Unit,
    onTomorrow: () -> Unit, snooze: SnoozeOptions?, choose: (Int) -> Unit
): View {
    val content = column().apply {
        background = surface(DARK_RAISED, 16)
        clipToOutline = true
        isClickable = true
        fill(popupTitle(getString(mode.heading)).apply { setTextColor(WHITE) })
        val body = row()
        fun option(title: String, action: () -> Unit) = label(title, SIZE_BODY, WHITE).apply {
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(4), 0)
            background = listPress(onDark = true)
            setOnClickListener { action() }
        }
        val presets = column().apply {
            for (minutes in mode.presets) {
                if (snooze != null && minutes > snooze.maxMinutes) continue
                val text = when {
                    minutes % 1440 == 0 -> resources.getQuantityString(R.plurals.days, minutes / 1440, minutes / 1440)
                    minutes % 60 == 0 -> resources.getQuantityString(R.plurals.hours, minutes / 60, minutes / 60)
                    else -> resources.getQuantityString(R.plurals.minutes, minutes, minutes)
                }
                fill(option(getString(R.string.shift_by, text)) { choose(minutes) })
            }
            if (snooze?.tomorrow != null) fill(option(getString(R.string.until_tomorrow), onTomorrow))
        }
        val shortScale = TimerScale.stops(1..(snooze?.maxMinutes ?: MAX_SNOOZE_MINUTES), 40)
        val scale = when {
            mode == IntervalMode.MOVE -> shortScale + (780..10080 step 60)
            initial in 1..shortScale.last() && initial !in shortScale -> (shortScale + initial).sorted()
            else -> shortScale
        }
        var selected = scale.minBy { kotlin.math.abs(it - initial) }
        val value = DurationReadout(this@intervalContent, SIZE_BODY, ACCENT_ON_DARK).apply { display(selected) }
        val slider = SeekBar(this@intervalContent).apply {
            max = scale.lastIndex
            progress = scale.indexOf(selected)
            rotation = if (compact) 0f else -90f
            thumbTintList = ColorStateList.valueOf(ACCENT_ON_DARK)
            progressTintList = thumbTintList
            progressBackgroundTintList = ColorStateList.valueOf(ON_DARK_MUTED)
            contentDescription = getString(R.string.custom_interval)
            stateDescription = value.contentDescription
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
                    selected = scale[progress]
                    value.display(selected)
                    view.stateDescription = value.contentDescription
                    onSlide(selected)
                }
                override fun onStartTrackingTouch(view: SeekBar) = Unit
                override fun onStopTrackingTouch(view: SeekBar) = Unit
            })
        }
        val confirm = button(getString(R.string.ok), ButtonStyle.FILLED, onDark = true) { choose(selected) }
        if (compact) {
            fill(presets)
            addDivider(onDark = true)
            fill(value.apply { minimumHeight = dp(48) })
            fill(slider.apply { minimumHeight = dp(48) })
            addView(confirm, LinearLayout.LayoutParams(-2, -2).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(8)
            })
            return@apply
        }
        addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(scroll(presets), LinearLayout.LayoutParams(0, -1, 1f))
        body.addView(divider(onDark = true), LinearLayout.LayoutParams(dp(1), -1))
        body.addView(column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
            fill(value)
            addView(object : FrameLayout(this@intervalContent) {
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
            addView(confirm, LinearLayout.LayoutParams(-2, -2))
        }, LinearLayout.LayoutParams(dp(120), -1))
    }
    return if (compact) scroll(content).apply { background = surface(DARK_RAISED, 16); clipToOutline = true } else content
}
