package io.github.bazzz01010101.unforget

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Instant
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class EventDetailsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val at = Instant.parse("2031-02-26T14:00:00Z").toEpochMilli()
    private val event = Reminder(1, "Call", at, at, createdAt = at - 86400000)

    private fun View.descendants(): List<View> = listOf(this) + if (this is ViewGroup)
        (0 until childCount).flatMap { getChildAt(it).descendants() } else emptyList()

    private fun render(r: Reminder, width: Int, scale: Float, language: String): List<View> {
        val config = Configuration().apply {
            fontScale = scale
            screenWidthDp = width
            setLocale(Locale.forLanguageTag(language))
        }
        val ctx = ContextThemeWrapper(instrumentation.targetContext.createConfigurationContext(config), R.style.AppTheme)
        val viewport = ctx.scroll(ctx.eventDetails(r)).apply { isFillViewport = true }
        viewport.measure(View.MeasureSpec.makeMeasureSpec(ctx.dp(width), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(ctx.dp(460), View.MeasureSpec.EXACTLY))
        viewport.layout(0, 0, viewport.measuredWidth, viewport.measuredHeight)
        val views = viewport.descendants()
        for (child in views.filter { it is TextView || it is ImageView }) {
            assertTrue("Empty detail", child.width > 0 && child.height > 0)
            var ancestor = child.parent as? View
            while (ancestor != null) {
                val start = child.xInCard - ancestor.xInCard
                assertTrue("Clipped detail", start >= 0 && start + child.width <= ancestor.width)
                ancestor = ancestor.parent as? View
            }
        }
        return views
    }

    private val View.xInCard: Int get() = left + ((parent as? View)?.xInCard ?: 0)
    private val View.yInCard: Int get() = top + ((parent as? View)?.yInCard ?: 0)

    @Test fun wrappedSchedulesKeepBothIconsBesideTheFirstLine() = instrumentation.runOnMainSync {
        val rule = Recurrence(Frequency.MONTHS, 5, monthRule = MonthRule.PENULTIMATE_WORKDAY)
        val r = event.copy(recurrence = rule, nextAlertAt = at - 5400000,
            alerts = listOf(AlertRule(90), AlertRule()), editedAt = at - 600000)
        for (locale in listOf("ru", "en-US")) {
            val views = render(r, 320, 1.6f, locale)
            val icons = views.filterIsInstance<ImageView>()
            val labels = views.filterIsInstance<TextView>()
            val ctx = labels.first().context
            val period = labels.single { it.text.toString().replace('\u00a0', ' ') == ctx.formats.recurrence(rule) }
            val first = labels.single { it.text.startsWith(ctx.formats.beforeEvent(90)) }
            val last = labels.single { it.text == ctx.formats.atEvent() }
            assertEquals(2, icons.size)
            assertTrue(period.lineCount > 1)
            assertEquals(icons[0].xInCard, icons[1].xInCard)
            assertEquals(period.xInCard, first.xInCard)
            assertEquals(first.xInCard, last.xInCard)
            for ((icon, text) in icons.zip(listOf(period, first))) {
                assertTrue(icon.xInCard + icon.width < text.xInCard)
                assertTrue(icon.yInCard + icon.height / 2 in text.yInCard until text.yInCard + text.lineHeight)
                for (line in 0 until text.lineCount) assertEquals(0f, text.layout.getLineLeft(line), 1f)
            }
            val heading = labels.indexOfFirst { it.text == ctx.getString(R.string.upcoming_events) }
            assertTrue(heading >= 0)
            val times = listOf(2, 4, 6).map { labels[heading + it] }
            assertEquals(1, times.map { it.xInCard }.distinct().size)
            assertTrue(labels.any { it.text == ctx.getString(R.string.event_edited) })
            assertTrue(labels.all { it.xInCard + it.width <= ctx.dp(320) })
        }
    }

    @Test fun shortSchedulesCenterTogetherAndUnknownHistoryIsHidden() = instrumentation.runOnMainSync {
        val views = render(event.copy(recurrence = Recurrence.DAILY), 360, 1f, "en-US")
        val icons = views.filterIsInstance<ImageView>()
        assertTrue(icons.first().xInCard > icons.first().context.dp(40))
        assertEquals(icons.first().xInCard, icons.last().xInCard)
        val labels = views.filterIsInstance<TextView>()
        val end = labels.single { it.text == it.context.formats.atEvent() }
        val period = labels.single { it.text == it.context.formats.recurrence(Recurrence.DAILY) }
        val right = maxOf(end.xInCard + end.width, period.xInCard + period.width)
        assertEquals(icons.first().xInCard.toFloat(), (end.context.dp(360) - right).toFloat(), 1f)
        assertTrue(labels.any { it.text == "Created" })
        assertFalse(labels.any { it.text == "Edited" })
        for (timer in listOf(false, true)) {
            val legacy = render(event.copy(timer = timer, createdAt = 0), 360, 1f, "en-US")
            assertFalse(legacy.filterIsInstance<TextView>().any {
                it.text in listOf("Upcoming events", "Created", "Edited")
            })
        }
    }
}
