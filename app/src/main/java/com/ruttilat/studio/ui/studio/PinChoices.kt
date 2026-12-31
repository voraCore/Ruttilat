package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PinPeriod
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OptionField
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.ui.RuttilatViewModel

internal fun scenePartName(part: String): String = say(when (part) {
    SceneParts.VERSE -> R.string.repeat_verse; SceneParts.TRANSLATION -> R.string.translation; SceneParts.SURAH -> R.string.repeat_surah; SceneParts.LATIN -> R.string.latin_name; SceneParts.AYAH -> R.string.verse_number; SceneParts.DIVIDER -> R.string.dividing_line
    "page" -> R.string.detail_page; "juz" -> R.string.detail_juz; "hizb" -> R.string.detail_hizb; "rub" -> R.string.detail_quarter; "ruku" -> R.string.ruku; "manzil" -> R.string.manzil
    else -> R.string.reciters_name
})

/** What is written in the scene of this project now, in the order it is read. */
internal fun StudioProject.writtenParts(): List<String> = SceneParts.all.filter { part ->
    if (part == SceneParts.TRANSLATION) translationEnabled || verseStyles.values.any { it.translationEnabled } else metadataDisplay.shows(part) }

/** Everything written in the scene, each kept out of the entrance and the exit by itself. */
@Composable
internal fun PinTool(vm: RuttilatViewModel, p: StudioProject) {
    val parts = p.writtenParts()
    val pinned = p.metadataDisplay.pinned
    Text(say(R.string.pin_note), style = MaterialTheme.typography.bodySmall, color = Muted)
    PanelCard { PinRows(parts, pinned, "pin") { which, on -> vm.pinSceneParts(which, on) } }
}

/** Everything in the scene that can be held and moved: what is written, and the layers over it. */
internal fun StudioProject.standingThings(): Set<String> = buildSet {
    if (textLayerVisible && !textLayerLocked) { if (sound == null) add("verse"); addAll(writtenParts().filter { it in besideIds }) }
    addAll(mediaLayers.filter { it.visible && !it.locked && !it.needsRelink }.map { it.id })
}
internal fun StudioProject.pinnedParts(): List<String> = writtenParts().filter { it in metadataDisplay.pinned }

/** When what is pinned is seen: together, or each by itself. */
@Composable
internal fun PinnedTimes(vm: RuttilatViewModel, p: StudioProject) {
    val display = p.metadataDisplay
    val pinned = p.pinnedParts()
    if (pinned.isEmpty()) {
        Text(say(R.string.nothing_pinned), style = MaterialTheme.typography.bodySmall, color = Muted)
        PanelCard { PinRows(p.writtenParts(), display.pinned, "time-pin") { which, on -> vm.pinSceneParts(which, on) } }
        return
    }
    var chosen by rememberSaveable(p.id) { mutableStateOf(ALL_PINNED) }
    val part = chosen.takeIf { it in pinned } ?: ALL_PINNED
    val parts = if (part == ALL_PINNED) pinned else listOf(part)
    if (pinned.size > 1) OptionField(listOf(ALL_PINNED to say(R.string.all_pinned)) + pinned.map { it to scenePartName(it) }, part, "pin-time-part") { chosen = it }
    val period = parts.map(display::periodOf).distinct().singleOrNull()
    val length = p.durationMs()
    OptionBar(listOf(PinPeriod.RECITATION to say(R.string.with_the_recitation), PinPeriod.FILM to say(R.string.the_whole_video), PinPeriod.OWN to say(R.string.time_you_set)), period?.kind, "pin-time") { kind ->
        vm.showPinned(parts, if (kind == PinPeriod.OWN) PinPeriod(kind, p.frames.firstOrNull()?.startMs ?: 0, p.frames.lastOrNull()?.endMs ?: length) else PinPeriod(kind))
    }
    Text(say(when (period?.kind) { null -> R.string.pinned_times_differ; PinPeriod.RECITATION -> R.string.with_the_recitation_about; PinPeriod.FILM -> R.string.the_whole_video_about; else -> R.string.time_you_set_about }), style = MaterialTheme.typography.bodySmall, color = Muted)
    if (period?.kind != PinPeriod.OWN) return
    val total = length / 1000f
    fun set(change: PinPeriod) = vm.showPinned(parts, change)
    SettledSlider(say(R.string.enters_at), period.startMs / 1000f, 0f..(period.endMs / 1000f - .1f).coerceIn(.1f, total.coerceAtLeast(.1f)), say(R.string.seconds_suffix), "pin-time-start", .1f) { value -> set(period.copy(startMs = (value * 1000).toLong())) }
    SettledSlider(say(R.string.leaves_at), period.endMs / 1000f, (period.startMs / 1000f + .1f).coerceAtMost(total)..maxOf(total, period.endMs / 1000f), say(R.string.seconds_suffix), "pin-time-end", .1f) { value -> set(period.copy(endMs = (value * 1000).toLong())) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ set(period.copy(startMs = vm.timelineMs)) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("pin-starts-here"), vm.timelineMs < period.endMs - 100) { Text(say(R.string.starts_here)) }
        OutlinedButton({ set(period.copy(endMs = vm.timelineMs)) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("pin-ends-here"), vm.timelineMs > period.startMs + 100) { Text(say(R.string.ends_here)) }
    }
}
private const val ALL_PINNED = "all"

/** One switch for each part, after one for all of them. */
@Composable
internal fun PinRows(parts: List<String>, pinned: Set<String>, tag: String, onPin: (List<String>, Boolean) -> Unit) {
    if (parts.size > 1) {
        val all = pinned.containsAll(parts)
        WrittenRow(say(R.string.pin_all), null, all, "$tag-all", { onPin(parts, it) }, false, "", null)
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
    parts.forEach { part -> WrittenRow(scenePartName(part), null, part in pinned, "$tag-$part", { onPin(listOf(part), it) }, false, "", null) }
}
