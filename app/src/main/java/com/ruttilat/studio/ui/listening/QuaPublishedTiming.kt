package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAsset
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.QuranWordAudioTiming
import com.ruttilat.studio.data.RecitationOpening
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.studio.matches
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

// Snapshot the publisher's release tag so an index update cannot switch archives mid-request.
internal suspend fun PublicAssetCache.quaRelease(): String {
    fun named(name: String) = name.also { require(it.matches(Regex("[A-Za-z0-9_.-]{1,80}")) && ".." !in it) }
    // The release page answers everyone. The API counts requests by address, and one address can serve a whole mobile network.
    val tag = rememberJson("$QuaReleases/latest", refreshable = true, validate = { named(it.getString("tag")) }) {
        val page = try {
            readListeningResponse("$QuaReleases/latest", requestMethod = "HEAD") { it.url.toString().substringBefore('?') }.takeIf { "/releases/tag/" in it }?.substringAfterLast('/')
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: IOException) { null }
        JSONObject().put("tag", named(page ?: JSONObject(listeningResponse("https://api.github.com/repos/QUD-Technologies/quranic-universal-audio/releases/latest", 1024 * 1024)).getString("tag_name")))
    }.getString("tag")
    return "$QuaReleases/download/$tag"
}
private const val QuaReleases = "https://github.com/QUD-Technologies/quranic-universal-audio/releases"
private const val QuaArchiveLimit = 4 * 1024 * 1024
private const val QuaEntryLimit = 2 * 1024 * 1024
private val quaSlug = Regex("[a-z0-9][a-z0-9_-]{0,127}")

internal fun quaRiwayah(name: String?): Riwayah? = when (name) { "hafs_an_asim" -> Riwayah.HAFS; "warsh_an_nafi" -> Riwayah.WARSH; else -> null }

/** The folders whose recordings have verified word clocks, each with its narration. Other catalogues of the same files are marked from it. */
internal suspend fun PublicAssetCache.quaFolders(): Map<String, Riwayah> = try {
    catalog("${quaRelease()}/catalog.json", QuaArchiveLimit) { raw ->
        JSONObject(raw).getJSONArray("recitations").objects().mapNotNull { entry ->
            val riwayah = quaRiwayah(entry.text("riwayah"))?.takeIf { entry.text("quality") == "verified" } ?: return@mapNotNull null
            val urls = entry.optJSONObject("audio")?.optJSONObject("chapter_urls") ?: return@mapNotNull null
            urls.keys().asSequence().mapNotNull { urls.text(it) }.map { it.substringBeforeLast('/') + "/" }.toSet().singleOrNull()?.let { it to riwayah }
        }.toMap()
    }
} catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { emptyMap() }

