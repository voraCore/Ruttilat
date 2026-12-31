package com.ruttilat.studio.data

import kotlin.math.ceil
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * How the verses are divided into what is shown at one time. For a verse, [cuts] holds the places in it, counted from zero over the words
 * as they are heard, where another part begins after the first. A verse in [joined] goes on in the frame the verse before it ends in.
 */
data class Division(val cuts: Map<Int, Set<Int>> = emptyMap(), val joined: Set<Int> = emptySet()) {
    fun of(ayah: Int): Set<Int> = cuts[ayah].orEmpty()
    fun with(ayah: Int, places: Set<Int>) = copy(cuts = if (places.isEmpty()) cuts - ayah else cuts + (ayah to places.toSortedSet()))
    fun joining(ayah: Int, join: Boolean) = copy(joined = if (join) joined + ayah else joined - ayah)
}

/** The quick ways to divide a verse. None of them cuts inside a word, and none invents a time. */
internal enum class QuickDivision { STOPS, PAUSES, WORDS, EQUAL, WHOLE }

private fun StudioProject.places(): List<Triple<TimedWord, Int, Int>> {
    val said = HashMap<Int, Int>()
    return frames.flatMap { frame -> frame.words.mapIndexed { index, word -> Triple(word, index, (said[word.ayahNumber] ?: 0).also { said[word.ayahNumber] = it + 1 }) } }
}

/** The division the frames of the project show now. */
internal fun StudioProject.division(): Division {
    val cuts = HashMap<Int, MutableSet<Int>>()
    val joined = mutableSetOf<Int>()
    places().forEach { (word, index, place) -> if (place == 0) { if (index > 0) joined += word.ayahNumber } else if (index == 0) cuts.getOrPut(word.ayahNumber) { sortedSetOf() } += place }
    return Division(cuts, joined)
}

/** The project with its verses divided so. A part that has no time of its own yet stays with the part before it. */
internal fun StudioProject.withDivision(division: Division): StudioProject {
    if (frames.isEmpty() || division == division()) return this
    val groups = mutableListOf<MutableList<TimedWord>>()
    places().forEach { (word, _, place) ->
        val before = groups.lastOrNull()?.last()
        val begins = before == null || if (place == 0) word.ayahNumber !in division.joined else place in division.of(word.ayahNumber) && (before.startMs != word.startMs || before.endMs != word.endMs)
        if (begins) groups += mutableListOf(word) else groups.last() += word
    }
    val known = frames.associateBy { it.words }
    return copy(frames = groups.map { words -> known[words] ?: StudioFrame(words = words, startMs = words.first().startMs, endMs = words.maxOf { it.endMs }) })
}

/** The words of each part, by their places in the verse. */
internal fun VerseTiming.partsAt(cuts: Set<Int>): List<IntRange> = (listOf(0) + cuts.filter { it in 1..clocks.lastIndex }.sorted()).let { from -> from.mapIndexed { index, first -> first until (from.getOrNull(index + 1) ?: clocks.size) } }

/** The verse as if every part of it were one word: what times words then times parts, by a tap or by an edge. */
internal fun VerseTiming.byParts(parts: List<IntRange>): VerseTiming = parts.mapIndexed { index, part -> WordClock(index + 1, clocks[part.first].startMs, clocks[part.last].endMs) }.let { copy(count = it.size, clocks = it, published = it) }

/** The times of the parts, given to the words in them. Words of one part share its time, because nobody has measured more. */
internal fun VerseTiming.withParts(timed: VerseTiming, parts: List<IntRange>): VerseTiming =
    if (timed.clocks.size != parts.size) this else copy(clocks = parts.flatMapIndexed { index, part -> part.map { place -> clocks[place].copy(startMs = timed.clocks[index].startMs, endMs = timed.clocks[index].endMs) } })

/** Signs over the text where the reciter may stop, or must. Where he should not, no part ends. */
private val stops = setOf('\u06D6', '\u06D7', '\u06D8', '\u06DA')
internal fun mayStopAfter(text: String): Boolean = text.trimEnd().takeLast(3).any { it in stops }

/** The places after which the text may be left, from one word to the next. */
internal fun VerseTiming.stopPlaces(text: (Int) -> String): Set<Int> = (1..clocks.lastIndex).filter { clocks[it].word == clocks[it - 1].word + 1 && mayStopAfter(text(clocks[it - 1].word)) }.toSet()

