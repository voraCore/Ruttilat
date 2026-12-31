package com.ruttilat.studio.ui.listening

import android.content.Context
import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.askingAgain
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.publisherStatus
import com.ruttilat.studio.data.readPublisherBytes
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.withPublisherResponse
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Someone in a source with thousands of names. [forms] are the ways the source writes the name. */
internal class ShelfPerson(val id: String, val name: String, val forms: List<String> = listOf(name), val page: String? = null)

/** Recordings the source keeps together: a Mushaf, the prayers of one year, or single recitations. */
internal class ShelfSet(val id: String, val kind: String, val group: EditionGroup, val riwayah: Riwayah? = null, val page: String? = null,
    /** Who recites it, where the sets of one shelf are by different people. */
    val by: String? = null,
    /** The surahs of a Mushaf, each once. Null where the set is a list of whatever was recorded. */
    val surahs: Set<Int>? = null)

/** One thing to play. [key] finds it again by itself, and [surah] is set where it is one whole surah and the only one of its number. */
internal class ShelfSound(val key: String, val title: String, val surah: Int? = null, val detail: String? = null, val addresses: List<String> = emptyList())
internal class ShelfSounds(val sounds: List<ShelfSound>, val next: String? = null)

/**
 * A source too large to be listed on a telephone. The names of its people come with the app, and what each of them recorded is asked at the source when
 * they are opened, so it is always what the source has now. A source of this kind only says how it is asked.
 */
internal abstract class ShelfListeningSource(private val provider: ListeningProvider) : ListeningSource {
    override val id: String get() = provider.id
    override val name: String get() = provider.name
    /** None of these sources says where a verse begins. */
    override val timedRiwayat: Set<Riwayah> get() = emptySet()

    protected abstract suspend fun people(): List<ShelfPerson>
    protected abstract suspend fun sets(person: String): List<ShelfSet>
    protected abstract suspend fun sounds(person: String, set: String, cursor: String?): ShelfSounds
    /** What is behind a sound whose addresses were not listed with it. */
    protected abstract suspend fun addresses(person: String, set: String, key: String): List<String>
    /** Collections that belong to no single person. */
    protected open suspend fun shelves(): List<ShelfPerson> = emptyList()

