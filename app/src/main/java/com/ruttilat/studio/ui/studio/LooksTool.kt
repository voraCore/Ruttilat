package com.ruttilat.studio.ui.studio

import com.ruttilat.studio.data.placedAt
import com.ruttilat.studio.studio.SceneGrade
import com.ruttilat.studio.studio.SceneFinish
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ColorFilter
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.FrameShape
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioLook
import com.ruttilat.studio.data.StudioMedia
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.defaultVerseStyle
import com.ruttilat.studio.data.drawn
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.soundFrame
import com.ruttilat.studio.data.wearing
import com.ruttilat.studio.data.wears
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Line
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.studio.Backdrop
import com.ruttilat.studio.studio.LayerPicture
import com.ruttilat.studio.studio.LayerText
import com.ruttilat.studio.studio.SceneAir
import com.ruttilat.studio.studio.SceneRenderer
import com.ruttilat.studio.studio.VerseSheet
import com.ruttilat.studio.studio.decodeLocalBitmap
import com.ruttilat.studio.ui.RuttilatViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Finished looks, each one shown playing the verse under the playhead. A choice changes appearance only and can be undone. */
@Composable
internal fun LooksTool(vm: RuttilatViewModel, p: StudioProject, surah: String) {
    val frame = p.frames.getOrNull(vm.previewIndex) ?: p.frames.firstOrNull() ?: remember(p.sound, p.durationMs()) { p.soundFrame() }
    val picture = rememberBackgroundPicture(p)
    var naming by rememberSaveable { mutableStateOf(false) }
    val own = vm.ownLooks
    val worn = remember(p, own) { own.firstOrNull(p::wears) }
    if (naming) LookNameDialog({ naming = false }) { name -> naming = false; vm.keepLook(name) }
    val shelf = rememberLazyListState()
    // A look that was just kept stands first, so the shelf goes back to its beginning to show it.
    var kept by remember { mutableIntStateOf(own.size) }
    LaunchedEffect(own.size) { if (own.size > kept) shelf.animateScrollToItem(0); kept = own.size }
    LazyRow(Modifier.testTag("looks"), shelf, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(own, key = { "own-${it.id}" }) { look ->
            val dressed = remember(p, look) { p.wearing(look, own) }
            SceneCard(look.title, worn == look, dressed.shape, "own-look-${look.title}", { vm.wearLook(look) }) { LivingScene(dressed, frame, surah, rememberBackgroundPicture(dressed), Modifier.fillMaxSize()) }
        }
        items(StudioLook.all, key = { it.id }) { look ->
            val dressed = remember(p, look) { look.dress(p) }
            SceneCard(look.label, dressed == p, p.shape, "look-${look.id}", { vm.edit { look.dress(it) } }) { LivingScene(dressed, frame, surah, picture, Modifier.fillMaxSize()) }
        }
    }
    if (worn == null) OutlinedButton({ naming = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("keep-look")) { Icon(Icons.Outlined.BookmarkAdd, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.keep_this_look)) }
    else TextButton({ vm.forgetLook(worn) }, Modifier.heightIn(min = 48.dp).testTag("delete-look")) { Text(say(R.string.delete_look, worn.title), color = MaterialTheme.colorScheme.error) }
    Text(say(if (own.isEmpty()) R.string.keep_look_about else R.string.looks_about), style = MaterialTheme.typography.bodySmall, color = Muted)
}

@Composable
private fun LookNameDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(onDismiss, title = { Text(say(R.string.keep_this_look)) },
        text = { OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth().testTag("look-name"), label = { Text(say(R.string.look_name)) }, singleLine = true) },
        confirmButton = { TextButton({ onDone(name) }, Modifier.heightIn(min = 48.dp).testTag("look-done"), enabled = name.isNotBlank()) { Text(say(R.string.save)) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.cancel)) } })
}

