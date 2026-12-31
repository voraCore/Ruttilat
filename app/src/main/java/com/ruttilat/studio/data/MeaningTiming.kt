package com.ruttilat.studio.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * One piece of a verse's translation. [from] is the first of its words in the translation, so the text itself is neither copied nor changed.
 * It begins when [word] of the verse does and follows it, or at a time of its own, [atMs] after the verse begins.
 */
data class MeaningPiece(val from: Int, val word: Int? = null, val atMs: Long = 0)

/** How one translation of a verse is divided. [count] is how many words that translation had, so a text that has changed is shown whole. */
data class MeaningTiming(val resourceId: Int, val count: Int, val pieces: List<MeaningPiece>)

/** A piece on the clock of the verse it belongs to. [index] is its place in the division, and [word] what it is tied to. */
internal data class SaidPiece(val index: Int, val text: String, val startMs: Long, val endMs: Long, val word: Int?)

/** Where a translation may be parted: between words, and between the characters of a language that writes without spaces. Joined, they are the text. */
internal fun meaningWords(text: String): List<String> = buildList {
    val word = StringBuilder()
    var spaced = false
    var at = 0
    while (at < text.length) {
        val code = text.codePointAt(at)
        val space = Character.isWhitespace(code)
        if (word.isNotEmpty() && !space && (spaced || Character.isIdeographic(code) || code in 0x3040..0x30FF)) { add(word.toString()); word.clear() }
        word.appendCodePoint(code)
        spaced = space
        at += Character.charCount(code)
    }
    if (word.isNotEmpty()) add(word.toString())
}

internal fun wholeMeaning(resourceId: Int, text: String) = MeaningTiming(resourceId, meaningWords(text).size, listOf(MeaningPiece(0, 1)))

private fun List<TimedWord>.begins(piece: MeaningPiece, after: Long?): Long = first().startMs.let { verse ->
    if (piece.word == null) verse + piece.atMs
    else (firstOrNull { it.wordIndex == piece.word && (after == null || it.startMs > after) } ?: firstOrNull { it.wordIndex == piece.word })?.startMs ?: verse
}

/**
 * The pieces with their times, for the [words] of one verse as they are heard. Pieces that would begin together, as they do while the verse is
 * timed as a whole, are one piece: no word of the translation is ever left out. Null when the division was made for another text.
 */
internal fun MeaningTiming.said(text: String, words: List<TimedWord>): List<SaidPiece>? {
    val parts = meaningWords(text)
    if (parts.size != count || words.isEmpty()) return null
    val end = words.maxOf { it.endMs }
    val starts = ArrayList<Pair<Int, Long>>()
    pieces.forEachIndexed { index, piece ->
        val time = if (index == 0) words.first().startMs else words.begins(piece, starts.last().second)
        if (index == 0 || time > starts.last().second && time < end) starts += index to time
    }
    return starts.mapIndexed { at, (index, time) ->
        val next = starts.getOrNull(at + 1)
        SaidPiece(index, parts.subList(pieces[index].from, next?.let { pieces[it.first].from } ?: parts.size).joinToString("").trim(), time, next?.second ?: end, if (index == 0) 1 else pieces[index].word)
    }
}

/** The times at which the pieces begin, each after the one before it. Null when two of them would meet. */
private fun MeaningTiming.starts(words: List<TimedWord>): List<Long>? {
    val starts = ArrayList<Long>()
    pieces.forEachIndexed { index, piece ->
        val time = if (index == 0) words.first().startMs else words.begins(piece, starts.last())
        if (index > 0 && time <= starts.last() || time >= words.maxOf { it.endMs }) return null
        starts += time
    }
    return starts
}

