package com.ruttilat.studio.ui.studio

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import com.ruttilat.studio.R
import com.ruttilat.studio.data.Ground
import com.ruttilat.studio.data.LetterEdges
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.colorOf
import com.ruttilat.studio.data.edgesOf
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.studio.Legibility
import com.ruttilat.studio.studio.ScenePicture
import com.ruttilat.studio.ui.RuttilatViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The ways to make letters stand out, from none to a band behind them. Light letters are helped by darkness, and dark ones by light. */
private class Clearing(val id: String, val label: Int, val edges: (under: Long) -> LetterEdges)
private fun Long.seenAs(strength: Float) = (this and 0xFFFFFF) or ((strength * 255).roundToInt().toLong() shl 24)
/** Light needs more of itself over a dark picture than darkness needs over a light one. */
private fun Long.cover(strength: Float) = if (this == 0xFFFFFFFFL) strength + .2f else strength
private val clearings = listOf(
    Clearing("plain", R.string.clear_plain) { LetterEdges() },
    Clearing("fine", R.string.clear_fine) { LetterEdges(strokeWidth = .8f, strokeColor = it) },
    Clearing("soft", R.string.clear_soft) { LetterEdges(strokeWidth = 2f, strokeColor = it, strokeSoftness = 1f) },
    Clearing("shadow", R.string.clear_shadow) { LetterEdges(shadowRadius = 2.5f, shadowDx = 0f, shadowDy = 1.5f, shadowStrength = 2f, shadowColor = it.seenAs(.8f)) },
    Clearing("halo", R.string.clear_halo) { LetterEdges(shadowRadius = 8f, shadowDx = 0f, shadowDy = 0f, shadowStrength = 3f, shadowSpread = .6f, shadowColor = it.seenAs(.75f)) },
    Clearing("deep", R.string.clear_deep) { LetterEdges(shadowRadius = 14f, shadowDx = 0f, shadowDy = 0f, shadowStrength = 5f, shadowSpread = 1.6f, shadowColor = it.seenAs(.85f)) },
    Clearing("shade", R.string.clear_shade) { LetterEdges(shadowRadius = 4f, shadowDx = 0f, shadowDy = 1f, shadowColor = it.seenAs(.7f), ground = Ground(Ground.SHADE, it, it.cover(.55f))) },
    Clearing("panel", R.string.clear_panel) { LetterEdges(ground = Ground(Ground.PANEL, it, it.cover(.5f), .4f)) },
    Clearing("lines", R.string.clear_lines) { LetterEdges(ground = Ground(Ground.LINES, it, it.cover(.5f), 1f)) },
    Clearing("band", R.string.clear_band) { LetterEdges(ground = Ground(Ground.BAND, it, it.cover(.55f), .5f)) },
)

/** The letters of a sample are larger than those of the scene, and what surrounds them grows with them. */
private fun LetterEdges.enlarged(by: Float) = copy(strokeWidth = strokeWidth * by, shadowRadius = shadowRadius * by, shadowDx = shadowDx * by, shadowDy = shadowDy * by, shadowSpread = shadowSpread * by, ground = ground.copy(room = ground.room * by * .6f))
private const val SAMPLE = 3f

