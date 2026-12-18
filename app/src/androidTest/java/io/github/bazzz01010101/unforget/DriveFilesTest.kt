package io.github.bazzz01010101.unforget

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DriveFilesTest {
    private val snapshot = EventBackup(listOf(Reminder(1, "Tea", 2000, 1000)), 30, 7)
    private val bytes = snapshot.encode().toByteArray()
    private val checksum = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test fun uploadIsPrivateVerifiedAndOnlyPrunesOlderLocalCopies() {
        val deleted = mutableListOf<String>()
        val files = JSONArray()
        for (i in 1..6) files.put(JSONObject().put("id", "id$i")
            .put("createdTime", "2026-03-0${i}T09:00:00Z").put("sha256Checksum", "a".repeat(64))
            .put("appProperties", JSONObject().put("source", if (i == 1) "other" else "local")))
        files.getJSONObject(5).getJSONObject("appProperties").put("count", "12")
        var verified = false
        val drive = DriveFiles { method, path, type, body ->
            when (method) {
                "GET" -> {
                    assertTrue(path.contains("spaces=appDataFolder"))
                    JSONObject().put("files", files).toString().toByteArray()
                }
                "POST" -> {
                    assertTrue(type!!.startsWith("multipart/related"))
                    val content = body!!.decodeToString()
                    assertTrue(content.contains("appDataFolder"))
                    assertTrue(content.contains(snapshot.encode()))
                    assertTrue(content.contains("\"count\":\"1\""))
                    JSONObject().put("sha256Checksum", if (verified) checksum else "invalid").toString().toByteArray()
                }
                else -> {
                    assertEquals("DELETE", method)
                    deleted.add(path)
                    byteArrayOf()
                }
            }
        }
        val copies = drive.list()
        assertEquals(12, copies.first().count)
        assertNull(copies.last().count)
        assertTrue(runCatching { drive.save(snapshot, "local") }.isFailure)
        assertTrue(deleted.isEmpty())
        verified = true
        drive.save(snapshot, "local")
        assertEquals(listOf("/drive/v3/files/id2"), deleted)
    }

    @Test fun retryFinishesInterruptedCleanupWithoutReuploadOrCountingInvalidCopies() {
        val files = JSONArray()
        for (i in 1..6) files.put(JSONObject().put("id", "id$i")
            .put("createdTime", "2026-03-0${i}T09:00:00Z")
            .put("sha256Checksum", if (i == 6) checksum else "a".repeat(64))
            .put("appProperties", JSONObject().put("source", "local")))
        files.put(files.getJSONObject(5))
        files.put(JSONObject(files.getJSONObject(5).toString()).put("id", "badDate").put("createdTime", "invalid"))
        files.put(JSONObject(files.getJSONObject(5).toString()).put("id", "noHash").put("sha256Checksum", JSONObject.NULL))
        val deleted = mutableListOf<String>()
        val drive = DriveFiles { method, path, _, _ ->
            when (method) {
                "GET" -> JSONObject().put("files", files).toString().toByteArray()
                "DELETE" -> { deleted.add(path); byteArrayOf() }
                else -> error("Unexpected $method")
            }
        }
        assertEquals(6, drive.list().size)
        drive.save(snapshot, "local")
        assertEquals(listOf("/drive/v3/files/id1"), deleted)
    }

    @Test fun restoreRejectsCorruptContent() {
        val drive = DriveFiles { _, _, _, _ -> bytes }
        val copy = DriveCopy("one", 0, "local", checksum)
        assertEquals(snapshot, drive.restore(copy))
        assertTrue(runCatching { drive.restore(copy.copy(checksum = "invalid")) }.isFailure)
    }
}
