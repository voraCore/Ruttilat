package com.ruttilat.studio.studio

import com.ruttilat.studio.data.PartFormat
import com.ruttilat.studio.data.PinPeriod
import com.ruttilat.studio.data.SurahLines
import com.ruttilat.studio.data.ayahNumeral
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.spokenName
import com.ruttilat.studio.R
import com.ruttilat.studio.data.MetadataDisplay
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.TimedWord
import com.ruttilat.studio.data.VerseAnnotation
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.VerseMap
import com.ruttilat.studio.data.placesIn
import com.ruttilat.studio.data.saidMeaning
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.styleForAyah

/**
 * [wipe] is the part of the lines already uncovered, from the first letter of each line. [blur] is counted in the height of the letters, and
 * [light] is how far a band of light has come over them, or less than nothing while there is none.
 */
internal data class TextEffectPose(val alpha: Float = 1f, val offsetY: Float = 0f, val scale: Float = 1f, val wipe: Float = 1f, val blur: Float = 0f, val light: Float = -1f)
/**
 * [lit] moves a word from the text colour to the highlight colour, and [glow] is the light around it. [fill] is the part of the word that has
 * its colour already, from its first letter, and [line] the part of it that is underlined, as strongly as [drawn] says.
 */
internal data class WordLook(val alpha: Float = 1f, val lit: Float = 0f, val blur: Float = 0f, val glow: Float = 0f, val fill: Float = 0f, val line: Float = 0f, val drawn: Float = 0f)
internal data class SourceInterval(val startMs: Long, val endMs: Long)
/** One part of the line of details, under its name in [SceneParts]. */
internal data class SceneDetail(val part: String, val text: String)

internal data class AnnotationLine(val ayah: Int, val text: String, val translation: Boolean,
    val sourceReference: String? = null,
    /** The same text in the pieces it is shown in, when it is divided. */
    val pieces: List<String> = emptyList())

/** All times are absolute timeline milliseconds, never inferred translation/word alignments. */
internal object EffectsMath {
    /** What stands beside the verses for a time of its own comes and goes this gently. */
    private const val COMES_MS = 400L
    const val NO_VERSE = -1
    fun animated(effects: TextEffects): Boolean = effects.fadeInMs > 0 || effects.fadeOutMs > 0 ||
        (effects.entrance != "none" && effects.entranceDurationMs > 0)

    fun followsWords(effects: TextEffects): Boolean = effects.wordStyle != "none"

    /** The picture of these verses changes inside the frame in a way no single transform of a finished drawing can show. */
    fun needsClock(project: StudioProject, frame: StudioFrame): Boolean {
        val ayahs = frame.words.map { it.ayahNumber }.distinct()
        val all = ayahs.map { forAyah(project, it) }
        return all.any { followsWords(it) || it.entrance in inside && it.entranceDurationMs > 0 } || ayahs.size > 1 && all.any(::animated)
    }

    private const val WORD_EASE_MS = 150f
    /** Arrivals that change the letters themselves, and not only the place of the whole. */
    private val inside = setOf("wipe", "blur", "words", "lines", "light")
    /** Arrivals that every part of a long verse makes again, because its words are new. */
    private val everyPart = setOf("blur", "words", "lines", "light")

    private fun smooth(value: Float): Float = value.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    /** A word or a line that waits for its turn, [place] of [count], in an arrival that gives them one after another. */
    fun turn(effects: TextEffects, part: SourceInterval, place: Int, count: Int, timeMs: Long?): Float {
        if (timeMs == null || effects.entranceDurationMs <= 0) return 1f
        val whole = effects.entranceDurationMs.toFloat()
        val own = (whole * .45f).coerceAtLeast(160f)
        val step = if (count < 2) 0f else (whole - own).coerceAtLeast(0f) / (count - 1)
        return smooth((timeMs - part.startMs - step * place) / own)
    }

