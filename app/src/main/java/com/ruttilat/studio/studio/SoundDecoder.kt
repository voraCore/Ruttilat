package com.ruttilat.studio.studio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.net.toUri
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.ruttilat.studio.R
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.say
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One piece of decoded sound. [buffer] stands at its first sample and holds [frames] moments of [channels] samples. */
internal class DecodedSound(val buffer: ByteBuffer, val frames: Int, val timeUs: Long, val rate: Int, val channels: Int, val encoding: Int) {
    private val first = buffer.position()
    private val width = pcmBytes(encoding)

    fun sample(frame: Int, channel: Int = 0): Double { buffer.position(first + (frame * channels + channel) * width); return pcmSample(buffer, encoding) }
}

/** Gives the sound of a file piece by piece, from [startMs] and for [durationMs], as the device decodes it. */
internal suspend fun decodeSound(context: Context, uri: String, startMs: Long, durationMs: Long, onSound: suspend (DecodedSound) -> Unit) {
    var extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    try {
        extractor.setDataSource(context, uri.toUri(), null)
        val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: return).also { decoder = it }
        codec.configure(format, null, null, 0)
        codec.start()
        val reader = SoundReader.at(extractor, format.getString(MediaFormat.KEY_MIME).orEmpty(), SoundReader.file(uri), startMs * 1000)
        extractor = reader.extractor
        val endUs = (startMs + durationMs) * 1000
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        val info = MediaCodec.BufferInfo()
        var fed = false
        var idle = 0
        while (idle < 800) {
            currentCoroutineContext().ensureActive()
            while (!fed) {
                val index = codec.dequeueInputBuffer(0)
                if (index < 0) break
                val size = codec.getInputBuffer(index)?.let { it.clear(); extractor.readSampleData(it, 0) } ?: -1
                if (size < 0 || reader.timeUs >= endUs) { codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                else { codec.queueInputBuffer(index, 0, size, reader.timeUs, 0); extractor.advance() }
            }
            val index = codec.dequeueOutputBuffer(info, 5_000)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) codec.outputFormat.let { next ->
                rate = next.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = next.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                encoding = if (next.containsKey("pcm-encoding")) next.getInteger("pcm-encoding") else AudioFormat.ENCODING_PCM_16BIT
            }
            if (index < 0) { idle++; continue }
            idle = 0
            if (info.size > 0) codec.getOutputBuffer(index)?.duplicate()?.order(ByteOrder.LITTLE_ENDIAN)?.let { buffer ->
                buffer.limit(info.offset + info.size).position(info.offset)
                onSound(DecodedSound(buffer, info.size / (pcmBytes(encoding) * channels), info.presentationTimeUs, rate, channels, encoding))
            }
            codec.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    } finally {
        decoder?.let { runCatching { it.stop() }; runCatching { it.release() } }
        extractor.release()
    }
}

internal fun pcmBytes(encoding: Int): Int = when (encoding) {
    AudioFormat.ENCODING_PCM_8BIT -> 1
    AudioFormat.ENCODING_PCM_16BIT -> 2
    AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
    AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 4
    else -> throw ToldIOException(say(R.string.kind_sound_file_not_supported))
}
internal fun pcmSample(buffer: ByteBuffer, encoding: Int): Double = when (encoding) {
    AudioFormat.ENCODING_PCM_8BIT -> ((buffer.get().toInt() and 255) - 128) / 128.0
    AudioFormat.ENCODING_PCM_16BIT -> buffer.short / 32768.0
    AudioFormat.ENCODING_PCM_FLOAT -> buffer.float.toDouble().also { check(it.isFinite()) }
    AudioFormat.ENCODING_PCM_32BIT -> buffer.int / 2147483648.0
    AudioFormat.ENCODING_PCM_24BIT_PACKED -> ((buffer.get().toInt() and 255) or ((buffer.get().toInt() and 255) shl 8) or (buffer.get().toInt() shl 16)) / 8388608.0
    else -> throw ToldIOException(say(R.string.kind_sound_file_not_supported))
}
