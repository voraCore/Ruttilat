package com.ruttilat.studio.ui.listening

import androidx.annotation.StringRes
import android.content.Context
import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.Asking
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.PublicAsset
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.PublisherRequests
import com.ruttilat.studio.data.QuranAudioSourceException
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.SiteLink
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.askingAgain
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.publisherHttpsUri
import com.ruttilat.studio.data.publisherStatus
import com.ruttilat.studio.data.readPublisherBytes
import com.ruttilat.studio.data.repaired
import com.ruttilat.studio.data.SourceOrder
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.withPublisherResponse
import com.ruttilat.studio.ui.studio.matches
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class ListeningSourceStatus(@StringRes private val titleId: Int) {
    AVAILABLE(R.string.available_in_player),
    SELECTED_RECORDINGS(R.string.selected_recordings_available),
    VERSE_AUDIO(R.string.verse_recordings_available),
    AUDIO_ONLY(R.string.sound_available),
    LOADING(R.string.checking),
    UNCHECKED(R.string.not_checked_yet),
    EMPTY(R.string.no_results),
    CACHED(R.string.could_not_refresh_earlier_list_available),
    REFUSED(R.string.publisher_refuses_requests_from_apps),
    UNAVAILABLE(R.string.not_available_now);

    val title: String get() = say(titleId)
}

internal enum class ListeningCatalogCheck { LOADING, READY, FAILED }

internal data class ListeningProvider(
    val id: String, private val title: String, val website: String, val initials: String, val logoUrl: String? = null,
    val status: ListeningSourceStatus = ListeningSourceStatus.AVAILABLE,
    /** The mosque, where a publisher is listed once for each. */
    @StringRes private val place: Int? = null,
) {
    val name: String get() = place?.let { say(R.string.haramain_recitations, say(it)) } ?: title
}

internal fun discoverySourceOrder(
    providers: List<ListeningProvider>,
    activeIds: Set<String>,
    readersBySource: Map<String, List<ListeningReader>>,
    checks: Map<String, ListeningCatalogCheck>,
    arranged: SourceOrder = SourceOrder(),
): List<ListeningProvider> {
    fun group(provider: ListeningProvider): Int = when {
        !readersBySource[provider.id].isNullOrEmpty() -> 0
        checks[provider.id] == null || checks[provider.id] == ListeningCatalogCheck.LOADING -> 1
        else -> 2
    }
    return providers.filter { it.id in activeIds }
        // A pinned publisher keeps its place also while it does not answer.
        .sortedWith(compareBy({ if (it.id in arranged.pinned) arranged.pinned.indexOf(it.id) else Int.MAX_VALUE }, ::group, { arranged.rank(it.id) }))
}

internal val listeningProviders = listOf(
    ListeningProvider("quran.com", "Quran.com", "https://quran.com/ar", "Q",
        "https://quran.com/images/branding/qdc/qdc-home-screen-icon-180.png"),
    ListeningProvider("mp3quran.net", "MP3Quran.net", "https://www.mp3quran.net/ar", "MP3",
        "https://www.mp3quran.net/img/logo2.png"),
    ListeningProvider("way2quran.com", "Way2Quran.com", "https://way2quran.com/ar", "W2",
        "https://media.way2quran.com/imgs/way2quran-icon.png"),
    ListeningProvider("quranicaudio.com", "QuranicAudio.com", "https://quranicaudio.com", "QA",
        "https://quranicaudio.com/apple-touch-icon.png"),
    ListeningProvider("alquran.cloud", "AlQuran.cloud", "https://alquran.cloud", "AC",
        "https://alquran.cloud/apple-icon.png?apple-icon.1cnkztq91kg94.png", ListeningSourceStatus.VERSE_AUDIO),
    ListeningProvider("audio.qud.dev", "Quranic Universal Audio", "https://audio.qud.dev", "QUA",
        "https://audio.qud.dev/favicon-dark.webp", ListeningSourceStatus.SELECTED_RECORDINGS),
    ListeningProvider("qurancentral.com", "QuranCentral.com", "https://qurancentral.com/audio/", "QC",
        "https://qurancentral.com/apple-touch-icon-180x180.png", ListeningSourceStatus.AUDIO_ONLY),
    ListeningProvider("tvquran.com", "TVQuran.com", "https://www.tvquran.com/", "TV",
        "https://www.tvquran.com/bundles/tvquran/img/favicon/apple-touch-icon-144x144-precomposed.png",
        ListeningSourceStatus.SELECTED_RECORDINGS),
    *HaramainMosque.entries.map { it.provider }.toTypedArray(),
    ListeningProvider("qul.tarteel.ai", "QUL.Tarteel.ai", "https://qul.tarteel.ai/resources/recitation", "QUL",
        "https://qul.tarteel.ai/favicon-48x48.png", ListeningSourceStatus.UNAVAILABLE),
    ListeningProvider("quran.foundation", "Quran Foundation", "https://quran.foundation", "QF",
        "https://quran.foundation/apple-icon.png?63071cc30852cba1", ListeningSourceStatus.UNAVAILABLE),
    ListeningProvider("everyayah.com", "EveryAyah.com", "https://everyayah.com/", "EA",
        status = ListeningSourceStatus.VERSE_AUDIO),
    ListeningProvider("dhikr.ly", "Dhikr.ly", "https://dhikr.ly", "ذ",
        "https://dhikr.ly/images/icon-192.png", ListeningSourceStatus.UNAVAILABLE),
    *describedPublishers.map { it.provider }.toTypedArray(),
    MidadListeningSource.provider, ArchiveListeningSource.provider, MazameerListeningSource.provider,
)

