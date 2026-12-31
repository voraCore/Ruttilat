package com.ruttilat.studio.data

/** One recitation on the television: a surah, or some of its verses, from one recording. */
internal data class TelevisionItem(val surahId: Int, val ayahs: IntRange, val reciterId: Int, val studioReciter: StudioReciter?) {
    init { require(surahId in 1..114 && ayahs.first >= 1 && ayahs.last in ayahs.first..QuranStructure.ayahCount(surahId)) }
}

/**
 * What the television goes through, one recitation after another in one session. A cycle has the same reciter all along; a playlist can
 * change the reciter at every step, and [accepts] says whether a step has verse timing. One that has none is left to the player.
 */
internal class TelevisionProgramme(val items: List<TelevisionItem>, val repeat: Boolean, val accepts: (suspend (Int) -> Boolean)? = null) {
    val playlist: Boolean get() = accepts != null
    fun next(index: Int): Int? = (index + 1).takeIf { it in items.indices } ?: 0.takeIf { repeat && items.isNotEmpty() }
    fun previous(index: Int): Int? = (index - 1).takeIf { it in items.indices } ?: items.lastIndex.takeIf { repeat && it >= 0 }
    /** The step that recites [surahId], the nearest one after [from] first. */
    fun find(surahId: Int, from: Int): Int? = (items.indices.drop(from) + items.indices.take(from)).firstOrNull { items[it].surahId == surahId }
    fun readBy(reciterId: Int, reciter: StudioReciter?, only: Int?): TelevisionProgramme = TelevisionProgramme(
        items.mapIndexed { index, item -> if (only == null || only == index) item.copy(reciterId = reciterId, studioReciter = reciter) else item }, repeat, accepts)

    companion object {
        fun of(queue: TelevisionQueue) = TelevisionProgramme(queue.chapters.map { TelevisionItem(it, 1..QuranStructure.ayahCount(it), queue.reciterId, queue.studioReciter) }, queue.repeat)
    }
}

/** A place on the television: a step of its programme and a verse in it. */
data class TelevisionPlace(val item: Int, val ref: com.ruttilat.studio.data.mushaf.AyahRef)
