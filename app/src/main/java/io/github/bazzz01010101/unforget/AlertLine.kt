package io.github.bazzz01010101.unforget

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.widget.LinearLayout

internal data class AlertLabel(val text: String, val spoken: String, val compact: String = text)

/** Preserve chronological order and reserve the suffix before accepting another label. */
internal fun fitAlerts(labels: List<AlertLabel>, fits: (String) -> Boolean): String {
    var prefix = ""
    var best = "…"
    for ((index, label) in labels.withIndex()) {
        val candidate = prefix + label.text
        if (!fits(candidate)) break
        if (index == labels.lastIndex) return candidate
        if (fits("$candidate, …")) best = "$candidate, …"
        prefix = "$candidate, "
    }
    if (best == "…" && labels.isNotEmpty()) {
        val compact = labels.first().compact + if (labels.size > 1) ", …" else ""
        if (fits(compact)) return compact
    }
    return best
}

internal class AlertLine(
    context: Context, private val labels: List<AlertLabel>, color: Int, onMore: (View) -> Unit
) : LinearLayout(context) {
    private val summary = context.label("", SIZE_BODY, color, medium = true).apply {
        maxLines = 1
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_alert_offset, 0, 0, 0)
        compoundDrawableTintList = ColorStateList.valueOf(color)
        compoundDrawablePadding = context.dp(4)
        contentDescription = labels.joinToString(", ") { it.spoken }
    }
    private val more = context.label("…", SIZE_BODY, color, medium = true).apply {
        contentDescription = context.getString(R.string.alert_list)
        minimumWidth = context.dp(32)
        background = context.listPress()
        setOnClickListener(onMore)
    }

    init {
        addView(summary, LayoutParams(-2, -2))
        addView(more, LayoutParams(-2, -1))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - summary.compoundPaddingLeft - summary.compoundPaddingRight
        val line = fitAlerts(labels) {
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED || summary.paint.measureText(it) <= available
        }
        // Only the suffix consumes taps. Let the card handle the bell and the rest of the line.
        val prefix = line.removeSuffix("…")
        if (summary.text != prefix) summary.text = prefix
        more.visibility = if (line.endsWith("…")) VISIBLE else GONE
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
