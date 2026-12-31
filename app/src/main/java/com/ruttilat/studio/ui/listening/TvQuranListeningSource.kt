package com.ruttilat.studio.ui.listening

import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.SiteLink
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.eachIn
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.studio.matches
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

private const val TvQuranId = "tvquran.com"
private const val TvQuranName = "TVQuran.com"
private const val TvQuranHome = "https://www.tvquran.com"
private const val TvQuranDirectory = TvQuranHome +
    "/ar/quran/recitations/%D9%82%D8%A7%D8%A6%D9%85%D8%A9-%D8%A7%D9%84%D9%82%D8%B1%D8%A7%D8%A1"
private val tvReaderKey = Regex("""tv-([1-9]\d*)(?:\|(.+))?""")

/** Publisher profiles serve direct audio. Keep the previously published QUA keys resolvable. */
internal class TvQuranListeningSource(private val cache: PublicAssetCache) : ListeningSource {
    override val id = TvQuranId
    override val timedRiwayat = Riwayah.entries.toSet()
    override val name = TvQuranName
    private val verified = QuaListeningSource(cache, tvOnly = true)
    private data class EditionCache(val window: Long, val editions: List<TvQuranEdition>, val passages: List<TvQuranPassage>)
    override fun forget(readerId: String) { tvReaderKey.matchEntire(readerId)?.let { editionsByReader.remove(it.groupValues[1]) } }
    private val editionsByReader = ConcurrentHashMap<String, EditionCache>()

    override suspend fun catalog(): ListeningCatalog = coroutineScope {
        val earlier = async { optionalSource { verified.catalog().readers }.orEmpty() }
        val direct = tvQuranDirectoryReaders { url ->
            val site = if (url == TvQuranDirectory) SiteLink("$TvQuranHome/ar", Regex("/quran/recitations/|/scholars", RegexOption.IGNORE_CASE)) else null
            cache.catalog(url, 512 * 1024, site, list = true) { page -> parseTvQuranDirectoryPage(page, url).also { check(url != TvQuranDirectory || it.readers.isNotEmpty()) } }
        }
        val readers = (earlier.await() + direct).distinctBy { it.id }
        if (readers.isEmpty()) throw ToldIOException(say(R.string.source_reciters_failed))
        ListeningCatalog(emptyList(), readers)
    }

    override suspend fun editions(reader: ListeningReader): List<ListeningReader> {
        if (!reader.needsEditions) return listOf(reader)
        val publisherId = tvReaderKey.matchEntire(reader.id)?.groupValues?.get(1) ?: return listOf(reader)
        val published = profile(publisherId)
        return published.editions.map { edition ->
            reader.copy(id = "${reader.id}|${edition.folder}",
                detail = edition.detail ?: say(R.string.published_surahs), chapterIds = edition.recordings.keys, needsEditions = false, riwayah = namedRiwayah(edition.detail))
        } + listOfNotNull(reader.copy(id = "${reader.id}|$PASSAGES", detail = say(R.string.chosen_passages), chapterIds = emptySet(), needsEditions = false, isArchive = true).takeIf { published.passages.isNotEmpty() })
    }

    /** Passages the publisher chose for a reader, under the titles it gives them. For many readers it has nothing else. */
    override suspend fun archivePage(reader: ListeningReader, cursor: String?): ListeningArchivePage? {
        val publisherId = tvReaderKey.matchEntire(reader.id)?.takeIf { reader.isArchive && it.groupValues[2] == PASSAGES }?.groupValues?.get(1) ?: return null
        return ListeningArchivePage(profile(publisherId).passages.map { ListeningTrack(ListeningTrackId(id, reader.id, "$PASSAGE${it.id}"), it.title, reader.name, reader.detail, name, reader.portraitUrl, reader.personKey) })
    }

    override suspend fun availableChapterIds(readerId: String): Set<String> =
        if (tvReaderKey.matches(readerId)) directEdition(readerId)?.recordings?.keys.orEmpty()
        else verified.availableChapterIds(readerId)

    override suspend fun recording(track: ListeningTrackId): Uri {
        if (!tvReaderKey.matches(track.readerId)) return verified.recording(track)
        require(track.sourceId == id)
        if (track.chapterId.startsWith(PASSAGE)) return Uri.parse(profile(tvReaderKey.matchEntire(track.readerId)!!.groupValues[1]).passages.firstOrNull { it.id == track.chapterId.removePrefix(PASSAGE) }?.url
            ?: throw ToldIOException(say(R.string.source_address_failed)))
        val url = directEdition(track.readerId)?.recordings?.get(track.chapterId)
            ?: throw ToldIOException(say(R.string.surah_not_at_source))
        return Uri.parse(url)
    }

    override suspend fun synchronizedVerses(track: ListeningTrackId, recordingUrl: String): List<ListeningVerseTiming> =
        cache.publishedChapterTimings(track, recordingUrl)

    override suspend fun riwayah(track: ListeningTrackId): Riwayah? =
        if (tvReaderKey.matches(track.readerId)) namedRiwayah(directEdition(track.readerId)?.detail) else verified.riwayah(track)

