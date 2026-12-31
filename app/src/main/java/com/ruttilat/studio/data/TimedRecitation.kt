package com.ruttilat.studio.data

import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.studio.EffectsMath
import com.ruttilat.studio.studio.LayerText
import com.ruttilat.studio.studio.RowKind
import com.ruttilat.studio.studio.WrittenPassage
import com.ruttilat.studio.studio.WrittenPlace
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

/**
 * [text] is the word as its publisher writes it. [shown] is the same word with the signs the font of the package draws, and [at] its place among
 * the words that are written with it. A word that is said again has the same place again.
 */
internal data class SpokenWord(val number: Int, val text: String, val shown: String, val startMs: Long, val endMs: Long, val repeat: Boolean = false, val at: Int = 0)
/** Words of a verse that were timed together, from one number to another. */
internal data class SpokenPart(val from: Int, val to: Int, val text: String, val shown: String, val startMs: Long, val endMs: Long)
/** Words is null where the verse is only timed as a whole, or in [parts]. [publishedMs] is where the publisher begins it, whatever was changed since. */
internal data class SpokenVerse(val ayah: Int, val text: String, val shown: String, val startMs: Long, val endMs: Long, val words: List<SpokenWord>?, val byHand: Boolean, val publishedMs: Long, val parts: List<SpokenPart> = emptyList())
/** A translation as it is shown with its verse: whole, or in the pieces it was divided into. [word] is the word of the verse that a piece follows. */
internal data class SpokenMeaning(val ayah: Int, val text: String, val startMs: Long, val endMs: Long, val word: Int?, val said: String, val place: WrittenPlace? = null)
/** [opens] tells that a verse begins with this frame. [set] is its text line by line as the studio sets it, and [place] where that stands. */
internal data class ShownFrame(val shown: String, val startMs: Long, val endMs: Long, val words: List<SpokenWord>?, val opens: Boolean = true, val set: List<String>? = null, val place: WrittenPlace? = null,
    /** What is written before the first word that is heard here. */
    val before: List<String> = emptyList()) {
    /** The words as they are written, each of them once. */
    val once: List<SpokenWord>? get() = words?.distinctBy { it.at }?.sortedBy { it.at }

    /** Which of the [tokens] of the written text each of the words that are heard is, or null where the text has no such token. */
    fun placesIn(tokens: List<String>): List<Int?> {
        var next = 0
        before.forEach { word -> (next until tokens.size).firstOrNull { tokens[it] == word }?.let { next = it + 1 } }
        val places = once.orEmpty().associate { word -> word.at to (next until tokens.size).firstOrNull { tokens[it] == word.shown }?.also { next = it + 1 } }
        return words.orEmpty().map { places[it.at] }
    }
}
/** Something said of the verses while they are heard: where they are, or who recites them. With a [layer] it is what the person wrote over them. */
internal data class ShownDetail(val text: String, val startMs: Long, val endMs: Long, val place: WrittenPlace, val kind: RowKind = RowKind.DETAILS, val layer: String? = null, val color: Long? = null)

/** Where the text stands in the picture and how it looks, as fractions of the picture from its middle. */
internal data class TimedLook(val color: Long = 0xFFF8F3E8, val heard: Long = 0xFFE8CB83, val x: Float = 0f, val y: Float = 0f, val size: Float = 1f, val translationColor: Long = 0xFFE6E9E3, val translationSize: Float = 1f,
    val detailColor: Long = 0xFFF8F3E8, val motion: TextEffects = TextEffects())

/** A project on the clock of its own film, in plain pieces that other programs can read. Zero is the first moment of the sound that goes with it. */
internal class TimedRecitation(
    val title: String, val surah: Int, val surahName: String, val riwayah: Riwayah, val fromAyah: Int, val toAyah: Int,
    val reader: String, val source: String, val durationMs: Long, val leadInMs: Long, val frameRate: Int, val width: Int, val height: Int,
    val verses: List<SpokenVerse>, val frames: List<ShownFrame>, val usesQua: Boolean,
    val meaning: List<SpokenMeaning> = emptyList(), val translator: String = "", val look: TimedLook = TimedLook(), val details: List<ShownDetail> = emptyList(),
) {
    val font: String get() = if (riwayah == Riwayah.WARSH) "KFGQPC Warsh Uthmanic Script" else "KFGQPC HAFS Uthmanic Script"
    val timesWords: Boolean get() = verses.any { it.words != null }
}