/** A new piece from the word [at] of the translation. It is put half way through what is said of the piece it was part of, and waits for its own word. */
internal fun MeaningTiming.split(at: Int, words: List<TimedWord>): MeaningTiming {
    if (at !in 1 until count || pieces.any { it.from == at }) return this
    val index = pieces.indexOfLast { it.from < at }
    val starts = starts(words) ?: return this
    val end = starts.getOrNull(index + 1) ?: words.maxOf { it.endMs }
    val length = (pieces.getOrNull(index + 1)?.from ?: count) - pieces[index].from
    val guess = starts[index] + (end - starts[index]) * (at - pieces[index].from) / length
    val word = words.filter { it.startMs > starts[index] && it.startMs < end }.minByOrNull { kotlin.math.abs(it.startMs - guess) }
    val piece = if (word != null) MeaningPiece(at, word.wordIndex) else MeaningPiece(at, null, (guess - words.first().startMs).coerceAtLeast(1))
    return copy(pieces = pieces.take(index + 1) + piece + pieces.drop(index + 1)).takeIf { it.starts(words) != null } ?: this
}

/** The piece becomes part of the one before it. */
internal fun MeaningTiming.join(index: Int): MeaningTiming = if (index !in 1..pieces.lastIndex) this else copy(pieces = pieces.filterIndexed { at, _ -> at != index })

/** The piece begins with this word from now on. Pieces it would pass give way, each to the word beside it, as far as the verse has words. */
internal fun MeaningTiming.tie(index: Int, word: Int, words: List<TimedWord>): MeaningTiming {
    if (index !in 1..pieces.lastIndex || words.none { it.wordIndex == word }) return this
    val moved = pieces.toMutableList()
    fun time(at: Int) = if (at == 0) words.first().startMs else words.begins(moved[at], null)
    moved[index] = MeaningPiece(pieces[index].from, word)
    for (at in index + 1..moved.lastIndex) if (time(at) <= time(at - 1)) moved[at] = MeaningPiece(moved[at].from, (words.firstOrNull { it.startMs > time(at - 1) } ?: return this).wordIndex)
    for (at in index - 1 downTo 1) if (time(at) >= time(at + 1)) moved[at] = MeaningPiece(moved[at].from, (words.lastOrNull { it.startMs < time(at + 1) } ?: return this).wordIndex)
    return copy(pieces = moved).takeIf { it.starts(words) != null } ?: this
}

/** The piece begins at a moment of its own, [toMs] on the clock of [words]. Near the beginning of a word it is tied to it, when [reachMs] allows. */
internal fun MeaningTiming.move(index: Int, toMs: Long, words: List<TimedWord>, reachMs: Long = 0): MeaningTiming {
    if (index !in 1..pieces.lastIndex) return this
    val starts = starts(words) ?: return this
    val least = starts[index - 1] + LEAST_WORD_MS
    val most = (starts.getOrNull(index + 1) ?: words.maxOf { it.endMs }) - LEAST_WORD_MS
    if (least > most) return this
    val time = toMs.coerceIn(least, most)
    val near = words.filter { it.startMs in least..most && kotlin.math.abs(it.startMs - time) <= reachMs }.minByOrNull { kotlin.math.abs(it.startMs - time) }.takeIf { reachMs > 0 }
    fun with(piece: MeaningPiece) = copy(pieces = pieces.mapIndexed { at, old -> if (at == index) piece else old })
    return near?.let { with(MeaningPiece(pieces[index].from, it.wordIndex)).takeIf { made -> made.starts(words)?.get(index) == near.startMs } }
        ?: with(MeaningPiece(pieces[index].from, null, time - words.first().startMs))
}

/** The piece keeps its moment and no longer follows a word. */
internal fun MeaningTiming.untie(index: Int, words: List<TimedWord>): MeaningTiming = starts(words)?.getOrNull(index)?.let { if (pieces[index].word == null) this else move(index, it, words) } ?: this

/**
 * A first division to begin from: as many pieces as the verse has frames, parted where the translation pauses near the same share of its length.
 * Languages order their words differently, so it is offered to be corrected and never made unasked.
 */
