package com.ruttilat.studio.data

import org.json.JSONArray
import org.json.JSONObject

/** Shorter than any verse, so two touches that come together cannot leave one without a sound. */
internal const val LEAST_VERSE_MS = 250L
/** A single word may be much shorter than a verse. */
internal const val LEAST_LAYER_MS = 60L

/**
 * One piece of the recitation and where it is heard: a verse, or the words of a verse that a person parted from the rest of it. One that has only
 * begun has no end yet. What was only drawn from the pauses of the voice is not [sure] until a person has agreed to it or moved it.
 */
internal data class TimingLayer(
    val verse: Int,
    /** The words it is about, counted from one. Null is the whole verse. */
    val words: IntRange? = null,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val sure: Boolean = true,
    /** It ends where the next one begins, and the two stay together when either is moved. */
    val joined: Boolean = false,
) {
    val placed: Boolean get() = startMs != null && endMs != null
    val begun: Boolean get() = startMs != null && endMs == null
    val empty: Boolean get() = startMs == null
    val leastMs: Long get() = if (words == null) LEAST_VERSE_MS else LEAST_LAYER_MS
}

/**
 * The verses of a range while a person times them on a recording. Every one of them can be given its place at any moment and in any order. What a person
 * sets is exact. A layer that was only drawn gives way to it, and one that a person set is never moved by another unless the two are [TimingLayer.joined].
 * Verse 0 is the basmalah before the surah. A time that no layer covers belongs to no verse: a silence, a bow, a supplication.
 */