/** One place for everything that keeps the text plain over any background: ready ways first, and every part of them after that. */
@Composable
internal fun ClarityTool(vm: RuttilatViewModel, p: StudioProject, property: Int) {
    if (property == 5) { BackgroundCalm(vm, p); return }
    val parts = vm.chosenTexts(p)
    val done = vm::commitLiveEdit
    WhichText(vm, p, "clarity-part")
    val ayah = vm.selectedEffectAyah
    val color = p.colorOf(parts.first(), ayah)
    val edges = p.edgesOf(parts.first(), ayah)
    fun change(live: Boolean = false, change: (LetterEdges) -> LetterEdges) = vm.editEdges(parts, live) { _, now -> change(now) }
    val under = if (Legibility.of(color) > .4f) 0xFF000000L else 0xFFFFFFFFL
    @Composable fun Samples(options: List<Pair<String, String>>, selected: String, tag: String, look: (String) -> LetterEdges, onSelect: (String) -> Unit) {
        val at = remember(p.id) { vm.timelineMs }
        val picture = rememberSceneMoment(p, at)
        val words = (p.frames.getOrNull(vm.previewIndex) ?: p.frames.firstOrNull())?.words?.let { all -> all.filter { it.ayahNumber == all.first().ayahNumber } } ?: sampleWords
        EffectGrid((if (p.frames.isEmpty()) p.copy(riwayah = Riwayah.HAFS) else p).copy(textColor = color), words, options, selected, tag, true, picture, effects = { TextEffects().with(look(it).enlarged(SAMPLE)) }, onSelect = onSelect)
    }
    when (property) {
        0 -> {
            OutlinedButton({ vm.clearText(parts) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("clarity-auto"), enabled = !vm.clearing && p.frames.isNotEmpty()) {
                Icon(Icons.Outlined.AutoFixHigh, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.clear_for_my_background))
            }
            if (vm.clearing) WorkingLine(say(R.string.measuring_background))
            vm.clearedAs?.let { Text(it, Modifier.testTag("clarity-told").semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = Accent) }
            Samples(clearings.map { it.id to say(it.label) }, clearings.firstOrNull { it.edges(under) == edges }?.id.orEmpty(), "clarity", { id -> clearings.first { it.id == id }.edges(under) }) { id -> change { clearings.first { it.id == id }.edges(under) } }
            Text(say(R.string.clear_for_my_background_about), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        1 -> {
            ColorChoice(say(R.string.text_colour), color, "clarity-color") { vm.colourParts(parts, it) }
            val tints = rememberTints(p, remember(p.id) { vm.timelineMs })
            if (tints.isNotEmpty()) ColorChoice(say(R.string.colours_of_background), color, "clarity-tint", tints.mapIndexed { index, tint -> tint to say(if (index % 2 == 0) R.string.light_tint else R.string.dark_tint) }, others = false) { vm.colourParts(parts, it) }
            Text(say(R.string.colour_contrast_about), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        2 -> {
            LiveSlider(say(R.string.outline_width), edges.strokeWidth, 0f..maxOf(6f, edges.strokeWidth), "", "clarity-outline", .1f, onDone = done) { value -> change(true) { it.copy(strokeWidth = value) } }
            if (edges.strokeWidth > 0f) {
                LiveSlider(say(R.string.outline_softness), edges.strokeSoftness * 100, 0f..100f, say(R.string.percent_sign), "clarity-outline-soft", 5f, onDone = done) { value -> change(true) { it.copy(strokeSoftness = value / 100) } }
                ColorChoice(say(R.string.outline_colour), edges.strokeColor, "clarity-stroke-color") { tint -> change { it.copy(strokeColor = tint) } }
            }
            Text(say(R.string.outline_about), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        3 -> {
            LiveSlider(say(R.string.shadow_softness), edges.shadowRadius, 0f..24f, "", "clarity-shadow", .5f, onDone = done) { value -> change(true) { it.copy(shadowRadius = value) } }
            if (edges.shadowRadius > 0f) {
                LiveSlider(say(R.string.shadow_depth), edges.shadowStrength, 1f..5f, "", "clarity-shadow-depth", .5f, onDone = done) { value -> change(true) { it.copy(shadowStrength = value) } }
                LiveSlider(say(R.string.shadow_width), edges.shadowSpread, 0f..8f, "", "clarity-shadow-width", .2f, onDone = done) { value -> change(true) { it.copy(shadowSpread = value) } }
                LiveSlider(say(R.string.how_strong), (edges.shadowColor ushr 24) / 255f * 100, 10f..100f, say(R.string.percent_sign), "clarity-shadow-opacity", 5f, onDone = done) { value -> change(true) { it.copy(shadowColor = it.shadowColor.seenAs(value / 100)) } }
                LiveSlider(say(R.string.horizontal_shift), edges.shadowDx, -20f..20f, "", "clarity-shadow-dx", .5f, onDone = done) { value -> change(true) { it.copy(shadowDx = value) } }
                LiveSlider(say(R.string.vertical_shift), edges.shadowDy, -20f..20f, "", "clarity-shadow-dy", .5f, onDone = done) { value -> change(true) { it.copy(shadowDy = value) } }
                ColorChoice(say(R.string.shadow_colour), edges.shadowColor or 0xFF000000L, "clarity-shadow-color") { tint -> change { it.copy(shadowColor = tint.seenAs((it.shadowColor ushr 24) / 255f)) } }
            }
        }
        4 -> {
            val ground = edges.ground
            fun ground(live: Boolean = false, with: (Ground) -> Ground) = change(live) { it.copy(ground = with(it.ground)) }
            fun made(kind: String) = clearings.firstOrNull { it.edges(under).ground.kind == kind }?.edges(under)?.ground ?: Ground()
            Samples(listOf(Ground.NONE to R.string.clear_none, Ground.SHADE to R.string.clear_shade, Ground.PANEL to R.string.clear_panel, Ground.LINES to R.string.clear_lines, Ground.BAND to R.string.clear_band).map { (kind, label) -> kind to say(label) }, ground.kind, "clarity-ground",
                { kind -> LetterEdges(ground = if (kind == ground.kind) ground else made(kind)) }) { kind -> if (kind != ground.kind) ground { made(kind) } }
            if (ground.kind != Ground.NONE) {
                LiveSlider(say(R.string.how_strong), ground.strength * 100, 5f..100f, say(R.string.percent_sign), "clarity-ground-strength", 5f, onDone = done) { value -> ground(true) { it.copy(strength = value / 100) } }
                LiveSlider(say(R.string.room_around_text), ground.room * 100, 0f..300f, say(R.string.percent_sign), "clarity-ground-room", 10f, onDone = done) { value -> ground(true) { it.copy(room = value / 100) } }
                if (ground.kind != Ground.SHADE) LiveSlider(say(if (ground.kind == Ground.BAND) R.string.soft_ends else R.string.round_corners), ground.round * 100, 0f..100f, say(R.string.percent_sign), "clarity-ground-round", 5f, onDone = done) { value -> ground(true) { it.copy(round = value / 100) } }
                ColorChoice(say(R.string.colour), ground.color, "clarity-ground-color", sceneColors + (0xFFFFFFFFL to say(R.string.white))) { tint -> ground { it.copy(color = tint) } }
            }
        }
    }
    if (parts.any { p.edgesOf(it, ayah) != LetterEdges() }) TextButton({ change { LetterEdges() } }, Modifier.heightIn(min = 48.dp).testTag("clarity-clear")) { Text(say(R.string.remove_all_around_text)) }
}

/** What makes the background give way to the text, whatever is in it. */
@Composable
internal fun BackgroundCalm(vm: RuttilatViewModel, p: StudioProject) {
    val settings = p.backgroundSettings
    fun set(change: (com.ruttilat.studio.data.BackgroundSettings) -> com.ruttilat.studio.data.BackgroundSettings) = vm.edit(true) { it.copy(backgroundSettings = change(it.backgroundSettings)) }
    LiveSlider(say(R.string.dim_background), settings.dim * 100, 0f..90f, say(R.string.percent_sign), "background-dim", 5f, onDone = vm::commitLiveEdit) { value -> set { it.copy(dim = value / 100) } }
    val media = p.backgroundImageUri != null || p.backgroundVideoUri != null
    LiveSlider(say(R.string.soften_background), settings.soft * 100, 0f..100f, say(R.string.percent_sign), "background-soft", 5f, media, onDone = vm::commitLiveEdit) { value -> set { it.copy(soft = value / 100) } }
    Text(say(if (media) R.string.soften_background_about else R.string.soften_needs_media), style = MaterialTheme.typography.bodySmall, color = Muted)
}

/** Every page of the tool shows the same picture, and a film is not opened again for each. */
private var lastMoment: Pair<List<Any?>, ImageBitmap>? = null

/** The user's own background as it is at this moment of the video, without the darkness over it. */
@Composable
private fun rememberSceneMoment(p: StudioProject, at: Long): ImageBitmap? {
    val context = LocalContext.current
    val seen = p.backgroundSettings.copy(dim = 0f)
    val wanted = listOf(p.backgroundImageUri, p.backgroundVideoUri, p.shape, seen, at)
    val picture by produceState(lastMoment?.takeIf { it.first == wanted }?.second, wanted) {
        if (lastMoment?.first == wanted) { value = lastMoment?.second; return@produceState }
        if (p.backgroundImageUri != null || p.backgroundVideoUri != null) value = withContext(Dispatchers.IO) { runCatching { ScenePicture(context).background(p.copy(exportResolution = 360, backgroundSettings = seen), at).asImageBitmap() }.getOrNull() }?.also { lastMoment = wanted to it }
    }
    return picture
}

/** A light and a dark one of each colour that the background is made of, so that the text belongs to its picture. */
@Composable
private fun rememberTints(p: StudioProject, at: Long): List<Long> {
    val picture = rememberSceneMoment(p, at)
    val tints by produceState(emptyList<Long>(), picture) { value = picture?.let { shown -> withContext(Dispatchers.Default) { tintsOf(shown.asAndroidBitmap()) } }.orEmpty() }
    return tints
}

internal fun tintsOf(picture: Bitmap): List<Long> {
    val small = picture.scale(48, 48)
    val points = IntArray(48 * 48).also { small.getPixels(it, 0, 48, 0, 0, 48, 48) }
    val hsv = FloatArray(3)
    // Twelve parts of the circle of colours, each as heavy as what is seen of it.
    val weight = FloatArray(12)
    val hue = FloatArray(12)
    points.forEach { point ->
        android.graphics.Color.colorToHSV(point, hsv)
        val heavy = hsv[1] * hsv[2]
        if (heavy > .012f) (hsv[0] / 30f).toInt().coerceIn(0, 11).let { weight[it] += heavy; hue[it] += hsv[0] * heavy }
    }
    fun color(hue: Float, much: Float, light: Float) = android.graphics.Color.HSVToColor(floatArrayOf(hue, much, light)).toLong() and 0xFFFFFFFFL
    return weight.indices.filter { weight[it] > weight.max() * .12f }.sortedByDescending { weight[it] }.take(3).flatMap { part -> (hue[part] / weight[part]).let { listOf(color(it, .2f, 1f), color(it, .7f, .2f)) } }
}
