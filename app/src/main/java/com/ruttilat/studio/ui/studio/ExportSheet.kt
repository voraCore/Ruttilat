package com.ruttilat.studio.ui.studio

import androidx.compose.runtime.produceState
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.TextButton
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.ruttilat.studio.studio.SceneMedia
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.studio.ExportQuality
import com.ruttilat.studio.studio.SoundPackage
import com.ruttilat.studio.studio.editors.Carried
import com.ruttilat.studio.studio.editors.EditorExport
import com.ruttilat.studio.studio.editors.EditorPlace
import com.ruttilat.studio.studio.editors.LaidText
import com.ruttilat.studio.studio.editors.PhoneExport
import com.ruttilat.studio.studio.editors.editorExports
import com.ruttilat.studio.studio.editors.hasPicture
import com.ruttilat.studio.studio.editors.pictureLeftBehind
import com.ruttilat.studio.ui.RuttilatViewModel
import kotlin.math.roundToInt

/** Every reason that would stop an export, in the words of the step that removes it. */
internal fun exportBlockers(vm: RuttilatViewModel, p: StudioProject): List<String> = buildList {
    if (vm.timingLoading) add(say(R.string.recitation_still_being_prepared))
    else if (p.frames.isEmpty() && p.sound == null) add(say(R.string.load_recitation_timing_from_sound_tool))
    else if (p.includeRecitation && !p.sourceAudioComplete) add(say(R.string.recitation_still_being_downloaded))
    if (vm.fontLoading) add(say(R.string.font_still_being_prepared))
    if (vm.translationsLoading) add(say(R.string.translation_still_being_loaded))
    if (p.backgroundNeedsRelink) add(say(R.string.link_background_file_again))
    if (p.mediaLayers.any { it.needsRelink }) add(say(R.string.link_layer_files_again_or_delete))
}