    /** The last lists that were read, for a queue that asks for one recording after the other. */
    private val read = object : LinkedHashMap<String, Pair<Long, ShelfSounds>>(16, .75f, true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, ShelfSounds>>) = size > 12 }
    private val narrations = ConcurrentHashMap<String, Riwayah>()

    override fun forget(readerId: String) { synchronized(read) { read.keys.removeAll { it.startsWith("$readerId\n") } } }

    override suspend fun catalog(): ListeningCatalog = withContext(Dispatchers.Default) {
        ListeningCatalog(emptyList(), shelves().map { shelf ->
            ListeningReader(id, name, shelf.id, shelf.name, name, shelf.name, chapterIds = emptySet(), needsEditions = true, personKey = "$id:${shelf.id}", isArchive = true, pageUrl = shelf.page)
        } + people().map(::reader))
    }

    /** Anyone can be asked about, whether the list that came with the app has them or not. */
    internal fun reader(person: ShelfPerson) = ListeningReader(id, name, person.id, person.name, null, person.name,
        needsEditions = true, publishedNames = person.forms.toSet() - person.name, publisherPersonId = PublishedPersonId(id, person.id), pageUrl = person.page, indexed = true)

    override suspend fun editions(reader: ListeningReader): List<ListeningReader> {
        if (!reader.needsEditions) return listOf(reader)
        return sets(reader.id).map { set ->
            val edition = "${reader.id}|${set.id}"
            set.riwayah?.let { narrations[edition] = it }
            reader.copy(id = edition, name = set.by ?: reader.name, detail = set.kind, needsEditions = false, isArchive = set.surahs == null, chapterIds = set.surahs?.chapterIds() ?: emptySet(),
                riwayah = set.riwayah, pageUrl = set.page ?: reader.pageUrl, group = set.group)
        }
    }

    private fun parts(readerId: String) = readerId.lastIndexOf('|').let { at -> if (at < 0) throw ToldIOException(say(R.string.source_no_longer_has_saved_part)) else readerId.take(at) to readerId.substring(at + 1) }

    private suspend fun listed(readerId: String, cursor: String?): ShelfSounds {
        val key = "$readerId\n${cursor.orEmpty()}"
        val now = System.currentTimeMillis()
        synchronized(read) { read[key] }?.takeIf { now - it.first < KEPT_MS }?.let { return it.second }
        val (person, set) = parts(readerId)
        return sounds(person, set, cursor).also { synchronized(read) { read[key] = now to it } }
    }

    override suspend fun archivePage(reader: ListeningReader, cursor: String?): ListeningArchivePage? {
        if (reader.sourceId != id || !reader.isArchive || reader.needsEditions) return null
        val page = listed(reader.id, cursor)
        return ListeningArchivePage(page.sounds.map { sound ->
            ListeningTrack(ListeningTrackId(id, reader.id, sound.surah?.toString() ?: (ITEM + sound.key)), sound.title, reader.name, sound.detail ?: reader.detail, name, reader.portraitUrl, reader.personKey)
        }, page.next)
    }

    override suspend fun availableChapterIds(readerId: String): Set<String> = if ('|' !in readerId) emptySet() else listed(readerId, null).sounds.mapNotNull { it.surah }.chapterIds()

    override suspend fun recording(track: ListeningTrackId): Uri = recordingParts(track).first()

    override suspend fun recordingParts(track: ListeningTrackId): List<Uri> {
        require(track.sourceId == id && track.ayahs == null)
        val (person, set) = parts(track.readerId)
        val surah = track.chapterId.chapterOrdinal()
        val listed = if (surah != null) listed(track.readerId, null).sounds.firstOrNull { it.surah == surah } ?: throw ToldIOException(say(R.string.surah_not_at_source)) else null
        val found = listed?.addresses?.ifEmpty { null } ?: addresses(person, set, listed?.key ?: track.chapterId.removePrefix(ITEM))
        if (found.isEmpty()) throw ToldIOException(say(R.string.publisher_has_no_sound_file_recording))
        return found.map(Uri::parse)
    }

    /** Some addresses carry a permission that ends after days. The recording is the same whatever the permission says. */
    override suspend fun recordingOrigin(track: ListeningTrackId, recording: Uri): String? = httpsListeningUrl(recording.toString())?.substringBefore('?')

    override suspend fun riwayah(track: ListeningTrackId): Riwayah? = narrations[track.readerId]

    companion object {
        private const val ITEM = "item:"
        private const val KEPT_MS = 3 * 60 * 60_000L

        /** Names that came with the app, one to a line, in the columns the source needs. */
        suspend fun names(context: Context, file: String): List<List<String>> = withContext(Dispatchers.IO) {
            context.assets.open("listening/$file").bufferedReader().useLines { lines -> lines.filter(String::isNotBlank).map { it.split('\t') }.toList() }
        }
    }
}

/**
 * An answer of a large source, read into the little that is needed of it and kept for [keepMs]. The request is not made through the store itself, since a
 * question inside a question could wait for its own lock.
 */
internal suspend fun PublicAssetCache.asked(url: String, keepMs: Long, limit: Int, validate: (JSONObject) -> Unit, read: (String) -> JSONObject): JSONObject = rememberJson("$url#read", keepMs = keepMs, validate = validate) {
    if (!isOnline()) throw ToldIOException(say(R.string.connect_internet_load_first_time))
    askingAgain {
        withPublisherResponse(url, connectTimeoutMs = 12_000, readTimeoutMs = 25_000) { connection, status ->
            if (status != 200) throw connection.publisherStatus(status)
            read(connection.readPublisherBytes(limit).toString(Charsets.UTF_8))
        }
    }
}

/** Gives a surah its number only where nothing else in the list has it. The rest keeps the title it was published under. */
internal fun List<ShelfSound>.numberedOnce(): List<ShelfSound> {
    val once = mapNotNull { it.surah }.groupingBy { it }.eachCount().filterValues { it == 1 }.keys
    return map { if (it.surah == null || it.surah in once) it else ShelfSound(it.key, it.title, null, it.detail, it.addresses) }
}
