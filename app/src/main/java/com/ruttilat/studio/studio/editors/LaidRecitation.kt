package com.ruttilat.studio.studio.editors

import com.ruttilat.studio.data.ShownFrame
import com.ruttilat.studio.data.TimedRecitation
import com.ruttilat.studio.studio.RowKind
import com.ruttilat.studio.studio.WrittenPlace
import kotlin.math.ceil
import kotlin.math.roundToLong

/** How the verses are laid on the timeline: a frame at a time, a frame whose heard word has another colour, or every word by itself. */
internal enum class LaidText(val stored: String) { FRAMES("frames"), FOLLOWED("followed"), WORDS("words") }

/**
 * One layer of text. [lit] is the part of it that is heard meanwhile. Times are whole frames. [arrives] and [leaves] tell where the frame it
 * belongs to begins and ends, and [opens] that a verse begins with it, so its motions happen once however many layers show it. The middle of
 * the text is at [x] and [y], from the middle of the scene in parts of it, and [px] is the height of its letters in points of the scene.
 */
internal data class TextLayer(val text: String, val lit: IntRange?, val from: Long, val until: Long, val arrives: Boolean = true, val leaves: Boolean = true, val opens: Boolean = true, val x: Float = 0f, val y: Float = 0f, val px: Float = 0f, val color: Long? = null)

/**
 * The text of a recitation as layers, on the grid of frames that every editing program counts in. A program that colours no part of a text
 * has the heard word as a layer [over] its verse instead, in the very place the word has there. Everything stands where the studio has it, or,
 * where the look is not carried, in the plain order it is read in.
 */
internal class LaidRecitation(private val r: TimedRecitation, wanted: LaidText, private val width: (String) -> Float, over: Boolean = false, private val styled: Boolean = true) {
    private val laid = if (over && wanted == LaidText.FOLLOWED) LaidText.FRAMES else wanted
    val rate = r.frameRate
    val length: Long = (r.durationMs * rate / 1000.0).let { ceil(it).toLong() }
    private fun at(ms: Long) = (ms * rate / 1000.0).roundToLong().coerceIn(0, length)

    private val short = minOf(r.width, r.height)
    private fun TextLayer.at(place: WrittenPlace?, y: Float, size: Float, look: Float = 1f): TextLayer = when {
        !styled -> copy(x = 0f, y = y, px = short * size)
        place == null -> copy(x = r.look.x, y = r.look.y + y, px = short * size * look)
        else -> copy(x = place.x, y = place.y, px = place.px)
    }
    private fun TextLayer.set(frame: ShownFrame) = at(frame.place, 0f, VERSE, r.look.size)
    /** The words of a frame, line by line. */
    private fun rows(frame: ShownFrame): Pair<List<String>, List<Int>?> {
        val set = if (styled) frame.set?.map { line -> line.split(' ').filter { it.isNotEmpty() }.map(::verseSign) } else null
        return if (set != null) set.flatten() to set.map { it.size } else frame.shown.split(' ').filter { it.isNotEmpty() }.map(::verseSign) to null
    }
    /** How wide the widest line of a text of the Quran is, in points of the scene, with room for what reaches over its edges. */
    fun wide(row: TextLayer): Float = (row.text.split('\n').maxOf { line -> line.split(' ').sumOf { width(it).toDouble() + width(" ") } }.toFloat() + 1f) * row.px
    /** How much of the breadth a translation may take, as in the studio. */
    val most: Float = 1 - .18f * short / r.width