    private fun namedRiwayah(detail: String?): Riwayah? = Riwayah.entries.singleOrNull { detail?.contains(it.publishedName) == true }

    private suspend fun directEdition(readerId: String): TvQuranEdition? {
        val key = requireNotNull(tvReaderKey.matchEntire(readerId))
        val editions = directEditions(key.groupValues[1])
        val folder = key.groupValues[2].takeIf { it.isNotEmpty() }
        return if (folder == null) editions.singleOrNull() else editions.firstOrNull { it.folder == folder }
    }

    private suspend fun directEditions(publisherId: String): List<TvQuranEdition> = profile(publisherId).editions

    private suspend fun profile(publisherId: String): EditionCache {
        val window = cache.publisherWindow()
        editionsByReader[publisherId]?.takeIf { it.window == window }?.let { return it }
        return cache.catalog("$TvQuranHome/ar/scholar/$publisherId/profile", 6 * 1024 * 1024) {
            EditionCache(window, parseTvQuranEditions(it), parseTvQuranPassages(it, publisherId))
        }.also { editionsByReader[publisherId] = it }
    }

    private companion object {
        const val PASSAGES = "selections"
        const val PASSAGE = "selection-"
    }
}

private suspend fun <T> optionalSource(fetch: suspend () -> T): T? = try {
    fetch()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

private val tvReaderAnchor = Regex(
    """<a\b[^>]*\bhref=["'](?:https://(?:www\.)?tvquran\.com)?/ar/scholar/([1-9]\d*)/profile/[^"'\s]+["'][^>]*>(.*?)</a>""",
    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
)
private val tvHeading = Regex("""<h2\b[^>]*>(.*?)</h2>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val tvThumbnail = Regex("""<img\b[^>]*\bsrc=["']((?:https:)?//(?:www\.)?tvquran\.com/uploads/authors/images/[^"'<>\s]+)["']""",
    RegexOption.IGNORE_CASE)
/** The publisher keeps its files in folders of several shapes, so a folder only tells one edition from another. */
private val tvRecordingAnchor = Regex("""<a\b[^>]*\bhref=["']((?:https:)?//download\.tvquran\.com/download/([a-z0-9_.-]+(?:/[a-z0-9_.-]+)*)/([a-z0-9_.-]+)\.mp3)["']""", RegexOption.IGNORE_CASE)
private val tvRecordingTitle = Regex("""\bdata-title\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
private val tvTag = Regex("<[^>]+>")
private val tvSpace = Regex("\\s+")
private val tvAnchorTag = Regex("""<a\b[^>]*>""", RegexOption.IGNORE_CASE)
private val tvNext = Regex("""\b(?:id\s*=\s*["']load-more["']|rel\s*=\s*["']next["'])""", RegexOption.IGNORE_CASE)
private val tvHref = Regex("""\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

internal data class TvQuranDirectoryPage(val readers: List<ListeningReader>, val next: String?)

internal fun parseTvQuranDirectoryPage(html: String, current: String): TvQuranDirectoryPage {
    val readers = parseTvQuranReaders(html)
    if (readers.isEmpty() && !html.contains("sheikh-list")) throw ToldIOException(say(R.string.source_reciters_failed))
    val next = tvAnchorTag.eachIn(html).filter { tvNext.containsMatchIn(it.value) }.firstNotNullOfOrNull { tag ->
        val href = tvHref.find(tag.value)?.groupValues?.get(1)?.replace("&amp;", "&") ?: return@firstNotNullOfOrNull null
        val uri = runCatching {
            if (href.startsWith('?')) URI(current.substringBefore('?') + href) else URI(current).resolve(href)
        }.getOrNull() ?: return@firstNotNullOfOrNull null
        val path = uri.path?.trimEnd('/') ?: return@firstNotNullOfOrNull null
        uri.takeIf { it.scheme == "https" && it.host in setOf("www.tvquran.com", "tvquran.com") &&
            it.port == -1 && it.userInfo == null && it.fragment == null &&
            (path == "/ar/quran/recitations" || path == URI(TvQuranDirectory).path) }?.toString()
    }
    return TvQuranDirectoryPage(readers, next)
}

private val tvPageNumber = Regex("""(?<=[?&;]page=)\d+""")

/** The list has a page for each letter. The publisher numbers them, so the following pages are asked for together. */
internal suspend fun tvQuranDirectoryReaders(fetch: suspend (String) -> TvQuranDirectoryPage): List<ListeningReader> = coroutineScope {
    val readers = linkedMapOf<String, ListeningReader>()
    val visited = mutableSetOf<String>()
    var next: String? = TvQuranDirectory
    while (next != null && next !in visited) {
        val address = next
        val number = tvPageNumber.find(address)?.value?.toIntOrNull()
        val wave = if (number == null) listOf(address) else List(5) { address.replace(tvPageNumber, "${number + it}") }
        val answers = wave.map { url -> async { optionalSource { fetch(url) } } }
        next = null
        for ((index, url) in wave.withIndex()) {
            val page = answers[index].await() ?: break
            visited += url
            page.readers.forEach { readers[it.id] = it }
            next = page.next
            if (next != wave.getOrNull(index + 1)) break
        }
        answers.forEach { it.cancel() }
    }
    readers.values.toList()
}

internal fun parseTvQuranReaders(html: String): List<ListeningReader> =
    tvReaderAnchor.eachIn(html).mapNotNull { anchor ->
        val block = anchor.groupValues[2]
        val publishedName = tvHeading.find(block)?.groupValues?.get(1)?.let(::tvPlainText)?.takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        val image = tvThumbnail.find(block)?.groupValues?.get(1)?.takeUnless { it.endsWith("/author_default.png") }
            ?.let(::httpsListeningUrl)
        ListeningReader(TvQuranId, TvQuranName, "tv-${anchor.groupValues[1]}", publishedName, null, publishedName,
            portraitUrl = image, needsEditions = true, publisherPersonId = PublishedPersonId(TvQuranId, anchor.groupValues[1]))
    }.distinctBy { it.id }.toList()

internal data class TvQuranEdition(val folder: String, val detail: String?, val recordings: Map<String, String>)

private val tvArticle = Regex("""<article\b[^>]*>(.*?)</article\s*>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val tvSurahNumber = Regex("""<span\b[^>]*\bclass\s*=\s*["'][^"']*\bsorah-num\b[^"']*["'][^>]*>\s*([0-9٠-٩۰-۹]+)\s*</span>""",
    RegexOption.IGNORE_CASE)
private val tvRecitationLink = Regex("""\bdata-url\s*=\s*["'](?:https://(?:www\.)?tvquran\.com)?/ar/recitation/[1-9]\d*/?["']""",
    RegexOption.IGNORE_CASE)

/**
 * Mushaf rows carry a publisher surah number and a recitation share link. A file numbered for another surah is left out, and one without a
 * number needs the title of its row to name the same surah.
 */
internal fun parseTvQuranEditions(html: String): List<TvQuranEdition> {
    val headings = tvHeading.eachIn(html).toList()
    val folders = linkedMapOf<String, MutableMap<String, String>>()
    val labels = mutableMapOf<String, String?>()
    for (article in tvArticle.eachIn(html)) {
        val body = article.groupValues[1]
        if (!tvRecitationLink.containsMatchIn(body)) continue
        val number = tvSurahNumber.find(body)?.groupValues?.get(1)?.map { it.digitToInt() }?.joinToString("")
            ?.chapterOrdinal() ?: continue
        val file = tvRecordingAnchor.eachIn(body).distinctBy { it.groupValues[1] }.singleOrNull() ?: continue
        val numbered = file.groupValues[3].takeIf { it.length <= 3 }?.toIntOrNull()
        val same = if (numbered != null) numbered == number else tvRecordingTitle.find(body)?.groupValues?.get(1)?.let(::tvPlainText)?.let(::surahNamed) == number
        if (!same) continue
        val url = httpsListeningUrl(file.groupValues[1]) ?: continue
        val folder = file.groupValues[2]
        if (folder !in folders) {
            labels[folder] = headings.lastOrNull { it.range.last < article.range.first }?.groupValues?.get(1)
                ?.let(::tvPlainText)?.substringAfter(" - ", "")?.takeIf(String::isNotBlank)
        }
        folders.getOrPut(folder, ::linkedMapOf)[number.toString()] = url
    }
    return folders.map { (folder, recordings) -> TvQuranEdition(folder, labels[folder], recordings) }
}

internal data class TvQuranPassage(val id: String, val title: String, val url: String)

private val tvPassageLink = Regex("""\bdata-url\s*=\s*["'](?:https://(?:www\.)?tvquran\.com)?/ar/selection/([1-9]\d*)/?["']""", RegexOption.IGNORE_CASE)
private val tvPassageTitle = Regex("""<h3\b[^>]*>(.*?)</h3>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
private val tvPassageReader = Regex("""\bhref=["'](?:https://(?:www\.)?tvquran\.com)?/ar/scholar/([1-9]\d*)/profile\b""", RegexOption.IGNORE_CASE)

/** A passage keeps the title its publisher wrote. One without its own link, title or single file, or of another reader, is left out. */
internal fun parseTvQuranPassages(html: String, publisherId: String): List<TvQuranPassage> = tvArticle.eachIn(html).mapNotNull { article ->
    val body = article.groupValues[1]
    val id = tvPassageLink.find(body)?.groupValues?.get(1) ?: return@mapNotNull null
    val title = tvPassageTitle.find(body)?.groupValues?.get(1)?.let(::tvPlainText)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
    if (tvPassageReader.find(body)?.groupValues?.get(1) != publisherId) return@mapNotNull null
    val file = tvRecordingAnchor.eachIn(body).distinctBy { it.groupValues[1] }.singleOrNull() ?: return@mapNotNull null
    TvQuranPassage(id, title, httpsListeningUrl(file.groupValues[1]) ?: return@mapNotNull null)
}.distinctBy { it.id }.toList()

private fun tvPlainText(text: String): String =
    tvSpace.replace(tvTag.replace(text, " ").replace("&nbsp;", " ").replace("&amp;", "&"), " ").trim()
