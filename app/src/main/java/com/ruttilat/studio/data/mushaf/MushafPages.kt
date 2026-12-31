package com.ruttilat.studio.data.mushaf

import com.ruttilat.studio.data.KeepingChoice
import com.ruttilat.studio.data.Removed
import androidx.annotation.StringRes
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.util.LruCache
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.QuranFontPalettes
import com.ruttilat.studio.data.QuranFonts
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.askingAgain
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.publisherStatus
import com.ruttilat.studio.data.readPublisherBytes
import com.ruttilat.studio.data.repaired
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.tell
import com.ruttilat.studio.data.withPublisherResponse
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Each edition pairs one publisher glyph field with the page fonts drawn for it. */
enum class MushafEdition(val storageValue: String, @StringRes private val labelId: Int, @StringRes private val detailId: Int, val glyphField: String, val layout: Int, val fontId: String,
    val approximateMegabytes: Int, val riwayah: Riwayah = Riwayah.HAFS) {
    MADANI("madani", R.string.hafs_from_asim, R.string.madinah_mushaf_fifteen_lines_page, "code_v1", 2, "qcf-v1", 95),
    TAJWEED("tajweed", R.string.hafs_tajwid_colours, R.string.tajwid_rules_colours_publishers_font, "code_v2", 1, "qcf-v4", 170),
    WARSH_AZRAQ("warsh-azraq", R.string.warsh_azraq, R.string.warsh_azraq_detail, "", 0, "", 95, Riwayah.WARSH),
    WARSH("warsh", R.string.warsh_madinah_script, R.string.madinah_mushaf_riwayah_warsh_from_nafi, "", 0, "", 0, Riwayah.WARSH);

    val label: String get() = say(labelId)
    val detail: String get() = say(detailId)

    /** Its text and font come with the app, so there is nothing to fetch or remove. */
    val bundled: Boolean get() = this == WARSH

    /** The pages and divisions of this print. */
    val structure: MushafStructure get() = if (this == WARSH_AZRAQ) MushafStructure.azraq else riwayah.mushaf

    val unavailableReason: String? get() = if (this == TAJWEED && Build.VERSION.SDK_INT < 33) say(R.string.tajwid_mushaf_needs_android_13_or) else null

    companion object {
        /** The drawings of one narration, the first being its usual one. */
        fun of(riwayah: Riwayah): List<MushafEdition> = entries.filter { it.riwayah == riwayah }
        fun from(value: String?, riwayah: Riwayah = Riwayah.HAFS): MushafEdition = of(riwayah).let { all -> all.firstOrNull { it.storageValue == value && it.unavailableReason == null } ?: all.first() }
        /** The print of the Madinah complex, by whose pages the app counted before there was another. */
        fun madinah(riwayah: Riwayah): MushafEdition = if (riwayah == Riwayah.WARSH) WARSH else MADANI
    }
}

data class MushafWord(val ref: AyahRef, val position: Int, val glyph: String, val text: String, val endMark: Boolean)

sealed interface MushafLine {
    data class Words(val words: List<MushafWord>) : MushafLine
    data class Title(val surah: Int) : MushafLine
    data object Basmalah : MushafLine
}

/** Lines keep the printed positions 1..15; a null entry is printed as empty space. */
data class MushafPage(val number: Int, val edition: MushafEdition, val lines: List<MushafLine?>) {
    val words: List<MushafWord> = lines.filterIsInstance<MushafLine.Words>().flatMap { it.words }
    val verses: List<AyahRef> = words.map { it.ref }.filter { it.ayah > 0 }.distinct()
    fun text(ref: AyahRef): String = words.filter { it.ref == ref && !it.endMark }.joinToString(" ") { it.text }
    /** Whether the verse goes on over the page. */
    fun runsOn(ref: AyahRef): Boolean = words.last().ref == ref && edition.structure.lastPageOf(ref) > number
    fun contains(ref: AyahRef, position: Int): Boolean = words.any { it.ref == ref && it.position == position }
}

/** A page with what draws it: the publisher's page font, the ink of Warsh, or the printed page itself. */
class MushafSheet(val page: MushafPage, val typeface: Typeface, val ink: WarshInk? = null, val print: PrintedLeaf? = null)

/**
 * Titles and basmalahs occupy printed lines that the publisher leaves without words.
 * A surah whose basmalah opens a page has its title on the last line of the page before.
 */
