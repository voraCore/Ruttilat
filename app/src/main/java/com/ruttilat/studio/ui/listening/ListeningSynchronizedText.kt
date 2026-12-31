package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.ayahNumeral
import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.ListeningWordHighlight
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.WarshInk
import com.ruttilat.studio.data.mushaf.WarshMushaf
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.ui.mushaf.WORD_SPACE
import com.ruttilat.studio.ui.mushaf.rememberWarshInk
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private const val ARRIVES_EARLY_MS = 220L
/** How strong the light around a word is, and how soft the word is before it is clear, in the height of its letters. */
private const val HALO = .7f
private const val SOFT = .22f

/** [spoken] is the word as its publisher writes it, for a screen reader. [text] carries the signs of the print. */
private data class PageWord(val ayah: Int, val position: Int, val text: String, val endMark: String, val spoken: String) {
    val display = text + endMark
}

private data class PageLine(val words: List<PageWord>, val section: Int) {
    val text = words.joinToString(" ") { it.display }
}

/** How wide a run of words is once drawn. Warsh is drawn from its own outlines, and Hafs with the font that was chosen. */
private class LineRuler(private val measure: TextMeasurer, val ink: WarshInk?, private val density: Density) {
    fun em(style: TextStyle): Float = with(density) { style.fontSize.toPx() }
    fun width(words: List<PageWord>, style: TextStyle): Int =
        if (ink != null) ceil((words.sumOf { ink.width(it.display).toDouble() } + WORD_SPACE * (words.size - 1).coerceAtLeast(0)) * em(style)).toInt()
        else measure.measure(words.joinToString(" ") { it.display }, style, softWrap = false).size.width
}

