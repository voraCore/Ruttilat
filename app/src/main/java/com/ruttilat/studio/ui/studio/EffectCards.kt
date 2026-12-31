package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.FrameShape
import com.ruttilat.studio.data.MetadataDisplay
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.TimedWord
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.FilterWord
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.Line
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.partedInGroup
import com.ruttilat.studio.studio.SceneAir

/** The ways a word can stand out while it is recited, in the order they are offered everywhere. */
internal val wordStyleNames: List<Pair<String, String>> get() = listOf("none" to say(R.string.no_highlight), "bloom" to say(R.string.effect_bloom), "glow" to say(R.string.effect_glow),
    "color" to say(R.string.following_colour), "fill" to say(R.string.effect_fill), "trail" to say(R.string.trace), "line" to say(R.string.effect_line), "plate" to say(R.string.following_box),
    "focus" to say(R.string.focus), "reveal" to say(R.string.appear_with_voice))
/** The ways that use the colour of the word. */
internal val colouredStyles = setOf("bloom", "glow", "color", "fill", "trail", "line", "plate")

internal fun wordStyleAbout(style: String): String = say(when (style) {
    "bloom" -> R.string.effect_bloom_about; "glow" -> R.string.effect_glow_about; "fill" -> R.string.effect_fill_about; "line" -> R.string.effect_line_about
    "color" -> R.string.word_takes_colour_while_recited; "trail" -> R.string.colour_stays_what_has_been_recited; "plate" -> R.string.lit_box_moves_from_word_word
    "focus" -> R.string.recited_word_stands_out_others_fade; "reveal" -> R.string.each_word_appears_moment_recited; else -> R.string.highlight_follows_word_timing_published_recording
})

internal val entranceNames: List<Pair<String, String>> get() = listOf("none" to say(R.string.no_motion), "blur" to say(R.string.effect_blur), "words" to say(R.string.effect_words), "lines" to say(R.string.effect_lines),
    "light" to say(R.string.effect_light), "wipe" to say(R.string.unveil), "slideUp" to say(R.string.rise), "slideDown" to say(R.string.descend), "zoomIn" to say(R.string.come_closer), "zoomOut" to say(R.string.move_away))

/** Cards of one size that fill the width they are given, and never run off its edge. */
@Composable
internal fun <T> CardGrid(items: List<T>, modifier: Modifier = Modifier, least: Dp = 100.dp, card: @Composable (T, Dp) -> Unit) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val gap = 10.dp
    val columns = ((maxWidth + gap) / (least + gap)).toInt().coerceIn(2, 6)
    val width = (maxWidth - gap * (columns - 1)) / columns - .5.dp
    FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(2.dp), maxItemsInEachRow = columns) { items.forEach { card(it, width) } }
}

/** Every effect at work on the same few words. What is out of sight rests, and all of them rest while the project itself plays. */
@Composable
internal fun EffectGrid(p: StudioProject, words: List<TimedWord>, options: List<Pair<String, String>>, selected: String, tag: String, resting: Boolean, picture: ImageBitmap? = null,
    modifier: Modifier = Modifier, effects: (String) -> TextEffects, onSelect: (String) -> Unit) = CardGrid(options, modifier.testTag(tag)) { (id, label), width ->
    val effect = effects(id)
    val (sample, frame) = remember(p, words, effect) { p.showing(effect, words, two = effect.entrance == "lines") }
    var seen by remember { mutableStateOf(false) }
    SceneCard(label, id == selected, FrameShape.LANDSCAPE, "$tag-$id", { onSelect(id) }, width) {
        LivingScene(sample, frame, "", picture, Modifier.fillMaxSize().onGloballyPositioned { seen = it.boundsInWindow().height > 4 }, playing = seen && !resting, ahead = options.indexOfFirst { it.first == id } * 530L)
    }
}

/** The same cards in one row, where little of the height is free. */
@Composable
internal fun EffectStrip(p: StudioProject, words: List<TimedWord>, options: List<Pair<String, String>>, selected: String, tag: String, resting: Boolean, picture: ImageBitmap?, effects: (String) -> TextEffects, onSelect: (String) -> Unit) =
    LazyRow(Modifier.testTag(tag), rememberLazyListState((options.indexOfFirst { it.first == selected } - 1).coerceAtLeast(0)), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(options, key = { it.first }) { (id, label) ->
            val effect = effects(id)
            val (sample, frame) = remember(p, words, effect) { p.showing(effect, words, two = false) }
            SceneCard(label, id == selected, FrameShape.LANDSCAPE, "$tag-$id", { onSelect(id) }, 116.dp) { LivingScene(sample, frame, "", picture, Modifier.fillMaxSize(), playing = !resting, ahead = options.indexOfFirst { it.first == id } * 530L) }
        }
    }

/** The words in view as a sample: a few of them, on an even time of their own, so that every effect can be seen whole. */
private fun StudioProject.showing(effect: TextEffects, words: List<TimedWord>, two: Boolean): Pair<StudioProject, StudioFrame> {
    val most = if (two) 5 else 3
    val few = words.take(most).let { all -> all.take(all.indices.lastOrNull { until -> all.take(until + 1).sumOf { it.text.length } <= if (two) 60 else 34 }?.plus(1) ?: 1) }
    val said = few.mapIndexed { index, word -> word.copy(startMs = 300L + index * STEP_MS, endMs = 300L + (index + 1) * STEP_MS, isVerseEnd = false) }
    val frame = StudioFrame("sample", said, 300, 300 + said.size * STEP_MS + 500)
    return copy(shape = FrameShape.LANDSCAPE, frames = listOf(frame), textEffects = effect, verseEffects = emptyMap(), verseStyles = emptyMap(), fontSize = if (two) 120f else 104f, textX = 0f, textY = 0f, textScale = 1f,
        maxLines = if (two) 2 else 1, translationEnabled = false, metadataDisplay = MetadataDisplay(showSurah = false, showAyah = false, showTranslationReference = false), mediaLayers = emptyList(), leadInMs = 0, tailOutMs = 0,
        sourceAudioPages = emptyList(), meaningTiming = emptyMap(), textLayerVisible = true, backgroundSettings = backgroundSettings.copy(air = "none", moving = false)) to frame
}

