package io.github.bazzz01010101.unforget

import android.content.Intent
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class SettingsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    @Test fun dictationControlsFollowTheProviderInBothThemes() {
        val prefs = Preferences(app)
        val dark = prefs.darkTheme
        val offline = prefs.offlineVoice
        try {
            for (night in listOf(false, true)) for (local in listOf(false, true)) {
                prefs.darkTheme = night
                prefs.offlineVoice = local
                val intent = Intent(app, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val screen = instrumentation.startActivitySync(intent) as SettingsActivity
                try {
                    instrumentation.runOnMainSync {
                        assertEquals(night, Color.luminance(screen.SURFACE) < Color.luminance(screen.INK))
                        val pause = screen.rowFor(R.string.voice_pause)
                        val sound = screen.rowFor(R.string.voice_cue)
                        assertTrue(screen.rowFor(R.string.voice_engine).isEnabled)
                        assertTrue(screen.rowFor(R.string.default_time).isEnabled)
                        assertEquals(local, pause.isEnabled)
                        assertEquals(local, sound.isEnabled)
                    }
                } finally {
                    instrumentation.runOnMainSync { screen.finish() }
                    instrumentation.waitForIdleSync()
                }
            }
        } finally {
            prefs.darkTheme = dark
            prefs.offlineVoice = offline
        }
    }

    private fun SettingsActivity.rowFor(title: Int): View {
        val views = arrayListOf<View>()
        window.decorView.findViewsWithText(views, getString(title), View.FIND_VIEWS_WITH_TEXT)
        var row = views.single { it is TextView && it.text == getString(title) }
        while (!row.isClickable) row = row.parent as ViewGroup
        return row
    }
}