    /** A word is lit from the start of its own clock until the next clock starts, so a pause keeps the last word in place. */
    fun wordLook(effects: TextEffects, words: List<TimedWord>, index: Int, timeMs: Long?): WordLook {
        if (timeMs == null || !followsWords(effects)) return WordLook()
        fun begun(word: TimedWord?, ease: Float = WORD_EASE_MS) = if (word == null) 0f else ((timeMs - word.startMs) / ease).coerceIn(0f, 1f)
        val word = words[index]
        // Words that share one time, as in a verse that is timed as a whole, stand out together.
        val next = (index + 1..words.lastIndex).firstOrNull { words[it].startMs > word.startMs }?.let(words::get)
        val begun = begun(word)
        val lit = begun * (1f - begun(next))
        val warm = begun(word, 220f) * (1f - begun(next, 300f))
        return when (effects.wordStyle) {
            // Each word clears in its own place as it is said, and shines while it is.
            "bloom" -> smooth((timeMs - word.startMs + 250) / 800f).let { come -> WordLook(come, warm, (1 - come) * BLOOM_BLUR, warm) }
            "glow" -> WordLook(1f, warm, glow = warm)
            "fill" -> ((timeMs - word.startMs) / ((next?.startMs ?: word.endMs).coerceAtMost(maxOf(word.endMs, word.startMs + 1)) - word.startMs).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f).let { WordLook(1f, if (it >= 1f) 1f else 0f, fill = it) }
            "line" -> WordLook(1f, line = 1 - (1 - begun(word, 420f)).let { it * it * it }, drawn = begun(word, 60f) * (1f - begun(next, 260f)))
            "color" -> WordLook(1f, lit)
            "trail" -> WordLook(1f, begun)
            "focus" -> WordLook(.34f + .66f * lit)
            "reveal" -> WordLook(begun)
            else -> WordLook()
        }
    }

    /** How each written word looks. A word that is said again answers to every time it is said, and is never written twice for it. */
    fun wordLooks(effects: (Int) -> TextEffects, said: List<TimedWord>, written: List<TimedWord>, timeMs: Long?): List<WordLook> {
        val looks = said.indices.map { wordLook(effects(said[it].ayahNumber), said, it, timeMs) }
        if (said === written) return looks
        val times = said.placesIn(written).let { places -> looks.indices.groupBy { places[it] } }
        val heard = times.keys.filter { it >= 0 }.minOrNull() ?: written.size
        return written.indices.map { place -> times[place]?.map(looks::get)?.let { all ->
            val drawn = all.maxBy { it.drawn }
            WordLook(all.maxOf { it.alpha }, all.maxOf { it.lit }, all.minOf { it.blur }, all.maxOf { it.glow }, all.maxOf { it.fill }, drawn.line, drawn.drawn)
        } ?: unheard(effects(written[place].ayahNumber), place < heard, timeMs) }
    }

    /** A word that is written here and not heard here looks as one that was read already, or as one that is still to come. It is always there to be read. */
    private fun unheard(effects: TextEffects, before: Boolean, timeMs: Long?): WordLook = when {
        timeMs == null || !followsWords(effects) -> WordLook()
        effects.wordStyle == "focus" -> WordLook(.34f)
        !before -> WordLook(1f)
        effects.wordStyle == "fill" -> WordLook(1f, 1f, fill = 1f)
        effects.wordStyle == "trail" -> WordLook(1f, 1f)
        effects.wordStyle == "line" -> WordLook(1f, line = 1f)
        else -> WordLook(1f)
    }

    private const val BLOOM_BLUR = .16f
    private const val ARRIVAL_BLUR = .3f