private const val STEP_MS = 800L

/** Words for showing an effect where no project is open. */
internal val sampleWords: List<TimedWord> = "قُلۡ هُوَ ٱللَّهُ أَحَدٌ".split(' ').mapIndexed { index, word -> TimedWord(112, 1, index + 1, word, index * STEP_MS, (index + 1) * STEP_MS) }
internal fun sampleProject(background: Long, text: Long, fontId: String = "uthmanic") = StudioProject(id = "sample", title = "", surahId = 112, startAyah = 1, endAyah = 1, background = background, textColor = text, fontId = fontId, riwayah = Riwayah.HAFS)

/** What moves over the background, shown over the background of the project. */
@Composable
internal fun AirGrid(p: StudioProject, picture: ImageBitmap?, resting: Boolean, onSelect: (String) -> Unit) =
    CardGrid(listOf("none" to say(R.string.air_none)) + SceneAir.entries.map { it.id to it.label }, Modifier.testTag("scene-air")) { (id, label), width ->
        val shown = remember(p, id) { p.copy(shape = FrameShape.LANDSCAPE, textLayerVisible = false, mediaLayers = emptyList(), backgroundSettings = p.backgroundSettings.copy(air = id, moving = false)) }
        var seen by remember { mutableStateOf(false) }
        SceneCard(label, p.backgroundSettings.air == id, FrameShape.LANDSCAPE, "scene-air-$id", { onSelect(id) }, width) {
            LivingScene(shown, null, "", picture, Modifier.fillMaxSize().onGloballyPositioned { seen = it.boundsInWindow().height > 4 }, playing = seen && !resting)
        }
    }

/** Rows that belong together, on a ground of their own. */
@Composable
internal fun PanelCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    RowGroup(modifier.clip(MaterialTheme.shapes.small), MaterialTheme.colorScheme.surfaceContainerHigh, content)

/** A thing written in the scene: what it says now, whether it is shown, and whether it stays while the verses come and go. */
@Composable
internal fun WrittenRow(title: String, value: String?, shown: Boolean, tag: String, onShow: ((Boolean) -> Unit)?, pinned: Boolean, pinTag: String, onPin: ((Boolean) -> Unit)?) {
    Row(Modifier.fillMaxWidth().partedInGroup().then(if (onShow != null) Modifier.toggleable(shown, role = Role.Switch, onValueChange = onShow) else Modifier).testTag(tag).heightIn(min = 56.dp).padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (shown) Ink else Muted)
            if (!value.isNullOrBlank()) Text(value, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        if (onPin != null && shown) PinButton(title, pinned, pinTag, onPin)
        if (onShow != null) Switch(shown, null)
    }
}

@Composable
internal fun PinButton(name: String, pinned: Boolean, tag: String, onPin: (Boolean) -> Unit) = IconToggleButton(pinned, onPin, Modifier.testTag(tag).semantics { contentDescription = say(R.string.keep_in_place, name) }) {
    Icon(if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null, Modifier.size(20.dp), tint = if (pinned) Accent else Muted)
}

/** A small picture of the scene with a line at each place it can stand, beside the same places by their names. */
@Composable
internal fun PlacePicker(p: StudioProject, places: List<Pair<String, String>>, selected: String, tag: String, onSelect: (String) -> Unit) {
    val ink = Color(p.textColor.toInt())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        // The film has sides of its own, whatever the direction of the interface is.
        Box(Modifier.width(when (p.shape) { FrameShape.PORTRAIT -> 92.dp; FrameShape.LANDSCAPE -> if (LocalConfiguration.current.let { it.screenWidthDp < 380 * it.fontScale }) 104.dp else 148.dp; else -> 116.dp }).aspectRatio(p.shape.ratio).clip(MaterialTheme.shapes.small).background(Color(p.background.toInt()))
            .border(1.dp, Line, MaterialTheme.shapes.small).clearAndSetSemantics {}) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(54.dp, 5.dp).background(ink.copy(alpha = .55f), CircleShape))
                Box(Modifier.size(38.dp, 5.dp).background(ink.copy(alpha = .55f), CircleShape))
            }
            places.forEach { (id, _) ->
                val at = when (id) { "top-right" -> 1f to -1f; "top-left" -> -1f to -1f; "bottom-right" -> 1f to 1f; "bottom-left" -> -1f to 1f; "custom" -> return@forEach; "above-verse" -> 0f to -.36f; else -> 0f to .42f }
                val chosen = id == selected
                Box(Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).fillMaxSize(), contentAlignment = androidx.compose.ui.BiasAbsoluteAlignment(at.first, at.second)) {
                    Box(Modifier.clickable { onSelect(id) }.padding(8.dp)) { Box(Modifier.size(if (chosen) 30.dp else 22.dp, if (chosen) 6.dp else 4.dp).background(if (chosen) Accent else ink.copy(alpha = .28f), CircleShape)) }
                }
            }
        }
        FlowRow(Modifier.weight(1f).selectableGroup()) {
            places.forEach { (id, name) -> FilterWord(name, id == selected, { onSelect(id) }, Modifier.testTag("$tag-$id")) }
        }
    }
}
