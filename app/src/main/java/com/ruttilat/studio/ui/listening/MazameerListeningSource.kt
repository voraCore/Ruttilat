package com.ruttilat.studio.ui.listening

import android.content.Context
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.eachIn
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.say
import java.net.URLDecoder
import androidx.core.text.HtmlCompat
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * The corner of Mazameer where Mushafs are gathered, thread after thread. The list that comes with the app says who recites in each thread and where its
 * recordings are kept, so nothing has to be searched for in the forum. Threads opened since are read from the forum itself.
 */
internal class MazameerListeningSource(context: Context, private val cache: PublicAssetCache) : ShelfListeningSource(provider) {
    private val application = context.applicationContext
    private val items = ArchiveItems(cache)

    /** One line of the list: a place where a thread's recordings are kept. [alone] is a place that holds one recording, and an empty [item] names what the single ones of its thread are together. */
    private class Kept(val thread: String, val person: String, val title: String, val item: String, val surahs: Set<Int>?, val alone: Boolean)
    @Volatile private var kept: Map<String, List<Kept>>? = null
    /** Places that many threads lead to, because those who write there sign with them. They say nothing about the reciter of a thread. */
    @Volatile private var signedWith: Set<String> = emptySet()

    private suspend fun all(): Map<String, List<Kept>> = kept ?: names(application, "mazameer.txt").also { rows -> signedWith = rows.filter { it.size > 3 && it[0] == "-" }.map { it[3] }.toSet() }.mapNotNull { row ->
        if (row.size < 5 || row[0] == "-") null else Kept(row[0], row[1].ifBlank { TOGETHER }, row[2], row[3], when (val said = row[4].removePrefix(".")) {
            "" -> null
            "all" -> whole
            else -> said.split(',').flatMap { part -> val ends = part.split('-').map(String::toInt); ends.first()..ends.last() }.toSet()
        }, row[4].startsWith("."))
    }.groupBy { it.person }.also { kept = it }

    override suspend fun people() = (all().keys - TOGETHER).map { ShelfPerson(it, it) }
    override suspend fun shelves() = listOf(ShelfPerson(NEWEST, say(R.string.newest_mushafs), page = CORNER), ShelfPerson(TOGETHER, say(R.string.mushafs_by_several_reciters), page = CORNER))

    override suspend fun sets(person: String): List<ShelfSet> {
        if (person == NEWEST) return threads().map { (thread, title) -> ShelfSet("n$thread", title, EditionGroup.MUSHAFS, page = "$HOME/threads/$thread/") }
        val lines = all()[person].orEmpty()
        val gathered = lines.filter { it.item.isEmpty() }.map { it.thread }.toSet()
        // Whole Mushafs come first, then what has most of the surahs, then the lists, and last the Mushafs that are divided otherwise than by surah.
        return lines.filterNot { it.alone && it.thread in gathered }.sortedBy { kept -> kept.surahs?.let { 114 - it.size } ?: if (kept.item.isEmpty()) 114 else if (RecordingWords(kept.title).division == null) 200 else 300 }.map { kept ->
            val words = RecordingWords(kept.title)
            val kind = words.kind.ifEmpty { null }
            ShelfSet("${kept.thread}.${kept.item}", if (person == TOGETHER || kind == null) tidyTitle(kept.title, NameInTitles(listOf(person))) else kind,
                if (words.prayer != null) EditionGroup.PRAYERS else EditionGroup.MUSHAFS, words.riwayah, "$HOME/threads/${kept.thread}/", surahs = if (kept.item.isEmpty()) singles(lines, kept.thread).takeIf { all -> all.all { it.surah != null } }?.mapNotNull { it.surah }?.toSet() else kept.surahs)
        }
    }

    /** The recordings of a thread that are each kept in a place of its own. What each one is comes from the list, so nothing is asked before it is played. */
    private fun singles(lines: List<Kept>, thread: String): List<ShelfSound> {
        val of = lines.filter { it.thread == thread && it.alone }
        val once = of.mapNotNull { it.surahs?.singleOrNull() }.groupingBy { it }.eachCount().filterValues { it == 1 }.keys
        val name = NameInTitles(listOf(of.firstOrNull()?.person.orEmpty()))
        return of.map { kept -> kept.surahs?.singleOrNull().let { surah -> ShelfSound(kept.item, surah?.let(MushafStructure::arabicSurahName) ?: tidyTitle(kept.title, name), surah?.takeIf { it in once }) } }
            .sortedBy { it.surah ?: 115 }.numberedOnce()
    }

