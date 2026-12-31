package com.ruttilat.studio.ui.listening

import android.content.Context
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.chapterRiwayah
import com.ruttilat.studio.data.publisherStatus
import com.ruttilat.studio.data.readPublisherBytes
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.withPublisherResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

/**
 * Midad keeps every recitation in a collection: a Mushaf, or the prayers of one Ramadan. Its pages answer with their content alone when they are asked
 * the way the site itself asks for them.
 */
internal class MidadListeningSource(context: Context, private val cache: PublicAssetCache) : ShelfListeningSource(provider) {
    private val application = context.applicationContext
    @Volatile private var version: String? = null

    private suspend fun page(url: String, keepMs: Long = KEEP_MS): JSONObject = cache.rememberJson("$url#data", keepMs = keepMs, validate = { it.getJSONObject("data") }) {
        val wanted = suspend {
            withPublisherResponse(url, readTimeoutMs = 15_000, configure = {
                setRequestProperty("X-Inertia", "true"); setRequestProperty("X-Requested-With", "XMLHttpRequest"); setRequestProperty("Accept", "application/json")
                version?.let { setRequestProperty("X-Inertia-Version", it) }
            }) { connection, status ->
                // The site answers so when it was renewed since: its new number comes with the refusal.
                if (status == 409) { version = connection.getHeaderField("X-Inertia-Version"); null }
                else if (status != 200) throw connection.publisherStatus(status)
                else JSONObject(connection.readPublisherBytes(8 * 1024 * 1024).toString(Charsets.UTF_8)).also { version = it.optString("version").ifBlank { version } }
            }
        }
        val answer = wanted() ?: wanted() ?: throw com.ruttilat.studio.data.ToldIOException(say(R.string.source_could_not_reached, 409))
        JSONObject().put("data", kept(answer.getJSONObject("props").getJSONObject("data")))
    }

    /** Pages also carry menus and lives of the reciters, which nothing here reads. */
    private fun kept(data: JSONObject) = JSONObject().apply { listOf("collections", "collection", "entries", "mushafs").forEach { key -> data.optJSONObject(key)?.let { put(key, it) } } }

    override suspend fun people(): List<ShelfPerson> {
        val known = names(application, "midad.txt").map { (id, name) -> ShelfPerson(id, name, page = "$HOME/scholar/$id") }
        val ids = known.mapTo(HashSet()) { it.id }
        // Whoever was added since stands with the newest collections.
        return known + newest().flatMap { it.scholars }.filter { it.first !in ids }.distinctBy { it.first }.map { (id, name) -> ShelfPerson(id, name, page = "$HOME/scholar/$id") }
    }

    override suspend fun shelves() = listOf(ShelfPerson(NEWEST, say(R.string.newest_mushafs), page = "$HOME/recitations"))

    private class Collection(json: JSONObject) {
        val id = json.getInt("id")
        val name: String = json.getString("name").trim()
        val count = json.optInt("entry_count")
        val whole = json.optBoolean("is_complete") && count == 114
        val scholars = json.optJSONArray("scholars")?.objects().orEmpty().map { it.getInt("id").toString() to it.getString("name").trim() }
        private val narration = json.label("narration")?.let { said -> narrations[said] ?: said }
        private val type = json.label("mushaf_type")
        val riwayah = chapterRiwayah(narration)
        private val words = RecordingWords(name)
        private val fromPrayer = "قراءة صلاة" in name
        val prayer = type == PRAYER || words.prayer != null || fromPrayer
        /** The publisher's own fields first, then what only the name of the collection tells: a year, or whose edition it is. */
        val kind: String = listOfNotNull(if (type == PRAYER) "تراويح" else types[type] ?: type, narration, words.prayer.takeIf { type != PRAYER }, "من الصلاة".takeIf { fromPrayer && type != PRAYER && words.prayer == null }, words.year?.toString()).plus(rest()).distinct().joinToString(" · ")
        private fun rest() = name.split(" - ", " – ").drop(1).map { it.trim().trim('-', '–').trim() }.filter { piece ->
            piece.isNotBlank() && plainTitle(piece).let { plain -> narration == null || plainTitle(narration).split(' ').take(2).none { it.length > 2 && it in plain } } && RecordingWords(piece).kind.isEmpty() && piece !in types.keys && piece !in types.values
        }.filterNot { "صلاة" in it }

