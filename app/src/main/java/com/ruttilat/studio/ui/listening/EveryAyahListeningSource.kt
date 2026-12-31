package com.ruttilat.studio.ui.listening

import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.eachIn
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.repaired
import com.ruttilat.studio.data.say
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Preserve each actual ayah file and its position. A chapter is eligible only if all ayahs exist. */
internal class EveryAyahListeningSource(private val cache: PublicAssetCache) : ListeningSource {
    override val id = "everyayah.com"
    override val name = "EveryAyah.com"
    private val root = "https://everyayah.com/data"
    override fun forget(readerId: String) { ayahsByReader.remove(readerId) }
    private val ayahsByReader = ConcurrentHashMap<String, Map<String, Set<Int>>>()

    override suspend fun catalog(): ListeningCatalog = withContext(Dispatchers.IO) {
        val timed = try { cache.everyAyahTimings().second.keys }
        catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { emptySet() }
        val response = cache.catalog("$root/recitations.js", list = true) { JSONObject(it).apply { check(length() > 0) } }
        val entries = response.keys().asSequence().mapNotNull { key ->
            val reciter = response.optJSONObject(key) ?: return@mapNotNull null
            val folder = reciter.text("subfolder")?.takeIf(::validFolder) ?: return@mapNotNull null
            val raw = reciter.text("name") ?: return@mapNotNull null
            // These entries include spoken translation, partial snippets or separate word files.
            meaning(folder, raw)?.let { return@mapNotNull it to 0 }
            if (excludedVariant.containsMatchIn(raw) || excludedVariant.containsMatchIn(folder)) return@mapNotNull null
            val styleMatch = variants.find(raw)
            val name = variants.replace(raw, "").trim()
            val detail = listOfNotNull(listeningStyle(styleMatch?.value), reciter.text("bitrate")).joinToString(" · ")
            val reader = ListeningReader(id, this@EveryAyahListeningSource.name, folder, name, detail, "$raw $name $detail",
                timing = if (folder in timed) ReaderTiming.WORD else ReaderTiming.AYAH, riwayah = Riwayah.HAFS)
            reader to reciter.text("bitrate")?.filter(Char::isDigit)?.toIntOrNull().orZero()
        }.toList()
        val selected = entries.sortedByDescending { it.second }
            .distinctBy { (reader, _) -> reader.id }
            .map { it.first }
        ListeningCatalog(emptyList(), selected)
    }

    override suspend fun availableChapterIds(readerId: String): Set<String> =
        availableAyahs(readerId).filter { (id, ayahs) ->
            ayahs.size == QuranStructure.ayahCount(id.toInt())
        }.keys

    override suspend fun timedChapterIds(reader: ListeningReader): Set<String> = availableChapterIds(reader.id)

    override suspend fun randomExcerpt(readerId: String, chapterIds: Set<String>, random: Random): ListeningTrackId? {
        val availability = availableAyahs(readerId)
        val chapter = availability.keys.filter(chapterIds::contains).randomOrNull(random) ?: return null
        val ayahs = availability.getValue(chapter)
        val range = randomListeningAyahs(ayahs, QuranStructure.ayahCount(chapter.toInt()), random) ?: return null
        return ListeningTrackId(id, readerId, chapter, range)
    }

    private suspend fun availableAyahs(readerId: String): Map<String, Set<Int>> {
        require(validFolder(readerId))
        ayahsByReader[readerId]?.let { return it }
        // The folder lists over six thousand files. Only what it says is kept, and published folders rarely change.
        val listed = cache.rememberJson("$root/$readerId/#ayahs", keepMs = 14 * 24 * 60 * 60_000L, validate = { require(it.length() > 0) }) {
            val chapters = withContext(Dispatchers.Default) { parseEveryAyahAvailability(cache.repaired("$root/$readerId/") { listeningResponse(it, 6 * 1024 * 1024) }) }
            if (chapters.isEmpty()) throw ToldIOException(say(R.string.everyayah_has_no_files_reciter_now))
            JSONObject().apply { chapters.forEach { (chapter, ayahs) -> put(chapter, JSONArray(ayahs.sorted())) } }
        }
        return listed.keys().asSequence().associateWith { chapter -> listed.getJSONArray(chapter).let { ayahs -> (0 until ayahs.length()).map(ayahs::getInt).toSet() } }
            .also { ayahsByReader[readerId] = it }
    }