private fun List<TimedWord>.shareTime(): Boolean = size > 1 && zipWithNext().any { (a, b) -> a.startMs == b.startMs && a.endMs == b.endMs }

internal fun StudioProject.timedRecitation(surahName: String, source: String, width: Int, height: Int, translator: String = "", written: (StudioFrame) -> List<WrittenPassage>? = { null }): TimedRecitation {
    val fontId = "uthmanic"
    val placed = frames.flatMap { frame -> frame.words.zip(frame.wordsIn(this, fontId)) }
    val published = sourceWords.groupBy { it.ayahNumber }.mapValues { (_, words) -> words.first().startMs + leadInMs }
    fun spoken(words: List<Pair<TimedWord, String>>): List<SpokenWord>? = words.takeUnless { it.map(Pair<TimedWord, String>::first).shareTime() }?.let { heard -> heard.map { it.first }.let { it.placesIn(it.asWritten()) } to heard }?.let { (places, heard) -> heard.mapIndexed { index, (word, shown) ->
        SpokenWord(word.wordIndex, word.text, shown, word.startMs, word.endMs, places.indexOf(places[index]) < index, places[index])
    } }
    fun together(words: List<Pair<TimedWord, String>>): List<SpokenPart> {
        if (!words.map { it.first }.shareTime()) return emptyList()
        val groups = mutableListOf<MutableList<Pair<TimedWord, String>>>()
        words.forEach { word -> if (groups.lastOrNull()?.last()?.first?.let { it.startMs == word.first.startMs && it.endMs == word.first.endMs } == true) groups.last() += word else groups += mutableListOf(word) }
        return if (groups.size < 2) emptyList() else groups.map { SpokenPart(it.first().first.wordIndex, it.last().first.wordIndex, it.joinToString(" ") { word -> word.first.text }, it.joinToString(" ") { word -> word.second }, it.first().first.startMs, it.first().first.endMs) }
    }
    val verses = placed.groupBy { it.first.ayahNumber }.map { (ayah, words) ->
        // The text of a verse is written once, however often a part of it is recited.
        val once = words.distinctBy { it.first.wordIndex }
        SpokenVerse(ayah, once.joinToString(" ") { it.first.text }, once.joinToString(" ") { it.second }, words.first().first.startMs, words.maxOf { it.first.endMs }, spoken(words), ayah in handTiming, published[ayah] ?: words.first().first.startMs, together(words))
    }
    val firstWith = HashMap<Int, StudioFrame>().apply { frames.forEach { frame -> frame.words.forEach { getOrPut(it.ayahNumber) { frame } } } }
    val sheets = frames.associateWith(written)
    /** Each set of verses that shares the screen, with the time it has. */
    val passages = frames.flatMap { frame -> sheets[frame]?.let { set -> set.mapIndexed { index, passage -> Triple(passage, passage.fromMs, set.getOrNull(index + 1)?.fromMs ?: frame.endMs) to frame.copy(words = frame.words.filter { it.ayahNumber in passage.ayahs }) } }.orEmpty() }
    fun begins(frame: StudioFrame, words: List<TimedWord>) = words.map { it.ayahNumber }.distinct().any { ayah -> frame.words.firstOrNull { it.ayahNumber == ayah }?.let { it === firstWith.getValue(ayah).words.first { word -> word.ayahNumber == ayah } } == true }
    /** The words that are heard in a frame and written in it. */
    fun said(frame: StudioFrame): List<SpokenWord>? = frame.heard.filter { frame.span?.contains(it) != false }.let { heard -> if (heard.isEmpty()) null else spoken(heard.zip(frame.wordsIn(this, fontId, heard))) }
    fun ahead(frame: StudioFrame): List<String> = if (frame.span == null) emptyList() else frame.writtenIn(this).let { written ->
        val heard = WrittenSpan.of(frame.heard) ?: return@let emptyList()
        frame.wordsIn(this, fontId, written.filter { it.ayahNumber < heard.fromAyah || it.ayahNumber == heard.fromAyah && it.wordIndex < heard.fromWord })
    }
    val shown = if (passages.isEmpty()) frames.map { frame -> ShownFrame(frame.textIn(this, fontId), frame.startMs, frame.endMs, said(frame), begins(frame, frame.words), before = ahead(frame)) }
        else passages.map { (passage, frame) ->
            val (set, from, until) = passage
            val written = frame.writtenIn(this)
            val drawn = frame.wordsIn(this, fontId, written)
            val lines = set.lines.map { line -> line.joinToString(" ") { index ->
                val word = written[index]
                drawn[index] + if (word.isVerseEnd && styleForAyah(word.ayahNumber).verseNumberStyle != "none") frame.copy(words = listOf(word), span = null).textIn(this, fontId).let { " " + it.substringAfterLast(' ') } else ""
            } }
            ShownFrame(frame.textIn(this, fontId), from, until, said(frame), begins(frame, frame.words), lines, set.place, ahead(frame))
        }
    /** Where a row is while [from] to [until]: under the longest of the frames it is seen with, so that it is never on another's place. */
    fun placed(kind: RowKind, ayah: Int?, from: Long, until: Long): WrittenPlace? = passages.filter { (passage, _) -> passage.second < until && passage.third > from }
        .flatMap { (passage, _) -> passage.first.rows.filter { it.kind == kind && (ayah == null || it.ayah == ayah) } }.map { it.place }.maxByOrNull { it.y }
    val meaning = placed.groupBy { it.first.ayahNumber }.flatMap { (ayah, words) ->
        val style = styleForAyah(ayah)
        val annotation = verseAnnotations[ayah]
        val timedApart = !words.map { it.first }.shareTime()
        fun said(from: Long, to: Long) = (if (timedApart) words.filter { (it.first.startMs + it.first.endMs) / 2 in from until to } else words).distinctBy { it.first.wordIndex }.sortedBy { it.first.wordIndex }.joinToString(" ") { it.second }
        when {
            !style.translationEnabled || annotation == null -> emptyList()
            style.translationMode == "words" -> if (!timedApart || words.any { annotation.wordTranslations[it.first.wordIndex].isNullOrBlank() }) emptyList()
                else words.map { (word, shown) -> SpokenMeaning(ayah, annotation.wordTranslations.getValue(word.wordIndex), word.startMs, word.endMs, word.wordIndex, shown) }
            annotation.translation.isBlank() -> emptyList()
            else -> saidMeaning(ayah)?.map { SpokenMeaning(ayah, it.text, it.startMs, it.endMs, it.word, said(it.startMs, it.endMs)) }
                ?: listOf(SpokenMeaning(ayah, annotation.translation, words.first().first.startMs, words.maxOf { it.first.endMs }, null, words.distinctBy { it.first.wordIndex }.joinToString(" ") { it.second }))
        }
    }
    val style = defaultVerseStyle()
    val look = TimedLook(style.textColor, textEffects.wordColor, style.textX.coerceIn(-.5f, .5f), style.textY.coerceIn(-.5f, .5f), (style.fontSize / 30f * style.textScale).coerceIn(.5f, 2.5f),
        style.translationColor, (style.translationFontSize / 18f * style.textScale).coerceIn(.6f, 2.5f), metadataDisplay.metadataColor, textEffects)
    // The same words stay as one, however many frames they are under.
    fun List<ShownDetail>.joined() = fold(mutableListOf<ShownDetail>()) { kept, next -> kept.apply {
        if (isNotEmpty() && last().text == next.text) this[lastIndex] = last().copy(endMs = next.endMs, place = maxOf(last().place, next.place, compareBy { it.y })) else add(next)
    } }
    val details = passages.flatMap { (passage, frame) -> passage.first.rows.filter { it.kind == RowKind.DETAILS }.map { row ->
        ShownDetail(EffectsMath.metadata(metadataDisplay, surahId, surahName, (if (frame.span == null) frame.words else frame.writtenIn(this)).map { it.ayahNumber }.distinct(), verseAnnotations), passage.second, passage.third, row.place, color = row.color.takeIf { it != metadataDisplay.metadataColor }) } }.filter { it.text.isNotBlank() }.joined() +
        passages.flatMap { (passage, _) -> passage.first.rows.filter { it.kind == RowKind.REFERENCE }.map { ShownDetail(it.text, passage.second, passage.third, it.place, RowKind.REFERENCE) } }.joined() +
        listOfNotNull(placed(RowKind.RECITER, null, 0, Long.MAX_VALUE)?.let { ShownDetail(EffectsMath.reciterLabel(this), 0, durationMs(), it, RowKind.RECITER, color = metadataDisplay.colorOf(SceneParts.RECITER).takeIf { it != metadataDisplay.metadataColor }) }) +
        // What a person wrote over the video goes as text too, each on a track of its own.
        mediaLayers.filter { it.visible && it.words != null }.mapNotNull { layer -> val words = checkNotNull(layer.words)
            ShownDetail(words.text, layer.startMs, minOf(layer.effectiveEnd(this), durationMs()), WrittenPlace(layer.x, layer.y, LayerText.SIZE * layer.scale * minOf(width, height) / 360f), RowKind.RECITER, layer.id, words.color).takeIf { it.endMs > it.startMs } }
    return TimedRecitation(title, surahId, surahName, riwayah, startAyah, endAyah, reciterDisplayName.ifBlank { studioReciter?.name.orEmpty() }, source, durationMs(), leadInMs, exportFrameRate, width, height, verses, shown, usesQuaTiming, meaning.map { it.copy(place = placed(RowKind.TRANSLATION, it.ayah, it.startMs, it.endMs)) }, translator, look, details)
}