        private companion object {
            const val PRAYER = "من صلاة التراويح"
            val types = mapOf("مرتًل" to "مرتل", "مرتل" to "مرتل", "مصحف معلم" to "معلّم", "مجود" to "مجود", "مصحوب بالترجمة" to "تلاوة مع ترجمة صوتية")
            /** Its words for a narration, as the other publishers write them. */
            val narrations = mapOf("أبي الحارث عن الكسائي" to "أبو الحارث عن الكسائي", "رويس عن يعقوب الحضرمي" to "رويس عن يعقوب", "روح عن يعقوب الحضرمي" to "روح عن يعقوب",
                "إسحاق الوراق عن خلف البزار" to "إسحاق عن خلف العاشر", "إدريس الحداد عن خلف البزار" to "إدريس عن خلف العاشر", "البزي و قنبل عن ابن كثير" to "البزي وقنبل عن ابن كثير",
                "يعقوب الحضرمي روايتي رويس وروح" to "قراءة يعقوب الحضرمي بروايتي رويس وروح", "رويس وروح عن يعقوب" to "قراءة يعقوب الحضرمي بروايتي رويس وروح", "ورش عن نافع من طريق الازرق" to "ورش عن نافع من طريق الأزرق")
            fun JSONObject.label(key: String) = (optJSONObject(key)?.optString("label") ?: opt(key) as? String)?.trim()?.ifBlank { null }
        }
    }

    private suspend fun newest(): List<Collection> = try {
        listOf(1, 2).flatMap { page("$HOME/recitations/new/collections?page=$it", FRESH_MS).getJSONObject("data").getJSONObject("mushafs").getJSONArray("data").objects().map(::Collection) }
    } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { emptyList() }

    private suspend fun collections(person: String): List<Collection> = coroutineScope {
        fun url(page: Int) = "$HOME/recitations/scholar/$person/m/collections?page=$page"
        val first = page(url(1)).getJSONObject("data").getJSONObject("collections")
        val last = first.optJSONObject("meta")?.optInt("last_page", 1) ?: 1
        val more = (2..last.coerceAtMost(12)).map { async { page(url(it)).getJSONObject("data").getJSONObject("collections") } }.awaitAll()
        (listOf(first) + more).flatMap { it.getJSONArray("data").objects().map(::Collection) }.filter { it.count > 0 }
    }

    override suspend fun sets(person: String): List<ShelfSet> = coroutineScope {
        if (person == NEWEST) return@coroutineScope newest().map { ShelfSet("${it.id}", "${it.scholars.firstOrNull()?.second ?: it.name} · ${it.kind}", if (it.prayer) EditionGroup.PRAYERS else EditionGroup.MUSHAFS, it.riwayah, "$HOME/collection/${it.id}", it.scholars.firstOrNull()?.second) }
        val together = Semaphore(5)
        collections(person).map { collection ->
            async {
                val group = if (collection.prayer) EditionGroup.PRAYERS else EditionGroup.MUSHAFS
                fun set(id: String, kind: String, surahs: Set<Int>?) = ShelfSet(id, kind, group, collection.riwayah, "$HOME/collection/${collection.id}", surahs = surahs)
                if (collection.whole) return@async listOf(set("${collection.id}", collection.kind, (1..114).toSet()))
                val inside = together.withPermit { recorded(collection.id) }
                val surahs = inside.mapNotNull { it.surah }.toSet()
                listOfNotNull(set("${collection.id}", collection.kind, surahs).takeIf { surahs.isNotEmpty() },
                    set("${collection.id}$PIECES", "${collection.kind} · ${say(R.string.parts_of_surahs)}", null).takeIf { inside.any { it.surah == null } })
            }
        }.awaitAll().flatten()
    }

    private suspend fun recorded(collection: Int): List<ShelfSound> = page("$HOME/collection/$collection").getJSONObject("data").getJSONObject("entries").getJSONArray("data").objects().mapNotNull { entry ->
        val files = entry.optJSONArray("resources")?.objects().orEmpty().filter { it.optString("type") == "audio" }.mapNotNull { it.optString("path").takeIf { path -> path.startsWith("https://") } }
        // A surah has its own number. What is only a part of one has the number after the hundred and fourteenth.
        val surah = entry.optJSONArray("chapters")?.objects().orEmpty().singleOrNull()?.optString("id")?.toIntOrNull()?.takeIf { it in 1..114 }
        if (files.isEmpty()) null else ShelfSound(entry.getInt("id").toString(), entry.getString("title").trim(), surah, addresses = files)
    }.numberedOnce()

    override suspend fun sounds(person: String, set: String, cursor: String?): ShelfSounds {
        val all = recorded(set.removeSuffix(PIECES).toInt())
        return ShelfSounds(if (person == NEWEST) all else all.filter { (it.surah == null) == set.endsWith(PIECES) })
    }

    override suspend fun addresses(person: String, set: String, key: String): List<String> = recorded(set.removeSuffix(PIECES).toInt()).firstOrNull { it.key == key }?.addresses.orEmpty()

    companion object {
        private const val HOME = "https://midad.com"
        private const val PIECES = "~"
        private const val NEWEST = "newest"
        /** The addresses of its files stay open for a week, so a list is asked again well before that. */
        private const val KEEP_MS = 24 * 60 * 60_000L
        private const val FRESH_MS = 6 * 60 * 60_000L
        val provider = ListeningProvider("midad.com", "Midad.com", "https://midad.com/recitations", "مد", "https://midad.com/apple-touch-icon.png", ListeningSourceStatus.AUDIO_ONLY)
    }
}
