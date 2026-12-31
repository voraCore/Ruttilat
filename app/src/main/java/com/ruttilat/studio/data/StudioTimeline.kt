package com.ruttilat.studio.data

import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.WarshMushaf
import java.util.UUID

data class TimedWord(
    val surahId: Int,
    val ayahNumber: Int,
    val wordIndex: Int,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val isVerseEnd: Boolean = false,
)

/** The first letter a tanwin at the end of [word] runs into: of the next word, or of the next verse. */
internal fun StudioProject.letterAfter(word: TimedWord): Char? =
    if (word.isVerseEnd) HafsSpelling.after(AyahRef(word.surahId, word.ayahNumber))
    else frames.asSequence().flatMap { it.words.asSequence() }.firstOrNull { it.surahId == word.surahId && it.ayahNumber == word.ayahNumber && it.wordIndex == word.wordIndex + 1 }
        ?.let { HafsSpelling.firstLetter(it.text) }

/** Where a word stands in the Mushaf. A word that is said twice stands in one place. */
private data class Place(val surah: Int, val ayah: Int, val word: Int) : Comparable<Place> {
    override fun compareTo(other: Place): Int = compareValuesBy(this, other, Place::surah, Place::ayah, Place::word)
}
private val TimedWord.place: Place get() = Place(surahId, ayahNumber, wordIndex)

/** The words of a recitation as they are written: each of them once, in the order of the Mushaf, however often the reciter goes back. */
internal fun List<TimedWord>.asWritten(): List<TimedWord> = if (zipWithNext().all { (a, b) -> a.place < b.place }) this
    else groupBy { it.place }.toSortedMap().values.map { said -> said.first().copy(isVerseEnd = said.any(TimedWord::isVerseEnd)) }

/** Which of the [written] words each of these is, or -1 for one that is not among them. */
internal fun List<TimedWord>.placesIn(written: List<TimedWord>): List<Int> = if (this === written) indices.toList()
    else written.withIndex().associate { it.value.place to it.index }.let { places -> map { places[it.place] ?: -1 } }

/** The recitation goes on from this word to [next]: with the same word again, with the one after it, or with another verse. */
private fun TimedWord.goesOnWith(next: TimedWord): Boolean = surahId != next.surahId || ayahNumber != next.ayahNumber || next.wordIndex - wordIndex in 0..1

/**
 * A publisher now and then gives one moment to a word from elsewhere in the verse, and goes on as if it were not there: the second word, the
 * eighth, the third. It was not recited there, so it is not written there.
 */
private fun List<TimedWord>.isAstray(at: Int): Boolean {
    val before = getOrNull(at - 1) ?: return false
    val after = getOrNull(at + 1) ?: return false
    return !before.goesOnWith(this[at]) && !this[at].goesOnWith(after) && before.goesOnWith(after)
}

/** [next] is the word that stands after this one in the Mushaf, or the beginning of something after it. */
private fun TimedWord.meets(next: TimedWord): Boolean = next.place > place && (next.ayahNumber != ayahNumber || next.surahId != surahId || next.wordIndex == wordIndex + 1)

/**
 * Lines of a project that was divided before a repetition had a line of its own. Where the reciter goes back to what was said, a new line begins,
 * and every other line stays as the person left it. So does one that is not [divided], since it holds its verse whole.
 */
internal fun List<StudioFrame>.withRepetitionsOnNewLines(divided: (StudioFrame) -> Boolean = { true }): List<StudioFrame> {
    val all = flatMap { it.words }
    val times = all.groupingBy { it.place }.eachCount()
    var before = 0
    return flatMap { frame ->
        val from = before
        before += frame.words.size
        val lines = mutableListOf(mutableListOf<TimedWord>())
        var furthest: TimedWord? = null
        if (divided(frame) && !isAyahTimedFrame(frame)) frame.words.forEachIndexed { at, word ->
            val again = times.getValue(word.place) > 1
            val astray = again && all.isAstray(from + at)
            if (furthest?.meets(word) == false && again && !astray) { lines += mutableListOf<TimedWord>(); furthest = null }
            lines.last() += word
            if (!astray && furthest?.let { it.place > word.place } != true) furthest = word
        }
        if (lines.size == 1) listOf(frame) else lines.mapIndexed { at, words ->
            StudioFrame(if (at == 0) frame.id else UUID.randomUUID().toString(), words, if (at == 0) frame.startMs else words.first().startMs, words.maxOf { it.endMs })
        }
    }
}

