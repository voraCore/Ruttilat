package com.ruttilat.studio.ui.mushaf

import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.MushafEdition
import com.ruttilat.studio.data.mushaf.MushafLine
import com.ruttilat.studio.data.mushaf.MushafSheet
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.MushafWord
import com.ruttilat.studio.data.mushaf.PrintedMushaf
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.WarshMushaf
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.khatimPath
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.ui.listening.text

/** What the recitation is reading now. A null word means the publisher timed the verse only. */
data class RecitedMark(val ref: AyahRef, val word: Int?, val wordCount: Int = 0)

internal class PlacedWord(val word: MushafWord, val left: Float, val right: Float, val line: Int, val scaleX: Float)

/** Glyph positions for one page at one size. Everything drawn or touched reads these numbers. */
internal class LeafGeometry(val sheet: MushafSheet, val width: Float, val height: Float, unit: Float) {
    private val print = sheet.print
    /** The heading above the seven lines of a decorated page stands outside the picture of its text. */
    private val before = if (print != null && print.rows < PrintedMushaf.FULL && sheet.page.lines.first() is MushafLine.Title) 1 else 0
    val opening = if (print != null) print.rows < PrintedMushaf.FULL else sheet.page.number < 3
    val rows = if (print != null) print.rows + before else if (opening) sheet.page.lines.indexOfLast { it != null } + 1 else 15
    val pitch = if (print != null) minOf((if (opening) width * .8f else width - 4f * unit) / print.wide, height * (if (opening) .86f else 1f) / rows)
        else if (opening) minOf(height / 11f, width * .76f * .19f) else height / rows
    private val side = if (print != null) (width - pitch * print.wide) / 2 else if (opening) width * .12f else 6f * unit
    val contentWidth = width - side * 2
    private val top = if (opening || print != null) (height - pitch * rows) / 2 else 0f
    /** Where the picture of the page is laid. */
    val picture: Rect? get() = print?.let { Rect(side, lineTop(before), side + contentWidth, lineTop(rows)) }
    val textSize: Float
    val words: List<PlacedWord>

    init {
        if (print != null) {
            textSize = pitch * .5f
            val marks = sheet.page.lines.flatMap { (it as? MushafLine.Words)?.words.orEmpty() }
            words = marks.mapIndexed { at, word -> print.boxes[at].let { PlacedWord(word, side + it.left * contentWidth, side + it.right * contentWidth, it.line + before, 1f) } }
        } else {
        val paint = TextPaint().apply { typeface = sheet.typeface; textSize = 100f }
        val ink = sheet.ink
        val natural = sheet.page.lines.map { line -> (line as? MushafLine.Words)?.words?.map { ink?.width(it.glyph) ?: (paint.measureText(it.glyph) / 100f) } }
        // Page fonts carry the space inside their glyphs. A font of whole letters needs it between the words.
        val space = if (ink == null) 0f else SPACE
        val totals = natural.mapNotNull { widths -> widths?.let { it.sum() + space * (it.size - 1) } }.sorted()
        // The typical full line sets the size. Short lines and unusually wide ones never decide it.
        val measure = if (opening) totals.last() else totals[(totals.size * (if (ink == null) 2 else 4) / (if (ink == null) 3 else 5)).coerceAtMost(totals.lastIndex)]
        // The two opening pages are framed. As in print, their lines grow to the middle and draw in after it, and none is shorter than both its neighbours.
        val shaped = if (!opening || ink == null) null else natural.map { widths -> widths?.let { it.sum() + space * (it.size - 1) } ?: 0f }.let { row ->
            row.indices.map { minOf(row.take(it + 1).max(), row.drop(it).max()) }
        }
        textSize = minOf(contentWidth / measure, pitch / (if (ink == null) 1.5f else 1.72f))
        words = buildList {
            sheet.page.lines.forEachIndexed { index, line ->
                if (line !is MushafLine.Words) return@forEachIndexed
                val widths = natural[index]!!.map { it * textSize }
                val least = space * textSize
                val total = widths.sum() + least * (widths.size - 1)
                // The last line of a chapter may stop short; every other printed line reaches both edges.
                val short = sheet.page.lines.getOrNull(index + 1).let { it is MushafLine.Title || it == null && index == 14 && line.words.last().endMark }
                val full = !opening && (total > contentWidth * .9f || ink != null && !short) && total < contentWidth * 1.25f
                val scale = if (total > contentWidth) contentWidth / total else 1f
                val target = shaped?.get(index)?.let { it * textSize }?.takeIf { it > total && line.words.size > 1 }
                val gap = if (target != null) (target - widths.sum()) / (line.words.size - 1) else if (full && scale == 1f && line.words.size > 1) (contentWidth - widths.sum()) / (line.words.size - 1) else least * scale
                var right = if (full) width - side else width / 2 + (target ?: minOf(total, contentWidth)) / 2
                line.words.forEachIndexed { at, word ->
                    val left = right - widths[at] * scale
                    add(PlacedWord(word, left, right, index, scale))
                    right = left - gap
                }
            }
        }
        }
    }

