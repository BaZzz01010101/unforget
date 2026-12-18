package io.github.bazzz01010101.unforget

import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DeliveryLogTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun shareOnlyGrantsReadAccessToAPrivateSnapshot() {
        val db = File.createTempFile("diagnostics", ".db", app.cacheDir)
        try {
            DeliveryHistory(db).use { history ->
                val now = System.currentTimeMillis()
                history.append(now - 31L * 86_400_000, "expired")
                history.append(now - 100, "RECEIVED ✓")
                history.append(now, "SERVICE_ENTER")
                val intent = DeliveryLog.attachment(app, history, now)
                assertEquals(Intent.ACTION_SEND, intent.action)
                assertEquals("text/plain", intent.type)
                assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals(0, intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                @Suppress("DEPRECATION")
                val uri = requireNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                assertEquals("content", uri.scheme)
                assertEquals(app.packageName + ".diagnostics", uri.authority)
                assertEquals(uri, intent.clipData?.getItemAt(0)?.uri)
                assertEquals("text/plain", app.contentResolver.getType(uri))
                assertThrows(SecurityException::class.java) {
                    app.contentResolver.openOutputStream(uri)?.close()
                }
                assertThrows(UnsupportedOperationException::class.java) {
                    app.contentResolver.delete(uri, null, null)
                }
                history.append(now + 1, "later")
                val snapshot = requireNotNull(app.contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() }
                assertEquals("RECEIVED ✓\nSERVICE_ENTER\n", snapshot.substringAfter('\n'))
                File(app.cacheDir, "shared-diagnostics/" + uri.lastPathSegment).delete()
            }
        } finally {
            db.delete()
        }
    }

    @Test fun exportPrunesEvenWhenThereAreNoNewSignals() {
        val db = File.createTempFile("diagnostics", ".db", app.cacheDir)
        try {
            DeliveryHistory(db).use { history ->
                history.append(1000L, "old")
                val output = StringBuilder()
                history.writeTo(output, 1001L + 30L * 86_400_000)
                assertEquals("", output.toString())
            }
        } finally {
            db.delete()
        }
    }

    @Test fun retentionUsesInsertionOrderAcrossClockChanges() {
        DeliveryHistory(File(":memory:")).use { history ->
            repeat(5001) { history.append(10000L - it, "entry $it") }
            val text = StringBuilder()
            history.writeTo(text, 5000L)
            assertEquals((1..5000).map { "entry $it" }, text.lines().dropLast(1))
            val boundary = StringBuilder()
            history.writeTo(boundary, 9999L + 30L * 86_400_000)
            assertEquals("entry 1\n", boundary.toString())
        }
    }

    @Suppress("DEPRECATION")
    @Test fun chooserIncludesQueuedEntriesAndKeepsEarlierSharesReadable() {
        val token = "private-audio-path"
        DeliveryLog.record(app, "PLAY_FAILED", 73, 2, IllegalStateException(token))
        val files = mutableListOf<File>()
        try {
            val uris = List(5) {
                val results = ArrayBlockingQueue<Result<Intent>>(1)
                DeliveryLog.prepare(app) { results.add(it) }
                val chooser = requireNotNull(results.poll(10, TimeUnit.SECONDS)).getOrThrow()
                assertEquals(Intent.ACTION_CHOOSER, chooser.action)
                val send = requireNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
                val uri = requireNotNull(send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                assertEquals(uri, chooser.clipData?.getItemAt(0)?.uri)
                assertTrue(chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals(0, chooser.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                files.add(File(app.cacheDir, "shared-diagnostics/" + uri.lastPathSegment))
                uri
            }
            assertEquals(5, uris.distinct().size)
            val text = requireNotNull(app.contentResolver.openInputStream(uris.first())).bufferedReader().use { it.readText() }
            assertTrue(text.contains("id=73 rev=2 PLAY_FAILED error=IllegalStateException"))
            assertFalse(text.contains(token))
            val db = File(app.noBackupFilesDir, "delivery.db")
            assertTrue(db.isFile)
            val authority = requireNotNull(uris.first().authority)
            assertFalse(requireNotNull(app.packageManager.resolveContentProvider(authority, 0)).exported)
            for (file in listOf(db, File(app.cacheDir, "other.txt"), File(app.dataDir, "shared_prefs/reminders.xml"))) {
                assertThrows(IllegalArgumentException::class.java) { FileProvider.getUriForFile(app, authority, file) }
            }
        } finally {
            files.forEach { it.delete() }
        }
    }
}