/** Every file of times that goes with the sound. Each is written the way its own readers describe it. */
internal object TimingFiles {
    private class Cue(val startMs: Long, val endMs: Long, val text: String)

    /** One piece of text gives way to the next: no two are on the screen at once. */
    private fun List<Cue>.apart(): List<Cue> = mapIndexed { index, cue -> getOrNull(index + 1)?.let { next -> Cue(cue.startMs, minOf(cue.endMs, next.startMs).coerceAtLeast(cue.startMs + 1), cue.text) } ?: cue }

    private fun verseMark(ayah: Int) = if (ayah > 0) " ﴿${ayahNumeral(ayah)}﴾" else ""
    private fun verses(r: TimedRecitation) = r.verses.map { Cue(it.startMs, it.endMs, it.shown + verseMark(it.ayah)) }.apart()
    private fun frames(r: TimedRecitation) = r.frames.map { Cue(it.startMs, it.endMs, it.shown) }.apart()
    /** A verse that is only timed as a whole stays whole: its words are not given times nobody measured. */
    private fun words(r: TimedRecitation) = r.verses.flatMap { verse -> verse.words?.map { Cue(it.startMs, it.endMs, it.shown) } ?: verse.parts.map { Cue(it.startMs, it.endMs, it.shown) }.ifEmpty { listOf(Cue(verse.startMs, verse.endMs, verse.shown)) } }.apart()