    fun lineTop(line: Int) = top + pitch * line
    fun baseline(line: Int) = lineTop(line) + pitch / 2 + textSize * (if (sheet.ink == null) .285f else .24f)
    /** The words of a verse across the pages it is printed on. */
    fun wordsOf(ref: AyahRef): Int = sheet.page.words.filter { it.ref == ref }.let { row -> row.count { !it.endMark } + (row.firstOrNull()?.position ?: 1) - 1 }

    /** One rectangle per printed line, so a verse reads as a continuous band. */
    fun bands(ref: AyahRef): List<Rect> = words.filter { it.word.ref == ref }.groupBy { it.line }.map { (line, entries) ->
        Rect(entries.minOf { it.left } - textSize * .06f, lineTop(line) + pitch * .06f, entries.maxOf { it.right } + textSize * .06f, lineTop(line) + pitch * .94f)
    }
    fun box(ref: AyahRef, position: Int): Rect? = words.firstOrNull { it.word.ref == ref && it.word.position == position }?.let {
        Rect(it.left - textSize * .05f, lineTop(it.line) + pitch * .06f, it.right + textSize * .05f, lineTop(it.line) + pitch * .94f)
    }
    fun wordAt(point: Offset): MushafWord? {
        val line = ((point.y - top) / pitch).toInt()
        val row = words.filter { it.line == line }
        return (row.firstOrNull { point.x in it.left..it.right } ?: row.minByOrNull { minOf(kotlin.math.abs(point.x - it.left), kotlin.math.abs(point.x - it.right)) }
            ?.takeIf { minOf(kotlin.math.abs(point.x - it.left), kotlin.math.abs(point.x - it.right)) < textSize * .8f })?.word
    }
}

