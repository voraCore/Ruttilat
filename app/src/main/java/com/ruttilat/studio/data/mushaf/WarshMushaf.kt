package com.ruttilat.studio.data.mushaf

import com.ruttilat.studio.data.ayahNumeral
import android.content.Context
import com.ruttilat.studio.R
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.say
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Madinah Mushaf of Warsh, held in the app: 604 pages of printed lines, exactly as quran-ws/quran-text publishes them at c5b9936.
 * A blank line parts two pages, `#n` opens a chapter and the end-of-verse sign closes a verse. Signs stand where that edition prints them.
 */
class WarshMushaf internal constructor(private val text: String, draws: (Sequence<String>) -> WarshInk) {
    private val pageAt = IntArray(MushafStructure.PAGES + 1).also { starts ->
        var at = 0
        for (page in 1 until MushafStructure.PAGES) { at = text.indexOf("\n\n", at) + 2; starts[page] = at }
        starts[MushafStructure.PAGES] = text.length + 1
        checkTold(starts.toSet().size == starts.size && text.indexOf("\n\n", at) < 0) { say(R.string.text_warsh_mushaf_incomplete_device_reinstall) }
    }
    val ink: WarshInk by lazy { draws(words()) }
    val basmalah: String = rows(1)[1]

    private fun rows(page: Int): List<String> = text.substring(pageAt[page - 1], pageAt[page] - 1).trimEnd('\n').split('\n')

    /** Every string that can be drawn, in the order its shape was recorded. */
    private fun words(): Sequence<String> = sequence {
        yield(" ")
        var start = 0
        while (start < text.length) {
            val end = text.indexOf('\n', start)
            if (end > start && text[start] != '#') {
                var from = start
                while (from < end) {
                    val to = text.indexOf(' ', from).let { if (it < 0 || it > end) end else it }
                    if (to - from != 1 || text[from] != END) yield(text.substring(from, to))
                    from = to + 1
                }
            }
            start = end + 1
        }
        for (number in 1..286) yield(ending(number))
    }

    fun page(number: Int): MushafPage {
        val structure = Riwayah.WARSH.mushaf
        var ref = structure.pageStart(number)
        var position = 0
        if (number == 1) ref = AyahRef(1, 0)
        else if (structure.continues(number)) position = rows(number - 1).joinToString(" ").substringAfterLast(END).split(' ').count { it.isNotEmpty() && it != DIVISION }
        val lines = mutableListOf<MushafLine?>()
        rows(number).forEach { row ->
            if (row[0] == '#') {
                val surah = row.drop(1).toInt()
                if (number > 1) { ref = AyahRef(surah, 1); position = 0 }
                lines += MushafLine.Title(surah)
                if (surah != 1 && surah != 9) lines += MushafLine.Basmalah
                return@forEach
            }
            val words = mutableListOf<MushafWord>()
            var before = ""
            row.split(' ').forEach { token -> when (token) {
                DIVISION -> before = "$token "
                END.toString() -> {
                    words += MushafWord(ref, position + 1, ending(ref.ayah), "", true)
                    ref = AyahRef(ref.surah, ref.ayah + 1)
                    position = 0
                }
                else -> { words += MushafWord(ref, ++position, before + token, before + token, false); before = "" }
            } }
            lines += MushafLine.Words(words)
            // The basmalah that opens al-Fatihah has a line of its own and no number.
            if (ref.ayah == 0) { ref = AyahRef(1, 1); position = 0 }
        }
        return MushafPage(number, MushafEdition.WARSH, lines + List(15 - lines.size) { null })
    }

    /** The words of one verse with their signs, whole even where a page turns inside it. */
    fun verse(ref: AyahRef): List<String> = with(Riwayah.WARSH.mushaf) { pageOf(ref)..lastPageOf(ref) }.flatMap { page(it).words }
        .filter { it.ref == ref && !it.endMark }.map { it.text }

    /** Every verse in order with its words, for searching. */
    fun verses(): Sequence<Pair<AyahRef, String>> = sequence {
        var open: AyahRef? = null
        val words = StringBuilder()
        for (number in 1..MushafStructure.PAGES) for (word in page(number).words) {
            if (word.ref.ayah == 0) continue
            if (word.endMark) { yield(checkNotNull(open) to words.toString()); open = null; words.clear() }
            else { open = word.ref; if (words.isNotEmpty()) words.append(' '); words.append(word.text) }
        }
    }

    companion object {
        private const val END = '\u06DD'
        private const val DIVISION = "\u06DE"
        fun ending(ayah: Int): String = END + ayahNumeral(ayah)

        @Volatile private var shared: WarshMushaf? = null
        /** The Mushaf once it has been read from the app, or null before that. */
        val opened: WarshMushaf? get() = shared
        fun from(context: Context): WarshMushaf = shared ?: synchronized(this) { shared ?: read(context.applicationContext).also { shared = it } }

        @android.annotation.SuppressLint("ResourceType") // A font is read as the bytes of its file.
        private fun read(context: Context): WarshMushaf {
            fun asset(name: String) = context.assets.open("quran/$name").use { it.readBytes() }
            return WarshMushaf(asset("warsh.txt").toString(Charsets.UTF_8)) { words ->
                WarshInk(context.resources.openRawResource(R.font.uthmanic_warsh).use { it.readBytes() }, asset("warsh-shapes.bin"), words)
            }
        }

        suspend fun ready(context: Context): WarshMushaf = shared ?: withContext(Dispatchers.Default) { from(context).also { it.ink } }
    }
}
