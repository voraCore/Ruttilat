package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.spokenKind
import com.ruttilat.studio.data.spokenName
import androidx.annotation.StringRes
import android.content.Context
import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.QuranAudioRepository
import com.ruttilat.studio.data.QuranDataset
import com.ruttilat.studio.data.QuranOfflineStore
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.chapterReciterPresentations
import com.ruttilat.studio.data.chapterRiwayah
import com.ruttilat.studio.data.completeVerseClocks
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.namedByPosition
import com.ruttilat.studio.data.offlineQuranRecordingOriginPath
import com.ruttilat.studio.data.publisherTokens
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.resolveQuranAudioUrl
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.numeral
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A numeric chapter ID names a canonical surah. Archive recording IDs belong to the source and edition. */
internal data class ListeningTrackId(
    val sourceId: String,
    val readerId: String,
    val chapterId: String,
    val ayahs: ListeningAyahRange? = null,
)

internal data class ListeningAyahRange(val first: Int, val last: Int) {
    init { require(first > 0 && last >= first) }
}

internal data class ListeningTrack(
    val id: ListeningTrackId,
    val title: String,
    val readerName: String,
    val readerDetail: String?,
    val sourceName: String,
    val portraitUrl: String? = null,
    val personKey: String? = null,
)

/** What a recording holds, named in the language of the interface. An archive names its own recordings. */
internal val ListeningTrack.shownTitle: String get() = shownChapter(id.chapterId, title)
internal val ListeningTrack.surahTitle: String get() = if (id.chapterId.chapterOrdinal() != null) say(R.string.surah_named, shownTitle) else title
internal val ListeningTrack.voice: String get() = spokenName(readerName)
internal val ListeningTrack.shownDetail: String? get() = readerDetail?.let(::spokenKind)
internal val ListeningChapter.shownTitle: String get() = shownChapter(id, title)
private fun shownChapter(id: String, title: String) = id.chapterOrdinal()?.let(MushafStructure::surahName) ?: title
internal val ListeningTrack.ayahLabel: String? get() = id.ayahs?.let {
    if (it.first == it.last) say(R.string.verse_numbered, numeral(it.first)) else say(R.string.verses_range, numeral(it.first), numeral(it.last))
}
internal fun ListeningTrack.displayTitle(): String = listOfNotNull(surahTitle, ayahLabel).joinToString(" · ")

internal data class ListeningChapter(val id: String, val title: String, val searchName: String, val ayahCount: Int)

internal enum class ReaderTiming(@StringRes private val labelId: Int) {
    AYAH(R.string.verse_by_verse), WORD(R.string.word_by_word);

    val label: String get() = say(labelId)
}

internal data class ListeningReader(
    val sourceId: String,
    val sourceName: String,
    val id: String,
    val name: String,
    val detail: String?,
    val searchName: String,
    val portraitUrl: String? = null,
    val chapterIds: Set<String>? = null,
    val needsEditions: Boolean = false,
    val personKey: String = listeningPersonKey(name),
    val timing: ReaderTiming? = null,
    val timedChapterIds: Set<String>? = null,
    val isArchive: Boolean = false,
    val publishedNames: Set<String> = emptySet(),
    val publisherPersonId: PublishedPersonId? = null,
    /** What the publisher says this recording is recited in. Null where it does not say, or says another narration. */
    val riwayah: Riwayah? = null,
    /** For a person whose editions are not listed yet: the narrations in which one of them has published clocks. */
    val timedRiwayat: Set<Riwayah> = emptySet(),
    /** The page of this person at the publisher, which some publishers ask to be named beside their recordings. */
    val pageUrl: String? = null,
    /** From a source that lists everyone who ever recorded. Such a list follows the names of the other publishers and decides nothing about them. */
    val indexed: Boolean = false,
    /** Null where the publisher does not say, and then a list of parts is a list of recitations and the rest are Mushafs. */
    val group: EditionGroup = if (isArchive) EditionGroup.RECITATIONS else EditionGroup.MUSHAFS,
    /** The meanings read aloud in another language. It is listened to, and never stands where a recitation is chosen. */
    val translation: Boolean = false,
) {
    val key: String get() = "$sourceId:$id"
    val voice: String get() = spokenName(name)
    val nameIndex by lazy {
        com.ruttilat.studio.data.ReciterNameSearch((listOf(name, searchName, sourceName) + publishedNames).joinToString(" "))
    }

    /** The recitation is in this narration and its publisher says where each verse, or each word, begins. */
    fun follows(narration: Riwayah): Boolean = if (needsEditions) narration in timedRiwayat else riwayah == narration && timing != null

    fun supportsChapter(id: String): Boolean = !isArchive && chapterIds?.contains(id) != false
    fun ownsEditionKey(editionKey: String): Boolean = needsEditions && editionKey.startsWith("$key|")

    fun track(chapter: ListeningChapter) = ListeningTrack(ListeningTrackId(sourceId, id, chapter.id),
        chapter.title, name, detail, sourceName, portraitUrl, personKey)
}

