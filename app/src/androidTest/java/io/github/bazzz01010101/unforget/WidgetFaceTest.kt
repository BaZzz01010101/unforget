package io.github.bazzz01010101.unforget

import android.view.View
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class WidgetFaceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    @Test fun reusingTheSameViewsClearsTheBadgeWithoutMovingIcons() = inst.runOnMainSync {
        val context = inst.targetContext.forLocale(Locale.forLanguageTag("ru"))
        val deadline = System.currentTimeMillis() + 120_000
        for ((layout, width, height) in listOf(
            Triple(R.layout.reminder_widget, 160, 48),
            Triple(R.layout.reminder_widget, 220, 80),
            Triple(R.layout.reminder_widget_vertical, 48, 144),
            Triple(R.layout.reminder_widget_compact, 48, 48)
        )) {
            fun render(status: WidgetStatus) = RemoteViews(context.packageName, layout).also {
                WidgetFace(context, status).applyTo(it)
            }
            val root = render(WidgetStatus()).apply(context, FrameLayout(context))
            val face = root.findViewById<View>(R.id.widget_face)
            val label = root.findViewById<TextView>(R.id.widget_today)
            val clock = root.findViewById<Chronometer>(R.id.widget_countdown)
            fun position(): List<Int> {
                val w = context.dp(width)
                val h = context.dp(height)
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, w, h)
                val rect = android.graphics.Rect()
                face.getDrawingRect(rect)
                (root as android.view.ViewGroup).offsetDescendantRectToMyCoords(face, rect)
                return listOf(rect.left, rect.top, rect.right, rect.bottom)
            }
            val fixed = position()
            assertEquals(View.GONE, label.visibility)
            assertEquals(View.GONE, clock.visibility)
            render(WidgetStatus(today = 12)).reapply(context, root)
            assertEquals(fixed, position())
            assertEquals("Сегодня: 12", label.text.toString())
            assertEquals(View.VISIBLE, label.visibility)
            assertTrue(label.layout.getLineWidth(0) <= label.width)
            val alert = WidgetStatus(1, deadline, missed = true, arcMinutes = 2)
            render(alert).reapply(context, root)
            assertEquals(fixed, position())
            assertEquals(View.GONE, label.visibility)
            assertEquals(View.VISIBLE, clock.visibility)
            assertTrue(clock.isCountDown)
            assertNotNull(clock.background)
            render(alert.copy(missed = false)).reapply(context, root)
            assertEquals(fixed, position())
            assertNull(clock.background)
            render(WidgetStatus()).reapply(context, root)
            assertEquals(fixed, position())
            assertEquals(View.GONE, clock.visibility)
        }
    }
}
