package com.ruttilat.studio.data

import java.util.UUID
import kotlin.math.pow

/**
 * What the maker of a video asks for the voice in it. Everything here is off to begin with, and then the recording is played byte for byte as its
 * publisher made it. It belongs to one video: the recording itself, the player and the Mushaf never know of it.
 */
data class VoiceTone(
    /** Louder or softer, in decibels. */
    val level: Float = 0f,
    /** Everything lower than this is taken out, such as the hum of a fan or of a hall. Nothing is taken out at 0. */
    val lowCut: Int = 0,
    /** Decibels at each of [BANDS]. */
    val bands: List<Float> = FLAT,
    /** Brings what is far and what is near closer to each other, 0 to 1. */
    val even: Float = 0f,
    /** How much of a hall is heard behind the voice, 0 to 1, and how large the hall is. */
    val hall: Float = 0f,
    val hallSize: Float = .5f,
    /** The voice comes and goes over this long at the two ends of the video. */
    val fadeInMs: Int = 0,
    val fadeOutMs: Int = 0,
    /** Decibels that single verses are raised or lowered by, on top of [level]. */
    val verses: Map<Int, Float> = emptyMap(),
) {
    val untouched: Boolean get() = this == NONE || copy(hallSize = NONE.hallSize, verses = verses.filterValues { it != 0f }) == NONE
    val valid: Boolean get() = level.within(-24f, 12f) && lowCut in 0..300 && bands.size == BANDS.size && bands.all { it.within(-12f, 12f) } && even.within(0f, 1f) && hall.within(0f, 1f) &&
        hallSize.within(0f, 1f) && fadeInMs in 0..LONGEST_FADE_MS && fadeOutMs in 0..LONGEST_FADE_MS && verses.size <= 287 && verses.all { (ayah, change) -> ayah in 0..286 && change.within(-24f, 12f) }

    companion object {
        /** The middle of each band, in hertz. */
        val BANDS = listOf(100, 300, 1_000, 3_000, 8_000)
        val FLAT = List(BANDS.size) { 0f }
        val NONE = VoiceTone()
        const val LONGEST_FADE_MS = 10_000
    }
}

/** Ready treatments. Each one is only a place to begin from: all of its values can be seen and changed. */
enum class VoiceLook(val id: String, val tone: VoiceTone) {
    ORIGINAL("original", VoiceTone()),
    CLEAR("clear", VoiceTone(lowCut = 80, bands = listOf(0f, -2f, 0f, 3f, 2f), even = .3f)),
    WARM("warm", VoiceTone(lowCut = 50, bands = listOf(2.5f, 1.5f, 0f, -1f, -1.5f), even = .25f)),
    STEADY("steady", VoiceTone(lowCut = 70, even = .75f)),
    QUIETER_ROOM("quiet", VoiceTone(lowCut = 130, bands = listOf(-3f, -1f, .5f, 1f, -5f), even = .15f)),
    HALL("hall", VoiceTone(lowCut = 70, hall = .22f, hallSize = .45f)),
    MOSQUE("mosque", VoiceTone(lowCut = 90, bands = listOf(-1f, -1f, 0f, 1f, 0f), hall = .4f, hallSize = .85f));

    companion object {
        /** The one that [tone] is, whatever was set for single verses and for the ends of the video. */
        fun of(tone: VoiceTone): VoiceLook? = entries.firstOrNull { it.tone.kept(tone) == tone }
        private fun VoiceTone.kept(from: VoiceTone) = copy(fadeInMs = from.fadeInMs, fadeOutMs = from.fadeOutMs, verses = from.verses, hallSize = if (hall == 0f) from.hallSize else hallSize)
    }
    fun over(old: VoiceTone) = tone.kept(old)
}

