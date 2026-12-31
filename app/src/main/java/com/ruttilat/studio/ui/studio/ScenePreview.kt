package com.ruttilat.studio.ui.studio

import com.ruttilat.studio.studio.SceneGrade
import com.ruttilat.studio.studio.SceneFinish
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ColorFilter
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.media.MediaMetadataRetriever
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.ruttilat.studio.R
import com.ruttilat.studio.data.*
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.told
import com.ruttilat.studio.studio.Backdrop
import com.ruttilat.studio.studio.EffectsMath
import com.ruttilat.studio.studio.LayerText
import com.ruttilat.studio.studio.ScenePart
import com.ruttilat.studio.studio.SceneAir
import com.ruttilat.studio.studio.SceneRenderer
import com.ruttilat.studio.studio.TextEffectPose
import com.ruttilat.studio.studio.VerseSheet
import com.ruttilat.studio.studio.decodeLocalBitmap
import com.ruttilat.studio.studio.partsUnderVerses
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.text
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/**
 * A movable scene: the audio clock remains owned by the ViewModel, never by a drawing view.
 * [time] is read where something is drawn from it, so a playing scene is drawn again without being composed again.
 */
@Composable
fun StudioScenePreview(p: StudioProject, frame: StudioFrame?, surahName: String, time: () -> Long, playing: Boolean,
    modifier: Modifier = Modifier, vm: RuttilatViewModel? = null, keepVisualsPlaying: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cache = remember(context.applicationContext) { ScenePreviewCache(context.applicationContext, scope) }
    val snapshot by cache.state.collectAsState()
    DisposableEffect(cache) { onDispose { cache.close() } }
    var gesturing by remember { mutableStateOf(false) }
    val next = remember(p.frames, frame) { frame?.let { p.frames.getOrNull(p.frames.indexOf(it) + 1) } }
    // While a finger moves the text the last drawing is only transformed, so it follows at screen rate.
    val at by rememberUpdatedState(time)
    val opening by remember(p) { derivedStateOf { p.preludeAt(at()) } }
    // The moment before the first word is empty in the film. A paused scene shows the verse that follows it, so a project never opens on nothing.
    val resting = vm != null && !playing && !vm.scrubbing
    val drawnFrom = remember(p, frame, opening, resting) { Snapshot.withoutReadObservation { if (resting && opening?.isEmpty() == true && frame != null) frame.startMs else time() } }
    SideEffect { if (!(gesturing && snapshot.canFollow(p))) cache.submit(PreviewRequest(p, frame, next, surahName, drawnFrom)) }
    val clock = rememberSmoothClock(time, playing)
    val haptic = LocalHapticFeedback.current
    var guideX by remember { mutableStateOf(false) }
    var guideY by remember { mutableStateOf(false) }
    val currentProject by rememberUpdatedState(p)
    val currentSnapshot by rememberUpdatedState(snapshot)
    val currentPlaying by rememberUpdatedState(playing)
    val currentVm by rememberUpdatedState(vm)
    val editing = vm != null && vm.previewEditing && !vm.televisionFullscreen
    val accent = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = p.shape.ratio
        val fittedWidth = if (constraints.hasBoundedHeight) minOf(maxWidth, maxHeight * ratio) else maxWidth
        val fittedHeight = fittedWidth / ratio
        val pixelWidth = with(density) { fittedWidth.roundToPx() }.coerceAtLeast(1)
        val pixelHeight = with(density) { fittedHeight.roundToPx() }.coerceAtLeast(1)
        val media = p.mediaLayers.associateBy { it.id }
        val mediaBounds by remember(p, snapshot.assets, pixelWidth, pixelHeight) { derivedStateOf {
            p.mediaLayers.mapNotNull { layer ->
                val info = snapshot.assets[layer.id]
                if (!layer.visible || layer.needsRelink || info == null || !layer.isOnScreen(p, info, at())) null
                else SceneRenderer.seenBounds(layer.placedAt(at()), info.width, info.height, pixelWidth, pixelHeight)
            }
        } }
        val currentMediaBounds by rememberUpdatedState(mediaBounds)
        val gestures = if (!editing) Modifier else Modifier.pointerInput(vm, p.id, editing) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val project = currentProject
                val candidates = currentSnapshot.boundsAt(at()).takeIf { currentSnapshot.projectId == project.id }.orEmpty() + currentMediaBounds
                val order = project.resolvedLayerOrder().withIndex().associate { it.value to it.index.toFloat() }.let { all -> all + besideIds.associateWith { (all["verse"] ?: 0f) + .5f } }
                val target = candidates.filter { bounds ->
                    (bounds.id != "verse" && bounds.id !in besideIds || project.textLayerVisible) &&
                        bounds.contains(down.position.x / size.width.coerceAtLeast(1), down.position.y / size.height.coerceAtLeast(1))
                }.maxByOrNull { order[it.id] ?: -1f }
                val owner = currentVm ?: return@awaitEachGesture
                if (currentPlaying) owner.stopPlayback()
                // In the choice of several a touch adds a thing, and a touch on one that is held already lets it go unless it is dragged.
                val wasHeld = target != null && owner.holdsSeveral && target.id in owner.held
                if (target != null && !wasHeld) owner.selectSceneLayer(target.id, target.ayah)
                val locked = if (target?.id == "verse" || target?.id in besideIds) project.textLayerLocked
                    else target?.id?.let { project.mediaLayers.firstOrNull { layer -> layer.id == it }?.locked } == true
                var started = false
                var accumulatedPan = Offset.Zero
                var accumulatedZoom = 1f
                var accumulatedTurn = 0f
                val origin = when {
                    target == null -> Offset.Zero
                    target.id == "verse" -> project.styleForAyah(owner.selectedEffectAyah).let { Offset(it.textX, it.textY) }
                    target.id in besideIds -> Offset((target.left + target.right) / 2 - .5f, (target.top + target.bottom) / 2 - .5f)
                    else -> project.mediaLayers.firstOrNull { it.id == target.id }?.placedAt(at())?.let { Offset(it.x, it.y) } ?: Offset.Zero
                }
                var placed = origin
                // The scene centre pulls gently, and a finger that keeps moving leaves it at once.
                fun follow(zoom: Float, turn: Float = 0f) {
                    val raw = origin + Offset(accumulatedPan.x / size.width.coerceAtLeast(1), accumulatedPan.y / size.height.coerceAtLeast(1))
                    val snapX = abs(raw.x) < .018f
                    val snapY = abs(raw.y) < .012f
                    if (snapX && !guideX || snapY && !guideY) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    guideX = snapX
                    guideY = snapY
                    val wanted = Offset(if (snapX) 0f else raw.x, if (snapY) 0f else raw.y)
                    owner.transformPreview(wanted.x - placed.x, wanted.y - placed.y, zoom, turn)
                    placed = wanted
                }
                try {
                    var held = false
                    do {
                        // A finger that stays on a thing begins the choice of several with it.
                        val event = if (started || held || target == null || locked || owner.holdsSeveral) awaitPointerEvent() else withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitPointerEvent() }
                        if (event == null) { held = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress); owner.holdSeveral(true); continue }
                        val pan = event.calculatePan()
                        val zoom = event.calculateZoom()
                        val turn = event.calculateRotation()
                        accumulatedTurn += turn
                        accumulatedPan += pan
                        accumulatedZoom *= zoom
                        val zoomMotion = abs(1f - accumulatedZoom) * event.calculateCentroidSize(useCurrent = false)
                        if (!started && target != null && !locked &&
                            (accumulatedPan.getDistance() > viewConfiguration.touchSlop || zoomMotion > viewConfiguration.touchSlop)) {
                            owner.beginPreviewTransform(target.id, target.ayah)
                            started = true
                            gesturing = owner.held == setOf("verse")
                            follow(accumulatedZoom)
                            accumulatedTurn = 0f
                        } else if (started) {
                            // Two fingers turn a layer once they clearly mean to.
                            val turning = abs(accumulatedTurn) > TURN_SLOP
                            follow(zoom, if (turning) turn else 0f)
                        }
                        if (started) event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } while (currentEvent.changes.any { it.pressed })
                } finally {
                    gesturing = false
                    guideX = false
                    guideY = false
                    if (started) owner.endPreviewTransform() else if (wasHeld && target != null) owner.letGoOf(target.id)
                }
            }
        }
        Box(Modifier.size(fittedWidth, fittedHeight).clipToBounds().background(Color(p.background.toInt()))
            .then(if (vm == null) Modifier else Modifier.border(1.dp, Color.Black)).then(gestures).testTag("editable-scene-canvas"),
            // The film has no reading direction: every layer is measured from its physical left edge, as in the exported file.
            contentAlignment = AbsoluteAlignment.TopLeft) {
            val filmLength = remember(p.frames, p.leadInMs, p.tailOutMs) { p.durationMs() }
            val scene = Backdrop.of(p)
            Box(Modifier.fillMaxSize().graphicsLayer {
                val camera = Backdrop.camera(p, clock.value, filmLength)
                scaleX = camera.scale
                scaleY = camera.scale
                translationX = camera.x * size.width
                translationY = camera.y * size.height
            }) {
                if (scene != null) SceneBackdrop(scene, p.shape, Modifier.fillMaxSize(), p.backgroundSettings)
                else if (!p.backgroundNeedsRelink) SceneBackground(p, time, playing || keepVisualsPlaying, muted = keepVisualsPlaying)
            }
            if (p.backgroundSettings.dim > 0f) Spacer(Modifier.fillMaxSize().background(Color.Black.copy(alpha = p.backgroundSettings.dim)))
            if (scene != null && p.backgroundSettings.moving) Spacer(Modifier.fillMaxSize().drawBehind {
                drawIntoCanvas { scene.drawLight(it.nativeCanvas, size.width.roundToInt(), size.height.roundToInt(), clock.value) }
            })
            SceneAir.of(p)?.let { air -> Spacer(Modifier.fillMaxSize().drawBehind {
                drawIntoCanvas { air.draw(it.nativeCanvas, size.width.roundToInt(), size.height.roundToInt(), if (air.still) 0 else clock.value) }
            }) }
            remember(p.backgroundSettings) { SceneFinish.of(p) }?.let { finish -> Spacer(Modifier.fillMaxSize().drawBehind {
                drawIntoCanvas { finish.draw(it.nativeCanvas, size.width.roundToInt(), size.height.roundToInt(), if (finish.still) 0 else clock.value) }
            }) }
            p.resolvedLayerOrder().forEachIndexed { index, id ->
                key(p.id, id) {
                    if (id == "verse") {
                        if (p.textLayerVisible) {
                            val live by rememberUpdatedState(p)
                            val shown by rememberUpdatedState(snapshot)
                            val moving by rememberUpdatedState(playing || vm?.scrubbing == true || vm == null)
                            val sheet = snapshot.verses?.sheet
                            // A paused scene shows its settled text: what is being edited is never caught halfway through its entrance.
                            val state by remember(sheet) { derivedStateOf { sheet?.let { if (moving) it.stateAt(clock.value) else it.settledAt(clock.value) } } }
                            val beside = snapshot.verses?.beside
                            val besideState by remember(beside) { derivedStateOf { beside?.let { if (moving) it.stateAt(clock.value) else it.settledAt(clock.value) } } }
                            Spacer(Modifier.fillMaxSize().zIndex(index + 1f).semantics { contentDescription = frame?.words?.joinToString(" ") { word -> word.text }.orEmpty() }.graphicsLayer {
                                    val motion = shown.motion(live, clock.value.takeIf { moving }, size.minDimension)
                                    alpha = motion.alpha
                                    scaleX = motion.scale
                                    scaleY = motion.scale
                                    translationX = motion.x * size.width
                                    translationY = motion.y * size.height + motion.lift
                                }.drawWithContent {
                                    val drawn = shown.verses
                                    val now = state
                                    if (drawn?.sheet != null && now != null) drawIntoCanvas { canvas ->
                                        val (sheetWidth, sheetHeight) = SceneRenderer.previewDimensions(live)
                                        canvas.save()
                                        canvas.scale(size.width / sheetWidth, size.height / sheetHeight)
                                        drawn.sheet.draw(canvas.nativeCanvas, now, sheetWidth, sheetHeight)
                                        canvas.restore()
                                    } else if (drawn != null) drawImage(drawn.image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                                })
                            // What stands still, or has a place of its own, takes no part in the entrance and the exit. Under the verses it still moves with them.
                            if (beside != null) Spacer(Modifier.fillMaxSize().zIndex(index + 1.5f).drawBehind {
                                val drawn = shown.verses ?: return@drawBehind
                                val now = besideState.takeIf { drawn.key.prelude == null }
                                val standing = (if (now == null) drawn.beside?.standingAt(clock.value) else now.standing).orEmpty()
                                val (sheetWidth, sheetHeight) = SceneRenderer.previewDimensions(live)
                                val motion = shown.motion(live, null, size.minDimension)
                                drawIntoCanvas { canvas ->
                                    canvas.save()
                                    canvas.scale(size.width / sheetWidth, size.height / sheetHeight)
                                    drawn.beside?.drawBeside(canvas.nativeCanvas, now, under = false, standing = standing)
                                    canvas.translate(motion.x * sheetWidth + sheetWidth / 2f * (1 - motion.scale), motion.y * sheetHeight + sheetHeight / 2f * (1 - motion.scale))
                                    canvas.scale(motion.scale, motion.scale)
                                    drawn.beside?.drawBeside(canvas.nativeCanvas, now, apart = false, standing = standing)
                                    canvas.restore()
                                }
                            })
                        }
                    } else media[id]?.takeIf { it.visible && !it.needsRelink }?.let { layer ->
                        val info = snapshot.assets[id]
                        // The layer is laid once where it stands, and what moves is only this. A paused scene shows it in its place, never halfway in or out.
                        val moves = playing || vm?.scrubbing == true || vm == null
                        fun Modifier.moving(active: () -> Boolean) = graphicsLayer {
                            val now = if (moves) layer.seenAt(clock.value, p, filmLength) else layer.placedAt(at())
                            translationX = (now.x - layer.x) * fittedWidth.toPx()
                            translationY = (now.y - layer.y) * fittedHeight.toPx()
                            scaleX = now.scale / layer.scale
                            scaleY = now.scale / layer.scale
                            rotationZ = now.turn
                            alpha = if (active()) now.opacity else 0f
                            if (layer.corners > 0f && layer.words == null) { shape = RoundedCornerShape((layer.corners * 50).roundToInt()); clip = true }
                        }
                        if (layer.kind != "video") {
                            snapshot.images[id]?.let { picture ->
                                val bounds = SceneRenderer.mediaBounds(layer, info?.width ?: picture.width, info?.height ?: picture.height, pixelWidth, pixelHeight)
                                val active by remember(p, layer) { derivedStateOf { layer.isOnScreen(p, null, at()) } }
                                Image(picture, null, Modifier.absoluteOffset(x = fittedWidth * bounds.left, y = fittedHeight * bounds.top)
                                    .wrapContentSize(AbsoluteAlignment.TopLeft, unbounded = true)
                                    .size(fittedWidth * (bounds.right - bounds.left), fittedHeight * (bounds.bottom - bounds.top))
                                    .moving { active }.zIndex(index + 1f), contentScale = ContentScale.FillBounds)
                            }
                        } else if (info != null) {
                            val bounds = SceneRenderer.mediaBounds(layer, info.width, info.height, pixelWidth, pixelHeight)
                            val active by remember(p, layer, info) { derivedStateOf { layer.isOnScreen(p, info, at()) } }
                            SceneVideo(layer.uri, { (time() - layer.startMs).coerceAtLeast(0) }, (playing || keepVisualsPlaying) && active,
                                Modifier.absoluteOffset(x = fittedWidth * bounds.left, y = fittedHeight * bounds.top)
                                    .wrapContentSize(AbsoluteAlignment.TopLeft, unbounded = true)
                                    .size(fittedWidth * (bounds.right - bounds.left), fittedHeight * (bounds.bottom - bounds.top))
                                    .moving { active }.zIndex(index + 1f)) { cache.reportVideoError() }
                        }
                    }
                }
            }
            if (vm != null && vm.safeArea && !vm.televisionActive && p.shape == FrameShape.PORTRAIT) CoveredEdges(Modifier.fillMaxSize().zIndex(9_999f))
            if (guideX || guideY) Canvas(Modifier.fillMaxSize().zIndex(10_001f)) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
                if (guideX) drawLine(accent, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.5.dp.toPx(), pathEffect = dash)
                if (guideY) drawLine(accent, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx(), pathEffect = dash)
            }
            if (editing && !playing) {
                val selected = vm?.held.orEmpty().ifEmpty { setOf("verse") }
                fun written(id: String) = id == "verse" || id in besideIds
                val selectedLocked = selected.all { if (written(it)) p.textLayerLocked else media[it]?.locked == true }
                val standing = (snapshot.boundsAt(time()).takeIf { snapshot.projectId == p.id }.orEmpty() + mediaBounds).filter { it.id in selected && (!written(it.id) || p.textLayerVisible) }
                // What is edited together is framed together. One verse has a frame of its own only while it is edited alone.
                val outlined = standing.groupBy { it.id }.flatMap { (id, all) -> if (id != "verse" && id != SceneParts.TRANSLATION || vm?.editsAllVerses != false) listOf(all.reduce(SceneElementBounds::union)) else all.filter { it.ayah == null || it.ayah == vm.selectedEffectAyah } }
                Canvas(Modifier.fillMaxSize().zIndex(10_000f).testTag("scene-selection-outline").semantics {
                    stateDescription = if (selectedLocked) say(R.string.layer_locked_place) else say(R.string.layer_can_moved)
                }) {
                    val moved = snapshot.motion(p, null, size.minDimension)
                    val under = p.partsUnderVerses()
                    outlined.forEach { bounds ->
                        val follow = if (bounds.id == "verse" || bounds.id in under) moved else SceneMotion()
                        fun x(value: Float) = ((.5f + (value - .5f) * follow.scale + follow.x) * size.width).coerceIn(0f, size.width)
                        fun y(value: Float) = ((.5f + (value - .5f) * follow.scale + follow.y) * size.height).coerceIn(0f, size.height)
                        val left = x(bounds.left)
                        val top = y(bounds.top)
                        val right = x(bounds.right)
                        val bottom = y(bounds.bottom)
                        drawRect(accent, Offset(left, top), Size((right - left).coerceAtLeast(0f), (bottom - top).coerceAtLeast(0f)),
                            style = Stroke(2.dp.toPx(), pathEffect = if (selectedLocked) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null))
                        if (!selectedLocked) listOf(Offset(left, top), Offset(right, top), Offset(left, bottom), Offset(right, bottom)).forEach { drawCircle(accent, 4.dp.toPx(), it) }
                    }
                }
            }
            val error = snapshot.error ?: if (p.backgroundNeedsRelink) say(R.string.link_background_file_again_from_background) else null
            error?.let { Text(it, Modifier.align(Alignment.BottomCenter).background(Color(0xE64A2626)).padding(8.dp).zIndex(20_000f),
                color = Color.White, style = MaterialTheme.typography.bodySmall) }
            if (p.textLayerVisible && p.sound == null && (frame == null || snapshot.projectId != p.id)) Text(if (frame == null) say(R.string.verses_show_here_once_their_text) else say(R.string.preparing_preview), Modifier.align(Alignment.Center).padding(horizontal = 20.dp).zIndex(20_000f),
                color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    }
}