/** What a line of these words is about: without a word that belongs to none of the others in it. The word before keeps the light meanwhile. */
private fun List<TimedWord>.withoutStrays(): List<TimedWord> {
    if (zipWithNext().all { (a, b) -> a.goesOnWith(b) }) return this
    // A word that stands beside another of the line, or is said in it again, is part of it whatever its moment is.
    fun belongs(word: TimedWord) = any { it !== word && it.surahId == word.surahId && it.ayahNumber == word.ayahNumber && it.wordIndex - word.wordIndex in -1..1 }
    val kept = mutableListOf<TimedWord>()
    forEachIndexed { at, word ->
        val astray = isAstray(at) || at == lastIndex && kept.isNotEmpty() && !kept.last().goesOnWith(word)
        if (!astray || belongs(word)) kept += word
    }
    return if (kept.size > 1 && !kept[0].goesOnWith(kept[1]) && !belongs(kept[0])) kept.drop(1) else kept
}

/** From one word to another in the order of the Mushaf, with everything between them: a verse is never written with a word missing. */
data class WrittenSpan(val fromAyah: Int, val fromWord: Int, val toAyah: Int, val toWord: Int) {
    val valid: Boolean get() = fromAyah >= 0 && fromWord in 1..1000 && toWord in 1..1000 && (fromAyah < toAyah || fromAyah == toAyah && fromWord <= toWord)
    operator fun contains(word: TimedWord): Boolean = (word.ayahNumber > fromAyah || word.ayahNumber == fromAyah && word.wordIndex >= fromWord) && (word.ayahNumber < toAyah || word.ayahNumber == toAyah && word.wordIndex <= toWord)

    companion object {
        fun of(words: List<TimedWord>): WrittenSpan? = words.asWritten().let { all -> if (all.isEmpty()) null else WrittenSpan(all.first().ayahNumber, all.first().wordIndex, all.last().ayahNumber, all.last().wordIndex) }
    }
}

/** What a frame writes of its verse: what is heard in it, everything since the verse began, or the whole verse. */
internal enum class FrameText { HEARD, SO_FAR, WHOLE }

/** Every word of the video once, in the order of the Mushaf. */
internal fun StudioProject.writtenWords(): List<TimedWord> = frames.flatMap { it.words }.asWritten()

/** The frame writes from one word to another. Null gives back what is heard in it, and so does a choice that is the same as that. */
internal fun StudioProject.withWritten(frameId: String, span: WrittenSpan?): StudioProject = copy(frames = frames.map { if (it.id != frameId) it else it.copy(span = span?.takeIf { chosen -> chosen.valid && chosen != WrittenSpan.of(it.written) }) })

/** The same choice for all the frames that hold one of these verses, or for those among [only]. */
internal fun StudioProject.withWritten(text: FrameText, only: (StudioFrame) -> Boolean): StudioProject {
    val words = writtenWords()
    return frames.filter { it.words.isNotEmpty() && only(it) }.fold(this) { now, frame ->
        val own = frame.written
        val verses = own.first().ayahNumber..own.last().ayahNumber
        now.withWritten(frame.id, when (text) {
            FrameText.HEARD -> null
            FrameText.SO_FAR -> WrittenSpan.of(words.filter { it.ayahNumber == verses.first && it.wordIndex <= own.last().wordIndex || it.ayahNumber in verses && verses.first < verses.last && (it.ayahNumber < verses.last || it.wordIndex <= own.last().wordIndex) })
            FrameText.WHOLE -> WrittenSpan.of(words.filter { it.ayahNumber in verses })
        })
    }
}
/** Which of these a frame writes now, or null where its words were chosen one by one. */
internal fun StudioProject.textOf(frame: StudioFrame): FrameText? = FrameText.entries.firstOrNull { way -> withWritten(way) { it.id == frame.id }.frames.first { it.id == frame.id }.span == frame.span }

