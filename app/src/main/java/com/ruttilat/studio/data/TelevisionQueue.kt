package com.ruttilat.studio.data

import com.ruttilat.studio.R

/** A local listening sequence of complete source chapters, never a broadcast destination. */
data class TelevisionQueue(
    val reciterId: Int,
    val startChapter: Int = 1,
    val endChapter: Int = 114,
    val reverse: Boolean = false,
    val repeat: Boolean = true,
    val portrait: Boolean = false,
    val studioReciter: StudioReciter? = null,
    /** A recording queue contains only chapters actually published by this edition, in canonical order. */
    val recordedChapters: List<Int>? = null,
) {
    init {
        requireTold(reciterId > 0 || reciterId == 0 && studioReciter != null) { say(R.string.choose_television_reciter) }
        requireTold(studioReciter?.isValid() != false) { say(R.string.reciter_no_longer_sources_list_choose) }
        requireTold(startChapter in 1..114 && endChapter in startChapter..114) { say(R.string.choose_valid_range_surahs) }
        require(recordedChapters == null || recordedChapters.isNotEmpty() &&
            recordedChapters.all { it in startChapter..endChapter } && recordedChapters.zipWithNext().all { (a, b) -> a < b })
    }

    val firstChapter: Int get() = if (reverse) recordedChapters?.last() ?: endChapter else recordedChapters?.first() ?: startChapter
    val chapterCount: Int get() = recordedChapters?.size ?: (endChapter - startChapter + 1)

    /** Every surah in the order it is recited. */
    val chapters: List<Int> get() = (recordedChapters ?: (startChapter..endChapter).toList()).let { if (reverse) it.asReversed() else it }

    fun nextChapter(current: Int): Int? {
        require(current in startChapter..endChapter)
        recordedChapters?.let { chapters ->
            val following = if (reverse) chapters.lastOrNull { it < current } else chapters.firstOrNull { it > current }
            return following ?: firstChapter.takeIf { repeat }
        }
        val next = current + if (reverse) -1 else 1
        return if (next in startChapter..endChapter) next else firstChapter.takeIf { repeat }
    }
}
