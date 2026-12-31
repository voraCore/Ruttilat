package com.ruttilat.studio.ui.studio

import androidx.compose.material.icons.outlined.Audiotrack
import com.ruttilat.studio.data.voiceSpans
import com.ruttilat.studio.data.voicePlan
import com.ruttilat.studio.data.strengthOf
import com.ruttilat.studio.data.SoundTrack
import com.ruttilat.studio.data.LayerKey
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PinPeriod
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.asWritten
import com.ruttilat.studio.data.StudioMedia
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.effectiveEnd
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.WarshInk
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.studio.Backdrop
import com.ruttilat.studio.studio.EffectsMath
import com.ruttilat.studio.studio.Waveform
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.mushaf.WORD_SPACE
import com.ruttilat.studio.ui.mushaf.lines
import com.ruttilat.studio.ui.mushaf.rememberWarshInk
import kotlin.math.abs

/** What is held on the timeline: one of these, or the id of a layer. */
internal object Clip {
    const val VERSE = "verse"; const val SOUND = "sound"; const val BACKGROUND = "background"
    private const val PINNED = "pinned:"
    fun pinned(parts: List<String>) = PINNED + parts.joinToString("+")
    /** The pinned things of a clip, or null where it is another one. */
    fun partsOf(clip: String?): List<String>? = clip?.takeIf { it.startsWith(PINNED) }?.removePrefix(PINNED)?.split('+')
    private const val BESIDE = "beside:"
    fun beside(id: String) = BESIDE + id
    /** The sound beside the voice that a clip is, or null where it is another one. */
    fun besideOf(clip: String?): String? = clip?.takeIf { it.startsWith(BESIDE) }?.removePrefix(BESIDE)
}

/** What is pinned beside the verses, together where it is seen for the same time. */
internal fun StudioProject.pinnedClips(): List<List<String>> =
    pinnedParts().filter { it != SceneParts.VERSE && it != SceneParts.TRANSLATION }.groupBy(metadataDisplay::periodOf).values.toList()

/** From when to when a pinned clip is seen, on the clock of the film. */
internal fun StudioProject.pinnedSpan(parts: List<String>): LongRange = metadataDisplay.periodOf(parts.first()).let { period -> when (period.kind) {
    PinPeriod.OWN -> period.startMs..period.endMs
    PinPeriod.FILM -> 0L..durationMs()
    else -> (frames.firstOrNull()?.startMs ?: 0L)..(frames.lastOrNull()?.endMs ?: durationMs())
} }

internal fun List<StudioFrame>.indexAt(time: Long): Int {
    var low = 0
    var high = lastIndex
    var found = -1
    while (low <= high) {
        val middle = (low + high) ushr 1
        if (this[middle].startMs <= time) { found = middle; low = middle + 1 } else high = middle - 1
    }
    return found
}

private class Track(val key: String, val top: Float, val height: Float) { val bottom get() = top + height }
private const val LEAST_CLIP_MS = 200L

/**
 * The montage table. Verses, the measured voice, layers and the background lie under one fixed playhead, and time runs from right
 * to left like the text. Dragging the table seeks, two fingers zoom, a tap takes hold of a clip and its handles change it.
 */
