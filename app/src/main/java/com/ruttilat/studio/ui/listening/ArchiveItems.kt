package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.ZipInPlace
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.say
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/** Something kept at the Internet Archive: one recording, or hundreds of them together. */
internal class ArchiveItem(val id: String, val title: String, val files: Int, val film: Boolean) {
    val words by lazy { RecordingWords(title) }
}

/** What is asked of archive.org, for every source whose recordings are kept there. */
internal class ArchiveItems(private val cache: PublicAssetCache) {
    class Answer(val items: List<ArchiveItem>, val total: Int)

    /** Items that answer to [query], the most heard first unless another [order] is wanted. */
    suspend fun find(query: String, page: Int = 1, rows: Int = MOST, order: String = "downloads desc", keepMs: Long = KEEP_MS): Answer {
        val url = "https://archive.org/advancedsearch.php?q=${query.encoded()}&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=files_count&fl%5B%5D=mediatype&sort%5B%5D=${order.encoded()}&rows=$rows&page=$page&output=json"
        val answer = cache.asked(url, keepMs, 8 * 1024 * 1024, { it.getJSONObject("response").getJSONArray("docs") }, ::JSONObject).getJSONObject("response")
        return Answer(answer.getJSONArray("docs").objects().mapNotNull { row ->
            val title = when (val value = row.opt("title")) { is String -> value; is JSONArray -> (0 until value.length()).joinToString(" ") { value.optString(it) }; else -> null }
            ArchiveItem(row.getString("identifier"), title?.trim()?.ifBlank { null } ?: return@mapNotNull null, row.optInt("files_count", 1), row.optString("mediatype") == "movies")
        }, answer.optInt("numFound"))
    }

    /** Every recording inside an item, in the order of their numbers. The key of each finds it again without asking what else is there. */
    suspend fun inside(item: String, title: String? = null, name: NameInTitles? = null): List<ShelfSound> {
        val url = "https://archive.org/metadata/${item.encoded()}"
        val answer = cache.asked(url, KEEP_MS, 24 * 1024 * 1024, { it.getJSONArray("files") }) { kept(JSONObject(it)) }
        val published = title ?: answer.optString("title")
        val sounds = soundFiles(answer.getJSONArray("files").objects())
        if (sounds.isNotEmpty()) return listed(sounds, published, name) { "$item/${it.name}" }
        val others = answer.getJSONArray("files").objects().map { it.getString("name") }
        val archives = others.filter { it.endsWith(".zip", true) }
        if (archives.isEmpty()) throw ToldIOException(say(if (others.any { it.endsWith(".rar", true) || it.endsWith(".7z", true) }) R.string.archive_only_packed else R.string.publisher_has_no_sound_file_recording))
        // With an archive for every surah, each is one recitation whose verses follow one another. Its table is read when it is played.
        if (archives.size > OPENED) return listed(archives.sortedWith(byNumbersInside).map { SoundFile(it, null, 0, "") }, published, name) { "$item/${it.name}$INSIDE" }.map { ShelfSound(it.key, it.title, it.surah) }
        return archives.flatMap { archive -> listed(packed(item, archive), published, name) { "$item/$archive$INSIDE${it.name}" } }.numberedOnce()
    }

    private suspend fun packed(item: String, archive: String): List<SoundFile> = ZipInPlace.files(address(item, archive)).filter { file -> file.name.substringAfterLast('.').lowercase() in heard && "__MACOSX" !in file.name }
        .map { SoundFile(it.name, null, it.size, it.address) }.sortedWith(compareBy(byNumbersInside) { it.name })

    /** The addresses behind a key of [inside]. The name of an item alone stands for everything in it, one after another. */
    suspend fun addresses(key: String): List<String> {
        val item = key.substringBefore('/')
        val file = key.substringAfter('/', "")
        if (file.isEmpty()) return inside(item).flatMap { it.addresses }
        if (INSIDE !in file) return listOf(address(item, file))
        val name = file.substringAfter(INSIDE)
        return packed(item, file.substringBefore(INSIDE)).filter { name.isEmpty() || it.name == name }.mapNotNull { it.address }
    }

