package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AlignHorizontalCenter
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.LabelFonts
import com.ruttilat.studio.data.PartFormat
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.SurahLines
import com.ruttilat.studio.data.ayahNumeral
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.FromTheRight
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.partedInGroup
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.ui.RuttilatViewModel

/** Over the picture while several things are held: how many, all of them, their middle, and the way out. */
@Composable
internal fun HeldBar(vm: RuttilatViewModel, modifier: Modifier = Modifier) {
    if (!vm.holdsSeveral) return
    Surface(modifier.padding(4.dp).widthIn(max = 420.dp).testTag("held-bar"), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .94f)) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(say(R.string.things_held, numeral(vm.held.size)), Modifier.weight(1f, false).testTag("held-count"), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            IconButton({ vm.holdSeveral(true, all = true) }, Modifier.testTag("hold-all")) { Icon(Icons.Outlined.SelectAll, say(R.string.hold_everything)) }
            IconButton(vm::centreHeld, Modifier.testTag("centre-held"), vm.held.isNotEmpty()) { Icon(Icons.Outlined.AlignHorizontalCenter, say(R.string.centre_from_sides)) }
            IconButton({ vm.holdSeveral(false) }, Modifier.testTag("held-done")) { Icon(Icons.Outlined.Close, say(R.string.end_holding_several)) }
        }
    }
}

/** Moves what is held without a finger on the picture, a little at each touch. */
@Composable
internal fun NudgePad(vm: RuttilatViewModel) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(say(R.string.move_what_is_held), style = MaterialTheme.typography.titleSmall)
    // The film has sides of its own, whatever the direction of the interface is.
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton({ vm.nudge(-.01f, 0f) }, Modifier.testTag("nudge-left")) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, say(R.string.to_left)) }
            IconButton({ vm.nudge(.01f, 0f) }, Modifier.testTag("nudge-right")) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, say(R.string.to_right)) }
            IconButton({ vm.nudge(0f, -.01f) }, Modifier.testTag("nudge-up")) { Icon(Icons.Outlined.KeyboardArrowUp, say(R.string.to_top)) }
            IconButton({ vm.nudge(0f, .01f) }, Modifier.testTag("nudge-down")) { Icon(Icons.Outlined.KeyboardArrowDown, say(R.string.to_bottom)) }
            IconButton({ vm.nudge(0f, 0f, 1 / 1.05f) }, Modifier.testTag("nudge-smaller")) { Icon(Icons.Outlined.Remove, say(R.string.smaller)) }
            IconButton({ vm.nudge(0f, 0f, 1.05f) }, Modifier.testTag("nudge-larger")) { Icon(Icons.Outlined.Add, say(R.string.larger)) }
        }
    }
}

/** What is written in the scene besides the verses, each thing a layer of its own: held by a touch, and hidden or shown with the eye. */
@Composable
internal fun WrittenLayers(vm: RuttilatViewModel, p: StudioProject) {
    val display = p.metadataDisplay
    val opens = p.sound == null && p.startAyah == 1 && p.riwayah.basmalahApart(p.surahId) && !vm.televisionActive
    PanelCard {
        if (opens) LayerRow(say(R.string.basmalah), if (p.includeBasmalah) null else say(R.string.taken_out), false, p.includeBasmalah, "written-basmalah", null, !vm.timingLoading) { vm.setIncludeBasmalah(!p.includeBasmalah) }
        val parts = SceneParts.all - SceneParts.VERSE
        parts.filter { part -> part in listOf(SceneParts.SURAH, SceneParts.LATIN, SceneParts.AYAH, SceneParts.RECITER, SceneParts.TRANSLATION, SceneParts.DIVIDER) || display.shows(part) }.forEach { part ->
            val shown = if (part == SceneParts.TRANSLATION) p.translationEnabled || p.verseStyles.values.any { it.translationEnabled } else display.shows(part)
            LayerRow(scenePartName(part), null, part in vm.held, shown, "written-$part", if (part in besideIds && shown) ({ if (vm.holdsSeveral && part in vm.held) vm.letGoOf(part) else vm.selectSceneLayer(part) }) else null) {
                if (part == SceneParts.TRANSLATION) { if (p.translationResourceId == null && !shown) vm.showTranslation(SAHEEH) else vm.edit { now -> now.copy(translationEnabled = !shown, verseStyles = now.verseStyles.mapValues { it.value.copy(translationEnabled = !shown) }) }; if (!shown) vm.reloadProjectAnnotations() }
                else vm.edit { it.copy(metadataDisplay = it.metadataDisplay.show(part, !shown)) }
            }
        }
    }
}

/** Saheeh International, which Quran.com publishes. It serves where a translation is asked for and none was chosen yet. */
internal const val SAHEEH = 20