/**
 * [words] are the words as their publisher times them. One that the reciter repeats is there for every time. [heard] leaves out what was given a
 * time where it was not recited, and [written] is the text: each word of it once, and in the order of the Mushaf.
 */
data class StudioFrame(
    val id: String = UUID.randomUUID().toString(),
    val words: List<TimedWord>,
    val startMs: Long,
    val endMs: Long,
    /** What a person chose to write here, where that is not what is heard here. The sound and the times never follow it. */
    val span: WrittenSpan? = null,
) {
    val heard: List<TimedWord> by lazy(LazyThreadSafetyMode.PUBLICATION) { words.withoutStrays() }
    val written: List<TimedWord> by lazy(LazyThreadSafetyMode.PUBLICATION) { heard.asWritten() }
    val text: String get() = written.joinToString(" ") {
        it.text + if (it.isVerseEnd) " ﴿${ayahNumeral(it.ayahNumber)}﴾" else ""
    }
    /** What is written here in this project: the words a person chose, or those that are heard. */
    internal fun writtenIn(project: StudioProject): List<TimedWord> = span?.let { chosen -> project.writtenWords().filter { it in chosen }.ifEmpty { null } } ?: written
    /** The same words as they are drawn: Warsh closed by the sign of its own Mushaf, Hafs with the signs of the printed one. */
    internal fun wordsIn(project: StudioProject, fontId: String, words: List<TimedWord> = this.words): List<String> = if (project.riwayah == Riwayah.WARSH) words.map { it.text }
        else words.map { HafsSpelling.drawn(it.text, project.letterAfter(it), QuranFonts.isOfTheComplex(fontId)) }
    internal fun textIn(project: StudioProject, fontId: String): String = writtenIn(project).let { written -> wordsIn(project, fontId, written).zip(written) { shown, word ->
        shown + when { !word.isVerseEnd -> ""; project.riwayah == Riwayah.WARSH -> " " + WarshMushaf.ending(word.ayahNumber); else -> " ﴿${ayahNumeral(word.ayahNumber)}﴾" }
    } }.joinToString(" ")
    val reference: String get() = written.firstOrNull()?.let { first ->
        val last = written.last()
        if (first.ayahNumber == 0 && last.ayahNumber == 0) say(R.string.basmalah)
        else if (first.surahId == last.surahId && first.ayahNumber == last.ayahNumber)
            "${first.surahId}:${first.ayahNumber}"
        else "${first.surahId}:${first.ayahNumber}–${last.surahId}:${last.ayahNumber}"
    }.orEmpty()
    val wordCount: Int get() = written.size
    /** How many words are heard until the first [count] written ones have all begun and the next one has not. */
    internal fun heardUntil(count: Int): Int = written.getOrNull(count)?.let { next -> words.indexOfFirst { it.place == next.place } } ?: words.size
}

/** Words a person writes over a video. The verses are never written here: they come from the Mushaf alone. */
data class LayerWords(val text: String, val color: Long = 0xFFF8F3E8, val backed: Boolean = false, val shape: LetterShape = LetterShape(), val edges: LetterEdges = LetterEdges())

/** [kind] is a picture, a video or a text, and only a text has [words] in place of a file. */
data class StudioMedia(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val kind: String,
    val name: String,
    val startMs: Long = 0,
    val endMs: Long = 10_000,
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 1f,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val needsRelink: Boolean = false,
    val endAtProjectEnd: Boolean = false,
    val words: LayerWords? = null,
    /** Turned by degrees, the way a clock goes. */
    val turn: Float = 0f,
    /** Round corners, up to a whole circle or pill at 1. */
    val corners: Float = 0f,
    /** How it comes and goes, by the names of [LayerMoves], and how long that takes. Words do it gently unless they are told otherwise. */
    val enters: String = if (words != null) LayerMoves.FADE else LayerMoves.NONE,
    val leaves: String = if (words != null) LayerMoves.FADE else LayerMoves.NONE,
    val moveMs: Int = 400,
    /** The places it moves between, in the order of time. One without any stands still. */
    val keys: List<LayerKey> = emptyList(),
)

