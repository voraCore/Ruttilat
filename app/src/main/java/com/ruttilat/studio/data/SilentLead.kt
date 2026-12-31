package com.ruttilat.studio.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.sqrt

/**
 * Several recordings on Quran.com hold up to three seconds of silence before their first word, and the publisher says nothing about
 * them. Whether something is spoken there is heard in the recording itself, never assumed: only a silent lead lets the same edition's
 * basmalah be placed before it. Anything audible stays an unidentified opening.
 */
internal class SilentLead(context: Context) {
    private val application = context.applicationContext
    private val known = application.getSharedPreferences("recitation-leads-v1", Context.MODE_PRIVATE)

    /** [origin] names the recording; [local] is its file when the device has it, starting at [fromMs] for a part of a longer one. */
    suspend fun isSilent(origin: String, firstWordMs: Long, local: File? = null, fromMs: Long = 0): Boolean {
        if (firstWordMs - fromMs !in 1L..LONGEST_LEAD_MS) return false
        val key = origin.takeIf { it.isNotBlank() && fromMs == 0L }?.let { digest("$it\n$firstWordMs") }
        if (key != null && known.contains(key)) return known.getBoolean(key, false)
        val work = File(application.cacheDir, "lead-${UUID.randomUUID()}")
        return try {
            withContext(Dispatchers.IO) { check(work.mkdirs()) }
            val source = local ?: File(work, "head.mp3").also { firstBytes(origin, it, HEAD_BYTES + (firstWordMs + SPEECH_MS) * BYTES_PER_MS) }
            val end = minOf(firstWordMs + SPEECH_MS, soundDuration(source) - EDGE_MS)
            if (end - firstWordMs < LEAST_SPEECH_MS) return false
            val clip = stablePcmAudioClip(application, source, fromMs, end, File(work, "lead.wav"))
            val silent = leadHoldsNoSpeech(windowLevels(clip), firstWordMs - fromMs)
            if (key != null) known.edit().apply { if (known.all.size > MOST_KNOWN) clear() }.putBoolean(key, silent).apply()
            silent
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: IOException) { false }
        finally { withContext(NonCancellable + Dispatchers.IO) { work.deleteRecursively() } }
    }

    private suspend fun firstBytes(address: String, target: File, count: Long) =
        withPublisherResponse(address, 12_000, 15_000, configure = {
            setRequestProperty("Accept-Encoding", "identity"); setRequestProperty("Range", "bytes=0-${count - 1}")
        }) { connection, status ->
            if (status != HttpURLConnection.HTTP_OK && status != HttpURLConnection.HTTP_PARTIAL) throw connection.publisherStatus(status)
            connection.inputStream.use { input -> target.outputStream().use { output ->
                val buffer = ByteArray(32 * 1024)
                var left = count
                while (left > 0) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    left -= read
                }
            } }
        }

    private suspend fun soundDuration(file: File): Long = withContext(Dispatchers.IO) {
        val extractor = android.media.MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).map(extractor::getTrackFormat)
                .first { it.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                .getLong(android.media.MediaFormat.KEY_DURATION) / 1_000
        } catch (error: RuntimeException) { throw IOException(error) } finally { extractor.release() }
    }

    private suspend fun windowLevels(clip: StablePcmClip): DoubleArray = withContext(Dispatchers.IO) {
        val samples = ByteBuffer.wrap(clip.file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).apply { position(44) }.asShortBuffer()
        val window = clip.sampleRate / (1_000 / WINDOW_MS) * clip.channels
        DoubleArray(samples.remaining() / window) {
            var energy = 0.0
            repeat(window) { val value = samples.get() / 32_768.0; energy += value * value }
            sqrt(energy / window)
        }
    }

    private fun digest(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val LONGEST_LEAD_MS = 8_000L
        const val SPEECH_MS = 2_500L
        const val LEAST_SPEECH_MS = 600L
        const val EDGE_MS = 200L
        const val HEAD_BYTES = 64L * 1024
        const val BYTES_PER_MS = 40L
        const val MOST_KNOWN = 3_000
    }
}

internal const val WINDOW_MS = 20
/** A published word clock may begin up to this much after the first sound of its word. */
private const val WORD_ATTACK_MS = 250L
/** 22 dB under the recitation that follows: above a room's noise and an old tape's hiss, below any spoken word. */
private const val SILENCE_SHARE = .08

/** [levels] are the loudness of each [WINDOW_MS], with the first word at [firstWordMs]. A single click is not speech. */
internal fun leadHoldsNoSpeech(levels: DoubleArray, firstWordMs: Long): Boolean {
    val word = (firstWordMs / WINDOW_MS).toInt()
    if (word + 25 > levels.size) return false
    val speech = levels.copyOfRange(word, levels.size).also { it.sort() }.let { it[it.size * 9 / 10] }
    if (speech < .005) return false
    return (0 until (word - WORD_ATTACK_MS / WINDOW_MS).toInt().coerceAtLeast(0)).count { levels[it] > speech * SILENCE_SHARE } <= 2
}