@Composable
internal fun MontageTimeline(vm: RuttilatViewModel, p: StudioProject, duration: Long, clip: String?, onClip: (String?) -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val gold = Gold
    val accent = Accent
    val begin = if (vm.televisionActive) p.frames.firstOrNull()?.startMs ?: 0L else 0L
    var scale by rememberSaveable { mutableFloatStateOf(72f) }
    val perMs = with(density) { scale.dp.toPx() } / 1000f
    val currentPerMs by rememberUpdatedState(perMs)
    val project by rememberUpdatedState(p)
    val held by rememberUpdatedState(clip)
    val clock = rememberSmoothClock({ vm.timelineMs }, vm.previewPlaying)
    val measurer = rememberTextMeasurer(320)
    val face = remember { FontFamily(Font(R.font.quran)) }
    val labels = TextStyle(fontFamily = MaterialTheme.typography.bodySmall.fontFamily)
    // What a frame shows is worked out once, not at every drawing of the line.
    val shownWords = remember(p.frames, p.riwayah) { HashMap<String, Pair<List<String>, String>>() }
    fun drawnWords(frame: StudioFrame) = shownWords.getOrPut(frame.id) { frame.wordsIn(p, "naskh") to frame.textIn(p, "naskh") }
    val warshInk = if (vm.editor?.riwayah == Riwayah.WARSH) rememberWarshInk() else null
    val warshPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val warshEm = with(LocalDensity.current) { 14.sp.toPx() }
    val warshLetters: ((String, Int) -> Lettering)? = if (vm.editor?.riwayah != Riwayah.WARSH) null
        else { text, width -> warshInk?.let { warshLettering(it, text, warshEm, width, warshPaint) } ?: Lettering(0f, 0f) { _, _ -> } }
    val waveKey = remember(p.audioUri, p.timingAudioUri, p.sourceAudioPages, p.leadInMs, p.frames, p.includeRecitation) { Waveform.key(p) }
    val wave by produceState<Waveform?>(null, waveKey) { if (waveKey != null) Waveform.measure(context, project) { value = it } }

    val strength = remember(p.mix.voice, p.frames, p.leadInMs) { p.voicePlan() }
    val curves = remember(p.mix.tracks, p.frames, duration) { p.voiceSpans().let { spans -> p.mix.tracks.associate { it.id to p.strengthOf(it, spans) } } }

    var scrubbing by remember { mutableStateOf(false) }
    var exact by remember { mutableDoubleStateOf(0.0) }
    val scroll = rememberScrollableState { delta ->
        if (!scrubbing) { scrubbing = true; exact = vm.timelineMs.toDouble() }
        val wanted = exact + delta / currentPerMs
        exact = wanted.coerceIn(begin.toDouble(), duration.toDouble())
        vm.scrubTimeline(exact.toLong())
        if (exact == wanted) delta else 0f
    }
    LaunchedEffect(scroll.isScrollInProgress) { if (!scroll.isScrollInProgress && scrubbing) { scrubbing = false; vm.seekTimeline(vm.timelineMs) } }
    val zoom = rememberTransformableState { _, change, _, _ -> scale = (scale * change).coerceIn(18f, 420f) }

    val layers = p.resolvedLayers()
    val pins = if (vm.televisionActive) emptyList() else p.pinnedClips()
    val sounds = if (vm.televisionActive) emptyList() else p.mix.tracks
    val tracks = remember(layers.map { it.id }, sounds.map { it.id }, pins, density) {
        with(density) {
            var top = 22.dp.toPx()
            fun next(key: String, height: Float) = Track(key, top, height).also { top += height + 5.dp.toPx() }
            listOf(next(Clip.VERSE, 50.dp.toPx()), next(Clip.SOUND, 36.dp.toPx())) + sounds.map { next(Clip.beside(it.id), 28.dp.toPx()) } + pins.map { next(Clip.pinned(it), 28.dp.toPx()) } + layers.map { next(it.id, 32.dp.toPx()) } + next(Clip.BACKGROUND, 28.dp.toPx())
        }
    }
    val currentTracks by rememberUpdatedState(tracks)
    val needed = with(density) { tracks.last().bottom.toDp() + 6.dp }
    // While a frame edge is dragged only the promise is drawn; the division happens when the finger leaves.
    var promisedWords by remember { mutableStateOf<Int?>(null) }

    BoxWithConstraints(modifier.background(scheme.surfaceContainerLowest)) {
        val tableHeight = maxOf(maxHeight, needed)
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = needed > maxHeight)) {
            Canvas(Modifier.fillMaxWidth().height(tableHeight).testTag("frame-timeline").semantics {
                contentDescription = say(R.string.timeline_frame, numeral(vm.previewIndex + 1), numeral(p.frames.size))
                progressBarRangeInfo = ProgressBarRangeInfo(vm.timelineMs.toFloat(), begin.toFloat()..duration.toFloat().coerceAtLeast(begin + 1f))
                setProgress { value -> vm.stopPlayback(); vm.seekTimeline(value.toLong()); true }
            }.transformable(zoom, canPan = { false }).scrollable(scroll, Orientation.Horizontal).pointerInput(p.id) {
                detectTapGestures { point ->
                    val time = vm.timelineMs + ((size.width / 2f - point.x) / currentPerMs).toLong()
                    val track = currentTracks.firstOrNull { point.y in it.top - 3..it.bottom + 3 }
                    when (track?.key) {
                        null -> onClip(null)
                        Clip.VERSE -> {
                            val index = project.frames.indexAt(time)
                            if (index >= 0 && time < project.frames[index].endMs) { vm.selectFrame(index); vm.selectSceneLayer("verse"); onClip(Clip.VERSE) } else onClip(null)
                        }
                        Clip.SOUND, Clip.BACKGROUND -> onClip(track.key)
                        else -> Clip.besideOf(track.key)?.let { id -> project.mix.tracks.firstOrNull { it.id == id } }?.let { sound -> vm.heldTrack = sound.id; onClip(track.key.takeIf { time in sound.startMs..sound.endIn(duration) }) } ?: Clip.partsOf(track.key)?.let { parts -> onClip(track.key.takeIf { time in project.pinnedSpan(parts) }) } ?: project.mediaLayers.firstOrNull { it.id == track.key }?.let { layer ->
                            if (time in layer.startMs..layer.effectiveEnd(project)) { vm.stopPlayback(); vm.selectSceneLayer(layer.id); onClip(layer.id) } else onClip(null)
                        }
                    }
                }
            }.pointerInput(p.id) {
                val reach = 22.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val key = held ?: return@awaitEachGesture
                    val track = currentTracks.firstOrNull { it.key == key && down.position.y in it.top - 6..it.bottom + 6 } ?: return@awaitEachGesture
                    val now = vm.timelineMs
                    fun x(time: Long) = size.width / 2f - (time - now) * currentPerMs
                    fun time(x: Float) = now + ((size.width / 2f - x) / currentPerMs).toLong()
                    // Edges settle on the playhead, on the frames and on the ends of the film.
                    val marks = (project.frames.map { it.startMs } + project.frames.map { it.endMs } + listOf(now, 0L, duration)).distinct()
                    var settled: Long? = null
                    fun settle(raw: Long): Long {
                        val mark = marks.minByOrNull { abs(it - raw) }?.takeIf { abs(it - raw) * currentPerMs < 9.dp.toPx() }
                        if (mark != null && mark != settled) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        settled = mark
                        return (mark ?: raw).coerceIn(0, duration)
                    }
                    if (key == Clip.VERSE) {
                        val frame = project.frames.getOrNull(vm.previewIndex) ?: return@awaitEachGesture
                        if (abs(down.position.x - x(frame.endMs)) > reach) return@awaitEachGesture
                        vm.stopPlayback()
                        down.consume()
                        val words = project.frames.subList(vm.previewIndex, project.frames.size).flatMap { it.words }
                        var count = frame.words.size
                        drag(down.id) { change ->
                            change.consume()
                            val end = time(change.position.x)
                            val chosen = words.indexOfLast { (it.startMs + it.endMs) / 2 < end }.plus(1).coerceIn(1, words.size)
                            if (chosen != count) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); count = chosen; promisedWords = chosen }
                        }
                        promisedWords = null
                        if (count != frame.words.size) vm.setSelectedWordCount(words.take(count).asWritten().size)
                        return@awaitEachGesture
                    }
                    Clip.partsOf(key)?.let { parts ->
                        val span = project.pinnedSpan(parts)
                        val atStart = abs(down.position.x - x(span.first))
                        val atEnd = abs(down.position.x - x(span.last))
                        if (minOf(atStart, atEnd) > reach) return@awaitEachGesture
                        vm.stopPlayback()
                        down.consume()
                        var now = PinPeriod(PinPeriod.OWN, span.first, span.last)
                        drag(down.id) { change ->
                            change.consume()
                            val to = settle(time(change.position.x))
                            now = if (atStart <= atEnd) now.copy(startMs = to.coerceAtMost(now.endMs - LEAST_CLIP_MS).coerceAtLeast(0)) else now.copy(endMs = to.coerceAtLeast(now.startMs + LEAST_CLIP_MS))
                            vm.showPinned(parts, now, live = true)
                        }
                        vm.commitLiveEdit()
                        return@awaitEachGesture
                    }
                    Clip.besideOf(key)?.let { id ->
                        val sound = project.mix.tracks.firstOrNull { it.id == id } ?: return@awaitEachGesture
                        val end = sound.endIn(duration)
                        val atStart = abs(down.position.x - x(sound.startMs))
                        val atEnd = abs(down.position.x - x(end))
                        if (minOf(atStart, atEnd) <= reach) {
                            vm.stopPlayback()
                            down.consume()
                            drag(down.id) { change ->
                                change.consume()
                                val to = settle(time(change.position.x))
                                vm.changeTrack(id, live = true) {
                                    if (atStart > atEnd) if (it.loops) it.copy(endMs = to.coerceAtLeast(it.startMs + SoundTrack.LEAST_MS).takeIf { until -> until < duration }) else it.copy(untilMs = (it.fromMs + to - it.startMs).coerceIn(it.fromMs + SoundTrack.LEAST_MS, it.lengthMs))
                                    // The front edge takes away from the beginning of the sound, and what is left stays where it was.
                                    else to.coerceAtMost(end - SoundTrack.LEAST_MS).let { begins -> if (it.loops) it.copy(startMs = begins.coerceAtLeast(0)) else (begins - it.startMs).coerceAtLeast(-it.fromMs).let { by -> it.copy(startMs = (it.startMs + by).coerceAtLeast(0), fromMs = it.fromMs + by) } }
                                }
                            }
                            vm.commitLiveEdit()
                        } else if (time(down.position.x) in sound.startMs..end) {
                            val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                            vm.stopPlayback()
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            val grip = time(press.position.x) - sound.startMs
                            drag(press.id) { change ->
                                change.consume()
                                val to = settle(time(change.position.x) - grip).coerceIn(0, (duration - SoundTrack.LEAST_MS).coerceAtLeast(0))
                                vm.changeTrack(id, live = true) { it.movedTo(to) }
                            }
                            vm.commitLiveEdit()
                        }
                        return@awaitEachGesture
                    }
                    val layer = project.mediaLayers.firstOrNull { it.id == key }?.takeIf { !it.locked } ?: return@awaitEachGesture
                    val end = layer.effectiveEnd(project)
                    fun change(live: (StudioMedia) -> StudioMedia) = vm.edit(true) { it.copy(mediaLayers = it.mediaLayers.map { item -> if (item.id == key) live(item) else item }) }
                    val atStart = abs(down.position.x - x(layer.startMs))
                    val atEnd = abs(down.position.x - x(end))
                    if (minOf(atStart, atEnd) <= reach) {
                        vm.stopPlayback()
                        down.consume()
                        drag(down.id) { change ->
                            change.consume()
                            val to = settle(time(change.position.x))
                            if (atStart <= atEnd) change { it.copy(startMs = to.coerceAtMost(it.effectiveEnd(project) - LEAST_CLIP_MS).coerceAtLeast(0)) }
                            else change { it.copy(endMs = to.coerceAtLeast(it.startMs + LEAST_CLIP_MS), endAtProjectEnd = it.kind == "image" && to >= duration) }
                        }
                        vm.commitLiveEdit()
                    } else if (time(down.position.x) in layer.startMs..end) {
                        val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                        vm.stopPlayback()
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val length = end - layer.startMs
                        val grip = time(press.position.x) - layer.startMs
                        drag(press.id) { change ->
                            change.consume()
                            val to = settle(time(change.position.x) - grip).coerceIn(0, (duration - LEAST_CLIP_MS).coerceAtLeast(0))
                            change { it.copy(startMs = to, endMs = to + length, endAtProjectEnd = false) }
                        }
                        vm.commitLiveEdit()
                    }
                }
            }) {
                val now = if (vm.previewPlaying) clock.value else vm.timelineMs
                val centre = size.width / 2
                fun x(time: Long) = centre - (time - now) * perMs
                val from = (now - (centre / perMs).toLong() - 1).coerceAtLeast(begin)
                val until = (now + (centre / perMs).toLong() + 1).coerceAtMost(duration)
                val corner = CornerRadius(7.dp.toPx())
                fun hold(left: Float, right: Float, track: Track, start: Boolean = true) {
                    drawRoundRect(gold, Offset(left, track.top), Size(right - left, track.height), corner, style = Stroke(2.dp.toPx()))
                    listOfNotNull(right.takeIf { start }, left).forEach { edge ->
                        val at = if (edge == right) right - 5.dp.toPx() else left - 5.dp.toPx()
                        drawRoundRect(gold, Offset(at, track.top), Size(10.dp.toPx(), track.height), CornerRadius(5.dp.toPx()))
                        drawLine(Color(0xFF2A1D04), Offset(at + 5.dp.toPx(), track.top + track.height * .34f), Offset(at + 5.dp.toPx(), track.top + track.height * .66f), 1.6.dp.toPx(), StrokeCap.Round)
                    }
                }
                fun label(text: String, left: Float, right: Float, track: Track, color: Color) {
                    val from = maxOf(left, 0f) + 10.dp.toPx()
                    val to = minOf(right, size.width) - 10.dp.toPx()
                    if (to - from < 22.dp.toPx()) return
                    val drawn = measurer.measure(text, labels.copy(fontSize = 12.sp, color = color), TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = (to - from).toInt()))
                    drawText(drawn, topLeft = Offset(to - drawn.size.width, track.top + (track.height - drawn.size.height) / 2))
                }
                ruler(from, until, now, perMs, scale, measurer.let { m -> { text: String -> m.measure(text, labels.copy(fontSize = 9.sp, color = scheme.onSurfaceVariant)) } }, scheme.outline)

                // Verses
                val verses = tracks[0]
                val first = p.frames.indexAt(from).coerceAtLeast(0)
                for (index in first..p.frames.lastIndex) {
                    val frame = p.frames[index]
                    if (frame.startMs > until) break
                    val right = x(frame.startMs) - 1.dp.toPx()
                    val left = x(frame.endMs) + 1.dp.toPx()
                    if (left > size.width || right < 0 || right - left < 1f) continue
                    val active = index == vm.previewIndex
                    drawRoundRect(if (active) scheme.primaryContainer else scheme.surfaceContainerHighest, Offset(left, verses.top), Size(right - left, verses.height), corner)
                    clipRect(left, verses.top, right, verses.bottom) {
                        words(frame, drawnWords(frame), now.takeIf { active }, ::x, left, right, verses, warshLetters ?: { text, width -> measurer.measure(text, TextStyle(fontFamily = face, fontSize = 17.sp), TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = width)).let { drawn -> Lettering(drawn.size.width.toFloat(), drawn.size.height.toFloat()) { color, at -> drawText(drawn, color, at) } } },
                            scheme.onSurface, gold, scheme.outline.copy(alpha = .5f))
                        fades(p, frame, left, right, verses, perMs, scheme.surfaceContainerLowest)
                    }
                    if (frame.words.firstOrNull()?.wordIndex == 1) drawCircle(gold, 2.6.dp.toPx(), Offset(right - 6.dp.toPx(), verses.top + 6.dp.toPx()))
                    if (active && clip == Clip.VERSE) {
                        val end = promisedWords?.let { count -> p.frames.subList(index, p.frames.size).flatMap { it.words }.getOrNull(count - 1)?.endMs }
                        hold(if (end == null) left else x(end), right, verses, start = false)
                    }
                }

                // The voice
                val sound = tracks[1]
                val soundLeft = x(duration).coerceAtLeast(-9f)
                val soundRight = x(begin).coerceAtMost(size.width + 9f)
                if (soundRight > soundLeft) {
                    drawRoundRect(scheme.secondaryContainer.copy(alpha = .5f), Offset(soundLeft, sound.top), Size(soundRight - soundLeft, sound.height), corner)
                    val measured = wave
                    val spoken = p.frames.getOrNull(vm.previewIndex)
                    if (measured == null || waveKey == null) label(if (!p.includeRecitation) say(R.string.no_recitation) else if (waveKey == null) say(R.string.wave_recitation_shows_once_ready) else say(R.string.measuring_wave), soundLeft, soundRight, sound, scheme.onSurfaceVariant)
                    else {
                        val pitch = 3.dp.toPx()
                        val step = pitch / perMs
                        var at = (from / step).toLong()
                        while (at * step <= until) {
                            val start = (at * step).toLong()
                            measured.peak(start, (start + step).toLong())?.let { peak ->
                                val half = (sound.height * .43f * peak).coerceAtLeast(.8.dp.toPx())
                                val inFrame = spoken != null && start in spoken.startMs until spoken.endMs
                                drawLine(if (inFrame) accent else accent.copy(alpha = .42f), Offset(x(start), sound.top + sound.height / 2 - half), Offset(x(start), sound.top + sound.height / 2 + half), 1.9.dp.toPx(), StrokeCap.Round)
                            }
                            at++
                        }
                    }
                    // How strong the voice is made at each moment, over the wave itself.
                    if (strength.tone.let { tone -> tone.fadeInMs > 0 || tone.fadeOutMs > 0 || tone.verses.any { it.value != 0f } }) {
                        val path = Path()
                        var at = from
                        while (at <= until + 60) {
                            val y = sound.bottom - sound.height * (strength.strength.at(at) * .5f).coerceIn(0f, 1f)
                            if (at == from) path.moveTo(x(at), y) else path.lineTo(x(at), y)
                            at += (4.dp.toPx() / perMs).toLong().coerceAtLeast(20)
                        }
                        drawPath(path, gold.copy(alpha = .8f), style = Stroke(1.4.dp.toPx()))
                    }
                    if (clip == Clip.SOUND) drawRoundRect(gold, Offset(soundLeft, sound.top), Size(soundRight - soundLeft, sound.height), corner, style = Stroke(2.dp.toPx()))
                }

                // The other sounds, each with its strength as a line
                sounds.forEachIndexed { index, one ->
                    val track = tracks[2 + index]
                    val end = one.endIn(duration)
                    val right = x(one.startMs).coerceAtMost(size.width + 20.dp.toPx())
                    val left = x(end).coerceAtLeast(-20.dp.toPx())
                    if (right <= left) return@forEachIndexed
                    val shown = if (one.muted || one.needsRelink) .4f else 1f
                    drawRoundRect(scheme.secondaryContainer.copy(alpha = .75f * shown), Offset(left, track.top), Size(right - left, track.height), corner)
                    if (!one.muted) clipRect(left, track.top, right, track.bottom) {
                        val curve = curves.getValue(one.id)
                        val path = Path()
                        val first = maxOf(from, one.startMs)
                        val last = minOf(until, end)
                        var at = first
                        while (at <= last) {
                            val y = track.bottom - 3.dp.toPx() - (track.height - 6.dp.toPx()) * curve.at(at)
                            if (at == first) path.moveTo(x(at), y) else path.lineTo(x(at), y)
                            at += (3.dp.toPx() / perMs).toLong().coerceAtLeast(20)
                        }
                        drawPath(path, accent.copy(alpha = .75f), style = Stroke(1.4.dp.toPx()))
                        // Where it begins again.
                        if (one.loops) { var again = one.startMs + one.partMs; while (again < last) { if (again > first) drawLine(accent.copy(alpha = .5f), Offset(x(again), track.top + 6.dp.toPx()), Offset(x(again), track.bottom - 6.dp.toPx()), 1.dp.toPx()); again += one.partMs } }
                    }
                    label(if (one.needsRelink) say(R.string.needs_linking, one.name) else one.name, left, right, track, scheme.onSecondaryContainer.copy(alpha = shown))
                    if (clip == track.key) hold(left, right, track)
                }

                // What is pinned beside the verses
                pins.forEachIndexed { index, parts ->
                    val track = tracks[2 + sounds.size + index]
                    val span = p.pinnedSpan(parts)
                    val right = x(span.first).coerceAtMost(size.width + 20.dp.toPx())
                    val left = x(span.last).coerceAtLeast(-20.dp.toPx())
                    if (right <= left) return@forEachIndexed
                    drawRoundRect(scheme.surfaceContainerHighest, Offset(left, track.top), Size(right - left, track.height), corner)
                    label(parts.joinToString(" · ") { scenePartName(it) }, left, right, track, scheme.onSurface)
                    if (clip == track.key) hold(left, right, track)
                }

                // Layers, the front one first
                layers.forEachIndexed { index, media ->
                    val track = tracks[2 + sounds.size + pins.size + index]
                    val right = x(media.startMs.coerceAtLeast(begin)).coerceAtMost(size.width + 20.dp.toPx())
                    val left = x(media.effectiveEnd(p)).coerceAtLeast(-20.dp.toPx())
                    if (right > left) {
                        val strength = if (media.visible) 1f else .4f
                        drawRoundRect(scheme.tertiaryContainer.copy(alpha = strength), Offset(left, track.top), Size(right - left, track.height), corner)
                        label(if (media.needsRelink) say(R.string.needs_linking, media.name) else media.name, left, right, track, scheme.onTertiaryContainer.copy(alpha = strength))
                        media.keys.forEach { key ->
                            val at = Offset(x(media.startMs + key.atMs), track.bottom - 7.dp.toPx())
                            if (at.x in left..right) drawPath(Path().apply { val half = 4.5.dp.toPx(); moveTo(at.x, at.y - half); lineTo(at.x + half, at.y); lineTo(at.x, at.y + half); lineTo(at.x - half, at.y); close() }, if (abs(media.startMs + key.atMs - now) <= LayerKey.NEAR_MS) gold else scheme.onTertiaryContainer)
                        }
                        if (clip == media.id) hold(left, right, track)
                    }
                }

                // The background
                val ground = tracks.last()
                if (soundRight > soundLeft) {
                    val scene = Backdrop.of(p)
                    val tone = if (scene != null || p.backgroundImageUri != null || p.backgroundVideoUri != null) scheme.surfaceContainerHigh else Color(p.background.toInt())
                    drawRoundRect(tone, Offset(soundLeft, ground.top), Size(soundRight - soundLeft, ground.height), corner)
                    drawRoundRect(if (clip == Clip.BACKGROUND) gold else scheme.outline.copy(alpha = .5f), Offset(soundLeft, ground.top), Size(soundRight - soundLeft, ground.height), corner, style = Stroke(if (clip == Clip.BACKGROUND) 2.dp.toPx() else 1.dp.toPx()))
                    val light = tone.red * .3f + tone.green * .6f + tone.blue * .1f > .55f
                    label(when {
                        p.backgroundNeedsRelink -> say(R.string.link_background_again)
                        p.backgroundVideoUri != null -> say(R.string.background_video)
                        p.backgroundImageUri != null -> say(R.string.background_picture)
                        scene != null -> say(R.string.scene, scene.label)
                        else -> say(R.string.background_colour)
                    }, soundLeft, soundRight, ground, if (light) Color(0xFF14201C) else Color(0xFFF1EFE6))
                }

                // Playhead
                drawLine(scheme.onSurface, Offset(centre, 4.dp.toPx()), Offset(centre, size.height), 1.8.dp.toPx())
                drawPath(Path().apply {
                    moveTo(centre - 6.dp.toPx(), 0f); lineTo(centre + 6.dp.toPx(), 0f); lineTo(centre + 6.dp.toPx(), 7.dp.toPx())
                    lineTo(centre, 14.dp.toPx()); lineTo(centre - 6.dp.toPx(), 7.dp.toPx()); close()
                }, scheme.onSurface)
            }
            Column(Modifier.align(Alignment.TopStart).width(40.dp).background(scheme.surfaceContainerLowest.copy(alpha = .9f))) {
                tracks.forEachIndexed { index, track ->
                    val gap = with(density) { (track.top - (tracks.getOrNull(index - 1)?.bottom ?: 0f)).toDp() }
                    Spacer(Modifier.height(gap))
                    val media = layers.firstOrNull { it.id == track.key }
                    TrackHead(when (track.key) { Clip.VERSE -> say(R.string.verse_track); Clip.SOUND -> say(R.string.recitation_track); Clip.BACKGROUND -> say(R.string.background_track); else -> if (Clip.partsOf(track.key) != null) say(R.string.pinned_track) else if (Clip.besideOf(track.key) != null) say(R.string.other_sounds) else say(R.string.layer, media?.name.orEmpty()) },
                        when (track.key) { Clip.VERSE -> Icons.Outlined.TextFields; Clip.SOUND -> Icons.Outlined.GraphicEq; Clip.BACKGROUND -> Icons.Outlined.Wallpaper; else -> if (Clip.partsOf(track.key) != null) Icons.Outlined.PushPin else if (Clip.besideOf(track.key) != null) Icons.Outlined.Audiotrack else if (media?.words != null) Icons.Outlined.Title else if (media?.kind == "video") Icons.Outlined.Movie else Icons.Outlined.Image },
                        clip == track.key, Modifier.height(with(density) { track.height.toDp() }).testTag("track-${if (Clip.partsOf(track.key) != null) "pinned" else if (Clip.besideOf(track.key) != null) "beside" else if (media == null) track.key else "layer"}")) {
                        if (media != null || track.key == Clip.VERSE) vm.selectSceneLayer(track.key)
                        Clip.besideOf(track.key)?.let { vm.heldTrack = it }
                        onClip(if (clip == track.key) null else track.key)
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomEnd)) {
            IconButton({ scale = (scale / 1.5f).coerceAtLeast(18f) }, Modifier.testTag("timeline-zoom-out"), enabled = scale > 18f) { Icon(Icons.Outlined.ZoomOut, say(R.string.zoom_out), Modifier.size(20.dp), tint = Muted) }
            IconButton({ scale = (scale * 1.5f).coerceAtMost(420f) }, Modifier.testTag("timeline-zoom-in"), enabled = scale < 420f) { Icon(Icons.Outlined.ZoomIn, say(R.string.zoom_in), Modifier.size(20.dp), tint = Muted) }
        }
    }
}

