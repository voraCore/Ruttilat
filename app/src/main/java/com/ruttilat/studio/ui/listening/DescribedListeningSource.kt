package com.ruttilat.studio.ui.listening

import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.SiteLink
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.eachIn
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.matchesSurah
import com.ruttilat.studio.data.recitationKind
import com.ruttilat.studio.data.samePublisher
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.lessons.DescribedLessons
import com.ruttilat.studio.ui.lessons.describedLessons
import com.ruttilat.studio.ui.lessons.isLesson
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

/** Something a page repeats, and where its parts are inside each one. */
internal class Repeated(val each: Regex, val id: Regex, val name: Regex, val more: Regex? = null)

/**
 * One recording in a list: the number of its surah, its title, and its file. Where [onItsPage] is given, the list leads to a page for each
 * surah and that is what stands around the file there.
 */
internal class Recorded(val each: Regex, val number: Regex, val title: Regex, val file: Regex, val onItsPage: Regex? = null)

/**
 * Recordings the publisher times. One page names them all, and each has an address for every surah that answers with the file and where its
 * verses, or its words, begin. A person is known by the picture both lists show, or by name where there is none.
 */
internal class TimedRecordings(val list: String, val each: Repeated, val clocks: (recording: String, surah: String) -> String, val picture: Regex,
    /** The narration of the text the recordings are timed on. */
    val riwayah: Riwayah = Riwayah.HAFS)

/**
 * A publisher's site told as data: where its lists are, and what stands around each name and recording in them.
 * Another site is another description in [describedPublishers]; it needs no code of its own.
 */
internal class PublisherDescription(
    val provider: ListeningProvider,
    /** The list of reciters, page by page, and where the first page says how many there are. */
    val people: (page: Int) -> String,
    val lastPage: Regex? = null,
    val person: Repeated,
    /** How a link to the list looks on the publisher's first page, to find it again if its address changes. */
    val moved: Regex? = null,
    /** Other editions named beside a person in the list itself. */
    val beside: Repeated? = null,
    /** Pages that name the reciters of one narration or one way of reciting, with the words they can be found by. */
    val groups: Map<String, String> = emptyMap(),
    /** The recordings of one person. [edition] is null for the page that names the person's editions. */
    val recordings: (person: String, edition: String?) -> String,
    /** Null where each edition is a page of its own that the list already names. */
    val edition: Repeated? = null,
    /** The kind of a person's only edition, where the page has no list of them. */
    val onlyEdition: Regex? = null,
    val recording: Recorded,
    /** The publisher's words for a narration or a way of reciting, as the rest of the app says them. */
    val words: Map<String, String>,
    /** Kinds in which the publisher keeps two recordings of a surah side by side. */
    val pairs: Regex? = null,
    /** Hosts of other publishers that keep some of the files. */
    val filesElsewhere: Regex? = null,
    /** The publisher's addresses spell each name in Latin letters, so it is found and said in the other languages too. */
    val latinIds: Boolean = false,
    val timed: TimedRecordings? = null,
)

internal data class DescribedPerson(val id: String, val name: String, val portrait: String?, val beside: List<DescribedEdition> = emptyList())
internal data class DescribedEdition(val id: String, val kind: String)
/** A recording that is not one whole surah, such as a juz or a hizb. It keeps the title its publisher wrote. */
internal data class DescribedPiece(val id: String, val title: String, val url: String)

/** Reads any publisher that has a [PublisherDescription]. */
internal class DescribedListeningSource(private val site: PublisherDescription, private val cache: PublicAssetCache) : ListeningSource {
    override val id = site.provider.id
    override val name = site.provider.name
    override val timedRiwayat: Set<Riwayah> = setOfNotNull(site.timed?.riwayah)
    /** The same publisher's lessons share its player, its queue and its files. */
    private val lessons = describedLessons.firstOrNull { it.site == site.provider.id }?.let { DescribedLessons(it, cache) }
    private class Page(val window: Long, val editions: List<DescribedEdition>, val recordings: List<Map<String, String>>, val pieces: List<DescribedPiece>)
    private val pages = ConcurrentHashMap<String, Page>()
    override fun forget(readerId: String) { val person = readerId.substringBefore('|'); pages.keys.removeAll { it.substringBefore('|') == person } }

