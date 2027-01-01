package io.github.bazzz01010101.unforget

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

// Keep existing pages in place on retries and append newly fired reminders.
internal fun List<Reminder>.alertPages(previous: List<Int>): List<Reminder> {
    val pending = filter { it.list == EventList.ACTIVE && it.fired }.associateByTo(linkedMapOf()) { it.id }
    return previous.mapNotNull { pending.remove(it) } + pending.values
}

@SuppressLint("ViewConstructor") // Each page wraps its own live scroll view.
internal class AlertCard(val content: View) : FrameLayout(content.context) {
    private val surface = GradientDrawable().apply { setColor(DARK) }
    private val corner = context.dp(16).toFloat()

    init {
        background = surface
        clipToOutline = true
        addView(content, LayoutParams(-1, -2, Gravity.CENTER))
    }

    fun compact(amount: Float) {
        val size = 1f - (1f - COMPACT_SCALE) * amount
        if (scaleX == size) return
        scaleX = size
        scaleY = scaleX
        surface.cornerRadius = corner * amount
    }
}

private const val COMPACT_SCALE = 0.88f
private const val INSET = (1f - COMPACT_SCALE) / 2f
private const val SHRINK_MS = 150f
private const val LIFT_MS = 280f
private const val SLIDE_MS = 285f
private const val EXPAND_MS = 170f

@SuppressLint("ViewConstructor") // Built in code with the current alarm queue and toolbar.
internal class AlertCarousel(
    context: Context,
    header: LinearLayout,
    private val pageCount: Int,
    initial: Int,
    page: (Int) -> View,
    moving: (Boolean) -> Unit,
    selected: (Int) -> Unit
) : ViewPager(context) {
    private fun position(index: Int) = "${index + 1}/$pageCount"
    private val counter = context.label(position(initial), SIZE_BODY, ACCENT_ON_DARK, medium = true).apply {
        setPadding(0, 0, context.dp(12), 0)
    }
    private val segments = Segments(context, pageCount, initial)

    init {
        header.addView(counter)
        header.overlay.add(segments)
        header.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            segments.layout(0, header.height - context.dp(3), header.width, header.height)
        }
        adapter = object : PagerAdapter() {
            override fun getCount() = pageCount
            override fun isViewFromObject(view: View, item: Any) = view === item
            override fun instantiateItem(container: ViewGroup, position: Int): View =
                AlertCard(page(position)).apply {
                    tag = position
                    container.addView(this)
                }
            override fun destroyItem(container: ViewGroup, position: Int, item: Any) =
                container.removeView(item as View)
        }
        setCurrentItem(initial, false)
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

    // Only an answer transforms the live pages. A manual drag keeps their edges flush.
    fun departure(snooze: SnoozeLayer? = null): ValueAnimator? {
        val removed = currentItem
        val remaining = pageCount - 1
        val direction = if (removed == remaining) -1 else 1
        val next = minOf(removed, remaining - 1)
        val outgoing = findViewWithTag<AlertCard>(removed) ?: return null
        val incoming = findViewWithTag<AlertCard>(removed + direction) ?: return null
        val center = (scrollX - incoming.left).toFloat()
        val start = direction * width * (1f - INSET)
        // The upward displacement is quadratic. Start the neighbor at 84% of the distance.
        val arrival = SHRINK_MS + LIFT_MS * sqrt(0.84f)
        val end = arrival + SLIDE_MS + EXPAND_MS
        val expand = PathInterpolator(0.48f, 0f, 0.68f, 1f)
        fun phase(ms: Float, begin: Float, length: Float) = ((ms - begin) / length).coerceIn(0f, 1f)
        fun decelerate(t: Float) = t * (2f - t)
        incoming.content.scrollTo(0, 0)
        incoming.compact(1f)
        incoming.translationX = center + start
        setBackgroundColor(0xff162335.toInt())
        val oldCount = position(removed)
        val newCount = "${next + 1}/$remaining"
        snooze?.freeze()
        val panelAlpha = snooze?.alpha ?: 0f
        return ValueAnimator.ofFloat(0f, end).apply {
            duration = end.toLong()
            interpolator = LinearInterpolator()
            addUpdateListener { animation ->
                val ms = animation.animatedValue as Float
                val shrink = decelerate(phase(ms, 0f, SHRINK_MS))
                val lift = phase(ms, SHRINK_MS, LIFT_MS)
                val distance = (1f - INSET) * lift * lift
                val hidden = (distance - INSET) / COMPACT_SCALE
                val enter = decelerate(phase(ms, arrival, SLIDE_MS))
                val grow = expand.getInterpolation(phase(ms, arrival + SLIDE_MS, EXPAND_MS))

                outgoing.compact(shrink)
                outgoing.translationY = -height * distance
                outgoing.alpha = 1f - phase(hidden, 0.4f, 0.6f)
                snooze?.scaleX = outgoing.scaleX
                snooze?.scaleY = outgoing.scaleY
                snooze?.alpha = panelAlpha * (1f - shrink)

                incoming.translationX = center + start * (1f - enter)
                incoming.compact(1f - grow)
                segments.collapse(removed, enter)
                if (remaining == 1) {
                    counter.alpha = 1f - enter
                } else {
                    counter.alpha = abs(1f - 2f * enter)
                    val text = if (enter < 0.5f) oldCount else newCount
                    if (counter.text != text) counter.text = text
                }
            }
        }
    }
}

private class Segments(context: Context, private val count: Int, initial: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var removed = -1
    private var progress = 0f
    fun collapse(index: Int, fraction: Float) {
        removed = index
        progress = fraction
        if (count == 2) alpha = 1f - fraction
        invalidate()
    }

    var position = initial.toFloat()
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val inset = context.dp(12)
        val span = (width - 2f * inset) / (count - progress)
        val gap = min(context.dp(8).toFloat(), span * 0.2f)
        val radius = height / 2f
        fun bar(index: Float, fraction: Float = 1f) {
            val x = inset + span * index + gap / 2
            val length = span * fraction - gap
            if (length > 0) canvas.drawRoundRect(x, 0f, x + length, height.toFloat(), radius, radius, paint)
        }
        paint.color = 0xff52677f.toInt()
        repeat(count) {
            if (removed < 0 || it < removed) bar(it.toFloat())
            else if (it > removed) bar(it - progress)
        }
        paint.color = ACCENT_ON_DARK
        if (removed < 0) {
            bar(position)
        } else {
            bar(removed.toFloat(), 1f - progress)
            paint.alpha = (255 * progress).toInt()
            bar(if (removed == count - 1) removed - 1f else removed + 1f - progress)
        }
    }
}