/** The backgrounds Ruttilat draws, each in its own light. */
@Composable
internal fun ScenesShelf(p: StudioProject, selected: String?, onSelect: (String) -> Unit) {
    LazyRow(Modifier.testTag("scenes"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(Backdrop.entries, key = { it.id }) { scene ->
            SceneCard(scene.label, selected == scene.id, p.shape, "scene-${scene.id}", { onSelect(scene.id) }) {
                LivingScene(p.copy(backgroundImageUri = null, backgroundVideoUri = null, textLayerVisible = false,
                    backgroundSettings = p.backgroundSettings.copy(scene = scene.id, moving = true, dim = 0f)), null, "", null, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
internal fun SceneCard(label: String, chosen: Boolean, shape: FrameShape, tag: String, onClick: () -> Unit, width: Dp = when (shape) { FrameShape.PORTRAIT -> 104.dp; FrameShape.LANDSCAPE -> 184.dp; else -> 132.dp }, scene: @Composable () -> Unit) {
    val edge by animateDpAsState(if (chosen) 3.dp else 1.dp, label = "edge")
    val size by animateFloatAsState(if (chosen) 1f else .97f, label = "size")
    Column(Modifier.selectable(chosen, role = Role.RadioButton, onClick = onClick).testTag(tag), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.width(width).aspectRatio(shape.ratio).graphicsLayer { scaleX = size; scaleY = size }
            .clip(MaterialTheme.shapes.medium).border(edge, if (chosen) Accent else Line, MaterialTheme.shapes.medium)) {
            scene()
            // On a small card the mark would hide a word, so it stands beside the name.
            if (chosen && width >= 130.dp || chosen && shape != FrameShape.LANDSCAPE) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).background(Accent, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, say(R.string.selected_mark), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Row(Modifier.width(width).padding(vertical = 6.dp), Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            if (chosen && width < 130.dp && shape == FrameShape.LANDSCAPE) Icon(Icons.Outlined.Check, say(R.string.selected_mark), Modifier.size(15.dp), tint = Accent)
            Text(label, style = MaterialTheme.typography.labelLarge, color = if (chosen) Accent else Muted, maxLines = 1, autoSize = MaterialTheme.typography.labelLarge.whole(.6f))
        }
    }
}

/** A small scene on its own clock: the frame plays, rests a moment and starts again. */
@Composable
internal fun LivingScene(p: StudioProject, frame: StudioFrame?, surah: String, picture: ImageBitmap?, modifier: Modifier = Modifier, playing: Boolean = true,
    /** Scenes beside each other begin at different moments, so they never go dark together. */
    ahead: Long = 0) {
    val context = LocalContext.current
    val still = LocalReducedMotion.current || !playing
    val sheet by produceState<VerseSheet?>(null, frame, p.defaultVerseStyle(), p.textEffects, p.verseStyles, p.shape, p.metadataDisplay, p.textLayerVisible) {
        value = if (frame == null || !p.textLayerVisible) null else withContext(Dispatchers.Default) { runCatching { SceneRenderer.layOut(context, p.drawn().copy(exportResolution = 360), surah, frame).also { it.warm() } }.getOrNull() }
    }
    val written by produceState(emptyList<Pair<StudioMedia, LayerPicture>>(), p.mediaLayers, p.shape) {
        val (width, height) = SceneRenderer.dimensions(p.copy(exportResolution = 360))
        value = withContext(Dispatchers.Default) { p.mediaLayers.filter { it.visible }.mapNotNull { layer -> layer.words?.let { layer to LayerText.picture(context, it, width, height, LayerText.sharpness(layer)) } } }
    }
    val from = (frame?.startMs ?: 0L) - 250
    val span = if (frame == null) 60_000L else (frame.endMs - frame.startMs).coerceIn(1_500, 12_000) + 900
    var clock by remember(frame) { mutableLongStateOf(0L) }
    LaunchedEffect(frame, still) {
        if (still) return@LaunchedEffect
        val began = withInfiniteAnimationFrameMillis { it }
        while (true) withInfiniteAnimationFrameMillis { clock = it - began + ahead }
    }
    val scene = Backdrop.of(p)
    val finish = remember(p.backgroundSettings) { SceneFinish.of(p) }
    Box(modifier.background(Color(p.background.toInt()))) {
        Box(Modifier.fillMaxSize().graphicsLayer { val camera = Backdrop.camera(p, clock % 24_000, 24_000); scaleX = camera.scale; scaleY = camera.scale; translationX = camera.x * size.width; translationY = camera.y * size.height }) {
            if (scene != null) SceneBackdrop(scene, p.shape, Modifier.fillMaxSize(), p.backgroundSettings)
            else if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = if (p.backgroundSettings.graded) ColorFilter.colorMatrix(ColorMatrix(SceneGrade.matrix(p.backgroundSettings))) else null)
        }
        Spacer(Modifier.fillMaxSize().drawBehind {
            if (p.backgroundSettings.dim > 0f) drawRect(Color.Black.copy(alpha = p.backgroundSettings.dim))
            drawIntoCanvas { canvas ->
                if (scene != null && p.backgroundSettings.moving) scene.drawLight(canvas.nativeCanvas, size.width.roundToInt(), size.height.roundToInt(), clock)
                SceneAir.of(p)?.draw(canvas.nativeCanvas, size.width.roundToInt(), size.height.roundToInt(), clock)
                finish?.draw(canvas.nativeCanvas, size.width.roundToInt(), size.height.roundToInt(), clock)
                written.forEach { (layer, made) -> SceneRenderer.drawMediaBitmap(canvas.nativeCanvas, made.bitmap, layer.placedAt(layer.startMs), size.width.roundToInt(), size.height.roundToInt(), made.wide, made.tall) }
                sheet?.let { text ->
                    val (width, height) = SceneRenderer.dimensions(p.copy(exportResolution = 360))
                    canvas.save()
                    canvas.scale(size.width / width, size.height / height)
                    val time = from + clock % span
                    // Until the first moment of its motion a card shows its text whole.
                    val state = if (still || clock == 0L) text.settledAt((frame ?: return@let).startMs) else text.stateAt(time)
                    if (VerseSheet.hasBeside(p)) text.drawBeside(canvas.nativeCanvas, state)
                    text.draw(canvas.nativeCanvas, state)
                    canvas.restore()
                }
            }
        })
    }
}

/** One small picture of the user's own background, so a look is judged over it. */
@Composable
internal fun rememberBackgroundPicture(p: StudioProject): ImageBitmap? {
    val context = LocalContext.current
    val picture by produceState<ImageBitmap?>(null, p.backgroundImageUri, p.backgroundVideoUri) {
        value = withContext(Dispatchers.IO) {
            runCatching<Bitmap?> {
                p.backgroundImageUri?.let { decodeLocalBitmap(context, it.toUri(), 480) } ?: p.backgroundVideoUri?.let { uri ->
                    val reader = MediaMetadataRetriever()
                    try { reader.setDataSource(context, uri.toUri()); reader.getFrameAtTime(0) } finally { reader.release() }
                }
            }.getOrNull()?.asImageBitmap()
        }
    }
    return picture
}