/** Provider-local URL and edition indexes expire with the publisher metadata used to create them. */
internal class ListeningSourceDirectory private constructor(context: Context) {
    private val application = context.applicationContext
    private val cache = PublicAssetCache.from(application)
    private var lastWindow = -1L
    private var entries: Map<String, ListeningSource> = emptyMap()

    @Synchronized fun current(): Map<String, ListeningSource> {
        val window = cache.publisherWindow()
        if (window != lastWindow) {
            entries = listeningSources(application).map(::SharedListeningSource).associateBy { it.id }
            lastWindow = window
        }
        return entries
    }

    companion object {
        private var shared: ListeningSourceDirectory? = null

        @Synchronized fun from(context: Context): ListeningSourceDirectory {
            val app = context.applicationContext
            return shared?.takeIf { it.application === app } ?: ListeningSourceDirectory(app).also { shared = it }
        }
    }
}

internal class SharedListeningSource(private val source: ListeningSource) : ListeningSource by source {
    private val catalogs = PublisherRequests<Unit, ListeningCatalog>(1)
    private val editions = PublisherRequests<String, List<ListeningReader>>()
    private val chapters = PublisherRequests<String, Set<String>>()

    override fun forget(readerId: String) { editions.forget(readerId); chapters.forget(readerId); source.forget(readerId) }
    override suspend fun catalog() = catalogs.get(Unit) { source.catalog() }
    override suspend fun editions(reader: ListeningReader) = editions.get(reader.id) { source.editions(reader) }
    override suspend fun availableChapterIds(readerId: String) = chapters.get(readerId) { source.availableChapterIds(readerId) }
}

internal fun listeningSources(context: Context): List<ListeningSource> {
    val cache = PublicAssetCache.from(context)
    return listOf(
        QuranComListeningSource(context),
        Mp3QuranListeningSource(cache),
        Way2QuranListeningSource(cache),
        QuranicAudioListeningSource(cache),
        AlQuranCloudListeningSource(cache),
        QuaListeningSource(cache),
        QuranCentralListeningSource(cache),
        TvQuranListeningSource(cache),
        *haramainListeningSources(context, cache).toTypedArray(),
        EveryAyahListeningSource(cache),
        *describedPublishers.map { DescribedListeningSource(it, cache) }.toTypedArray(),
        MidadListeningSource(context, cache),
        ArchiveListeningSource(context, cache),
        MazameerListeningSource(context, cache),
    )
}

/** [parse] rejects anything that is not the document. A [site] or [list] stays available after its address disappears. */
internal suspend fun <T : Any> PublicAssetCache.catalog(
    url: String, limit: Int = 8 * 1024 * 1024, site: SiteLink? = null, list: Boolean = site != null, parse: (String) -> T,
): T {
    val read = { bytes: ByteArray -> parse(bytes.toString(Charsets.UTF_8)) }
    return try {
        repaired(url, site) { address -> get(address, PublicAsset.CATALOG, limit, asking = Asking.REPAIRING, parse = read) }
    } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) {
        // A reader's page that answers 404 was withdrawn. A whole list that does was moved, and its last copy still opens.
        if (!list && failure is QuranAudioSourceException && failure.status in setOf(404, 410)) throw failure
        for (address in addresses.candidates(url)) try { return get(address, PublicAsset.CATALOG, limit, asking = Asking.LAST_COPY, parse = read) }
            catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { }
        throw failure
    }
}

