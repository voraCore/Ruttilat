package com.ruttilat.studio.data

import android.content.Context
import com.ruttilat.studio.R
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Quran.com timing, using only downloads explicitly retained by the user or temporary working audio. */
class QuranTimingRepository(context: Context) {
    private val context = context.applicationContext
    private val directory = File(context.applicationContext.cacheDir, "quran-working-session/${UUID.randomUUID()}")
    private val api = QuranAudioRepository(context)
    private val offline = QuranOfflineStore(context.applicationContext)

    /** Release only this loader's working files after its player has switched away from them. */
    suspend fun releaseTemporaryAudio() = withContext(NonCancellable + Dispatchers.IO) { directory.deleteRecursively() }

    suspend fun load(project: StudioProject, repository: QuranRepository): TimedChapter {
        // Page preparation also consumes explicit whole recordings locally. Every caller then
        // receives the same page window, source clocks, and retained publisher quiet.
        val provider=QuranPageAudioRepository(context)
        val specs=provider.pages(project,repository)
        val prepared=mutableListOf<PreparedQuranAudioPage>()
        for(spec in specs)prepared+=provider.loadPage(project,repository,spec,AudioPageOwnership.Project)
        require(prepared.isNotEmpty())
        var cursor=0L
        val words=mutableListOf<TimedWord>()
        val pages=mutableListOf<SourceAudioPage>()
        for(page in prepared) {
            val timing=page.timing
            words+=timing.words.map { it.copy(startMs=it.startMs+cursor,endMs=it.endMs+cursor) }
            pages+=timing.sourcePages.single().copy(startMs = cursor)
            cursor+=timing.durationMs
        }
        return TimedChapter(words,pages.first().uri,0,cursor,
            source=if(prepared.any { it.timing.source=="quran-mixed-api" })"quran-mixed-api" else "quran-api",
            sourcePages=pages,manifestKey=pages.first().key,
            usesQuaTiming=prepared.any { it.timing.usesQuaTiming })
    }

    companion object {
        /** Invoke after preview/export has released every player/Transformer input. */
        suspend fun clearTemporaryAudio(context: Context) = withContext(Dispatchers.IO) {
            File(context.applicationContext.cacheDir, "quran-working-session").deleteRecursively()
            // Remove data left by pre-online-only versions of the application.
            File(context.applicationContext.filesDir, "quran-timings-v1").deleteRecursively()
            File(context.applicationContext.filesDir, "quran-audio-catalog-v1").deleteRecursively()
        }
    }
}