/** A sound of the maker's own beside the voice, such as rain or an introduction. The file stays where it is on the phone. */
data class SoundTrack(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val name: String,
    /** How long the file is. */
    val lengthMs: Long,
    /** Where it begins in the video, and what part of the file is used. */
    val startMs: Long = 0,
    val fromMs: Long = 0,
    val untilMs: Long = lengthMs,
    /** Said again from its beginning until [endMs], or until the end of the video. */
    val loops: Boolean = false,
    val endMs: Long? = null,
    /** 0 to 1. */
    val volume: Float = .35f,
    /** How much of it goes away while the voice is heard, 0 to 1. */
    val yields: Float = .6f,
    val fadeInMs: Int = 1_000,
    val fadeOutMs: Int = 1_500,
    val muted: Boolean = false,
    val needsRelink: Boolean = false,
) {
    val partMs: Long get() = (untilMs - fromMs).coerceAtLeast(1)
    fun endIn(filmMs: Long): Long = minOf(filmMs, endMs ?: filmMs, if (loops) Long.MAX_VALUE else startMs + partMs)
    /** The place of the file that is heard at [timeMs] of the video. */
    fun placeAt(timeMs: Long, filmMs: Long): Long? = (timeMs - startMs).takeIf { it >= 0 && timeMs < endIn(filmMs) }?.let { fromMs + it % partMs }
    val valid: Boolean get() = id.isNotBlank() && id.length <= 200 && uri.length <= 8192 && (uri.isNotBlank() || needsRelink) && name.length <= 500 && lengthMs in 1..LONGEST_MS && startMs in 0..LONGEST_MS &&
        fromMs in 0 until lengthMs && untilMs in (fromMs + 1)..lengthMs && (endMs == null || endMs > startMs) && volume.within(0f, 1f) && yields.within(0f, 1f) && fadeInMs in 0..VoiceTone.LONGEST_FADE_MS && fadeOutMs in 0..VoiceTone.LONGEST_FADE_MS

    companion object { const val LONGEST_MS = 24 * 60 * 60_000L; const val MOST = 4; const val LEAST_MS = 500L }
}

data class SoundMix(val voice: VoiceTone = VoiceTone.NONE, val tracks: List<SoundTrack> = emptyList()) {
    val valid: Boolean get() = voice.valid && tracks.size <= SoundTrack.MOST && tracks.all { it.valid } && tracks.map { it.id }.distinct().size == tracks.size
}

private fun Float.within(least: Float, most: Float) = isFinite() && this in least..most
fun decibels(value: Float): Float = 10f.pow(value / 20f)

/** Strength over the time of the video: straight between its points, and the same as the nearest of them outside. */
class SoundCurve(points: List<Pair<Long, Float>>) {
    private val times = LongArray(points.size) { points[it].first }
    private val values = FloatArray(points.size) { points[it].second }
    fun at(timeMs: Long): Float {
        if (times.isEmpty()) return 1f
        var low = 0
        var high = times.size
        while (low < high) { val middle = (low + high) / 2; if (times[middle] <= timeMs) low = middle + 1 else high = middle }
        if (low == 0) return values[0]
        if (low == times.size) return values.last()
        val span = (times[low] - times[low - 1]).coerceAtLeast(1)
        return values[low - 1] + (values[low] - values[low - 1]) * (timeMs - times[low - 1]) / span
    }
    override fun equals(other: Any?) = other is SoundCurve && times.contentEquals(other.times) && values.contentEquals(other.values)
    override fun hashCode() = times.contentHashCode() * 31 + values.contentHashCode()
}

/** The treatment of a voice with its strength at every moment of the video. */
data class VoicePlan(val tone: VoiceTone, val strength: SoundCurve) {
    companion object { val UNTOUCHED = VoicePlan(VoiceTone.NONE, SoundCurve(emptyList())) }
    val untouched: Boolean get() = tone.untouched
}

/** From one verse to the next the strength changes this slowly, so that no step is heard. */
private const val STEP_MS = 120L