internal suspend fun PublicAssetCache.datasetRevision(dataset: String): String =
    catalog("https://huggingface.co/api/datasets/$dataset/revision/main?expand%5B%5D=sha", 16 * 1024) {
        JSONObject(it).getString("sha").also { value -> require(value.matches(Regex("[0-9a-f]{40}"))) }
    }

internal suspend fun listeningResponse(url: String, limit: Int = 8 * 1024 * 1024): String = withContext(Dispatchers.IO) {
    listeningBytes(url, limit).toString(Charsets.UTF_8)
}

internal suspend fun listeningBytes(url: String, limit: Int): ByteArray =
    readListeningResponse(url) { connection -> connection.readListeningBytes(limit) }

internal suspend fun HttpURLConnection.readListeningBytes(limit: Int): ByteArray = readPublisherBytes(limit)

/** Require HTTPS across publisher redirects and always close the connection. */
internal suspend fun <T> readListeningResponse(
    url: String, timeoutMs: Int = 9_000, requestMethod: String = "GET", read: suspend (HttpURLConnection) -> T,
): T {
    val allowed = httpsListeningUrl(url) ?: throw ToldIOException(say(R.string.source_address_failed))
    return askingAgain {
        withPublisherResponse(allowed, readTimeoutMs = timeoutMs, method = requestMethod) { connection, code ->
            if (code != HttpURLConnection.HTTP_OK) throw connection.publisherStatus(code)
            read(connection)
        }
    }
}

internal fun httpsListeningUrl(raw: String): String? {
    val value = raw.trim()
    if (value.isBlank() || value.length > 4_096) return null
    val canonical = if (value.startsWith("//")) "https:$value" else value
    return publisherHttpsUri(canonical)?.toString()
}

internal fun JSONObject.text(key: String): String? = optString(key).trim().takeIf { it.isNotBlank() && it != "null" }
internal fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)
internal fun JSONArray.chapterIds(): Set<String> = (0 until length()).map { optInt(it) }.chapterIds()
internal fun Iterable<Int>.chapterIds(): Set<String> = filter { it in 1..114 }.map(Int::toString).toSet()
internal fun String.chapterOrdinal(): Int? = toIntOrNull()?.takeIf { it in 1..114 }

internal fun listeningStyle(style: String?): String? = when (style?.lowercase()) {
    "murattal", "muratal" -> "مرتل"
    "mujawwad", "mujawad" -> "مجود"
    "muallim" -> "معلّم"
    "hafs_an_asim" -> "حفص عن عاصم"
    "warsh_an_nafi" -> "ورش عن نافع"
    "qalun_an_nafi" -> "قالون عن نافع"
    else -> style?.replace('_', ' ')
}