@Composable
internal fun MushafLeaf(
    sheet: MushafSheet,
    selected: AyahRef?,
    recited: RecitedMark?,
    bookmarks: Set<AyahRef>,
    /** Verses outside today's wird stay readable but step back. */
    inFocus: ((AyahRef) -> Boolean)?,
    onTap: () -> Unit,
    onVerse: (AyahRef) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val colors = palette
    val scheme = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val titleFace = remember(context) { ResourcesCompat.getFont(context, R.font.scheherazade_new) ?: Typeface.DEFAULT }
    val basmalahFace = remember(context) { ResourcesCompat.getFont(context, R.font.uthmanic_hafs) ?: Typeface.DEFAULT }
    val basmalah = remember(sheet) { sheet.ink?.let { it to WarshMushaf.from(context).basmalah } }
    val tap by rememberUpdatedState(onTap)
    val verse by rememberUpdatedState(onVerse)
    val summary = remember(sheet) {
        val names = sheet.page.verses.map { it.surah }.distinct().joinToString(say(R.string.list_separator)) { MushafStructure.surahName(it) }
        say(R.string.page_surah_hold_verse_options, numeral(sheet.page.number), names)
    }
    BoxWithConstraints(modifier.semantics { contentDescription = summary }) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val leaf = remember(sheet, width, height) { LeafGeometry(sheet, width, height, density.density) }
        // A publisher that splits a verse into different tokens still gets verse highlighting, never a guessed word.
        val spoken = remember(sheet, recited?.ref) { recited?.ref?.let { ref -> if (sheet.page.edition.riwayah == Riwayah.WARSH) WarshMushaf.from(context).verse(ref).size else leaf.wordsOf(ref) } }
        val spokenWord = recited?.word?.takeIf { spoken == recited.wordCount }
        val target = spokenWord?.let { leaf.box(checkNotNull(recited).ref, it) }
        val marker = remember(leaf) { Animatable(target ?: Rect.Zero, Rect.VectorConverter) }
        LaunchedEffect(leaf, target) {
            if (target == null) return@LaunchedEffect
            // Glide along a line; a new line starts in place because a diagonal sweep would cross other words.
            if (reduced || marker.value == Rect.Zero || kotlin.math.abs(marker.value.top - target.top) > 1f) marker.snapTo(target)
            else marker.animateTo(target, tween(130))
        }
        Canvas(Modifier.fillMaxSize()) {
            val radius = CornerRadius(leaf.pitch * .2f)
            fun band(area: Rect, color: Color) = drawRoundRect(color, area.topLeft, area.size, radius)
            bookmarks.forEach { ref ->
                // A verse the print does not close with a sign of its own is marked on its last word.
                (leaf.words.firstOrNull { it.word.ref == ref && it.word.endMark } ?: leaf.words.lastOrNull { it.word.ref == ref }?.takeIf { sheet.print != null && !sheet.page.runsOn(ref) })?.let {
                    band(checkNotNull(leaf.box(ref, it.word.position)), colors.gold.copy(alpha = .34f))
                }
            }
            recited?.let { mark -> leaf.bands(mark.ref).forEach { band(it, scheme.primary.copy(alpha = if (colors.dark) .16f else .1f)) } }
            selected?.let { ref -> leaf.bands(ref).forEach { band(it, colors.gold.copy(alpha = if (colors.dark) .26f else .2f)) } }
            if (target != null) band(marker.value, colors.gold.copy(alpha = if (colors.dark) .42f else .38f))
        }
        val paint = remember(sheet) { TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = sheet.typeface } }
        val scanPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
        val label = remember { TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER } }
        Box(Modifier.fillMaxSize().pointerInput(leaf) {
            detectTapGestures(onTap = { tap() }, onLongPress = { point ->
                leaf.wordAt(point)?.takeIf { it.ref.ayah > 0 }?.let { haptics.performHapticFeedback(HapticFeedbackType.LongPress); verse(it.ref) }
            })
        }) {
            Canvas(Modifier.fillMaxSize()) {
                paint.textSize = leaf.textSize
                val ink = colors.paperInk.toArgb()
                val quiet = colors.paperInk.copy(alpha = .34f).toArgb()
                val spoken = if (sheet.page.edition != MushafEdition.TAJWEED) scheme.primary.toArgb() else ink
                val print = sheet.print
                val picture = leaf.picture
                if (print != null && picture != null) drawIntoCanvas { canvas ->
                    val area = android.graphics.RectF(picture.left, picture.top, picture.right, picture.bottom)
                    fun lay(color: Int) { scanPaint.color = color; canvas.nativeCanvas.drawBitmap(print.ink, null, area, scanPaint) }
                    lay(if (inFocus == null) ink else quiet)
                    if (inFocus != null) leaf.words.filter { inFocus(it.word.ref) }.groupBy { it.line }.forEach { (line, row) ->
                        canvas.nativeCanvas.save()
                        canvas.nativeCanvas.clipRect(row.minOf { it.left }, leaf.lineTop(line), row.maxOf { it.right }, leaf.lineTop(line + 1))
                        lay(ink)
                        canvas.nativeCanvas.restore()
                    }
                } else drawIntoCanvas { canvas ->
                    leaf.words.forEach { placed ->
                        paint.color = when {
                            recited != null && recited.ref == placed.word.ref && spokenWord == placed.word.position -> spoken
                            inFocus != null && !inFocus(placed.word.ref) -> quiet
                            else -> ink
                        }
                        if (sheet.ink != null) sheet.ink.draw(canvas.nativeCanvas, placed.word.glyph, leaf.textSize, placed.left, leaf.baseline(placed.line), paint, placed.scaleX)
                        else {
                            paint.textScaleX = placed.scaleX
                            canvas.nativeCanvas.drawText(placed.word.glyph, placed.left, leaf.baseline(placed.line), paint)
                        }
                    }
                }
                if (leaf.opening) openingFrame(leaf, colors.gold, colors.paper)
                // A printed page carries its own headings; only a decorated one leaves its heading outside the text.
                if (print == null || leaf.opening) sheet.page.lines.forEachIndexed { index, line ->
                    when (line) {
                        is MushafLine.Title -> surahBand(leaf, index, "سورة ${MushafStructure.arabicSurahName(line.surah)}", label, titleFace, colors.gold, ink)
                        MushafLine.Basmalah -> if (print != null) Unit else if (basmalah != null) {
                            label.color = ink
                            drawIntoCanvas { basmalah.first.draw(it.nativeCanvas, basmalah.second, leaf.textSize, (size.width - basmalah.first.width(basmalah.second) * leaf.textSize) / 2, leaf.baseline(index), label) }
                        } else {
                            label.typeface = basmalahFace
                            label.color = ink
                            label.textSize = minOf(leaf.textSize, leaf.pitch * .56f)
                            drawIntoCanvas { it.nativeCanvas.drawText(BASMALAH, size.width / 2, leaf.lineTop(index) + leaf.pitch * .64f, label) }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}

/** The least room between two words, in ems. */
private const val SPACE = .16f
private const val BASMALAH = "بِسۡمِ ٱللَّهِ ٱلرَّحۡمَٰنِ ٱلرَّحِيمِ"

/** The two opening pages stand in a frame, as in every printed Mushaf. */
private fun DrawScope.openingFrame(leaf: LeafGeometry, gold: Color, paper: Color) {
    val edge = 8.dp.toPx()
    val top = (leaf.lineTop(0) - leaf.pitch * .42f).coerceAtLeast(edge)
    val bottom = (leaf.lineTop(leaf.rows) + leaf.pitch * .5f).coerceAtMost(size.height - edge)
    fun line(inset: Float, width: Float, alpha: Float) = drawRoundRect(gold.copy(alpha = alpha), Offset(edge + inset, top + inset), Size(size.width - (edge + inset) * 2, bottom - top - inset * 2),
        CornerRadius((22.dp.toPx() - inset).coerceAtLeast(0f)), style = Stroke(width))
    line(0f, 1.6.dp.toPx(), .75f)
    line(5.dp.toPx(), .8.dp.toPx(), .45f)
    // The star of the headings closes the frame below, in the middle of its line.
    val star = Offset(size.width / 2, bottom - 2.5.dp.toPx())
    listOf(-1, 0, 1).forEach { side ->
        val center = star.copy(x = star.x + side * 26.dp.toPx()); val radius = (if (side == 0) 11.dp else 6.dp).toPx()
        drawPath(khatimPath(center, radius), paper)
        drawPath(khatimPath(center, radius), gold.copy(alpha = .24f))
        drawPath(khatimPath(center, radius), gold.copy(alpha = .8f), style = Stroke(1.2.dp.toPx()))
    }
}

private fun DrawScope.surahBand(leaf: LeafGeometry, line: Int, text: String, paint: TextPaint, face: Typeface, gold: Color, ink: Int) {
    val inset = (if (leaf.opening) 26.dp else 6.dp).toPx()
    val height = leaf.pitch * .74f
    val top = leaf.lineTop(line) + (leaf.pitch - height) / 2
    val area = Rect(inset, top, size.width - inset, top + height)
    val stroke = Stroke(1.2.dp.toPx())
    drawRoundRect(gold.copy(alpha = .1f), area.topLeft, area.size, CornerRadius(height / 2))
    drawRoundRect(gold.copy(alpha = .75f), area.topLeft, area.size, CornerRadius(height / 2), style = stroke)
    listOf(area.left + height * .55f, area.right - height * .55f).forEach { x ->
        val center = Offset(x, area.center.y)
        drawPath(khatimPath(center, height * .34f), gold.copy(alpha = .22f))
        drawPath(khatimPath(center, height * .34f), gold.copy(alpha = .8f), style = stroke)
    }
    paint.typeface = face
    paint.color = ink
    paint.textSize = height * .56f
    drawIntoCanvas { it.nativeCanvas.drawText(text, area.center.x, area.center.y + paint.textSize * .3f, paint) }
}

/** Fifteen quiet bars hold the page's shape while the publisher's data arrives. */
@Composable
internal fun LeafSkeleton(modifier: Modifier = Modifier) {
    val color = palette.paperEdge
    Canvas(modifier) {
        val pitch = size.height / 15
        repeat(15) { row ->
            val inset = if (row % 5 == 4) size.width * .12f else 8.dp.toPx()
            drawRoundRect(color.copy(alpha = .55f), Offset(inset, pitch * row + pitch * .34f), Size(size.width - inset * 2, pitch * .32f), CornerRadius(pitch * .16f))
        }
    }
}
