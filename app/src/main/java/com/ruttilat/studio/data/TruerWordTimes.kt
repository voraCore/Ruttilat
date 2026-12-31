package com.ruttilat.studio.data

import com.ruttilat.studio.ui.listening.ListeningVerseTiming
import com.ruttilat.studio.ui.listening.quaVerifiedWords
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Quran.com says when the words of a whole surah are heard, but leaves out the silence before each verse. With some reciters every word is then written up to
 * two seconds before it is heard. The same recordings are timed better in two other places. Which of them is the better one was measured against the sound
 * itself, by where the voice begins and whether the pauses fall between words.
 */
internal object TruerWordTimes {
    /** [apartMs] is how far the middle of a verse may lie from where Quran.com has it. Its own edges are less exact where the recitation is slow. */
    private class Verified(val edition: String, val apartMs: Long = 1_000)
    /** Recordings that the publisher of verified words has under a name of its own. */
    private val verified = mapOf(1 to Verified("abdulbasit_abdulsamad_mujawwad_tarteel", 2_000), 2 to Verified("abdulbasit_abdulsamad_tarteel", 1_100),
        3 to Verified("abdulrahman_al_sudais_tarteel"), 4 to Verified("abu_bakr_al_shatri_tarteel"), 10 to Verified("saud_al_shuraim_tarteel"), 161 to Verified("khalifa_al_tunaiji_tarteel"))
    /** Reciters whose surahs were joined from files of single verses. Quran.com times those files too, with their silence but without what is said again. */
    private val verseFiles = setOf(3, 4, 6, 7, 9, 12)
    private val given = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    /** The surahs that were read last. Every page of a surah asks for its times again. */
    private val lately = object : LinkedHashMap<String, String>(8, .75f, true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>) = size > 3 }

    fun exist(reader: Int) = reader in verified || reader in verseFiles
    /** Whether what this surah got is the best there is, and not what was left because the other places could not be reached. */
    fun given(reader: Int, chapter: Int) = !exist(reader) || "$reader/$chapter" in given

    /** [audio] with the times that fit its sound best. Where nothing better can be proven to belong to this very recording, it stays as it is. */
    suspend fun into(audio: JSONObject, reader: Int, chapter: Int, cache: PublicAssetCache): JSONObject {
        if (!exist(reader) || (audio.optJSONArray("timestamps")?.length() ?: 0) == 0) return audio
        var asked = true
        suspend fun look(source: suspend () -> Map<Int, List<QuranWordAudioTiming>>?): Map<Int, List<QuranWordAudioTiming>>? = try { source() }
            catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { asked = false; null }
        return withContext(Dispatchers.Default) {
            val name = "$reader/$chapter/${audio.toString().hashCode()}"
            synchronized(lately) { lately[name] }?.let { return@withContext JSONObject(it) }
            val verses = versesOf(audio) ?: return@withContext audio
            val words = verified[reader]?.let { other -> look { sameRecording(verses, cache.quaVerifiedWords(other.edition, chapter), other.apartMs) } }
                ?: if (reader in verseFiles) look { fromVerseFiles(verses, cache.verseFileWords(reader, chapter)) } else null
            if (asked) given += "$reader/$chapter"
            (if (words == null) audio else withWords(audio, words)).also { made -> if (asked) synchronized(lately) { lately[name] = made.toString() } }
        }
    }

    internal class Verse(val number: Int, val startMs: Long, val endMs: Long, val words: List<QuranWordAudioTiming> = emptyList())

    private fun versesOf(audio: JSONObject): List<Verse>? = runCatching {
        val rows = audio.getJSONArray("timestamps")
        (0 until rows.length()).map { rows.getJSONObject(it) }.map { Verse(it.getString("verse_key").substringAfter(':').toInt(), it.getLong("timestamp_from"), it.getLong("timestamp_to"), wordsOf(it)) }
            .also { all -> check(all.map(Verse::number) == (1..all.size).toList()) }
    }.getOrNull()

    /**
     * The verified words, where the verses of both lie at the same moments all through the surah. Two different recordings are never that close:
     * those that were compared lie from two seconds to minutes apart, and one recording under two names always less than [apartMs].
     */
    internal fun sameRecording(verses: List<Verse>, theirs: List<ListeningVerseTiming>, apartMs: Long): Map<Int, List<QuranWordAudioTiming>>? {
        if (theirs.size != verses.size || theirs.any { it.words.isEmpty() }) return null
        val apart = verses.zip(theirs) { verse, other -> kotlin.math.abs(verse.startMs + verse.endMs - other.startMs - other.words.last().endMs) / 2 }
        if (apart.sorted()[(verses.size * 9 / 10).coerceAtMost(verses.lastIndex)] > apartMs) return null
        return theirs.filterIndexed { index, _ -> apart[index] <= apartMs * 3 }.associate { it.number to it.words }
    }

    /** The words of each verse, moved to where the file of that verse has them. A verse that would lose a word keeps what it had. */
    internal fun fromVerseFiles(verses: List<Verse>, files: Map<Int, List<QuranWordAudioTiming>>): Map<Int, List<QuranWordAudioTiming>> = buildMap {
        for (verse in verses) {
            val file = files[verse.number].orEmpty().map { it.copy(startMs = it.startMs + verse.startMs, endMs = it.endMs + verse.startMs) }
            if (file.isEmpty() || file.last().endMs > verse.endMs + NEAR_MS) continue
            val joined = joined(verse, file)
            if (joined.distinctBy { it.wordIndex }.size >= verse.words.distinctBy { it.wordIndex }.size) put(verse.number, joined)
        }
    }

    /**
     * The order of the surah with the moments of the file. The file never says that a phrase is said again, and one of its words is then as long as all of it.
     * The surah does say so, a little too early. So both are laid beside each other, and what only the surah has gets its place back between its neighbours.
     */
    internal fun joined(verse: Verse, published: List<QuranWordAudioTiming>): List<QuranWordAudioTiming> {
        val surah = verse.words
        val count = surah.distinctBy { it.wordIndex }.size
        // The letters that open a surah are sometimes counted one by one. Where a word is missing as well, nobody can say which.
        val lettered = published.last().wordIndex > count && count > 0 && (verse.number == 1 || published.size == count)
        if (lettered && published.size != count) return surah
        val file = if (lettered) published.mapIndexed { index, word -> word.copy(wordIndex = index + 1) } else published
        if (surah.isEmpty() || surah.map { it.wordIndex } == file.map { it.wordIndex }) return file
        val pairs = beside(surah, file)
        fun late(pair: Pair<Int?, Int?>?): Long? = pair?.let { (here, there) -> if (here == null || there == null) null else file[there].startMs - surah[here].startMs }
        val result = ArrayList<QuranWordAudioTiming>()
        var at = 0
        while (at < pairs.size) {
            val known = pairs[at].second
            if (known != null) { result += file[known]; at++; continue }
            val end = (at until pairs.size).firstOrNull { pairs[it].second != null } ?: pairs.size
            val run = pairs.subList(at, end).map { surah[checkNotNull(it.first)] }
            val before = result.lastOrNull(); val after = pairs.getOrNull(end)?.second?.let(file::get)
            val follows = run.zipWithNext().all { (a, b) -> b.wordIndex == a.wordIndex + 1 } && run.first().wordIndex <= (before?.wordIndex ?: 0) + 1 && (after == null || after.wordIndex <= run.last().wordIndex + 1)
            val shift = late(pairs.getOrNull(end)) ?: late(pairs.getOrNull(at - 1)) ?: 0L
            val until = after?.startMs ?: verse.endMs
            val from = minOf(maxOf(run.first().startMs + shift, before?.let { it.startMs + LEAST_MS } ?: verse.startMs), until - LEAST_MS * run.size)
            if (follows && from > (before?.startMs ?: (verse.startMs - 1))) {
                if (before != null) result[result.lastIndex] = before.copy(endMs = minOf(before.endMs, from))
                val starts = run.mapIndexed { index, word -> (word.startMs + shift).coerceIn(from + LEAST_MS * index, until - LEAST_MS * (run.size - index)) }
                run.mapIndexedTo(result) { index, word -> word.copy(startMs = starts[index], endMs = starts.getOrNull(index + 1) ?: (word.endMs + shift).coerceIn(starts[index] + LEAST_MS, until)) }
            }
            at = end
        }
        return result
    }

    /** Which word of the surah is which of the file, by their numbers and by how near they are. A word that only one of them has stands alone. */
    private fun beside(surah: List<QuranWordAudioTiming>, file: List<QuranWordAudioTiming>): List<Pair<Int?, Int?>> {
        val cost = Array(surah.size + 1) { LongArray(file.size + 1) { Long.MAX_VALUE } }
        val step = Array(surah.size + 1) { ByteArray(file.size + 1) }
        cost[0][0] = 0
        fun reach(here: Int, there: Int, price: Long, by: Byte) { if (price < cost[here][there]) { cost[here][there] = price; step[here][there] = by } }
        for (here in 0..surah.size) for (there in 0..file.size) {
            val price = cost[here][there]
            if (price == Long.MAX_VALUE) continue
            if (here < surah.size) reach(here + 1, there, price + ONLY_IN_SURAH, 1)
            if (there < file.size) reach(here, there + 1, price + ONLY_IN_FILE, 2)
            if (here < surah.size && there < file.size && surah[here].wordIndex == file[there].wordIndex)
                reach(here + 1, there + 1, price + kotlin.math.abs(surah[here].startMs - file[there].startMs).coerceAtMost(FARTHEST), 3)
        }
        return buildList {
            var here = surah.size; var there = file.size
            while (here > 0 || there > 0) when (step[here][there].toInt()) {
                1 -> add(--here to null)
                2 -> add(null to --there)
                else -> add(--here to --there)
            }
        }.asReversed()
    }

    private fun wordsOf(row: JSONObject): List<QuranWordAudioTiming> = row.optJSONArray("segments")?.let { all -> (0 until all.length()).mapNotNull { all.optJSONArray(it)?.takeIf { word -> word.length() == 3 } } }.orEmpty()
        .map { QuranWordAudioTiming(it.getInt(0), it.getLong(1), it.getLong(2)) }.sortedBy { it.startMs }

    /** Puts [words] into the rows of [audio]. A verse begins no later than its first word and ends where the next one begins, so nothing is cut off and nothing is shared. */
    internal fun withWords(audio: JSONObject, words: Map<Int, List<QuranWordAudioTiming>>): JSONObject {
        val result = JSONObject(audio.toString())
        val rows = result.getJSONArray("timestamps")
        var before = 0L
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            val own = words[row.getString("verse_key").substringAfter(':').toInt()].orEmpty()
            if (own.isNotEmpty() && own.all { it.startMs >= before && it.endMs > it.startMs }) {
                row.put("segments", JSONArray(own.map { JSONArray(listOf(it.wordIndex, it.startMs, it.endMs)) }))
                if (own.first().startMs < row.getLong("timestamp_from")) row.put("timestamp_from", own.first().startMs)
                if (own.last().endMs > row.getLong("timestamp_to")) row.put("timestamp_to", own.last().endMs)
            }
            val from = row.getLong("timestamp_from")
            if (index > 0) rows.getJSONObject(index - 1).let { previous -> if (previous.getLong("timestamp_to") > from) previous.put("timestamp_to", maxOf(from, lastWordEnd(previous))) }
            before = maxOf(before, lastWordEnd(row))
        }
        return result
    }
    private fun lastWordEnd(row: JSONObject): Long = wordsOf(row).maxOfOrNull { it.endMs } ?: row.getLong("timestamp_from")

    /** How far the last word of a file may reach over the end of its verse. */
    private const val NEAR_MS = 400L
    /** No word is shorter than this. */
    private const val LEAST_MS = 60L
    private const val ONLY_IN_SURAH = 900L
    private const val ONLY_IN_FILE = 4_000L
    private const val FARTHEST = 2_500L
}

