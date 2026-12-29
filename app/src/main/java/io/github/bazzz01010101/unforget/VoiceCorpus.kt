package io.github.bazzz01010101.unforget

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject

/** The same signed PCM16 samples sent to TinyASR, before conversion to float. */
internal class SpeechClip {
    private val bytes = ByteBuffer.allocate(44 + 60 * 16_000 * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
        position(44)
    }

    fun append(samples: ShortArray, count: Int) {
        bytes.asShortBuffer().put(samples, 0, count)
        bytes.position(bytes.position() + 2 * count)
    }

    fun write(out: OutputStream) {
        val size = bytes.position()
        require(size > 44)
        val header = bytes.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        header.position(0)
        header.put("RIFF".toByteArray()).putInt(size - 8).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(size - 44)
        out.write(bytes.array(), 0, size)
    }
}

/** Publish a reference only after the WAV is durable. Interrupted files never enter an export. */
internal class VoiceCorpus(private val folder: File, total: Int) {
    private val run = DictationRun(File(folder, "manifest.json"), total, "ru-2")

    fun snapshot() = synchronized(lock) { run.snapshot() }

    fun save(number: Int, result: JSONObject, clip: SpeechClip) = synchronized(lock) {
        check(folder.isDirectory || folder.mkdirs())
        val wav = File(folder, "${number.toString().padStart(3, '0')}-${UUID.randomUUID()}.wav")
        try {
            FileOutputStream(wav).use { clip.write(it); it.fd.sync() }
            run.save(number, result.put("audio", wav.name))
        } catch (e: Exception) {
            wav.delete()
            throw e
        }
    }

    /** Only clips written by SpeechClip; never load an external path or an arbitrary WAV. */
    fun readSamples(name: String): FloatArray = synchronized(lock) {
        require(name.matches(clipName))
        val file = File(folder, name)
        require(file.length() in 46L..1_920_044L)
        val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val bytes = data.limit() - 44
        require(data.getInt(40) == bytes && bytes % 2 == 0)
        data.position(44)
        FloatArray(bytes / 2) { data.short / 32768f }
    }

    fun export(out: OutputStream) = synchronized(lock) {
        val state = run.snapshot()
        val attempts = state.getJSONArray("attempts")
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(state.toString(2).toByteArray())
            zip.closeEntry()
            for (i in 0 until attempts.length()) {
                val name = attempts.getJSONObject(i).getString("audio")
                require(name.matches(clipName))
                zip.putNextEntry(ZipEntry(name))
                File(folder, name).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun reset() = synchronized(lock) {
        run.reset()
        folder.listFiles()?.forEach { if (it.isFile) check(it.delete()) }
    }

    companion object {
        private val clipName = Regex("[0-9]{3}-[0-9a-f-]{36}[.]wav")
        private val lock = Any()
    }
}
