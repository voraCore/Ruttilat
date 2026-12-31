package com.ruttilat.studio.data

import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.ui.listening.ListeningReader
import com.ruttilat.studio.ui.listening.ListeningVerseTiming
import com.ruttilat.studio.ui.listening.ReaderTiming
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal val missingStudioWords get() = say(R.string.edition_has_no_word_timing_all)
internal val missingStudioTiming get() = say(R.string.edition_has_no_sound_timing_all)

/** Every canonical position has its own published interval. Repeated occurrences of a word remain valid. */
internal fun completeWordClocks(count: Int, clocks: List<QuranWordAudioTiming>): Boolean {
    if (count <= 0 || clocks.size < count || clocks.any { it.wordIndex !in 1..count ||
            it.startMs < 0 || it.endMs <= it.startMs || it.endMs > QuranStructure.MAX_TIMELINE_MS }) return false
    if (clocks.map { it.wordIndex }.distinct() != (1..count).toList()) return false
    // Each articulation must actually advance the clock. Giving every word the ayah's
    // start (or end) is still one ayah boundary, even when the other endpoint differs.
    val starts = mutableMapOf<Long, Int>()
    val ends = mutableMapOf<Long, Int>()
    var previousStart = -1L
    return clocks.all { word ->
        val inOrder = word.startMs >= previousStart
        previousStart = word.startMs
        val startOwner = starts.put(word.startMs, word.wordIndex)
        val endOwner = ends.put(word.endMs, word.wordIndex)
        inOrder && (startOwner == null || startOwner == word.wordIndex) && (endOwner == null || endOwner == word.wordIndex)
    }
}

internal fun completeVerseClocks(verses: List<Verse>, timings: List<ListeningVerseTiming>): Boolean =
    verses.isNotEmpty() && timings.map { it.number } == verses.map { it.number } && verses.zip(timings).all { (verse, timing) ->
        val tokens = verse.publisherTokens()
        independentWordClocks(tokens, timing.words) && timing.words.all { word ->
            word.startMs >= (timing.startMs - 750L).coerceAtLeast(0L) &&
                (timing.endMs == null || word.endMs <= timing.endMs + 750L)
        }
    }

/**
 * A publisher sometimes writes the wrong word number on a correct clock (Quran.com, Alafasy 2:282: word 35 is numbered 118).
 * With one row per word and both neighbours numbered in place, the row's position names its word. The clocks are never touched.
 * For listening only: the Studio accepts nothing but what the publisher numbered itself.
 */
internal fun namedByPosition(count: Int, clocks: List<QuranWordAudioTiming>): List<QuranWordAudioTiming> {
    if (clocks.size != count) return clocks
    val wrong = clocks.indices.filter { clocks[it].wordIndex != it + 1 }
    val certain = wrong.isNotEmpty() && wrong.size <= 2 && wrong.all { it in 1 until clocks.lastIndex && it - 1 !in wrong && it + 1 !in wrong }
    return if (certain) clocks.mapIndexed { index, clock -> clock.copy(wordIndex = index + 1) } else clocks
}

internal fun independentWordClocks(tokens: List<String>, clocks: List<QuranWordAudioTiming>): Boolean =
    completeWordClocks(tokens.size, clocks) && !isAllocatedTiming(tokens, clocks)

/** Whole-utterance interpolation gives unique rows but puts every internal boundary on the same formula. */
private fun isAllocatedTiming(tokens: List<String>, words: List<QuranWordAudioTiming>): Boolean {
    // A single internal boundary can coincide with a midpoint in a real recitation.
    if (tokens.size < 3 || words.size != tokens.size ||
        words.zipWithNext().any { (before, after) -> before.endMs != after.startMs }) return false
    val start = words.first().startMs
    val duration = words.last().endMs - start
    fun followsWeights(weights: List<Int>): Boolean {
        if (weights.any { it <= 0 }) return false
        val total = weights.sum().toLong()
        var cumulative = 0L
        return (0 until words.lastIndex).all { index ->
            cumulative += weights[index]
            // Published milliseconds may be rounded or truncated at each division.
            abs((words[index].endMs - start) * total - duration * cumulative) < total
        }
    }
    return followsWeights(List(tokens.size) { 1 }) ||
        followsWeights(tokens.map { it.count(Char::isLetter) })
}