/** Quran.com's words inside the file of each verse of a surah: from the first word up to, and not including, the last. */
internal suspend fun PublicAssetCache.verseFileWords(recitation: Int, chapter: Int): Map<Int, List<QuranWordAudioTiming>> {
    val url = "${QuranRepository.API_BASE}/recitations/$recitation/by_chapter/$chapter?fields=segments&per_page=300"
    return repaired(url) { address -> get(address, PublicAsset.CATALOG, 8 * 1024 * 1024, accept = "application/json") { bytes -> parseVerseFileWords(JSONObject(bytes.toString(Charsets.UTF_8)), chapter) } }
}

internal fun parseVerseFileWords(answer: JSONObject, chapter: Int): Map<Int, List<QuranWordAudioTiming>> = buildMap {
    val files = answer.getJSONArray("audio_files")
    for (index in 0 until files.length()) {
        val file = files.getJSONObject(index)
        val (surah, ayah) = file.getString("verse_key").split(':').map(String::toInt)
        check(surah == chapter)
        val rows = file.optJSONArray("segments") ?: continue
        // A row that joins several words, or gives one of them no time, says nothing of when they are heard.
        runCatching {
            (0 until rows.length()).map { rows.getJSONArray(it) }.filter { it.length() == 4 }.map { row -> (0..3).map { row.get(it).toString().toLong() } }
                .filter { (before, number, start, end) -> number == before + 1 && start >= 0 && end > start }.map { (_, number, start, end) -> QuranWordAudioTiming(number.toInt(), start, end) }
                .also { words -> check(words.zipWithNext().all { (a, b) -> b.startMs >= a.endMs && b.wordIndex > a.wordIndex }) }
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { put(ayah, it) }
    }
}