fun StudioProject.voicePlan(): VoicePlan {
    val tone = mix.voice
    if (tone.untouched) return VoicePlan.UNTOUCHED
    val from = leadInMs
    val until = sourceEndMs()
    // The change of each verse holds from its first word to the first word of the next one.
    val verses = frames.flatMap { it.words }.fold(mutableListOf<Pair<Long, Float>>()) { all, word ->
        val change = tone.verses[word.ayahNumber] ?: 0f
        if (all.isEmpty() || all.last().second != change) all += word.startMs to change
        all
    }
    fun change(time: Long) = decibels(verses.lastOrNull { it.first <= time }?.second ?: verses.firstOrNull()?.second ?: 0f)
    fun fade(time: Long): Float {
        val comes = if (tone.fadeInMs == 0) 1f else ((time - from).toFloat() / tone.fadeInMs).coerceIn(0f, 1f)
        val goes = if (tone.fadeOutMs == 0) 1f else ((until - time).toFloat() / tone.fadeOutMs).coerceIn(0f, 1f)
        return minOf(comes, goes)
    }
    val moments = buildSet {
        add(from); add(until)
        if (tone.fadeInMs > 0) add(from + tone.fadeInMs)
        if (tone.fadeOutMs > 0) add((until - tone.fadeOutMs).coerceAtLeast(from))
        verses.drop(1).forEach { (time, _) -> add((time - STEP_MS).coerceAtLeast(from)); add(time) }
    }.sorted()
    return VoicePlan(tone, SoundCurve(moments.map { time -> time to fade(time) * change(if (verses.any { it.first == time + STEP_MS }) time - 1 else time) }))
}

/** When the voice is heard. Silences shorter than a breath belong to it. */
fun StudioProject.voiceSpans(): List<LongRange> {
    if (!includeRecitation) return emptyList()
    if (sound != null) return listOf(leadInMs..sourceEndMs())
    return frames.flatMap { it.words }.fold(mutableListOf<LongRange>()) { all, word ->
        val last = all.lastOrNull()
        if (last != null && word.startMs - last.last < BREATH_MS) all[all.lastIndex] = last.first..maxOf(last.last, word.endMs) else all += word.startMs..word.endMs
        all
    }
}
private const val BREATH_MS = 1_400L
/** It goes before the voice comes, and comes back slower than it went. */
private const val YIELD_MS = 450L
private const val RETURN_MS = 900L

/** How strong a second sound is at every moment: its own strength, less while the voice is heard, and its coming and going. */
fun StudioProject.strengthOf(track: SoundTrack, spans: List<LongRange> = voiceSpans()): SoundCurve {
    val end = track.endIn(durationMs())
    if (track.muted || end <= track.startMs) return SoundCurve(listOf(0L to 0f))
    val low = 1f - track.yields
    fun yielding(time: Long): Float {
        val next = spans.firstOrNull { it.last + RETURN_MS > time } ?: return 1f
        return when {
            time < next.first - YIELD_MS -> 1f
            time < next.first -> 1f - (1f - low) * (time - next.first + YIELD_MS) / YIELD_MS
            time <= next.last -> low
            else -> minOf(low + (1f - low) * (time - next.last) / RETURN_MS, spans.firstOrNull { it.first > time }?.let { after -> if (time < after.first - YIELD_MS) 1f else 1f - (1f - low) * (time - after.first + YIELD_MS) / YIELD_MS } ?: 1f)
        }
    }
    fun fade(time: Long): Float {
        val comes = if (track.fadeInMs == 0) 1f else (time - track.startMs).toFloat() / track.fadeInMs
        val goes = if (track.fadeOutMs == 0) 1f else (end - time).toFloat() / track.fadeOutMs
        return minOf(comes, goes).coerceIn(0f, 1f)
    }
    val moments = buildSet {
        add(track.startMs); add(end); add((track.startMs + track.fadeInMs).coerceAtMost(end)); add((end - track.fadeOutMs).coerceAtLeast(track.startMs))
        spans.forEachIndexed { index, span ->
            addAll(listOf(span.first - YIELD_MS, span.first, span.last, span.last + RETURN_MS))
            // Where it has no time to come back whole, the turning point lies between the two.
            spans.getOrNull(index + 1)?.let { next -> val gap = next.first - span.last; if (gap < YIELD_MS + RETURN_MS) add(span.last + gap * RETURN_MS / (YIELD_MS + RETURN_MS)) }
        }
    }.filter { it in track.startMs..end }.sorted()
    return SoundCurve(moments.map { it to track.volume * yielding(it) * fade(it) })
}
