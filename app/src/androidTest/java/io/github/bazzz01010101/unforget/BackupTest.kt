package io.github.bazzz01010101.unforget

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupTest {
    @Test fun legacyRecordsSurviveRoundTrip() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val backup = EventBackup.decode(assets.open("legacy.json").bufferedReader().use { it.readText() })
        assertEquals("Чай • Tea", backup.events[1].title)
        assertEquals(backup, EventBackup.decode(backup.encode()))
    }
}
