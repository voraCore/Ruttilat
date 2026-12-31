package com.ruttilat.studio.data

/**
 * One utterance of a word, timed by hand. Its times run from the moment the publisher begins the verse, so they hold whichever part of
 * the surah a project takes. A word the reciter repeated is there once for every time it is heard.
 */
data class WordClock(val word: Int, val startMs: Long, val endMs: Long)

/** Shorter than any spoken word, so no two starts can meet. */
internal const val LEAST_WORD_MS = 40L

/**
 * The words of one verse while a person times them. Words that have no time of their own yet share what is left of the verse, the way a
 * verse that is timed as a whole does: stopping half way loses nothing and invents nothing.
 */
internal data class VerseTiming(
    val ayah: Int,
    /** How many words the text of the verse has. */
    val count: Int,
    val clocks: List<WordClock>,
    val published: List<WordClock>,
    /** The room its neighbours leave it. */
    val earliestMs: Long,
    val latestMs: Long,
) {
    /** The word being said when the last tap came. It shares its time with every word after it, unless it is the last one. */
    val open: Int get() = clocks.last().let { last -> clocks.indexOfFirst { it.startMs == last.startMs && it.endMs == last.endMs } }
    /** The word the next tap gives a beginning to, or null once every word has its own time. */
    val next: Int? get() = (open + 1).takeIf { it <= clocks.lastIndex }
    val complete: Boolean get() = next == null
    /** Words that still share their time with others. */
    val left: Int get() = if (complete) 0 else clocks.size - open
    val isPublished: Boolean get() = clocks == published
    val startMs: Long get() = clocks.first().startMs
    val endMs: Long get() = clocks.maxOf { it.endMs }

    fun hasOwnTime(index: Int): Boolean = complete || index < open
    fun isRepeat(index: Int): Boolean = clocks.take(index).any { it.word == clocks[index].word }
    /** The occurrence heard at a moment of the verse. */
    fun at(timeMs: Long): Int? = clocks.indexOfLast { it.startMs <= timeMs }.takeIf { it >= 0 && timeMs < endMs }?.let { if (complete || it < open) it else open }

    /** The word after the open one begins at [atMs]. */
    fun tap(atMs: Long): VerseTiming {
        val spoken = open
        if (spoken == clocks.lastIndex) return this
        val end = maxOf(clocks.last().endMs, minOf(atMs + LEAST_WORD_MS, latestMs))
        val time = atMs.coerceIn(clocks[spoken].startMs + LEAST_WORD_MS, maxOf(clocks[spoken].startMs + LEAST_WORD_MS, end - LEAST_WORD_MS))
        return copy(clocks = clocks.mapIndexed { index, clock -> when {
            index < spoken -> clock
            index == spoken -> clock.copy(endMs = time)
            else -> clock.copy(startMs = time, endMs = maxOf(end, time + LEAST_WORD_MS))
        } })
    }

    /** The reciter went back to an earlier word at [atMs]. What he says again is written again, and still waits for its own times. */
    fun repeatFrom(index: Int, atMs: Long): VerseTiming {
        val spoken = open
        if (index !in 0..spoken) return this
        val end = clocks.last().endMs
        val time = atMs.coerceIn(clocks[spoken].startMs + LEAST_WORD_MS, maxOf(clocks[spoken].startMs + LEAST_WORD_MS, end - LEAST_WORD_MS))
        val again = clocks.subList(index, spoken + 1) + clocks.drop(spoken + 1)
        return copy(clocks = clocks.take(spoken) + clocks[spoken].copy(endMs = time) + again.map { it.copy(startMs = time, endMs = maxOf(end, time + LEAST_WORD_MS)) })
    }

    fun dropRepeat(index: Int): VerseTiming {
        if (index !in clocks.indices || !isRepeat(index) || !hasOwnTime(index)) return this
        val gone = clocks[index]
        return copy(clocks = clocks.filterIndexed { i, _ -> i != index }.mapIndexed { i, clock -> if (i == index - 1 && clock.endMs == gone.startMs) clock.copy(endMs = gone.endMs) else clock })
    }

    /** From this word on, everything is timed again. */
    fun openFrom(index: Int): VerseTiming {
        if (index !in clocks.indices || index >= open && !complete) return this
        val from = clocks[index].startMs
        val end = endMs
        return copy(clocks = clocks.mapIndexed { i, clock -> if (i < index) clock else clock.copy(startMs = from, endMs = end) })
    }

    /** Moves where a word begins. The word before it follows when the two touch, and gives way when it would overlap. */
    fun moveStart(index: Int, toMs: Long): VerseTiming {
        if (index !in clocks.indices || !complete && index > open) return this
        val old = clocks[index].startMs
        val least = if (index == 0) earliestMs else clocks[index - 1].startMs + LEAST_WORD_MS
        val most = clocks[index].endMs - LEAST_WORD_MS
        if (least > most) return this
        val time = toMs.coerceIn(least, most)
        return copy(clocks = clocks.mapIndexed { i, clock -> when {
            i == index || !complete && index == open && i > open -> clock.copy(startMs = time)
            i == index - 1 && (clock.endMs == old || clock.endMs > time) -> clock.copy(endMs = time)
            else -> clock
        } })
    }

    fun moveEnd(index: Int, toMs: Long): VerseTiming {
        if (index !in clocks.indices || !complete && index > open) return this
        val last = index == clocks.lastIndex || !complete && index == open
        val least = clocks[index].startMs + LEAST_WORD_MS
        val most = maxOf(if (last) latestMs else clocks[index + 1].startMs, least)
        val time = toMs.coerceIn(least, most)
        return copy(clocks = clocks.mapIndexed { i, clock -> if (i == index || !complete && index == open && i > open) clock.copy(endMs = time) else clock })
    }

    /** The whole verse a little earlier or later, as far as its neighbours leave room. */
    fun shift(byMs: Long): VerseTiming {
        val by = byMs.coerceIn(minOf(0L, earliestMs - startMs), maxOf(0L, latestMs - endMs))
        return if (by == 0L) this else copy(clocks = clocks.map { it.copy(startMs = it.startMs + by, endMs = it.endMs + by) })
    }

    /** Brings every beginning to the place near it where the voice really begins, as the sound shows it. */
    fun settle(sound: VoiceLevels): VerseTiming = (1..(if (complete) clocks.lastIndex else open)).fold(this) { verse, index ->
        verse.moveStart(index, sound.beginningNear(verse.clocks[index].startMs))
    }

    fun reset(): VerseTiming = copy(clocks = published)

    /** Every word of the text is there, in its order, and time only goes forward. */
    val isWhole: Boolean get() = clocks.fitsText(count) && startMs >= earliestMs && clocks.last().startMs <= latestMs
}

