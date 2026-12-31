package com.ruttilat.studio.data

/** How long a verse takes to say, beside the others: its letters that are heard, and what is drawn out in it. */
internal fun spokenWeight(text: String): Float {
    fun letter(at: Int) = text.getOrNull(at)?.let { it in 'ء'..'غ' || it in 'ف'..'ي' || it == 'ٱ' } == true
    var weight = 0f
    text.forEachIndexed { at, sign -> weight += when (sign) {
        // An alif that only joins is not heard, and neither is a lam that melts into the letter after it: it carries no sign of its own.
        'ٱ' -> 0f
        'ل' -> if (letter(at + 1)) 0f else 1f
        'آ' -> 4f
        in 'ء'..'غ', in 'ف'..'ي' -> 1f
        // A long vowel written small over its letter, a doubled letter, and the sign that a vowel is drawn out.
        'ٰ', 'ۥ', 'ۦ' -> 1f
        'ّ' -> .8f
        'ٓ' -> 3f
        else -> 0f
    } }
    // At a stop the vowel before the last letter is drawn out as well, as in the end of the basmalah.
    val end = text.indices.lastOrNull(::letter) ?: return 1f
    if (end > 0 && (text[end - 1] == 'ٰ' || text[end - 1] in "اوي")) weight += 2f
    return weight.coerceAtLeast(1f)
}

/** A silence in the recitation, or a place where the voice only sinks. [rest] says how much of a pause it is, and [saidBefore] how long was recited until there. */
private class Pause(val fromMs: Long, val untilMs: Long, val rest: Long, val saidBefore: Long = 0)

/**
 * Draws a layer for everything that a person has not placed themself: at pauses of the voice, and at such as leave every verse the time its words need.
 * What was set by hand stays and says where the rest can be. Nothing drawn here is a published time, and all of it is marked as waiting to be heard.
 * Where the voice does not pause often enough, the layers are drawn by the length of the words alone, so there is always something to correct.
 */
internal fun TimingLayers.draw(sound: VoiceLevels, fromMs: Long, untilMs: Long, weight: (TimingLayer) -> Float): TimingLayers? {
    val made = layers.toMutableList()
    var at = 0
    var drawn = false
    while (at < layers.size) {
        if (layers[at].placed && layers[at].sure) { at++; continue }
        // A beginning that a person has set stays where it is, and what comes before it ends there.
        fun fixed(index: Int) = layers[index].sure && !layers[index].empty
        var last = at
        while (last + 1 < layers.size && !fixed(last + 1)) last++
        val prior = layers.getOrNull(at - 1)?.takeIf { it.placed && it.sure }
        val earliest = prior?.endMs ?: (made.getOrNull(at - 1)?.let { it.endMs ?: it.startMs } ?: 0L)
        val from = if (fixed(at)) layers[at].startMs!! else if (prior?.joined == true) earliest else if (earliest > fromMs) sound.voiceAfter(earliest) else sound.voiceFrom(fromMs)
        val until = layers.getOrNull(last + 1)?.startMs?.let { next -> sound.voiceUntil(next).coerceAtLeast(from) } ?: maxOf(untilMs, from)
        val units = (at..last).groupBy { layers[it].verse }.values.toList()
        val places = places(sound, from, until, units.map { unit -> unit.sumOf { weight(layers[it]).toDouble() }.toFloat() }, LEAST_VERSE_MS)
        if (places != null) units.forEachIndexed { index, unit ->
            val (start, end) = places[index]
            // Words are said without a rest between them more often than not, so inside a verse their length counts most.
            val inner = if (unit.size == 1) listOf(start to end) else places(sound, start, end, unit.map { weight(layers[it]) }, LEAST_LAYER_MS, alone = unit.any { layers[it].words?.let { words -> words.first == words.last } == true })
                ?: byLength(sound, start, end, unit.map { weight(layers[it]) })
            unit.forEachIndexed { part, layer -> made[layer] = layers[layer].copy(startMs = inner[part].first, endMs = inner[part].second, sure = false) }
            drawn = true
        }
        at = last + 1
    }
    if (!drawn) return null
    // Where layers are to meet, each lasts until the next one begins, unless a long rest lies between them.
    val met = made.mapIndexed { index, layer -> val next = made.getOrNull(index + 1)
        if (layer.sure && layer.placed || !layer.placed || next?.startMs == null) layer.copy(joined = layer.joined && next?.startMs == layer.endMs)
        else if (joins && next.startMs - layer.endMs!! <= 2_500 || next.startMs == layer.endMs && layer.verse == next.verse) layer.copy(endMs = next.startMs, joined = joins) else layer.copy(joined = false) }
    return copy(layers = met).takeIf { it.valid }
}

/** Where parts of these lengths may meet inside a layer that has its place, or null where it has none. */
internal fun TimingLayer.edgesFor(sound: VoiceLevels?, weights: List<Float>): List<Long>? = if (!placed || endMs!! - startMs!! < weights.size * 20) null
    else (if (weights.size < 2) null else byLength(sound ?: VoiceLevels(FloatArray(0), 0), startMs, endMs, weights).dropLast(1).map { it.second })