    fun versesSrt(r: TimedRecitation) = srt(verses(r))
    fun framesSrt(r: TimedRecitation) = srt(frames(r))
    fun wordsSrt(r: TimedRecitation) = srt(words(r))

    fun translationSrt(r: TimedRecitation) = srt(r.meaning.map { Cue(it.startMs, it.endMs, it.text) }.apart())
    /** The words that are heard, and under them what is shown of the translation meanwhile. */
    fun togetherSrt(r: TimedRecitation) = srt(r.meaning.map { Cue(it.startMs, it.endMs, if (it.said.isEmpty()) it.text else "${it.said}\r\n${it.text}") }.apart())

    private fun srt(cues: List<Cue>) = cues.withIndex().joinToString("\r\n") { (index, cue) -> "${index + 1}\r\n${clock(cue.startMs, ',')} --> ${clock(cue.endMs, ',')}\r\n${cue.text}\r\n" }

    /** The verses, each word opened by its own time, as browsers follow it. */
    fun vtt(r: TimedRecitation): String = "WEBVTT\n\n" + r.frames.mapIndexed { index, frame ->
        val end = r.frames.getOrNull(index + 1)?.let { minOf(frame.endMs, it.startMs) }?.coerceAtLeast(frame.startMs + 1) ?: frame.endMs
        var last = frame.startMs
        val text = frame.once?.joinToString(" ") { if (it.startMs in last + 1..<end) "<${clock(it.startMs, '.')}><c>${it.shown}</c>".also { _ -> last = it.startMs } else "<c>${it.shown}</c>" } ?: frame.shown
        "${index + 1}\n${clock(frame.startMs, '.')} --> ${clock(end, '.')}\n$text\n"
    }.joinToString("\n")

