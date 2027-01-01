package io.github.bazzz01010101.unforget

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView

/** Keep the reminder visible while choosing a delay. Only cancellation restores its brightness. */
@SuppressLint("ViewConstructor") // Created with an existing interval panel, never inflated.
internal class SnoozeLayer(
    private val panel: View,
    private val page: Int?,
    private var opening: Boolean,
    close: () -> Unit
) : FrameLayout(panel.context) {
    private val margin = context.dp(16)
    private var fade: ValueAnimator? = null
    private var card: AlertCard? = null
    private var sideBySide = false
    private var shiftX = 0f
    private var shiftY = 0f
    private var scroll = 0
    private var scale = 1f
    private var progress = 1f

    init {
        setOnClickListener { close() }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        if (page == null) setBackgroundColor(0x66000000)
        addView(panel, LayoutParams(-1, -1, Gravity.BOTTOM or Gravity.START).apply {
            setMargins(margin, margin, margin, margin)
        })
    }

    // On the ringing screen the only visible child is the picker. Fade its cached
    // surface directly instead of compositing another full-screen buffer each frame.
    override fun hasOverlappingRendering() = page == null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(heightMeasureSpec)
        val across = MeasureSpec.getSize(widthMeasureSpec)
        sideBySide = across >= context.dp(640) && available < context.dp(480)
        panel.layoutParams.apply {
            width = minOf(context.dp(300), (across - 2 * margin).coerceAtLeast(0))
            val reserve = if (page == null || sideBySide) margin else minOf(context.dp(156), available / 3)
            height = minOf(context.dp(440), (available - margin - reserve).coerceAtLeast(0))
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (page == null) return
        val target = (parent as ViewGroup).findViewWithTag<AlertCard>(page) ?: return
        if (!changed && target === card) return
        card = target
        val content = target.content
        if (isHardwareAccelerated) {
            panel.setLayerType(LAYER_TYPE_HARDWARE, null)
            content.setLayerType(LAYER_TYPE_HARDWARE, null)
        }
        val details = (content as? ScrollView)?.getChildAt(0) as? ViewGroup
        val badgeSpace = details?.getChildAt(1)?.let { it.top - details.paddingTop } ?: 0
        scroll = 0
        if (sideBySide) {
            shiftX = panel.right / 2f
            shiftY = 0f
            scale = (width - panel.right - margin).toFloat() / width
            target.foreground = null
            // Give the title priority over the clock in a shallow landscape viewport.
            if (details != null && details.height > content.height) {
                scroll = minOf(badgeSpace, details.height - content.height)
                content.isVerticalScrollBarEnabled = false
                content.isVerticalFadingEdgeEnabled = true
                content.setFadingEdgeLength(context.dp(32))
            }
        } else {
            arrangeAbove(target, details, badgeSpace)
        }
        if (opening && ValueAnimator.areAnimatorsEnabled()) {
            opening = false
            // Prepare labels and the slider before the first moving frame.
            if (isHardwareAccelerated) panel.buildLayer()
            reveal(0f)
            fade = animatePanel(1f, 340)
            postOnAnimation { fade?.start() }
        } else reveal(progress)
    }

    private fun arrangeAbove(target: AlertCard, details: ViewGroup?, badgeSpace: Int) {
        shiftX = 0f
        val space = panel.top.toFloat()
        val content = target.content
        val padding = details?.let { it.paddingTop + it.paddingBottom } ?: 0
        val textHeight = (content.height - padding).coerceAtLeast(1)
        scale = ((space - margin) / textHeight).coerceIn(0.78f, 0.94f)
        shiftY = (space - height) / 2f
        target.foreground = null
        // For tall reminders show the beginning of the text, fading the overflow behind the panel.
        if (textHeight * scale <= space) return
        shiftY = margin + (textHeight / 2f - badgeSpace) * scale - height / 2f
        target.foreground = GradientDrawable().apply {
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            setColors(intArrayOf(Color.TRANSPARENT, DARK),
                floatArrayOf(((space - 2 * margin) / height).coerceAtLeast(0f), space / height))
        }
    }

    private fun reveal(amount: Float) {
        progress = amount
        // Let the reminder clear the controls before their labels become legible.
        val visible = ((amount - 0.6f) / 0.4f).coerceIn(0f, 1f)
        alpha = visible * visible * (3f - 2f * visible)
        card?.let {
            it.foreground?.alpha = (255 * amount).toInt()
            it.content.scrollY = (scroll * amount).toInt()
            it.content.alpha = 1f - 0.32f * amount
            it.content.translationX = shiftX * amount
            it.content.translationY = shiftY * amount
            it.content.scaleX = 1f - (1f - scale) * amount
            it.content.scaleY = it.content.scaleX
        }
    }

    private fun animatePanel(to: Float, time: Long) = ValueAnimator.ofFloat(progress, to).apply {
        duration = time
        interpolator = PathInterpolator(0.35f, 0f, 0.45f, 1f)
        addUpdateListener { reveal(it.animatedValue as Float) }
    }

    fun dismiss(restore: Boolean): ValueAnimator {
        freeze()
        return if (restore) animatePanel(0f, 290) else ValueAnimator.ofFloat(alpha, 0f).apply {
            duration = 160
            addUpdateListener { alpha = it.animatedValue as Float }
        }
    }

    fun freeze() {
        fade?.cancel()
        fade = null
    }

    override fun onDetachedFromWindow() {
        freeze()
        super.onDetachedFromWindow()
    }
}
