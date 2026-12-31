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
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clipToBounds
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
import com.ruttilat.studio.data.TimingLayers
import com.ruttilat.studio.data.VoiceLevels
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.Muted
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How a voice is drawn: from the hall that sounds around it to its loud syllables. One clap in the hall does not make the voice small. */
internal class Loudness(private val quiet: Float, private val loud: Float) {
    /** From nothing to one. The ear hears ratios, so a quiet ending stays visible beside the loudest syllable. */
    fun of(level: Float): Float = ((level - quiet) / (loud - quiet)).coerceIn(0f, 1f).pow(.62f)
}

@Composable
internal fun rememberLoudness(voice: VoiceLevels?): Loudness = produceState(Loudness(0f, .2f), voice) {
    if (voice != null && voice.levels.isNotEmpty()) value = withContext(Dispatchers.Default) {
        val sorted = voice.levels.filterIndexed { index, _ -> index % 7 == 0 }.sorted()
        fun at(share: Float) = sorted[(sorted.size * share).toInt().coerceAtMost(sorted.lastIndex)]
        val loud = at(.985f).coerceAtLeast(.002f)
        Loudness((at(.06f) * .9f).coerceAtMost(loud * .45f), loud)
    }
}.value

/** The whole recording in one line, from right to left: what is timed, what is only proposed, and where the ear is. A touch goes there. */
@Composable
internal fun RecordingMap(timer: VerseTimer, now: State<Long>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val gold = Gold
    val accent = Accent
    val muted = Muted
    val length = timer.layers.lengthMs.coerceAtLeast(1)
    val voice = timer.voice
    val loudness = rememberLoudness(voice)
    val peaks by produceState(FloatArray(0), voice, length) {
        if (voice != null) value = withContext(Dispatchers.Default) { FloatArray(COLUMNS) { column ->
            var peak = 0f
            var at = length * column / COLUMNS
            val until = length * (column + 1) / COLUMNS
            while (at < until) { peak = maxOf(peak, voice.at(at)); at += voice.stepMs }
            peak
        } }
    }
    Canvas(modifier.testTag("recording-map").semantics {
        contentDescription = say(R.string.whole_recording)
        progressBarRangeInfo = ProgressBarRangeInfo(now.value.toFloat().coerceIn(0f, length.toFloat()), 0f..length.toFloat())
        setProgress { timer.seek(it.toLong()); true }
    }.pointerInput(length) {
        awaitEachGesture {
            fun go(x: Float) = timer.seek(((1 - x / size.width).coerceIn(0f, 1f) * length).toLong())
            val down = awaitFirstDown()
            down.consume(); go(down.position.x)
            drag(down.id) { it.consume(); go(it.position.x) }
        }
    }) {
        fun x(time: Long) = size.width * (1 - time.toFloat() / length)
        val wide = size.width / COLUMNS
        drawRoundRect(scheme.surfaceContainer, cornerRadius = CornerRadius(8.dp.toPx()))
        val placed = timer.layers.layers.filter { it.placed }
        placed.forEach { layer -> drawRect((if (layer.sure) accent else gold).copy(alpha = .22f), Offset(x(layer.endMs!!), 0f), Size((x(layer.startMs!!) - x(layer.endMs)).coerceAtLeast(1f), size.height)) }
        peaks.forEachIndexed { column, peak ->
            val half = (loudness.of(peak) * size.height * .42f).coerceAtLeast(.5.dp.toPx())
            val at = size.width - (column + .5f) * wide
            val time = length * column / COLUMNS
            val inside = placed.binarySearch { if (it.endMs!! <= time) -1 else if (it.startMs!! > time) 1 else 0 } >= 0
            drawLine(if (inside) accent else muted.copy(alpha = .5f), Offset(at, size.height / 2 - half), Offset(at, size.height / 2 + half), (wide * .7f).coerceAtLeast(1f))
        }
        val here = x(now.value.coerceIn(0, length))
        drawLine(gold, Offset(here, 0f), Offset(here, size.height), 2.5.dp.toPx(), StrokeCap.Round)
    }
}
private const val COLUMNS = 220

/**
 * The recording around the moment that is heard, under a playhead that stands still, time running from right to left as the text does. The edges of the
 * verse in hand are dragged; anywhere else the strip itself is.
 */