/** Moments for parts of these lengths where the voice does not say where they meet. */
private fun byLength(sound: VoiceLevels, fromMs: Long, untilMs: Long, weights: List<Float>): List<Pair<Long, Long>> {
    val whole = weights.sum().coerceAtLeast(1e-3f)
    val room = untilMs - fromMs
    val least = minOf(LEAST_LAYER_MS, room / weights.size)
    var said = 0f
    val edges = ArrayList<Long>().apply { add(fromMs) }
    weights.dropLast(1).forEachIndexed { index, weight ->
        said += weight
        val plain = fromMs + (room * (said / whole)).toLong()
        val near = sound.beginningNear(plain, minOf(180L, room / weights.size / 3))
        edges += near.coerceIn(edges.last() + least, maxOf(edges.last() + least, untilMs - least * (weights.size - 1 - index)))
    }
    edges += untilMs
    return edges.zipWithNext()
}

private fun places(sound: VoiceLevels, fromMs: Long, untilMs: Long, weights: List<Float>, leastMs: Long, alone: Boolean = false): List<Pair<Long, Long>>? {
    if (untilMs - fromMs < weights.size * leastMs) return null
    if (weights.size == 1) return listOf(fromMs to untilMs)
    return (if (alone) null else atPauses(sound, fromMs, untilMs, weights)) ?: byLength(sound, fromMs, untilMs, weights)
}

/** Null where the voice does not pause often enough between these moments. */
private fun atPauses(sound: VoiceLevels, fromMs: Long, untilMs: Long, weights: List<Float>): List<Pair<Long, Long>>? {
    val step = sound.stepMs
    val first = ((fromMs - sound.fromMs) / step).toInt().coerceAtLeast(0)
    val last = ((untilMs - sound.fromMs) / step).toInt().coerceAtMost(sound.levels.size)
    if (last - first < weights.size * (400 / step)) return null
    val levels = sound.levels.copyOfRange(first, last)
    val found = pausesIn(levels, weights.size - 1, fromMs, step)
    if (found.size < weights.size - 1) return null
    // How long the reciter has spoken until each of them, without his rests.
    var rested = 0L
    val pauses = found.map { pause -> Pause(pause.fromMs, pause.untilMs, pause.rest, pause.fromMs - fromMs - rested).also { rested += pause.untilMs - pause.fromMs } }
    val said = (last - first) * step - rested
    val whole = weights.sum()
    val wanted = weights.map { it / whole * said }
    val usual = pauses.map { it.rest }.sortedDescending().getOrElse(weights.size - 2) { 120 }.coerceAtLeast(90)
    // What it costs to end the verses so far at each pause. A verse may take longer or shorter than its letters say, and a verse rarely ends without a rest.
    fun differs(verse: Int, spoken: Long): Float { val by = (spoken - wanted[verse]) / (wanted[verse] * .3f + 700f); return by * by }
    fun rests(pause: Pause): Float { val missing = 1f - (pause.rest.toFloat() / usual).coerceAtMost(1f); return missing * missing * 2.2f }
    val count = pauses.size
    val none = Float.MAX_VALUE / 4
    var cost = FloatArray(count) { differs(0, pauses[it].saidBefore) + rests(pauses[it]) }
    val came = Array(weights.size) { IntArray(count) { -1 } }
    for (verse in 1 until weights.size - 1) {
        val next = FloatArray(count) { none }
        val reach = (wanted[verse] * 3.2f + 6_000f).toLong()
        for (at in verse until count) {
            var best = none
            var from = -1
            var before = at - 1
            while (before >= verse - 1) {
                val spoken = pauses[at].saidBefore - pauses[before].saidBefore
                if (spoken > reach) break
                val sum = cost[before] + differs(verse, spoken)
                if (spoken >= LEAST_VERSE_MS && sum < best) { best = sum; from = before }
                before--
            }
            if (from >= 0) { next[at] = best + rests(pauses[at]); came[verse][at] = from }
        }
        cost = next
    }
    val ends = ArrayList<Pause>()
    if (weights.size > 1) {
        var at = (weights.size - 2 until count).minByOrNull { if (cost[it] >= none) none else cost[it] + differs(weights.lastIndex, said - pauses[it].saidBefore) }?.takeIf { cost[it] < none } ?: return null
        for (verse in weights.size - 2 downTo 0) { ends += pauses[at]; at = came[verse][at] }
        ends.reverse()
    }
    var starts = fromMs
    return weights.indices.map { verse ->
        val pause = ends.getOrNull(verse)
        // The last letter dies away and the first one rises, so a little of the rest is left to each of the two.
        val quiet = pause?.let { it.untilMs - it.fromMs } ?: 0
        val end = maxOf(if (pause == null) untilMs else pause.fromMs + minOf(80, quiet / 3), starts + LEAST_LAYER_MS)
        (starts to end).also { starts = maxOf(if (pause == null) untilMs else pause.untilMs - minOf(30, quiet / 4), end) }
    }.takeIf { all -> all.all { (start, end) -> end > start && end <= untilMs } && all.zipWithNext().all { (a, b) -> a.second <= b.first } }
}