    /** The names change slowly and the pages are many, so what they say is kept for a week. */
    override suspend fun catalog(): ListeningCatalog = withContext(Dispatchers.Default) {
        val timed = timedRecordings()
        val readers = people().flatMap { row ->
            val name = row.getString("name")
            val person = row.getString("id")
            val reader = ListeningReader(id, this@DescribedListeningSource.name, person, name, null, listOfNotNull(name, row.text("words")).joinToString(" "), portraitUrl = row.text("portrait"),
                needsEditions = site.edition != null, publishedNames = if (site.latinIds) setOf(latinName(person)) else emptySet(), publisherPersonId = PublishedPersonId(id, person),
                timedRiwayat = if (timed.any { it.isOf(row) }) timedRiwayat else emptySet())
            val beside = row.optJSONArray("beside")?.objects().orEmpty().associate { it.getString("id") to it.getString("kind") }
            (listOf(person) + beside.keys).distinct().map { edition -> reader.copy(id = edition, detail = beside[edition], riwayah = beside[edition]?.let(::narration)) }
        }
        ListeningCatalog(emptyList(), readers)
    }

    private suspend fun people(): List<JSONObject> = cache.rememberJson(site.people(1) + "#people", keepMs = NAMES_KEPT_MS, validate = { require(it.getJSONArray("people").length() > 0) }) { readPeople() }
        .getJSONArray("people").objects()