    /** Which word carries the plate, and how far it has come from the word before it. */
    fun plate(words: List<TimedWord>, timeMs: Long?): Pair<Int, Float>? {
        if (timeMs == null) return null
        val index = words.indexOfLast { it.startMs <= timeMs }
        if (index < 0 || index > 0 && words[index - 1].startMs == words[index].startMs) return null
        val moved = ((timeMs - words[index].startMs) / (WORD_EASE_MS * 1.3f)).coerceIn(0f, 1f)
        return index to 1f - (1f - moved) * (1f - moved) * (1f - moved)
    }
    /**
     * The verses of a frame that share the screen, in order. A verse that fades away before its frame ends gives its place up, so the
     * one after it opens a passage of its own and begins at the start of a line instead of beside an empty space.
     */
    fun passages(project: StudioProject, frame: StudioFrame): List<List<Int>> {
        // Without verses there is one passage, of no verse.
        val ayahs = frame.words.map { it.ayahNumber }.distinct().ifEmpty { listOf(NO_VERSE) }
        val result = mutableListOf(mutableListOf<Int>())
        ayahs.forEachIndexed { index, ayah ->
            result.last() += ayah
            if (index < ayahs.lastIndex && forAyah(project, ayah).fadeOutMs > 0 && interval(project, frame, ayah).endMs < frame.endMs) result += mutableListOf<Int>()
        }
        return result
    }

    fun interval(project: StudioProject, frame: StudioFrame, ayah: Int): SourceInterval {
        val first = frame.words.firstOrNull { it.ayahNumber == ayah }
        val position = (first?.startMs ?: frame.startMs) - project.leadInMs
        val page = project.sourceAudioPages.firstOrNull { position in it.startMs until it.startMs + it.durationMs }
        val source = project.frames.asSequence().flatMap { it.words.asSequence() }.filter { word ->
            word.ayahNumber == ayah && (page == null || word.startMs - project.leadInMs in page.startMs until page.startMs + page.durationMs)
        }.toList()
            .ifEmpty { frame.words.filter { it.ayahNumber == ayah } }
        return SourceInterval(source.minOfOrNull { it.startMs } ?: frame.startMs,
            source.maxOfOrNull { it.endMs } ?: frame.endMs)
    }

    /** What this frame shows of a verse. It stays through a pause of the reciter, until the next part of the same verse takes its place. */
    fun part(project: StudioProject, frame: StudioFrame, ayah: Int, verse: SourceInterval): SourceInterval {
        val next = if (frame.endMs >= verse.endMs) null else project.frames.firstOrNull { it.startMs >= frame.endMs && it.words.any { word -> word.ayahNumber == ayah } }
        val start = maxOf(verse.startMs, frame.startMs).coerceAtMost(verse.endMs)
        return SourceInterval(start, (next?.startMs ?: verse.endMs).coerceIn(start, maxOf(start, verse.endMs)))
    }