/** Every pause of the voice, in order. Where a hall still sounds while the reciter breathes and too few silences are left, the places where the voice sinks count as well. */
private fun pausesIn(levels: FloatArray, needed: Int, fromMs: Long, step: Long): List<Pause> {
    val smooth = levels.averaged(3)
    val sorted = smooth.copyOf().also { it.sort() }
    val floor = sorted[(sorted.size * .04f).toInt()]
    val loud = sorted[(sorted.size * .85f).toInt().coerceAtMost(sorted.lastIndex)]
    if (loud <= floor) return emptyList()
    // The breath and the hall around the reciter are never silent, so what counts as a pause is measured in this recitation itself.
    val silences = listOf(.07f, .12f, .2f, .3f).map { share -> silences(smooth, floor + (loud - floor) * share, fromMs, step) }.let { all -> all.firstOrNull { it.size >= needed * 2 } ?: all.last() }
    if (silences.size >= needed * 2) return silences
    val broad = levels.averaged(9)
    val reach = (900 / step).toInt()
    val sinks = ArrayList<Pause>()
    var at = reach / 3
    while (at < broad.size - reach / 3) {
        val near = maxOf(0, at - reach / 4)..minOf(broad.lastIndex, at + reach / 4)
        if (near.minBy { broad[it] } == at) {
            val before = (maxOf(0, at - reach)..at).maxOf { broad[it] }
            val after = (at..minOf(broad.lastIndex, at + reach)).maxOf { broad[it] }
            val depth = 1f - broad[at] / minOf(before, after).coerceAtLeast(1e-6f)
            if (depth > .16f) sinks += Pause(fromMs + at * step, fromMs + at * step, (depth * 220).toLong())
        }
        at++
    }
    return (silences + sinks.filter { sink -> silences.none { sink.fromMs in it.fromMs - 250..it.untilMs + 250 } }).sortedBy { it.fromMs }
}

private fun FloatArray.averaged(reach: Int): FloatArray {
    var sum = 0.0
    var count = 0
    for (at in 0..minOf(reach, lastIndex)) { sum += this[at]; count++ }
    return FloatArray(size) { at ->
        (sum / count).toFloat().also {
            if (at + reach + 1 < size) { sum += this[at + reach + 1]; count++ }
            if (at - reach >= 0) { sum -= this[at - reach]; count-- }
        }
    }
}

private fun silences(levels: FloatArray, quiet: Float, fromMs: Long, step: Long): List<Pause> {
    val found = ArrayList<Pause>()
    var began = -1
    for (at in 0..levels.size) {
        val still = at < levels.size && levels[at] < quiet
        if (still && began < 0) began = at
        if (!still && began >= 0) {
            // What is quiet before the first word and after the last is no pause between two verses.
            if ((at - began) * step >= 110 && began > 0 && at < levels.size) found += Pause(fromMs + began * step, fromMs + at * step, (at - began) * step)
            began = -1
        }
    }
    return found
}

/** Where the next verse begins once one has ended at [timeMs]. A person ends a verse a little early now and then, so the last of its voice is passed over. */
internal fun VoiceLevels.voiceAfter(timeMs: Long): Long {
    val quiet = (levels.maxOrNull() ?: 0f) * .06f
    val start = ((timeMs - fromMs) / stepMs).toInt().coerceIn(0, levels.size)
    val rest = (200 / stepMs).toInt()
    val still = (start..minOf(start + (900 / stepMs).toInt(), levels.size - rest)).firstOrNull { at -> (at until at + rest).all { levels[it] <= quiet } }
    return voiceFrom(if (still == null) timeMs else fromMs + still * stepMs)
}

/** Where the voice first rises after a moment, so that a range begins with the recitation and not with the silence before it. */
internal fun VoiceLevels.voiceFrom(timeMs: Long): Long {
    val start = ((timeMs - fromMs) / stepMs).toInt().coerceIn(0, levels.size)
    val loud = levels.maxOrNull() ?: 0f
    val at = (start until levels.size).firstOrNull { levels[it] > loud * .06f } ?: return timeMs
    return (fromMs + at * stepMs - 60).coerceAtLeast(timeMs)
}
internal fun VoiceLevels.voiceUntil(timeMs: Long): Long {
    val end = ((timeMs - fromMs) / stepMs).toInt().coerceIn(0, levels.size)
    val loud = levels.maxOrNull() ?: 0f
    val at = (end - 1 downTo 0).firstOrNull { levels[it] > loud * .04f } ?: return timeMs
    return (fromMs + at * stepMs + 200).coerceAtMost(timeMs)
}
