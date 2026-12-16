package io.github.bazzz01010101.unforget

import android.content.Context
import android.content.res.ColorStateList
import android.widget.TextView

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

internal class AlertLine(context: Context, private val labels: List<AlertLabel>, color: Int) : TextView(context) {
    init {
        textSize = SIZE_BODY
        typeface = MEDIUM
        setTextColor(color)
        maxLines = 1
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_alert_offset, 0, 0, 0)
        compoundDrawableTintList = ColorStateList.valueOf(color)
        compoundDrawablePadding = context.dp(4)
        contentDescription = labels.joinToString(", ") { it.spoken }
        tooltipText = labels.joinToString(", ") { it.text }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        val line = fitAlerts(labels) {
            MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED || paint.measureText(it) <= available
        }
        if (text != line) text = line
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