internal suspend fun PublicAssetCache.quaPublishedTiming(
    track: ListeningTrackId,
    recordingUrl: String,
): List<ListeningVerseTiming> {
    if (track.ayahs != null) return emptyList()
    val chapter = track.chapterId.chapterOrdinal() ?: return emptyList()
    val recording = httpsListeningUrl(recordingUrl) ?: return emptyList()
    if (!URI(recording).path.orEmpty().endsWith(".mp3", ignoreCase = true)) return emptyList()
    return try {
        val release = quaRelease()
        val (edition, offset, riwayah) = catalog("$release/catalog.json", QuaArchiveLimit) { raw ->
            val catalog = JSONObject(raw)
            check(catalog.optInt("schema_version") == 3)
            catalog.getJSONArray("recitations").objects().mapNotNull { entry ->
                if (!entry.matchesQuaRecording(chapter, recording)) return@mapNotNull null
                val slug = entry.text("slug")?.takeIf(quaSlug::matches) ?: return@mapNotNull null
                Triple(slug, entry.quaChapterOffset(chapter), checkNotNull(quaRiwayah(entry.text("riwayah"))))
            }
        }.singleOrNull() ?: return emptyList()
        quaArchive(release, edition) { (metadata, verses, words, openings) ->
            check(metadata.text("slug") == edition && quaRiwayah(metadata.text("riwayah")) == riwayah && metadata.matchesQuaRecording(chapter, recording) &&
                metadata.quaChapterOffset(chapter) == offset)
            val verseTiming = parseQuaVerseTimings(verses, edition, chapter, offsetMs = offset, riwayah = riwayah)
            if (verseTiming.isEmpty() || words == null) return@quaArchive verseTiming
            val wordTiming = runCatching {
                parseQuaVerseTimings(readQuaJson(words, QuaArchiveLimit), edition, chapter, offset, includeWords = true, riwayah = riwayah)
            }.getOrDefault(emptyList())
            val rows = wordTiming.takeIf { rows -> rows.map { it.copy(words = emptyList()) } == verseTiming } ?: verseTiming
            val first = rows.first().words.firstOrNull()?.startMs
            val opening = if (first == null || openings == null) null else quaOpening(openings, chapter, first, offset)
            if (opening == null) rows else listOf(rows.first().copy(recordingOpening = opening)) + rows.drop(1)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
}

private suspend fun <T : Any> PublicAssetCache.quaArchive(release: String, edition: String, read: (QuaArchive) -> T): T =
    get("$release/$edition.zip", PublicAsset.CATALOG, QuaArchiveLimit, refreshable = false) { read(readQuaArchive(it)) }

/** The verified words of the recording that this publisher calls [edition], for one surah of Hafs. Empty where they are not complete. */
internal suspend fun PublicAssetCache.quaVerifiedWords(edition: String, chapter: Int): List<ListeningVerseTiming> = quaArchive(quaRelease(), edition) { (metadata, _, words, _) ->
    check(metadata.text("slug") == edition && metadata.text("quality") == "verified" && quaRiwayah(metadata.text("riwayah")) == Riwayah.HAFS && words != null)
    parseQuaVerseTimings(readQuaJson(checkNotNull(words), QuaArchiveLimit), edition, chapter, metadata.quaChapterOffset(chapter), includeWords = true)
}

private fun JSONObject.matchesQuaRecording(chapter: Int, recording: String): Boolean =
    optInt("schema_version") == 3 && text("audio_category") == "by_surah" &&
        text("quality") == "verified" && quaRiwayah(text("riwayah")) != null &&
        optJSONObject("audio")?.optJSONObject("chapter_urls")?.text(chapter.toString()) == recording

private fun JSONObject.quaChapterOffset(chapter: Int): Long {
    val offset = getJSONObject("audio").optJSONObject("chapter_offsets_ms")?.opt(chapter.toString()) ?: return 0L
    return checkNotNull(quaTime(offset)).also { check(it in 0 until QuranStructure.MAX_TIMELINE_MS) }
}

private data class QuaArchive(val catalog: JSONObject, val verses: JSONObject, val words: ByteArray?, val openings: JSONObject?)

private fun readQuaArchive(archive: ByteArray): QuaArchive {
    var catalog: ByteArray? = null
    var compressedVerses: ByteArray? = null
    var compressedWords: ByteArray? = null
    var specials: ByteArray? = null
    try {
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            repeat(12) {
                val entry = zip.nextEntry ?: return@use
                when (entry.name) {
                    "catalog.json" -> catalog = zip.readQuaEntry(64 * 1024)
                    "verse_timestamps.json.gz" -> compressedVerses = zip.readQuaEntry(QuaEntryLimit)
                    "word_timestamps.json.gz" -> compressedWords = zip.readQuaEntry(QuaEntryLimit)
                    "specials.json" -> specials = zip.readQuaEntry(QuaEntryLimit)
                    else -> zip.readQuaEntry(QuaEntryLimit, keep = false)
                }
                if (catalog != null && compressedVerses != null && compressedWords != null && specials != null) return@use
            }
        }
    } catch (error: IOException) {
        if (catalog == null || compressedVerses == null) throw error
    }
    val metadata = JSONObject(checkNotNull(catalog).toString(Charsets.UTF_8))
    return QuaArchive(metadata, readQuaJson(checkNotNull(compressedVerses), QuaEntryLimit), compressedWords,
        specials?.let { raw -> runCatching { JSONObject(raw.toString(Charsets.UTF_8)).optJSONObject("chapters") }.getOrNull() })
}

/** The refuge and the basmalah as the publisher marked them before the first word of a chapter. What is not marked stays unnamed. */
internal fun quaOpening(chapters: JSONObject, chapter: Int, firstWordMs: Long, offsetMs: Long = 0): RecitationOpening? {
    val marked = chapters.optJSONObject(chapter.toString()) ?: return null
    fun span(name: String): Pair<Long, Long>? = marked.optJSONObject(name)?.let { row ->
        val start = quaTime(row.opt("start_ms")) ?: return@let null
        val end = quaTime(row.opt("end_ms"))?.takeIf { it > start } ?: return@let null
        start + offsetMs to minOf(end + offsetMs, firstWordMs)
    }
    val refuge = span("istiadha")
    val basmalah = span("basmala")
    val words = if (basmalah == null) emptyList() else readQuaWords(marked.getJSONObject("basmala").optJSONArray("words"), basmalah.first - offsetMs, basmalah.second - offsetMs)
        .map { it.copy(startMs = it.startMs + offsetMs, endMs = it.endMs + offsetMs) }
    return runCatching {
        RecitationOpening(firstWordMs, hasBasmalah = true.takeIf { basmalah != null }, istiadhaStartMs = refuge?.first ?: 0, istiadhaEndMs = refuge?.second,
            basmalahWords = words.takeIf { it.size == 4 }.orEmpty(), basmalahStartMs = basmalah?.first, hasIstiadha = true.takeIf { refuge != null })
    }.getOrNull()
}

private fun readQuaJson(compressed: ByteArray, limit: Int): JSONObject =
    GZIPInputStream(ByteArrayInputStream(compressed)).use { gzip ->
        JSONObject(gzip.readQuaEntry(limit).toString(Charsets.UTF_8))
    }

private fun InputStream.readQuaEntry(limit: Int, keep: Boolean = true): ByteArray {
    val output = if (keep) ByteArrayOutputStream() else null
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val count = read(buffer)
        if (count < 0) return output?.toByteArray() ?: ByteArray(0)
        total += count
        if (total > limit) throw ToldIOException(say(R.string.file_larger_than_app_can_take))
        output?.write(buffer, 0, count)
    }
}

