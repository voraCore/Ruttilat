package com.ruttilat.studio.ui.studio

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import com.ruttilat.studio.data.Division
import com.ruttilat.studio.data.MeaningTiming
import com.ruttilat.studio.data.StudioProjectCodec
import com.ruttilat.studio.data.TimedWord
import com.ruttilat.studio.data.VerseTiming
import com.ruttilat.studio.data.WordClock
import com.ruttilat.studio.data.byParts
import com.ruttilat.studio.data.decodeDivision
import com.ruttilat.studio.data.decodeMeaningTiming
import com.ruttilat.studio.data.encodeDivision
import com.ruttilat.studio.data.encodeMeaningTiming
import com.ruttilat.studio.data.meaningWords
import com.ruttilat.studio.data.movedCuts
import com.ruttilat.studio.data.partsAt
import com.ruttilat.studio.data.verseTiming
import com.ruttilat.studio.data.wholeMeaning
import com.ruttilat.studio.data.withParts
import org.json.JSONArray
import org.json.JSONObject

/** The words, the translation and the division of every verse, as they were or as they are now. */
internal data class Times(val words: Map<Int, List<WordClock>>, val meaning: Map<Int, MeaningTiming>, val division: Division = Division())

/** The times of the words while they are being given, and of the translation that goes with them: every verse of the project, the one in hand, and the way back from each step. */
internal class WordTiming(private val source: List<TimedWord>, private val endMs: Long, private val before: Times, now: Times, ayah: Int, word: Int) {
    private class Step(val times: Times, val ayah: Int, val selected: Int, val piece: Int)

    val verses: List<Int> = source.map { it.ayahNumber }.distinct()
    var times by mutableStateOf(now); private set
    val hand: Map<Int, List<WordClock>> get() = times.words
    var ayah by mutableIntStateOf(ayah.takeIf { it in verses } ?: verses.first()); private set
    var selected by mutableIntStateOf(word)
    /** The piece of the translation in hand, and the word of the translation that was touched last. */
    var piece by mutableIntStateOf(0)
    var touched by mutableStateOf<Int?>(null)
    /** The part of the verse in hand. */
    var part by mutableIntStateOf(0)
    private val past = mutableStateListOf<Step>()
    private var held: Step? = null
    private fun step() = Step(times, ayah, selected, piece)

    val verse: VerseTiming by derivedStateOf { checkNotNull(verseTiming(source, hand, this.ayah, endMs)) }
    val words: List<TimedWord> by derivedStateOf { source.filter { it.ayahNumber == this.ayah }.distinctBy { it.wordIndex } }
    val cuts: Set<Int> by derivedStateOf { times.division.of(this.ayah) }
    /** The parts of the verse in hand, by the places of their words. */
    val parts: List<IntRange> by derivedStateOf { verse.partsAt(cuts) }
    /** Verses whose words are timed one by one although they are in parts, because the person asked for it. */
    var wordWise by mutableStateOf(emptySet<Int>())
    /** A verse that is divided and has no time for each word is timed a part at a time. */
    val byParts: Boolean by derivedStateOf { parts.size > 1 && !verse.complete && this.ayah !in wordWise }
    /** What the taps and the edges change: the words, or the parts as if each were a word. */
    val shown: VerseTiming by derivedStateOf { if (byParts) verse.byParts(parts) else verse }
    fun placeOf(shown: Int): Int = if (byParts) parts[shown].first else shown
    fun shownAt(place: Int): Int = if (byParts) parts.indexOfFirst { place in it }.coerceAtLeast(0) else place
    /** Another verse, as it would be timed if it were opened. */
    fun isDone(ayah: Int): Boolean = verseAt(ayah).let { other -> other.complete || ayah !in wordWise && other.partsAt(times.division.of(ayah)).let { it.size > 1 && other.byParts(it).complete } }
    /** Parts that nobody has given a time yet. They are not shown apart until they have one. */
    val untimedParts: Int by derivedStateOf { if (byParts) shown.left.let { if (it > 0) it - 1 else 0 } else 0 }
    /** The verse as it is heard now, a word for every time it is said, on the clock of the verse. */
    val heard: List<TimedWord> by derivedStateOf { verse.clocks.map { clock -> words.first { it.wordIndex == clock.word }.copy(startMs = clock.startMs, endMs = clock.endMs) } }
    /** Where the verse begins in the recording. Every time inside it is counted from there. */
    val baseMs: Long by derivedStateOf { source.first { it.ayahNumber == this.ayah }.startMs }
    val canGoBack: Boolean get() = past.isNotEmpty()
    val changed: Boolean get() = times != before
    val next: Int? get() = verses.getOrNull(verses.indexOf(ayah) + 1)
    val previous: Int? get() = verses.getOrNull(verses.indexOf(ayah) - 1)
    /** The words of a verse by their numbers, as they are written. */
    fun textOf(ayah: Int): (Int) -> String = source.filter { it.ayahNumber == ayah }.associate { it.wordIndex to it.text }.let { all -> { word -> all[word].orEmpty() } }
    fun verseAt(ayah: Int): VerseTiming = checkNotNull(verseTiming(source, hand, ayah, endMs))
    fun baseOf(ayah: Int): Long = source.first { it.ayahNumber == ayah }.startMs