    private fun listed(files: List<SoundFile>, title: String, name: NameInTitles?, key: (SoundFile) -> String): List<ShelfSound> {
        val names = files.map { file -> file.name.substringAfterLast('/').substringBeforeLast('.') }
        val words = RecordingWords(title)
        val numbers = surahs(files, title)
        // A title that all of them share says nothing about any of them.
        val shared = files.mapNotNull { it.title }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        return files.mapIndexed { index, file ->
            val surah = numbers[index]
            val said = listOfNotNull(file.title?.takeIf { it !in shared && it.any(Char::isLetter) && (names[index].none { letter -> letter in 'ء'..'ي' } || it.any { letter -> letter in 'ء'..'ي' }) }, names[index])
                .let { titles -> titles.firstOrNull { name == null || name.leave(tidyTitle(it)).any(Char::isLetterOrDigit) } ?: titles.last() }
            ShelfSound(key(file), surah?.let(MushafStructure::arabicSurahName) ?: partName(names[index], words.division) ?: tidyTitle(said, name), surah, addresses = listOf(file.address ?: address(key(file).substringBefore('/'), file.name)))
        }.filterNot { it.surah == null && RecordingWords(it.title).spoken }.numberedOnce().let { sounds ->
            val nights = sounds.map { nightIn(it.title) }
            when { sounds.any { it.surah != null } -> sounds.sortedBy { it.surah ?: 115 }; nights.count { it != null } * 2 > nights.size -> sounds.zip(nights).sortedBy { it.second ?: 31 }.map { it.first }; else -> sounds }
        }
    }

    private fun address(item: String, file: String) = "https://archive.org/download/${item.encoded()}/${file.split('/').joinToString("/") { it.encoded() }}"

    /** An item says much about each file that nothing here needs, so only the useful part of it is kept. */
    private fun kept(answer: JSONObject) = JSONObject().apply {
        val about = answer.optJSONObject("metadata")
        if (answer.optBoolean("is_dark") || about == null) throw ToldIOException(say(R.string.publisher_has_no_sound_file_recording))
        put("title", about.opt("title")?.let { if (it is JSONArray) it.optString(0) else it.toString() }.orEmpty())
        put("files", JSONArray().apply {
            answer.getJSONArray("files").objects().filter { row -> row.optString("name").substringAfterLast('.').lowercase() in wanted && row.optString("private") != "true" }.forEach { row ->
                put(JSONObject().put("name", row.getString("name")).put("title", row.optString("title")).put("size", row.optString("size").toLongOrNull() ?: 0).put("original", if (row.optString("source") == "derivative") row.optString("original") else ""))
            }
        })
    }

    companion object {
        const val MOST = 1000
        private const val KEEP_MS = 12 * 60 * 60_000L
        private const val INSIDE = "!/"
        private const val OPENED = 3
        private val spoken = listOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav")
        private val filmed = listOf("mp4", "m4v", "webm", "mkv", "mov")
        private val heard = (spoken + filmed).toSet()
        private val wanted = heard + setOf("zip", "rar", "7z")
        private fun String.encoded() = URLEncoder.encode(this, "UTF-8").replace("+", "%20")

        /** The surah each of these files is, where that can be told. */
        internal fun surahs(files: List<SoundFile>, title: String): List<Int?> {
            val names = files.map { file -> file.name.substringAfterLast('/').substringBeforeLast('.') }
            val found = surahNumbers(names.mapIndexed { index, own -> "$own ${files[index].title.orEmpty()}" }, title)
            if (found.any { it != null } || RecordingWords(title).division != null) return found
            // Without numbers the names themselves may say which surah each of them is.
            val named = names.mapIndexed { index, own -> wholeSurah(own) ?: files[index].title?.let(::wholeSurah) }
            return if (named.count { it != null } * 10 >= named.size * 9 && named.size > 9) named else found
        }

        /** One file for each recording: the sound itself where there is one, or else the smallest film, whose sound alone is played. */
        internal fun soundFiles(rows: List<JSONObject>): List<SoundFile> {
            fun String.stem() = substringBeforeLast('.').removeSuffix(".ia").removeSuffix("_512kb").removeSuffix("_64kb").removeSuffix("_vbr")
            return rows.filter { it.getString("name").substringAfterLast('.').lowercase() in heard }
                .groupBy { row -> row.optString("original").ifBlank { row.getString("name") }.stem() }
                .map { (_, same) ->
                    val best = same.minWith(compareBy<JSONObject> { row ->
                        val name = row.getString("name").lowercase()
                        val kind = name.substringAfterLast('.')
                        when {
                            kind == "mp3" -> if (name.endsWith("_64kb.mp3")) 3 else if (row.optString("original").isEmpty()) 0 else 1
                            kind in listOf("m4a", "aac") -> 2; kind in listOf("ogg", "opus") -> 4
                            kind in spoken -> 5; kind == "mp4" || kind == "m4v" -> 6; else -> 7
                        }
                    }.thenBy { it.optLong("size", Long.MAX_VALUE).let { size -> if (size == 0L) Long.MAX_VALUE else size } })
                    SoundFile(best.getString("name"), same.firstNotNullOfOrNull { it.optString("title").trim().ifBlank { null } }, best.optLong("size"))
                }.sortedWith(compareBy(byNumbersInside) { it.name })
        }
    }

    internal class SoundFile(val name: String, val title: String?, val size: Long, val address: String? = null)
}