internal data class TimingLayers(val layers: List<TimingLayer>, val lengthMs: Long,
    /** How new layers meet: the end of one is the beginning of the next, or each has an end of its own. */
    val joins: Boolean = false) {
    val verses: List<Int> get() = layers.map { it.verse }.distinct()
    val placed: Int get() = layers.count { it.placed }
    val complete: Boolean get() = layers.all { it.placed }
    val untouched: Boolean get() = layers.all { it.empty }
    /** Layers that still wait for a person to hear them. */
    val drawn: Int get() = layers.count { it.placed && !it.sure }
    val nextEmpty: Int? get() = layers.indexOfFirst { !it.placed }.takeIf { it >= 0 }
    val lastPlacedMs: Long get() = layers.maxOfOrNull { it.endMs ?: it.startMs ?: 0L } ?: 0L

    fun of(verse: Int): List<IndexedValue<TimingLayer>> = layers.withIndex().filter { it.value.verse == verse }
    fun isDivided(verse: Int): Boolean = layers.any { it.verse == verse && it.words != null }
    /** It says words of its verse that were said before. */
    fun isRepeat(index: Int): Boolean = layers[index].let { layer -> layer.words != null && layers.take(index).any { it.verse == layer.verse && it.words != null && layer.words.last <= it.words.last } }

    /** The layer heard at a moment of the recording, and none where nothing is recited. */
    fun at(timeMs: Long): Int? = layers.indexOfLast { it.startMs != null && it.startMs <= timeMs }.takeIf { it >= 0 && (layers[it].endMs ?: Long.MAX_VALUE) > timeMs }

    private fun before(index: Int) = (index - 1 downTo 0).firstOrNull { !layers[it].empty }
    private fun after(index: Int) = (index + 1..layers.lastIndex).firstOrNull { !layers[it].empty }

    /** This layer begins at [atMs]. Null where that would push away what a person set. An end that is not after it is taken away and waits to be set again. */
    fun begin(index: Int, atMs: Long): TimingLayers? {
        val layer = layers.getOrNull(index) ?: return null
        val time = atMs.coerceIn(0, lengthMs)
        if (time + layer.leastMs > lengthMs) return null
        val end = layer.endMs?.takeIf { it - time >= layer.leastMs }
        val linked = layers.getOrNull(index - 1)?.takeIf { it.joined && !it.empty } != null
        return put(index, layer.copy(startMs = time, endMs = end, sure = true, joined = layer.joined && end != null), linked)
    }

    /** This layer ends at [atMs]. Where layers meet, the next one begins there when it has no place yet. */
    fun end(index: Int, atMs: Long): TimingLayers? {
        val layer = layers.getOrNull(index) ?: return null
        val start = layer.startMs ?: return null
        val time = atMs.coerceAtMost(lengthMs)
        if (time - start < layer.leastMs) return null
        val next = layers.getOrNull(index + 1)
        val opens = joins && next?.empty == true && lengthMs - time >= next.leastMs && (after(index)?.let { layers[it].startMs!! - time >= next.leastMs } ?: true)
        val made = put(index, layer.copy(endMs = time, sure = true, joined = layer.joined || opens), linked = false) ?: return null
        return if (!opens) made else made.copy(layers = made.layers.toMutableList().also { it[index + 1] = it[index + 1].copy(startMs = time, sure = true) })
    }

    /** The same for a finger that drags an edge: it goes as far as there is room. */
    fun dragStart(index: Int, toMs: Long): TimingLayers {
        val layer = layers.getOrNull(index)?.takeIf { !it.empty } ?: return this
        val prior = before(index)?.let { at -> layers[at].let { it.startMs!! + it.leastMs } } ?: 0L
        return begin(index, toMs.coerceIn(minOf(prior, layer.startMs!!), maxOf(prior, (layer.endMs ?: lengthMs) - layer.leastMs))) ?: this
    }
    fun dragEnd(index: Int, toMs: Long): TimingLayers {
        val layer = layers.getOrNull(index)?.takeIf { it.placed } ?: return this
        val next = after(index)?.let { at -> layers[at].let { (it.endMs ?: lengthMs) - it.leastMs } } ?: lengthMs
        val least = layer.startMs!! + layer.leastMs
        return end(index, toMs.coerceIn(least, maxOf(least, next))) ?: this
    }
    /** The whole layer earlier or later, as far as its neighbours leave room. */
    fun shift(index: Int, byMs: Long): TimingLayers {
        val layer = layers.getOrNull(index)?.takeIf { it.placed } ?: return this
        val least = before(index)?.let { layers[it].endMs ?: (layers[it].startMs!! + layers[it].leastMs) } ?: 0L
        val most = after(index)?.let { layers[it].startMs!! } ?: lengthMs
        val by = byMs.coerceIn(minOf(0L, least - layer.startMs!!), maxOf(0L, most - layer.endMs!!))
        if (by == 0L) return this
        return copy(layers = layers.mapIndexed { at, one -> when {
            at == index -> one.copy(startMs = layer.startMs + by, endMs = layer.endMs + by, sure = true, joined = false)
            at == index - 1 -> one.copy(joined = false)
            else -> one
        } })
    }

    /** Puts one layer and lets its neighbours make room. [linked] says that the one before ends where this one begins. */
    private fun put(index: Int, layer: TimingLayer, linked: Boolean): TimingLayers? {
        val made = layers.toMutableList().also { it[index] = layer }
        // Backwards: whoever is before ends no later than this begins.
        var at = index
        var meets = linked
        while (true) {
            val prior = (at - 1 downTo 0).firstOrNull { !made[it].empty } ?: break
            val limit = made[at].startMs!!
            val one = made[prior]
            val touching = meets && prior == at - 1
            val end = if (one.endMs == null || touching || one.endMs > limit) limit else one.endMs
            meets = false
            if (one.endMs == end) break
            val length = (one.endMs ?: limit) - one.startMs!!
            if (end - one.startMs >= one.leastMs && (one.sure || end - one.startMs >= length * 2 / 5)) {
                made[prior] = one.copy(endMs = end, joined = one.joined && prior == at - 1 || one.endMs == null && joins && prior == at - 1)
                break
            }
            if (one.sure) return null
            val floor = (prior - 1 downTo 0).firstOrNull { made[it].sure && !made[it].empty }?.let { made[it].endMs ?: (made[it].startMs!! + made[it].leastMs) } ?: 0L
            val start = (end - length).coerceAtLeast(floor)
            if (end - start < one.leastMs) return null
            made[prior] = one.copy(startMs = start, endMs = end)
            meets = prior > 0 && made[prior - 1].joined
            at = prior
        }
        // Forwards: whoever is after begins no earlier than this ends.
        at = index
        while (true) {
            val next = (at + 1..made.lastIndex).firstOrNull { !made[it].empty } ?: break
            val here = made[at]
            val limit = here.endMs ?: (here.startMs!! + here.leastMs)
            val one = made[next]
            val start = if (here.joined && next == at + 1 && here.endMs != null) limit else maxOf(one.startMs!!, limit)
            if (one.startMs == start) break
            if (one.endMs == null) { if (lengthMs - start < one.leastMs) return null; made[next] = one.copy(startMs = start); at = next; continue }
            val length = one.endMs - one.startMs!!
            if (one.endMs - start >= one.leastMs && (one.sure || one.endMs - start >= length * 2 / 5)) { made[next] = one.copy(startMs = start); break }
            if (one.sure) return null
            val ceiling = (next + 1..made.lastIndex).firstOrNull { made[it].sure && !made[it].empty }?.let { made[it].startMs!! } ?: lengthMs
            val end = (start + length).coerceAtMost(ceiling)
            if (end - start < one.leastMs) return null
            made[next] = one.copy(startMs = start, endMs = end)
            at = next
        }
        return copy(layers = made)
    }

    fun agree(index: Int): TimingLayers = change(index) { it.copy(sure = true) }
    fun agreeToAll(): TimingLayers = copy(layers = layers.map { it.copy(sure = true) })
    private fun change(index: Int, make: (TimingLayer) -> TimingLayer) = copy(layers = layers.mapIndexed { at, one -> if (at == index) make(one) else one })

    /** Its place is taken away, and it waits to be timed again. */
    fun clear(range: IntRange): TimingLayers = copy(layers = layers.mapIndexed { at, one -> when {
        at in range -> one.copy(startMs = null, endMs = null, sure = true, joined = false)
        at == range.first - 1 -> one.copy(joined = false)
        else -> one
    } })
    /** Everything that was only drawn is taken away. */
    fun withoutDrawn(): TimingLayers = copy(layers = layers.mapIndexed { at, one -> when {
        one.placed && !one.sure -> one.copy(startMs = null, endMs = null, sure = true, joined = false)
        layers.getOrNull(at + 1)?.let { it.placed && !it.sure } == true -> one.copy(joined = false)
        else -> one
    } })

    /** The two are tied: this one lasts until the next begins. */
    fun join(index: Int): TimingLayers {
        val next = layers.getOrNull(index + 1)?.startMs ?: return this
        return change(index) { if (it.startMs == null) it else it.copy(endMs = next, joined = true) }
    }
    /** Each gets its own edge. What the voice leaves silent between them belongs to neither, as far as the [sound] shows it. */
    fun part(index: Int, sound: VoiceLevels?): TimingLayers {
        val layer = layers.getOrNull(index) ?: return this
        val next = layers.getOrNull(index + 1)
        val end = layer.endMs
        if (end == null || next?.startMs == null || sound == null) return change(index) { it.copy(joined = false) }
        val quiet = if (next.startMs - end > 40) null else sound.quietAround(end)
        return copy(layers = layers.mapIndexed { at, one -> when {
            at == index -> one.copy(joined = false, endMs = quiet?.first?.takeIf { it - layer.startMs!! >= layer.leastMs } ?: end)
            at == index + 1 && quiet != null && (next.endMs ?: lengthMs) - quiet.last >= next.leastMs -> one.copy(startMs = quiet.last)
            else -> one
        } })
    }
    fun joinAll(): TimingLayers = layers.indices.fold(copy(joins = true)) { all, index -> if (all.layers[index].placed && all.layers.getOrNull(index + 1)?.empty == false) all.join(index) else all }
    fun partAll(sound: VoiceLevels?): TimingLayers = layers.indices.fold(copy(joins = false)) { all, index -> all.part(index, sound) }

    /** Every beginning goes to the place beside it where the voice really begins, as the sound shows it. */
    fun settle(sound: VoiceLevels): TimingLayers = layers.indices.fold(this) { all, index ->
        val layer = all.layers[index]
        if (layer.empty) all else all.begin(index, sound.beginningNear(layer.startMs!!, if (layer.words == null) 220 else 90))?.let { moved -> if (moved.layers[index].endMs == null && layer.endMs != null) all else moved.change(index) { it.copy(sure = layer.sure) } } ?: all
    }

    /** The verse is parted before [word]: what stands from there on is a layer of its own. Its beginning is [atMs] where that is known. */
    fun cut(index: Int, word: Int, count: Int, atMs: Long?, sure: Boolean): TimingLayers {
        val layer = layers.getOrNull(index) ?: return this
        val words = layer.words ?: 1..count
        if (word <= words.first || word > words.last) return this
        val time = atMs?.takeIf { layer.startMs != null && it - layer.startMs >= LEAST_LAYER_MS && (layer.endMs ?: after(index)?.let { next -> layers[next].startMs!! } ?: lengthMs) - it >= LEAST_LAYER_MS }
        val first = layer.copy(words = words.first until word, endMs = time, sure = layer.sure && (sure || time == null), joined = time != null && joins)
        val second = layer.copy(words = word..words.last, startMs = time, endMs = layer.endMs.takeIf { time != null }, sure = layer.sure && (sure || time == null), joined = layer.joined && time != null)
        return copy(layers = layers.take(index) + first + second + layers.drop(index + 1))
    }
    /**
     * The layer in several parts: each begins at one of [words]. [edges] are the moments where they meet, as far as anybody can guess them. They wait to be
     * heard. Single words follow one another without a rest, so those meet.
     */
    fun parted(index: Int, words: List<Int>, count: Int, edges: List<Long>?): TimingLayers {
        val layer = layers.getOrNull(index) ?: return this
        val all = layer.words ?: 1..count
        val begins = (listOf(all.first) + words.filter { it > all.first && it <= all.last }).distinct().sorted()
        if (begins.size < 2) return this
        val times = edges?.takeIf { layer.placed && it.size == begins.size - 1 }?.let { listOf(layer.startMs!!) + it + layer.endMs!! }?.takeIf { it.zipWithNext().all { (a, b) -> b - a >= 1 } }
        val single = begins.size == all.last - all.first + 1
        val parts = begins.mapIndexed { at, first -> TimingLayer(layer.verse, first..((begins.getOrNull(at + 1) ?: (all.last + 1)) - 1), times?.get(at) ?: layer.startMs.takeIf { at == 0 }, times?.get(at + 1), sure = times == null,
            joined = if (at == begins.lastIndex) layer.joined && times != null else times != null && (joins || single)) }
        return copy(layers = layers.take(index) + parts + layers.drop(index + 1))
    }
    /** Joins this layer with the next one of the same verse. */
    fun merge(index: Int, count: Int): TimingLayers {
        val layer = layers.getOrNull(index) ?: return this
        val next = layers.getOrNull(index + 1)?.takeIf { it.verse == layer.verse } ?: return this
        val words = layer.words ?: return this
        val more = next.words ?: return this
        if (more.first != words.last + 1) return this
        val whole = words.first..more.last
        return copy(layers = layers.take(index) + TimingLayer(layer.verse, whole.takeUnless { it == 1..count && layers.count { one -> one.verse == layer.verse } == 2 },
            layer.startMs ?: next.startMs, next.endMs ?: layer.endMs.takeIf { next.startMs == null }, layer.sure && next.sure, next.joined) + layers.drop(index + 2))
    }
    /** The verse is one layer again, from where its first part begins to where its last one ends. What was said again in it is part of it. */
    fun whole(verse: Int): TimingLayers {
        val parts = layers.filter { it.verse == verse }
        if (parts.size < 2 && parts.firstOrNull()?.words == null) return this
        val placed = parts.filter { !it.empty }
        val at = layers.indexOfFirst { it.verse == verse }
        val one = TimingLayer(verse, null, placed.firstOrNull()?.startMs, placed.lastOrNull()?.endMs, parts.all { it.sure }, parts.last().joined && parts.last().placed)
        return copy(layers = layers.take(at) + one + layers.drop(at + parts.size))
    }
    /** The reciter says [words] again after this layer. */
    fun again(index: Int, words: IntRange, count: Int): TimingLayers {
        val layer = layers.getOrNull(index) ?: return this
        val said = (layer.words ?: 1..count).last
        if (words.first < 1 || words.last > said || words.isEmpty()) return this
        val end = layer.endMs
        val next = after(index)?.let { layers[it].startMs!! }
        // The room after it is given to what is said again, up to the next layer.
        val room = if (end != null && next != null && next - end >= LEAST_LAYER_MS * 4) end..next else null
        val more = TimingLayer(layer.verse, words, room?.first, room?.last, sure = room == null)
        return copy(layers = layers.take(index) + layer.copy(words = layer.words ?: 1..count, joined = false) + more + layers.drop(index + 1))
    }
    fun dropRepeat(index: Int, count: Int): TimingLayers {
        if (index !in layers.indices || !isRepeat(index)) return this
        val verse = layers[index].verse
        val left = copy(layers = layers.filterIndexed { at, _ -> at != index }.mapIndexed { at, one -> if (at == index - 1) one.copy(joined = false) else one })
        val rest = left.layers.filter { it.verse == verse }
        return if (rest.size == 1 && rest[0].words == 1..count) left.copy(layers = left.layers.map { if (it.verse == verse) it.copy(words = null) else it }) else left
    }

    /**
     * Other verses than were meant at first. What has its place stays with its verse. With [inOrder] the places go to the new verses one after another,
     * for a range that began at the wrong verse or in the wrong surah.
     */
    fun over(first: Int, last: Int, basmalah: Boolean, inOrder: Boolean): TimingLayers {
        val wanted = (if (basmalah) listOf(0) else emptyList()) + (first..last)
        if (!inOrder) return copy(layers = wanted.flatMap { verse -> layers.filter { it.verse == verse }.ifEmpty { listOf(TimingLayer(verse)) } }.unjoined())
        val places = verses.map { verse -> whole(verse).layers.first { it.verse == verse } }
        // The basmalah is said before the surah alone, so it never takes the place of a verse.
        val said = places.filter { it.verse != 0 }
        val heard = places.firstOrNull { it.verse == 0 }
        return copy(layers = wanted.map { verse -> ((if (verse == 0) heard else said.getOrNull(verse - first)) ?: TimingLayer(verse)).copy(verse = verse, words = null) }.unjoined())
    }
    private fun List<TimingLayer>.unjoined() = mapIndexed { at, one -> if (one.joined && getOrNull(at + 1)?.startMs != one.endMs) one.copy(joined = false) else one }

    /** Verses one after another whose layers all have their places. Each stretch can be kept by itself. */
    fun stretches(): List<IntRange> = buildList {
        var from: Int? = null
        for (verse in verses) {
            val ready = layers.filter { it.verse == verse }.all { it.placed }
            if (ready && from == null) from = verse
            if (!ready && from != null) { add(from..verse - 1); from = null }
        }
        from?.let { add(it..verses.last()) }
        // The basmalah alone is no recitation.
        removeAll { it.last == 0 }
    }
    fun only(range: IntRange): TimingLayers = copy(layers = layers.filter { it.verse in range }.unjoined())

    fun toJson(): JSONObject = JSONObject().put("length", lengthMs).put("joins", joins).put("layers", JSONArray(layers.map { JSONArray(listOf(it.verse, it.words?.first ?: 0, it.words?.last ?: 0, it.startMs ?: -1, it.endMs ?: -1,
        (if (it.sure) 1 else 0) + (if (it.joined) 2 else 0))) }))

    /** Every place is after the one before it, and the words of a verse are all there in their order, however often some of them are said. */
    val valid: Boolean get() {
        if (layers.isEmpty() || lengthMs < 0 || verses.first() < 0 || verses.zipWithNext().any { (a, b) -> b != a + 1 }) return false
        if (layers.zipWithNext().any { (a, b) -> b.verse < a.verse }) return false
        var reached = 0L
        for (layer in layers) {
            if (layer.empty) { if (layer.endMs != null) return false; continue }
            if (layer.startMs!! < reached || layer.startMs > lengthMs || layer.endMs != null && (layer.endMs <= layer.startMs || layer.endMs > lengthMs)) return false
            reached = layer.endMs ?: layer.startMs
        }
        return layers.groupBy { it.verse }.values.all { parts -> if (parts.size == 1 && parts[0].words == null) true else parts.all { it.words != null } &&
            parts.fold(0) { said, part -> if (said < 0 || part.words!!.isEmpty() || part.words.first !in 1..said + 1) -1 else maxOf(said, part.words.last) } > 0 }
    }

    companion object {
        fun of(first: Int, last: Int, basmalah: Boolean, lengthMs: Long, joins: Boolean = false) = TimingLayers(((if (basmalah) listOf(0) else emptyList()) + (first..last)).map { TimingLayer(it) }, lengthMs, joins)

        fun read(json: JSONObject): TimingLayers = (if (json.has("layers")) {
            val rows = json.getJSONArray("layers")
            TimingLayers((0 until rows.length()).map { at -> rows.getJSONArray(at).let { row -> TimingLayer(row.getInt(0), if (row.getInt(1) > 0) row.getInt(1)..row.getInt(2) else null,
                row.getLong(3).takeIf { it >= 0 }, row.getLong(4).takeIf { it >= 0 }, row.getInt(5) and 1 != 0, row.getInt(5) and 2 != 0) } }, json.getLong("length"), json.optBoolean("joins"))
        } else earlier(json)).also { require(it.valid) }

        /** The first form of this file knew verses alone, timed one after another, each ending where the next began. */
        private fun earlier(json: JSONObject): TimingLayers {
            val verses = json.getJSONArray("verses")
            val marks = json.getJSONArray("marks")
            val opened = if (json.has("opened")) json.getLong("opened") else null
            val layers = (0 until verses.length()).map { at -> val mark = marks.optJSONArray(at)
                TimingLayer(verses.getInt(at), null, mark?.getLong(0) ?: opened?.takeIf { at == marks.length() }, mark?.getLong(1), mark == null || mark.getInt(2) == 1) }
            return TimingLayers(layers.mapIndexed { at, one -> if (one.placed && layers.getOrNull(at + 1)?.startMs == one.endMs) one.copy(joined = true) else one }, json.getLong("length"), joins = true)
        }
    }
}

/** Where the voice is silent around a moment that parts two verses: from the last sound before it to the first one after it. */
internal fun VoiceLevels.quietAround(timeMs: Long, reachMs: Long = 1_800): LongRange? {
    val loud = levels.maxOrNull()?.takeIf { it > 0f } ?: return null
    val centre = ((timeMs - fromMs) / stepMs).toInt()
    if (centre !in levels.indices) return null
    val reach = (reachMs / stepMs).toInt()
    val near = 24
    val quiet = loud * .07f
    val still = (maxOf(0, centre - near)..minOf(levels.lastIndex, centre + near)).minBy { levels[it] + kotlin.math.abs(it - centre) * loud * .0002f }
    if (levels[still] > quiet) return null
    var from = still
    while (from > 0 && still - from < reach && levels[from - 1] <= quiet) from--
    var until = still
    while (until < levels.lastIndex && until - still < reach && levels[until + 1] <= quiet) until++
    // The last letter dies away and the first one rises, so a little is left to each.
    val first = fromMs + from * stepMs + 80
    val last = fromMs + until * stepMs - 30
    return if (last - first < 60) null else first..last
}