    fun open(ayah: Int, word: Int = 0) { if (ayah in verses) { this.ayah = ayah; selected = word; piece = 0; part = 0; touched = null } }

    /** A drag shows each of its steps and is taken back as one. */
    fun hold() { if (held == null) held = step() }
    fun release() { held?.let { if (it.times != times) past += it }; held = null }
    private fun put(next: Times) { if (held == null) past += step(); times = next }

    fun change(make: (VerseTiming) -> VerseTiming): Boolean {
        val next = make(verse)
        if (next == verse || !next.isWhole) return false
        put(times.copy(words = if (next.isPublished) hand - ayah else hand + (ayah to next.clocks), division = times.division.with(ayah, movedCuts(cuts, verse.clocks, next.clocks))))
        selected = selected.coerceIn(0, shown.clocks.lastIndex)
        return true
    }
    fun changeShown(make: (VerseTiming) -> VerseTiming): Boolean = if (!byParts) change(make) else change { whole -> make(whole.byParts(parts)).let { if (it.isWhole) whole.withParts(it, parts) else whole } }

    /** Every verse as its source timed it, in one step. A division stays at the words it was made at. */
    fun giveBack(): Int {
        val own = hand.keys.toList()
        if (own.isEmpty()) return 0
        val division = own.fold(times.division) { all, ayah -> all.with(ayah, movedCuts(all.of(ayah), verseAt(ayah).clocks, checkNotNull(verseTiming(source, emptyMap(), ayah, endMs)).clocks)) }
        put(times.copy(words = emptyMap(), division = division))
        selected = selected.coerceIn(0, shown.clocks.lastIndex)
        return own.size
    }

    /** Another division of the verse in hand. The times of its words stay as they are. */
    fun divide(places: Set<Int>): Boolean = divide(mapOf(ayah to places))
    /** Another division of these verses, taken back as one step. */
    fun divide(all: Map<Int, Set<Int>>): Boolean {
        val next = all.entries.fold(times.division) { division, (ayah, places) -> division.with(ayah, places) }
        if (next == times.division) return false
        val word = placeOf(selected)
        put(times.copy(division = next))
        selected = shownAt(word.coerceIn(0, verse.clocks.lastIndex)).coerceIn(0, shown.clocks.lastIndex)
        return true
    }
    /** This verse goes on in the frame of the one before it, or begins one of its own. */
    fun join(with: Boolean) { val next = times.division.joining(ayah, with); if (next != times.division) put(times.copy(division = next)) }
    fun takeWordByWord(each: Boolean) { val word = placeOf(selected); wordWise = if (each) wordWise + ayah else wordWise - ayah; selected = shownAt(word) }

    /** How the translation of this verse is divided. One that was divided for another text, or by another translator, is whole. */
    fun meaningOf(resourceId: Int, text: String): MeaningTiming = times.meaning[ayah]?.takeIf { it.resourceId == resourceId && it.count == meaningWords(text).size } ?: wholeMeaning(resourceId, text)

    fun changeMeaning(resourceId: Int, text: String, make: (MeaningTiming) -> MeaningTiming): Boolean {
        val now = meaningOf(resourceId, text)
        val next = make(now)
        if (next == now) return false
        put(times.copy(meaning = if (next.pieces.size == 1) times.meaning - ayah else times.meaning + (ayah to next)))
        piece = piece.coerceIn(0, next.pieces.lastIndex)
        return true
    }

    /** Times that were changed in another program, for every verse they fit. Taken back as one step. */
    fun take(times: Map<Int, List<WordClock>>): Int {
        val fitting = times.filterKeys { it in verses }.filter { (ayah, clocks) -> verseTiming(source, hand + times, ayah, endMs)?.let { it.clocks == clocks && it.isWhole } == true }
        val published = fitting.filter { (ayah, clocks) -> verseAt(ayah).published == clocks }.keys
        val now = hand + (fitting - published) - published
        if (now != hand) { put(this.times.copy(words = now)); selected = selected.coerceIn(0, shown.clocks.lastIndex) }
        return fitting.size
    }

    fun back() {
        val step = past.removeLastOrNull() ?: return
        times = step.times
        ayah = step.ayah
        selected = step.selected.coerceIn(0, shown.clocks.lastIndex)
        piece = step.piece
        part = part.coerceIn(0, parts.lastIndex)
        touched = null
    }

    companion object {
        /** A turned screen or a closed app keeps the times that were given. The way back from them starts anew. */
        fun saver(source: List<TimedWord>, endMs: Long, before: Times) = Saver<WordTiming, String>(
            save = { JSONObject().put("ayah", it.ayah).put("word", it.selected).put("times", StudioProjectCodec.encodeHandTiming(it.hand)).put("meaning", encodeMeaningTiming(it.times.meaning)).put("division", encodeDivision(it.times.division)).put("wordWise", JSONArray(it.wordWise.toList())).toString() },
            restore = { text -> JSONObject(text).let { it -> WordTiming(source, endMs, before, Times(StudioProjectCodec.decodeHandTiming(it.getJSONObject("times")), decodeMeaningTiming(it.getJSONObject("meaning")), decodeDivision(it.getJSONObject("division"))), it.getInt("ayah"), it.getInt("word")).apply { wordWise = it.getJSONArray("wordWise").let { all -> (0 until all.length()).map(all::getInt).toSet() } } } })
    }
}
