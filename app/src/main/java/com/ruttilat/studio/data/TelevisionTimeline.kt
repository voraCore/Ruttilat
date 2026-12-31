package com.ruttilat.studio.data

/** A place in a surah: a verse, and how much of it was heard. */
internal data class TelevisionSpot(val ayah: Int, val within: Float)

/**
 * A surah as one line. A verse takes the room its letters take, because not every publisher gives the length of each verse and none is
 * guessed: the line says which verse, never which minute.
 */
internal class TelevisionTimeline(val surahId: Int, verses: List<Verse>) {
    private val first = verses.first().number
    val last = verses.last().number
    val verses: List<Int> = verses.map { it.number }
    private val pages = verses.map { it.page }
    private val ends = FloatArray(verses.size).also { ends ->
        // Between two verses the reciter breathes, however short they are.
        val rooms = verses.map { verse -> BREATH + verse.text.count { it in '\u0621'..'\u064A' && it != '\u0640' || it == '\u0671' } }
        val all = rooms.sum().toFloat()
        var before = 0
        rooms.forEachIndexed { index, room -> before += room; ends[index] = before / all }
    }

    fun place(spot: TelevisionSpot): Float {
        val index = (spot.ayah.coerceIn(first, last) - first)
        val from = if (index == 0) 0f else ends[index - 1]
        return from + (ends[index] - from) * spot.within.coerceIn(0f, 1f)
    }
    fun spot(place: Float): TelevisionSpot {
        val index = ends.indexOfFirst { place < it }.takeIf { it >= 0 } ?: ends.lastIndex
        val from = if (index == 0) 0f else ends[index - 1]
        return TelevisionSpot(first + index, ((place - from) / (ends[index] - from).coerceAtLeast(1e-6f)).coerceIn(0f, 1f))
    }
    fun page(ayah: Int): Int = pages[ayah.coerceIn(first, last) - first]
    fun after(ayah: Int): Int? = (ayah + 1).takeIf { it <= last }
    fun before(ayah: Int): Int? = (ayah - 1).takeIf { it >= first }

    private companion object { const val BREATH = 6 }
}

/** The verse that is heard at [timeMs], and how far into its words. */
internal fun StudioProject.spotAt(timeMs: Long): TelevisionSpot? {
    val index = frames.indexOfLast { it.startMs <= timeMs }.coerceAtLeast(0)
    val frame = frames.getOrNull(index) ?: return null
    val word = frame.words.lastOrNull { it.startMs <= timeMs } ?: frame.words.firstOrNull() ?: return null
    if (word.ayahNumber < 1) return TelevisionSpot(startAyah.coerceAtLeast(1), 0f)
    // The verse can go over several frames, and its frames stand next to each other.
    var from = index; while (from > 0 && frames[from - 1].words.any { it.ayahNumber == word.ayahNumber && it.surahId == word.surahId }) from--
    var to = index; while (to < frames.lastIndex && frames[to + 1].words.any { it.ayahNumber == word.ayahNumber && it.surahId == word.surahId }) to++
    var start = Long.MAX_VALUE; var end = Long.MIN_VALUE
    for (at in from..to) for (each in frames[at].words) if (each.ayahNumber == word.ayahNumber) { start = minOf(start, each.startMs); end = maxOf(end, each.endMs) }
    return TelevisionSpot(word.ayahNumber, if (end <= start) 0f else ((timeMs - start).toFloat() / (end - start)).coerceIn(0f, 1f))
}
