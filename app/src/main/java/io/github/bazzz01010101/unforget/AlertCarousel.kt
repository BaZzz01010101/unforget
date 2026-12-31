package io.github.bazzz01010101.unforget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import kotlin.math.abs
import kotlin.math.min

// Keep existing pages in place on retries and append newly fired reminders.
internal fun List<Reminder>.alertPages(previous: List<Int>): List<Reminder> {
    val pending = filter { it.list == EventList.ACTIVE && it.fired }.associateByTo(linkedMapOf()) { it.id }
    return previous.mapNotNull { pending.remove(it) } + pending.values
}

internal fun Context.alertCarousel(
    header: LinearLayout,
    pageCount: Int,
    initial: Int,
    page: (Int) -> View,
    moving: (Boolean) -> Unit,
    selected: (Int) -> Unit
) = ViewPager(this).apply {
    fun position(index: Int) = "${index + 1}/$pageCount"
    val counter = context.label(position(initial), SIZE_BODY, ACCENT_ON_DARK, medium = true).apply {
        setPadding(0, 0, context.dp(12), 0)
    }
    header.addView(counter)
    val segments = Segments(context, pageCount, initial)
    header.overlay.add(segments)
    header.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        segments.layout(0, header.height - context.dp(3), header.width, header.height)
    }
    adapter = object : PagerAdapter() {
        override fun getCount() = pageCount
        override fun isViewFromObject(view: View, item: Any) = view === item
        override fun instantiateItem(container: ViewGroup, position: Int): View =
            FrameLayout(context).apply {
                addView(page(position), FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
                container.addView(this)
            }
        override fun destroyItem(container: ViewGroup, position: Int, item: Any) =
            container.removeView(item as View)
    }
    setCurrentItem(initial, false)
    setPageTransformer(false) { view, offset ->
        val distance = abs(offset).coerceAtMost(1f)
        view.alpha = 1f - 0.32f * distance
        view.scaleX = 1f - 0.025f * distance
        view.scaleY = view.scaleX
    }
    addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
        override fun onPageScrollStateChanged(state: Int) {
            moving(state != ViewPager.SCROLL_STATE_IDLE)
        }

        override fun onPageScrolled(index: Int, offset: Float, pixels: Int) {
            segments.position = index + offset
        }

        override fun onPageSelected(index: Int) {
            counter.text = position(index)
            selected(index)
        }
    })
}

private class Segments(context: Context, private val count: Int, initial: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var position = initial.toFloat()
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val inset = context.dp(12)
        val span = (width - 2f * inset) / count
        val gap = min(context.dp(8).toFloat(), span * 0.2f)
        val radius = height / 2f
        fun bar(index: Float) {
            val x = inset + span * index + gap / 2
            canvas.drawRoundRect(x, 0f, x + span - gap, height.toFloat(), radius, radius, paint)
        }
        paint.color = 0xff52677f.toInt()
        repeat(count) { bar(it.toFloat()) }
        paint.color = ACCENT_ON_DARK
        bar(position)
    }
}