    /** Without this list the recordings are still there to listen to. */
    private suspend fun timedRecordings(): List<JSONObject> = site.timed?.let { timed ->
        try {
            cache.rememberJson(timed.list + "#timed", keepMs = NAMES_KEPT_MS, validate = { require(it.getJSONArray("timed").length() > 0) }) {
                JSONObject().put("timed", JSONArray(cache.catalog(timed.list, 2 * 1024 * 1024) { timed.named(it) }))
            }.getJSONArray("timed").objects()
        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
    }.orEmpty()

    private fun JSONObject.isOf(person: JSONObject): Boolean = text("picture")?.let { it == person.text("portrait")?.let { address -> site.timed?.picture?.find(address)?.groupValues?.get(1) } }
        ?: (listeningPersonKey(getString("name")) == listeningPersonKey(person.getString("name")))

    private suspend fun clocks(recording: String, surah: String): TimedRecording =
        cache.catalog(checkNotNull(site.timed).clocks(recording, surah), 2 * 1024 * 1024) { timedRecording(it) }

    private suspend fun readPeople(): JSONObject = coroutineScope {
        val room = Semaphore(3)
        suspend fun page(address: String) = room.withPermit { cache.catalog(address, 2 * 1024 * 1024) { it } }
        val first = cache.catalog(site.people(1), 2 * 1024 * 1024, site.moved?.let { SiteLink(site.provider.website, it) }, list = true) { html ->
            if (site.people(html).isEmpty()) throw ToldIOException(say(R.string.source_reciters_failed))
            html
        }
        val last = site.lastPage?.eachIn(first)?.mapNotNull { it.groupValues[1].toIntOrNull() }?.maxOrNull()?.coerceAtMost(60) ?: 1
        // Every page of names is needed. A missing group only leaves out words to search by.
        val names = (2..last).map { number -> async { page(site.people(number)) } }
        val groups = site.groups.map { (address, words) -> async { try { words to site.people(page(address)).map { it.id } } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { words to emptyList() } } }
        val people = (listOf(first) + names.awaitAll()).flatMap(site::people).distinctBy { it.id }
        val words = groups.awaitAll().flatMap { (words, ids) -> ids.map { it to words } }.groupBy({ it.first }, { it.second })
        JSONObject().put("people", JSONArray(people.map { person ->
            JSONObject().put("id", person.id).put("name", person.name).apply { person.portrait?.let { put("portrait", it) }; words[person.id]?.let { put("words", it.distinct().joinToString(" ")) }
                if (person.beside.isNotEmpty()) put("beside", JSONArray(person.beside.map { JSONObject().put("id", it.id).put("kind", it.kind) })) }
        }))
    }

    override suspend fun editions(reader: ListeningReader): List<ListeningReader> {
        if (!reader.needsEditions) return listOf(reader)
        val listed = page(reader.id, null)
        // Every edition is opened, so one without a recording is not offered and what is there is counted.
        val pages = coroutineScope {
            val room = Semaphore(3)
            listed.editions.map { edition -> async {
                if (edition.id == listed.editions.first().id) listed
                else if (listed.editions.size > OPENED_AT_ONCE && site.pairs?.containsMatchIn(edition.kind) != true) null
                else room.withPermit { try { page(reader.id, edition.id) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null } }
            } }.awaitAll()
        }
        val listedEditions = listed.editions.zip(pages).flatMap { (edition, opened) ->
            fun row(set: Int, chapters: Set<String>?) = reader.copy(id = listOfNotNull(reader.id, edition.id, (set + 1).takeIf { set > 0 }).joinToString("|"),
                detail = if (set > 0) edition.kind + " · " + SECOND_RECORDING else edition.kind, searchName = reader.name, chapterIds = chapters, needsEditions = false, riwayah = narration(edition.kind))
            val pieces = row(0, emptySet()).takeIf { opened?.pieces?.isNotEmpty() == true }?.let { it.copy(id = "${reader.id}|${edition.id}|$PIECES", detail = listOf(edition.kind, say(R.string.passages_and_parts)).filter(String::isNotBlank).joinToString(" · "), isArchive = true) }
            (opened?.recordings?.mapIndexed { set, recordings -> row(set, recordings.keys) } ?: listOf(row(0, null))) + listOfNotNull(pieces)
        }.filter { it.isArchive || it.chapterIds?.isEmpty() != true }
        return timed(reader, listedEditions)
    }

    /**
     * The clocks are published for a file. Where that is the file of an edition, the edition is followed by them. A recording timed word by word
     * that the publisher takes from elsewhere is an edition of its own; one timed verse by verse is left to the publisher it comes from.
     */
    private suspend fun timed(reader: ListeningReader, editions: List<ListeningReader>): List<ListeningReader> {
        val timed = site.timed ?: return editions
        if (timed.riwayah !in reader.timedRiwayat) return editions
        val person = people().firstOrNull { it.getString("id") == reader.id } ?: return editions
        val found = timedRecordings().filter { it.isOf(person) }.mapNotNull { row ->
            try { row.getString("id") to clocks(row.getString("id"), "1") } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        }.filter { (_, first) -> first.url != null && first.verses.length() > 0 }
        val levels = found.associate { (_, first) -> first.url to first.level }
        val followed = editions.map { edition ->
            val level = if (edition.riwayah != timed.riwayah || levels.keys.none { it != null && samePublisher(site.provider.website, it) }) null
                else try { levels[recordings(edition.id)["1"]] } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
            if (level == null) edition else edition.copy(timing = level)
        }
        return followed + found.filter { (_, first) -> first.words && !samePublisher(site.provider.website, checkNotNull(first.url)) }.map { (recording, first) ->
            reader.copy(id = "${reader.id}|$TIMED$recording", detail = timed.riwayah.publishedName, searchName = reader.name, needsEditions = false, riwayah = timed.riwayah, timing = first.level)
        }
    }

    override suspend fun archivePage(reader: ListeningReader, cursor: String?): ListeningArchivePage? =
        if (!reader.isArchive || !reader.id.endsWith("|$PIECES")) null
        else ListeningArchivePage(pieces(reader.id).map { ListeningTrack(ListeningTrackId(id, reader.id, PIECE + it.id), it.title, reader.name, reader.detail, name, reader.portraitUrl, reader.personKey) })

    private suspend fun pieces(readerId: String): List<DescribedPiece> = readerId.split('|').let { (person, edition) ->
        val main = page(person, null)
        (if (edition == main.editions.firstOrNull()?.id) main else page(person, edition)).pieces
    }

    override suspend fun synchronizedVerses(track: ListeningTrackId, recordingUrl: String): List<ListeningVerseTiming> {
        val timed = site.timed ?: return emptyList()
        val surah = track.chapterId.chapterOrdinal() ?: return emptyList()
        if (track.ayahs != null || riwayah(track) != timed.riwayah) return emptyList()
        val own = track.readerId.substringAfter('|', "").takeIf { it.startsWith(TIMED) }?.removePrefix(TIMED)
        val asked = if (own != null) listOf(own) else people().firstOrNull { it.getString("id") == track.readerId.substringBefore('|') }
            ?.let { person -> timedRecordings().filter { it.isOf(person) }.map { it.getString("id") } }.orEmpty()
        var failure: Exception? = null
        for (recording in asked) {
            val published = try { clocks(recording, track.chapterId) } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { failure = error; continue }
            if (published.url == recordingUrl) return withContext(Dispatchers.Default) {
                parseListeningVerseTimings(surah, published.verses, { it.optInt("verse", -1) }, "start", "end", includesWords = published.words, riwayah = timed.riwayah).map { it.copy(riwayah = timed.riwayah) }
            }
        }
        failure?.let { throw it }
        return emptyList()
    }

    override suspend fun availableChapterIds(readerId: String): Set<String> =
        if (readerId.substringAfter('|', "").startsWith(TIMED)) (1..114).chapterIds() else recordings(readerId).keys

    override suspend fun recording(track: ListeningTrackId): Uri {
        require(track.sourceId == id)
        if (track.isLesson) return Uri.parse(checkNotNull(lessons).sound(track))
        if (track.chapterId.startsWith(PIECE)) return Uri.parse(pieces(track.readerId).firstOrNull { it.id == track.chapterId.removePrefix(PIECE) }?.url ?: throw ToldIOException(say(R.string.source_address_failed)))
        track.readerId.substringAfter('|', "").takeIf { it.startsWith(TIMED) }?.let { recording ->
            return Uri.parse(clocks(recording.removePrefix(TIMED), track.chapterId).url ?: throw ToldIOException(say(R.string.surah_not_at_source)))
        }
        val listed = recordings(track.readerId)[track.chapterId] ?: throw ToldIOException(say(R.string.surah_not_at_source))
        if (site.recording.onItsPage == null) return Uri.parse(listed)
        val page = listeningResponse(listed, 1024 * 1024)
        return Uri.parse(withContext(Dispatchers.Default) { site.recordingOn(page, track.chapterId) } ?: throw ToldIOException(say(R.string.source_address_failed)))
    }

    override suspend fun riwayah(track: ListeningTrackId): Riwayah? {
        if (track.isLesson) return null
        if (site.edition == null) return catalog().readers.firstOrNull { it.id == track.readerId }?.riwayah
        val (person, edition) = track.readerId.split('|').let { it[0] to it.getOrNull(1) }
        if (edition?.startsWith(TIMED) == true) return site.timed?.riwayah
        return page(person, null).editions.firstOrNull { it.id == edition }?.kind?.let(::narration)
    }

    private fun narration(kind: String): Riwayah? = kind.split(" · ").let { pieces -> Riwayah.entries.singleOrNull { it.publishedName in pieces } }

    private suspend fun recordings(readerId: String): Map<String, String> {
        val parts = readerId.split('|')
        val main = page(parts[0], null)
        val edition = parts.getOrNull(1)
        val opened = if (edition == null || edition == main.editions.firstOrNull()?.id) main else page(parts[0], edition)
        return opened.recordings.getOrNull((parts.getOrNull(2)?.toIntOrNull() ?: 1) - 1).orEmpty()
    }

    private suspend fun page(person: String, edition: String?): Page {
        val window = cache.publisherWindow()
        val key = "$person|${edition.orEmpty()}"
        pages[key]?.takeIf { it.window == window }?.let { return it }
        return cache.catalog(site.recordings(person, edition), 3 * 1024 * 1024) { html -> Page(window, site.editions(html), site.recordings(html), site.pieces(html)) }.also { pages[key] = it }
    }

    companion object {
        const val SECOND_RECORDING = "التسجيل الثاني"
        private const val TIMED = "@"
        private const val PIECES = "pieces"
        private const val PIECE = "piece-"
        private const val OPENED_AT_ONCE = 6
        private const val NAMES_KEPT_MS = 7 * 24 * 60 * 60_000L
    }
}

/** What a publisher answers for one surah of a timed recording. [verses] holds a row for each verse; verse 0 is what is said before the first. */
internal class TimedRecording(val url: String?, val words: Boolean, val verses: JSONArray) {
    val level: ReaderTiming get() = if (words) ReaderTiming.WORD else ReaderTiming.AYAH
}

/** An answer that is no record, such as the page a missing surah leads to, times nothing. */
internal fun timedRecording(answer: String): TimedRecording {
    val json = try { JSONObject(answer) } catch (_: org.json.JSONException) { return TimedRecording(null, false, JSONArray()) }
    val rows = JSONArray()
    fun add(verse: Int, row: JSONArray?) { if (row != null) rows.put(JSONObject().put("verse", verse).put("start", row.opt(0)).put("end", row.opt(1)).put("segments", row.opt(2))) }
    when (val published = json.opt("timings")) {
        is JSONObject -> published.keys().asSequence().mapNotNull(String::toIntOrNull).sorted().forEach { add(it, published.optJSONArray("$it")) }
        // Counted from nothing without a gap, the verses come as a list and their numbers are their places in it.
        is JSONArray -> for (verse in 0 until published.length()) add(verse, published.optJSONArray(verse))
    }
    return TimedRecording(json.text("url")?.let(::httpsListeningUrl), json.optBoolean("words"), rows)
}

private val aside = Regex("\\s*\\([^)]*\\)")
internal fun TimedRecordings.named(html: String): List<JSONObject> = each.each.eachIn(html).mapNotNull { block ->
    val id = each.id.find(block.value)?.groupValues?.get(1) ?: return@mapNotNull null
    val name = each.name.find(block.value)?.groupValues?.get(1)?.let(::plain)?.replace(aside, "")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
    JSONObject().put("id", id).put("name", name).apply { each.more?.find(block.value)?.groupValues?.get(1)?.let { put("picture", it) } }
}.distinctBy { it.getString("id") }.toList()

internal fun latinName(id: String): String = id.split('-').filter(String::isNotEmpty).joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }.replace(Regex("(?<= )(Al|As|Ad|Ar|Az|Ash) (?=\\p{Lu})"), "$1-")