@Composable
private fun LayerRow(name: String, note: String?, held: Boolean, shown: Boolean, tag: String, onHold: (() -> Unit)?, enabled: Boolean = true, onEye: () -> Unit) =
    Row(Modifier.fillMaxWidth().partedInGroup().then(if (onHold != null) Modifier.clickable(role = Role.Button, onClick = onHold) else Modifier).testTag(tag).semantics { selected = held }.heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(if (tag == "written-translation") Icons.Outlined.Translate else Icons.Outlined.Badge, null, Modifier.size(20.dp), tint = if (held) Accent else Muted)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, color = if (held) Accent else if (shown) Ink else Muted)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        if (held) Icon(Icons.Outlined.Check, say(R.string.selected_mark), Modifier.size(20.dp), tint = Accent)
        IconButton(onEye, Modifier.testTag("$tag-eye"), enabled) { Icon(if (shown) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, say(if (shown) R.string.hide_layer else R.string.show_layer), tint = Muted) }
    }

/** How the name of the surah, its Latin line and the number are written, each way as a sample of itself. */
@Composable
internal fun FormatShelves(vm: RuttilatViewModel, p: StudioProject) {
    val display = p.metadataDisplay
    val ayah = (p.frames.getOrNull(vm.previewIndex) ?: p.frames.firstOrNull())?.words?.firstOrNull()?.ayahNumber?.takeIf { it > 0 } ?: p.startAyah
    for (part in listOf(SceneParts.SURAH, SceneParts.AYAH, SceneParts.LATIN)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(scenePartName(part), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            if (!display.shows(part)) TextButton({ vm.edit { it.copy(metadataDisplay = it.metadataDisplay.show(part, true)) } }, Modifier.heightIn(min = 48.dp).testTag("show-$part")) { Text(say(R.string.show_it)) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().testTag("formats-$part"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PartFormat.of(part).filter { part != SceneParts.SURAH || SurahLines.writes(p.surahId, it) }.forEach { format ->
                SampleCard(say(formatName(part, format)), display.shows(part) && display.spelled(p.surahId).formatOf(part) == format, "format-$part-${format.ifEmpty { "usual" }}", { vm.edit { it.copy(metadataDisplay = it.metadataDisplay.show(part, true).written(part, format)) } }) { FormatSample(p, part, format, ayah) }
            }
        }
    }
    Text(say(R.string.formats_note), style = MaterialTheme.typography.bodySmall, color = Muted)
}

private fun formatName(part: String, format: String): Int = when (part) {
    SceneParts.SURAH -> when (format) { PartFormat.PLAIN -> R.string.format_name_only; PartFormat.FINE -> R.string.format_fine; PartFormat.BOLD -> R.string.format_bold; else -> R.string.format_with_word }
    SceneParts.AYAH -> when (format) { PartFormat.WORD -> R.string.format_with_word; PartFormat.REFERENCE -> R.string.format_reference; PartFormat.ORNAMENT -> R.string.ornate_circle; PartFormat.BRACKETS -> R.string.brackets; else -> R.string.number }
    else -> when (format) { PartFormat.NAME -> R.string.format_name_only; PartFormat.MEANING -> R.string.format_meaning; else -> R.string.format_name_and_meaning }
}

@Composable
private fun FormatSample(p: StudioProject, part: String, format: String, ayah: Int) {
    val name = MushafStructure.surahName(p.surahId)
    when {
        part == SceneParts.SURAH && (format == PartFormat.FINE || format == PartFormat.BOLD) -> {
            val font = LabelFonts.of(if (format == PartFormat.FINE) LabelFonts.SURAH_FINE else LabelFonts.SURAH_BOLD)
            Text(SurahLines.calligraphy(p.surahId, format), fontFamily = remember(font) { FontFamily(Font(font)) }, fontSize = 34.sp, maxLines = 1, softWrap = false, color = Ink)
        }
        part == SceneParts.SURAH -> Text(if (format == PartFormat.PLAIN) name else say(R.string.surah_named, name), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
        part == SceneParts.LATIN -> Text(SurahLines.latinLine(p.surahId, format), style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr), textAlign = TextAlign.Center, maxLines = 2, autoSize = MaterialTheme.typography.bodyMedium.whole())
        format == PartFormat.ORNAMENT -> FromTheRight { Text("\u06DD" + ayahNumeral(ayah), fontFamily = remember { FontFamily(Font(R.font.uthmanic_hafs)) }, fontSize = 26.sp, maxLines = 1) }
        format == PartFormat.REFERENCE -> Text("${p.surahId}:$ayah", style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Ltr))
        format == PartFormat.BRACKETS -> Text("\uFD3F${numeral(ayah)}\uFD3E", style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Rtl))
        else -> Text(if (format == PartFormat.WORD) say(R.string.verse_numbered, numeral(ayah)) else numeral(ayah), style = MaterialTheme.typography.titleMedium)
    }
}