/** The places where the reciter is silent for [leastMs] or longer, as the sound itself shows. Only words with times can say where that is. */
internal fun VerseTiming.pausePlaces(sound: VoiceLevels?, leastMs: Long = 250): Set<Int> {
    val places = (1..clocks.lastIndex).filter(::hasOwnTime)
    val apart = places.filter { clocks[it].startMs - clocks[it - 1].endMs >= leastMs }
    // One silence parts two words only: those whose meeting is nearest to an end of it.
    val still = if (sound == null) emptyList() else places.mapNotNull { place -> sound.silenceNear(clocks[place].startMs)?.takeIf { it.last - it.first >= leastMs }?.let { place to it } }
        .groupBy({ it.second }, { it.first }).map { (silence, near) -> near.minBy { place -> minOf(kotlin.math.abs(clocks[place].startMs - silence.first), kotlin.math.abs(clocks[place].startMs - silence.last)) } }
    return (apart + still).toSet()
}

/** The whole time the voice is still around a moment, or null where it is not. */
internal fun VoiceLevels.silenceNear(timeMs: Long, reachMs: Long = 150): LongRange? {
    val quiet = (levels.maxOrNull() ?: return null) * .05f
    val centre = ((timeMs - fromMs) / stepMs).toInt()
    val reach = (reachMs / stepMs).toInt()
    val at = (centre - reach..centre + reach).filter { it in levels.indices && levels[it] < quiet }.minByOrNull { kotlin.math.abs(it - centre) } ?: return null
    var from = at
    var until = at
    while (from > 0 && levels[from - 1] < quiet) from--
    while (until < levels.lastIndex && levels[until + 1] < quiet) until++
    return fromMs + from * stepMs..fromMs + (until + 1) * stepMs
}

/** Parts of [most] words or fewer, as even as they can be, and parted where the text may be left when such a place is near. */
internal fun evenParts(count: Int, most: Int, good: Set<Int>): Set<Int> {
    val limit = most.coerceAtLeast(1)
    val parts = ceil(count / limit.toDouble()).toInt()
    if (parts <= 1) return emptySet()
    val ideal = count / parts.toDouble()
    // The best way to reach every place, one part more at a time. A short verse has few places, so all of them are looked at.
    val cost = DoubleArray(count + 1) { Double.MAX_VALUE }.also { it[0] = 0.0 }
    val from = IntArray(count + 1)
    for (end in 1..count) for (start in maxOf(0, end - limit) until end) {
        if (cost[start] == Double.MAX_VALUE) continue
        val length = end - start
        val worth = cost[start] + ideal * .6 + (length - ideal) * (length - ideal) / ideal + if (end < count && end !in good) ideal * .8 else 0.0
        if (worth < cost[end]) { cost[end] = worth; from[end] = start }
    }
    return buildSet { var place = from[count]; while (place > 0) { add(place); place = from[place] } }
}

/** [count] parts of nearly the same number of words. */
internal fun equalParts(words: Int, count: Int): Set<Int> = count.coerceIn(1, words.coerceAtLeast(1)).let { parts -> (1 until parts).map { (it * words / parts.toDouble()).roundToInt() }.toSet() }

/** Where the same words begin parts after some were added to the verse or taken from it: what comes after the change moves with it. */
internal fun movedCuts(cuts: Set<Int>, before: List<WordClock>, after: List<WordClock>): Set<Int> {
    if (cuts.isEmpty() || before.size == after.size) return cuts
    val same = before.zip(after).takeWhile { (a, b) -> a.word == b.word }.size
    return cuts.map { if (it < same) it else it + after.size - before.size }.filter { it in 1..after.lastIndex }.toSet()
}

internal fun encodeDivision(division: Division): JSONObject = JSONObject().put("joined", JSONArray(division.joined.sorted())).put("cuts", JSONObject().apply { division.cuts.forEach { (ayah, places) -> put(ayah.toString(), JSONArray(places.sorted())) } })
internal fun decodeDivision(json: JSONObject): Division {
    fun JSONArray.numbers() = (0 until length()).map(::getInt).toSet()
    return Division(json.getJSONObject("cuts").let { all -> all.keys().asSequence().associate { it.toInt() to all.getJSONArray(it).numbers() } }, json.getJSONArray("joined").numbers())
}
