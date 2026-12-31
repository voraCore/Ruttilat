package com.ruttilat.studio.studio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.ruttilat.studio.data.SoundCurve
import com.ruttilat.studio.data.VoicePlan
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Holds the treatment of a voice from one page of a recitation to the next, so that a hall does not fall silent between them. */
internal class VoiceMemory { var chain: VoiceChain? = null }

/**
 * Puts a [VoicePlan] on sixteen-bit sound. While nothing is asked for, every byte passes as it came. [startsAt] is the moment of the video its first sample
 * belongs to; a preview that jumps tells the next one through [goesTo].
 */
@OptIn(UnstableApi::class)
internal class VoiceProcessor(@Volatile var plan: VoicePlan, startsAt: Long = 0, private val memory: VoiceMemory = VoiceMemory(), private val lasting: Boolean = false) : BaseAudioProcessor() {
    @Volatile private var next: Long? = startsAt
    private var fromMs = startsAt
    private var passed = 0L
    private var samples = FloatArray(0)
    val chain: VoiceChain? get() = memory.chain

    fun goesTo(timeMs: Long) { next = timeMs }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        val rate = inputAudioFormat.sampleRate
        val channels = inputAudioFormat.channelCount
        val jump = next
        next = null
        // Without a jump the sound goes on where it was, also where one page has another rate than the page before it.
        fromMs = jump ?: if (oldRate > 0) fromMs + passed * 1000 / oldRate else fromMs
        passed = 0
        oldRate = rate
        val chain = memory.chain
        if (chain == null || chain.rate != rate || chain.channels != channels) memory.chain = if (rate > 0 && channels > 0) VoiceChain(rate, channels) else null
        else if (!lasting && jump != null) chain.clear()
    }
    private var oldRate = 0

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val chain = memory.chain
        val now = plan
        val channels = inputAudioFormat.channelCount
        val frames = size / 2 / channels
        if (now.untouched || chain == null) out.put(inputBuffer)
        else {
            val count = frames * channels
            if (samples.size < count) samples = FloatArray(count)
            for (index in 0 until count) samples[index] = inputBuffer.short / 32768f
            chain.wear(now.tone)
            val rate = inputAudioFormat.sampleRate
            chain.work(samples, frames) { frame -> now.strength.at(fromMs + (passed + frame) * 1000 / rate) }
            for (index in 0 until count) out.putShort((samples[index] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
            inputBuffer.position(inputBuffer.limit())
        }
        passed += frames
        out.flip()
    }
}

/** The strength of a second sound over the time of the video. */
@OptIn(UnstableApi::class)
internal class StrengthProcessor(private val curve: SoundCurve, private val startsAt: Long) : BaseAudioProcessor() {
    private var passed = 0L
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }
    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val channels = inputAudioFormat.channelCount
        var strength = 0f
        for (frame in 0 until size / 2 / channels) {
            if (frame and 31 == 0) strength = curve.at(startsAt + (passed + frame) * 1000 / inputAudioFormat.sampleRate)
            repeat(channels) { out.putShort((inputBuffer.short * strength).roundToInt().coerceIn(-32768, 32767).toShort()) }
        }
        passed += size / 2 / channels
        out.flip()
    }
}