    /** The entrance belongs to the whole verse; the fades belong to every [part] of it, and are quicker where the recitation does not stop. */
    fun pose(effects: TextEffects, interval: SourceInterval, timeMs: Long?, slideDistance: Float, part: SourceInterval = interval): TextEffectPose {
        if (timeMs == null || !animated(effects)) return TextEffectPose()
        val shown = (part.endMs - part.startMs).coerceAtLeast(1)
        val opens = part.startMs <= interval.startMs
        val closes = part.endMs >= interval.endMs
        fun fade(length: Long, own: Boolean) = length.coerceIn(0, if (opens && closes) shown else shown / if (own) 2 else 4)
        val relative = timeMs - interval.startMs
        val fadeIn = fade(effects.fadeInMs, opens)
        val fadeOut = fade(effects.fadeOutMs, closes)
        val incoming = if (fadeIn > 0) ((timeMs - part.startMs).toDouble() / fadeIn).coerceIn(0.0, 1.0).toFloat() else 1f
        val outgoing = if (fadeOut > 0) ((part.endMs - timeMs).toDouble() / fadeOut).coerceIn(0.0, 1.0).toFloat() else 1f
        val alpha = if (relative < 0) 0f else minOf(incoming, outgoing)
        val progress = if (effects.entranceDurationMs <= 0) 1f else
            ((if (effects.entrance in everyPart) timeMs - part.startMs else relative).toDouble() / effects.entranceDurationMs).coerceIn(0.0, 1.0).toFloat()
        val eased = 1f - (1f - progress) * (1f - progress) * (1f - progress)
        return when (effects.entrance) {
            "slideUp" -> TextEffectPose(alpha, slideDistance * (1f - eased), 1f)
            "slideDown" -> TextEffectPose(alpha, -slideDistance * (1f - eased), 1f)
            "zoomIn" -> TextEffectPose(alpha, 0f, .86f + .14f * eased)
            "zoomOut" -> TextEffectPose(alpha, 0f, 1.16f - .16f * eased)
            "wipe" -> TextEffectPose(alpha, wipe = eased)
            // It leaves the way it came.
            "blur" -> TextEffectPose(alpha * smooth(progress * 1.6f), blur = maxOf(1f - eased, if (fadeOut > 0) 1f - outgoing else 0f) * ARRIVAL_BLUR)
            "light" -> TextEffectPose(alpha, light = if (progress in .001f..<1f) smooth(progress) else -1f)
            else -> TextEffectPose(alpha)
        }
    }

    /** When a pinned thing is seen, and how long it takes to come and to go. */
    data class Presence(val fromMs: Long, val untilMs: Long, val comesMs: Long, val goesMs: Long, val withVerses: Boolean) {
        /** A paused scene shows it whole, as it shows the verse. */
        fun at(timeMs: Long?, settled: Boolean = false): Float = when {
            timeMs == null || settled && withVerses -> 1f
            settled -> if (timeMs in fromMs until untilMs) 1f else 0f
            else -> minOf(if (fromMs == Long.MIN_VALUE) 1f else ((timeMs - fromMs).toFloat() / comesMs), if (untilMs == Long.MAX_VALUE) 1f else ((untilMs - timeMs).toFloat() / goesMs)).coerceIn(0f, 1f)
        }
    }

    /** Of everything that is pinned, and of the dots beside it, which are there from the first verse to the last. */
    fun presences(project: StudioProject): Map<String, Presence> {
        val display = project.metadataDisplay
        val first = project.frames.firstOrNull()
        val last = project.frames.lastOrNull()
        return (if (display.pinned.isEmpty()) emptySet() else display.pinned + DETAIL_SEPARATOR).associateWith { part ->
            val period = display.periodOf(part)
            when {
                period.kind == PinPeriod.OWN -> {
                    val fade = minOf(COMES_MS, (period.endMs - period.startMs) / 2).coerceAtLeast(1)
                    Presence(if (period.startMs <= 0) Long.MIN_VALUE else period.startMs, if (period.endMs >= project.durationMs()) Long.MAX_VALUE else period.endMs, fade, fade, false)
                }
                period.kind == PinPeriod.FILM || first == null || last == null -> Presence(Long.MIN_VALUE, Long.MAX_VALUE, 1, 1, true)
                else -> {
                    val opening = forAyah(project, first.words.firstOrNull()?.ayahNumber ?: 0)
                    val closing = forAyah(project, last.words.lastOrNull()?.ayahNumber ?: 0)
                    // Verses without an entrance are held from the first moment to the last one, and so is what stands with them.
                    val from = if (animated(opening) || project.sourceAudioPages.any { it.preludeEndMs > 0 }) first.startMs else Long.MIN_VALUE
                    Presence(from, if (animated(closing)) last.endMs else Long.MAX_VALUE,
                        if (!animated(opening)) 1 else opening.fadeInMs.takeIf { it > 0 } ?: COMES_MS, closing.fadeOutMs.coerceAtLeast(1), true)
                }
            }
        }
    }

