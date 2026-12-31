package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.BackgroundSettings
import com.ruttilat.studio.data.CameraWay
import com.ruttilat.studio.data.FrameShape
import com.ruttilat.studio.data.LayerKey
import com.ruttilat.studio.data.LayerMoves
import com.ruttilat.studio.data.StudioMedia
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.keyNear
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.FilterStrip
import com.ruttilat.studio.design.FilterWord
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OptionField
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.ui.RuttilatViewModel
import androidx.compose.foundation.layout.fillMaxSize

private val moveNames get() = listOf(LayerMoves.NONE to say(R.string.no_motion), LayerMoves.FADE to say(R.string.move_fade), "rise" to say(R.string.rise), "fall" to say(R.string.descend), "from-right" to say(R.string.move_from_right),
    "from-left" to say(R.string.move_from_left), "grow" to say(R.string.come_closer), "shrink" to say(R.string.move_away), "turn" to say(R.string.move_turn))
private val paceNames get() = listOf(LayerKey.SMOOTH to say(R.string.pace_smooth), LayerKey.STEADY to say(R.string.pace_steady), LayerKey.SPRING to say(R.string.pace_spring), LayerKey.JUMP to say(R.string.pace_jump))

/** How a layer comes and goes, and the places it moves between. */
@Composable
internal fun LayerMovement(vm: RuttilatViewModel, p: StudioProject, layer: StudioMedia, set: (Boolean, (StudioMedia) -> StudioMedia) -> Unit) {
    Text(say(R.string.layer_enters), style = MaterialTheme.typography.titleSmall)
    OptionField(moveNames, layer.enters, "layer-enters") { way -> set(false) { it.copy(enters = way) } }
    Text(say(R.string.layer_leaves), style = MaterialTheme.typography.titleSmall)
    OptionField(moveNames, layer.leaves, "layer-leaves") { way -> set(false) { it.copy(leaves = way) } }
    if (layer.enters != LayerMoves.NONE || layer.leaves != LayerMoves.NONE) LiveSlider(say(R.string.move_length), layer.moveMs / 1000f, .1f..5f, say(R.string.seconds_suffix), "layer-move-length", .1f, onDone = vm::commitLiveEdit) { value -> set(true) { it.copy(moveMs = (value * 1000).toInt()) } }
    Text(say(R.string.places_between), style = MaterialTheme.typography.titleSmall)
    val here = layer.keyNear(vm.timelineMs)
    if (layer.keys.isNotEmpty()) FilterStrip(Modifier.testTag("layer-places")) {
        layer.keys.forEachIndexed { index, key -> FilterWord(clockOf(layer.startMs + key.atMs) + tenth(layer.startMs + key.atMs), key == here, { vm.stopPlayback(); vm.seekTimeline(layer.startMs + key.atMs) }, Modifier.testTag("layer-place-$index")) }
    }
    if (here == null) OutlinedButton({ vm.stopPlayback(); vm.keepPlace(layer.id) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("keep-place"), !layer.locked && layer.keys.size < LayerKey.MOST) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.keep_place)) }
    else {
        if (here != layer.keys.last()) {
            Text(say(R.string.pace_from_here), style = MaterialTheme.typography.titleSmall)
            OptionBar(paceNames, here.pace, "place-pace") { pace -> vm.pacePlace(layer.id, here.atMs, pace) }
        }
        TextButton({ vm.dropPlace(layer.id, here.atMs) }, Modifier.heightIn(min = 48.dp).testTag("drop-place")) { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(8.dp)); Text(say(R.string.drop_place), color = MaterialTheme.colorScheme.error) }
    }
    Text(say(R.string.places_between_about), style = MaterialTheme.typography.bodySmall, color = Muted)
}
private fun tenth(ms: Long) = say(R.string.decimal_separator) + com.ruttilat.studio.data.numeral((ms % 1000 / 100).toInt())