/** Layers in the order they cover each other, the nearest first. */
internal fun StudioProject.resolvedLayers(): List<StudioMedia> = mediaLayers.associateBy { it.id }.let { byId ->
    (layerOrder.filter { it in byId } + mediaLayers.map { it.id }).distinct().reversed().mapNotNull(byId::get)
}

@Composable
private fun TrackHead(name: String, icon: ImageVector, held: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint by animateColorAsState(if (held) Gold else Muted, label = "track")
    Box(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = name; selected = held }, contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(19.dp), tint = tint)
    }
}

private fun DrawScope.ruler(from: Long, until: Long, now: Long, perMs: Float, scale: Float, measure: (String) -> TextLayoutResult, line: Color) {
    val every = when { scale < 28f -> 10_000L; scale < 60f -> 5_000L; scale < 180f -> 2_000L; else -> 1_000L }
    val small = every / if (every == 2_000L) 4 else 5
    var tick = from / small * small
    while (tick <= until) {
        val at = size.width / 2 - (tick - now) * perMs
        val large = tick % every == 0L
        drawLine(line.copy(alpha = if (large) .9f else .45f), Offset(at, (if (large) 12 else 15).dp.toPx()), Offset(at, 19.dp.toPx()), 1.dp.toPx())
        if (large) measure("${tick / 60_000}:${(tick / 1000 % 60).toString().padStart(2, '0')}").let { drawText(it, topLeft = Offset(at - it.size.width / 2f, -1f)) }
        tick += small
    }
}