internal fun parseQuaVerseTimings(
    data: JSONObject,
    edition: String,
    chapter: Int,
    offsetMs: Long = 0,
    includeWords: Boolean = false,
    riwayah: Riwayah = Riwayah.HAFS,
): List<ListeningVerseTiming> {
    val metadata = data.getJSONObject("_meta")
    check(metadata.optInt("schema_version") == 3 && metadata.text("slug") == edition)
    check(metadata.text("audio_category") == "by_surah" && metadata.text("riwayah") == riwayah.storageValue)
    check(metadata.text("tier") == if (includeWords) "word" else "verse")
    check(metadata.text("units") == "ms")
    val sourceRows = data.getJSONArray("rows")
    val chapterPrefix = "$chapter:"
    val verseCount = QuranStructure.ayahCount(chapter, riwayah)
    val result = ArrayList<ListeningVerseTiming>(verseCount)
    val maximumRelativeTime = QuranStructure.MAX_TIMELINE_MS - offsetMs
    val rows = (0 until sourceRows.length()).map { sourceRows.optJSONArray(it) ?: return emptyList() }.filter { it.optString(0).startsWith(chapterPrefix) }
    for ((index, row) in rows.withIndex()) {
        val reference = row.optString(0)
        if (row.opt(3) == false) continue
        val number = result.size + 1
        if (reference != "$chapterPrefix$number" || number > verseCount || row.opt(3) != true) return emptyList()
        // A part of a verse that is said again right before or after the whole of it stands in a row of its own, and belongs to the same verse.
        fun again(other: JSONArray) = other.opt(3) == false && other.optString(0) == reference
        val said = rows.subList(0, index).takeLastWhile(::again) + listOf(row) + rows.drop(index + 1).takeWhile(::again)
        val start = said.first().quaTime(1)?.takeIf { it in 0 until maximumRelativeTime } ?: return emptyList()
        val end = said.last().quaTime(2)?.takeIf { it in start + 1..maximumRelativeTime } ?: return emptyList()
        if (start + offsetMs < (result.lastOrNull()?.endMs ?: 0)) return emptyList()
        val words = if (includeWords) readQuaWords(said, start, end).ifEmpty { readQuaWords(listOf(row), start, end) }.let { mushafWords(chapter, number, it, riwayah) } else emptyList()
        result += ListeningVerseTiming(number, start + offsetMs, end + offsetMs, words = words.map {
            it.copy(startMs = it.startMs + offsetMs, endMs = it.endMs + offsetMs)
        }, riwayah = riwayah)
    }
    return result.takeIf { it.size == verseCount }.orEmpty()
}

