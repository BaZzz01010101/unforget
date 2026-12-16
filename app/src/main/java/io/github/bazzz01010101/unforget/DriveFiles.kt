package io.github.bazzz01010101.unforget

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import org.json.JSONObject

internal data class DriveCopy(val id: String, val created: Long, val source: String, val checksum: String, val count: Int? = null)

internal class DriveHttpError(val status: Int) : IOException("Drive HTTP $status")

internal fun interface DriveTransport {
    fun request(method: String, path: String, type: String?, data: ByteArray?): ByteArray
}

internal class DriveHttp(private val token: String) : DriveTransport {
    override fun request(method: String, path: String, type: String?, data: ByteArray?): ByteArray {
        val connection = URL("https://www.googleapis.com$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (data != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(data.size)
                connection.setRequestProperty("Content-Type", type)
                connection.outputStream.use { it.write(data) }
            }
            if (connection.responseCode !in 200..299) throw DriveHttpError(connection.responseCode)
            if (connection.responseCode == 204) return byteArrayOf()
            return connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(out.size() + n <= MAX_COPY_BYTES)
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }
}

private const val MAX_COPY_BYTES = 16 * 1024 * 1024
private const val FILE_NAME = "unforget-events.json"
private const val API = "/drive/v3"

internal class DriveFiles(private val transport: DriveTransport) {
    private fun get(path: String) = transport.request("GET", API + path, null, null)
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    fun owner(): String = JSONObject(get("/about?fields=user(permissionId)").decodeToString())
        .getJSONObject("user").getString("permissionId").also { require(it.isNotBlank()) }

    fun list(): List<DriveCopy> {
        val copies = mutableListOf<DriveCopy>()
        var page = ""
        do {
            val result = JSONObject(get("/files?spaces=appDataFolder&q=name%3D%27$FILE_NAME%27%20and%20trashed%3Dfalse" +
                "&fields=nextPageToken,files(id,createdTime,appProperties,sha256Checksum)&pageSize=100$page").decodeToString())
            val files = result.getJSONArray("files")
            for (i in 0 until files.length()) {
                val item = files.getJSONObject(i)
                val properties = item.optJSONObject("appProperties") ?: continue
                val id = item.getString("id")
                if (!id.matches(Regex("[A-Za-z0-9_-]+")) || !properties.has("source")) continue
                copies += DriveCopy(id, Instant.parse(item.getString("createdTime")).toEpochMilli(),
                    properties.getString("source"), item.getString("sha256Checksum"), properties.optInt("count", -1).takeIf { it >= 0 })
            }
            page = result.optString("nextPageToken").takeIf { it.isNotBlank() }?.let {
                "&pageToken=" + java.net.URLEncoder.encode(it, "UTF-8")
            }.orEmpty()
        } while (page.isNotEmpty())
        return copies.sortedByDescending { it.created }
    }

    fun restore(copy: DriveCopy): EventBackup {
        val bytes = get("/files/${copy.id}?alt=media")
        check(hash(bytes) == copy.checksum)
        return EventBackup.decode(bytes.decodeToString())
    }

    fun save(backup: EventBackup, source: String) {
        val json = backup.encode()
        val bytes = json.toByteArray()
        require(bytes.size <= MAX_COPY_BYTES)
        EventBackup.decode(json)
        val previous = list().filter { it.source == source }
        val digest = hash(bytes)
        if (previous.firstOrNull()?.checksum == digest) return
        val boundary = UUID.randomUUID().toString()
        val meta = JSONObject().put("name", FILE_NAME).put("parents", org.json.JSONArray().put("appDataFolder"))
            .put("appProperties", JSONObject().put("source", source).put("count", backup.events.size.toString()))
        val body = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
            "--$boundary\r\nContent-Type: application/json\r\n\r\n$json\r\n--$boundary--\r\n"
        val response = transport.request("POST", "/upload$API/files?uploadType=multipart&fields=id,sha256Checksum",
            "multipart/related; boundary=$boundary", body.toByteArray())
        check(JSONObject(response.decodeToString()).getString("sha256Checksum") == digest)
        // Keep five verified snapshots per installation. Never prune another phone's copies.
        for (old in previous.drop(4)) {
            transport.request("DELETE", "$API/files/${old.id}", null, null)
        }
    }
}