data class TimedChapter(
    val words: List<TimedWord>,
    val audioUri: String,
    val offsetMs: Long,
    val durationMs: Long,
    val source: String = "quran-api",
    val sourcePages: List<SourceAudioPage> = emptyList(),
    val manifestKey: String? = null,
    val usesQuaTiming: Boolean = false,
)

/** Whole-ayah source timing has no independent word boundaries and must remain atomic. */
fun isAyahTimedFrame(frame: StudioFrame): Boolean = frame.words.size > 1 && frame.words.all {
    it.surahId == frame.words.first().surahId && it.ayahNumber == frame.words.first().ayahNumber &&
        it.startMs == frame.words.first().startMs && it.endMs == frame.words.first().endMs
}

/** Chunk source words, never substring Arabic or count decorative verse markers. */
fun rebuildFrames(words: List<TimedWord>, maxWords: Int, mergeVerses: Boolean, repeats: String = Repeats.LINE): List<StudioFrame> {
    requireTold(maxWords in 1..100) { say(R.string.frame_holds_from_1_100_words) }
    if (words.isEmpty()) return emptyList()
    require(words.all { it.text.isNotBlank() && it.startMs >= 0 && it.endMs > it.startMs })
    require(words.zipWithNext().all { (a, b) -> b.startMs >= a.startMs })
    val groups = mutableListOf<List<TimedWord>>()
    var pending = mutableListOf<TimedWord>()
    // The line in hand has a word that is written in it, and not only one that went astray.
    var begun = false
    fun flush() { if (pending.isNotEmpty()) { groups += pending.toList(); pending.clear(); begun = false } }
    fun written(words: List<TimedWord>) = words.withoutStrays().asWritten()
    val occurrences = words.groupingBy { it.place }.eachCount()
    val said = HashSet<Place>()
    // Whether the line in hand holds what is said again.
    var returned = false
    var index = 0
    while (index < words.size) {
        val current = words[index]
        var atomicEnd = index + 1
        while (atomicEnd < words.size && words[atomicEnd].let { it.surahId == current.surahId &&
            it.ayahNumber == current.ayahNumber && it.startMs == current.startMs && it.endMs == current.endMs }) atomicEnd++
        if (atomicEnd > index + 1) {
            flush(); groups += words.subList(index, atomicEnd); index = atomicEnd; continue
        }
        // A complete opening basmalah remains its own scene, even with a three-word limit.
        val opening = words.subList(index, minOf(index + 4, words.size))
        val isBasmalah = current.wordIndex == 1 && opening.size == 4 &&
            opening.all { it.surahId == current.surahId && it.ayahNumber == current.ayahNumber } &&
            opening.map { normalizeQuranWord(it.text) } == listOf("بسم", "الله", "الرحمن", "الرحيم")
        if (isBasmalah) {
            flush(); groups += opening; index += 4; continue
        }
        if (!mergeVerses && pending.lastOrNull()?.let {
                it.surahId != current.surahId || it.ayahNumber != current.ayahNumber
            } == true) flush()
        // It is said elsewhere too, so it is written there. Here only its moment is kept.
        if (words.isAstray(index) && occurrences.getValue(current.place) > 1) {
            val line = pending.ifEmpty { groups.lastOrNull().orEmpty() }
            when {
                written(line + current).size != written(line).size -> { flush(); pending += current; begun = true }
                pending.isNotEmpty() -> pending += current
                else -> groups[groups.lastIndex] = line + current
            }
            index++; continue
        }
        val again = current.place in said
        // It stays on the screen that holds it, where the marking goes back to it or it is written once more under the first time.
        if (again && (repeats == Repeats.BACK || repeats == Repeats.UNDER)) {
            if (pending.any { it.place == current.place }) { pending += current; index++; continue }
            if (pending.isEmpty() && groups.lastOrNull()?.any { it.place == current.place } == true) { groups[groups.lastIndex] = groups.last() + current; index++; continue }
        }
        if (repeats == Repeats.ALONE && begun && again != returned) flush()
        returned = again
        // Two words whose moments changed places are written in their order, on one line.
        val pair = if (maxWords > 1) words.getOrNull(index + 1)?.takeIf { it.surahId == current.surahId && it.ayahNumber == current.ayahNumber && it.wordIndex == current.wordIndex - 1 && occurrences.getValue(it.place) == 1 && occurrences.getValue(current.place) == 1 } else null
        val taken = listOfNotNull(current, pair)
        if (begun) {
            val line = written(pending)
            // What the reciter says again is written again, at the beginning of a new line and in its own time, so what comes after it never
            // stands there early. A word that is not the next of the verse begins a line as well: words that do not meet never stand together.
            if (!line.last().meets(taken.minBy { it.place }) || written(pending + taken).size > maxWords) flush()
        }
        pending += taken
        taken.forEach { said += it.place }
        begun = true
        if (written(pending).size >= maxWords) flush()
        index += taken.size
    }
    flush()
    return groups.map { StudioFrame(words = it, startMs = it.first().startMs, endMs = it.maxOf { word -> word.endMs }) }
}

