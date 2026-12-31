package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.VoiceLevels
import com.ruttilat.studio.data.WordClock
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.Muted
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * The voice of one verse and its words under a playhead that stands still, time running from right to left as the text does. [now] and every
 * other time here count from the beginning of the verse. The edges of the held word are dragged; anywhere else the strip itself is.
 */
@Composable
internal fun VoiceStrip(timing: WordTiming, sound: VoiceLevels?, now: State<Long>, playing: Boolean, letters: (Int) -> WordLetters, onSeek: (Long, Boolean) -> Unit, modifier: Modifier = Modifier, meaning: MeaningLane? = null) {
    val lane by rememberUpdatedState(meaning)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val gold = Gold
    val accent = Accent
    val muted = Muted
    val measurer = rememberTextMeasurer(64)
    val clockStyle = TextStyle(fontFamily = MaterialTheme.typography.bodySmall.fontFamily, fontSize = 10.sp, color = scheme.onSurfaceVariant)
    var scale by rememberSaveable { mutableFloatStateOf(130f) }
    val perMs = with(density) { scale.dp.toPx() } / 1000f
    val currentPerMs by rememberUpdatedState(perMs)
    val seek by rememberUpdatedState(onSeek)
    val verse = timing.shown
    // The sound a little before the verse and after it can be reached too, to hear what a word grows out of.
    val from = verse.earliestMs - BESIDE_MS
    val until = verse.latestMs + BESIDE_MS
    var scrubbing by remember { mutableStateOf(false) }
    var exact by remember { mutableDoubleStateOf(0.0) }
    val scroll = rememberScrollableState { delta ->
        if (!scrubbing) { scrubbing = true; exact = now.value.toDouble() }
        val wanted = exact + delta / currentPerMs
        exact = wanted.coerceIn((timing.verse.earliestMs - BESIDE_MS).toDouble(), (timing.verse.latestMs + BESIDE_MS).toDouble())
        seek(exact.toLong(), false)
        if (exact == wanted) delta else 0f
    }
    LaunchedEffect(scroll.isScrollInProgress) { if (!scroll.isScrollInProgress && scrubbing) { scrubbing = false; seek(now.value, true) } }
    val zoom = rememberTransformableState { _, change, _, _ -> scale = (scale * change).coerceIn(40f, 900f) }

    Box(modifier.background(scheme.surfaceContainerLowest)) {
        Canvas(Modifier.fillMaxSize().testTag("voice-strip").semantics {
            contentDescription = say(R.string.voice_of_verse)
            progressBarRangeInfo = ProgressBarRangeInfo(now.value.toFloat(), from.toFloat()..until.toFloat().coerceAtLeast(from + 1f))
            setProgress { seek(it.toLong(), true); true }
        }.transformable(zoom, canPan = { false }).scrollable(scroll, Orientation.Horizontal).pointerInput(timing) {
            detectTapGestures { point ->
                val time = now.value + ((size.width / 2f - point.x) / currentPerMs).toLong()
                lane?.let { shown -> if (point.y in 60.dp.toPx()..98.dp.toPx()) { shown.pieces.lastOrNull { it.startMs <= time }?.let { shown.onHold(it.index); seek(it.startMs, true) }; return@detectTapGestures } }
                timing.shown.at(time)?.let { timing.selected = it; seek(timing.shown.clocks[it].startMs, true) }
            }
        }.pointerInput(timing) {
            val reach = 24.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                lane?.let { shown ->
                    val piece = shown.pieces.firstOrNull { it.index == shown.held && it.index > 0 } ?: return@awaitEachGesture
                    val here = now.value
                    val at = size.width / 2f - (piece.startMs - here) * currentPerMs
                    if (abs(down.position.x - at) > reach) return@awaitEachGesture
                    down.consume(); seek(here, true); timing.hold()
                    haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    val grip = down.position.x - at
                    // Near the beginning of a word it is caught by it, and follows it from then on.
                    drag(down.id) { change -> change.consume(); if (shown.onMove(piece.index, here + ((size.width / 2f - (change.position.x - grip)) / currentPerMs).toLong(), (10.dp.toPx() / currentPerMs).toLong())) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                    timing.release()
                    return@awaitEachGesture
                }
                val index = timing.selected
                val held = timing.shown
                if (!held.hasOwnTime(index) && index != held.open) return@awaitEachGesture
                val here = now.value
                fun x(time: Long) = size.width / 2f - (time - here) * currentPerMs
                val word = held.clocks[index]
                val atStart = abs(down.position.x - x(word.startMs))
                val atEnd = abs(down.position.x - x(word.endMs))
                if (minOf(atStart, atEnd) > reach) return@awaitEachGesture
                val start = atStart <= atEnd
                down.consume()
                seek(here, true)
                timing.hold()
                haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                val grip = down.position.x - x(if (start) word.startMs else word.endMs)
                drag(down.id) { change ->
                    change.consume()
                    val to = here + ((size.width / 2f - (change.position.x - grip)) / currentPerMs).toLong()
                    timing.changeShown { if (start) it.moveStart(index, to) else it.moveEnd(index, to) }
                }
                timing.release()
            }
        }) {
            val centre = size.width / 2
            val here = now.value
            fun x(time: Long) = centre - (time - here) * perMs
            val top = 18.dp.toPx()
            val words = if (meaning == null) 46.dp.toPx() else 38.dp.toPx()
            val below = top + words + 8.dp.toPx()
            val pieces = 30.dp.toPx()
            val wave = if (meaning == null) top + words + 6.dp.toPx() else below + pieces + 6.dp.toPx()
            val waveHeight = size.height - wave - 4.dp.toPx()
            val corner = CornerRadius(8.dp.toPx())

            // Where the verse stands between its neighbours
            drawRect(scheme.surfaceContainer, Offset(x(verse.latestMs), wave), Size(x(verse.earliestMs) - x(verse.latestMs), waveHeight))
            val held = if (meaning == null) verse.clocks.getOrNull(timing.selected) else meaning.pieces.firstOrNull { it.index == meaning.held }?.let { WordClock(0, it.startMs, it.endMs) }
            val shownEnd = if (held == null) 0L else held.endMs
            val mark = meaning?.let { it.colors[it.held % it.colors.size] } ?: gold
            if (held != null) drawRect(mark.copy(alpha = .16f), Offset(x(shownEnd), wave), Size(x(held.startMs) - x(shownEnd), waveHeight))

            // The voice itself
            if (sound != null) {
                val loudest = sound.levels.maxOrNull()?.coerceAtLeast(.001f) ?: .001f
                val pitch = 2.5.dp.toPx()
                val step = (pitch / perMs).toLong().coerceAtLeast(sound.stepMs)
                var at = (here - (centre / perMs).toLong()) / step * step
                val last = here + (centre / perMs).toLong()
                while (at <= last) {
                    var strength = 0f
                    var piece = at
                    while (piece < at + step) { strength = maxOf(strength, sound.at(piece + timing.baseMs)); piece += sound.stepMs }
                    // The ear hears ratios, so a quiet ending stays visible beside the loudest syllable.
                    val half = (sqrt(strength / loudest) * waveHeight * .46f).coerceAtLeast(.7.dp.toPx())
                    val inside = held != null && at in held.startMs until shownEnd
                    drawLine(if (inside) mark else (if (meaning == null) accent else muted).copy(alpha = .75f), Offset(x(at), wave + waveHeight / 2 - half), Offset(x(at), wave + waveHeight / 2 + half), 1.7.dp.toPx(), StrokeCap.Round)
                    at += step
                }
            }

            // Its words
            val open = verse.open
            verse.clocks.forEachIndexed { index, clock ->
                if (!verse.complete && index > open) return@forEachIndexed
                val right = x(clock.startMs) - 1.dp.toPx()
                val left = x(clock.endMs) + 1.dp.toPx()
                if (left > size.width || right < 0) return@forEachIndexed
                val chosen = meaning == null && index == timing.selected
                val waiting = !verse.complete && index == open && verse.left > 1
                drawRoundRect(when { chosen -> scheme.primaryContainer; waiting -> scheme.surfaceContainerHigh; else -> scheme.surfaceContainerHighest }, Offset(left, top), Size((right - left).coerceAtLeast(1f), words), corner)
                clipRect(left, top, right.coerceAtLeast(left), top + words) {
                    val text = letters(index)
                    val room = right - left - 6.dp.toPx()
                    val fit = (room / text.width(16.sp.toPx())).coerceAtMost(1f)
                    if (fit > .42f) { val em = 16.sp.toPx() * fit; text.draw(this, if (chosen) scheme.onPrimaryContainer else if (waiting) muted else scheme.onSurface, em, (left + right + text.width(em)) / 2, top + words / 2) }
                }
            }
            meaning?.pieces?.forEach { piece ->
                val color = meaning.colors[piece.index % meaning.colors.size]
                val right = x(piece.startMs) - 1.dp.toPx()
                val left = x(piece.endMs) + 1.dp.toPx()
                if (left > size.width || right < 0) return@forEach
                val chosen = piece.index == meaning.held
                drawRoundRect(color.copy(alpha = if (chosen) .42f else .2f), Offset(left, below), Size((right - left).coerceAtLeast(1f), pieces), corner)
                val number = measurer.measure(piece.number, clockStyle.copy(fontSize = 12.sp, color = scheme.onSurface))
                clipRect(left, below, right.coerceAtLeast(left), below + pieces) { drawText(number, topLeft = Offset(right - number.size.width - 10.dp.toPx(), below + (pieces - number.size.height) / 2)) }
                // A full knot ties the piece to the word above it. An open one stands at a time of its own.
                val at = x(piece.startMs)
                drawLine(color, Offset(at, if (piece.word == null) below - 4.dp.toPx() else top + words * .5f), Offset(at, below + pieces), 2.dp.toPx())
                drawCircle(scheme.surfaceContainerLowest, 5.dp.toPx(), Offset(at, below - 4.dp.toPx()))
                if (piece.word == null) drawCircle(color, 4.dp.toPx(), Offset(at, below - 4.dp.toPx()), style = Stroke(1.8.dp.toPx())) else drawCircle(color, 4.dp.toPx(), Offset(at, below - 4.dp.toPx()))
            }
            if (held != null) for ((time, begins) in if (meaning == null) listOf(held.startMs to true, shownEnd to false) else if (meaning.held > 0) listOf(held.startMs to true) else emptyList()) {
                val at = x(time)
                if (at < -20 || at > size.width + 20) continue
                drawLine(mark, Offset(at, top), Offset(at, size.height), 2.dp.toPx())
                drawRoundRect(mark, Offset(at - 5.dp.toPx(), wave + waveHeight / 2 - 15.dp.toPx()), Size(10.dp.toPx(), 30.dp.toPx()), CornerRadius(5.dp.toPx()))
                val clock = measurer.measure(preciseTime(time + timing.baseMs), clockStyle)
                drawText(clock, topLeft = Offset(if (begins) at + 5.dp.toPx() else at - clock.size.width - 5.dp.toPx(), 1.dp.toPx()))
            }

            drawLine(scheme.onSurface, Offset(centre, top - 4.dp.toPx()), Offset(centre, size.height), 1.6.dp.toPx())
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(4.dp).background(scheme.surface.copy(alpha = .82f), MaterialTheme.shapes.small)) {
            IconButton({ scale = (scale / 1.5f).coerceAtLeast(40f) }, Modifier.testTag("voice-zoom-out"), enabled = scale > 40f) { Icon(Icons.Outlined.ZoomOut, say(R.string.zoom_out), Modifier.size(20.dp), tint = Muted) }
            IconButton({ scale = (scale * 1.5f).coerceAtMost(900f) }, Modifier.testTag("voice-zoom-in"), enabled = scale < 900f) { Icon(Icons.Outlined.ZoomIn, say(R.string.zoom_in), Modifier.size(20.dp), tint = Muted) }
        }
    }
}

private const val BESIDE_MS = 1_500L

/** A piece of the translation, or a part of the verse, on the strip: [number] is how it is called, [word] what it is tied to. */
internal class LanePiece(val index: Int, val number: String, val startMs: Long, val endMs: Long, val word: Int?)
/** What is divided under the words, and which piece of it is [held]. [onMove] takes the piece, the moment it is dragged to and how near a word catches it, and says that a word just did. */
internal class MeaningLane(val pieces: List<LanePiece>, val colors: List<Color>, val held: Int, val onHold: (Int) -> Unit, val onMove: (Int, Long, Long) -> Boolean)

/** Minutes, seconds and thousandths: the measure in which words are timed. */
internal fun preciseTime(ms: Long): String = String.format(java.util.Locale.US, "%d:%02d.%03d", ms.coerceAtLeast(0) / 60_000, ms.coerceAtLeast(0) / 1000 % 60, ms.coerceAtLeast(0) % 1000)