/** Pure parser also exercised by unit tests using captured official response shapes. */
internal fun parseTimedChapter(
    project: StudioProject,
    selectedVerses: List<Verse>,
    audio: JSONObject,
    textResponse: JSONObject,
    audioUri: String,
    recordingDurationMs: Long? = null,
): TimedChapter {
    require(selectedVerses.isNotEmpty() && selectedVerses.all { it.surahId == project.surahId })
    require(recordingDurationMs == null || recordingDurationMs > 0)
    val timestamps = audio.optJSONArray("timestamps")
        ?: throw ToldIOException(say(R.string.no_verse_timing_at_quran_com))
    val timingEntries = (0 until timestamps.length()).map { timestamps.getJSONObject(it) }
    val timingByKey = timingEntries.associateBy { it.getString("verse_key") }
    checkTold(timingByKey.size == timingEntries.size) { say(R.string.source_incomplete) }
    val verses = textResponse.getJSONArray("verses")
    val textEntries = (0 until verses.length()).map { verses.getJSONObject(it) }
    val remoteByNumber = textEntries.associateBy { it.getInt("verse_number") }
    checkTold(remoteByNumber.size == textEntries.size) { say(R.string.source_incomplete) }
    var usedAyahTiming = false
    fun officialAyah(verse: Verse): List<TimedWord> {
        val key = "${verse.surahId}:${verse.number}"
        val source = timingByKey[key] ?: throw ToldIOException(say(R.string.verse_has_no_timing_from_reciter, key))
        val start = physicalPublishedAyahStart(source.get("timestamp_from"), verse.number)
        val end = source.requiredSourceTime("timestamp_to")
        checkTold(end > start && (recordingDurationMs == null || end <= recordingDurationMs)) {
            say(R.string.timing_verse_not_valid_at_source, key)
        }
        usedAyahTiming = true
        val words = verse.publisherTokens()
        return words.mapIndexed { index, text -> TimedWord(verse.surahId, verse.number, index + 1, text,
            start, end, index == words.lastIndex) }
    }
    val byAyah = selectedVerses.map { verse ->
        val key = "${verse.surahId}:${verse.number}"
        try {
            val remoteWords = remoteByNumber[verse.number]?.getJSONArray("words")
                ?: throw ToldIOException(say(R.string.source_incomplete))
            val spoken = (0 until remoteWords.length()).map { remoteWords.getJSONObject(it) }
                .filter { it.optString("char_type_name") == "word" }.sortedBy { it.getInt("position") }
            val localWords = verse.publisherTokens()
            check(spoken.size == localWords.size && spoken.map { it.getInt("position") } == (1..localWords.size).toList() && spoken.map {
                normalizeQuranWord(it.optString("text_uthmani", it.optString("text")))
            } == localWords.map(::normalizeQuranWord))
            val segments = timingByKey[key]?.getJSONArray("segments") ?: throw ToldIOException(say(R.string.word_timing_not_available))
            // Some official responses contain incomplete index artifacts in addition to valid triplets.
            val occurrences = (0 until segments.length()).map { segments.getJSONArray(it) }
                .filter { it.length() !in 1..2 }.onEach { check(it.length() == 3) }
            check(occurrences.map { it.getInt(0) }.toSet() == (1..localWords.size).toSet())
            // Keep every real repeated phrase, using canonical text for its source position.
            occurrences.map { triplet ->
                val position = triplet.getInt(0)
                val start = sourceTime(triplet.get(1)); val end = sourceTime(triplet.get(2))
                // Reject typographical word-clock outliers inside this ayah's existing
                // fallback boundary. A valid published whole-ayah clock may still work.
                check(end > start && (recordingDurationMs == null || end <= recordingDurationMs))
                TimedWord(verse.surahId, verse.number, position, localWords[position - 1], start, end,
                    isVerseEnd = position == localWords.size)
            }.distinctBy { Triple(it.wordIndex, it.startMs, it.endMs) }
                .sortedWith(compareBy<TimedWord> { it.startMs }.thenBy { it.endMs })
                .also { words -> check(independentWordClocks(localWords, words.map { QuranWordAudioTiming(it.wordIndex, it.startMs, it.endMs) })) }
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) {
            // No proportional/interpolated word clocks: display this whole ayah on its published interval.
            officialAyah(verse)
        }
    }.toMutableList()
    // A few source word records run backwards across an ayah boundary. Preserve the official
    // ayah clocks on both sides instead of rewriting those erroneous word clocks.
    for (index in 1 until byAyah.size) {
        if (byAyah[index].first().startMs < byAyah[index - 1].last().startMs) {
            byAyah[index - 1] = officialAyah(selectedVerses[index - 1])
            byAyah[index] = officialAyah(selectedVerses[index])
        }
    }
    val sourceWords = byAyah.flatten()
    checkTold(sourceWords.zipWithNext().all { (a, b) -> b.startMs >= a.startMs }) {
        say(R.string.surah_timing_incomplete)
    }
    val offset = sourceWords.first().startMs
    return TimedChapter(sourceWords.map { it.copy(startMs = it.startMs - offset, endMs = it.endMs - offset) },
        audioUri, offset, sourceWords.maxOf { it.endMs } - offset,
        source = if (usedAyahTiming) "quran-mixed-api" else "quran-api")
}

private fun JSONObject.requiredSourceTime(key: String): Long = sourceTime(get(key))

/** A published first-ayah preroll may precede the recording's first physical sample by
 * one codec frame. Intersect that interval with sample zero; never shift later clocks. */
internal fun physicalPublishedAyahStart(value: Any, ayah: Int): Long {
    val start = publishedInteger(value) ?: tell(say(R.string.surah_timing_incomplete))
    checkTold(start in 0..86_400_000L || (ayah == 1 && start in -250L..-1L)) { say(R.string.surah_timing_incomplete) }
    return start.coerceAtLeast(0)
}

private fun sourceTime(value: Any): Long {
    val number = publishedInteger(value) ?: tell(say(R.string.surah_timing_incomplete))
    return number.also { check(it in 0..86_400_000L) }
}

/** A whole number as publishers write it: Quran.com sends some recordings' clocks as 2350 and others' as "2350". */
internal fun publishedInteger(value: Any?): Long? = when (value) {
    is Number -> value.toLong().takeIf { value.toDouble().isFinite() && value.toDouble() == it.toDouble() }
    is String -> value.trim().toLongOrNull()
    else -> null
}