@Composable
internal fun ExportSheet(vm: RuttilatViewModel, p: StudioProject, onExport: () -> Unit, onSaveProject: () -> Unit, onSound: (PackageChoice) -> Unit, onTiming: () -> Unit, onKeep: () -> Unit, onDismiss: () -> Unit) {
    val blockers = exportBlockers(vm, p)
    var sound by rememberSaveable { mutableStateOf(false) }
    RuttilatSheet(onDismiss, Modifier.testTag("export-sheet"), title = say(R.string.export)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Without verses there are no times to hand over beside the video.
            if (p.includeRecitation && p.sound == null) PageTabs(listOf(say(R.string.video), say(R.string.sound_and_timing)), if (sound) 1 else 0, { sound = it == 1 }, tags = listOf("export-video", "export-sound"))
            if (sound) {
                Plate(Modifier.fillMaxWidth().testTag("keep-in-ruttilat"), onKeep, onClickLabel = say(R.string.keep_in_ruttilat), color = MaterialTheme.colorScheme.surfaceContainerHigh, padding = PaddingValues(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconSeat(Icons.Outlined.SaveAlt)
                        Column(Modifier.weight(1f)) {
                            Text(say(R.string.keep_in_ruttilat), style = MaterialTheme.typography.titleSmall)
                            Text(say(R.string.keep_in_ruttilat_short), style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        ForwardMark()
                    }
                }
                SoundExportOptions(vm, p, onSound, onTiming)
            } else {
                Text(say(R.string.quality), style = MaterialTheme.typography.titleSmall)
                OptionBar((ExportQuality.offered + p.exportResolution).distinct().map { it.toString() to ExportQuality.resolutionLabel(it) }, p.exportResolution.toString(), "export-resolution") { value -> vm.edit { it.copy(exportResolution = value.toInt()) } }
                Text(ExportQuality.about(p.exportResolution), Modifier.testTag("export-quality-about"), style = MaterialTheme.typography.bodySmall, color = Muted)
                Text(say(R.string.frames_per_second), style = MaterialTheme.typography.titleSmall)
                OptionBar(ExportQuality.frameRates.map { it.toString() to numeral(it) }, p.exportFrameRate.toString(), "export-frame-rate") { value -> vm.edit { it.copy(exportFrameRate = value.toInt()) } }
                Plate(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    val estimate = ExportQuality.estimate(p.durationMs(), p.exportResolution, p.exportFrameRate, p.includeRecitation)
                    Text(say(R.string.seconds, p.shape.label, amount(p.durationMs() / 1000f)), style = MaterialTheme.typography.titleMedium)
                    Text(if (p.sourceAudioComplete) say(if (android.os.Build.VERSION.SDK_INT >= 29) R.string.estimated_size else R.string.estimated_size_choose, amount((estimate.estimatedBytes / 100_000f).roundToInt() / 10f)) else say(R.string.size_estimated_once_recitation_ready),
                        style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.testTag("export-size-estimate"))
                }
                blockers.forEach { reason ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(20.dp), tint = Gold)
                        Text(reason, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Button(onExport, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("export-project"), enabled = blockers.isEmpty() && vm.exportProgress == null) {
                    Icon(Icons.Outlined.MovieCreation, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.make_video))
                }
                TextButton(onSaveProject, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("save-project-file")) { Text(say(R.string.save_project_file_move_another_device)) }
            }
        }
    }
}

/** What was chosen for the package, before its place is asked for. */
internal class PackageChoice(val folder: Boolean, val wave: Boolean, val program: EditorExport, val laid: LaidText, val carried: Carried, val scene: Boolean)

/** What is in the package, how exact its times are, and where it goes. */
@Composable
private fun SoundExportOptions(vm: RuttilatViewModel, p: StudioProject, onSound: (PackageChoice) -> Unit, onTiming: () -> Unit) {
    val length = p.durationMs()
    val long = length > SoundPackage.LONGEST_WAVE_MS
    var placeId by rememberSaveable { mutableStateOf(EditorPlace.PHONE.stored) }
    val place = EditorPlace.entries.first { it.stored == placeId }
    val offered = editorExports.filter { it.place == place }
    var phoneId by rememberSaveable { mutableStateOf(editorExports.first { it.place == EditorPlace.PHONE }.id) }
    var computerId by rememberSaveable { mutableStateOf(editorExports.first { it.place == EditorPlace.COMPUTER }.id) }
    val program = offered.firstOrNull { it.id == if (place == EditorPlace.PHONE) phoneId else computerId } ?: offered.first()
    val phone = program as? PhoneExport
    val name = say(program.label)
    // A phone is given the smaller file, and a computer the sound as it was recorded.
    var compact by rememberSaveable(place) { mutableStateOf(place == EditorPlace.PHONE) }
    val wave = program.takesWave && !compact && !long
    // A project that marks the word that is heard keeps doing it.
    var wantedLay by rememberSaveable { mutableStateOf(if (p.textEffects.wordStyle in setOf("color", "trail", "bloom", "glow", "fill")) LaidText.FOLLOWED else LaidText.FRAMES) }
    var wantedLook by rememberSaveable { mutableStateOf(Carried.FULL) }
    val laid = wantedLay.takeIf { it in program.lays } ?: LaidText.FRAMES
    val carried = wantedLook.takeIf { it in program.carries } ?: program.carries.last()
    var wantsScene by rememberSaveable { mutableStateOf(true) }
    val picture = p.hasPicture && !p.backgroundNeedsRelink && p.mediaLayers.none { it.needsRelink }
    val scene = program.takesScene && picture && wantsScene
    // Only what the package takes matters here: a missing picture or font does not stop it.
    val refused = program.refuses(p)
    val blocker = when {
        vm.timingLoading -> say(R.string.recitation_still_being_prepared)
        p.frames.isEmpty() -> say(R.string.load_recitation_timing_from_sound_tool)
        !p.sourceAudioComplete -> say(R.string.recitation_still_being_downloaded)
        refused != null -> say(refused, name)
        else -> null
    }
    val whole = remember(p.frames) { p.frames.flatMap { it.words }.groupBy { it.ayahNumber }.count { (_, words) -> words.zipWithNext().any { (a, b) -> a.startMs == b.startMs && a.endMs == b.endMs } } }
    val ready = blocker == null && vm.exportProgress == null
    val context = LocalContext.current
    val behind by produceState(ExportQuality.estimate(length, p.exportResolution, p.exportFrameRate, false).estimatedBytes, p.backgroundVideoUri, p.backgroundImageUri, p.mediaLayers) { value = withContext(Dispatchers.IO) { SceneMedia(context, p).bytes() } }
    @Composable fun Told(text: String, tag: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.testTag(tag))
    Text(say(R.string.sound_and_timing_about), style = MaterialTheme.typography.bodyMedium)
    Text(say(R.string.opens_in), style = MaterialTheme.typography.titleSmall)
    PageTabs(listOf(say(R.string.on_the_phone), say(R.string.on_the_computer), say(R.string.files_for_any_program)), place.ordinal, { placeId = EditorPlace.entries[it].stored }, tags = EditorPlace.entries.map { "export-place-${it.stored}" })
    if (offered.size > 1) OptionBar(offered.map { it.id to say(it.label) }, program.id, "export-program") { if (place == EditorPlace.PHONE) phoneId = it else computerId = it }
    Told(say(program.about), "program-about")
    if (phone != null) Steps(phone, name) else Told(say(R.string.guide_in_package), "guide-in-package")
    if (program.lays.isNotEmpty()) {
        Text(say(R.string.what_is_carried), style = MaterialTheme.typography.titleSmall)
        OptionBar(program.carries.map { much -> much.stored to say(when (much) { Carried.TEXT -> R.string.carried_text; Carried.STYLED -> R.string.carried_styled; Carried.FULL -> R.string.carried_full }) }, carried.stored, "carried") { chosen -> wantedLook = Carried.entries.first { it.stored == chosen } }
        Told(say(when (carried) { Carried.TEXT -> R.string.carried_text_about; Carried.STYLED -> R.string.carried_styled_about; Carried.FULL -> R.string.carried_full_about }), "carried-about")
        Text(say(R.string.text_on_timeline), style = MaterialTheme.typography.titleSmall)
        OptionBar(program.lays.map { way -> way.stored to say(when (way) { LaidText.FRAMES -> R.string.laid_frames; LaidText.FOLLOWED -> R.string.laid_followed; LaidText.WORDS -> R.string.laid_words }) }, laid.stored, "text-layers") { chosen -> wantedLay = LaidText.entries.first { it.stored == chosen } }
        Told(say(when (laid) { LaidText.FRAMES -> R.string.laid_frames_about; LaidText.FOLLOWED -> R.string.laid_followed_about; LaidText.WORDS -> R.string.laid_words_about }), "text-layers-about")
    }
    if (program.takesScene && picture) ToggleRow(say(R.string.with_the_background), wantsScene, { wantsScene = it }, Modifier.testTag("export-scene"), say(R.string.with_the_background_about))
    if (program.takesWave) {
        Text(say(R.string.sound), style = MaterialTheme.typography.titleSmall)
        OptionBar(listOf("wav" to "WAV", "m4a" to "M4A"), if (wave) "wav" else "m4a", "sound-format") { compact = it == "m4a" }
        Told(say(when { long -> R.string.sound_too_long_for_wave; wave -> R.string.wave_about; else -> R.string.compact_about }), "sound-format-about")
    }
    Plate(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(say(when { phone != null -> R.string.project_sound_font; program.lays.isNotEmpty() -> R.string.project_sound_font_guide; else -> R.string.captions_markers_data_font_guide }), style = MaterialTheme.typography.titleSmall)
        val bytes = (if (wave) SoundPackage.waveBytes(length) else SoundPackage.compactBytes(length)) + 700_000 + if (scene) behind else 0
        Told(say(R.string.about_megabytes_at_most, amount((bytes / 100_000f).roundToInt() / 10f)), "sound-size")
    }
    val left = ((if (scene) emptyList() else pictureLeftBehind(p)) + program.leftBehind(p, carried)).distinct()
    if (left.isNotEmpty()) Row(Modifier.fillMaxWidth().testTag("left-behind"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.Info, null, Modifier.size(20.dp), tint = Gold)
        Column(Modifier.weight(1f)) {
            Text(say(R.string.not_carried_to, name), style = MaterialTheme.typography.titleSmall)
            Text(left.joinToString(say(R.string.list_separator)) { say(it) }, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (blocker == null && whole > 0) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Info, null, Modifier.size(20.dp), tint = Gold)
            Text(say(R.string.some_verses_have_no_word_times, numeral(whole)), Modifier.weight(1f).testTag("verses-without-words"), style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(onTiming, Modifier.heightIn(min = 48.dp).testTag("time-words-first")) { Text(say(R.string.time_words_first)) }
    }
    if (blocker != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(20.dp), tint = Gold)
        Text(blocker, Modifier.testTag("export-blocker"), style = MaterialTheme.typography.bodyMedium)
    }
    fun choice(folder: Boolean) = PackageChoice(folder, wave, program, laid, carried, scene)
    if (phone != null) Button({ onSound(choice(true)) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("save-phone-project"), enabled = ready) {
        Icon(Icons.Outlined.SaveAlt, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.save_project_of, name))
    } else {
        Button({ onSound(choice(false)) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("save-sound-file"), enabled = ready) {
            Icon(Icons.Outlined.FolderZip, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.save_one_zip_file))
        }
        OutlinedButton({ onSound(choice(true)) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("save-sound-folder"), enabled = ready) {
            Icon(Icons.Outlined.CreateNewFolder, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.save_folder_of_files))
        }
    }
    if (place == EditorPlace.PHONE) Told(say(R.string.capcut_on_the_phone), "capcut-on-the-phone")
}

/** What is done in the program to open the project, one step under another. */
@Composable
internal fun Steps(program: PhoneExport, name: String) = Column(Modifier.fillMaxWidth().testTag("program-steps"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(say(R.string.how_it_opens), style = MaterialTheme.typography.titleSmall)
    program.steps.forEachIndexed { index, step ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(numeral(index + 1), Modifier.widthIn(min = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Gold)
            Text(say(step, name), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
