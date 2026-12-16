package io.github.bazzz01010101.unforget

import android.graphics.Rect
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout

/** A single in-window tip, anchored to the list even while it scrolls or reflows. */
internal class EventTips(private val host: FrameLayout, private val microphone: View) {
    private var activeAnchor: View? = null
    private var panel: View? = null
    private var close: Runnable? = null

    fun dismiss() { close?.run() }

    /** Window coordinates match the initial pointer delivered to the activity. */
    fun dismissOutside(x: Float, y: Float): Boolean {
        val tip = panel ?: return false
        val location = IntArray(2)
        fun View.containsTouch(): Boolean {
            getLocationInWindow(location)
            return x >= location[0] && x < location[0] + width &&
                y >= location[1] && y < location[1] + height
        }
        // Keep the anchor active until its click, even if the press outlasts the fade.
        if (tip.containsTouch() || activeAnchor?.containsTouch() == true) return false
        fadeOut()
        return true
    }

    fun fadeOut() {
        if (activeAnchor == null) return
        activeAnchor = null
        panel?.animate()?.alpha(0f)?.setDuration(160)?.withEndAction(close)?.start()
    }

    fun toggle(anchor: View, card: View, heading: String, entries: List<String>): Unit = with(host.context) {
        if (anchor === activeAnchor) {
            fadeOut()
            return@with
        }
        dismiss()
        if (!anchor.isShown || entries.isEmpty()) return@with
        val bounds = Rect()
        var center = 0
        fun locate(): Boolean {
            if (!anchor.isShown || !anchor.getLocalVisibleRect(bounds)) return false
            anchor.getDrawingRect(bounds)
            host.offsetDescendantRectToMyCoords(anchor, bounds)
            center = bounds.centerX()
            card.getDrawingRect(bounds)
            host.offsetDescendantRectToMyCoords(card, bounds)
            return true
        }
        if (!locate()) return@with
        val margin = dp(8)
        // Leave the floating voice button exposed even with large text.
        val below = microphone.top - bounds.bottom
        val above = bounds.top > below
        val space = if (above) minOf(bounds.top, microphone.top) else below
        val lift = if (above) bounds.top - space else 0
        val width = minOf(dp(304), host.width - 2 * margin)
        if (width <= 0 || space <= 2 * margin) return@with
        val body = column().apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            fill(label(heading, SIZE_BODY, WHITE, medium = true))
            gap(10)
            addDivider(onDark = true)
            for (entry in entries) {
                gap(6)
                fill(label(entry, SIZE_BODY, WHITE))
            }
        }
        val panel = scroll(body).apply {
            background = surface(DARK, 12)
            elevation = dp(10).toFloat()
            accessibilityPaneTitle = heading
        }
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(space - 2 * margin, View.MeasureSpec.AT_MOST))
        host.addView(panel, FrameLayout.LayoutParams(width, panel.measuredHeight))
        val follow = ViewTreeObserver.OnPreDrawListener {
            if (locate() && host.width >= width + 2 * margin) {
                val x = (center - width / 2).coerceIn(margin, host.width - width - margin)
                val y = if (above) bounds.top - lift - margin - panel.height else bounds.bottom + margin
                panel.translationX = x.toFloat()
                panel.translationY = y.toFloat()
            } else {
                dismiss()
            }
            true
        }
        host.viewTreeObserver.addOnPreDrawListener(follow)
        activeAnchor = anchor
        this@EventTips.panel = panel
        close = Runnable {
            panel.animate().cancel()
            host.viewTreeObserver.removeOnPreDrawListener(follow)
            host.removeView(panel)
            activeAnchor = null
            this@EventTips.panel = null
            close = null
        }
    }
}