private val tags = Regex("<[^>]+>")
private val gaps = Regex("\\s+")
internal fun plain(html: String) = html.replace(tags, " ").unescaped().replace(gaps, " ").trim()
internal fun String.unescaped() = replace("&quot;", "\"").replace("&#34;", "\"").replace("&#39;", "'").replace("&#x27;", "'").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
/** Words of respect around a name, without which it is the same name other publishers write. */
private val titles = Regex("^(?:الشيخ|القارئ)\\s+|\\s+(?:رحمه الله|حفظه الله)$")
private fun PublisherDescription.address(raw: String, elsewhere: Regex? = null): String? =
    runCatching { URI(provider.website).resolve(raw.replace("\\/", "/")).toString() }.getOrNull()?.let(::httpsListeningUrl)?.takeIf { samePublisher(provider.website, it) || elsewhere?.matches(URI(it).host.orEmpty()) == true }

internal fun PublisherDescription.people(html: String): List<DescribedPerson> = person.each.eachIn(html).mapNotNull { block ->
    val inside = block.value
    val id = person.id.find(inside)?.groupValues?.get(1) ?: return@mapNotNull null
    val name = person.name.find(inside)?.groupValues?.get(1)?.let(::plain)?.replace(titles, "")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
    DescribedPerson(id, name, person.more?.find(inside)?.groupValues?.get(1)?.let { address(it) }, beside?.let { named(it, inside) }.orEmpty())
}.toList()