    /**
     * The frames in the font of the package, the word that is heard in another colour. A colour inside a line parts it, and players then
     * order the parts from the left. So every word stands at a place of its own, which [width], in ems, measures.
     */
    fun ass(r: TimedRecitation, width: (String) -> Float): String = buildString {
        val short = minOf(r.width, r.height)
        val em = short * .085f
        // The size in this format is that of a line of the font, not of its letters.
        val size = (em * if (r.riwayah == Riwayah.WARSH) 1.7334f else 1.7578f).roundToInt()
        append("[Script Info]\r\nTitle: ${r.title.lines().first()}\r\nScriptType: v4.00+\r\nWrapStyle: 0\r\nScaledBorderAndShadow: yes\r\nPlayResX: ${r.width}\r\nPlayResY: ${r.height}\r\n\r\n")
        append("[V4+ Styles]\r\nFormat: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\r\n")
        // 178 is the Arabic character set: readers that choose fonts by it find the right one.
        for ((name, color) in listOf("Quran" to "&H00FFFFFF", "Heard" to "&H0083CBE8")) append("Style: $name,${r.font},$size,$color,$color,&H64000000,&H64000000,0,0,0,0,100,100,0,0,1,2,1,5,60,60,60,178\r\n")
        if (r.meaning.isNotEmpty()) append("Style: Translation,Arial,${(short * .05f).roundToInt()},&H00F2F2F2,&H00F2F2F2,&H64000000,&H64000000,0,0,0,0,100,100,0,0,1,1.5,0,2,80,80,${(r.height * .2f).roundToInt()},1\r\n")
        append("\r\n[Events]\r\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\r\n")
        r.frames.forEachIndexed { index, frame ->
            val end = r.frames.getOrNull(index + 1)?.let { minOf(frame.endMs, it.startMs) }?.coerceAtLeast(frame.startMs + 10) ?: frame.endMs
            // The signs that close the verses stand between the words, and are not lit. Both fonts have a sign that holds the number, which reads the same in every player.
            val shown = frame.shown.split(' ').filter { it.isNotEmpty() }.map { if (it.startsWith('﴿')) "\u06DD" + it.trim('﴿', '﴾') else it }
            val said = frame.placesIn(shown)
            val space = width(" ").coerceAtLeast(.18f) * em
            val lines = mutableListOf(mutableListOf<Int>())
            fun length(line: List<Int>) = line.sumOf { width(shown[it]).toDouble() * em }.toFloat() + space * (line.size - 1)
            shown.indices.forEach { word -> if (lines.last().isNotEmpty() && length(lines.last() + word) > r.width * .88f) lines += mutableListOf(word) else lines.last() += word }
            lines.forEachIndexed { row, line ->
                val y = r.height / 2f + (row - (lines.size - 1) / 2f) * em * 1.9f
                var right = r.width / 2f + length(line) / 2f
                line.forEach { at ->
                    val wide = width(shown[at]) * em
                    val place = "{\\an5\\pos(${(right - wide / 2f).roundToInt()},${y.roundToInt()})}${shown[at]}"
                    append(dialogue(frame.startMs, end, place))
                    frame.words?.forEachIndexed { heard, word ->
                        val until = minOf(frame.words.getOrNull(heard + 1)?.startMs ?: end, end)
                        if (said[heard] == at && until > word.startMs) append(dialogue(word.startMs, until, place, "Heard", 1))
                    }
                    right -= wide + space
                }
            }
        }
        r.meaning.map { Cue(it.startMs, it.endMs, it.text) }.apart().forEach { append(dialogue(it.startMs, it.endMs, it.text.replace("\n", "\\N"), "Translation")) }
    }
    private fun dialogue(start: Long, end: Long, text: String, style: String = "Quran", layer: Int = 0) = "Dialogue: $layer,${assClock(start)},${assClock(end)},$style,,0,0,0,,$text\r\n"