internal fun independentAyahSegments(verse: Verse, row: JSONObject, maximumEndMs: Long): Boolean {
    val raw = row.optJSONArray("segments") ?: return false
    return try {
        val clocks = (0 until raw.length()).map { index ->
            val item = raw.getJSONArray(index)
            if (item.length() != 4) return false
            fun integer(position: Int): Long? = publishedInteger(item.opt(position))
            val first = integer(0) ?: return false
            val last = integer(1) ?: return false
            val from = integer(2) ?: return false
            val to = integer(3) ?: return false
            if (first !in 0L..1_000L || last != first + 1 || to > maximumEndMs) return false
            QuranWordAudioTiming(last.toInt(), from, to)
        }
        completeWordClocks(verse.publisherTokens().size, clocks)
    } catch (_: Exception) { false }
}

internal fun StudioProject.requiredStudioRanges(): Map<Int, IntRange> = buildMap {
    put(surahId, startAyah..endAyah)
    // Hafs may borrow the first verse of al-Fatihah for it. In Warsh it is heard where the recording itself recites it.
    if (opensWithBasmalah && riwayah == Riwayah.HAFS) put(1, 1..1)
}

/** What a reader has for the verses of a project: how closely the text follows, and how long they last where the publisher gives their times. */
internal data class StudioCheck(val timing: ReaderTiming, val lengthMs: Long?)

private fun end(verse: ListeningVerseTiming): Long? = maxOf(verse.endMs ?: 0L, verse.words.maxOfOrNull { it.endMs } ?: 0L).takeIf { it > 0 }

/** One verse alone, from its first word. */
private fun verseLength(verse: ListeningVerseTiming): Long? = end(verse)?.minus(verse.words.minOfOrNull { it.startMs } ?: verse.startMs)?.takeIf { it > 0 }

/**
 * How long [clocks] last. Nothing is estimated from the text: a publisher that gives no times gives no length. A whole surah begins with its
 * recording, as its project does, and [basmalah] says whether the one inside the recording stays. [files] is given where every verse is a file.
 */
internal fun recitedLength(clocks: List<ListeningVerseTiming>, files: Int? = null, basmalah: Boolean = true): Long? {
    if (clocks.isEmpty()) return null
    if (files != null) return if (clocks.size != files) null else clocks.fold(0L as Long?) { sum, verse -> end(verse)?.let { sum?.plus(it) } }
    val first = clocks.first()
    val start = if (first.number == 1) 0L else minOf(first.startMs, first.words.minOfOrNull { it.startMs } ?: first.startMs)
    val left = if (basmalah || first.number != 1) 0L else first.recordingOpening?.phrases().orEmpty().filter { it.isBasmalah }.sumOf { it.endMs - it.startMs }
    return clocks.maxOf { end(it) ?: return null }.minus(start + left).takeIf { it > 0 }
}

internal class StudioWordTimingVerifier(private val resolver: StudioSourceAudioResolver) {
    private val locks = Array(32) { Mutex() }

    /** How closely the text can follow this reader over all of the ranges: by word, by verse, or not at all. */
    suspend fun externalReader(reader: ListeningReader, ranges: Map<Int, IntRange>, quran: QuranRepository): ReaderTiming? {
        if (ranges.isEmpty() || ranges.keys.any { !reader.supportsChapter(it.toString()) }) return null
        if (reader.riwayah != null && reader.riwayah != quran.riwayah) return null
        val source = resolver.source(reader.sourceId) ?: return null
        return if (reader.needsEditions) source.editions(reader).mapNotNull { variant ->
            try { externalReader(variant, ranges, quran) }
            catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        }.maxOrNull()
        else level(null, StudioReciter(reader.sourceId, reader.id, reader.name), ranges, quran)
    }

    suspend fun verify(native: QuranChapterReciter?, edition: StudioReciter?, ranges: Map<Int, IntRange>, quran: QuranRepository): Boolean =
        level(native, edition, ranges, quran) == ReaderTiming.WORD

    suspend fun level(native: QuranChapterReciter?, edition: StudioReciter?, ranges: Map<Int, IntRange>, quran: QuranRepository): ReaderTiming? =
        check(native, edition, ranges, quran)?.timing