    override suspend fun recording(track: ListeningTrackId): Uri =
        throw ToldIOException(say(R.string.source_gives_one_file_each_verse))

    // The top-level recitation folders use Kufan ayah numbering, separate from /warsh/.
    override suspend fun riwayah(track: ListeningTrackId): Riwayah? =
        Riwayah.HAFS.takeIf { track.sourceId == id && validFolder(track.readerId) && !spokenFolder.matches(track.readerId) && !excludedVariant.containsMatchIn(track.readerId) }

    override suspend fun studioVerseFiles(track: ListeningTrackId): List<Uri> = recordingParts(track)

    override suspend fun recordingParts(track: ListeningTrackId): List<Uri> {
        require(track.sourceId == id && validFolder(track.readerId))
        val chapter = track.chapterId.chapterOrdinal() ?: throw ToldIOException(say(R.string.source_incomplete))
        val count = QuranStructure.ayahCount(chapter)
        val range = track.ayahs?.let { it.first..it.last } ?: (1..count)
        val available = availableAyahs(track.readerId)[track.chapterId].orEmpty()
        if (range.last > count || !available.containsAll(range.toList())) {
            throw ToldIOException(say(R.string.some_verse_files_not_available_from))
        }
        val prefix = track.chapterId.padStart(3, '0')
        return range.map { ayah ->
            Uri.parse("$root/${track.readerId}/$prefix${ayah.toString().padStart(3, '0')}.mp3")
        }
    }

    /** A translation read aloud: «(Persian) Translated by Makarem Recited by Kabiri». Some of them lie in folders of their own inside the publisher's. */
    private fun meaning(folder: String, published: String): ListeningReader? {
        if (!spokenFolder.matches(folder)) return null
        val mixed = folder.startsWith("MultiLanguage/")
        val language = languages.entries.firstOrNull { it.key in "$published $folder".lowercase() }?.value
        val name = published.substringAfter("Recited by ").substringAfter('/').replace(bracketed, " ").trim().ifEmpty { return null }
        return ListeningReader(id, this.name, folder, name, if (mixed) say(R.string.recitation_with_spoken_translation) else spokenIn(language), "$published $name", translation = true)
    }

    private fun validFolder(value: String): Boolean = spokenFolder.matches(value) || value.length in 1..180 && value.all {
        it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "-_."
    } && !value.contains("..")

    private fun Int?.orZero() = this ?: 0

    private companion object {
        val variants = Regex("""(?:Murattal|Mujawwad|Muallim)""", RegexOption.IGNORE_CASE)
        val spokenFolder = Regex("""(?:translations|English|MultiLanguage)(?:/[A-Za-z0-9_-]{1,80}){1,2}""")
        val bracketed = Regex("""\([^)]*\)|_""")
        val languages = mapOf("english" to "en", "persian" to "fa", "azerbaijani" to "az", "urdu" to "ur", "bosnian" to "bs")
        val excludedVariant = Regex("""translation|translat|partial|word.?by.?word|quranexplorer|ketaballah""", RegexOption.IGNORE_CASE)
    }
}

private val verseFilename = Regex("""href="(?:[^"]*/)?(\d{3})(\d{3})\.mp3"""")

internal fun parseEveryAyahAvailability(page: String): Map<String, Set<Int>> {
    val result = mutableMapOf<String, MutableSet<Int>>()
    for (match in verseFilename.eachIn(page)) {
        val chapter = match.groupValues[1].toInt()
        val ayah = match.groupValues[2].toInt()
        if (ayah in 1..QuranStructure.ayahCount(chapter)) {
            result.getOrPut(chapter.toString()) { mutableSetOf() }.add(ayah)
        }
    }
    return result
}