/** Ready colours, each with all the values it sets. */
private class Grade(val id: String, val name: Int, val light: Float = 0f, val contrast: Float = 0f, val colour: Float = 0f, val warmth: Float = 0f, val edges: Float = 0f, val grain: Float = 0f) {
    fun on(b: BackgroundSettings) = b.copy(light = light, contrast = contrast, colour = colour, warmth = warmth, edges = edges, grain = grain)
}
private val grades = listOf(Grade("none", R.string.grade_none), Grade("warm", R.string.grade_warm, warmth = .55f, colour = .12f, contrast = .05f), Grade("cool", R.string.grade_cool, warmth = -.55f, contrast = .08f),
    Grade("cinema", R.string.grade_cinema, contrast = .28f, colour = -.18f, warmth = .15f, edges = .5f, grain = .18f), Grade("night", R.string.grade_night, light = -.38f, warmth = -.4f, colour = -.25f, edges = .55f),
    Grade("faded", R.string.grade_faded, light = .12f, contrast = -.4f, colour = -.4f), Grade("grey", R.string.grade_grey, colour = -1f, contrast = .15f))

/** The colours of the background, on small pictures of the background itself. */
@Composable
internal fun BackgroundColours(vm: RuttilatViewModel, p: StudioProject, picture: ImageBitmap?) {
    val b = p.backgroundSettings
    val done = vm::commitLiveEdit
    fun set(live: Boolean = true, change: (BackgroundSettings) -> BackgroundSettings) = vm.edit(live) { it.copy(backgroundSettings = change(it.backgroundSettings)) }
    if (p.backgroundImageUri == null && p.backgroundVideoUri == null && b.scene == "none") { Text(say(R.string.background_colours_none), style = MaterialTheme.typography.bodySmall, color = Muted); return }
    CardGrid(grades, Modifier.testTag("background-grades")) { grade, width ->
        val shown = remember(p.backgroundImageUri, p.backgroundVideoUri, b.scene, p.background) { p.copy(shape = FrameShape.LANDSCAPE, textLayerVisible = false, mediaLayers = emptyList(), backgroundSettings = grade.on(b).copy(air = "none", moving = false, dim = 0f)) }
        SceneCard(say(grade.name), grade.on(b) == b, FrameShape.LANDSCAPE, "grade-${grade.id}", { set(false) { grade.on(it) } }, width) { LivingScene(shown, null, "", picture, Modifier.fillMaxSize(), playing = false) }
    }
    Text(say(R.string.background_colours_about), style = MaterialTheme.typography.bodySmall, color = Muted)
    val percent = say(R.string.percent_sign)
    LiveSlider(say(R.string.grade_light), b.light * 100, -100f..100f, percent, "grade-light", 5f, onDone = done) { value -> set { it.copy(light = value / 100) } }
    LiveSlider(say(R.string.grade_contrast), b.contrast * 100, -100f..100f, percent, "grade-contrast", 5f, onDone = done) { value -> set { it.copy(contrast = value / 100) } }
    LiveSlider(say(R.string.grade_colour), b.colour * 100, -100f..100f, percent, "grade-colour", 5f, onDone = done) { value -> set { it.copy(colour = value / 100) } }
    LiveSlider(say(R.string.grade_warmth), b.warmth * 100, -100f..100f, percent, "grade-warmth", 5f, onDone = done) { value -> set { it.copy(warmth = value / 100) } }
    LiveSlider(say(R.string.grade_edges), b.edges * 100, 0f..100f, percent, "grade-edges", 5f, onDone = done) { value -> set { it.copy(edges = value / 100) } }
    LiveSlider(say(R.string.grade_grain), b.grain * 100, 0f..100f, percent, "grade-grain", 5f, onDone = done) { value -> set { it.copy(grain = value / 100) } }
}

/** Which way the slow camera goes over a still background, and how far. */
@Composable
internal fun CameraChoice(vm: RuttilatViewModel, b: BackgroundSettings) {
    Text(say(R.string.camera_way), style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth(), Arrangement.Start) {
        OptionField(listOf(CameraWay.IN to say(R.string.camera_in), "out" to say(R.string.camera_out), "right" to say(R.string.camera_right), "left" to say(R.string.camera_left), "up" to say(R.string.camera_up), "down" to say(R.string.camera_down)), b.camera, "camera-way") { way ->
            vm.edit { it.copy(backgroundSettings = it.backgroundSettings.copy(camera = way)) }
        }
    }
    LiveSlider(say(R.string.camera_reach), b.reach * 100, 5f..100f, say(R.string.percent_sign), "camera-reach", 5f, onDone = vm::commitLiveEdit) { value -> vm.edit(true) { it.copy(backgroundSettings = it.backgroundSettings.copy(reach = value / 100)) } }
}