internal fun List<WordClock>.fitsText(count: Int): Boolean = map { it.word }.distinct() == (1..count).toList() &&
    all { it.endMs > it.startMs } && zipWithNext().all { (first, second) -> second.startMs >= first.startMs }

/** How loud the voice is, one step for every [stepMs], from [fromMs] on. */
internal class VoiceLevels(val levels: FloatArray, val fromMs: Long, val stepMs: Long = 10) {
    private val loudest = levels.maxOrNull() ?: 0f

    fun at(timeMs: Long): Float = levels.getOrElse(((timeMs - fromMs) / stepMs).toInt()) { 0f }

    /** Words part where the voice is weakest. After a real silence the word begins with the first sound. */
    fun beginningNear(timeMs: Long, reachMs: Long = 120): Long {
        if (loudest <= 0f) return timeMs
        val centre = ((timeMs - fromMs) / stepMs).toInt()
        val reach = (reachMs / stepMs).toInt()
        val near = (centre - reach..centre + reach).filter { it in 1 until levels.lastIndex }
        if (near.size < 3) return timeMs
        fun smooth(index: Int) = (levels[index - 1] + levels[index] * 2 + levels[index + 1]) / 4
        var best = near.minBy { smooth(it) / loudest + .22f * kotlin.math.abs(it - centre) / reach }
        val silent = loudest * .05f
        if (levels[best] < silent) { while (best + 1 <= minOf(levels.lastIndex, centre + reach) && levels[best + 1] < silent) best++ }
        return fromMs + best * stepMs
    }
}

private fun List<TimedWord>.runs(): List<List<TimedWord>> = buildList {
    var from = 0
    for (index in 1..this@runs.size) if (index == this@runs.size || this@runs[index].ayahNumber != this@runs[from].ayahNumber || this@runs[index].surahId != this@runs[from].surahId) {
        if (index > from) add(this@runs.subList(from, index))
        from = index
    }
}