internal fun composeMushafLines(number: Int, words: Map<Int, List<MushafWord>>): List<MushafLine?> {
    val lines = arrayOfNulls<MushafLine>(15)
    words.forEach { (line, entries) -> lines[line - 1] = MushafLine.Words(entries) }
    words.toSortedMap().forEach { (line, entries) ->
        val opening = entries.firstOrNull { it.ref.ayah == 1 && it.position == 1 && !it.endMark } ?: return@forEach
        val surah = opening.ref.surah
        val above = if (surah == 1 || surah == 9) listOf(MushafLine.Title(surah)) else listOf(MushafLine.Basmalah, MushafLine.Title(surah))
        above.forEachIndexed { index, entry ->
            val target = line - 2 - index
            if (target >= 0 && lines[target] == null) lines[target] = entry
        }
    }
    val last = words.maxByOrNull { it.key }?.value?.last()?.ref
    if (number >= 3 && lines[14] == null && last != null && last.surah < 114 && last.ayah == QuranStructure.ayahCount(last.surah)) lines[14] = MushafLine.Title(last.surah + 1)
    return lines.toList()
}

/**
 * The publisher selects a page by its verses. In the tajweed edition some verses are printed on a neighboring
 * page, so [responses] may hold up to three pages and each word is kept only where that edition prints it.
 */
internal fun parseMushafPage(number: Int, edition: MushafEdition, responses: List<JSONObject>): MushafPage {
    require(number in 1..MushafStructure.PAGES)
    val byLine = sortedMapOf<Int, MutableList<MushafWord>>()
    var previous: AyahRef? = null
    var first: AyahRef? = null
    responses.forEach { response ->
        val verses = response.getJSONArray("verses")
        checkTold(verses.length() in 1..60) { say(R.string.page_incomplete) }
        for (index in 0 until verses.length()) {
            val verse = verses.getJSONObject(index)
            val ref = AyahRef.parse(verse.getString("verse_key")) ?: tell(say(R.string.page_incomplete))
            val words = verse.getJSONArray("words")
            checkTold(words.length() in 2..200) { say(R.string.page_incomplete) }
            if (edition == MushafEdition.TAJWEED && words.getJSONObject(0).getInt("page_number") != number) continue
            previous?.let { checkTold(edition.riwayah.mushaf.after(it) == ref) { say(R.string.page_incomplete) } }
            previous = ref
            if (first == null) first = ref
            for (at in 0 until words.length()) {
                val word = words.getJSONObject(at)
                val line = word.getInt("line_number")
                val glyph = word.getString(edition.glyphField)
                checkTold(word.getInt("position") == at + 1 && line in 1..15 && glyph.isNotBlank() && glyph.length <= 12) { say(R.string.page_incomplete) }
                val end = word.getString("char_type_name") == "end"
                checkTold(end == (at == words.length() - 1)) { say(R.string.page_incomplete) }
                byLine.getOrPut(line) { mutableListOf() } += MushafWord(ref, at + 1, glyph, word.optString("text_uthmani"), end)
            }
        }
    }
    checkTold(byLine.isNotEmpty()) { say(R.string.page_incomplete) }
    if (edition == MushafEdition.MADANI) checkTold(first == edition.riwayah.mushaf.pageStart(number) && previous == edition.riwayah.mushaf.pageEnd(number)) {
        say(R.string.page_incomplete)
    }
    return MushafPage(number, edition, composeMushafLines(number, byLine))
}

/** Printed pages after the opening spread always fill fifteen lines. */
internal val MushafPage.isFull: Boolean get() = number < 3 || lines.none { it == null }

/** The stored form keeps only what drawing, selection and copying need. */
internal fun encodeMushafPage(page: MushafPage): String = JSONObject().put("v", 1).put("page", page.number)
    .put("lines", JSONArray().apply {
        page.lines.forEachIndexed { index, line ->
            if (line is MushafLine.Words) put(JSONArray().put(index + 1).apply {
                line.words.forEach { word ->
                    put(JSONArray().put(word.ref.surah).put(word.ref.ayah).put(word.position).put(word.glyph).put(if (word.endMark) 1 else 0).put(word.text))
                }
            })
        }
    }).toString()