    val verses: List<TextLayer> = r.frames.flatMapIndexed { index, frame ->
        val end = r.frames.getOrNull(index + 1)?.let { minOf(frame.endMs, it.startMs) }?.coerceAtLeast(frame.startMs + 1) ?: frame.endMs
        val words = frame.words
        val (shown, set) = rows(frame)
        when {
            // A verse that is only timed as a whole stays whole: its words are not given times nobody measured.
            words == null || laid == LaidText.FRAMES -> listOf(TextLayer(lines(shown, set).first, null, at(frame.startMs), at(end), opens = frame.opens))
            laid == LaidText.WORDS -> words.mapIndexed { i, word -> TextLayer(word.shown, null, at(word.startMs), at(minOf(words.getOrNull(i + 1)?.startMs ?: word.endMs, word.endMs)), opens = frame.opens && i == 0) }
            else -> {
                val (text, places) = lines(shown, set)
                val said = frame.placesIn(shown)
                // A trail keeps the words that were heard lit, up to the one that is heard now.
                val trail = r.look.motion.wordStyle in setOf("trail", "fill")
                words.mapIndexed { i, word ->
                    val lit = (if (trail) said.take(i + 1).filterNotNull().maxOrNull() else said[i])?.let(places::get)
                    TextLayer(text, if (trail && lit != null) 0 until lit.last + 1 else lit, at(if (i == 0) frame.startMs else word.startMs), at(words.getOrNull(i + 1)?.startMs ?: end), i == 0, i == words.lastIndex, frame.opens && i == 0)
                }
            }
        }.map { it.set(frame) }
    }.filled()
    /** The words as they are heard, each over its verse: as many lines as the verse has, and nothing in them but the word. */
    val heard: List<TextLayer> = if (laid == wanted) emptyList() else r.frames.flatMapIndexed { index, frame ->
        val words = frame.words ?: return@flatMapIndexed emptyList()
        val end = r.frames.getOrNull(index + 1)?.let { minOf(frame.endMs, it.startMs) }?.coerceAtLeast(frame.startMs + 1) ?: frame.endMs
        val (shown, set) = rows(frame)
        val (text, places) = lines(shown, set)
        val whole = TextLayer(text, null, 0, 0).set(frame)
        val space = width(" ")
        val rows = shown.indices.groupBy { word -> text.substring(0, places[word].first).count { it == '\n' } }
        val trail = r.look.motion.wordStyle in setOf("trail", "fill")
        val said = frame.placesIn(shown)
        words.mapIndexedNotNull { i, word ->
            val place = said[i] ?: return@mapIndexedNotNull null
            // What stays lit is lit once.
            if (trail && said.indexOf(place) < i) return@mapIndexedNotNull null
            val (row, beside) = rows.entries.first { place in it.value }.toPair()
            // The line stands in the middle, and is read from its right.
            val long = beside.sumOf { width(shown[it]).toDouble() } + space * (beside.size - 1)
            val past = beside.takeWhile { it != place }.sumOf { width(shown[it]).toDouble() + space }
            val aside = (long / 2 - past - width(shown[place]) / 2).toFloat()
            val until = if (trail) end else minOf(words.getOrNull(i + 1)?.startMs ?: end, end)
            TextLayer("\n".repeat(row) + shown[place] + "\n".repeat(rows.size - 1 - row), null, at(if (i == 0) frame.startMs else word.startMs), at(until), i == 0, trail || i == words.lastIndex, frame.opens && i == 0, x = whole.x + aside * whole.px / r.width, y = whole.y, px = whole.px)
        }
    }.filter { it.until > it.from }
    val meaning: List<TextLayer> = r.meaning.map { TextLayer(it.text, null, at(it.startMs), at(it.endMs), opens = false).at(it.place, .17f, MEANING, r.look.translationSize) }.filled()
    /** What is said of the verses, and who recites them, on tracks of their own because they are shown together. */
    val details: List<List<TextLayer>> = (r.details.filter { it.layer == null }.groupBy { it.kind }.toSortedMap().values + r.details.filter { it.layer != null }.groupBy { it.layer }.values).map { rows -> rows.map { row ->
        TextLayer(row.text, null, at(row.startMs), at(row.endMs), opens = false, color = row.color).at(row.place, when { row.layer != null -> .38f; row.kind == RowKind.REFERENCE -> .11f; row.kind == RowKind.RECITER -> .32f; else -> .27f }, DETAIL) }.filled() }.filter { it.isNotEmpty() }

    /** Nothing is shorter than a frame, and one layer gives way to the next. */
    private fun List<TextLayer>.filled(): List<TextLayer> = mapIndexed { i, layer -> getOrNull(i + 1)?.let { layer.copy(until = minOf(layer.until, it.from)) } ?: layer }.filter { it.until > it.from }

    /** The words in lines of about the same length, short enough for a picture that stands upright, and where each word is in the whole. */
    private fun lines(words: List<String>, set: List<Int>? = null): Pair<String, List<IntRange>> {
        if (set != null) {
            val ends = set.runningReduce(Int::plus)
            val text = StringBuilder()
            return words.mapIndexed { index, word ->
                if (index > 0) text.append(if (index in ends) '\n' else ' ')
                text.length.let { from -> text.append(word); from until text.length }
            }.let { text.toString() to it }
        }
        val space = width(" ")
        val rows = ceil((words.sumOf { width(it).toDouble() } + space * (words.size - 1)) / LINE).toInt().coerceIn(1, words.size.coerceAtLeast(1))
        val whole = words.sumOf { width(it).toDouble() + space } / rows
        val text = StringBuilder()
        var row = 0
        var past = 0.0
        val places = words.map { word ->
            val wide = width(word) + space
            if (text.isNotEmpty()) {
                val turns = row + 1 < rows && past + wide / 2 > whole * (row + 1)
                text.append(if (turns) '\n' else ' ')
                if (turns) row++
            }
            past += wide
            val from = text.length
            text.append(word)
            from until text.length
        }
        return text.toString() to places
    }

    companion object {
        /** The most letters' heights that a line is wide. */
        const val LINE = 9f
        /** The heights of the letters where the project does not tell them, in parts of the shorter side. */
        private const val VERSE = .085f
        private const val MEANING = .045f
        private const val DETAIL = .035f
        /** Both fonts have a sign that holds the number of a verse, and it reads the same in every program. */
        fun verseSign(word: String) = if (word.startsWith('﴿')) "\u06DD" + word.trim('﴿', '﴾') else word
    }
}