/** A narration and a way of reciting are written side by side. Each piece is said as the app says it. A note stays as published, without the kind it repeats. */
private fun PublisherDescription.kind(name: String, note: String): String {
    val pieces = plain(name).split('،').map(String::trim)
    val said = plain(note).let { text -> pieces.fold(text) { rest, piece -> rest.replaceFirst(Regex("^(?:المصحف\\s+)?(?:ال)?${Regex.escape(piece)}\\s*(?=[\\[–—:-])"), "") } }
        .trim(' ', '–', '—', '-', ':').let { if (it.startsWith('[') && it.endsWith(']')) it.substring(1, it.length - 1).trim() else it }
    return recitationKind((pieces.map { words[it] ?: it } + said).filter(String::isNotBlank).joinToString(" · "))
}

private fun PublisherDescription.named(list: Repeated, html: String): List<DescribedEdition> = list.each.eachIn(html).mapNotNull { block ->
    val id = list.id.find(block.value)?.groupValues?.get(1) ?: return@mapNotNull null
    val name = list.name.find(block.value)?.groupValues?.get(1) ?: return@mapNotNull null
    DescribedEdition(id, kind(name, list.more?.find(block.value)?.groupValues?.get(1).orEmpty()))
}.distinctBy { it.id }.toList()

internal fun PublisherDescription.editions(html: String): List<DescribedEdition> = edition?.let { named(it, html) }.orEmpty()
    .ifEmpty { listOf(DescribedEdition(MAIN_EDITION, onlyEdition?.find(html)?.groupValues?.get(1)?.let { kind(it, "") }.orEmpty())) }