/** What a reciter's recordings are, so that many of them can be told apart. */
internal enum class EditionGroup(@StringRes private val labelId: Int) {
    MUSHAFS(R.string.mushafs), PRAYERS(R.string.prayers_of_night), RECITATIONS(R.string.recitations_other);

    val label: String get() = say(labelId)
}

internal data class ListeningCatalog(val chapters: List<ListeningChapter>, val readers: List<ListeningReader>)

internal data class ListeningArchivePage(val tracks: List<ListeningTrack>, val nextCursor: String? = null)
internal class StaleListeningArchiveCursor : ToldIOException(say(R.string.archive_changed_at_source_load_recordings))

/** Source-specific IDs and availability stay separate from playlists and the playback queue. */
internal interface ListeningSource {
    val id: String
    val name: String
    val publishesChapterIndex: Boolean get() = false
    /** The narrations this publisher offers with clocks. A list for one of them leaves the others out. */
    val timedRiwayat: Set<Riwayah> get() = setOf(Riwayah.HAFS)
    suspend fun catalog(): ListeningCatalog
    suspend fun editions(reader: ListeningReader): List<ListeningReader> = listOf(reader)
    suspend fun archivePage(reader: ListeningReader, cursor: String?): ListeningArchivePage? = null
    suspend fun availableChapterIds(readerId: String): Set<String>
    suspend fun timedChapterIds(reader: ListeningReader): Set<String>? = reader.timedChapterIds
    suspend fun randomExcerpt(readerId: String, chapterIds: Set<String>, random: Random): ListeningTrackId? = null
    /** Drops what is remembered about a reader, so the next question goes back to the publisher. */
    fun forget(readerId: String) = Unit
    suspend fun recording(track: ListeningTrackId): Uri
    suspend fun recordingOrigin(track: ListeningTrackId, recording: Uri): String? = httpsListeningUrl(recording.toString())
    /** The narration this publisher gives the recording, so its clocks are joined to the right text and to no other. */
    suspend fun riwayah(track: ListeningTrackId): Riwayah? = null
    suspend fun synchronizedVerses(track: ListeningTrackId, recordingUrl: String): List<ListeningVerseTiming> = emptyList()
    suspend fun versePositions(track: ListeningTrackId, recordingUrl: String): List<ListeningVersePosition> =
        synchronizedVerses(track, recordingUrl).map(ListeningVerseTiming::seekPosition)
    suspend fun studioVerseFiles(track: ListeningTrackId): List<Uri>? = null
    suspend fun recordingParts(track: ListeningTrackId): List<Uri> {
        requireTold(track.ayahs == null) { say(R.string.source_no_longer_has_saved_part) }
        return listOf(recording(track))
    }
}

internal class QuranComListeningSource(context: Context) : ListeningSource {
    override val publishesChapterIndex = true
    override val id = "quran.com"
    override val name = "Quran.com"
    private val api = QuranAudioRepository(context)
    private val offline = QuranOfflineStore(context)
    private val quran = QuranRepository(context)
    private val recordingsByReader = ConcurrentHashMap<Int, Map<Int, String>>()

    override suspend fun catalog(): ListeningCatalog = coroutineScope {
        val chapterResponse = async { api.requestJson("/chapters?language=en") }
        val readerResponse = async { api.publishedChapterReciters() }
        val chapters = withContext(Dispatchers.Default) { QuranDataset.chapters(chapterResponse.await()) }
            .map { ListeningChapter(it.id.toString(), it.publishedName, it.englishName, it.ayahCount) }
        val readers = withContext(Dispatchers.Default) {
            val published = readerResponse.await()
            val narrations = published.associate { it.id to chapterRiwayah(it.riwayah) }
            chapterReciterPresentations(published.map { it.copy(repeatsWords = false) }).map {
                ListeningReader(id, name, it.id.toString(), it.name, it.detail, it.searchText, publishedNames = it.publishedNames, riwayah = narrations[it.id])
            }
        }
        ListeningCatalog(chapters, readers)
    }