    private suspend fun page(url: String, keepMs: Long, read: (String) -> JSONObject) = cache.asked(url, keepMs, 4 * 1024 * 1024, { it.getJSONArray("rows") }, read).getJSONArray("rows")

    private suspend fun threads(): List<Pair<String, String>> = page("$CORNER?order=post_date&direction=desc", 3 * 60 * 60_000L) { html ->
        val rows = JSONArray()
        for (match in thread.eachIn(html.substringAfter(NOT_PINNED))) rows.put(JSONArray(listOf(match.groupValues[1], HtmlCompat.fromHtml(match.groupValues[2], 0).toString().trim())))
        if (rows.length() == 0) throw ToldIOException(say(R.string.source_incomplete))
        JSONObject().put("rows", rows)
    }.let { rows -> (0 until rows.length()).map { rows.getJSONArray(it).let { row -> row.getString(0) to row.getString(1) } } }

    /** Where a thread's recordings are, by its first post. Those who answer it often add recordings of other people. Links pass through the forum on their way out. */
    private suspend fun leadsTo(threadId: String): List<String> = page("$HOME/threads/$threadId/", 24 * 60 * 60_000L) { html ->
        val found = LinkedHashSet<String>()
        for (match in link.eachIn(signature.replace(html.substringAfter(POST).substringBefore(POST), ""))) {
            val address = match.groupValues[1].replace("&amp;", "&").let { if ("proxy.php?link=" in it) URLDecoder.decode(it.substringAfter("proxy.php?link=").substringBefore('&'), "UTF-8") else it }
            archived.find(address)?.groupValues?.get(1)?.let { found += URLDecoder.decode(it, "UTF-8") }
        }
        JSONObject().put("rows", JSONArray(found.toList()))
    }.let { rows -> all(); (0 until rows.length()).map(rows::getString).filterNot { it in signedWith } }

    override suspend fun sounds(person: String, set: String, cursor: String?): ShelfSounds {
        val name = NameInTitles(listOf(person))
        if (!set.startsWith("n")) {
            val kept = all()[person].orEmpty().firstOrNull { "${it.thread}.${it.item}" == set } ?: throw ToldIOException(say(R.string.source_no_longer_has_saved_part))
            if (kept.item.isEmpty()) return ShelfSounds(singles(all()[person].orEmpty(), kept.thread))
            if (kept.alone && kept.surahs != null) return ShelfSounds(kept.surahs.map { ShelfSound(kept.item, MushafStructure.arabicSurahName(it), it) })
            return ShelfSounds(items.inside(kept.item, kept.title, name).let { inside -> if (kept.surahs == null) inside.map { ShelfSound(it.key, it.title, null, it.detail, it.addresses) } else inside })
        }
        val places = leadsTo(set.drop(1))
        if (places.isEmpty()) throw ToldIOException(say(R.string.thread_has_no_sound_here))
        val at = cursor?.toInt() ?: 0
        val sounds = try { items.inside(places[at], name = null) } catch (cancel: CancellationException) { throw cancel } catch (failure: Exception) { if (places.size == 1) throw failure; emptyList() }
        return ShelfSounds(if (places.size == 1) sounds else sounds.map { ShelfSound(it.key, it.title, null, it.detail, it.addresses) }, (at + 1).takeIf { it < places.size }?.toString())
    }

    override suspend fun addresses(person: String, set: String, key: String): List<String> = items.addresses(key)

    companion object {
        private const val HOME = "https://mazameer.com/vb"
        private const val CORNER = "$HOME/forums/42/"
        private const val NEWEST = "newest"
        private const val TOGETHER = "together"
        private val whole = (1..114).toSet()
        private val thread = Regex("""<a href="/vb/threads/(\d+)/"[^>]*data-tp-primary="on"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
        private val signature = Regex("""<aside class="message-signature.*?</aside>""", RegexOption.DOT_MATCHES_ALL)
        private const val POST = "<article class=\"message "
        private const val NOT_PINNED = "structItemContainer-group js-threadList"
        private val link = Regex("""(?:href|src)="((?:https?://|/vb/proxy)[^"]+)"""")
        private val archived = Regex("""archive\.org/(?:details|download|compress|embed|stream|\d+/items)/([^/?#"]+)""")
        val provider = ListeningProvider("mazameer.com", "Mazameer.com", "https://mazameer.com/vb/forums/42/", "مز", "https://mazameer.com/vb/data/assets/logo/192.png", ListeningSourceStatus.AUDIO_ONLY)
    }
}
