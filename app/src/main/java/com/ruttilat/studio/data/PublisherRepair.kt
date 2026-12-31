package com.ruttilat.studio.data

import com.ruttilat.studio.R
import java.io.File
import java.net.URI
import java.net.UnknownHostException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import org.json.JSONObject

/** Read what is already on the device. No request leaves while this is in the context, so a list can appear at once. */
internal class StoredOnly : AbstractCoroutineContextElement(StoredOnly) {
    companion object Key : CoroutineContext.Key<StoredOnly>
}

/** How a list can be found again from the publisher's own [home] page when its address changes. */
internal class SiteLink(val home: String, val link: Regex)

/** Addresses the publishers themselves serve. The second answers when the first one stops. */
private val servedAlso = listOf(
    "https://www.mp3quran.net/api/" to "https://mp3quran.net/api/",
    "https://quranicaudio.com/" to "https://www.quranicaudio.com/",
    "https://everyayah.com/data/" to "https://www.everyayah.com/data/",
    "https://www.tvquran.com/" to "https://tvquran.com/",
    "https://surahquran.com/" to "https://www.surahquran.com/",
    "https://surahquran.com/Download-Quran-mp3.html" to "https://surahquran.com/quran-mp3-ar.html",
    "https://api.alquran.cloud/v1/edition/format/audio" to "https://api.alquran.cloud/v1/edition?format=audio",
    "https://way2quran.com/" to "https://www.way2quran.com/",
    "https://data.qurancentral.com/" to "https://qurancentral.com/",
    "https://api.quran.com/api/" to "https://api.qurancdn.com/api/",
    "https://verses.quran.foundation/fonts/" to "https://verses.quran.com/fonts/",
)

/** Moves announced on Ruttilat's own site. It is asked only after a publisher stops answering at every address known here. */
private const val ANNOUNCED_MOVES = "https://ruttilat.pages.dev/sources.json"
private val sharedHosts = setOf("github.io", "pages.dev", "netlify.app", "vercel.app", "web.app", "blogspot.com")

/** A move stays with its publisher: neither a page nor an announcement can send a request to someone else. */
internal fun samePublisher(first: String, second: String): Boolean {
    val hosts = listOf(first, second).map { publisherHttpsUri(it)?.host?.lowercase() ?: return false }
    if (hosts[0] == hosts[1]) return true
    val domains = hosts.map { it.split('.').takeLast(2).joinToString(".") }
    return domains[0] == domains[1] && domains[0] !in sharedHosts
}

/** Remembers where a publisher was found, so the next question goes straight there. */
internal class PublisherAddresses(private val file: File) {
    private val moved: LinkedHashMap<String, String> by lazy {
        LinkedHashMap<String, String>().apply {
            runCatching { JSONObject(file.readText()) }.getOrNull()?.let { saved -> saved.keys().forEach { put(it, saved.getString(it)) } }
        }
    }

    @Synchronized fun candidates(url: String): List<String> {
        fun apply(rules: Iterable<Pair<String, String>>) = rules.filter { url.startsWith(it.first) }.sortedByDescending { it.first.length }.map { (from, to) -> to + url.removePrefix(from) }
        return (apply(moved.toList()) + url + apply(servedAlso)).distinct()
    }

    @Synchronized fun learn(url: String, address: String) {
        val (from, to) = servedAlso.firstOrNull { (from, to) -> url.startsWith(from) && address == to + url.removePrefix(from) } ?: (url to address)
        if (moved[from] == to) return
        moved[from] = to
        while (moved.size > 64) moved.remove(moved.keys.first())
        save()
    }

    @Synchronized fun forget(url: String) { if (moved.keys.removeAll { url.startsWith(it) }) save() }

    private fun save() {
        runCatching {
            file.parentFile?.mkdirs()
            val next = File(file.path + ".tmp")
            next.writeText(JSONObject(moved as Map<*, *>).toString())
            if (!next.renameTo(file)) { file.delete(); next.renameTo(file) }
        }
    }
}

/**
 * Asks for a publisher's document and finds it again when it has moved: the address that worked last, the known ones,
 * a link on the publisher's own site, then an announced move. [ask] must reject a page that is not the document.
 */
internal suspend fun <T : Any> PublicAssetCache.repaired(url: String, site: SiteLink? = null, ask: suspend (String) -> T): T {
    val asked = mutableSetOf<String>()
    var failure: Exception? = null
    suspend fun attempt(address: String): T? {
        if (!asked.add(address)) return null
        return try {
            ask(address).also { if (address == url) addresses.forget(url) else addresses.learn(url, address) }
        } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) {
            if (failure == null || address == url) failure = error
            null
        }
    }
    for (address in addresses.candidates(url)) attempt(address)?.let { return it }
    val reason = checkNotNull(failure)
    if (isOnline() && reason !is UnknownHostException) {
        if (site != null) for (address in linkedFrom(site, url)) attempt(address)?.let { return it }
        for (address in announcedMoves(url)) attempt(address)?.let { return it }
    }
    throw reason
}

private val pageLink = Regex("""<a\b[^>]*\bhref\s*=\s*["']([^"'<>\s]+)["']""", RegexOption.IGNORE_CASE)

internal fun siteLinks(page: String, site: SiteLink): List<String> = pageLink.eachIn(page).mapNotNull { anchor ->
    val href = anchor.groupValues[1].replace("&amp;", "&")
    runCatching { URI(site.home).resolve(href).toString() }.getOrNull()?.takeIf { site.link.containsMatchIn(it) && samePublisher(site.home, it) }
}.map { it.substringBefore('#') }.distinct().take(4).toList()

private suspend fun PublicAssetCache.linkedFrom(site: SiteLink, url: String): List<String> = quietly {
    get(site.home, PublicAsset.CATALOG, 2 * 1024 * 1024) { it.toString(Charsets.UTF_8) }.let { siteLinks(it, site) }.filter { it != url }
}.orEmpty()

internal fun announcedMoves(json: JSONObject, url: String): List<String> {
    val rows = json.getJSONArray("moved")
    return (0 until rows.length()).mapNotNull { index ->
        val row = rows.optJSONObject(index) ?: return@mapNotNull null
        val from = row.optString("from").takeIf { it.isNotBlank() && url.startsWith(it) } ?: return@mapNotNull null
        (row.optString("to") + url.removePrefix(from)).takeIf { samePublisher(url, it) }
    }
}

private suspend fun PublicAssetCache.announcedMoves(url: String): List<String> = quietly {
    announcedMoves(get(ANNOUNCED_MOVES, PublicAsset.CATALOG, 64 * 1024) { JSONObject(it.toString(Charsets.UTF_8)).apply { getJSONArray("moved") } }, url)
}.orEmpty()

private suspend fun <T> quietly(ask: suspend () -> T): T? = try { ask() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }

internal suspend fun requireNetworkAllowed() {
    if (currentCoroutineContext()[StoredOnly] != null) throw ToldIOException(say(R.string.not_saved_device_yet))
}

/** One match on a publisher's page. */
internal class PageMatch(val range: IntRange, val groupValues: List<String>) { val value: String get() = groupValues[0] }

/** Matches in order with a single matcher. `findAll` copies the whole page again for every match, which takes minutes on a long list. */
internal fun Regex.eachIn(page: CharSequence, from: Int = 0): Sequence<PageMatch> = sequence {
    val matcher = toPattern().matcher(page)
    var found = matcher.find(from)
    while (found) {
        yield(PageMatch(matcher.start() until matcher.end(), List(matcher.groupCount() + 1) { matcher.group(it).orEmpty() }))
        found = matcher.find()
    }
}
