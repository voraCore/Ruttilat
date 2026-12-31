package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.SourceOrder
import com.ruttilat.studio.data.foundIn
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.numeral

/** What an edition says of itself, so that it is found among the many that one person recorded. */
internal class EditionFacts(val edition: ListeningReader, val title: String) {
    private val words = RecordingWords(edition.detail.orEmpty())
    val year: Int? = words.year
    val narration: String? = edition.riwayah?.publishedName ?: words.narration
    /** The surahs of a whole Mushaf are no mark of it. Those of a few are. */
    private val surahs = edition.chapterIds?.takeIf { it.size in 1..80 }.orEmpty().mapNotNull { it.chapterOrdinal() }.joinToString(" ") { "${MushafStructure.arabicSurahName(it)} ${MushafStructure.surahName(it)}" }
    private val said = listOfNotNull(title, edition.detail, edition.sourceName, narration, edition.group.label, year?.toString(), year?.let(::numeral), surahs).joinToString(" ")

    /** Every word that was typed has to be there, in any order. */
    fun answers(query: String): Boolean = query.split(' ').filter(String::isNotBlank).all { foundIn(said, it) }
}

internal data class EditionFilter(val group: EditionGroup? = null, val year: Int? = null, val sourceId: String? = null, val narration: String? = null) {
    fun takes(facts: EditionFacts) = (group == null || facts.edition.group == group) && (year == null || facts.year == year) &&
        (sourceId == null || facts.edition.sourceId == sourceId) && (narration == null || facts.narration == narration)
}

/** Editions of one kind. The prayers of every Ramadan stand under their year. */
internal class EditionSection(val group: EditionGroup, val year: Int?, val editions: List<EditionFacts>)

internal fun editionSections(all: List<EditionFacts>, filter: EditionFilter, query: String, order: SourceOrder): List<EditionSection> =
    all.filter { filter.takes(it) && it.answers(query) }.groupBy { facts -> facts.edition.group to facts.year.takeIf { facts.edition.group == EditionGroup.PRAYERS } }
        .map { (kind, own) -> EditionSection(kind.first, kind.second, order.arrange(own) { it.edition.sourceId }) }
        .sortedWith(compareBy({ it.group }, { -(it.year?.let(::sinceBirth) ?: 0.0) }))

/** A year of the Hijra and one of the other reckoning on one line, so that the newest stand first. */
internal fun sinceBirth(year: Int): Double = if (year < 1700) year * .970224 + 621.57 else year.toDouble()
