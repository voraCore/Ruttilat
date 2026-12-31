package com.ruttilat.studio.ui.studio

import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.Surah
import com.ruttilat.studio.data.foundIn
import com.ruttilat.studio.data.mushaf.matchesSurah

internal fun Surah.matchesSearch(term: String): Boolean = matchesSurah(id, term) || foundIn(englishName, term)

internal fun StudioProject.matches(query: String, repo: QuranRepository?): Boolean =
    foundIn(title, query) || repo?.surahs?.firstOrNull { it.id == surahId }?.matchesSearch(query) == true
