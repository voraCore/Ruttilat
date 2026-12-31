package com.ruttilat.studio.studio

import com.ruttilat.studio.data.Repeats
import com.ruttilat.studio.data.SurahLines
import kotlin.math.ceil
import android.text.style.ReplacementSpan
import com.ruttilat.studio.data.placesIn
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.mushaf.WarshMushaf
import com.ruttilat.studio.data.mushaf.WarshInk
import com.ruttilat.studio.data.mushaf.Riwayah
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.MetricAffectingSpan
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import com.ruttilat.studio.R
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.Ground
import com.ruttilat.studio.data.LabelFonts
import com.ruttilat.studio.data.LetterEdges
import com.ruttilat.studio.data.LetterShape
import com.ruttilat.studio.data.PartPlace
import com.ruttilat.studio.data.QuranFonts
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.VerseStyle
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.defaultVerseStyle
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.TimedWord
import com.ruttilat.studio.data.letterAfter
import com.ruttilat.studio.data.saidMeaning
import com.ruttilat.studio.data.styleForAyah
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Everything in a frame that depends on the clock. Two equal states draw the same pixels, so nothing is drawn twice. [turn] is the passage that has the screen, and null shows all of them. */
/** The plate is on the word [at], and has come so far from the word that was said before it. */
internal data class Plate(val at: Int, val from: Int?, val moved: Float)

internal data class SheetState(val poses: Map<Int, TextEffectPose>, val looks: List<WordLook>, val plate: Plate?, val turn: Int? = 0,
    /** For a verse whose translation is shown piece by piece: the piece that has its turn, and how strongly it is seen. */
    val said: Map<Int, Pair<Int, Float>> = emptyMap(),
    /** How strongly each pinned thing is seen. */
    val standing: Map<String, Float> = emptyMap())

internal enum class RowKind { DIVIDER, REFERENCE, TRANSLATION, DETAILS, RECITER }

/** The middle of a text, from the middle of the scene in parts of it, and the height of its letters in points of the scene. */
internal data class WrittenPlace(val x: Float, val y: Float, val px: Float)
internal class WrittenRow(val kind: RowKind, val ayah: Int, val text: String, val place: WrittenPlace, val color: Long)
/** Verses that share the screen from [fromMs]. [lines] are the words of every line, counted in the words of these verses. */
internal class WrittenPassage(val ayahs: List<Int>, val fromMs: Long, val lines: List<List<Int>>, val place: WrittenPlace, val rows: List<WrittenRow>)

/**
 * The verses of one frame, shaped and fitted once and drawn as often as the clock asks. The preview and the export share it, so
 * the lines, sizes and places of an edited frame are the ones in the finished film.
 */
