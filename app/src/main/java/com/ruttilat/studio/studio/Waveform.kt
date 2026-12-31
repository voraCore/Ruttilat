package com.ruttilat.studio.studio

import android.content.Context
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.VoiceLevels
import com.ruttilat.studio.data.sourceEndMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The loudness of the recitation as it is heard, one step for every [STEP_MS]. It is measured from the audio of the project, so a
 * pause on the track is a pause in the voice. Zero means not measured yet.
 */
class Waveform(val steps: ByteArray, val measured: Int) {
    /** The loudest moment between two times of the film, from 0 to 1, or null where nothing has been measured. */
    fun peak(fromMs: Long, untilMs: Long): Float? {
        val first = (fromMs / STEP_MS).toInt()
        if (fromMs < 0 || first >= measured) return null
        var peak = 0
        for (index in first..(untilMs / STEP_MS).toInt().coerceIn(first, measured - 1)) peak = maxOf(peak, steps[index].toInt() and 0xFF)
        return if (peak == 0) null else (peak - 1) / 254f
    }

    companion object {
        const val STEP_MS = 40L
        private const val LIMIT_MS = 4 * 60 * 60 * 1000L
        private val kept = object : LinkedHashMap<String, Waveform>(4, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Waveform>?) = size > 3
        }

        private data class Clip(val uri: String, val sourceStartMs: Long, val filmStartMs: Long, val durationMs: Long)

        private fun clips(project: StudioProject): List<Clip> = when {
            !project.includeRecitation -> emptyList()
            project.audioUri != null -> listOf(Clip(project.audioUri, 0, project.leadInMs, project.sourceEndMs() - project.leadInMs))
            project.sourceAudioPages.isNotEmpty() -> project.sourceAudioPages.map { Clip(it.uri, 0, it.startMs + project.leadInMs, it.durationMs) }
            project.timingAudioUri != null -> listOf(Clip(project.timingAudioUri, project.timingOffsetMs, project.leadInMs, project.sourceEndMs() - project.leadInMs))
            else -> emptyList()
        }.filter { it.durationMs > 0 }

        /** What the measurement depends on. A change of text, colour or layers keeps the same wave. */
        fun key(project: StudioProject): String? = clips(project).takeIf { it.isNotEmpty() && project.sourceEndMs() < LIMIT_MS }?.joinToString("|") { "${it.uri}@${it.sourceStartMs}+${it.durationMs}>${it.filmStartMs}" }

        /** Publishes what it has while it works, so a long surah shows its beginning at once. Failure leaves the track empty. */
        suspend fun measure(context: Context, project: StudioProject, onChange: suspend (Waveform) -> Unit) {
            val key = key(project) ?: return
            synchronized(kept) { kept[key] }?.let { return onChange(it) }
            val clips = clips(project)
            val steps = ByteArray((clips.maxOf { it.filmStartMs + it.durationMs } / STEP_MS).toInt() + 1)
            var reached = 0
            withContext(Dispatchers.IO) {
                var told = System.nanoTime()
                clips.forEach { clip ->
                    try {
                        loudness(context, clip) { timeMs, level ->
                            val index = ((clip.filmStartMs + timeMs) / STEP_MS).toInt()
                            if (index in steps.indices) {
                                // The ear hears ratios, so quiet endings stay visible beside the loudest syllable.
                                val value = 1 + (kotlin.math.sqrt(level.coerceIn(0f, 1f)) * 254).toInt()
                                if (value > (steps[index].toInt() and 0xFF)) steps[index] = value.toByte()
                                reached = maxOf(reached, index + 1)
                            }
                            if (System.nanoTime() - told > 400_000_000L) { told = System.nanoTime(); onChange(Waveform(steps, reached)) }
                        }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { }
                }
            }
            val done = Waveform(steps, reached)
            if (reached > 0) synchronized(kept) { kept[key] = done }
            onChange(done)
        }

        private suspend fun loudness(context: Context, clip: Clip, onLevel: suspend (Long, Float) -> Unit) = decodeSound(context, clip.uri, clip.sourceStartMs, clip.durationMs) { sound ->
            // One channel read at every fourth sample already carries the outline of a voice.
            val window = (sound.rate * STEP_MS / 1000 / 2).toInt().coerceAtLeast(1)
            var frame = 0
            while (frame < sound.frames) {
                var peak = 0f
                val until = minOf(frame + window, sound.frames)
                for (at in frame until until step 4) peak = maxOf(peak, abs(sound.sample(at)).toFloat())
                val timeUs = sound.timeUs + frame * 1_000_000L / sound.rate
                if (timeUs in clip.sourceStartMs * 1000 until (clip.sourceStartMs + clip.durationMs) * 1000) onLevel(timeUs / 1000 - clip.sourceStartMs, peak)
                frame = until
            }
        }

        /** The strength of the voice through a whole recording. What is measured so far is told while it goes on, so work can begin at once. */
        internal suspend fun voice(context: Context, uri: String, onChange: suspend (VoiceLevels) -> Unit): VoiceLevels = withContext(Dispatchers.IO) {
            val step = 10L
            var levels = FloatArray(60_000)
            var reached = 0
            var energy = 0.0
            var samples = 0
            var told = System.nanoTime()
            decodeSound(context, uri, 0, LIMIT_MS) { sound ->
                for (frame in 0 until sound.frames step 2) {
                    val at = ((sound.timeUs + frame * 1_000_000L / sound.rate) / 1000 / step).toInt()
                    if (at > reached) {
                        if (at >= levels.size) levels = levels.copyOf(maxOf(at + 1, levels.size * 2))
                        levels[reached] = if (samples == 0) 0f else kotlin.math.sqrt(energy / samples).toFloat()
                        reached = at; energy = 0.0; samples = 0
                    }
                    energy += sound.sample(frame).let { it * it }; samples++
                }
                if (System.nanoTime() - told > 700_000_000L) { told = System.nanoTime(); onChange(VoiceLevels(levels.copyOf(reached), 0, step)) }
            }
            VoiceLevels(levels.copyOf(reached), 0, step).also { onChange(it) }
        }

        /** The strength of the voice between two times of the film, closely enough to tell one word from the next. */
        internal suspend fun levels(context: Context, project: StudioProject, fromMs: Long, untilMs: Long): VoiceLevels = withContext(Dispatchers.IO) {
            val step = 10L
            val from = fromMs.coerceAtLeast(0)
            val count = ((untilMs - from) / step).toInt().coerceIn(0, 360_000) + 1
            val energy = DoubleArray(count)
            val samples = IntArray(count)
            clips(project).forEach { clip ->
                val start = maxOf(from, clip.filmStartMs)
                val end = minOf(untilMs, clip.filmStartMs + clip.durationMs)
                if (end <= start) return@forEach
                val source = clip.sourceStartMs + start - clip.filmStartMs
                decodeSound(context, clip.uri, source, end - start) { sound ->
                    for (frame in 0 until sound.frames step 2) {
                        val film = (sound.timeUs + frame * 1_000_000L / sound.rate) / 1000 - source + start
                        val at = ((film - from) / step).toInt()
                        if (film >= start && at in 0 until count) { energy[at] += sound.sample(frame).let { it * it }; samples[at]++ }
                    }
                }
            }
            VoiceLevels(FloatArray(count) { if (samples[it] == 0) 0f else kotlin.math.sqrt(energy[it] / samples[it]).toFloat() }, from, step)
        }
    }
}