internal fun decodeMushafPage(number: Int, edition: MushafEdition, stored: String): MushafPage? = runCatching {
    val root = JSONObject(stored)
    check(root.getInt("v") == 1 && root.getInt("page") == number)
    val rows = root.getJSONArray("lines")
    val words = sortedMapOf<Int, List<MushafWord>>()
    for (index in 0 until rows.length()) {
        val row = rows.getJSONArray(index)
        val line = row.getInt(0)
        check(line in 1..15 && row.length() > 1)
        words[line] = (1 until row.length()).map { at ->
            val word = row.getJSONArray(at)
            val ref = AyahRef(word.getInt(0), word.getInt(1))
            check(ref.surah in 1..114 && ref.ayah in 1..QuranStructure.ayahCount(ref.surah))
            MushafWord(ref, word.getInt(2), word.getString(3), word.getString(5), word.getInt(4) == 1)
        }
    }
    MushafPage(number, edition, composeMushafLines(number, words)).also { page ->
        val structure = edition.riwayah.mushaf
        check(page.verses.zipWithNext().all { (a, b) -> structure.after(a) == b })
        if (edition == MushafEdition.MADANI) check(page.verses.first() == structure.pageStart(number) && page.verses.last() == structure.pageEnd(number))
    }
}.getOrNull()

/** Source pages and their fonts, retained in app storage so a page that opened once opens again offline. */
class MushafPages internal constructor(context: Context) {
    private val context = context.applicationContext
    private val root = File(this.context.filesDir, "mushaf-v1")
    private val pageLocks = Array(32) { Mutex() }
    private val typefaces = LruCache<String, Typeface>(12)
    private val sheets = LruCache<String, MushafPage>(24)
    /** A printed page is a picture, so only the ones around the reader stay in memory. */
    private val leaves = LruCache<Int, PrintedLeaf>(7)
    private val leafWidth = context.applicationContext.resources.displayMetrics.let { minOf(it.widthPixels, it.heightPixels) }.coerceIn(720, 1440)

    /** Pages opened while keeping them is refused. They serve this reading only, and the system clears them with the rest of the cache. */
    private val passing = File(this.context.cacheDir, "mushaf-passing-v1")
    private val keeping = KeepingChoice.from(this.context)

    private fun layoutFile(edition: MushafEdition, page: Int) = File(root, "${edition.storageValue}/p$page.json")
    private fun fontFile(edition: MushafEdition, page: Int, dark: Boolean) =
        File(root, "${edition.storageValue}/p$page${if (dark && edition == MushafEdition.TAJWEED) "-dark" else ""}.ttf")

    private fun printFile(page: Int) = File(root, "${MushafEdition.WARSH_AZRAQ.storageValue}/p$page.jpg")

    private fun passingFile(kept: File) = File(passing, "${kept.parentFile?.name}/${kept.name}")
    /** Where a page stands now, or where it goes: with the kept ones, unless the reader refused to keep what is only opened. */
    private fun placeOf(kept: File) = if (keeping.state.value.pages || kept.isFile) kept else passingFile(kept)

    fun isStored(edition: MushafEdition, page: Int): Boolean = edition.bundled ||
        if (edition == MushafEdition.WARSH_AZRAQ) page == AzraqTables.LOST_PAGE || printFile(page).length() == PrintedMushaf.from(context).scan(page).length.toLong() else
        layoutFile(edition, page).length() > 0 && fontFile(edition, page, false).length() > MIN_FONT_BYTES

    suspend fun storedPages(edition: MushafEdition): Int = withContext(Dispatchers.IO) { countStored(edition) }
    /** The page that comes with the app counts only beside pages that were brought to the device. */
    internal fun countStored(edition: MushafEdition): Int = (1..edition.structure.pages).count { isStored(edition, it) }.let { if (it == 1 && edition == MushafEdition.WARSH_AZRAQ) 0 else it }
    suspend fun storedBytes(edition: MushafEdition): Long = withContext(Dispatchers.IO) {
        File(root, edition.storageValue).listFiles()?.sumOf { it.length() } ?: 0L
    }

    /** Whatever is in memory now, so turning to a prepared page never flashes a loading state. */
    fun prepared(edition: MushafEdition, page: Int, dark: Boolean): MushafSheet? {
        val layout = sheets[key(edition, page)] ?: return null
        if (edition.bundled) return MushafSheet(layout, Typeface.DEFAULT, WarshMushaf.from(context).ink)
        if (edition == MushafEdition.WARSH_AZRAQ) return leaves[page]?.let { MushafSheet(layout, Typeface.DEFAULT, print = it) }
        val typeface = typefaces[fontKey(edition, page, dark)] ?: return null
        return MushafSheet(layout, typeface)
    }

