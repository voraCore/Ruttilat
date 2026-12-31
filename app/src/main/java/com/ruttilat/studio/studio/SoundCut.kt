package com.ruttilat.studio.studio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.ruttilat.studio.R
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.soundLength
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Takes a part out of a recording as it was published: its pieces are copied and none of them is written anew, so it takes a moment and loses nothing. Only
 * where the kind of the file does not allow that is the part written again, and where even that fails the whole recording is kept.
 * Gives the moment of the recording at which [out] begins. With [onlySound] the picture of a film never comes with it.
 */
@OptIn(UnstableApi::class)
internal suspend fun cutSound(context: Context, sound: File, fromMs: Long, untilMs: Long, out: File, onlySound: Boolean = false, onProgress: (Int) -> Unit = {}): Long {
    val asked = untilMs - fromMs
    fun whole(began: Long) = out.length() > 0 && soundLength(out) + 300 + (began - fromMs).coerceAtLeast(0) >= asked
    val length = runCatching { soundLength(sound) }.getOrDefault(0)
    // Nothing worth a cut stands before it or after it.
    if (!onlySound && length > 0 && fromMs <= 2_000 && untilMs >= length - 2_000) { sound.copyTo(out, overwrite = true); return 0 }
    for (copy in listOf<suspend () -> Long?>({ Mp3Places.cut(sound, out, fromMs, untilMs) }, { copySamples(sound, out, fromMs, untilMs, onProgress) })) {
        val began = try { copy() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        if (began != null && runCatching { whole(began) }.getOrDefault(false)) return began
        out.delete()
    }
    try {
        writeAudio(context, listOf(soundItem(Uri.fromFile(sound), fromMs, asked)), out, say(R.string.device_save_failed), VOICE_BITRATE, onProgress)
        if (whole(fromMs)) return fromMs
    } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { }
    out.delete()
    checkTold(!onlySound) { say(R.string.no_sound_in_file) }
    sound.copyTo(out)
    return 0
}

/** The samples of an MPEG-4 file, whose own table says exactly where each of them is. */
private suspend fun copySamples(sound: File, out: File, fromMs: Long, untilMs: Long, onProgress: (Int) -> Unit): Long? {
    val named = RandomAccessFile(sound, "r").use { file -> if (file.length() < 12) return null; ByteArray(4).also { file.seek(4); file.readFully(it) }.decodeToString() == "ftyp" }
    if (!named) return null
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    try {
        extractor.setDataSource(sound.absolutePath)
        val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == "audio/mp4a-latm" } ?: return null
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        extractor.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val began = extractor.sampleTime.takeIf { it in 0..fromMs * 1000 + 100_000 } ?: return null
        val writer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
        val written = writer.addTrack(format)
        writer.start()
        val buffer = ByteBuffer.allocate(maxOf(1 shl 16, if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0))
        val info = MediaCodec.BufferInfo()
        var shown = -1
        while (true) {
            currentCoroutineContext().ensureActive()
            val time = extractor.sampleTime
            ((time / 1000 - fromMs) * 100 / (untilMs - fromMs).coerceAtLeast(1)).toInt().coerceIn(0, 100).let { if (it != shown) { shown = it; onProgress(it) } }
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0 || time < 0 || time > untilMs * 1000) break
            info.set(0, size, time - began, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            writer.writeSampleData(written, buffer, info)
            if (!extractor.advance()) break
        }
        writer.stop()
        return began / 1000
    } finally {
        muxer?.let { runCatching { it.release() } }
        extractor.release()
    }
}
