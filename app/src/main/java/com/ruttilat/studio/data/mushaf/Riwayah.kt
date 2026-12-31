package com.ruttilat.studio.data.mushaf

import androidx.annotation.StringRes
import com.ruttilat.studio.R
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.say

/** A narration of the Quran with its own text, verse count and Mushaf. Text and recitation of two narrations never meet. */
enum class Riwayah(val storageValue: String, /** The name publishers give it in Arabic. */ val publishedName: String, @StringRes private val labelId: Int, @StringRes private val shortLabelId: Int) {
    HAFS("hafs", "حفص عن عاصم", R.string.hafs_from_asim, R.string.hafs),
    WARSH("warsh", "ورش عن نافع", R.string.warsh_from_nafi, R.string.warsh);

    val label: String get() = say(labelId)
    val shortLabel: String get() = say(shortLabelId)

    val mushaf: MushafStructure get() = MushafStructure.of(this)

    /** Hafs counts the basmalah of al-Fatihah as its first verse; Warsh recites it before the chapter without a number. */
    fun basmalahApart(surah: Int): Boolean = surah != 9 && (surah != 1 || this != HAFS)

    companion object {
        fun from(value: String?): Riwayah? = entries.firstOrNull { it.storageValue == value }
    }
}

/**
 * The same words under two verse counts. Warsh numbers no basmalah and has 6214 verses, some of them two of Hafs together and some
 * a part of one, so a verse on one side answers to a range on the other.
 */
object VerseMap {
    private class Chapter(val first: IntArray, val last: IntArray)
    private val chapters = arrayOfNulls<Chapter>(115)

    private fun chapter(surah: Int): Chapter = chapters[surah] ?: run {
        val count = QuranStructure.ayahCount(surah)
        val first = IntArray(count + 1)
        val last = IntArray(count + 1)
        var next = if (surah == 1) 0 else 1
        for (ayah in 1..count) {
            val key = surah * 1000 + ayah
            first[ayah] = if (WarshTables.joined.binarySearch(key) >= 0) last[ayah - 1] else next
            last[ayah] = first[ayah] + if (WarshTables.divided.binarySearch(key) >= 0) 1 else 0
            next = last[ayah] + 1
        }
        Chapter(first, last).also { chapters[surah] = it }
    }

    /** The Warsh verses that hold the words of a Hafs verse. The basmalah of al-Fatihah answers to the verse after it. */
    fun toWarsh(ref: AyahRef): IntRange = chapter(ref.surah).let { it.first[ref.ayah].coerceAtLeast(1)..it.last[ref.ayah].coerceAtLeast(1) }

    /** The Hafs verses whose words a Warsh verse holds. */
    fun toHafs(ref: AyahRef): IntRange = chapter(ref.surah).let { chapter ->
        val held = (1 until chapter.first.size).filter { ref.ayah in chapter.first[it]..chapter.last[it] }
        held.first()..held.last()
    }

    fun convert(ref: AyahRef, from: Riwayah, to: Riwayah): IntRange = when {
        from == to -> ref.ayah..ref.ayah
        to == Riwayah.WARSH -> toWarsh(ref)
        else -> toHafs(ref)
    }

    /** One verse for one verse, where a single place is needed. */
    fun place(ref: AyahRef, from: Riwayah, to: Riwayah): AyahRef = AyahRef(ref.surah, convert(ref, from, to).first)

    /** The page on which the reader finds the same words. */
    fun page(page: Int, from: MushafEdition, to: MushafEdition): Int = if (from.structure === to.structure) page
        else to.structure.pageOf(place(from.structure.anchor(page), from.riwayah, to.riwayah))
}