    suspend fun sheet(edition: MushafEdition, page: Int, dark: Boolean): MushafSheet {
        prepared(edition, page, dark)?.let { return it }
        if (edition.bundled) return withContext(Dispatchers.Default) {
            val mushaf = WarshMushaf.from(context)
            MushafSheet(mushaf.page(page).also { sheets.put(key(edition, page), it) }, Typeface.DEFAULT, mushaf.ink)
        }
        if (edition == MushafEdition.WARSH_AZRAQ) return printed(page)
        return withContext(Dispatchers.IO) {
            pageLocks[page % pageLocks.size].withLock {
                prepared(edition, page, dark)?.let { return@withLock it }
                coroutineScope {
                    val layout = async { layout(edition, page) }
                    val font = async { ensureFont(edition, page) }
                    font.await()
                    val typeface = loadTypeface(edition, page, dark)
                    val content = layout.await()
                    typefaces.put(fontKey(edition, page, dark), typeface)
                    MushafSheet(content, typeface)
                }
            }
        }
    }

    private suspend fun printed(page: Int): MushafSheet = withContext(Dispatchers.IO) {
        pageLocks[page % pageLocks.size].withLock {
            prepared(MushafEdition.WARSH_AZRAQ, page, false)?.let { return@withLock it }
            val print = PrintedMushaf.from(context)
            val layout = print.page(page, WarshMushaf.from(context))
            val picture = picture(print, page)
            val leaf = withContext(Dispatchers.Default) { print.leaf(page, picture, leafWidth) }
            leaves.put(page, leaf)
            sheets.put(key(MushafEdition.WARSH_AZRAQ, page), layout)
            MushafSheet(layout, Typeface.DEFAULT, print = leaf)
        }
    }

    /** One page out of the publisher's file. The rest of the file is not asked for. */
    private suspend fun picture(print: PrintedMushaf, page: Int, pinned: Boolean = false): ByteArray {
        if (page == AzraqTables.LOST_PAGE) return context.assets.open(PrintedMushaf.LOST_PICTURE).use { it.readBytes() }
        val scan = print.scan(page)
        fun whole(bytes: ByteArray) = bytes.size == scan.length && MessageDigest.getInstance("SHA-256").digest(bytes).contentEquals(scan.sha256)
        val file = printFile(page).let { if (pinned) it else placeOf(it) }
        if (file.length() == scan.length.toLong()) file.readBytes().let { if (whole(it)) return it }
        val bytes = askingAgain {
            withPublisherResponse(PrintedMushaf.FILE, connectTimeoutMs = 12_000, readTimeoutMs = 20_000,
                configure = { setRequestProperty("Range", "bytes=${scan.start}-${scan.start + scan.length - 1}"); setRequestProperty("Accept-Encoding", "identity") }) { connection, status ->
                if (status != 206) { if (status == 200) tell(say(R.string.printed_page_changed)) else throw connection.publisherStatus(status) }
                connection.readPublisherBytes(scan.length)
            }
        }
        checkTold(whole(bytes)) { say(R.string.printed_page_changed) }
        writeAtomically(file, bytes)
        return bytes
    }

    /** Downloads one page without decoding its font into memory. */
    suspend fun store(edition: MushafEdition, page: Int) = withContext(Dispatchers.IO) {
        if (isStored(edition, page)) return@withContext
        pageLocks[page % pageLocks.size].withLock {
            // What was opened in passing is taken along. The rest is fetched, and stays whatever the reader chose for the pages that are only opened.
            for (kept in if (edition == MushafEdition.WARSH_AZRAQ) listOf(printFile(page)) else listOf(layoutFile(edition, page), fontFile(edition, page, false))) {
                val passed = passingFile(kept)
                if (!kept.isFile && passed.isFile) writeAtomically(kept, passed.readBytes())
                passed.delete()
            }
            if (edition == MushafEdition.WARSH_AZRAQ) { picture(PrintedMushaf.from(context), page, pinned = true); return@withLock }
            layout(edition, page, remember = false, pinned = true)
            ensureFont(edition, page, pinned = true)
        }
    }

    internal suspend fun setAside(edition: MushafEdition): Removed? = withContext(Dispatchers.IO) {
        Removed.take(context, listOf(File(root, edition.storageValue))).also {
            sheets.evictAll()
            leaves.evictAll()
            typefaces.evictAll()
        }
    }

    private suspend fun layout(edition: MushafEdition, page: Int, remember: Boolean = true, pinned: Boolean = false): MushafPage {
        val file = layoutFile(edition, page).let { if (pinned) it else placeOf(it) }
        sheets[key(edition, page)]?.let { if (pinned && !file.isFile) writeAtomically(file, encodeMushafPage(it).toByteArray()); return it }
        val stored = file.takeIf { it.length() in 1..MAX_LAYOUT_BYTES }?.let { decodeMushafPage(page, edition, it.readText()) }
        val result = stored ?: requestPage(edition, page).also { writeAtomically(file, encodeMushafPage(it).toByteArray()) }
        if (remember) sheets.put(key(edition, page), result)
        return result
    }