internal const val MAIN_EDITION = "quran"

/** Files by surah, or the pages that hold them. A surah recorded twice opens a second set. A title and a number that disagree are left out, not guessed. */
internal fun PublisherDescription.recordings(html: String): List<Map<String, String>> {
    val sets = mutableListOf<LinkedHashMap<String, String>>()
    for (row in rows(html)) {
        val chapter = row.chapter ?: continue
        val url = row.url
        (sets.firstOrNull { chapter !in it } ?: linkedMapOf<String, String>().also(sets::add))[chapter] = url
    }
    return sets
}

private class DescribedRow(val url: String, val title: String?, val chapter: String?)
private fun PublisherDescription.rows(html: String): List<DescribedRow> = recording.each.eachIn(html).mapNotNull { match ->
    val row = match.value.unescaped()
    val url = recording.file.find(row)?.groupValues?.get(1)?.let { address(it, filesElsewhere.takeIf { recording.onItsPage == null }) } ?: return@mapNotNull null
    val numbered = recording.number.find(row)?.groupValues?.get(1)?.trimStart('0')?.chapterOrdinal()
    val title = recording.title.find(row)?.groupValues?.get(1)?.let(::plain)
    DescribedRow(url, title, (title?.let(::surahNamed) ?: numbered)?.takeIf { numbered == null || it == numbered }?.toString())
}.distinctBy { it.url }.toList()

/** Rows that are no whole surah, under their own titles. A list that leads to pages has none, for its files are not known yet. */
internal fun PublisherDescription.pieces(html: String): List<DescribedPiece> = if (recording.onItsPage != null) emptyList() else rows(html).mapNotNull { row ->
    if (row.chapter != null || row.title.isNullOrBlank()) null else DescribedPiece(row.url.substringAfterLast('/').substringBeforeLast('.'), row.title, row.url)
}.distinctBy { it.id }

private val fileNumber = Regex("""(?:^|[^0-9])(\d{1,3})\.mp3$""", RegexOption.IGNORE_CASE)

/** The one file a surah's own page plays. A file numbered for another surah is never offered as this one. */
internal fun PublisherDescription.recordingOn(page: String, chapterId: String): String? = recording.onItsPage?.eachIn(page).orEmpty().mapNotNull { address(it.groupValues[1].unescaped(), filesElsewhere) }
    .filter { url -> fileNumber.find(url.substringAfterLast('/'))?.groupValues?.get(1)?.toInt().let { it == null || it.toString() == chapterId } }.distinct().singleOrNull() ?: recordingNamedOn(page, chapterId)?.let { address(it, filesElsewhere) }

internal fun surahNamed(title: String): Int? = (1..114).filter { MushafStructure.arabicSurahName(it) == title }.singleOrNull() ?: (1..114).filter { matchesSurah(it, title) }.singleOrNull()