/** Words ready to be drawn, whichever way their letters are made. */
private class Lettering(val width: Float, val height: Float, val draw: DrawScope.(Color, Offset) -> Unit)

/** Warsh in its own letters. As many whole words as the room allows: none is cut. */
private fun warshLettering(ink: WarshInk, text: String, em: Float, room: Int, paint: android.graphics.Paint): Lettering {
    val shown = ink.lines(text, em, room.toFloat()).first()
    val widths = shown.map { ink.width(it) * em }
    val width = widths.sum() + WORD_SPACE * em * (shown.size - 1)
    val height = (WarshInk.ASCENT + WarshInk.DESCENT) * em
    return Lettering(width, height) { color, at ->
        paint.color = color.toArgb()
        var right = at.x + width
        if (width <= room) drawIntoCanvas { canvas -> shown.forEachIndexed { index, word ->
            right -= widths[index]
            ink.draw(canvas.nativeCanvas, word, em, right, at.y + WarshInk.ASCENT * em, paint)
            right -= WORD_SPACE * em
        } }
    }
}

/** Each word stands at its own time once there is room for all of them; before that the frame shows its text as one line. */
private fun DrawScope.words(frame: StudioFrame, drawn: Pair<List<String>, String>, now: Long?, x: (Long) -> Float, left: Float, right: Float, track: Track, measure: (String, Int) -> Lettering, ink: Color, lit: Color, line: Color) {
    val room = (right - left).toInt()
    if (room < 18.dp.toPx()) return
    val cells = frame.words.map { word -> Triple(word, x(word.startMs), x(word.endMs)) }
    val texts = drawn.first.map { measure(it, 4_000) }
    // Words that were only timed together have no place of their own, and would lie on each other.
    if (!frame.words.map { it.startMs }.zipWithNext().any { (one, next) -> next <= one } && cells.indices.all { texts[it].width + 6.dp.toPx() <= cells[it].second - cells[it].third }) {
        cells.forEachIndexed { index, (word, start, end) ->
            val current = now != null && now >= word.startMs && now < (frame.words.getOrNull(index + 1)?.startMs ?: frame.endMs)
            if (current) drawRect(lit.copy(alpha = .18f), Offset(end, track.top), Size(start - end, track.height))
            if (index > 0) drawLine(line, Offset(start, track.top + track.height * .22f), Offset(start, track.top + track.height * .78f), 1.dp.toPx())
            texts[index].draw(this, if (current) lit else ink, Offset(end + (start - end - texts[index].width) / 2, track.top + (track.height - texts[index].height) / 2))
        }
    } else {
        val from = maxOf(left, 0f) + 7.dp.toPx()
        val to = minOf(right, size.width) - 9.dp.toPx()
        if (to - from < 20.dp.toPx()) return
        val text = measure(drawn.second, (to - from).toInt())
        text.draw(this, ink, Offset(to - text.width, track.top + (track.height - text.height) / 2))
        cells.drop(1).forEach { (_, start, _) -> drawLine(line, Offset(start, track.bottom - 6.dp.toPx()), Offset(start, track.bottom), 1.dp.toPx()) }
    }
}

/** The slopes at the ends of a frame are its fades, as long as they really last. */
private fun DrawScope.fades(p: StudioProject, frame: StudioFrame, left: Float, right: Float, track: Track, perMs: Float, shade: Color) {
    val effects = EffectsMath.forAyah(p, frame.words.first().ayahNumber)
    val opening = frame.words.first().wordIndex == 1
    val closing = frame.words.last().isVerseEnd
    val into = maxOf(effects.fadeInMs, if (effects.entrance == "none") 0 else effects.entranceDurationMs) * perMs
    if (opening && into > 2f) drawPath(Path().apply { moveTo(right, track.top); lineTo(right, track.bottom); lineTo((right - into).coerceAtLeast(left), track.top); close() }, shade.copy(alpha = .5f))
    val out = effects.fadeOutMs * perMs
    if (closing && out > 2f) drawPath(Path().apply { moveTo(left, track.top); lineTo(left, track.bottom); lineTo((left + out).coerceAtMost(right), track.top); close() }, shade.copy(alpha = .5f))
}