    fun preludeAlpha(project: StudioProject, timeMs: Long?): Float {
        val page = timeMs?.let { now -> project.sourceAudioPages.firstOrNull { now - project.leadInMs in it.startMs until it.startMs + it.preludeEndMs } } ?: return 1f
        val from = page.startMs + project.leadInMs
        return pose(project.textEffects.copy(entrance = "none"), SourceInterval(from + page.istiadhaStartMs, from + page.istiadhaEndMs), timeMs, 0f).alpha
    }

    fun forAyah(project: StudioProject, ayah: Int): TextEffects = project.verseEffects[ayah] ?: project.textEffects

    fun frameAnimated(project: StudioProject, frame: StudioFrame): Boolean =
        frame.words.any { word -> forAyah(project, word.ayahNumber).let { animated(it) || followsWords(it) } } || project.meaningTiming.isNotEmpty() && frame.words.map { it.ayahNumber }.distinct().any { project.saidMeaning(it) != null }

    /** The verses of a frame share one line: the chapter is named once, then the numbers run from the first to the last. */
    fun metadata(display: MetadataDisplay, surahId: Int, surahName: String, ayahs: List<Int>, annotations: Map<Int, VerseAnnotation>): String =
        details(display, surahId, surahName, ayahs, annotations).joinToString(DETAIL_SEPARATOR) { SurahLines.readable(it.text) }

    const val DETAIL_SEPARATOR = "  ·  "

    fun details(display: MetadataDisplay, surahId: Int, surahName: String, ayahs: List<Int>, annotations: Map<Int, VerseAnnotation>): List<SceneDetail> = buildList {
        val numbered = ayahs.filter { it > 0 }.sorted()
        if (display.showSurah) add(SceneDetail(SceneParts.SURAH, surahLine(display, surahId, surahName)))
        if (display.showLatin) add(SceneDetail(SceneParts.LATIN, SurahLines.latinLine(surahId, display.formatOf(SceneParts.LATIN))))
        if (display.showAyah) {
            val runs = numbered.fold(mutableListOf<MutableList<Int>>()) { runs, ayah -> runs.apply { if (lastOrNull()?.last() == ayah - 1) last() += ayah else add(mutableListOf(ayah)) } }
            add(SceneDetail(SceneParts.AYAH, (listOfNotNull(say(R.string.basmalah).takeIf { 0 in ayahs }) + runs.map { verseNumber(display.formatOf(SceneParts.AYAH), surahId, it.first(), it.last()) }).joinToString(say(R.string.list_separator))))
        }
        places.filterKeys(display::shows).forEach { (part, value) ->
            val known = numbered.mapNotNull { annotations[it]?.let(value) }.filter { it > 0 }
            if (known.isNotEmpty()) add(SceneDetail(part, "${placeName(part)} ${span(known.min(), known.max())}"))
        }
    }.filter { it.text.isNotBlank() }

    private fun surahLine(display: MetadataDisplay, surahId: Int, surahName: String): String = when (val format = display.formatOf(SceneParts.SURAH)) {
        PartFormat.FINE, PartFormat.BOLD -> SurahLines.calligraphy(surahId, format)
        PartFormat.PLAIN -> surahName
        else -> say(R.string.surah_named, surahName)
    }
    private fun verseNumber(format: String, surahId: Int, first: Int, last: Int): String = when (format) {
        PartFormat.WORD -> say(R.string.verse_numbered, span(first, last))
        // A reference is read from left to right in every language.
        PartFormat.REFERENCE -> "\u2066$surahId:$first${if (last > first) "-$last" else ""}\u2069"
        PartFormat.ORNAMENT -> (first..last).take(6).joinToString(" ") { "\u06DD" + ayahNumeral(it) }
        PartFormat.BRACKETS -> "﴿${span(first, last)}﴾"
        else -> span(first, last)
    }