internal fun suggestedMeaning(resourceId: Int, text: String, words: List<TimedWord>, opens: List<Int>): MeaningTiming {
    val parts = meaningWords(text)
    val whole = wholeMeaning(resourceId, text)
    val order = words.distinctBy { it.wordIndex }.sortedBy { it.wordIndex }
    val length = parts.sumOf { it.length }.toFloat()
    val letters = order.sumOf { it.text.count(Char::isLetter) }.toFloat().coerceAtLeast(1f)
    val before = parts.runningFold(0) { sum, part -> sum + part.length }
    var from = 0
    return opens.distinct().sorted().filter { it > 1 }.fold(whole) { made, word ->
        val share = order.takeWhile { it.wordIndex < word }.sumOf { it.text.count(Char::isLetter) } / letters
        val at = (from + 1 until parts.size).minByOrNull { place ->
            val pauses = parts[place - 1].trimEnd().lastOrNull()?.let { it in PAUSES } == true
            kotlin.math.abs(before[place] / length - share) + if (pauses) 0f else .16f
        } ?: return@fold made
        val next = made.copy(pieces = made.pieces + MeaningPiece(at, word))
        if (next.starts(words) == null) made else next.also { from = at }
    }
}
private const val PAUSES = ".,;:!?،؛؟。，、；：！？)]»”"

/** The pieces of a verse on the clock of the film, when its translation is shown and divided for the translator that is chosen. */
internal fun StudioProject.saidMeaning(ayah: Int): List<SaidPiece>? {
    val timing = meaningTiming[ayah] ?: return null
    val style = styleForAyah(ayah)
    if (!style.translationEnabled || style.translationMode != "ayah" || style.translationResourceId != timing.resourceId) return null
    return timing.said(verseAnnotations[ayah]?.translation.orEmpty(), frames.flatMap { frame -> frame.words.filter { it.ayahNumber == ayah } })?.takeIf { it.size > 1 }
}

/** For another recording: pieces that follow a word still do, and those with a time of their own are tied to the word that was nearest. */
internal fun StudioProject.meaningForAnotherRecording(): Map<Int, MeaningTiming> = meaningTiming.mapValues { (ayah, timing) ->
    val words = frames.flatMap { frame -> frame.words.filter { it.ayahNumber == ayah } }
    timing.copy(pieces = timing.pieces.mapIndexedNotNull { index, piece -> when {
        index == 0 || piece.word != null -> piece
        words.isEmpty() -> null
        else -> MeaningPiece(piece.from, words.minBy { kotlin.math.abs(it.startMs - words.first().startMs - piece.atMs) }.wordIndex)
    } })
}

internal fun validMeaningTiming(times: Map<Int, MeaningTiming>, ayahs: Int): Boolean = times.all { (ayah, timing) ->
    ayah in 0..ayahs && timing.resourceId > 0 && timing.count in 1..10_000 && timing.pieces.isNotEmpty() && timing.pieces.first().from == 0 && timing.pieces.last().from < timing.count &&
        timing.pieces.zipWithNext().all { (a, b) -> b.from > a.from } && timing.pieces.all { (it.word == null || it.word in 1..400) && it.atMs in 0..7_200_000 }
}

internal fun encodeMeaningTiming(times: Map<Int, MeaningTiming>): JSONObject = JSONObject().apply { times.forEach { (ayah, timing) ->
    put(ayah.toString(), JSONObject().put("resource", timing.resourceId).put("words", timing.count).put("pieces", JSONArray(timing.pieces.map { piece ->
        JSONObject().put("from", piece.from).apply { if (piece.word != null) put("word", piece.word) else put("at", piece.atMs) } }))) } }

internal fun decodeMeaningTiming(json: JSONObject): Map<Int, MeaningTiming> = json.keys().asSequence().associate { ayah ->
    val timing = json.getJSONObject(ayah)
    val pieces = timing.getJSONArray("pieces")
    ayah.toInt() to MeaningTiming(timing.getInt("resource"), timing.getInt("words"), (0 until pieces.length()).map { index ->
        pieces.getJSONObject(index).let { MeaningPiece(it.getInt("from"), if (it.has("word")) it.getInt("word") else null, it.optLong("at", 0)) } })
}