    /** A line for each frame and a time before each word, for programs that show words as they are heard. */
    fun lrc(r: TimedRecitation): String = "[ti:${r.surahName}]\n[ar:${r.reader}]\n[length:${lrcClock(r.durationMs)}]\n" + r.frames.joinToString("\n") { frame ->
        "[${lrcClock(frame.startMs)}]" + (frame.once?.joinToString(" ") { "<${lrcClock(it.startMs)}>${it.shown}" } ?: frame.shown)
    } + "\n[${lrcClock(r.durationMs)}]\n"

    /** What a marker is called: surah, verse, and the word inside it. It is by this name that the times are read back. */
    private fun name(r: TimedRecitation, verse: SpokenVerse, word: SpokenWord? = null) = "${r.surah}:${verse.ayah}" + if (word == null) "" else ":${word.number} ${word.text}"
    private class Mark(val startMs: Long, val endMs: Long, val name: String)
    private fun marks(r: TimedRecitation, words: Boolean) = r.verses.flatMap { verse ->
        verse.words?.takeIf { words }?.map { Mark(it.startMs, it.endMs, name(r, verse, it)) } ?: verse.parts.takeIf { words && it.isNotEmpty() }?.map { Mark(it.startMs, it.endMs, "${name(r, verse)}:${if (it.from == it.to) "${it.from}" else "${it.from}-${it.to}"} ${it.text}") } ?: listOf(Mark(verse.startMs, verse.endMs, name(r, verse)))
    }

    fun audacity(r: TimedRecitation, words: Boolean) = marks(r, words).joinToString("") { "${seconds(it.startMs)}\t${seconds(it.endMs)}\t${it.name}\n" }
    fun audition(r: TimedRecitation, words: Boolean) = "Name\tStart\tDuration\tTime Format\tType\tDescription\n" +
        marks(r, words).joinToString("") { "${it.name}\t${shortClock(it.startMs)}\t${shortClock(it.endMs - it.startMs)}\tdecimal\tCue\t\n" }
    fun reaper(r: TimedRecitation, words: Boolean) = "#,Name,Start,End,Length\n" +
        marks(r, words).withIndex().joinToString("") { (index, it) -> "R${index + 1},\"${it.name}\",${shortClock(it.startMs)},${shortClock(it.endMs)},${shortClock(it.endMs - it.startMs)}\n" }

    /** Markers for a timeline that begins at one hour and has [frameRate][TimedRecitation.frameRate] frames in a second, as new timelines do. */
    fun resolve(r: TimedRecitation, words: Boolean): String = "TITLE: ${r.surah}:${r.fromAyah}-${r.toAyah}\r\nFCM: NON-DROP FRAME\r\n\r\n" + marks(r, words).withIndex().joinToString("") { (index, it) ->
        val at = frameOf(it.startMs, r.frameRate)
        val length = (frameOf(it.endMs, r.frameRate) - at).coerceAtLeast(1)
        val number = String.format(Locale.US, "%03d", index + 1)
        val from = timecode(at, r.frameRate)
        val to = timecode(at + 1, r.frameRate)
        "$number  001      V     C        $from $to $from $to  \r\n |C:ResolveColorGreen |M:${it.name} |D:$length\r\n\r\n"
    }