    /** The first of [ranges] is the project's own. A second one is the basmalah it may borrow. */
    suspend fun check(native: QuranChapterReciter?, edition: StudioReciter?, ranges: Map<Int, IntRange>, quran: QuranRepository): StudioCheck? {
        if ((native == null) == (edition == null) || ranges.isEmpty()) return null
        if (edition == null && chapterRiwayah(native?.riwayah) != quran.riwayah) return null
        val publisher = edition?.sourceId ?: "quran.com"
        val id = edition?.editionId ?: native!!.id.toString()
        val reciter = edition ?: StudioReciter("quran.com", id, native!!.name)
        var level = ReaderTiming.WORD
        var length: Long? = 0L
        var recited = false
        for ((chapter, range) in ranges) {
            // A basmalah said in the recording itself is not borrowed as well.
            val borrowed = chapter != ranges.keys.first()
            fun count(audio: StudioSourceAudio, clocks: List<ListeningVerseTiming>) {
                if (borrowed && recited) return
                val own = if (borrowed) clocks.singleOrNull()?.let(::verseLength)
                    else recitedLength(clocks, (audio as? StudioSourceAudio.VerseFiles)?.files?.size, basmalah = ranges.size > 1 || quran.riwayah != Riwayah.HAFS || !quran.riwayah.basmalahApart(chapter))
                length = own?.let { length?.plus(it) }
                recited = clocks.firstOrNull()?.recordingOpening?.hasBasmalah == true
            }
            if (range.isEmpty() || range.first < 1 || range.last > QuranStructure.ayahCount(chapter, quran.riwayah)) return null
            val key = "$publisher\n$id\n$chapter:${range.first}-${range.last}"
            val found = locks[key.hashCode() and (locks.size - 1)].withLock {
                quran.ensureChapter(chapter)
                val verses = quran.verses(chapter).filter { it.number in range }
                if (verses.map { it.number } != range.toList()) return@withLock null
                // New selections always consult the latest publisher snapshot, including the
                // last verified response offline. A page saved by a project is not a catalog.
                suspend fun clocks(words: Boolean): Pair<StudioSourceAudio, List<ListeningVerseTiming>>? {
                    val resolved = try {
                        resolver.resolve(reciter, chapter, range, if (words) verses.associate { it.number to it.publisherTokens().size } else null, quran.riwayah)
                    } catch (cancel: CancellationException) { throw cancel } catch (_: IOException) { return null }
                    return resolved to when (resolved) {
                        is StudioSourceAudio.VerseFiles -> resolved.timings
                        is StudioSourceAudio.ChapterFile -> resolved.timings
                    }
                }
                if (level == ReaderTiming.WORD) clocks(words = true)?.let { (audio, clocks) ->
                    val needsBasmalah = chapter !in setOf(1, 9) && range.first == 1 && ranges[1] == 1..1
                    if (withContext(Dispatchers.Default) { completeVerseClocks(verses, clocks) } && (!needsBasmalah || clocks.first().let { timing ->
                        val word = timing.words.first().startMs
                        timing.recordingOpening.basmalahReplacement(word) != null || timing.recordingOpening.isUnidentified(word) &&
                            resolver.pageStore.leads.isSilent(audio.firstOrigin(), word)
                    })) { count(audio, clocks); return@withLock ReaderTiming.WORD }
                }
                val (audio, clocks) = clocks(words = false) ?: return@withLock null
                // A file for each verse carries its own bounds; a whole chapter needs them from its publisher.
                ReaderTiming.AYAH.takeIf { audio is StudioSourceAudio.VerseFiles && audio.files.size == range.count() ||
                    clocks.map { it.number } == range.toList() && clocks.all { it.endMs != null } }?.also { count(audio, clocks) }
            } ?: return null
            level = minOf(level, found)
        }
        return StudioCheck(level, length)
    }
}

internal fun sourceRecordHasWordClocks(record: JSONObject, chapter: Int, ayah: Int, count: Int): Boolean {
    val declared = record.optJSONArray("wordTimedAyahs")
    if (declared != null) return (0 until declared.length()).any { declared.optInt(it) == ayah }
    val reference = "$chapter:$ayah"
    if (record.optString("verse_key") == reference && record.has("segments")) {
        val segments = record.optJSONArray("segments") ?: return false
        val positions = (0 until segments.length()).mapNotNull { index ->
            val row = segments.optJSONArray(index) ?: return@mapNotNull null
            val word = row.optInt(0, -1)
            if (row.length() != 4 || row.optInt(1, -1) != word + 1) return@mapNotNull null
            QuranWordAudioTiming(word + 1, row.optLong(2, -1), row.optLong(3, -1))
        }
        return positions.size == segments.length() && completeWordClocks(count, positions)
    }
    val rows = record.optJSONArray("timestamps") ?: return false
    val matching = (0 until rows.length()).mapNotNull(rows::optJSONObject).firstOrNull { it.optString("verse_key") == reference }
    val segments = matching?.optJSONArray("segments") ?: return false
    val clocks = (0 until segments.length()).mapNotNull { index ->
        val row = segments.optJSONArray(index)?.takeIf { it.length() == 3 } ?: return@mapNotNull null
        QuranWordAudioTiming(row.optInt(0, -1), row.optLong(1, -1), row.optLong(2, -1))
    }
    return completeWordClocks(count, clocks)
}