    override suspend fun availableChapterIds(readerId: String): Set<String> =
        recordings(readerId.toInt()).keys.map(Int::toString).toSet()

    override suspend fun recording(track: ListeningTrackId): Uri {
        require(track.sourceId == id)
        val reader = track.readerId.toInt()
        val chapter = track.chapterId.toInt()
        require(reader > 0 && chapter in 1..114)
        offline.audioFile(reader, chapter)?.let { return Uri.fromFile(it) }
        val url = recordings(reader)[chapter]
            ?: throw ToldIOException(say(R.string.surah_not_at_source))
        return Uri.parse(url)
    }

    override suspend fun recordingOrigin(track: ListeningTrackId, recording: Uri): String? {
        httpsListeningUrl(recording.toString())?.let { return it }
        val reader = track.readerId.toInt()
        val chapter = track.chapterId.toInt()
        val audio = offline.audioFile(reader, chapter) ?: return null
        if (Uri.fromFile(audio) != recording) return null
        return offline.readJson(offlineQuranRecordingOriginPath(reader, chapter))
            ?.optString("audio_url")?.takeIf(String::isNotBlank)
            ?.let { runCatching { resolveQuranAudioUrl(it) }.getOrNull() }
    }

    override suspend fun riwayah(track: ListeningTrackId): Riwayah? = chapterRiwayah(api.chapterReciterRecord(track.readerId.toInt()))

    override suspend fun synchronizedVerses(track: ListeningTrackId, recordingUrl: String): List<ListeningVerseTiming> {
        require(track.sourceId == id && track.ayahs == null)
        // The words this publisher numbers are those of Hafs.
        val riwayah = riwayah(track)
        val reader = track.readerId.toInt()
        val chapter = track.chapterId.toInt()
        val audio = api.playbackChapterAudio(reader, chapter)
        if (resolveQuranAudioUrl(audio.getString("audio_url")) != recordingUrl) return emptyList()
        quran.ensureChapter(chapter)
        val verses = quran.verses(chapter)
        return withContext(Dispatchers.Default) {
            val rows = audio.getJSONArray("timestamps")
            parseListeningVerseTimings(chapter, rows, { row ->
                val ref = row.optString("verse_key")
                ref.substringAfter(':', "").toIntOrNull()?.takeIf { ref.substringBefore(':') == track.chapterId }
            }, "timestamp_from", "timestamp_to", includesWords = true).map { published ->
                val verse = verses.getOrNull(published.number - 1).takeIf { riwayah == Riwayah.HAFS }
                val timing = if (verse == null) published else published.copy(words = namedByPosition(verse.publisherTokens().size, published.words))
                if (verse != null && completeVerseClocks(listOf(verse), listOf(timing))) timing.copy(riwayah = riwayah) else timing.copy(words = emptyList(), riwayah = riwayah)
            }
        }
    }

    private suspend fun recordings(reader: Int): Map<Int, String> {
        require(reader > 0)
        recordingsByReader[reader]?.let { return it }
        val response = api.requestJson("/chapter_recitations/$reader")
        return withContext(Dispatchers.Default) { parseListeningRecordings(response) }
            .also { recordingsByReader[reader] = it }
    }
}

/** A finite chapter file can be listened to without the Studio's separate verse-clock requirement. */
internal fun parseListeningRecordings(response: JSONObject): Map<Int, String> {
    val files = response.optJSONArray("audio_files") ?: throw ToldIOException(say(R.string.recordings_failed))
    val recordings = mutableMapOf<Int, String>()
    for (index in 0 until files.length()) {
        val audio = files.getJSONObject(index)
        if (audio.isNull("chapter_id") || audio.isNull("audio_url")) continue
        val chapter = audio.getInt("chapter_id")
        requireTold(chapter in 1..114) { say(R.string.source_incomplete) }
        val url = resolveQuranAudioUrl(audio.getString("audio_url"))
        if (URI(url).path.endsWith(".m3u8", ignoreCase = true)) continue
        requireTold(recordings.put(chapter, url) == null) { say(R.string.source_incomplete) }
    }
    return recordings.toMap()
}