fun splitFrameAtWord(frames: List<StudioFrame>, frameId: String, wordCount: Int): List<StudioFrame> =
    frames.flatMap { frame ->
        if (frame.id != frameId) listOf(frame) else {
            requireTold(wordCount in 1 until frame.words.size) { say(R.string.choose_word_inside_frame_split) }
            val before = frame.words.take(wordCount)
            val after = frame.words.drop(wordCount)
            requireTold(before.last().let { a -> after.first().let { b -> a.ayahNumber != b.ayahNumber ||
                a.surahId != b.surahId || a.startMs != b.startMs || a.endMs != b.endMs } }) {
                say(R.string.verse_followed_whole)
            }
            listOf(frame.copy(words = before, endMs = before.maxOf { it.endMs }, span = null),
                StudioFrame(words = after, startMs = after.first().startMs, endMs = after.maxOf { it.endMs }))
        }
    }

fun mergeWithNext(frames: List<StudioFrame>, frameId: String): List<StudioFrame> {
    val index = frames.indexOfFirst { it.id == frameId }
    if (index < 0 || index == frames.lastIndex) return frames
    val first = frames[index]
    val second = frames[index + 1]
    return frames.take(index) + first.copy(words = first.words + second.words, endMs = maxOf(first.endMs, second.endMs), span = null) +
        frames.drop(index + 2)
}

/** Preserve custom groups when the source permits them; rebuild changed occurrences with per-ayah rules.
 * Source clocks exclude the project's leading silence, which callers apply separately. */
fun retimeFramesForProject(
    project: StudioProject,
    previous: List<StudioFrame>,
    timedWords: List<TimedWord>,
): List<StudioFrame> {
    if(timedWords.isEmpty())return emptyList()
    val sourceProject=project.copy(frames=listOf(StudioFrame(words=timedWords,startMs=timedWords.first().startMs,
        endMs=timedWords.maxOf { it.endMs })))
    return retimeSourceFrames(previous,timedWords) {
        framesForProject(sourceProject.copy(frames=emptyList()),it)
    }
}

/**
 * The frames a person divided, for a recitation whose words came back in another order: what the reciter says again was not always known when they were made.
 * A word stays in the frame that had it, and what is said again joins the frame where it is said. Null where a verse is not among them.
 */
internal fun carryFrames(previous: List<StudioFrame>, words: List<TimedWord>): List<StudioFrame>? {
    fun key(word: TimedWord) = Triple(word.surahId, word.ayahNumber, word.wordIndex)
    val held = previous.map { frame -> frame.words.map(::key).toSet() }
    val verses = previous.flatMap { frame -> frame.words.map { it.surahId to it.ayahNumber } }.toSet()
    if (words.isEmpty() || words.any { (it.surahId to it.ayahNumber) !in verses }) return null
    var at = 0
    val groups = LinkedHashMap<Int, MutableList<TimedWord>>()
    for (word in words) {
        (at until held.size).firstOrNull { key(word) in held[it] }?.let { at = it }
        groups.getOrPut(at) { mutableListOf() } += word
    }
    return groups.map { (index, own) -> previous[index].copy(words = own, startMs = own.first().startMs, endMs = own.maxOf { it.endMs }) }
}