internal class VerseSheet(private val context: Context, private val project: StudioProject, private val surahName: String,
    private val frame: StudioFrame, private val width: Int, private val height: Int, private val unpinned: Boolean = false) {
    private val shortEdge = minOf(width, height).toFloat()
    private val unit = shortEdge / 360f
    /** What is written, each word once. The reciter may go back over it, and then only the marking goes back. */
    private val heard = frame.heard
    private val again = frame.words.firstOrNull()?.let { project.styleForAyah(it.ayahNumber) }
    /** What is said again is written once more under the first time, where it was asked for so. */
    private val twice = frame.span == null && again?.repeats == Repeats.UNDER && heard !== frame.written
    private val written = if (twice) heard else frame.writtenIn(project)
    private val places = heard.placesIn(written)
    private val ayahs = written.map { it.ayahNumber }.distinct().ifEmpty { listOf(EffectsMath.NO_VERSE) }
    private val styles = ayahs.associateWith(project::styleForAyah)
    private val effects = ayahs.associateWith { EffectsMath.forAyah(project, it) }
    /** A verse that is only written here comes and goes with the one that is heard. */
    private fun timed(ayah: Int) = if (frame.span == null || frame.words.any { it.ayahNumber == ayah }) ayah else frame.words.first().ayahNumber
    private val intervals = ayahs.associateWith { EffectsMath.interval(project, frame, timed(it)) }
    private val parts = ayahs.associateWith { EffectsMath.part(project, frame, timed(it), intervals.getValue(it)) }
    /** How far something around the letters reaches from them. It takes no room of its own, so the lines never break anew because of it. */
    private val reach = (effects.values.maxOfOrNull { around(it.edges) } ?: 0f) + shortEdge * .02f
    private val margin = shortEdge * .09f
    private val contentWidth = (width - margin * 2).toInt().coerceAtLeast(80)
    private val pen = Pen(styles.mapValues { it.value.textColor.toInt() }, effects, unit) { em -> project.metadataDisplay.shapeOf(SceneParts.VERSE).thicker(em) }
    private val rowGap = shortEdge * .018f
    /** The lines of the whole frame, whichever verse asked for them. */
    private val lineLimit = styles.values.map { it.maxLines }.filter { it > 0 }.minOrNull()
    /** Warsh is written in the font made for it and in no other, whatever font the project carries. */
    private val warsh = if (project.riwayah == Riwayah.WARSH) WarshMushaf.from(context) else null
    private val annotationFont = SceneRenderer.labelFont(context)
    private val display = project.metadataDisplay.spelled(project.surahId)
    /** The shape of the letters of the verses. */
    private val letters = display.shapeOf(SceneParts.VERSE)
    private val pinned = if (unpinned) emptySet() else display.pinned
    /** The translation left the verses for a place of its own. */
    private val translationApart = display.places[SceneParts.TRANSLATION]
    /** What stands still is placed with the whole project, not with one verse of it. */
    private val base = project.defaultVerseStyle()
    private val meanings = ayahs.mapNotNull { ayah -> project.saidMeaning(ayah)?.let { ayah to it } }.toMap()
    private val passages = (if (frame.span == null) EffectsMath.passages(project, frame) else listOf(ayahs)).map(::Passage)

    fun stateAt(timeMs: Long?): SheetState = SheetState(buildMap {
        passages.forEachIndexed { index, passage ->
            val own = passage.ayahs.associateWith { EffectsMath.pose(effects.getValue(it), intervals.getValue(it), timeMs, shortEdge * .065f, parts.getValue(it)) }
            // A verse that would stay leaves with the one it stands beside, and the next passage waits until both are gone.
            val leaving = if (index < passages.lastIndex) own.getValue(passage.ayahs.last()).alpha else 1f
            val open = index == 0 || timeMs != null && timeMs >= opening(index)
            own.forEach { (ayah, pose) -> put(ayah, if (open) pose.copy(alpha = minOf(pose.alpha, leaving)) else TextEffectPose(alpha = 0f)) }
        }
    }, repeated(EffectsMath.wordLooks(effects::getValue, heard, written, timeMs), timeMs).mapIndexed { index, look ->
        val ayah = written[index].ayahNumber
        val effect = effects.getValue(ayah)
        if (effect.entrance != "words" && effect.entrance != "lines") look
        else turns.getValue(index).let { (place, count) -> look.copy(alpha = look.alpha * EffectsMath.turn(effect, parts.getValue(ayah), place, count, timeMs)) }
    },
        if (effects.values.any { it.wordStyle == "plate" }) EffectsMath.plate(heard, timeMs)?.takeIf { effects.getValue(heard[it.first].ayahNumber).wordStyle == "plate" }
            ?.takeIf { places[it.first] >= 0 }?.let { (said, moved) -> Plate(places[said], places.getOrNull(said - 1)?.takeIf { it >= 0 }, moved) } else null, turnAt(timeMs), saidAt(timeMs, true), standingAt(timeMs))

    /** Of the words that are heard here, those the reciter had said before: when that return began, and when it goes on to something new. */
    private val returns: Map<Int, LongRange> by lazy {
        if (heard.isEmpty()) return@lazy emptyMap()
        fun key(word: TimedWord) = Triple(word.surahId, word.ayahNumber, word.wordIndex)
        val said = project.frames.asSequence().takeWhile { it.startMs < frame.startMs }.flatMap { it.words }.filter { it.ayahNumber in ayahs }.mapTo(HashSet(), ::key)
        val back = heard.map { !said.add(key(it)) }
        heard.indices.filter(back::get).associateWith { index ->
            val from = (index downTo 0).takeWhile { back[it] && (it == index || heard[it].wordIndex < heard[it + 1].wordIndex) }.last()
            heard[from].startMs..((index + 1..heard.lastIndex).firstOrNull { !back[it] }?.let { heard[it].startMs } ?: Long.MAX_VALUE)
        }
    }
    /** A word that is written for the second time comes when it is said. What is said again is told apart the way that was chosen. */
    private fun repeated(looks: List<WordLook>, timeMs: Long?): List<WordLook> {
        val style = again ?: return looks
        if (timeMs == null || returns.isEmpty() || !twice && style.repeatLook == Repeats.NONE) return looks
        val times = returns.entries.groupBy({ places[it.key] }, { it.value })
        // In a line of its own what is said again is told apart as long as it is seen. Where it is written once, only while it is said again.
        val own = twice || heard.indices.all { it in returns } || again.repeats == Repeats.LINE || again.repeats == Repeats.ALONE
        fun during(span: LongRange) = ((timeMs - span.first) / 180f).coerceIn(0f, 1f) * (1f - ((timeMs - span.last) / 240f).coerceIn(0f, 1f))
        val returning = returns.values.maxOf(::during)
        return looks.mapIndexed { index, look ->
            val back = times[index]
            val on = if (back == null) 0f else if (own) 1f else back.maxOf(::during)
            val told = when (style.repeatLook) {
                Repeats.COLOUR -> look.copy(lit = maxOf(look.lit, on))
                Repeats.GLOW -> look.copy(glow = maxOf(look.glow, on), lit = maxOf(look.lit, on * .5f))
                Repeats.SOFT -> look.copy(alpha = look.alpha * (1f - .45f * on))
                Repeats.FOCUS -> look.copy(alpha = look.alpha * (1f - .66f * returning * (1f - on)))
                else -> look
            }
            if (!twice || back == null) told else told.copy(alpha = told.alpha * ((timeMs - back.first().first + 160) / 260f).coerceIn(0f, 1f))
        }
    }

    private val presences by lazy { EffectsMath.presences(project) }
    fun standingAt(timeMs: Long?, settled: Boolean = false): Map<String, Float> = presences.mapValues { it.value.at(timeMs, settled) }

    /** Which of its verse each word is here, or which line of it the word stands in, and how many there are. */
    private val turns: Map<Int, Pair<Int, Int>> by lazy {
        written.indices.groupBy { written[it].ayahNumber }.flatMap { (ayah, places) ->
            if (effects.getValue(ayah).entrance != "lines") places.mapIndexed { place, index -> index to (place to places.size) }
            else passages.first { ayah in it.ayahs }.let { passage -> places.map { it to passage.lineOf(it) } }.let { lines ->
                val first = lines.minOf { it.second }
                val count = lines.maxOf { it.second } - first + 1
                lines.map { (index, line) -> index to (line - first to count) }
            }
        }.toMap()
    }

    private fun saidAt(timeMs: Long?, moving: Boolean): Map<Int, Pair<Int, Float>> = meanings.mapValues { (ayah, pieces) ->
        val time = timeMs ?: frame.startMs
        val index = pieces.indexOfLast { it.startMs <= time }.coerceAtLeast(0)
        val came = if (index == 0) 1f else (time - pieces[index].startMs) / PIECE_IN_MS
        val goes = if (index == pieces.lastIndex) 1f else (pieces[index].endMs - time) / PIECE_OUT_MS
        index to if (moving && EffectsMath.animated(effects.getValue(ayah))) minOf(came, goes).coerceIn(0f, 1f) else 1f
    }

    /** A paused scene: entrances are over and the current word is fully marked, so an edit is judged on the finished picture. */
    fun settledAt(timeMs: Long): SheetState = stateAt(timeMs + SETTLED_MS).let { now ->
        val shown = ayahsAt(timeMs)
        now.copy(turn = turnAt(timeMs), said = saidAt(timeMs, false), standing = standingAt(timeMs, settled = true), poses = ayahs.associateWith { if (it in shown) TextEffectPose() else TextEffectPose(alpha = 0f) },
            looks = now.looks.mapIndexed { index, look -> if (effects.getValue(written[index].ayahNumber).wordStyle == "focus") look else look.copy(alpha = 1f, blur = 0f) })
    }

    /** The verses that have the screen at this moment. */
    fun ayahsAt(timeMs: Long): List<Int> = passages[turnAt(timeMs)].ayahs

    private fun turnAt(timeMs: Long?): Int = passages.indices.last { it == 0 || timeMs != null && timeMs >= opening(it) }

    private fun opening(index: Int): Long = intervals.getValue(passages[index - 1].ayahs.last()).endMs

    /** Where every verse stands, including those whose turn comes later. */
    fun measure(canvas: Canvas, boundsWidth: Int, boundsHeight: Int, onBounds: (String, Int, RectF) -> Unit) =
        draw(canvas, SheetState(ayahs.associateWith { TextEffectPose() }, written.map { WordLook() }, null, turn = null), boundsWidth, boundsHeight, onBounds)

    /** [boundsWidth] and [boundsHeight] are the size of the drawing surface that [onBounds] fractions refer to. */
    fun draw(canvas: Canvas, state: SheetState, boundsWidth: Int = width, boundsHeight: Int = height, onBounds: ((String, Int, RectF) -> Unit)? = null) =
        passages.forEachIndexed { index, passage -> passage.draw(canvas, state, state.turn == null || state.turn == index, boundsWidth, boundsHeight, onBounds) }

    /**
     * What stands still under the verses, and the lines that have a place of their own. Without a [state] the first verse is still to come: only
     * what says nothing of it is there. [under] and [apart] choose one of the two, for a preview that moves them separately.
     */
    fun drawBeside(canvas: Canvas, state: SheetState?, under: Boolean = true, apart: Boolean = true, standing: Map<String, Float> = state?.standing.orEmpty()) =
        passages.forEachIndexed { index, passage -> passage.drawBeside(canvas, state, (state?.turn ?: 0) == index, under, apart, standing) }

    /** Where the lines with a place of their own stand, as parts of the scene. */
    fun apartBounds(): Map<String, RectF> = passages.first().apart.flatMap { it.bounds() }.groupBy({ it.first }, { it.second }).mapValues { (_, all) -> RectF(all.first()).apply { all.forEach(::union) } }
        .mapValues { (_, box) -> RectF(box.left / width, box.top / height, box.right / width, box.bottom / height) }
    /** Where what stands under the verses is seen now, by the names it can be moved under. */
    fun underBounds(canvas: Canvas): Map<String, RectF> = buildMap<String, RectF> { measure(canvas, width, height) { id, _, box -> if (id != "verse") put(id, get(id)?.apply { union(box) } ?: RectF(box)) } }

    /** Where the verses begin, before the project moves them. */
    val versesTop: Float get() = passages.first().versesTop

    /** Everything the frame shows, set as it is drawn here: for a program that writes the text itself. */
    fun written(): List<WrittenPassage> = passages.mapIndexed { index, passage -> passage.written(if (index == 0) frame.startMs else opening(index)) }

    private fun topOf(kind: RowKind, ayah: Int): Float? = passages.firstOrNull { ayah in it.ayahs }?.topOf(kind)

    /** The place of a line that stands still: where it is in the frame it was pinned in, whatever is pinned there. */
    private fun home(kind: RowKind): Float? {
        val word = when (kind) { RowKind.DETAILS -> display.detailsFrom; RowKind.DIVIDER -> display.dividerFrom; else -> display.reciterFrom }?.split(':')?.mapNotNull(String::toIntOrNull)?.takeIf { it.size == 2 } ?: return null
        val there = project.frames.firstOrNull { other -> other.words.any { it.ayahNumber == word[0] && it.wordIndex == word[1] } } ?: return null
        return Homes.top(project, width, height, there.id, word[0], kind) { VerseSheet(context, project, surahName, there, width, height, unpinned = true).let { sheet -> { of, ayah -> sheet.topOf(of, ayah) } } }
    }

    private object Homes {
        private var project: WeakReference<StudioProject>? = null
        private var size = 0 to 0
        private val tops = HashMap<Triple<String, Int, RowKind>, Float?>()

        @Synchronized fun top(project: StudioProject, width: Int, height: Int, frame: String, ayah: Int, kind: RowKind, measure: () -> (RowKind, Int) -> Float?): Float? {
            if (this.project?.get() !== project || size != width to height) { this.project = WeakReference(project); size = width to height; tops.clear() }
            if (Triple(frame, ayah, kind) !in tops) measure().let { top -> for (each in listOf(RowKind.DETAILS, RowKind.RECITER, RowKind.DIVIDER)) tops[Triple(frame, ayah, each)] = top(each, ayah) }
            return tops[Triple(frame, ayah, kind)]
        }
    }

    /** One piece of a row, from the row's own corner. It says [parts], and leaves with the verses unless all of them are pinned. */
    private class Ink(val layout: StaticLayout, val x: Float, val y: Float, val parts: Set<String>, val still: Boolean, val piece: Int? = null, val edges: LetterEdges = LetterEdges(), val shape: LetterShape = LetterShape()) {
        val namesNoVerse = parts.none { it != SceneParts.SURAH && it != SceneParts.LATIN && it != SceneParts.RECITER }
        /** The name it is taken hold of by, or null for what only stands between two things. */
        val id = parts.singleOrNull()
    }

    private inner class Row(val kind: RowKind, val ayah: Int, val width: Int, val height: Int, val inks: List<Ink>) {
        val still = inks.any { it.still }
        fun draw(canvas: Canvas, left: Float, top: Float, blur: Float = 0f, strength: (Ink) -> Float = { 1f }, which: (Ink) -> Boolean) {
            val seen = inks.filter(which).map { it to strength(it) * it.shape.strength }.filter { it.second > 0f }
            if (seen.isEmpty()) return
            fun at(ink: Ink, paint: Canvas.() -> Unit) = canvas.withTranslation(left + ink.x, top + ink.y) { turned(ink.shape.turn, ink.layout.width / 2f, ink.layout.height / 2f) {
                ink.layout.paint.maskFilter = softness(blur * ink.layout.paint.textSize)
                paint()
            } }
            // A letter, its outline and its shadow are laid together before they fade, so nothing is seen through them.
            fun Canvas.faded(alpha: Float, paint: () -> Unit) { val whole = if (alpha < 1f) saveLayerAlpha(null, (alpha * 255).roundToInt()) else save(); paint(); restoreToCount(whole) }
            val one = seen.first().second
            // What stands side by side keeps its letters over the shadows of its neighbours.
            if (seen.all { it.second == one }) canvas.faded(one) { seen.forEach { (ink) -> at(ink) { drawAround(this, ink) } }; seen.forEach { (ink) -> at(ink) { drawLetters(this, ink) } } }
            else seen.forEach { (ink, alpha) -> canvas.faded(alpha) { at(ink) { drawAround(this, ink); drawLetters(this, ink) } } }
        }
    }

    private val shades = HashMap<Any, LetterShade?>()
    @Synchronized private fun shade(key: Any, make: () -> LetterShade?): LetterShade? = shades.getOrPut(key, make)

    private fun around(edges: LetterEdges): Float = edges.strokeWidth * unit +
        if (edges.shadowRadius > 0f) (edges.shadowRadius * 2f + edges.shadowSpread + maxOf(abs(edges.shadowDx), abs(edges.shadowDy))) * unit else 0f

    private fun shadeOf(ink: Ink, soft: Boolean): LetterShade? = shade(ink to soft) { shadeOf(ink.layout, ink.edges, unit, soft, ink.shape.thicker(ink.layout.paint.textSize)) }
    private fun drawAround(canvas: Canvas, ink: Ink) = drawAround(canvas, ink.layout, ink.edges, unit, ink.shape.thicker(ink.layout.paint.textSize)) { shadeOf(ink, it) }
    private fun drawLetters(canvas: Canvas, ink: Ink) = drawLetters(canvas, ink.layout, ink.shape.thicker(ink.layout.paint.textSize))

    /** Things that follow each other, come and go together and have the same ground: it lies under them as one. */
    private class Lying(val ground: Ground, val still: Boolean, val ayahs: List<Int>, val inks: List<Ink>, val lines: List<RectF>, var above: Float = Float.NEGATIVE_INFINITY, var below: Float = Float.POSITIVE_INFINITY,
        /** Turned with the text it lies under, around the middle of that text. */
        val turn: Float = 0f, val aroundX: Float = 0f, val aroundY: Float = 0f)

    private fun List<Lying>.joined(): List<Lying> {
        fun Lying.whole() = RectF(lines.first()).apply { lines.forEach(::union) }
        // A ground ends halfway to what is written over it or under it.
        zipWithNext().forEach { (one, next) -> ((one.whole().bottom + next.whole().top) / 2).let { middle -> one.below = maxOf(middle, one.whole().bottom); next.above = minOf(middle, next.whole().top) } }
        return fold(mutableListOf<Lying>()) { kept, next -> kept.apply {
            val last = lastOrNull()
            if (last != null && last.turn == 0f && next.turn == 0f && last.ground == next.ground && last.still == next.still && !(next.still && last.inks.isEmpty()) && styles.getValue(last.ayahs.last()).place == styles.getValue(next.ayahs.first()).place)
                this[lastIndex] = Lying(next.ground, next.still, (last.ayahs + next.ayahs).distinct(), last.inks + next.inks, last.lines + next.lines, last.above, next.below)
            else add(next)
        } }.filter { it.ground.seen }
    }
    private val VerseStyle.place get() = Triple(textX, textY, textScale)
    /** The things of a row by the ground they lie on. Pieces that take turns share theirs. */
    private fun Row.lying(left: Float, top: Float): List<Lying> = inks.groupBy { Triple(it.edges.ground, it.still, it.takeIf { ink -> ink.shape.turn != 0f }) }.map { (look, own) ->
        val lines = own.flatMap { ink -> linesOf(ink.layout).map { it.apply { offset(left + ink.x, top + ink.y) } } }
        // Beside each other in one line they lie on one strip.
        Lying(look.first, look.second, listOf(ayah), own, lines.groupBy { it.top.roundToInt() }.toSortedMap().values.map { beside -> RectF(beside.first()).apply { beside.forEach(::union) } },
            turn = look.third?.shape?.turn ?: 0f, aroundX = look.third?.let { left + it.x + it.layout.width / 2f } ?: 0f, aroundY = look.third?.let { top + it.y + it.layout.height / 2f } ?: 0f)
    }

    /** Everything that is blurred, made before it is asked for, so that a film or a preview never waits for it. */
    fun warm() = passages.forEach { it.warm() }

    /** Lines that stand where they were put, not under the verses. */
    private inner class Apart(val id: String, val rows: List<Row>, val left: Float, val top: Float) {
        val width = rows.maxOf { it.width }
        val height = rows.sumOf { it.height }
        val lying: List<Lying> by lazy { var y = top; rows.flatMap { row -> row.lying(left + (width - row.width) / 2f, y).also { y += row.height } }.joined() }
        fun moved(down: Float) = Apart(id, rows, left, top + down)
        fun bounds(): List<Pair<String, RectF>> { var y = top; return rows.flatMap { row -> row.inks.mapNotNull { ink -> ink.id?.let { name -> val x = left + (width - row.width) / 2f + ink.x; name to RectF(x, y + ink.y, x + ink.layout.width, y + ink.y + ink.layout.height) } }.also { y += row.height } } }
        fun draw(canvas: Canvas, blur: Float = 0f, strength: (Ink) -> Float = { 1f }, only: (Row) -> Boolean = { true }, which: (Ink) -> Boolean) { var y = top; rows.forEach { row -> if (only(row)) row.draw(canvas, left + (width - row.width) / 2f, y, blur, strength, which); y += row.height } }
    }

    private fun rowPaint(size: Float, tint: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = tint; typeface = annotationFont; textSize = size }

    private fun laid(line: AnnotationLine, paint: TextPaint, limit: Int, shape: LetterShape, tight: Boolean = false): StaticLayout {
        paint.shapedAs(shape).typeface = LabelFonts.typeface(context, shape.font)
        val text = shapedText(context, line.text, shape, paint)
        val made = SceneRenderer.annotationLayout(line, paint, if (tight) ceil(Layout.getDesiredWidth(text, paint)).toInt().coerceIn(1, limit) else limit, text, shape.lines)
        // A name of two lines is as wide as the longer of them, so that it stands at its edge and not beside it.
        return if (!tight || made.lineCount < 2) made else SceneRenderer.annotationLayout(line, paint, ceil((0 until made.lineCount).maxOf(made::getLineWidth)).toInt().coerceIn(1, limit), text, shape.lines).takeIf { it.lineCount == made.lineCount } ?: made
    }

    private fun line(kind: RowKind, line: AnnotationLine, paint: TextPaint, limit: Int, parts: Set<String>, tight: Boolean = false): Row {
        // The reference under a meaning belongs to it, and stands outside its brackets.
        val shape = display.drawnShapeOf(parts.first()).let { if (kind == RowKind.REFERENCE) it.copy(brackets = LetterShape.NONE) else it }
        val layout = laid(line, paint, limit, shape, tight)
        return Row(kind, line.ayah, layout.width, layout.height, listOf(Ink(layout, 0f, 0f, parts, kind >= RowKind.DETAILS && pinned.containsAll(parts), edges = display.edgesOf(parts.first()), shape = shape)))
    }

    /**
     * The line of details, in one piece while all of it looks and moves alike. Once a part of it stands still, each part keeps the room its longest
     * value needs, so a longer number never pushes the others, and what is not pinned comes and goes beside them.
     */
    private fun detailsRow(ayahs: List<Int>, size: Float, limit: Int, tight: Boolean = false, only: String? = null): Row? {
        fun List<SceneDetail>.here() = filter { if (only != null) it.part == only else it.part !in display.places }
        val pieces = EffectsMath.details(display, project.surahId, surahName, ayahs, project.verseAnnotations).here().ifEmpty { return null }
        val paint = rowPaint(size, display.colorOf(pieces.first().part).toInt())
        val moves = pieces.none { it.part in pinned }
        // Each detail is a thing of its own, also where they stand in one line.
        if (moves && pieces.size == 1) return line(RowKind.DETAILS, AnnotationLine(ayahs.first(), pieces.single().text, false), paint, limit, setOf(pieces.single().part), tight)
        fun shape(text: String, part: String = pieces.first().part, shape: LetterShape = display.drawnShapeOf(part)) = laid(AnnotationLine(ayahs.first(), text, false), rowPaint(size, display.colorOf(part).toInt()), limit, shape, tight = true)
        val drawn = pieces.associate { it.part to shape(it.text, it.part) }
        val room = (if (moves) pieces else EffectsMath.longestDetails(project, surahName).here()).associate { it.part to shape(it.text, it.part).width.toFloat() }
        val gap = paint.measureText(EffectsMath.DETAIL_SEPARATOR)
        val dot = shape(EffectsMath.DETAIL_SEPARATOR.trim(), shape = LetterShape())
        val lines = mutableListOf(mutableListOf<String>())
        fun widthOf(parts: List<String>) = parts.sumOf { room.getValue(it).toDouble() }.toFloat() + gap * (parts.size - 1)
        room.keys.forEach { part -> if (lines.last().isNotEmpty() && widthOf(lines.last() + part) > limit) lines += mutableListOf(part) else lines.last() += part }
        val full = ceil(lines.maxOf(::widthOf)).toInt().coerceIn(1, limit)
        val pitch = drawn.values.maxOf { it.height }
        val fromTheRight = InterfaceText.language.rightToLeft
        val inks = buildList {
            lines.forEachIndexed { index, parts ->
                val y = (index * pitch).toFloat()
                var at = (full - widthOf(parts)) / 2f
                parts.forEachIndexed { place, part ->
                    drawn[part]?.let { add(Ink(it, if (fromTheRight) full - at - it.width else at, y, setOf(part), part in pinned, edges = display.edgesOf(part), shape = display.drawnShapeOf(part))) }
                    at += room.getValue(part)
                    parts.getOrNull(place + 1)?.let { next ->
                        // A dot beside something that stands still stands with it: a number that changes with every verse must not make it blink.
                        val held = setOf(part, next).filterTo(mutableSetOf()) { it in pinned }
                        if (part in drawn && next in drawn) add(Ink(dot, (if (fromTheRight) full - at - gap / 2 else at + gap / 2) - dot.width / 2f, y, if (held.size == 1) held + EffectsMath.DETAIL_SEPARATOR else setOf(part, next), held.isNotEmpty(), edges = display.edgesOf(part).takeIf { it == display.edgesOf(next) } ?: LetterEdges()))
                        at += gap
                    }
                }
            }
        }
        return Row(RowKind.DETAILS, ayahs.first(), full, pitch * lines.size, inks)
    }

    private fun reciterRow(ayah: Int, size: Float, limit: Int, tight: Boolean = false): Row? = EffectsMath.reciterLabel(project).takeIf { display.showReciter && it.isNotBlank() }
        ?.let { line(RowKind.RECITER, AnnotationLine(ayah, it, false), rowPaint(size, display.colorOf(SceneParts.RECITER).toInt()), limit, setOf(SceneParts.RECITER), tight) }

    /** Verses that are read together: one paragraph in the middle of the scene, with what is written under it. */
    private inner class Passage(val ayahs: List<Int>) {
        private val words = written.withIndex().filter { it.value.ayahNumber in ayahs }
        private val sizes = ayahs.associateWith { styles.getValue(it).fontSize.coerceIn(12f, 120f) * unit }.toMutableMap()
        private val ranges = mutableMapOf<Int, IntRange>()
        private val wordRanges = mutableMapOf<Int, IntRange>()
        private lateinit var layout: StaticLayout
        private var rows = emptyList<Row>()
        private var tops = emptyList<Float>()
        private val homes = HashMap<RowKind, Float>()
        private var top = 0f
        /** The height of the dividing line. */
        private var lineAt = 0f
        /** What a single line of this text takes at its full size. */
        private var fullLine = 0
        private val detailsUnder = display.detailsPosition == "with-verse"
        private val nameUnder = detailsUnder && display.reciterPosition == "with-metadata"
        /** The translations of these verses with their references, each verse by itself. */
        private var translations: (scale: Float, tight: Boolean) -> List<Row> = { _, _ -> emptyList() }
        /** Without a verse there is nothing in the middle, and what stands by itself has its own place. */
        private val textHeight: Int get() = if (words.isEmpty()) 0 else layout.height
        val apart by lazy { buildList {
            if (translationApart != null) add(SceneParts.TRANSLATION) { _, scale -> translations(scale, true) }?.let(::add)
            if (!detailsUnder) add("details") { limit, scale -> listOfNotNull(detailsRow(ayahs, display.metadataFontSize * unit * scale, limit, tight = true),
                if (display.reciterPosition == "with-metadata") reciterRow(ayahs.first(), display.reciterFontSize * unit * scale, limit, tight = true) else null) }?.let(::add)
            if (display.reciterPosition != "with-metadata") add("reciter") { limit, scale -> listOfNotNull(reciterRow(ayahs.first(), display.reciterFontSize * unit * scale, limit, tight = true)) }?.let(::add)
            display.alone.forEach { part -> add(part) { limit, scale -> listOfNotNull(detailsRow(ayahs, display.places.getValue(part).size * unit * scale, limit, tight = true, only = part)) }?.let(::add) }
        }.stacked() }

        /** What shares a corner stands one under the other, in the order it is read. */
        private fun List<Apart>.stacked(): List<Apart> {
            val taken = HashMap<String, Float>()
            // Over the verses the first that is read is the highest.
            val over = filter { cornerOf(it.id) == PartPlace.ABOVE }
            var rise = shownTop() - rowGap
            for (group in over.asReversed()) { rise -= group.height; taken["over-${group.id}"] = rise - group.top; rise -= rowGap * .5f }
            return map { group ->
                val corner = cornerOf(group.id)
                if (corner == PartPlace.ABOVE) return@map group.moved(taken.getValue("over-${group.id}"))
                val shift = taken[corner] ?: 0f
                if (corner !in PartPlace.corners) return@map group
                taken[corner] = shift + group.height + rowGap
                if (shift == 0f) group else group.moved(if (corner.startsWith("top-")) shift else -shift)
            }
        }
        private fun cornerOf(id: String): String = when (id) { "reciter" -> display.reciterPosition; "details" -> display.detailsPosition; else -> display.places.getValue(id).position }
        private fun closes(position: Int): Boolean = words[position].value.let { word -> word.isVerseEnd && word.ayahNumber > 0 && words.drop(position + 1).none { it.value.ayahNumber == word.ayahNumber && it.value.wordIndex == word.wordIndex } }
        /** Where the first line of the verses is seen, with what moves and scales them. */
        private fun shownTop(): Float = styles.getValue(ayahs.first()).let { style -> ((top - height / 2f) * style.textScale + height / 2f + style.textY * height).coerceIn(0f, height.toFloat()) }
        /** The free height between what the verses keep clear of, in the measure they are laid in, or null where nothing asks for room. */
        private fun room(): ClosedFloatingPointRange<Float>? {
            val above = display.alone.filter { cornerOf(it) == PartPlace.ABOVE }.sumOf { part -> (add(part) { limit, scale -> listOfNotNull(detailsRow(ayahs, display.places.getValue(part).size * unit * scale, limit, tight = true, only = part)) }?.height ?: 0) + rowGap.toDouble() }.toFloat()
            val solid = if (display.kept.isEmpty()) emptyList() else keptGroups()
            if (above == 0f && solid.isEmpty()) return null
            val style = styles.getValue(ayahs.first())
            val middle = height * (.5f + style.textY)
            fun local(y: Float) = (y - height / 2f - style.textY * height) / style.textScale + height / 2f
            val low = (solid.filter { it.top + it.height / 2f < middle }.maxOfOrNull { it.top + it.height + rowGap } ?: (height * .04f)) + above
            val high = solid.filter { it.top + it.height / 2f >= middle }.minOfOrNull { it.top - rowGap } ?: (height * .96f)
            return if (high - low < height * .08f) null else local(low)..local(high)
        }
        /** What lies under verses that were laid low stays in the scene with them. */
        private fun edges(): ClosedFloatingPointRange<Float> {
            val style = styles.getValue(ayahs.first())
            fun local(y: Float) = (y - height / 2f - style.textY * height) / style.textScale + height / 2f
            return local(height * .03f)..local(height * .97f)
        }
        private fun keptGroups(): List<Apart> = display.kept.mapNotNull { part -> when {
            part == SceneParts.TRANSLATION && translationApart != null -> add(part) { _, scale -> translations(scale, true) }
            part == SceneParts.RECITER && display.showReciter && display.reciterPosition != "with-metadata" -> add("reciter") { limit, scale -> listOfNotNull(reciterRow(ayahs.first(), display.reciterFontSize * unit * scale, limit, tight = true)) }
            part in display.alone && cornerOf(part) != PartPlace.ABOVE -> add(part) { limit, scale -> listOfNotNull(detailsRow(ayahs, display.places.getValue(part).size * unit * scale, limit, tight = true, only = part)) }
            else -> null
        } }
        private var sectionGap = 0f
        private val wordBoxes by lazy { wordRanges.mapValues { (_, range) -> Path().let { path -> layout.getSelectionPath(range.first, range.last + 1, path); RectF().also { path.computeBounds(it, true) } } } }

        init { fit() }

        private fun fit() {
            val around = Brackets.of(letters.brackets, fromTheRight = true)
            /** [breaks] are the places among the words, from which a line begins. */
            fun compose(breaks: Set<Int>): SpannableStringBuilder {
            val text = SpannableStringBuilder()
            ranges.clear(); wordRanges.clear()
            /** A sign around the verses belongs to the word beside it: it comes with that word, and no line ends between them. */
            fun bracket(sign: String, beside: IndexedValue<TimedWord>) {
                val from = text.length
                text.append(sign)
                text.setSpan(MetricSpan(beside.value.ayahNumber, sizes, LabelFonts.typeface(context, around?.font.orEmpty()), letters, upright = true), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.setSpan(PenSpan(beside.value.ayahNumber, beside.index, pen, sizes, sign = true), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ranges[beside.value.ayahNumber] = (ranges[beside.value.ayahNumber]?.first ?: from) until text.length
            }
            if (words.isNotEmpty()) around?.let { bracket(it.opens + "\u00A0", words.first()) }
            words.forEachIndexed { position, (index, word) ->
                val metricStart = text.length
                if (position > 0) text.append(if (position in breaks) '\n' else ' ')
                val start = text.length
                val style = styles.getValue(word.ayahNumber)
                if (warsh != null) {
                    val space = QuranFonts.warsh(context)
                    fun drawn(token: String) {
                        val from = text.length
                        // One letter holds the place, so a word can never be parted. What is seen is the word itself.
                        text.append('\u0627')
                        text.setSpan(WarshSpan(token, warsh.ink, word.ayahNumber, sizes, letters, PenSpan(word.ayahNumber, index, pen, sizes)), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    if (start > metricStart) text.setSpan(MetricSpan(word.ayahNumber, sizes, space, letters, room = true), metricStart, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    drawn(word.text)
                    wordRanges[index] = start until text.length
                    if (closes(position) && style.verseNumberStyle != "none") {
                        val joint = text.length
                        text.append('\u00A0')
                        if (style.verseNumberStyle in setOf("plain", "parentheses")) {
                            text.append(SceneRenderer.verseMarker(style, word.ayahNumber))
                            text.setSpan(MetricSpan(word.ayahNumber, sizes, annotationFont, letters), joint, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            text.setSpan(PenSpan(word.ayahNumber, index, pen, sizes), joint, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        } else {
                            text.setSpan(MetricSpan(word.ayahNumber, sizes, space, letters), joint, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            drawn(WarshMushaf.ending(word.ayahNumber))
                        }
                    }
                    ranges[word.ayahNumber] = ranges[word.ayahNumber]?.let { it.first until text.length } ?: (start until text.length)
                    return@forEachIndexed
                }
                val glyph = project.verseAnnotations[word.ayahNumber]?.wordGlyphs?.get(word.wordIndex)
                val next = written.getOrNull(index + 1)?.takeIf { it.ayahNumber == word.ayahNumber }?.let { HafsSpelling.firstLetter(it.text) } ?: project.letterAfter(word)
                val shown = QuranFonts.wordText(style.fontId, glyph, word.text, next)
                text.append(shown)
                val wordEnd = text.length
                wordRanges[index] = start until wordEnd
                val face = QuranFonts.wordTypefaceId(style.fontId, shown)
                val font = QuranFonts.typeface(context, face, QuranFonts.wordPage(style.fontId, glyph), style.textColor)
                // A space of its own only where it is made wider, so that a line is shaped in one piece as long as nothing asks for more.
                if (letters.words > 0f && start > metricStart) text.setSpan(MetricSpan(word.ayahNumber, sizes, font, letters, room = true), metricStart, start, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                text.setSpan(MetricSpan(word.ayahNumber, sizes, font, letters), if (letters.words > 0f) start else metricStart, wordEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (closes(position)) {
                    val marker = SceneRenderer.verseMarker(style, word.ayahNumber)
                    if (marker.isNotEmpty()) {
                        val markerStart = text.length
                        text.append('\u00A0')
                        text.append(marker)
                        val markerFont = if (SceneRenderer.nativeOrnament(style) && style.verseNumberStyle in setOf("auto", "ornament")) QuranFonts.typeface(context, "uthmanic") else annotationFont
                        text.setSpan(MetricSpan(word.ayahNumber, sizes, markerFont, letters), markerStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                text.setSpan(PenSpan(word.ayahNumber, index, pen, sizes), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ranges[word.ayahNumber] = ranges[word.ayahNumber]?.let { it.first until text.length } ?: (start until text.length)
            }
            if (words.isNotEmpty()) around?.let { bracket("\u00A0" + it.closes, words.last()) }
            return text
            }
            /** Where what is said again begins once more under the first time. */
            val returning = if (!twice) emptySet() else words.indices.drop(1).filterTo(sortedSetOf()) { words[it].value.let { word -> val before = words[it - 1].value; word.ayahNumber == before.ayahNumber && word.wordIndex <= before.wordIndex } }
            var breaks: Set<Int> = returning
            var text = compose(breaks)
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                color = project.textColor.toInt(); typeface = annotationFont; textLocale = Locale.forLanguageTag("ar"); textSize = 30f * unit
            }
            val lines = EffectsMath.annotations(project, frame.copy(words = words.map { it.value }), surahName)
            val translationSizes = ayahs.associateWith { styles.getValue(it).translationFontSize.coerceIn(10f, 64f) * unit }.toMutableMap()
            var metadataSize = project.metadataDisplay.metadataFontSize * unit
            var reciterSize = project.metadataDisplay.reciterFontSize * unit
            var referenceSize = 14f * unit
            fun shape() = SceneRenderer.textLayout(text, paint, contentWidth, lines = letters.lines)
            layout = shape()
            fullLine = if (words.isEmpty()) 0 else SceneRenderer.textLayout(text.subSequence(0, ranges.values.minOf { it.first } + 1), paint, contentWidth).height
            translations = { scale, tight -> buildList {
                val contentWidth = contentWidth
                lines.forEach { line ->
                    line.sourceReference?.let { add(line(RowKind.REFERENCE, line.copy(text = it, translation = false, sourceReference = null), rowPaint(referenceSize * scale, project.metadataDisplay.metadataColor.toInt()), contentWidth, setOf(SceneParts.TRANSLATION), tight)) }
                    val paint = rowPaint(translationSizes.getValue(line.ayah) * scale, styles.getValue(line.ayah).translationColor.toInt())
                    // Every piece keeps the room of the longest one, so nothing around it moves when they change.
                    if (line.pieces.isNotEmpty()) line.pieces.map { laid(line.copy(text = it), paint, contentWidth, display.shapeOf(SceneParts.TRANSLATION)) }.let { said ->
                        val high = said.maxOf { it.height }
                        add(Row(RowKind.TRANSLATION, line.ayah, contentWidth, high, said.mapIndexed { index, layout -> Ink(layout, 0f, 0f, setOf(SceneParts.TRANSLATION), false, index, display.edgesOf(SceneParts.TRANSLATION), display.shapeOf(SceneParts.TRANSLATION)) }))
                    } else add(line(RowKind.TRANSLATION, line, paint, contentWidth, setOf(SceneParts.TRANSLATION), tight))
                }
            } }
            fun buildRows(): List<Row> = buildList {
                if (translationApart == null) addAll(translations(1f, false))
                if (detailsUnder) detailsRow(ayahs, metadataSize, contentWidth)?.let(::add)
                if (nameUnder) reciterRow(ayahs.first(), reciterSize, contentWidth)?.let(::add)
            }
            /** Every word stays: when the lines are not enough, the letters give way. */
            fun shrink(limit: Int) {
                val initial = sizes.toMap()
                fun fits(scale: Float): Boolean {
                    initial.forEach { (ayah, size) -> sizes[ayah] = (size * scale).coerceAtLeast(SMALLEST * unit) }
                    layout = shape()
                    return layout.lineCount <= limit
                }
                var low = 0f
                var high = 1f
                repeat(18) { val middle = (low + high) / 2f; if (fits(middle)) low = middle else high = middle }
                fits(low)
            }
            /** As many lines as were asked for: where the words need fewer, they are divided into lines that are about as wide as each other. */
            fun fitLines() {
                val wanted = (lineLimit ?: return).let { maxOf(it, returning.size + 1) }.coerceAtMost(words.size.coerceAtLeast(1))
                if (layout.lineCount < wanted) {
                    val wide = words.map { (index, _) -> wordRanges.getValue(index).let { Layout.getDesiredWidth(text, it.first, it.last + 1, paint) } }
                    breaks = evenBreaks(wide, paint.measureText(" "), wanted, returning)
                    text = compose(breaks)
                    layout = shape()
                }
                if (layout.lineCount > wanted) shrink(wanted)
            }
            var attempts = 0
            val room = if (words.isEmpty()) null else room() ?: if (base.textY != 0f && (detailsUnder || translationApart == null && lines.isNotEmpty())) edges() else null
            while (true) {
                fitLines()
                rows = buildRows()
                sectionGap = if (rows.isEmpty() || words.isEmpty()) 0f else shortEdge * .08f
                top = highest()
                var clear = true
                if (room != null) { if (top + totalHeight() > room.endInclusive) top = room.endInclusive - totalHeight(); if (top < room.start) { clear = totalHeight() <= room.endInclusive - room.start; top = room.start } }
                // What stands still keeps its place, so longer verses rise above it, and grow smaller where there is no more room to rise.
                if (clear && (room != null || totalHeight() <= height * .8f && top >= height * .06f) && (heldLine()?.let { it + underLine() + rowsHeight() <= height * .94f } ?: true) || attempts++ == 120) break
                ayahs.forEach { ayah ->
                    sizes[ayah] = (sizes.getValue(ayah) * .92f).coerceAtLeast(SMALLEST * unit)
                    translationSizes[ayah] = (translationSizes.getValue(ayah) * .94f).coerceAtLeast(SMALLEST * unit)
                }
                if (rows.none { it.kind == RowKind.DETAILS && it.still }) metadataSize = (metadataSize * .94f).coerceAtLeast(SMALLEST * unit)
                if (rows.none { it.kind == RowKind.RECITER && it.still }) reciterSize = (reciterSize * .94f).coerceAtLeast(SMALLEST * unit)
                referenceSize = (referenceSize * .94f).coerceAtLeast(SMALLEST * unit)
                layout = shape()
            }
            lineAt = (top + rowOffset(0) - underLine()).let { maxOf(it, heldLine() ?: it) }
            var next = lineAt + underLine()
            tops = rows.map { row -> maxOf(held(row) ?: next, next).also { next = it + row.height + rowGap } }
        }

        /** From the dividing line to the first thing under it. */
        private fun underLine(): Float = sectionGap * .55f
        private fun rowsHeight(): Float = rows.sumOf { it.height }.toFloat() + rowGap * (rows.size - 1).coerceAtLeast(0)
        private val lineStill: Boolean get() = display.showDivider && SceneParts.DIVIDER in pinned && rows.isNotEmpty() && words.isNotEmpty()
        private fun heldLine(): Float? = if (!lineStill) null else homes.getOrPut(RowKind.DIVIDER) { home(RowKind.DIVIDER) ?: usual(RowKind.DIVIDER) }

        private fun rowOffset(index: Int): Float = textHeight + sectionGap + rows.take(index).sumOf { it.height } + rowGap * index
        private fun highest(): Float = rows.withIndex().mapNotNull { (index, row) -> held(row)?.minus(rowOffset(index)) }.plus(listOfNotNull(heldLine()?.let { it + underLine() - rowOffset(0) })).fold((height - totalHeight()) / 2f, ::minOf)
        private fun held(row: Row): Float? = if (!row.still) null else homes.getOrPut(row.kind) { home(row.kind) ?: usual(row.kind) }

        /** The place under verses that fill the lines they may take. It is the same for every frame, so it serves where no frame was in view. */
        private fun usual(kind: RowKind): Float {
            var above = fullLine * (lineLimit ?: 2) + sectionGap
            val line = above - underLine()
            if (base.translationEnabled) {
                fun one(size: Float) = SceneRenderer.annotationLayout(AnnotationLine(ayahs.first(), "\u0627", true), rowPaint(size, 0), contentWidth).height
                above += one(base.translationFontSize.coerceIn(10f, 64f) * unit) * 2 + rowGap + if (display.showTranslationReference) one(14f * unit) + rowGap else 0f
            }
            val own = rows.filter { it.kind >= RowKind.DETAILS }
            val whole = above + own.sumOf { it.height } + rowGap * (own.size - 1)
            if (kind == RowKind.DIVIDER) return (height - whole) / 2f + line
            return (height - whole) / 2f + above + own.takeWhile { it.kind != kind }.sumOf { it.height + rowGap.toDouble() }.toFloat()
        }

        val versesTop: Float get() = top
        fun lineOf(word: Int): Int = layout.getLineForOffset(wordRanges.getValue(word).first)
        fun topOf(kind: RowKind): Float? = if (kind == RowKind.DIVIDER) lineAt.takeIf { rows.isNotEmpty() } else rows.indexOfFirst { it.kind == kind }.takeIf { it >= 0 }?.let(tops::get)
        fun written(fromMs: Long): WrittenPassage {
            /** Where the project moves a thing that is drawn in the middle of the scene at this height. */
            fun place(style: VerseStyle, y: Float, px: Float, x: Float = width / 2f) = WrittenPlace((x / width - .5f) * style.textScale + style.textX, (y / height - .5f) * style.textScale + style.textY, px * style.textScale)
            fun size(row: Row) = row.inks.first().layout.paint.textSize
            // The brackets are signs of the fonts here, and no words.
            fun said(row: Row) = row.inks.filter { it.id != null }.ifEmpty { row.inks.take(1) }.let { inks -> if (inks.any { it.piece != null }) inks.take(1) else inks }.joinToString(EffectsMath.DETAIL_SEPARATOR) { ink -> SurahLines.readable(ink.layout.text.toString()).let { if (ink.shape.brackets == LetterShape.NONE) it else it.drop(2).dropLast(2) } }
            fun tint(row: Row) = row.inks.first().layout.paint.color.toLong() and 0xFFFFFFFFL
            val lines = words.indices.groupBy { layout.getLineForOffset(wordRanges.getValue(words[it].index).first) }.toSortedMap().values.toList()
            val under = rows.mapIndexed { index, row -> WrittenRow(row.kind, row.ayah, said(row), place(if (row.still) base else styles.getValue(row.ayah), tops[index] + row.height / 2f, size(row)), tint(row)) }
            val beside = apart.flatMap { group -> var y = group.top; group.rows.map { row -> WrittenRow(row.kind, row.ayah, said(row), WrittenPlace((group.left + group.width / 2f) / width - .5f, (y + row.height / 2f) / height - .5f, size(row)), tint(row)).also { y += row.height } } }
            return WrittenPassage(ayahs, fromMs, lines, place(styles.getValue(ayahs.first()), top + layout.height / 2f, sizes.getValue(ayahs.first())), under + beside)
        }

        private fun add(id: String, build: (limit: Int, scale: Float) -> List<Row>): Apart? {
            val edge = shortEdge * .035f
            // Two corners of one side share it, so that a long name never runs into the other.
            val facing = cornerOf(id).let { if (it.endsWith("-left")) it.replace("-left", "-right") else it.replace("-right", "-left") }
            val shared = cornerOf(id) in PartPlace.corners && (display.alone + listOfNotNull("reciter".takeIf { display.showReciter }, "details".takeIf { !detailsUnder })).any { cornerOf(it) == facing }
            val limit = (if (shared) (width - edge * 3) / 2 else width - edge * 2).toInt().coerceAtLeast(1)
            var scale = 1f
            var made = build(limit, scale).ifEmpty { return null }
            while (made.sumOf { it.height } > height - edge * 2 && scale > .2f) { scale *= .9f; made = build(limit, scale) }
            checkTold(made.sumOf { it.height } <= height - edge * 2) { say(R.string.details_do_not_fit_scene_make) }
            val wide = made.maxOf { it.width }
            val high = made.sumOf { it.height }
            val corner = cornerOf(id)
            val (x, y) = when (id) { "reciter" -> display.reciterX to display.reciterY; "details" -> display.metadataX to display.metadataY; else -> display.places.getValue(id).let { it.x to it.y } }
            val left = when { corner.endsWith("-left") -> edge; corner.endsWith("-right") -> width - edge - wide; else -> (width * x - wide / 2f).coerceIn(edge, maxOf(edge, width - edge - wide)) }
            val top = when { corner.startsWith("top-") -> edge; corner.startsWith("bottom-") -> height - edge - high; else -> (height * y - high / 2f).coerceIn(edge, maxOf(edge, height - edge - high)) }
            return Apart(id, made, left, top)
        }

        private fun totalHeight(): Float = textHeight + sectionGap + rows.sumOf { it.height }.toFloat() + rowGap * (rows.size - 1).coerceAtLeast(0)

        /** [turn] says that the passage has the screen. What is pinned is there for the whole of it and gone after it. */
        private fun pose(part: String, ayah: Int, state: SheetState, turn: Boolean): TextEffectPose =
            if (part in pinned) TextEffectPose(alpha = if (turn) state.standing[part] ?: 1f else 0f) else state.poses.getValue(ayah)

        fun drawBeside(canvas: Canvas, state: SheetState?, turn: Boolean, under: Boolean, apart: Boolean, standing: Map<String, Float>) {
            fun seen(ink: Ink) = ink.parts.minOf { standing[it] ?: 1f }
            fun stands(ink: Ink) = ink.still && (state != null || ink.namesNoVerse)
            if (turn && under) lying.filter { it.still && it.inks.isNotEmpty() }.forEach { group -> lay(canvas, group, base, TextEffectPose(alpha = group.inks.filter(::stands).maxOfOrNull(::seen) ?: 0f)) }
            if (turn && under && lineStill) placed(canvas, base, TextEffectPose()) { drawDivider(canvas, base.textColor, standing[SceneParts.DIVIDER] ?: 1f) }
            if (turn && under) rows.forEachIndexed { index, row -> if (row.still) placed(canvas, base, TextEffectPose()) { row.draw(canvas, margin + (contentWidth - row.width) / 2f, tops[index], strength = ::seen, which = ::stands) } }
            if (!apart) return
            this.apart.forEach { group ->
                group.lying.filter { it.still && turn }.forEach { lay(canvas, it, VerseStyle(), TextEffectPose(alpha = it.inks.filter(::stands).maxOfOrNull(::seen) ?: 0f)) }
                if (turn) group.draw(canvas, strength = ::seen, which = ::stands)
                val pose = state?.poses?.getValue(ayahs.first())?.takeIf { it.alpha > 0f } ?: return@forEach
                group.lying.filter { !it.still }.forEach { lay(canvas, it, VerseStyle(), pose, group.left + group.width / 2f, group.top + group.height / 2f) }
                if (group.id == SceneParts.TRANSLATION) group.rows.map { it.ayah }.distinct().forEach { ayah ->
                    val own = this@Passage.pose(SceneParts.TRANSLATION, ayah, state, turn)
                    val said = state.said[ayah]
                    if (own.alpha > 0f) placed(canvas, VerseStyle(), own, group.left + group.width / 2f, group.top + group.height / 2f) {
                        group.draw(canvas, own.blur, strength = { if (it.piece == null) 1f else said?.second ?: 1f }, only = { it.ayah == ayah }) { it.piece == null || it.piece == (said?.first ?: 0) }
                    }
                }
                else if (group.rows.any { row -> row.inks.any { !it.still } }) placed(canvas, VerseStyle(), pose, group.left + group.width / 2f, group.top + group.height / 2f) { group.draw(canvas, pose.blur) { !it.still } }
            }
        }

        fun draw(canvas: Canvas, state: SheetState, turn: Boolean, boundsWidth: Int, boundsHeight: Int, onBounds: ((String, Int, RectF) -> Unit)?) {
            lying.forEach { group ->
                if (group.still && group.inks.isNotEmpty()) return@forEach
                val leading = group.ayahs.map { if (group.inks.isEmpty()) pose(SceneParts.VERSE, it, state, turn) else state.poses.getValue(it) }.maxBy { it.alpha }
                lay(canvas, group, styles.getValue(group.ayahs.first()), leading)
            }
            if (words.isNotEmpty()) ayahs.forEach { ayah ->
                val pose = pose(SceneParts.VERSE, ayah, state, turn).let { if (letters.strength < 1f) it.copy(alpha = it.alpha * letters.strength) else it }
                if (pose.alpha <= 0f) return@forEach
                pen.ayah = ayah
                pen.looks = state.looks
                pen.blur = pose.blur
                val own = state.looks.withIndex().filter { (index, _) -> written[index].ayahNumber == ayah }
                placed(canvas, styles.getValue(ayah), pose, tint = effects.getValue(ayah).wordColor.toInt()) { canvas.turned(letters.turn, width / 2f, top + layout.height / 2f) { canvas.withTranslation(margin, top) {
                    val range = ranges.getValue(ayah)
                    if (onBounds != null) SceneRenderer.measuredLayoutBounds(this, layout, range.first, range.last + 1, boundsWidth, boundsHeight)?.let { onBounds("verse", ayah, it) }
                    state.plate?.takeIf { written[it.at].ayahNumber == ayah }?.let { drawPlate(this, it, ayah) }
                    // Words that share a strength are composed together, then faded once, so overlapping marks never darken.
                    own.map { it.value.alpha }.distinct().filter { it > 0f }.forEach { alpha ->
                        pen.alpha = alpha
                        val saved = if (alpha < 1f) saveLayerAlpha(-margin - reach, -reach, contentWidth + margin + reach, layout.height + reach, (alpha * 255).roundToInt()) else save()
                        val edges = effects.getValue(ayah).edges
                        val shown = own.filter { it.value.alpha == alpha }.map { it.index }
                        if (edges.shadowRadius > 0f) shown.forEach { shadeOf(it, ayah, false)?.lay(this, edges.shadowColor.toInt(), edges.shadowStrength, edges.shadowDx * unit, edges.shadowDy * unit) }
                        if (own.any { it.value.alpha == alpha && it.value.glow > 0f }) { pen.halo = true; layout.draw(this); pen.halo = false }
                        if (edges.strokeWidth > 0f && edges.strokeSoftness > 0f) shown.forEach { shadeOf(it, ayah, true)?.lay(this, edges.strokeColor.toInt(), 1f + edges.strokeSoftness / 2) }
                        else if (edges.strokeWidth > 0f) { pen.stroke = true; layout.draw(this) }
                        pen.stroke = false
                        layout.draw(this)
                        restoreToCount(saved)
                    }
                    own.forEach { (index, look) ->
                        if (look.fill > 0f && look.fill < 1f) drawFilled(this, index, look.fill, sizes.getValue(ayah))
                        if (look.drawn > 0f) drawLine(this, index, look, sizes.getValue(ayah), effects.getValue(ayah).wordColor.toInt())
                    }
                } } }
            }
            if (rows.isEmpty()) return
            if (display.showDivider && !lineStill && words.isNotEmpty()) {
                val ink = styles.getValue(ayahs.first()).textColor
                // A single verse carries its line with it when it is moved, scaled or faded.
                if (ayahs.size == 1) placed(canvas, styles.getValue(ayahs.first()), pose(SceneParts.VERSE, ayahs.first(), state, turn)) { drawDivider(canvas, ink, 1f) }
                else drawDivider(canvas, ink, ayahs.maxOf { pose(SceneParts.VERSE, it, state, turn).alpha })
            }
            rows.forEachIndexed { index, row ->
                val beside = row.kind >= RowKind.DETAILS
                val pose = if (beside) state.poses.getValue(row.ayah) else pose(SceneParts.TRANSLATION, row.ayah, state, turn)
                val left = margin + (contentWidth - row.width) / 2f
                val style = if (row.still) base else styles.getValue(row.ayah)
                if (onBounds != null && turn) placed(canvas, style, TextEffectPose()) { row.inks.forEach { ink -> canvas.withTranslation(left + ink.x, tops[index] + ink.y) {
                    if (ink.id != null) SceneRenderer.measuredLayoutBounds(this, ink.layout, 0, ink.layout.text.length, boundsWidth, boundsHeight)?.let { onBounds(ink.id, row.ayah, it) }
                } } }
                val said = if (row.kind == RowKind.TRANSLATION && row.inks.first().piece != null) state.said[row.ayah] else null
                val strength = pose.alpha * (said?.second ?: 1f)
                if (strength > 0f) placed(canvas, style, if (said == null) pose else pose.copy(alpha = strength)) { row.draw(canvas, left, tops[index], pose.blur) { !it.still && (it.piece == null || it.piece == (said?.first ?: 0)) } }
            }
        }

        private fun drawDivider(canvas: Canvas, ink: Long, strength: Float) = canvas.drawLine(width / 2f - shortEdge * .08f, lineAt, width / 2f + shortEdge * .08f, lineAt, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink.toInt(); alpha = (85 * strength).roundToInt(); strokeWidth = shortEdge * .0015f
        })

        /** The colour comes over a word from its first letter while it is said, with a soft edge. */
        private fun drawFilled(canvas: Canvas, index: Int, part: Float, em: Float) {
            val box = RectF(wordBoxes.getValue(index)).apply { inset(-em * .16f, -em * .1f) }
            if (box.isEmpty) return
            val soft = em * .3f
            val edge = box.right - (box.width() + soft) * part
            val saved = canvas.saveLayer(box, null)
            pen.only = index
            layout.draw(canvas)
            pen.only = null
            canvas.drawRect(box, Paint().apply {
                shader = LinearGradient(edge, 0f, edge + soft, 0f, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            })
            canvas.restoreToCount(saved)
        }

        /** What lies behind the verses and the rows under them. A ground that stands still belongs to what stands still. */
        private val lying: List<Lying> by lazy {
            val lines = linesOf(layout).onEach { it.offset(margin, top) }
            val verses = if (words.isEmpty()) emptyList() else ayahs.groupBy { styles.getValue(it).place to effects.getValue(it).ground }.map { (look, group) ->
                val own = group.flatMapTo(sortedSetOf()) { ayah -> ranges.getValue(ayah).let { layout.getLineForOffset(it.first)..layout.getLineForOffset(it.last) } }
                Lying(look.second, SceneParts.VERSE in pinned, group, emptyList(), own.map { RectF(lines[it]) }, turn = letters.turn, aroundX = width / 2f, aroundY = top + layout.height / 2f)
            }
            (verses + rows.flatMapIndexed { index, row -> row.lying(margin + (contentWidth - row.width) / 2f, tops[index]) }).joined()
        }

        private fun lay(canvas: Canvas, group: Lying, style: VerseStyle, pose: TextEffectPose, middleX: Float = width / 2f, middleY: Float = height / 2f) {
            if (pose.alpha > 0f) placed(canvas, style, pose.copy(alpha = 1f, wipe = 1f, light = -1f, blur = 0f), middleX, middleY) { canvas.turned(group.turn, group.aroundX, group.aroundY) { drawGround(canvas, group.ground, group.lines, unit, width.toFloat(), pose.alpha, group.above, group.below) } }
        }

        /** One word with its signs, and the sign that closes its verse. */
        private fun shadeOf(index: Int, ayah: Int, soft: Boolean): LetterShade? = shade(index to soft) {
            val edges = effects.getValue(ayah).edges
            val thick = (if (soft) edges.strokeWidth else edges.strokeWidth + edges.shadowSpread * 2) * unit
            val from = if (index == words.first().index) 0 else wordRanges.getValue(index).first
            val until = wordRanges[index + 1]?.first?.minus(1) ?: layout.text.length
            val box = RectF().also { box -> Path().let { layout.getSelectionPath(from, until, it); it.computeBounds(box, true) } }
            LetterShade.of(box, thick + sizes.getValue(ayah) * .6f, if (soft) softness(edges, unit) else edges.shadowRadius * unit) { canvas ->
                pen.only = index; pen.thick = thick
                layout.draw(canvas)
                pen.only = null; pen.thick = null
            }
        }

        fun warm() {
            words.forEach { (index, word) -> effects.getValue(word.ayahNumber).edges.let { if (it.shadowRadius > 0f) shadeOf(index, word.ayahNumber, false); if (it.strokeWidth > 0f && it.strokeSoftness > 0f) shadeOf(index, word.ayahNumber, true) } }
            (rows + apart.flatMap { it.rows }).flatMap { it.inks }.forEach { ink -> if (ink.edges.shadowRadius > 0f) shadeOf(ink, false); if (ink.edges.strokeWidth > 0f && ink.edges.strokeSoftness > 0f) shadeOf(ink, true) }
        }

        /** A line runs under the word that is said, from its first letter. */
        private fun drawLine(canvas: Canvas, index: Int, look: WordLook, em: Float, color: Int) {
            val box = wordBoxes.getValue(index)
            val y = layout.getLineBaseline(lineOf(index)) + em * .5f
            val thick = em * .055f
            canvas.drawRoundRect(RectF(box.right - box.width() * look.line, y, box.right, y + thick), thick / 2, thick / 2,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = ColorUtils.setAlphaComponent(color, (look.drawn * 255).roundToInt()) })
        }

        /** The plate glides along a line and appears in place on a new one. */
        private fun drawPlate(canvas: Canvas, plate: Plate, ayah: Int) {
            val moved = plate.moved
            val target = wordBoxes.getValue(plate.at)
            if (target.isEmpty) return
            val previous = plate.from?.let(wordBoxes::get)?.takeIf { written[plate.from].ayahNumber == ayah && abs(it.top - target.top) < target.height() * .3f }
            val box = if (previous == null) RectF(target) else RectF(previous.left + (target.left - previous.left) * moved, previous.top + (target.top - previous.top) * moved,
                previous.right + (target.right - previous.right) * moved, previous.bottom + (target.bottom - previous.bottom) * moved)
            box.inset(-6f * unit, box.height() * .07f)
            val strength = if (previous == null) moved else 1f
            val color = effects.getValue(ayah).wordColor.toInt()
            val round = 9f * unit
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = ColorUtils.setAlphaComponent(color, (74 * strength).roundToInt()) }
            canvas.drawRoundRect(box, round, round, fill)
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = 1.2f * unit
            fill.color = ColorUtils.setAlphaComponent(color, (190 * strength).roundToInt())
            canvas.drawRoundRect(box, round, round, fill)
        }
    }

    private fun placed(canvas: Canvas, style: VerseStyle, pose: TextEffectPose, middleX: Float = width / 2f, middleY: Float = height / 2f, tint: Int = Color.WHITE, draw: () -> Unit) {
        canvas.save()
        try {
            canvas.translate(width * style.textX, height * style.textY)
            canvas.scale(style.textScale, style.textScale, width / 2f, height / 2f)
            // Fade the composed ayah, including overlapping Arabic marks, outline and shadow.
            // Per-glyph alpha would brighten overlaps (two 50% glyphs become 75%).
            val saved = if (pose.alpha < 1f || pose.wipe < 1f || pose.light >= 0f) canvas.saveLayerAlpha(null, (pose.alpha * 255).roundToInt().coerceIn(0, 255)) else canvas.save()
            canvas.translate(0f, pose.offsetY)
            canvas.scale(pose.scale, pose.scale, middleX, middleY)
            draw()
            if (pose.wipe < 1f) {
                // Uncovered from the right, where each line begins, with a soft leading edge.
                val soft = width * .18f
                val edge = width - (width + soft) * pose.wipe
                canvas.drawRect(-width.toFloat(), -height.toFloat(), width * 2f, height * 2f, Paint().apply {
                    shader = LinearGradient(edge, 0f, edge + soft, 0f, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                })
            }
            if (pose.light >= 0f) {
                // A band of light runs once over the letters, from where the lines begin, and touches nothing between them.
                val reach = width * .2f
                val at = width + reach - (width + reach * 2) * pose.light
                canvas.drawRect(at - reach, -height.toFloat(), at + reach, height * 2f, Paint().apply {
                    shader = LinearGradient(at - reach, 0f, at + reach, 0f, intArrayOf(ColorUtils.setAlphaComponent(tint, 0), tint, ColorUtils.setAlphaComponent(tint, 0)), null, Shader.TileMode.CLAMP)
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                })
            }
            canvas.restoreToCount(saved)
        } finally { canvas.restore() }
    }

    companion object {
        /** Whether something is drawn by [drawBeside] in this project at all. */
        fun hasBeside(project: StudioProject): Boolean = project.metadataDisplay.let { it.detailsPinned || it.reciterPinned || it.dividerPinned || it.detailsPosition != "with-verse" || it.alone.isNotEmpty() || SceneParts.TRANSLATION in it.places || it.showReciter && it.reciterPosition != "with-metadata" }
        private const val SETTLED_MS = 200L
        private val softness = HashMap<Int, BlurMaskFilter>()

        /** The same few filters serve every frame. Steps of a quarter of a point are finer than the eye. */
        @Synchronized private fun softness(radius: Float): BlurMaskFilter? = (radius * 4).roundToInt().takeIf { it > 0 }?.let { step -> softness.getOrPut(step) { BlurMaskFilter(step / 4f, BlurMaskFilter.Blur.NORMAL) } }
        /**
         * The words from which a new line begins, so that there are [lines] of them and they are as even as they can be. A line begins at each of [kept] in any case.
         * [wide] are the words and [gap] is the space between two of them.
         */
        internal fun evenBreaks(wide: List<Float>, gap: Float, lines: Int, kept: Set<Int> = emptySet()): Set<Int> {
            val count = wide.size
            if (lines <= 1 && kept.isEmpty() || count < 2) return kept
            val until = FloatArray(count + 1).also { sums -> wide.forEachIndexed { index, one -> sums[index + 1] = sums[index] + one + gap } }
            // The least sum of the squares of the lines, which is where no line is much longer than the others.
            val best = Array(lines + 1) { DoubleArray(count + 1) { Double.MAX_VALUE } }
            val from = Array(lines + 1) { IntArray(count + 1) }
            best[0][0] = 0.0
            for (line in 1..lines) for (end in line..count) for (start in end - 1 downTo line - 1) {
                if (best[line - 1][start] < Double.MAX_VALUE) { val long = (until[end] - until[start] - gap).toDouble(); val whole = best[line - 1][start] + long * long; if (whole < best[line][end]) { best[line][end] = whole; from[line][end] = start } }
                if (start in kept) break
            }
            if (best[lines][count] == Double.MAX_VALUE) return kept
            return buildSet { var end = count; for (line in lines downTo 1) { val start = from[line][end]; if (start > 0) add(start); end = start } }
        }
        private const val PIECE_IN_MS = 220f
        private const val PIECE_OUT_MS = 140f
        private const val HALO = .8f
        /** Far below what can be read, and reached only when the lines leave no other way to keep every word. */
        private const val SMALLEST = .125f
    }

    private class MetricSpan(private val ayah: Int, private val sizes: Map<Int, Float>, private val font: Typeface, private val letters: LetterShape, private val room: Boolean = false, private val upright: Boolean = false) : MetricAffectingSpan() {
        override fun updateMeasureState(paint: TextPaint) {
            paint.textSize = sizes.getValue(ayah)
            paint.typeface = font
            paint.textScaleX = 1f
            paint.textSkewX = if (upright) 0f else -letters.slant
            paint.textScaleX = if (upright) 1f else if (room) letters.width * letters.space(paint) else letters.width
        }
        override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)
    }

    /** A word of Warsh, or the sign that closes its verse, drawn from the outlines of its font. */
    private class WarshSpan(private val token: String, private val ink: WarshInk, private val ayah: Int, private val sizes: Map<Int, Float>, private val letters: LetterShape, private val pen: PenSpan) : ReplacementSpan() {
        private val work = TextPaint()

        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, metrics: Paint.FontMetricsInt?): Int {
            val size = sizes.getValue(ayah)
            metrics?.apply {
                ascent = -(WarshInk.ASCENT * size).roundToInt(); top = ascent
                descent = (WarshInk.DESCENT * size).roundToInt(); bottom = descent; leading = 0
            }
            return ceil(ink.width(token) * size * letters.width).toInt()
        }

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, baseline: Int, bottom: Int, paint: Paint) {
            // The pen colours letters and not replacements, so it is asked here.
            work.set(paint)
            pen.updateDrawState(work)
            if (work.alpha == 0) return
            val size = sizes.getValue(ayah)
            canvas.withTranslation(x, baseline.toFloat()) {
                if (letters.slant != 0f) skew(-letters.slant, 0f)
                ink.draw(this, token, size, 0f, 0f, work, letters.width, plain = work.style == Paint.Style.FILL && work.shader == null && work.maskFilter == null)
            }
        }
    }

    /** What the spans are drawing at this moment: one ayah, one pass, one strength. */
    private class Pen(val colors: Map<Int, Int>, val effects: Map<Int, TextEffects>, val unit: Float, val thicker: (em: Float) -> Float) {
        var ayah: Int? = null
        var stroke = false
        var alpha = 1f
        var blur = 0f
        /** The light around a word, drawn before the word. */
        var halo = false
        /** The one word that is drawn, in its colour. */
        var only: Int? = null
        /** That word as a plain shape, this much thicker than its letters. */
        var thick: Float? = null
        var looks: List<WordLook> = emptyList()
    }

    /** [sign] stands beside its word and comes with it, and is never marked as said. */
    private class PenSpan(private val ayah: Int, private val word: Int, private val pen: Pen, private val sizes: Map<Int, Float>, private val sign: Boolean = false) : CharacterStyle() {
        override fun updateDrawState(paint: TextPaint) {
            val effect = pen.effects.getValue(ayah)
            val look = (pen.looks.getOrNull(word) ?: WordLook()).let { if (sign) it.copy(lit = 0f, glow = 0f) else it }
            val em = sizes.getValue(ayah)
            val thicker = pen.thicker(em)
            paint.maskFilter = null
            if (pen.halo) {
                paint.color = ColorUtils.setAlphaComponent(effect.wordColor.toInt(), if (pen.ayah == ayah && look.alpha == pen.alpha) (look.glow * HALO * 255).roundToInt() else 0)
                paint.fillAs(thicker)
                paint.maskFilter = softness(em * .3f)
                return
            }
            if (pen.only != null) {
                val thick = pen.thick
                paint.color = if (pen.only != word || sign && thick == null) Color.TRANSPARENT else if (thick != null) Color.BLACK else effect.wordColor.toInt()
                paint.fillAs((thick ?: 0f) + thicker)
                return
            }
            val shown = pen.ayah == ayah && look.alpha == pen.alpha
            paint.maskFilter = softness(maxOf(look.blur, pen.blur) * em)
            val base = if (pen.stroke) effect.strokeColor.toInt() else pen.colors.getValue(ayah)
            val color = if (pen.stroke || look.lit <= 0f) base else ColorUtils.blendARGB(base, effect.wordColor.toInt(), look.lit)
            paint.color = color
            if (!shown) paint.alpha = 0
            paint.fillAs(thicker)
            if (pen.stroke) { paint.style = Paint.Style.STROKE; paint.strokeWidth = effect.strokeWidth * pen.unit + thicker }
        }
    }
}