internal abstract class ChapterMapListeningSource(
    override val id: String,
    override val name: String,
    private val timingCache: PublicAssetCache,
) : ListeningSource {
    protected val urlsByReader = ConcurrentHashMap<String, Map<String, String>>()

    override fun forget(readerId: String) { urlsByReader.remove(readerId) }

    protected open suspend fun chaptersForReader(readerId: String): Map<String, String> {
        urlsByReader[readerId]?.let { return it }
        catalog()
        return urlsByReader[readerId] ?: emptyMap()
    }

    override suspend fun availableChapterIds(readerId: String): Set<String> = chaptersForReader(readerId).keys

    override suspend fun recording(track: ListeningTrackId): Uri {
        require(track.sourceId == id && track.chapterId.chapterOrdinal() != null)
        val url = chaptersForReader(track.readerId)[track.chapterId]
            ?: throw ToldIOException(say(R.string.surah_not_at_source))
        return Uri.parse(url)
    }

    override suspend fun synchronizedVerses(track: ListeningTrackId, recordingUrl: String): List<ListeningVerseTiming> =
        timingCache.publishedChapterTimings(track, recordingUrl)

    override suspend fun riwayah(track: ListeningTrackId): Riwayah? {
        val url = recording(track).toString()
        val timingUrl = timingCache.mp3QuranTimingUrl(track, url)
        val published = try {
            timingCache.mp3QuranTimingEdition(track, timingUrl)?.riwayah
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        // The word dataset holds recordings of Hafs alone.
        return published ?: Riwayah.HAFS.takeIf { timingCache.mp3QuranAlignment(track, timingUrl) != null }
    }
}

internal class Mp3QuranListeningSource(private val cache: PublicAssetCache) : ChapterMapListeningSource("mp3quran.net", "MP3Quran.net", cache) {
    override val timedRiwayat = Riwayah.entries.toSet()
    override suspend fun catalog(): ListeningCatalog = coroutineScope {
        val wordFolders = async {
            try { cache.mp3QuranWordFolders() }
            catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { emptyMap() }
        }
        val verseFolders = async { try {
            cache.catalog("$Mp3QuranTimingRoot/reads", 512 * 1024) { data ->
                JSONArray(data).objects().filter { it.optInt("soar_count") > 0 }.mapNotNull { row ->
                    row.text("folder_url")?.let { (it.trimEnd('/') + "/") to row.optInt("soar_count") }
                }.toMap()
            }
        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { emptyMap() } }
        val aligned = async { cache.quaFolders() }
        val entries = cache.catalog(Mp3QuranCatalogUrl, list = true) {
            parseMp3QuranCatalog(JSONObject(it)).also { entries -> check(entries.isNotEmpty()) }
        }
        entries.forEach { (reader, urls) -> urlsByReader[reader.id] = urls }
        val words = wordFolders.await()
        val verses = verseFolders.await()
        val published = aligned.await()
        ListeningCatalog(emptyList(), entries.map { (reader, recordings) ->
            val folder = recordings.values.first().substringBeforeLast('/') + "/"
            val level = when {
                folder in words || reader.riwayah != null && published[folder] == reader.riwayah -> ReaderTiming.WORD
                folder in verses && reader.riwayah != null -> ReaderTiming.AYAH
                else -> null
            }
            reader.copy(timing = level, timedChapterIds = reader.chapterIds.takeIf {
                level != null && (words[folder] == 114 || folder in published || verses[folder] == 114)
            })
        })
    }

}

private const val Mp3QuranCatalogUrl = "https://www.mp3quran.net/api/v3/reciters?language=ar"
private const val Mp3QuranTimingRoot = "https://www.mp3quran.net/api/v3/ayat_timing"

private data class Mp3QuranTimingEdition(val id: Int, val riwayah: Riwayah?)

/**
 * MP3Quran's own numbers for the narrations of the two Mushafs. Its Warsh by the way of al-Asbahani is another reading of many words than
 * the printed Mushaf of Warsh, which follows al-Azraq, so it stays a recording to listen to.
 */
private fun mp3QuranRiwayah(id: Int): Riwayah? = when (id) { 1 -> Riwayah.HAFS; 2, 18 -> Riwayah.WARSH; else -> null }

private suspend fun PublicAssetCache.mp3QuranTimingEdition(track: ListeningTrackId, recordingUrl: String): Mp3QuranTimingEdition? {
    val chapter = track.chapterId.chapterOrdinal() ?: return null
    val recording = httpsListeningUrl(recordingUrl) ?: return null
    val host = URI(recording).host
    if (host != "mp3quran.net" && !host.endsWith(".mp3quran.net")) return null
    val readers = catalog("$Mp3QuranTimingRoot/reads", 512 * 1024) { JSONArray(it) }
    // The timing IDs are independent of catalog edition IDs. Match the exact published file.
    val reader = readers.objects().singleOrNull { entry ->
        val folder = entry.text("folder_url")?.let(::httpsListeningUrl)
        folder != null && folder.trimEnd('/') + "/${chapter.toString().padStart(3, '0')}.mp3" == recording
    } ?: return null
    val id = reader.optInt("id").takeIf { it > 0 } ?: return null
    val riwayah = when (reader.text("rewaya")) {
        "حفص عن عاصم" -> Riwayah.HAFS
        "ورش عن نافع", "ورش عن نافع من طريق الأزرق" -> Riwayah.WARSH
        "المصحف المجود" -> {
            val sourceFolder = reader.text("folder_url")?.trimEnd('/')
            val catalog = catalog(Mp3QuranCatalogUrl) { JSONObject(it).getJSONArray("reciters") }
            catalog.objects().flatMap { it.optJSONArray("moshaf")?.objects().orEmpty() }
                .singleOrNull { it.text("server")?.trimEnd('/') == sourceFolder }?.optInt("rewaya_id")?.let(::mp3QuranRiwayah)
        }
        else -> null
    }
    return Mp3QuranTimingEdition(id, riwayah)
}

private suspend fun PublicAssetCache.mp3QuranVerseTimings(
    track: ListeningTrackId, recordingUrl: String,
): List<ListeningVerseTiming> {
    if (track.ayahs != null) return emptyList()
    val chapter = track.chapterId.chapterOrdinal() ?: return emptyList()
    val edition = mp3QuranTimingEdition(track, recordingUrl) ?: return emptyList()
    val rows = catalog("$Mp3QuranTimingRoot?surah=$chapter&read=${edition.id}", 512 * 1024) { JSONArray(it) }
    return parseListeningVerseTimings(chapter, rows, { it.optInt("ayah", -1) }, "start_time", "end_time", riwayah = edition.riwayah ?: Riwayah.HAFS)
        .map { it.copy(riwayah = edition.riwayah) }
}

internal suspend fun PublicAssetCache.publishedChapterTimings(
    track: ListeningTrackId, recordingUrl: String,
): List<ListeningVerseTiming> {
    val chapter = track.chapterId.chapterOrdinal() ?: return emptyList()
    val timingUrl = mp3QuranTimingUrl(track, recordingUrl)
    val alignment = try { mp3QuranAlignment(track, timingUrl) }
        catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
    val opening = alignment?.let { mp3PublishedOpening(it) }
    fun withOpening(timings: List<ListeningVerseTiming>): List<ListeningVerseTiming> {
        val first = timings.firstOrNull() ?: return timings
        if (opening == null || first.number != 1 || first.endMs == null ||
            opening.firstWordMs >= first.endMs || first.words.firstOrNull()?.startMs?.let { it != opening.firstWordMs } == true) return timings
        return listOf(first.copy(recordingOpening = opening)) + timings.drop(1)
    }
    val qua = quaPublishedTiming(track, timingUrl).map { it.copy(usesQuaTiming = true) }
    // A verified alignment of Warsh has every verse of its Mushaf and brings the opening of its own recording.
    if (qua.firstOrNull()?.riwayah == Riwayah.WARSH) return qua
    val verseCount = QuranStructure.ayahCount(chapter)
    if (qua.size == verseCount && qua.all { it.words.isNotEmpty() } &&
        (opening == null || qua.first().words.first().startMs == opening.firstWordMs)) return withOpening(qua)
    val wordTimings = try {
        alignment?.let { mp3QuranPublishedWords(it) }.orEmpty().map { it.copy(riwayah = Riwayah.HAFS) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
    val candidates = if (opening != null && wordTimings.firstOrNull()?.startMs == opening.firstWordMs) listOf(wordTimings, qua) else listOf(qua, wordTimings)
    val bestWords = candidates.filter { it.size == verseCount }
        .maxByOrNull { timings -> timings.count { it.words.isNotEmpty() } }
    if (bestWords != null && bestWords.any { it.words.isNotEmpty() }) {
        // Preserve the opening from the same alignment even when QUA covers more later ayahs.
        val exact = wordTimings.firstOrNull()?.takeIf { opening != null && it.startMs == opening.firstWordMs &&
            it.words.isNotEmpty() && (it.endMs ?: Long.MAX_VALUE) <= (bestWords.getOrNull(1)?.startMs ?: Long.MAX_VALUE) }
        return withOpening(if (exact == null) bestWords else listOf(exact) + bestWords.drop(1))
    }

    val publisher = try {
        mp3QuranVerseTimings(track, timingUrl)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }
    return withOpening(if (publisher.size == QuranStructure.ayahCount(chapter, publisher.firstOrNull()?.riwayah ?: Riwayah.HAFS)) publisher else bestWords ?: publisher)
}

internal fun parseMp3QuranCatalog(response: JSONObject): List<Pair<ListeningReader, Map<String, String>>> =
    response.getJSONArray("reciters").objects().flatMap { reciter ->
        val reciterId = reciter.optInt("id").takeIf { it > 0 } ?: return@flatMap emptyList()
        val name = reciter.text("name") ?: return@flatMap emptyList()
        reciter.optJSONArray("moshaf")?.objects().orEmpty().mapNotNull { edition ->
            val editionId = edition.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
            val server = httpsListeningUrl(edition.text("server").orEmpty()) ?: return@mapNotNull null
            val chapters = edition.text("surah_list").orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }.chapterIds()
            if (chapters.isEmpty()) return@mapNotNull null
            val detail = edition.text("name")
            val id = "$reciterId.$editionId"
            val portrait = reciter.text("image")?.let(::httpsListeningUrl)
            val urls = chapters.associateWith { server.trimEnd('/') + "/" + it.padStart(3, '0') + ".mp3" }
            ListeningReader("mp3quran.net", "MP3Quran.net", id, name, detail, "$name ${detail.orEmpty()}",
                portraitUrl = portrait, chapterIds = chapters, riwayah = mp3QuranRiwayah(edition.optInt("rewaya_id")), publisherPersonId = PublishedPersonId("mp3quran.net", reciterId.toString())) to urls
        }
    }.distinctBy { it.first.id }

internal data class Way2Edition(val recitation: String, val name: String?, val style: String?, val chapters: Set<String>)
internal data class Way2Passage(val id: String, val title: String, val url: String)
/** The page of a reader: whole surahs by edition with their addresses, and the parts of surahs, which stand alone. */
internal data class Way2Profile(val name: String, val english: String?, val portrait: String?, val editions: List<Way2Edition>, val surahs: Map<String, Map<String, String>>, val passages: List<Way2Passage>)

internal fun parseWay2Profile(response: String): Way2Profile {
    val data = JSONObject(response).getJSONObject("data")
    val rows = data.getJSONArray("recitations").objects().mapNotNull { row ->
        val info = row.optJSONObject("recitationInfo") ?: return@mapNotNull null
        // A voice reads a translation between the verses. It is not offered as a recitation.
        if (row.optJSONObject("translation") != null || row.text("style") == "mushaf-with-translation") return@mapNotNull null
        val files = row.optJSONArray("audioFiles")?.objects().orEmpty().filter { it.optBoolean("published", true) && it.optInt("surahNumber") in 1..114 && it.text("url")?.let(::httpsListeningUrl) != null }.toList()
        Triple(info, row.text("style"), files)
    }.toList()
    val whole = rows.map { (info, style, files) -> Way2Edition(info.text("slug").orEmpty(), info.text("arabicName") ?: info.text("englishName"), style, files.filterNot { it.optBoolean("isPartial") }.map { it.getInt("surahNumber").toString() }.toSet()) to files }
    val parts = rows.flatMap { (info, _, files) -> files.filter { it.optBoolean("isPartial") }.map { info to it } }
    val narrations = parts.map { it.first.text("slug") }.distinct().size
    val passages = parts.sortedWith(compareBy({ it.second.getInt("surahNumber") }, { it.second.optInt("partialIndex") })).mapNotNull { (info, file) ->
        val surah = file.getInt("surahNumber")
        val several = parts.count { it.first.text("slug") == info.text("slug") && it.second.getInt("surahNumber") == surah } > 1
        Way2Passage(file.text("_id")?.takeIf { it.matches(Regex("[A-Za-z0-9]{1,64}")) } ?: return@mapNotNull null,
            listOfNotNull(say(R.string.surah_named, MushafStructure.surahName(surah)) + if (several) " ${numeral(file.optInt("partialIndex", 1))}" else "",
                file.text("description"), info.text("arabicName").takeIf { narrations > 1 }).joinToString(" · "), httpsListeningUrl(file.text("url")!!)!!)
    }
    return Way2Profile(data.text("arabicName") ?: data.text("englishName").orEmpty(), data.text("englishName"), data.text("photo"), whole.map { it.first }.filter { it.chapters.isNotEmpty() },
        whole.associate { (edition, files) -> "${edition.recitation}|${edition.style ?: "none"}" to files.filterNot { it.optBoolean("isPartial") }.associate { it.getInt("surahNumber").toString() to httpsListeningUrl(it.text("url")!!)!! } }, passages.distinctBy { it.id })
}

internal class Way2QuranListeningSource(private val cache: PublicAssetCache) : ListeningSource {
    override val id = "way2quran.com"
    override val timedRiwayat = Riwayah.entries.toSet()
    override val name = "Way2Quran.com"
    private val root = "https://way2quran.com/api/public/v1"
    private val editionsBySlug = ConcurrentHashMap<String, List<ListeningReader>>()
    private val profiles = ConcurrentHashMap<String, Way2Profile>()
    override fun forget(readerId: String) { readerId.substringBefore('|').let { editionsBySlug.remove(it); profiles.remove(it) } }

    override suspend fun catalog(): ListeningCatalog = coroutineScope {
        suspend fun page(number: Int) = cache.catalog("$root/reciters?pageSize=100&page=$number", list = true) {
            JSONObject(it).apply { getJSONObject("pagination"); getJSONArray("data") }
        }
        val first = page(1)
        val count = first.getJSONObject("pagination").getInt("totalPages").coerceIn(1, 25)
        val permits = Semaphore(4)
        val later = (2..count).map { number -> async { permits.withPermit { page(number) } } }.awaitAll()
        val aligned = cache.quaFolders()
        fun timed(slug: String) = setOf("hafs-an-asim", "warsh-an-nafi").mapNotNullTo(mutableSetOf()) { recitation ->
            way2Riwayah(recitation)?.takeIf { aligned["https://media.way2quran.com/$slug/$recitation/"] == it }
        }
        val readers = (listOf(first) + later).flatMap { response ->
            response.getJSONArray("data").objects().mapNotNull { row ->
                val slug = row.text("slug")?.takeIf(::validWay2Slug) ?: return@mapNotNull null
                val english = row.text("nameEn")
                val name = row.text("nameAr") ?: english ?: return@mapNotNull null
                val portrait = row.text("photoUrl")?.let(::httpsListeningUrl)
                    ?.takeUnless { it.substringBefore('?').endsWith("/small-logo.png") }
                ListeningReader(id, this@Way2QuranListeningSource.name, slug, name, null,
                    "$name ${english.orEmpty()}", portraitUrl = portrait, needsEditions = true,
                    publishedNames = setOfNotNull(english), publisherPersonId = PublishedPersonId(id, slug), timedRiwayat = timed(slug), pageUrl = page(slug))
            }
        }
        ListeningCatalog(emptyList(), readers.distinctBy { it.id })
    }

    override suspend fun editions(reader: ListeningReader): List<ListeningReader> =
        if (reader.needsEditions) editionsForSlug(reader.id).map { it.copy(personKey = reader.personKey) } else listOf(reader)

    /** Parts of surahs. The interface for apps names whole surahs only, and for some readers the publisher has nothing else. */
    override suspend fun archivePage(reader: ListeningReader, cursor: String?): ListeningArchivePage? =
        if (!reader.isArchive || !reader.id.endsWith("|$PASSAGES")) null
        else ListeningArchivePage(profile(reader.id.substringBefore('|')).passages.map { ListeningTrack(ListeningTrackId(id, reader.id, PASSAGE + it.id), it.title, reader.name, reader.detail, name, reader.portraitUrl, reader.personKey) })

    override suspend fun availableChapterIds(readerId: String): Set<String> =
        editionsForReaderId(readerId).flatMap { it.chapterIds.orEmpty() }.toSet()

    override suspend fun recording(track: ListeningTrackId): Uri {
        if (track.sourceId == id && track.chapterId.startsWith(PASSAGE)) return Uri.parse(profile(track.readerId.substringBefore('|')).passages.firstOrNull { it.id == track.chapterId.removePrefix(PASSAGE) }?.url
            ?: throw ToldIOException(say(R.string.source_address_failed)))
        require(track.sourceId == id && track.chapterId.chapterOrdinal() != null)
        val edition = editionsForReaderId(track.readerId).firstOrNull { it.supportsChapter(track.chapterId) }
            ?: throw ToldIOException(say(R.string.surah_not_at_source))
        // An address that came with the reader is not asked for again. The publisher answers each network a set number of times a day.
        profiles[track.readerId.substringBefore('|')]?.surahs?.get(edition.id.substringAfter('|'))?.get(track.chapterId)?.let { return Uri.parse(it) }
        val (reader, recitation, style) = edition.id.split('|', limit = 3)
        val path = "$root/audio/${Uri.encode(reader)}/${Uri.encode(recitation)}/${track.chapterId}"
        val url = if (style == "none") path else "$path?style=${Uri.encode(style)}"
        val result = cache.catalog(url, 256 * 1024) { JSONObject(it).getJSONObject("data") }
        return Uri.parse(httpsListeningUrl(result.getString("url")) ?: throw ToldIOException(say(R.string.source_address_failed)))
    }

    override suspend fun synchronizedVerses(track: ListeningTrackId, recordingUrl: String): List<ListeningVerseTiming> =
        cache.publishedChapterTimings(track, recordingUrl)

    override suspend fun riwayah(track: ListeningTrackId): Riwayah? = track.readerId.split('|', limit = 3).getOrNull(1)?.let(::way2Riwayah)

    private fun way2Riwayah(recitation: String): Riwayah? = when (recitation) { "hafs-an-asim" -> Riwayah.HAFS; "warsh-an-nafi" -> Riwayah.WARSH; else -> null }

    private suspend fun editionsForReaderId(readerId: String): List<ListeningReader> {
        val slug = readerId.substringBefore('|')
        val editions = editionsForSlug(slug)
        return if (slug == readerId) editions else editions.filter { it.id == readerId }
    }

    private suspend fun profile(slug: String): Way2Profile {
        require(validWay2Slug(slug))
        return profiles[slug] ?: cache.catalog("https://way2quran.com/api/reciters/reciter-profile/${Uri.encode(slug)}") { parseWay2Profile(it) }.also { profiles[slug] = it }
    }

    private suspend fun editionsForSlug(slug: String): List<ListeningReader> = coroutineScope {
        require(validWay2Slug(slug))
        editionsBySlug[slug]?.let { return@coroutineScope it }
        val whole = async {
            try {
                Result.success(cache.catalog("$root/reciters/${Uri.encode(slug)}") { JSONObject(it).getJSONObject("data").apply { getJSONArray("recitations") } })
            } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { Result.failure(error) }
        }
        val more = try { Result.success(profile(slug)) } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { Result.failure(error) }
        val listed = whole.await().getOrNull()
        // Either answer names the reader. With neither, the reason of the first is told.
        val found = more.getOrNull() ?: Way2Profile("", null, null, emptyList(), emptyMap(), emptyList())
        if (listed == null && more.isFailure) throw whole.await().exceptionOrNull()!!
        val english = listed?.text("nameEn") ?: found.english
        val readerName = listed?.text("nameAr") ?: found.name.ifBlank { null } ?: listed!!.getString("nameEn")
        val portrait = (listed?.text("photoUrl") ?: found.portrait)?.let(::httpsListeningUrl)?.takeUnless { it.substringBefore('?').endsWith("/small-logo.png") }
        val rows = listed?.getJSONArray("recitations")?.objects()?.map { Way2Edition(it.text("slug").orEmpty(), it.text("nameAr") ?: it.text("nameEn"), it.text("style"), it.optJSONArray("surahs")?.chapterIds().orEmpty()) }?.toList()
            ?: found.editions
        val aligned = cache.quaFolders()
        fun edition(id: String, detail: String?, chapters: Set<String>) = ListeningReader(this@Way2QuranListeningSource.id, name, "$slug|$id", readerName, detail,
            "$readerName ${english.orEmpty()} ${detail.orEmpty()}", portrait, chapters, publishedNames = setOfNotNull(english), publisherPersonId = PublishedPersonId(this@Way2QuranListeningSource.id, slug), pageUrl = page(slug))
        val editions = rows.mapNotNull { row ->
            val recitation = row.recitation.takeIf(::validWay2Slug) ?: return@mapNotNull null
            val style = row.style?.takeIf(::validWay2Slug) ?: "none"
            if (row.chapters.isEmpty()) return@mapNotNull null
            edition("$recitation|$style", listOfNotNull(row.name, listeningStyle(style.takeUnless { it == "none" })).joinToString(" · ").ifBlank { null }, row.chapters).copy(riwayah = way2Riwayah(recitation),
                timing = ReaderTiming.WORD.takeIf { way2Riwayah(recitation).let { it != null && it == aligned["https://media.way2quran.com/$slug/$recitation/"] } })
        }.distinctBy { it.id }.sortedWith(compareBy({ !it.id.endsWith("|hafs-an-asim|murattal") }, { -it.chapterIds.orEmpty().size })) +
            listOfNotNull(edition(PASSAGES, say(R.string.parts_of_surahs), emptySet()).copy(isArchive = true).takeIf { found.passages.isNotEmpty() })
        // A reader is remembered once both answers came, so what one of them left out is asked for again.
        if (listed != null && more.isSuccess) editionsBySlug[slug] = editions
        else if (editions.isEmpty()) throw (whole.await().exceptionOrNull() ?: more.exceptionOrNull())!!
        editions
    }

    private companion object { const val PASSAGES = "passages"; const val PASSAGE = "passage-" }

    private fun page(slug: String) = "https://way2quran.com/${if (InterfaceText.language == AppLanguage.ARABIC) "ar" else "en"}/reciters/${Uri.encode(slug)}"

    private fun validWay2Slug(value: String): Boolean = value.length in 1..180 && value.all {
        it in 'a'..'z' || it in '0'..'9' || it in "-'[]()_."
    }
}