private fun retimeSourceFrames(
    previous: List<StudioFrame>,
    timedWords: List<TimedWord>,
    rebuild: (List<TimedWord>) -> List<StudioFrame>,
): List<StudioFrame> {
    if (timedWords.isEmpty()) return emptyList()
    fun key(word: TimedWord) = Triple(word.surahId, word.ayahNumber, word.wordIndex)
    require(timedWords.all { it.text.isNotBlank() && it.startMs >= 0 && it.endMs > it.startMs })
    require(timedWords.zipWithNext().all { (first, next) -> next.startMs >= first.startMs })

    fun rebind(groups: List<StudioFrame>, source: List<TimedWord>): List<StudioFrame>? {
        if (groups.isEmpty() || groups.any { it.words.isEmpty() }) return null
        if (groups.flatMap { it.words }.map(::key) != source.map(::key)) return null
        var offset = 0
        val result = groups.map { frame ->
            // Bind by occurrence, not a map that collapses a reciter's repeated phrase.
            val words = source.subList(offset, offset + frame.words.size)
            offset += words.size
            frame.copy(words = words, startMs = words.first().startMs, endMs = words.maxOf { it.endMs })
        }
        if (result.zipWithNext().any { (a,b) -> a.words.last().let { x -> b.words.first().let { y ->
            x.surahId == y.surahId && x.ayahNumber == y.ayahNumber && x.startMs == y.startMs && x.endMs == y.endMs
        } } }) return null
        return result
    }

    // Includes intentionally split/mixed basmalah frames and real repeated source occurrences.
    rebind(previous, timedWords)?.let { return it }

    val verseGroups = previous.mapNotNull { frame ->
        frame.words.filter { it.ayahNumber != 0 }.takeIf { it.isNotEmpty() }?.let { frame.copy(words = it) }
    }
    val verseWords = timedWords.filter { it.ayahNumber != 0 }
    rebind(verseGroups, verseWords)?.let { rebound ->
            val opening = timedWords.filter { it.ayahNumber == 0 }
            return if (opening.isEmpty()) rebound else listOf(
                StudioFrame(words = opening, startMs = opening.first().startMs, endMs = opening.maxOf { it.endMs }),
            ) + rebound
    }
    return rebuild(timedWords)
}

/** Estimated timings are only for local/silent manual mode, never labeled Quran API. */
fun manualTimedWords(verses: List<Verse>, secondsPerVerse: Int): List<TimedWord> {
    require(secondsPerVerse in 1..60)
    val duration = secondsPerVerse * 1_000L
    return verses.flatMapIndexed { verseIndex, verse ->
        val parts = verse.publisherTokens()
        parts.mapIndexed { wordIndex, text ->
            TimedWord(verse.surahId, verse.number, wordIndex + 1, text,
                verseIndex * duration + wordIndex * duration / parts.size,
                verseIndex * duration + (wordIndex + 1) * duration / parts.size,
                isVerseEnd = wordIndex == parts.lastIndex)
        }
    }
}

/** Warsh writes its joining alif with letters newer than some versions of Android. */
private val joiningAlif = Regex("[\u0870-\u0882]")

/** Comparison only: display always retains the publisher's original Unicode text. */
internal fun normalizeQuranWord(text: String): String = text
    .replace(joiningAlif, "ا").replace('ٱ', 'ا').replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
    .filter { Character.isLetter(it) && it != 'ـ' && it != 'ۥ' && it != 'ۦ' }

/** Preserve standalone pause/sajdah marks without treating them as spoken words. */
internal fun quranWordTokens(text: String): List<String> {
    val result = mutableListOf<String>()
    var prefix = ""
    text.trim().split(Regex("\\s+")).forEach { token ->
        if (normalizeQuranWord(token).isEmpty()) {
            if (result.isNotEmpty()) result[result.lastIndex] = result.last() + " " + token
            else prefix += "$token "
        } else {
            result += prefix + token
            prefix = ""
        }
    }
    if (prefix.isNotEmpty()) {
        if (result.isNotEmpty()) result[result.lastIndex] = result.last() + " " + prefix.trimEnd()
        else if (text.isNotBlank()) result += text
    }
    return result
}