/** The publisher's words with the times a person gave instead. A verse whose times do not fit its text or its neighbours stays as published. */
internal fun withHandTiming(source: List<TimedWord>, hand: Map<Int, List<WordClock>>): List<TimedWord> {
    if (hand.isEmpty() || source.isEmpty()) return source
    val runs = source.runs()
    val result = ArrayList<TimedWord>(source.size)
    runs.forEachIndexed { index, run ->
        val clocks = hand[run.first().ayahNumber]
        val count = run.maxOf { it.wordIndex }
        val texts = run.associate { it.wordIndex to it.text }
        val base = run.first().startMs
        val follows = runs.getOrNull(index + 1)?.first()?.startMs ?: Long.MAX_VALUE
        val before = result.lastOrNull()?.startMs ?: 0L
        val fits = clocks != null && texts.size == count && clocks.fitsText(count) && base + clocks.first().startMs >= before && base + clocks.last().startMs <= follows
        if (fits) clocks.mapTo(result) { TimedWord(run.first().surahId, run.first().ayahNumber, it.word, texts.getValue(it.word), base + it.startMs, base + it.endMs, it.word == count && run.any(TimedWord::isVerseEnd)) }
        else result += run
    }
    return result
}

/** One verse as it is timed now, ready to be changed. [source] is what the publisher says and [endMs] where the recording ends. */
internal fun verseTiming(source: List<TimedWord>, hand: Map<Int, List<WordClock>>, ayah: Int, endMs: Long): VerseTiming? {
    val published = source.runs()
    val index = published.indexOfFirst { it.first().ayahNumber == ayah }.takeIf { it >= 0 } ?: return null
    val base = published[index].first().startMs
    val now = withHandTiming(source, hand).runs()
    fun clocks(run: List<TimedWord>) = run.map { WordClock(it.wordIndex, it.startMs - base, it.endMs - base) }
    val earliest = now.getOrNull(index - 1)?.last()?.let { it.startMs + LEAST_WORD_MS } ?: 0L
    val latest = published.getOrNull(index + 1)?.first()?.startMs?.let { next -> minOf(next, now[index + 1].first().startMs) } ?: maxOf(endMs, now[index].maxOf { it.endMs })
    return VerseTiming(ayah, published[index].maxOf { it.wordIndex }, clocks(now[index]), clocks(published[index]), minOf(earliest, now[index].first().startMs) - base, maxOf(latest, now[index].last().startMs + LEAST_WORD_MS) - base)
}

/** The project with other times for its words. Frames keep their division, except where a verse that was one piece has words of its own now. */
internal fun StudioProject.withWordTimes(hand: Map<Int, List<WordClock>>): StudioProject {
    if (hand == handTiming || sourceWords.isEmpty()) return this
    val before = shiftWords(withHandTiming(sourceWords, handTiming), leadInMs).groupBy { it.ayahNumber }
    val after = shiftWords(withHandTiming(sourceWords, hand), leadInMs).groupBy { it.ayahNumber }
    val rules = copy(handTiming = hand)
    val changed = after.filter { (ayah, words) -> before[ayah] != words }
    val divided = changed.entries.fold(frames) { shown, (ayah, words) ->
        val old = before[ayah].orEmpty()
        val sameWords = old.map { it.wordIndex } == words.map { it.wordIndex }
        val wasShared = old.zipWithNext().any { (a, b) -> a.startMs == b.startMs && a.endMs == b.endMs }
        shown.withVerse(ayah, words, if (sameWords && !wasShared) null else framesForProject(rules.copy(frames = emptyList()), words))
    }
    return copy(handTiming = hand, frames = divided)
}

private fun shiftWords(words: List<TimedWord>, by: Long) = if (by == 0L) words else words.map { it.copy(startMs = it.startMs + by, endMs = it.endMs + by) }

/** Puts new times, or new frames, in the place of one verse and leaves everything around it. */
private fun List<StudioFrame>.withVerse(ayah: Int, words: List<TimedWord>, divided: List<StudioFrame>?): List<StudioFrame> {
    fun frame(words: List<TimedWord>, like: StudioFrame? = null) = words.takeIf { it.isNotEmpty() }?.let {
        val start = it.first().startMs
        val end = it.maxOf(TimedWord::endMs)
        like?.copy(words = it, startMs = start, endMs = end) ?: StudioFrame(words = it, startMs = start, endMs = end)
    }
    if (divided == null) {
        val next = words.iterator()
        return map { held -> if (held.words.none { it.ayahNumber == ayah }) held else checkNotNull(frame(held.words.map { if (it.ayahNumber == ayah) next.next() else it }, held)) }
    }
    val first = indexOfFirst { held -> held.words.any { it.ayahNumber == ayah } }
    if (first < 0) return this
    val last = indexOfLast { held -> held.words.any { it.ayahNumber == ayah } }
    val region = subList(first, last + 1).flatMap { it.words }
    return take(first) + listOfNotNull(frame(region.takeWhile { it.ayahNumber != ayah })) + divided + listOfNotNull(frame(region.takeLastWhile { it.ayahNumber != ayah })) + drop(last + 1)
}