/**
 * The places where this publisher divides the words differently from the text of the app: 15:7 opens with one word in the Mushaf of Warsh and two in the clocks,
 * and in three verses of Hafs what is written there as two words is one. The two clocks become one, and every word after it keeps its own time.
 */
internal fun mushafWords(chapter: Int, ayah: Int, clocks: List<QuranWordAudioTiming>, riwayah: Riwayah = Riwayah.WARSH): List<QuranWordAudioTiming> {
    val (one, count) = (if (riwayah == Riwayah.WARSH) mapOf((15 to 7) to (1 to 8)) else mapOf((2 to 181) to (3 to 14), (8 to 6) to (4 to 12), (13 to 37) to (8 to 20)))[chapter to ayah] ?: return clocks
    if (clocks.maxOfOrNull { it.wordIndex } != count) return clocks
    val joined = ArrayList<QuranWordAudioTiming>(clocks.size)
    clocks.forEachIndexed { index, clock ->
        if (clock.wordIndex == one + 1 && clocks.getOrNull(index - 1)?.wordIndex == one) joined[joined.lastIndex] = joined.last().copy(endMs = clock.endMs)
        else joined += clock.copy(wordIndex = if (clock.wordIndex <= one) clock.wordIndex else clock.wordIndex - 1)
    }
    return joined
}

private fun readQuaWords(said: List<JSONArray>, verseStart: Long, verseEnd: Long): List<QuranWordAudioTiming> =
    readQuaWords(JSONArray(said.flatMap { row -> row.optJSONArray(5)?.let { words -> (0 until words.length()).map(words::get) }.orEmpty() }), verseStart, verseEnd)

private fun readQuaWords(rows: JSONArray?, verseStart: Long, verseEnd: Long): List<QuranWordAudioTiming> {
    if (rows == null || rows.length() !in 1..1000) return emptyList()
    val words = ArrayList<QuranWordAudioTiming>(rows.length())
    var lastEnd = verseStart
    var highestWord = 0
    for (index in 0 until rows.length()) {
        val row = rows.optJSONArray(index)?.takeIf { it.length() == 3 } ?: return emptyList()
        val number = row.quaTime(0)?.takeIf { it in 1L..(highestWord + 1).toLong() }?.toInt() ?: return emptyList()
        val start = row.quaTime(1)?.takeIf { it in lastEnd until verseEnd } ?: return emptyList()
        val end = row.quaTime(2)?.takeIf { it in start + 1..verseEnd } ?: return emptyList()
        words += QuranWordAudioTiming(number, start, end)
        highestWord = maxOf(highestWord, number)
        lastEnd = end
    }
    return words
}

private fun JSONArray.quaTime(index: Int): Long? = quaTime(opt(index))

private fun quaTime(value: Any?): Long? = when (value) {
    is Int -> value.toLong()
    is Long -> value
    else -> null
}
