package io.github.bazzz01010101.unforget

import android.content.Context
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.ceil

internal fun TextView.naturalWidth(): Int =
    ceil(paint.measureText(text.toString())).toInt() + compoundPaddingLeft + compoundPaddingRight

/** Keep equal columns while each child fits. Stack the same views without losing focus or input. */
internal class AdaptiveRow(context: Context, private val gap: Int = 0) : LinearLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val count = childCount
        if (count > 0) {
            val cell = (available - gap * (count - 1)) / count
            val stack = (0 until count).any {
                val child = getChildAt(it)
                child.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
                child.measuredWidth > cell
            }
            orientation = if (stack) VERTICAL else HORIZONTAL
            for (i in 0 until count) {
                val space = if (i == 0) 0 else gap
                val child = getChildAt(i)
                (child.layoutParams as LayoutParams).apply {
                    width = if (stack) LayoutParams.MATCH_PARENT else 0
                    height = LayoutParams.WRAP_CONTENT
                    weight = if (stack) 0f else 1f
                    leftMargin = if (stack) 0 else space
                    topMargin = if (stack) space else 0
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** Give the clock its full width before deciding whether the date needs a separate line. */
internal fun Context.dateTimeRow(date: PickerField, time: PickerField) =
    object : LinearLayout(this) {
        init {
            addView(date.view)
            addView(time.view)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val gap = context.dp(12)
            val usable = MeasureSpec.getSize(widthMeasureSpec) - gap
            fun required(field: PickerField): Int {
                val box = field.view
                return box.paddingLeft + box.paddingRight +
                    maxOf(field.value.naturalWidth(), (box.getChildAt(0) as TextView).naturalWidth()) + context.dp(2)
            }
            val clock = required(time)
            val day = required(date)
            val stack = day + clock > usable
            orientation = if (stack) VERTICAL else HORIZONTAL
            val timeWidth = maxOf(clock, minOf(usable * 2 / 5, usable - day))
            (date.view.layoutParams as LayoutParams).apply {
                width = if (stack) LayoutParams.MATCH_PARENT else usable - timeWidth
                height = LayoutParams.WRAP_CONTENT
            }
            (time.view.layoutParams as LayoutParams).apply {
                width = if (stack) LayoutParams.MATCH_PARENT else timeWidth
                height = LayoutParams.WRAP_CONTENT
                leftMargin = if (stack) 0 else gap
                topMargin = if (stack) gap else 0
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

/** In a short window let the whole sheet scroll, including the header and actions. */
internal fun Context.editorSheet(header: android.view.View, body: LinearLayout, footer: LinearLayout) =
    object : LinearLayout(this) {
        val container = context.column()
        val viewport = context.scroll(container)
        var compactHeight = false

        init {
            orientation = VERTICAL
            fill(header)
            container.fill(body)
            addView(viewport, LayoutParams(-1, -2, 1f))
            fill(footer)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            header.measure(widthMeasureSpec, MeasureSpec.UNSPECIFIED)
            footer.measure(widthMeasureSpec, MeasureSpec.UNSPECIFIED)
            val small = MeasureSpec.getSize(heightMeasureSpec) <
                header.measuredHeight + footer.measuredHeight + context.dp(112)
            if (small != compactHeight) {
                compactHeight = small
                removeView(header)
                removeView(footer)
                container.removeView(header)
                container.removeView(footer)
                val target = if (small) container else this
                target.addView(header, 0, LayoutParams(-1, -2))
                target.fill(footer)
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