@Composable
internal fun RecordingStrip(timer: VerseTimer, now: State<Long>, view: StripView, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val gold = Gold
    val accent = Accent
    val muted = Muted
    val measurer = rememberTextMeasurer(48)
    val clockStyle = TextStyle(fontFamily = MaterialTheme.typography.bodySmall.fontFamily, fontSize = 10.sp, color = scheme.onSurfaceVariant)
    val numberStyle = MaterialTheme.typography.labelLarge
    val perMs = with(density) { view.scale.dp.toPx() } / 1000f
    val currentPerMs by rememberUpdatedState(perMs)
    val loudness = rememberLoudness(timer.voice)
    var scrubbing by remember { mutableStateOf(false) }
    var exact by remember { mutableDoubleStateOf(0.0) }
    val scroll = rememberScrollableState { delta ->
        if (!scrubbing) { scrubbing = true; timer.pause(); exact = now.value.toDouble() }
        val wanted = exact + delta / currentPerMs
        exact = wanted.coerceIn(0.0, timer.layers.lengthMs.toDouble())
        timer.seek(exact.toLong())
        if (exact == wanted) delta else 0f
    }
    LaunchedEffect(scroll.isScrollInProgress) { if (!scroll.isScrollInProgress) scrubbing = false }
    val zoom = rememberTransformableState { _, change, _, _ -> view.zoom(change) }
    Box(modifier.background(scheme.surfaceContainerLowest)) {
        Canvas(Modifier.fillMaxSize().testTag("recording-strip").semantics { contentDescription = say(R.string.voice_of_verse) }
            .clipToBounds().transformable(zoom, canPan = { false }).scrollable(scroll, Orientation.Horizontal).pointerInput(timer) {
                detectTapGestures { point ->
                    val time = now.value + ((size.width / 2f - point.x) / currentPerMs).toLong()
                    val at = timer.layers.at(time)
                    if (at != null && point.y < 50.dp.toPx()) { timer.selected = at; timer.seek(checkNotNull(timer.layers.layers[at].startMs)) } else timer.seek(time)
                }
            }.pointerInput(timer) {
                val reach = 24.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val index = timer.selected
                    val layer = timer.layers.layers.getOrNull(index)
                    val begins = layer?.startMs
                    if (layer == null || begins == null || timer.playing) return@awaitEachGesture
                    val here = now.value
                    fun x(time: Long) = size.width / 2f - (time - here) * currentPerMs
                    val atStart = abs(down.position.x - x(begins))
                    val atEnd = layer.endMs?.let { abs(down.position.x - x(it)) } ?: Float.MAX_VALUE
                    if (minOf(atStart, atEnd) > reach) return@awaitEachGesture
                    val start = atStart <= atEnd
                    down.consume()
                    timer.hold()
                    haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    val grip = down.position.x - x(if (start) begins else checkNotNull(layer.endMs))
                    drag(down.id) { change ->
                        change.consume()
                        val to = here + ((size.width / 2f - (change.position.x - grip)) / currentPerMs).toLong()
                        timer.change { if (start) it.dragStart(index, to) else it.dragEnd(index, to) }
                    }
                    timer.release()
                }
            }) {
            val centre = size.width / 2
            val here = now.value
            val layers = timer.layers
            fun x(time: Long) = centre - (time - here) * perMs
            val top = 16.dp.toPx()
            val lane = 32.dp.toPx()
            val wave = top + lane + 5.dp.toPx()
            val waveHeight = size.height - wave - 4.dp.toPx()
            val corner = CornerRadius(8.dp.toPx())
            val first = here - (centre / perMs).toLong()
            val last = here + (centre / perMs).toLong()
            drawRect(scheme.surfaceContainer, Offset(x(layers.lengthMs), wave), Size((x(0) - x(layers.lengthMs)).coerceAtLeast(1f), waveHeight))
            val held = layers.layers.getOrNull(timer.selected)
            val from = held?.startMs
            val until = held?.endMs ?: from?.let { maxOf(it, here) }
            if (from != null && until != null) drawRect(gold.copy(alpha = .15f), Offset(x(until), wave), Size(x(from) - x(until), waveHeight))

            timer.voice?.let { voice ->
                val pitch = 2.5.dp.toPx()
                val step = (pitch / perMs).toLong().coerceAtLeast(voice.stepMs)
                var at = first.coerceAtLeast(0) / step * step
                while (at <= minOf(last, layers.lengthMs)) {
                    var strength = 0f
                    var piece = at
                    while (piece < at + step) { strength = maxOf(strength, voice.at(piece)); piece += voice.stepMs }
                    val half = (loudness.of(strength) * waveHeight * .46f).coerceAtLeast(.7.dp.toPx())
                    val inside = from != null && until != null && at in from until until
                    drawLine((if (inside) gold else accent).copy(alpha = .78f), Offset(x(at), wave + waveHeight / 2 - half), Offset(x(at), wave + waveHeight / 2 + half), 1.6.dp.toPx(), StrokeCap.Round)
                    at += step
                }
            }

            fun block(index: Int, startMs: Long, endMs: Long, sure: Boolean, joined: Boolean) {
                val right = x(startMs) - 1.dp.toPx()
                // Two that are joined touch each other. Between two that are not, a gap is always seen.
                val left = x(endMs) + (if (joined) 0f else 1.5f.dp.toPx())
                if (left > size.width || right < 0) return
                val chosen = index == timer.selected
                val spot = Offset(left, top)
                val room = Size((right - left).coerceAtLeast(1f), lane)
                drawRoundRect(if (chosen) scheme.primaryContainer else scheme.surfaceContainerHighest, spot, room, corner)
                if (!sure) drawRoundRect(gold, spot, room, corner, style = Stroke(1.4.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
                val number = measurer.measure(layers.shortName(index), numberStyle.copy(color = if (chosen) scheme.onPrimaryContainer else scheme.onSurface))
                clipRect(left, top, right.coerceAtLeast(left), top + lane) {
                    // The number stays in sight as long as its verse does. Where the verse is hardly wider than it, it stands in the middle.
                    val spare = right - left - number.size.width
                    val inset = 4.dp.toPx().coerceAtMost(spare / 2)
                    val at = (left.coerceAtLeast(0f) + right.coerceAtMost(size.width) - number.size.width) / 2
                    if (spare > 0) drawText(number, topLeft = Offset(at.coerceIn(left + inset, maxOf(left + inset, right - number.size.width - inset)), top + (lane - number.size.height) / 2))
                }
            }
            layers.layers.forEachIndexed { index, layer -> val begins = layer.startMs
                if (begins != null) (layer.endMs ?: here.takeIf { it > begins })?.let { ends -> if (ends >= first && begins <= last) block(index, begins, ends, layer.sure, layer.joined) } }
            if (from != null) for ((time, begins) in listOfNotNull(from to true, held.endMs?.let { it to false })) {
                val at = x(time)
                if (at < -20 || at > size.width + 20) continue
                drawLine(gold, Offset(at, top), Offset(at, size.height), 2.dp.toPx())
                drawRoundRect(gold, Offset(at - 5.dp.toPx(), wave + waveHeight / 2 - 15.dp.toPx()), Size(10.dp.toPx(), 30.dp.toPx()), CornerRadius(5.dp.toPx()))
                val clock = measurer.measure(preciseTime(time), clockStyle)
                drawText(clock, topLeft = Offset(if (begins) at + 5.dp.toPx() else at - clock.size.width - 5.dp.toPx(), 0f))
            }
            drawLine(scheme.onSurface, Offset(centre, top - 4.dp.toPx()), Offset(centre, size.height), 1.6.dp.toPx())
        }
    }
}
private const val LEAST = 6f
private const val MOST = 420f

/** How closely the strip is looked at, in points for a second. */
@Stable
internal class StripView(scale: Float = 42f) {
    var scale by mutableFloatStateOf(scale); private set
    fun zoom(by: Float) { scale = (scale * by).coerceIn(LEAST, MOST) }

    @Composable
    fun Buttons() {
        IconButton({ zoom(1 / 1.6f) }, Modifier.testTag("recording-zoom-out"), enabled = scale > LEAST) { Icon(Icons.Outlined.ZoomOut, say(R.string.zoom_out), Modifier.size(22.dp)) }
        IconButton({ zoom(1.6f) }, Modifier.testTag("recording-zoom-in"), enabled = scale < MOST) { Icon(Icons.Outlined.ZoomIn, say(R.string.zoom_in), Modifier.size(22.dp)) }
    }
    companion object { val Saver = androidx.compose.runtime.saveable.Saver<StripView, Float>({ it.scale }, { StripView(it) }) }
}

/** The number of a layer on the strip: its verse, and its part where the verse is divided. */
private fun TimingLayers.shortName(index: Int): String {
    val layer = layers[index]
    val verse = if (layer.verse == 0) say(R.string.basmalah) else numeral(layer.verse)
    return if (layer.words == null) verse else if (isRepeat(index)) "$verse ↻" else "$verse·${numeral(partOf(index))}"
}