@Composable
internal fun ListeningSynchronizedText(
    verse: ListeningSyncedVerse?,
    positionMs: Long,
    fontFamily: FontFamily,
    highlight: ListeningWordHighlight = ListeningWordHighlight.BLOOM,
    verses: List<ListeningSyncedVerse> = listOfNotNull(verse),
    underline: Boolean = true,
    nativeVerseDigits: Boolean = true,
    scale: Float = 1f,
    /** On the player's own page the verse stands free, with more of what surrounds it. Elsewhere it sits in a small window. */
    stage: Boolean = false,
    motion: Boolean = if (android.os.Build.VERSION.SDK_INT >= 26) ValueAnimator.areAnimatorsEnabled() else
        android.provider.Settings.Global.getFloat(androidx.compose.ui.platform.LocalContext.current.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f,
) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = fontFamily, fontSize = 22.sp * scale, lineHeight = 32.sp * scale,
        textAlign = TextAlign.Center, textDirection = TextDirection.Rtl, lineBreak = LineBreak.Simple,
    )
    val contextStyle = style.copy(fontSize = 19.sp * scale)
    val measure = rememberTextMeasurer()
    val warsh = verses.firstOrNull()?.riwayah == Riwayah.WARSH
    val ink = if (warsh) rememberWarshInk() else null
    // The shapes of Warsh are read once, in a moment. Nothing else may stand for them.
    if (warsh && ink == null) return
    var manualLine by rememberSaveable(verse?.timing?.number) { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val density = LocalDensity.current
        val width = with(density) { (maxWidth - 24.dp).roundToPx().coerceAtLeast(1) }
        val ruler = remember(measure, ink, density) { LineRuler(measure, ink, density) }
        val lineHeight = if (ink != null) with(density) { maxOf(style.lineHeight.toDp(), (style.fontSize.toPx() * (WarshInk.ASCENT + WarshInk.DESCENT)).toDp()) } else with(density) {
            val height = remember(measure, style, nativeVerseDigits) {
                val metrics = measure.measure("رَءُوفُۢ دُونَ ۩ أُوْلَٰٓئِكَ", style, softWrap = false)
                metrics.size.height
            }
            maxOf(style.lineHeight.toDp(), height.toDp())
        }
        val rows = remember(verses, ruler, style, width) { pageLines(verses, ruler, measure, style, width, nativeVerseDigits) }
        val ayah = verse?.timing?.number
        val verseRows = remember(rows, ayah) {
            rows.indices.filter { i -> rows[i].words.any { it.ayah == ayah } }
        }
        val timing = verse?.timing?.words.orEmpty()
        val active = timing.lastOrNull { positionMs in it.startMs until it.endMs }
        val anchor = active ?: timing.lastOrNull { it.startMs <= positionMs }
        val word = anchor?.wordIndex
        // A reciter may go back to a word. What was heard once stays written, so the furthest word counts and not the last one. A word without a
        // time of its own comes with the one before it.
        val heard = timing.filter { it.startMs - ARRIVES_EARLY_MS <= positionMs }.maxOfOrNull { it.wordIndex } ?: 0
        val awaited = timing.filter { it.wordIndex > heard }.minOfOrNull { it.wordIndex }
        fun written(word: PageWord) = highlight != ListeningWordHighlight.BLOOM || ayah == null || word.ayah < ayah || word.ayah == ayah && (awaited == null || word.position < awaited)
        val center = remember(rows, verseRows, ayah, word, manualLine) {
            if (word == null) verseRows.getOrNull(manualLine) ?: verseRows.firstOrNull()
            else verseRows.firstOrNull { i -> rows[i].words.any { it.ayah == ayah && it.position == word } } ?: verseRows.firstOrNull()
        }
        Column {
            Surface(
                modifier = Modifier.fillMaxWidth().testTag("listening-synchronized-text"),
                color = if (stage) Color.Transparent else colors.surface.copy(alpha = .55f), contentColor = colors.onSurface,
                shape = MaterialTheme.shapes.small, border = if (stage) null else BorderStroke(1.dp, colors.outline.copy(alpha = .75f)),
            ) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                    .height(lineHeight * (if (stage) 5 else 3)).clipToBounds(), contentAlignment = Alignment.Center) {
                    if (center == null) {
                        Text(say(R.string.waiting_verse_begin), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    } else {
                        val scroll = remember(rows) { Animatable(center.toFloat()) }
                        LaunchedEffect(scroll, center, motion) {
                            if (!motion || abs(scroll.value - center) > 1.01f) scroll.snapTo(center.toFloat())
                            else scroll.animateTo(center.toFloat(), tween(230))
                        }
                        val visibleCenter = if (motion) scroll.value else center.toFloat()
                        val centerWidth = remember(center, rows, style, ruler, width) { minOf(width, ruler.width(rows[center].words, style)) }
                        val around = if (stage) 2 else 1
                        for (i in maxOf(0, floor(visibleCenter).toInt() - around)..minOf(rows.lastIndex, ceil(visibleCenter).toInt() + around)) {
                            if (rows[i].section != rows[center].section) continue
                            key(i) {
                                val row = rows[i]
                                val shown = remember(row, centerWidth, i - center, contextStyle, ruler) {
                                    if (i == center || stage) row.words else contextWords(row, i < center, centerWidth, contextStyle, ruler)
                                }
                                if (shown.isNotEmpty()) {
                                    val main = i == center
                                    val relative = i - visibleCenter
                                    val prominence = (1f - abs(relative)).coerceIn(0f, 1f)
                                    val base = lerp(colors.onSurfaceVariant, colors.onSurface, prominence)
                                    val lineStyle = style.copy(fontSize = (19f + 3f * prominence).sp * scale)
                                    val tag = when {
                                        main -> "listening-synchronized-verse-page"
                                        i < center -> "listening-verse-previous-line"
                                        else -> "listening-verse-next-line"
                                    }
                                    Box(Modifier.fillMaxWidth().height(lineHeight)
                                        .offset { IntOffset(0, (relative * lineHeight.toPx()).roundToInt()) },
                                        contentAlignment = Alignment.Center) {
                                        ListeningVerseLine(shown, ayah, active?.wordIndex, highlight, underline, motion,
                                            base, lineStyle, ruler, width, tag, nativeVerseDigits, { written(it) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                if (ayah != null) Text(say(R.string.verse_number_is, numeral(ayah)),
                    Modifier.align(if (stage) Alignment.TopCenter else AbsoluteAlignment.TopLeft).testTag("listening-verse-number"),
                    style = MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Rtl), color = colors.onSurfaceVariant)
                if (timing.isEmpty() && verseRows.size > 1) {
                    Row(Modifier.align(Alignment.TopStart), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = { manualLine-- }, enabled = manualLine > 0, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, say(R.string.previous_line))
                        }
                        IconButton(onClick = { manualLine++ }, enabled = manualLine < verseRows.lastIndex, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, say(R.string.next_line))
                        }
                    }
                }
            }
        }
    }
}

/** Lay out consecutive ayahs together. Measure in bounded paragraphs and carry the unfinished line forward. */
private fun pageLines(verses: List<ListeningSyncedVerse>, ruler: LineRuler, measure: TextMeasurer, style: TextStyle, width: Int, nativeDigits: Boolean): List<PageLine> = buildList {
    val sections = mutableListOf<MutableList<PageWord>>()
    var previous = -1
    for ((at, verse) in verses.withIndex()) {
        val ayah = verse.timing.number
        if (sections.isEmpty() || ayah != previous + 1) sections.add(mutableListOf())
        val section = sections.last()
        val digits = ayahNumeral(ayah)
        val marker = when { ruler.ink != null -> " ${WarshMushaf.ending(ayah)}"; nativeDigits -> "\u00a0\u06DD$digits"; else -> "\u00a0﴿$digits﴾" }
        val following = verses.getOrNull(at + 1)?.takeIf { it.timing.number == ayah + 1 }?.words?.firstOrNull()?.let(HafsSpelling::firstLetter)
        (if (ruler.ink != null) verse.words else HafsSpelling.words(verse.words, following, own = nativeDigits)).forEachIndexed { index, text ->
            section += PageWord(ayah, index + 1, text, if (index == verse.words.lastIndex) marker else "", verse.words[index])
        }
        previous = ayah
    }
    sections.forEachIndexed { section, words ->
        if (ruler.ink != null) {
            var line = emptyList<PageWord>()
            for (word in words) {
                if (line.isNotEmpty() && ruler.width(line + word, style) > width) { add(PageLine(line, section)); line = emptyList() }
                line = line + word
            }
            if (line.isNotEmpty()) add(PageLine(line, section))
            return@forEachIndexed
        }
        var start = 0
        while (start < words.size) {
            val until = minOf(start + 180, words.size)
            val ends = IntArray(until - start)
            val paragraph = buildString {
                for (i in start until until) {
                    if (i > start) append(' ')
                    // Layout glue keeps an internal pause sign, a compound word and an end marker with their publisher position.
                    append(words[i].display.replace(' ', '\u00a0'))
                    ends[i - start] = length
                }
            }
            val layout = measure.measure(paragraph, style,
                constraints = Constraints.fixedWidth(width), skipCache = true)
            var first = 0
            while (first < ends.size) {
                val offset = if (first == 0) 0 else ends[first - 1] + 1
                val endOffset = layout.getLineEnd(layout.getLineForOffset(offset), visibleEnd = true)
                var last = first
                while (last + 1 < ends.size && ends[last + 1] <= endOffset) last++
                if (last + 1 == ends.size && until < words.size && first > 0) break
                add(PageLine(words.subList(start + first, start + last + 1), section))
                first = last + 1
            }
            start += first
        }
    }
}

/** Choose the nearest complete words that fit beside the longer line. Never split an ayah's end mark or a Quranic word. */
private fun contextWords(line: PageLine, preceding: Boolean, centerWidth: Int, style: TextStyle, ruler: LineRuler): List<PageWord> {
    val limit = (centerWidth * .94f).toInt()
    fun take(count: Int) = if (preceding) line.words.takeLast(count) else line.words.take(count)
    var low = 0
    var high = line.words.size
    while (low < high) {
        val mid = (low + high + 1) / 2
        if (ruler.width(take(mid), style) <= limit) low = mid else high = mid - 1
    }
    return take(low)
}

@Composable
private fun ListeningVerseLine(
    words: List<PageWord>, ayah: Int?, activeWord: Int?, highlight: ListeningWordHighlight, underline: Boolean, motion: Boolean,
    base: Color, style: TextStyle, ruler: LineRuler, width: Int, tag: String, nativeDigits: Boolean, written: (PageWord) -> Boolean,
) {
    val bloom = highlight == ListeningWordHighlight.BLOOM
    val colors = MaterialTheme.colorScheme
    val foreground = if (highlight == ListeningWordHighlight.BACKGROUND) colors.onPrimary else colors.secondary
    val fill = if (highlight == ListeningWordHighlight.BACKGROUND) colors.primary else Color.Transparent
    val weights = words.map { word -> key(word.ayah, word.position) {
        val value = if (word.ayah == ayah && word.position == activeWord) 1f else 0f
        val strength by animateFloatAsState(value, tween(if (!motion) 0 else if (!bloom) 140 else if (value > 0) 220 else 300), label = "word")
        if (motion) strength else value
    } }
    // Each word clears in its own place as it is said, and shines while it is.
    val comes = words.map { word -> key(word.ayah, word.position) {
        val value = if (written(word)) 1f else 0f
        val come by animateFloatAsState(value, tween(if (!motion || !bloom) 0 else if (value > 0) 800 else 240), label = "arrival")
        if (motion && bloom) come else value
    } }
    val fitted = remember(words, ruler, width, style) {
        val natural = ruler.width(words, style)
        if (natural <= width) style else style.copy(fontSize = style.fontSize * (width.toFloat() / natural))
    }
    if (ruler.ink != null) {
        val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
        Box(Modifier.fillMaxSize().testTag(tag).semantics { text = AnnotatedString(words.joinToString(" ") { it.display }) }.drawBehind {
            val em = ruler.em(fitted)
            val baseline = (size.height + em * (WarshInk.ASCENT - WarshInk.DESCENT)) / 2
            var right = (size.width + ruler.width(words, fitted)) / 2
            words.forEachIndexed { index, word ->
                val strength = weights[index]
                val own = ruler.ink.width(word.text) * em
                val from = right - own
                if (fill.alpha * strength > 0f) drawRect(fill.copy(alpha = fill.alpha * strength), Offset(from, baseline - em * .95f), Size(own, em * 1.4f))
                val color = lerp(base, foreground, strength)
                val come = comes[index]
                if (underline && !bloom && strength >= .5f) drawRect(color, Offset(from, baseline + em * .5f), Size(own, em * .05f))
                if (bloom && strength > .02f) {
                    paint.color = foreground.copy(alpha = HALO * strength).toArgb(); paint.maskFilter = android.graphics.BlurMaskFilter(em * .3f, android.graphics.BlurMaskFilter.Blur.NORMAL)
                    drawIntoCanvas { ruler.ink.draw(it.nativeCanvas, word.text, em, from, baseline, paint, plain = false) }
                }
                paint.color = color.copy(alpha = color.alpha * come).toArgb()
                paint.maskFilter = if (come < 1f && come > 0f) android.graphics.BlurMaskFilter(em * SOFT * (1 - come) + .5f, android.graphics.BlurMaskFilter.Blur.NORMAL) else null
                if (come > 0f) drawIntoCanvas { ruler.ink.draw(it.nativeCanvas, word.text, em, from, baseline, paint, plain = paint.maskFilter == null) }
                paint.maskFilter = null
                right = from
                if (word.endMark.isNotEmpty()) {
                    val mark = ruler.ink.width(word.endMark.trim()) * em
                    right -= ruler.ink.width(" ") * em + mark
                    paint.color = base.copy(alpha = base.alpha * come).toArgb()
                    if (come > 0f) drawIntoCanvas { ruler.ink.draw(it.nativeCanvas, word.endMark.trim(), em, right, baseline, paint) }
                }
                right -= WORD_SPACE * em
            }
        })
        return
    }
    val display = buildAnnotatedString {
        words.forEachIndexed { index, word ->
            if (index > 0) append(' ')
            val strength = weights[index]
            val come = comes[index]
            if (strength == 0f && come == 1f) append(word.text) else withStyle(SpanStyle(
                color = (if (strength == 1f) foreground else lerp(base, foreground, strength)).let { if (come == 1f) it else it.copy(alpha = it.alpha * come * come) },
                background = fill.copy(alpha = fill.alpha * strength),
                textDecoration = if (underline && !bloom && strength >= .5f) TextDecoration.Underline else null,
                // The letters have no softness of their own here, so a soft shadow stands in for them until they are clear.
                shadow = if (!bloom || come == 0f) null else with(ruler) { em(fitted) }.let { em ->
                    if (strength > .02f) Shadow(foreground.copy(alpha = HALO * strength), blurRadius = em * .34f) else if (come < 1f) Shadow(base.copy(alpha = (come * (1 - come) * 3.4f).coerceAtMost(.85f)), blurRadius = em * (.05f + SOFT * (1 - come))) else null
                },
            )) { append(word.text) }
            if (come == 1f) append(word.endMark) else withStyle(SpanStyle(color = base.copy(alpha = base.alpha * come))) { append(word.endMark) }
        }
    }
    val spoken = remember(words) { AnnotatedString(words.joinToString(" ") { it.spoken + it.endMark.replace("\u06DD", "") }) }
    Text(display, Modifier.fillMaxWidth().testTag(tag).semantics { text = spoken }, color = base, style = fitted, maxLines = 1, softWrap = false)
}