    private val places: Map<String, (VerseAnnotation) -> Int> = linkedMapOf("page" to { it.page }, "juz" to { it.juz }, "hizb" to { it.hizb }, "rub" to { it.rub }, "ruku" to { it.ruku }, "manzil" to { it.manzil })

    private fun placeName(part: String): String = say(when (part) {
        "page" -> R.string.detail_page; "juz" -> R.string.detail_juz; "hizb" -> R.string.detail_hizb; "rub" -> R.string.detail_quarter; "ruku" -> R.string.ruku; else -> R.string.manzil
    })

    /** The same line with the longest value each part can take in this project. */
    fun longestDetails(project: StudioProject, surahName: String): List<SceneDetail> = buildList {
        val display = project.metadataDisplay.spelled(project.surahId)
        val together = project.frames.any { frame -> frame.words.firstOrNull()?.ayahNumber != frame.words.lastOrNull()?.ayahNumber }
        fun longest(most: Int): String = numeral("8".repeat(most.toString().length).toInt()).let { if (together) "$it - $it" else it }
        if (display.showSurah) add(SceneDetail(SceneParts.SURAH, surahLine(display, project.surahId, surahName)))
        if (display.showLatin) add(SceneDetail(SceneParts.LATIN, SurahLines.latinLine(project.surahId, display.formatOf(SceneParts.LATIN))))
        if (display.showAyah) add(SceneDetail(SceneParts.AYAH, "8".repeat(project.endAyah.toString().length).toInt().let { verseNumber(display.formatOf(SceneParts.AYAH), project.surahId, it, if (together) it + 1 else it) }))
        places.filterKeys(display::shows).forEach { (part, value) ->
            project.verseAnnotations.values.maxOfOrNull(value)?.takeIf { it > 0 }?.let { add(SceneDetail(part, "${placeName(part)} ${longest(it)}")) }
        }
    }

    private fun span(first: Int, last: Int): String = if (first == last) numeral(first) else "${numeral(first)} - ${numeral(last)}"

    fun reciterLabel(project: StudioProject): String = project.reciterDisplayName.takeIf { it.isNotBlank() }?.let(::spokenName)?.let { if (project.metadataDisplay.reciterTitled) say(R.string.reciter_numbered, it) else it }.orEmpty()

    /** The translations of the verses that are shown together. Each keeps its own reference. */
    fun annotations(project: StudioProject, frame: StudioFrame, surahName: String): List<AnnotationLine> = buildList {
        frame.writtenIn(project).groupBy { it.ayahNumber }.forEach { (ayah, words) ->
            val style = project.styleForAyah(ayah)
            val annotation = project.verseAnnotations[ayah]
            if (!style.translationEnabled) return@forEach
            val translation = if (style.translationMode == "words") words.map { annotation?.wordTranslations?.get(it.wordIndex).orEmpty() }
                .takeIf { meanings -> meanings.all(String::isNotBlank) }?.joinToString(" ").orEmpty()
            else annotation?.translation.orEmpty()
            if (translation.isBlank()) return@forEach
            // Direction-affecting Arabic text stays out of the official translation. The reference has a row of its own.
            val numbers = if (ayah == 0) 1..1 else VerseMap.convert(AyahRef(project.surahId, ayah), project.riwayah, Riwayah.HAFS)
            val reference = if (ayah == 0) say(R.string.basmalah_1_1) else "\u2066[${project.surahId}:${listOf(numbers.first, numbers.last).distinct().joinToString("-")}]\u2069"
            val line = AnnotationLine(ayah, translation, true, reference.takeIf { project.metadataDisplay.showTranslationReference }, project.saidMeaning(ayah).orEmpty().map { it.text })
            // Two verses of Warsh may be one verse of the translation. It is written once under them.
            if (project.riwayah == Riwayah.HAFS || lastOrNull()?.let { it.text == line.text && it.sourceReference == line.sourceReference && it.pieces.isEmpty() && line.pieces.isEmpty() } != true) add(line)
        }
    }
}