    fun csv(r: TimedRecitation): String = "\uFEFFsurah,ayah,word,text,start_ms,end_ms,start,end\r\n" + r.verses.flatMap { verse ->
        verse.words?.map { "${r.surah},${verse.ayah},${it.number},${quoted(it.text)},${it.startMs},${it.endMs},${clock(it.startMs, '.')},${clock(it.endMs, '.')}\r\n" }
            ?: verse.parts.takeIf { it.isNotEmpty() }?.map { "${r.surah},${verse.ayah},${it.from}-${it.to},${quoted(it.text)},${it.startMs},${it.endMs},${clock(it.startMs, '.')},${clock(it.endMs, '.')}\r\n" }
            ?: listOf("${r.surah},${verse.ayah},,${quoted(verse.text)},${verse.startMs},${verse.endMs},${clock(verse.startMs, '.')},${clock(verse.endMs, '.')}\r\n")
    }.joinToString("")
    private fun quoted(text: String) = "\"" + text.replace("\"", "\"\"") + "\""

    fun translationCsv(r: TimedRecitation): String = "\uFEFFsurah,ayah,follows_word,text,start_ms,end_ms,start,end\r\n" + r.meaning.joinToString("") {
        "${r.surah},${it.ayah},${it.word ?: ""},${quoted(it.text)},${it.startMs},${it.endMs},${clock(it.startMs, '.')},${clock(it.endMs, '.')}\r\n" }

    fun json(r: TimedRecitation, sound: String): String {
        fun word(it: SpokenWord) = JSONObject().put("n", it.number).put("text", it.text).put("shown", it.shown).put("startMs", it.startMs).put("endMs", it.endMs).apply { if (it.repeat) put("repeat", true) }
        return JSONObject().put("format", FORMAT).put("version", 1)
            .put("surah", JSONObject().put("number", r.surah).put("name", r.surahName)).put("from", r.fromAyah).put("to", r.toAyah).put("riwayah", r.riwayah.storageValue)
            .put("reciter", r.reader).put("source", r.source).put("font", r.font)
            .put("sound", JSONObject().put("file", sound).put("durationMs", r.durationMs).put("leadInMs", r.leadInMs))
            .apply { if (r.usesQua) put("timing", QUA_NOTICE) }
            .put("verses", JSONArray(r.verses.map { verse ->
                JSONObject().put("ayah", verse.ayah).put("text", verse.text).put("shown", verse.shown).put("startMs", verse.startMs).put("endMs", verse.endMs)
                    .put("timedBy", if (verse.byHand) "person" else "publisher").put("publishedMs", verse.publishedMs).apply { verse.words?.let { put("words", JSONArray(it.map(::word))) } }
                    // Words that were timed together: from the first of them to the last.
                    .apply { if (verse.parts.isNotEmpty()) put("parts", JSONArray(verse.parts.map { JSONObject().put("from", it.from).put("to", it.to).put("text", it.text).put("shown", it.shown).put("startMs", it.startMs).put("endMs", it.endMs) })) }
            }))
            .apply { if (r.meaning.isNotEmpty()) put("translation", JSONObject().put("translator", r.translator).put("pieces", JSONArray(r.meaning.map { piece ->
                JSONObject().put("ayah", piece.ayah).put("text", piece.text).put("startMs", piece.startMs).put("endMs", piece.endMs).apply { piece.word?.let { put("followsWord", it) } } }))) }
            .put("frames", JSONArray(r.frames.map { JSONObject().put("shown", it.shown).put("startMs", it.startMs).put("endMs", it.endMs) })).toString(1)
    }

    const val FORMAT = "ruttilat-timing"
    const val QUA_NOTICE = "QUD Technologies - Qur'anic Universal Audio (https://qud.dev)"