/** Where the buttons and the caption of the applications of short videos lie over a video, about as far as they reach. Never a part of the video. */
@Composable
private fun CoveredEdges(modifier: Modifier) = Box(modifier.testTag("covered-edges")) {
    Canvas(Modifier.fillMaxSize()) {
        val inside = androidx.compose.ui.geometry.Rect(size.width * COVERED_SIDE, size.height * COVERED_TOP, size.width * (1 - COVERED_SIDE), size.height * (1 - COVERED_BOTTOM))
        val shade = Color.Black.copy(alpha = .38f)
        drawRect(shade, Offset.Zero, Size(size.width, inside.top))
        drawRect(shade, Offset(0f, inside.bottom), Size(size.width, size.height - inside.bottom))
        drawRect(shade, Offset(0f, inside.top), Size(inside.left, inside.height))
        drawRect(shade, Offset(inside.right, inside.top), Size(size.width - inside.right, inside.height))
        drawRect(Color.White.copy(alpha = .7f), inside.topLeft, inside.size, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
    }
}
private const val COVERED_TOP = .14f
private const val COVERED_BOTTOM = .35f
private const val COVERED_SIDE = .06f

private const val TURN_SLOP = 9f

/** The still part is drawn once at a size that looks the same on any phone, then only scaled. */
@Composable
internal fun SceneBackdrop(scene: Backdrop, shape: FrameShape, modifier: Modifier = Modifier, settings: BackgroundSettings = BackgroundSettings()) {
    val picture by produceState<ImageBitmap?>(null, scene, shape) {
        value = withContext(Dispatchers.Default) { (if (shape.tall >= shape.wide) scene.picture(540, 540 * shape.tall / shape.wide) else scene.picture(540 * shape.wide / shape.tall, 540)).asImageBitmap() }
    }
    val colours = remember(settings.light, settings.contrast, settings.colour, settings.warmth) { if (settings.graded) ColorFilter.colorMatrix(ColorMatrix(SceneGrade.matrix(settings))) else null }
    picture?.let { Image(it, null, modifier, contentScale = ContentScale.FillBounds, colorFilter = colours) }
}

/** The player reports its position in steps. Between two reports the preview advances with the display clock. */
@Composable
internal fun rememberSmoothClock(time: () -> Long, playing: Boolean): State<Long> {
    val reported by rememberUpdatedState(time)
    val moving by rememberUpdatedState(playing)
    val clock = remember { mutableLongStateOf(0L) }
    if (playing) LaunchedEffect(Unit) {
        snapshotFlow { reported() }.collectLatest { from ->
            val start = withInfiniteAnimationFrameMillis { it }
            clock.longValue = maxOf(from, clock.longValue.takeIf { it - from in 0..MAX_AHEAD_MS } ?: from)
            // A player that has stopped reporting, while it buffers for example, leaves the scene still.
            var passed = 0L
            while (passed < MAX_AHEAD_MS) withInfiniteAnimationFrameMillis { now ->
                passed = now - start
                clock.longValue = maxOf(clock.longValue, from + passed.coerceAtMost(MAX_AHEAD_MS))
            }
        }
    }
    return remember { derivedStateOf { reported().let { now -> if (moving) clock.longValue.takeIf { it - now in 0..MAX_AHEAD_MS } ?: now else now } } }
}

private const val MAX_AHEAD_MS = 80L

private fun StudioMedia.isOnScreen(project: StudioProject, info: PreviewAsset?, now: Long): Boolean =
    now >= startMs && now < effectiveEnd(project) && (kind != "video" || info == null || now - startMs < info.durationMs)

/** Only a film behind the words follows the clock; a picture or a colour is composed once. */
@Composable
private fun SceneBackground(project: StudioProject, time: () -> Long, playing: Boolean, muted: Boolean) {
    BackgroundPreview(project, if (project.backgroundVideoUri != null) time() else 0L, playing, Modifier.fillMaxSize(), muteForPausedRecitation = muted)
}

/** Lines that have a place of their own beside the verses, and are moved by themselves. */
internal val besideIds = setOf("reciter") + SceneParts.placed

/** Offsets are fractions of the scene; [lift] is already in view pixels. */
private data class SceneMotion(val alpha: Float = 1f, val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f, val lift: Float = 0f)
private data class PreviewRequest(val project: StudioProject, val frame: StudioFrame?, val next: StudioFrame?, val surah: String, val timeMs: Long)
private data class PreviewAsset(val width: Int, val height: Int, val durationMs: Long = Long.MAX_VALUE)
/** [sheet] is present when the words change inside the frame: it is then drawn straight from the display clock instead of [bitmap]. */
private class RenderedVerses(val key: TextRenderKey, val bitmap: Bitmap, val bounds: List<SceneElementBounds>, val frame: StudioFrame?, val error: String?, val sheet: VerseSheet? = null,
    /** What stands still or apart from the verses, drawn from the display clock beside either of them. */
    val beside: VerseSheet? = null) {
    val image = bitmap.asImageBitmap()
}
private data class Placement(val x: Float, val y: Float, val scale: Float)

private data class PreviewSnapshot(val generation: Long = 0, val projectId: String = "", val verses: RenderedVerses? = null,
    val images: Map<String, ImageBitmap> = emptyMap(), val assets: Map<String, PreviewAsset> = emptyMap(), val error: String? = null) {
    /** Verses that take turns in one place are touched only while they are shown. */
    fun boundsAt(timeMs: Long): List<SceneElementBounds> = verses?.bounds.orEmpty().let { all ->
        verses?.sheet?.ayahsAt(timeMs)?.let { shown -> all.filter { it.ayah == null || it.ayah in shown } } ?: all
    }

    /** True while every verse of the drawn frame moves together, so one transform describes the edit exactly. */
    fun canFollow(project: StudioProject): Boolean = projectId == project.id && verses?.key?.placement != null && verses.frame?.placement(project) != null

    /** Moves the finished drawing the way [SceneRenderer] would have drawn it: placement first, then the entrance pose. */
    fun motion(project: StudioProject, timeMs: Long?, shortEdge: Float): SceneMotion {
        val drawn = verses ?: return SceneMotion()
        val frame = drawn.frame ?: return SceneMotion()
        if (projectId != project.id) return SceneMotion()
        val now = frame.placement(project)
        val base = drawn.key.placement
        val k = if (now != null && base != null) now.scale / base.scale else 1f
        val from = base ?: Placement(0f, 0f, 1f)
        val to = if (now != null && base != null) now else from
        val pose = if (timeMs == null || drawn.sheet != null) TextEffectPose() else if (drawn.key.prelude != null) TextEffectPose(EffectsMath.preludeAlpha(project, timeMs)) else {
            val ayah = frame.words.firstOrNull()?.ayahNumber ?: EffectsMath.NO_VERSE
            val verse = EffectsMath.interval(project, frame, ayah)
            EffectsMath.pose(EffectsMath.forAyah(project, ayah), verse, timeMs, shortEdge * .065f, EffectsMath.part(project, frame, ayah, verse))
        }
        val scale = pose.scale * k
        return SceneMotion(pose.alpha, scale, to.x - scale * from.x, to.y - scale * from.y, to.scale * pose.offsetY)
    }
}

private fun StudioFrame.placement(project: StudioProject): Placement? =
    words.map { it.ayahNumber }.distinct().ifEmpty { listOf(EffectsMath.NO_VERSE) }.map { project.styleForAyah(it).let { style -> Placement(style.textX, style.textY, style.textScale) } }.distinct().singleOrNull()
private class IdentityKey(private val value: Any) {
    override fun equals(other: Any?): Boolean = other is IdentityKey && other.value === value
    override fun hashCode(): Int = System.identityHashCode(value)
}
private data class TextRenderKey(val projectId: String, val frame: StudioFrame?, val surah: String, val resolution: Int, val shape: FrameShape,
    val style: VerseStyle, val styles: IdentityKey, val effects: TextEffects, val overrides: IdentityKey,
    val annotations: IdentityKey, val meanings: IdentityKey, val sourceFrames: IdentityKey, val sourcePages: IdentityKey, val metadata: MetadataDisplay,
    val reciter: String, val visible: Boolean, val prelude: String?, val placement: Placement?)
private data class AssetSpec(val id: String, val uri: String, val kind: String, val resolution: Int, val words: LayerWords?, val shape: FrameShape?, val sharpness: Float)

/**
 * One worker draws text at the exact scene math used by the export. A finished drawing is kept and only moved, scaled or faded by
 * the display, so playback and dragging run at screen rate. The following frame is drawn ahead while the worker is idle.
 */
private class ScenePreviewCache(private val context: Context, scope: CoroutineScope) {
    private val requests = Channel<PreviewRequest>(Channel.CONFLATED)
    private val mutableState = MutableStateFlow(PreviewSnapshot())
    val state = mutableState.asStateFlow()
    private var pictures = emptyMap<String, ImageBitmap>()
    private var assetSpecs = emptyList<AssetSpec>()
    private var assetInfo = emptyMap<String, PreviewAsset>()
    @Volatile private var assetError: String? = null
    private val drawn = ArrayDeque<RenderedVerses>()
    private var generation = 0L
    private var closed = false
    private val job = scope.launch(Dispatchers.Default.limitedParallelism(1)) {
        for (first in requests) {
            var request = first
            while (true) {
                ensureActive()
                process(request)
                request = requests.tryReceive().getOrNull() ?: break
            }
            // Idle: prepare what the playhead reaches next, then wait. Nothing here registers perpetual frame callbacks.
            request.next?.let { next -> prepare(request.copy(frame = next, timeMs = next.startMs)) }
        }
    }

    fun submit(request: PreviewRequest) { if (!closed) requests.trySend(request) }
    fun close() { closed = true; requests.close(); job.cancel() }
    fun reportVideoError() {
        assetError = say(R.string.one_video_layers_could_not_played)
        mutableState.value = mutableState.value.copy(error = assetError)
    }

    private fun key(request: PreviewRequest): TextRenderKey {
        val p = request.project
        val frame = request.frame
        return TextRenderKey(p.id, frame, request.surah, p.previewResolution, p.shape, p.defaultVerseStyle(), IdentityKey(p.verseStyles),
            p.textEffects, IdentityKey(p.verseEffects), IdentityKey(p.verseAnnotations), IdentityKey(p.meaningTiming), IdentityKey(p.frames), IdentityKey(p.sourceAudioPages),
            p.metadataDisplay, p.reciterDisplayName, p.textLayerVisible, p.preludeAt(request.timeMs), frame?.placement(p))
    }

    private fun prepare(request: PreviewRequest): RenderedVerses {
        val key = key(request)
        drawn.firstOrNull { it.key == key }?.let { return it }
        val p = request.project
        val frame = request.frame
        val (width, height) = SceneRenderer.previewDimensions(p)
        // Bitmaps are immutable once published, and memory is returned by the collector after the last draw.
        var bounds = emptyList<SceneElementBounds>()
        var error: String? = null
        var bitmap = createBitmap(1, 1)
        var sheet: VerseSheet? = null
        var beside: VerseSheet? = null
        try {
            val scene = p.copy(exportResolution = p.previewResolution)
            if (frame != null && p.textLayerVisible && key.prelude == null && EffectsMath.needsClock(p, frame)) {
                val found = mutableListOf<SceneElementBounds>()
                val made = SceneRenderer.layOut(context, scene, request.surah, frame)
                // Nothing is painted on this one-pixel canvas; it only reports where the lines will stand.
                made.measure(AndroidCanvas(bitmap), width, height) { id, ayah, rect -> found += SceneElementBounds(id, ayah.takeIf { id == "verse" || id == SceneParts.TRANSLATION }, rect.left, rect.top, rect.right, rect.bottom) }
                bounds = found.groupBy { it.id to it.ayah }.values.map { it.reduce(SceneElementBounds::union) }
                sheet = made
            } else {
            val canvasBitmap = createBitmap(width, height)
            if (frame != null && p.textLayerVisible) SceneRenderer.drawFrame(AndroidCanvas(canvasBitmap), context, scene, request.surah, frame,
                width, height, transparent = true, timeMs = request.timeMs.takeIf { key.prelude != null }, onBounds = { bounds = it }, part = ScenePart.VERSES)
            canvasBitmap.prepareToDraw()
            bitmap = canvasBitmap
            }
            if (frame != null && p.textLayerVisible && VerseSheet.hasBeside(p)) {
                beside = sheet ?: SceneRenderer.layOut(context, scene, request.surah, frame)
                bounds = bounds + checkNotNull(beside).apartBounds().map { (id, rect) -> SceneElementBounds(id, null, rect.left, rect.top, rect.right, rect.bottom) }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Throwable) {
            error = if (failure is OutOfMemoryError) say(R.string.device_has_too_little_memory_preview) else failure.told() ?: say(R.string.text_could_not_prepared_preview)
        }
        runCatching { (sheet ?: beside)?.warm() }
        return RenderedVerses(key, bitmap, bounds, frame, error, sheet, beside).also {
            drawn.addFirst(it)
            while (drawn.size > 4) drawn.removeLast()
        }
    }

    private fun process(request: PreviewRequest) {
        val p = request.project
        val specs = p.mediaLayers.filter { it.visible && !it.needsRelink }.map { AssetSpec(it.id, it.uri, it.kind, p.previewResolution, it.words, if (it.words == null) null else p.shape, if (it.words == null) 1f else LayerText.sharpness(it)) }
        if (specs != assetSpecs) loadAssets(p, specs)
        val verses = prepare(request)
        val current = mutableState.value
        if (current.verses === verses && current.assets === assetInfo && current.projectId == p.id) return
        mutableState.value = PreviewSnapshot(++generation, p.id, verses, pictures, assetInfo, assetError ?: verses.error)
    }

    private fun loadAssets(p: StudioProject, specs: List<AssetSpec>) {
        val kept = assetSpecs.filter { it in specs }.mapTo(hashSetOf()) { it.id }
        val info = mutableMapOf<String, PreviewAsset>()
        val images = mutableMapOf<String, ImageBitmap>()
        assetError = null
        specs.forEach { spec ->
            try {
                if (spec.words != null) {
                    val (width, height) = SceneRenderer.previewDimensions(p)
                    val made = LayerText.picture(context, spec.words, width, height, spec.sharpness)
                    images[spec.id] = made.bitmap.asImageBitmap()
                    info[spec.id] = PreviewAsset(made.wide, made.tall)
                } else if (spec.kind == "image") {
                    val picture = pictures[spec.id]?.takeIf { spec.id in kept }
                        ?: decodeLocalBitmap(context, spec.uri.toUri(), (spec.resolution * 16f / 9f).roundToInt()).asImageBitmap()
                    images[spec.id] = picture
                    info[spec.id] = PreviewAsset(picture.width, picture.height)
                } else {
                    val reader = MediaMetadataRetriever()
                    try {
                        reader.setDataSource(context, spec.uri.toUri())
                        val width = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: error("width")
                        val height = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: error("height")
                        val rotation = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: error("duration")
                        check(width > 0 && height > 0 && duration > 0)
                        info[spec.id] = if (rotation % 180 == 0) PreviewAsset(width, height, duration) else PreviewAsset(height, width, duration)
                    } finally { reader.release() }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (failure: Throwable) { assetError = if (failure is OutOfMemoryError) say(R.string.device_has_too_little_memory_these)
                else say(R.string.one_layers_could_not_opened_link) }
        }
        assetSpecs = specs
        assetInfo = info
        pictures = images
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun SceneVideo(uri: String, position: () -> Long, playing: Boolean, modifier: Modifier, onError: () -> Unit) {
    val time = position()
    val context = LocalContext.current
    val player = remember(uri) { ExoPlayer.Builder(context).build().apply {
        volume = 0f
        setMediaItem(MediaItem.fromUri(uri))
        prepare()
    } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val foreground = previewVideoInForeground(player, lifecycle)
    val synchronization = remember(player) { SceneVideoSynchronization() }
    val currentError by rememberUpdatedState(onError)
    DisposableEffect(player) {
        val listener = object : Player.Listener { override fun onPlayerError(error: androidx.media3.common.PlaybackException) { currentError() } }
        player.addListener(listener)
        onDispose { player.removeListener(listener); player.release() }
    }
    LaunchedEffect(player, time, playing, foreground) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) { player.pause(); return@LaunchedEffect }
        val target = time.coerceAtMost(player.duration.takeIf { it > 0 }?.minus(1) ?: Long.MAX_VALUE)
        val needsSeek = if (!playing) synchronization.lastTime != time || synchronization.lastPlaying != playing
            else player.playbackState == Player.STATE_READY && abs(player.currentPosition - target) > 250
        if (needsSeek && player.currentPosition != target) player.seekTo(target)
        if (player.playWhenReady != playing) player.playWhenReady = playing
        synchronization.lastTime = time; synchronization.lastPlaying = playing
    }
    AndroidView(factory = { TextureView(it).apply { player.setVideoTextureView(this) } }, modifier = modifier)
}

private class SceneVideoSynchronization { var lastTime: Long? = null; var lastPlaying = false }
