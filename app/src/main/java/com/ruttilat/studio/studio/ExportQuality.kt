package com.ruttilat.studio.studio

import android.media.MediaCodecList
import android.media.MediaFormat
import com.ruttilat.studio.R
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.tell
import kotlin.math.ceil

data class ExportSizeEstimate(val durationMs: Long, val videoBitrate: Int, val audioBitrate: Int, val estimatedBytes: Long)

/** A target bitrate estimate; content complexity and muxer overhead change the actual file size. */
object ExportQuality {
    val resolutions = listOf(720, 1080, 1440)
    /** 4K is offered only where an encoder of this device says that it makes it. */
    val offered: List<Int> by lazy {
        val largest = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }.mapNotNull { info ->
            info.supportedTypes.firstOrNull { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }?.let { info.getCapabilitiesForType(it).videoCapabilities }
        }.any { it.areSizeAndRateSupported(3840, 2160, 30.0) } }.getOrDefault(false)
        if (largest) resolutions + 2160 else resolutions
    }
    val frameRates = listOf(30, 60)
    const val AUDIO_BITRATE = 256_000

    fun about(resolution: Int): String = say(when (resolution) { 720 -> R.string.quality_smaller; 1080 -> R.string.quality_clear; 1440 -> R.string.quality_clearer; else -> R.string.quality_highest })

    fun resolutionLabel(value: Int): String = when (value) {
        1440 -> "2K · 1440p"
        2160 -> "4K · 2160p"
        else -> "${value}p"
    }

    fun videoBitrate(resolution: Int, frameRate: Int): Int {
        require(frameRate in frameRates)
        val base = when (resolution) {
            720 -> 8_000_000
            1080 -> 16_000_000
            1440 -> 28_000_000
            2160 -> 50_000_000
            else -> tell(say(R.string.export_quality_not_supported))
        }
        return if (frameRate == 60) base * 3 / 2 else base
    }

    fun estimate(durationMs: Long, resolution: Int, frameRate: Int, includeAudio: Boolean): ExportSizeEstimate {
        require(durationMs >= 0)
        val video = videoBitrate(resolution, frameRate)
        val audio = if (includeAudio) AUDIO_BITRATE else 0
        val bytes = ceil(durationMs.toDouble() * (video.toLong() + audio) / 8_000.0)
        requireTold(bytes.isFinite() && bytes <= Long.MAX_VALUE) { say(R.string.film_too_long_choose_shorter_range) }
        return ExportSizeEstimate(durationMs, video, audio, bytes.toLong())
    }
}