    private suspend fun requestPage(edition: MushafEdition, page: Int): MushafPage {
        suspend fun response(number: Int) = askingAgain {
            val address = "https://api.quran.com/api/v4/verses/by_page/$number?words=true" +
                "&word_fields=${edition.glyphField},line_number,text_uthmani&per_page=50&mushaf=${edition.layout}"
            JSONObject(fetch(address, MAX_LAYOUT_BYTES.toInt()).toString(Charsets.UTF_8))
        }
        val own = response(page)
        if (edition == MushafEdition.MADANI) return parseMushafPage(page, edition, listOf(own))
        val alone = runCatching { parseMushafPage(page, edition, listOf(own)) }.getOrNull()
        if (alone != null && alone.isFull) return alone
        return parseMushafPage(page, edition, listOfNotNull(if (page > 1) response(page - 1) else null, own,
            if (page < MushafStructure.PAGES) response(page + 1) else null))
    }

    private suspend fun ensureFont(edition: MushafEdition, page: Int, pinned: Boolean = false) {
        val file = fontFile(edition, page, false).let { if (pinned) it else placeOf(it) }
        if (file.length() > MIN_FONT_BYTES) return
        // A page font already prepared for a Studio project is the same publisher file.
        val studio = QuranFonts.fontFile(context, edition.fontId, page)
        val bytes = if (studio.length() > MIN_FONT_BYTES) studio.readBytes() else askingAgain {
            val directory = if (edition == MushafEdition.TAJWEED) "v4/colrv1" else "v1"
            fetch("https://verses.quran.foundation/fonts/quran/hafs/$directory/ttf/p$page.ttf", MAX_FONT_BYTES)
        }
        checkTold(isTrueType(bytes)) { say(R.string.font_page_not_valid_try_again) }
        writeAtomically(file, bytes)
    }

    private fun loadTypeface(edition: MushafEdition, page: Int, dark: Boolean): Typeface {
        val light = placeOf(fontFile(edition, page, false))
        val file = placeOf(fontFile(edition, page, dark))
        if (file != light && file.length() <= MIN_FONT_BYTES) writeAtomically(file, QuranFontPalettes.usePalette(light.readBytes(), 1))
        return try { Typeface.createFromFile(file) } catch (error: RuntimeException) {
            // A damaged file must not block the page forever; the next attempt downloads it again.
            file.delete()
            throw ToldIOException(say(R.string.font_page_not_valid_try_again), error)
        }
    }

    private suspend fun fetch(url: String, limit: Int): ByteArray = PublicAssetCache.from(context).repaired(url) { address ->
        withPublisherResponse(address, connectTimeoutMs = 12_000, readTimeoutMs = 20_000) { connection, status ->
            if (status != 200) throw connection.publisherStatus(status)
            connection.readPublisherBytes(limit)
        }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val directory = checkNotNull(target.parentFile)
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) throw ToldIOException(say(R.string.no_room_could_prepared_mushaf_device))
        val temporary = File(directory, ".${target.name}-${UUID.randomUUID()}")
        try {
            temporary.writeBytes(bytes)
            if (!temporary.renameTo(target)) throw ToldIOException(say(R.string.page_could_not_saved_check_free))
        } finally { temporary.delete() }
    }

    private fun key(edition: MushafEdition, page: Int) = "${edition.storageValue}:$page"
    private fun fontKey(edition: MushafEdition, page: Int, dark: Boolean) = "${key(edition, page)}:${dark && edition == MushafEdition.TAJWEED}"

    companion object {
        private const val MIN_FONT_BYTES = 1_000L
        private const val MAX_FONT_BYTES = 4 * 1024 * 1024
        private const val MAX_LAYOUT_BYTES = 1024L * 1024
        private fun isTrueType(bytes: ByteArray) = bytes.size > MIN_FONT_BYTES && bytes[0] == 0.toByte() && bytes[1] == 1.toByte() && bytes[2] == 0.toByte() && bytes[3] == 0.toByte()

        @Volatile private var shared: MushafPages? = null
        fun from(context: Context): MushafPages = shared ?: synchronized(this) { shared ?: MushafPages(context).also { shared = it } }
    }
}