    /** Times that were changed elsewhere, read back for the verses of this recording. Null when the file holds none of them. */
    fun read(text: String, surah: Int, source: List<TimedWord>, leadInMs: Long): Map<Int, List<WordClock>>? {
        val counts = source.groupBy { it.ayahNumber }.mapValues { (_, words) -> words.maxOf { it.wordIndex } }
        val base = source.groupBy { it.ayahNumber }.mapValues { (_, words) -> words.first().startMs }
        val plain = text.trimStart('\uFEFF', ' ', '\n', '\r')
        val found = if (plain.startsWith("{")) readJson(plain, surah) else readLabels(plain, surah, base, leadInMs)
        return found?.filter { (ayah, clocks) -> counts[ayah]?.let(clocks::fitsText) == true }?.takeIf { it.isNotEmpty() }
    }

    private fun readJson(text: String, surah: Int): Map<Int, List<WordClock>>? = runCatching {
        val root = JSONObject(text)
        require(root.getString("format") == FORMAT && root.getInt("version") == 1 && root.getJSONObject("surah").getInt("number") == surah)
        val verses = root.getJSONArray("verses")
        (0 until verses.length()).mapNotNull { index ->
            val verse = verses.getJSONObject(index)
            val from = verse.getLong("publishedMs")
            verse.optJSONArray("parts")?.let { parts -> return@mapNotNull verse.getInt("ayah") to (0 until parts.length()).map(parts::getJSONObject).flatMap { part -> (part.getInt("from")..part.getInt("to")).map { WordClock(it, part.getLong("startMs") - from, part.getLong("endMs") - from) } } }
            val words = verse.optJSONArray("words") ?: return@mapNotNull null
            verse.getInt("ayah") to (0 until words.length()).map { at -> words.getJSONObject(at).let { WordClock(it.getInt("n"), it.getLong("startMs") - from, it.getLong("endMs") - from) } }
        }.toMap()
    }.getOrNull()

    private val label = Regex("""\s*(\d+(?:[.,]\d+)?)\t(\d+(?:[.,]\d+)?)\t\s*(\d{1,3}):(\d{1,3}):(\d{1,3})(?:-(\d{1,3}))?(?:\s.*)?""")
    private fun readLabels(text: String, surah: Int, base: Map<Int, Long>, leadInMs: Long): Map<Int, List<WordClock>> = text.lineSequence().mapNotNull(label::matchEntire).flatMap { row ->
        val (start, end, chapter, ayah, word, to) = row.destructured
        val from = base[ayah.toInt()]?.takeIf { chapter.toInt() == surah } ?: return@flatMap emptyList()
        fun ms(value: String) = Math.round(value.replace(',', '.').toDouble() * 1000) - leadInMs - from
        (word.toInt()..(to.toIntOrNull() ?: word.toInt())).map { ayah.toInt() to WordClock(it, ms(start), ms(end)) }
    }.groupBy({ it.first }, { it.second }).mapValues { (_, clocks) -> clocks.sortedBy { it.startMs } }

    private fun clock(ms: Long, point: Char) = String.format(Locale.US, "%02d:%02d:%02d%c%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, point, ms % 1000)
    private fun assClock(ms: Long) = ((ms + 5) / 10).let { String.format(Locale.US, "%d:%02d:%02d.%02d", it / 360_000, it / 6_000 % 60, it / 100 % 60, it % 100) }
    private fun lrcClock(ms: Long) = ((ms + 5) / 10).let { String.format(Locale.US, "%02d:%02d.%02d", it / 6_000, it / 100 % 60, it % 100) }
    private fun shortClock(ms: Long) = if (ms >= 3_600_000) String.format(Locale.US, "%d:%02d:%02d.%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000) else String.format(Locale.US, "%d:%02d.%03d", ms / 60_000, ms / 1000 % 60, ms % 1000)
    private fun seconds(ms: Long) = String.format(Locale.US, "%d.%06d", ms / 1000, ms % 1000 * 1000)
    private fun frameOf(ms: Long, rate: Int) = Math.round(ms * rate / 1000.0)
    private fun timecode(frame: Long, rate: Int): String { val at = frame + 3_600L * rate; return String.format(Locale.US, "%02d:%02d:%02d:%02d", at / rate / 3600, at / rate / 60 % 60, at / rate % 60, at % rate) }
}
