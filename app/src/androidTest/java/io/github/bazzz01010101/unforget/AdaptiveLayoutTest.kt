package io.github.bazzz01010101.unforget

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class AdaptiveLayoutTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun context(scale: Float) = ContextThemeWrapper(
        instrumentation.targetContext.createConfigurationContext(Configuration().apply {
            fontScale = scale
            setLocale(Locale.US)
        }), R.style.AppTheme
    )

    private fun View.fit(w: Int, h: Int) {
        measure(View.MeasureSpec.makeMeasureSpec(context.dp(w), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(context.dp(h), View.MeasureSpec.EXACTLY))
        layout(0, 0, measuredWidth, measuredHeight)
    }

    @Test fun onlyOverflowingAlertsExposeATapTarget() = instrumentation.runOnMainSync {
        val ctx = context(1f)
        val alerts = List(3) { AlertLabel("12:0$it", "12:0$it") }
        var clicks = 0
        val row = AlertLine(ctx, alerts, ctx.ACCENT) { clicks++ }
        row.fit(100, 32)
        assertNull(row.tooltipText)
        assertFalse(row.getChildAt(0).isClickable)
        val more = row.getChildAt(1)
        assertEquals(View.VISIBLE, more.visibility)
        assertTrue(more.width > 0)
        more.performClick()
        assertEquals(1, clicks)
        row.fit(480, 32)
        assertEquals(View.GONE, more.visibility)
    }

    @Test fun closeHandlesDrawInNarrowDialogs() = instrumentation.runOnMainSync {
        val ctx = context(2f)
        val slider = HoursSlider(ctx, DayWindow(660, 675), null)
        slider.fit(120, 160)
        val bitmap = Bitmap.createBitmap(slider.width, slider.height, Bitmap.Config.ARGB_8888)
        try {
            slider.draw(Canvas(bitmap))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun dateAndTimeReflowWithoutTruncation() = instrumentation.runOnMainSync {
        val ctx = context(1.3f)
        val date = ctx.field("Date") {}
        val time = ctx.field("Time") {}
        date.show("Wed, Sep 24, 2031")
        time.show("11:00 AM")
        val row = ctx.dateTimeRow(date, time)
        row.fit(256, 240)
        assertEquals(LinearLayout.VERTICAL, row.orientation)
        assertTrue(time.view.top >= date.view.bottom)
        for (field in listOf(date, time)) {
            assertEquals(0, field.value.layout.getEllipsisCount(0))
            assertTrue(field.value.naturalWidth() <= field.value.width)
        }
        row.fit(560, 240)
        assertEquals(LinearLayout.HORIZONTAL, row.orientation)
    }

    @Test fun editorKeepsFieldsReachableWhenKeyboardOpens() = instrumentation.runOnMainSync {
        val ctx = context(1f)
        val body = ctx.column().apply { minimumHeight = ctx.dp(500) }
        val footer = ctx.column().apply { minimumHeight = ctx.dp(76) }
        val sheet = ctx.editorSheet(ctx.toolbar(), body, footer)
        for (height in listOf(560, 116, 560)) {
            sheet.fit(320, height)
            val viewport = body.parent.parent as ScrollView
            assertTrue(viewport.height >= ctx.dp(100))
            assertSame(if (height == 116) body.parent else sheet, footer.parent)
        }
    }
}
