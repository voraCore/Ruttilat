package com.ruttilat.studio.data.mushaf

import com.ruttilat.studio.data.searchText

/** A surah is found by its Arabic name, by the name on the screen, or by its number, however its spelling was typed. */
internal fun matchesSurah(surah: Int, query: String): Boolean {
    val term = plainSurahName(query)
    return term.isBlank() || term == surah.toString() ||
        listOf(MushafStructure.arabicSurahName(surah), MushafStructure.surahName(surah)).any { plainSurahName(it).contains(term) }
}

private val before = Regex("^(?:سوره|surah|sourate|sura|сура) +")
private val lastBreath = Regex("(?<=a)h(?= |$)")

private fun plainSurahName(name: String): String = searchText(name).replace(before, "").replace(lastBreath, "")
