package com.ruttilat.studio.ui.studio

import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import com.ruttilat.studio.data.keyNear
import com.ruttilat.studio.data.SoundTrack
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import com.ruttilat.studio.data.PinPeriod
import com.ruttilat.studio.data.drawn
import com.ruttilat.studio.data.ready
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.whole
import androidx.compose.ui.unit.em
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ruttilat.studio.R
import com.ruttilat.studio.data.FrameShape
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.StudioProjectCodec
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.effectiveEnd
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatEditorTheme
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.fadeThrough
import com.ruttilat.studio.design.tightRow
import com.ruttilat.studio.studio.editors.Carried
import com.ruttilat.studio.studio.editors.LaidText
import com.ruttilat.studio.studio.editors.PhoneExport
import com.ruttilat.studio.studio.editors.editorExport
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.own.KeepOwnSheet
import com.ruttilat.studio.studio.SoundExport
import com.ruttilat.studio.studio.SoundPackage
import com.ruttilat.studio.ui.television.StopTelevisionDialog
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun timelineTime(ms: Long): String = String.format(Locale.US, "%02d:%02d.%01d", ms / 60000, ms / 1000 % 60, ms / 100 % 10)

/**
 * The picture keeps one size from the first tool to the last. Timeline and tools share a fixed area below it, or beside it on a wide
 * window, and replace each other there.
 */
@Composable
fun StudioEditor(vm: RuttilatViewModel, repo: QuranRepository, scenePreview: (@Composable (Modifier) -> Unit)? = null) = RuttilatEditorTheme {
    val p = vm.editor ?: return@RuttilatEditorTheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val duration = p.durationMs()
    val shown = remember(p) { p.drawn() }
    val frame = shown.frames.getOrNull(vm.previewIndex.coerceIn(0, shown.frames.lastIndex.coerceAtLeast(0)))
    val surah = remember(repo, p.surahId) { repo.surahs.first { it.id == p.surahId }.name }
    var tool by rememberSaveable { mutableStateOf<EditorTool?>(null) }
    val properties = rememberSaveable(saver = androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<Int>, Int>(save = { it.toList() }, restore = { it.toMutableStateList() })) { List(EditorTool.entries.size) { 0 }.toMutableStateList() }
    var clip by rememberSaveable { mutableStateOf<String?>(null) }
    // What was scrolled stays scrolled: the shelf of tools when one is closed, and each tab of a tool when it is opened again.
    val shelf = rememberScrollState()
    val places = rememberSaveableStateHolder()
    val openTool = { next: EditorTool, property: Int? -> vm.openTool(); if (property != null) properties[next.ordinal] = property; tool = next }
    LaunchedEffect(tool) { if (tool != null) vm.openTool() else vm.saveTool() }
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) }
    /** Leaves the open tool, asking only when there is something to lose. */
    var stopping by rememberSaveable { mutableStateOf(false) }
    // The television ends with its editor, so that is asked about. A project is saved by itself.
    fun close() { if (vm.televisionActive) stopping = true else vm.closeEditor() }
    fun leaveTool(then: () -> Unit) {
        if (tool == null) then()
        else if (vm.toolChanged()) leaving = then
        else { vm.cancelTool(); tool = null; then() }
    }
    // A layer that was deleted or undone away is no longer held.
    LaunchedEffect(p.mediaLayers, p.mix.tracks) { if (clip != null && clip !in setOf(Clip.VERSE, Clip.SOUND, Clip.BACKGROUND) && Clip.partsOf(clip) == null && p.mediaLayers.none { it.id == clip } && p.mix.tracks.none { Clip.beside(it.id) == clip }) clip = null }
    SoundsBeside(vm, p)
    LaunchedEffect(p.metadataDisplay) { if (Clip.partsOf(clip) != null && p.pinnedClips().none { Clip.pinned(it) == clip }) clip = null }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var exporting by rememberSaveable { mutableStateOf(false) }
    var keeping by rememberSaveable { mutableStateOf(false) }
    var loop by rememberSaveable { mutableStateOf(false) }
    var timing by rememberSaveable { mutableStateOf<Int?>(null) }
    val timesWords = !vm.televisionActive && p.sourceWords.isNotEmpty() && p.sourceAudioComplete
    fun openTiming() { vm.stopPlayback(); loop = false; timing = frame?.words?.firstOrNull()?.ayahNumber ?: p.startAyah }

    LaunchedEffect(p.id) { if (p.includeRecitation && p.timingAudioUri == null && !vm.televisionActive) vm.loadExactTiming() }
    // Repeats the frame being shaped, so a change is judged without returning to the play button.
    LaunchedEffect(loop, vm.previewPlaying) {
        if (!loop || !vm.previewPlaying) return@LaunchedEffect
        val target = p.frames.getOrNull(vm.previewIndex) ?: return@LaunchedEffect
        snapshotFlow { vm.timelineMs }.collect { if (it >= target.endMs || it < target.startMs) vm.seekTimeline(target.startMs) }
    }
    // The system shows the photos and gives the app only the ones that were chosen, so no permission over the rest is needed.
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            vm.setBackgroundMedia(uri, context.contentResolver.getType(uri)?.startsWith("video/") == true, p.id)
        }
    }
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris -> if (uris.isNotEmpty()) vm.addMediaLayers(uris) }
    val relink = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.addMediaLayers(listOf(uri), vm.selectedLayerId) }
    val projectFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(StudioProjectCodec.encode(p)) } ?: error("save") } }
                .onSuccess { vm.message = say(R.string.project_file_saved_other_device_choose) }
                .onFailure { vm.message = say(R.string.project_file_could_not_saved) }
        }
    }
    val videoFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri -> if (uri != null) vm.export(uri) }
    val pictureFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri -> if (uri != null) vm.saveMoment(uri) }
    // An older phone lets an app write only where the person points.
    fun picture() { if (Build.VERSION.SDK_INT >= 29) vm.saveMoment() else pictureFile.launch("${p.title}.png") }
    fun make() { if (Build.VERSION.SDK_INT >= 29) vm.export() else videoFile.launch("${p.title}.mp4") }
    // The choice of sound waits here while the system asks for a place, even if the app is closed meanwhile.
    var wave by rememberSaveable { mutableStateOf(true) }
    var program by rememberSaveable { mutableStateOf("") }
    var laid by rememberSaveable { mutableStateOf(LaidText.FRAMES) }
    var carried by rememberSaveable { mutableStateOf(Carried.STYLED) }
    var sceneToo by rememberSaveable { mutableStateOf(false) }
    val soundFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> if (uri != null) vm.exportSound(SoundExport(uri, false, wave, editorExport(program), laid, carried, sceneToo)) }
    val phoneFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> if (uri != null) vm.exportSound(SoundExport(uri, false, wave, editorExport(program), laid, carried, sceneToo)) }
    val soundFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) vm.exportSound(SoundExport(uri, true, wave, editorExport(program), laid, carried, sceneToo)) }
    BackHandler(enabled = vm.exportProgress == null) { if (tool != null) leaveTool {} else if (clip != null) clip = null else close() }

    val media = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
    val picture: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.background(Color(0xFF05080A)).padding(horizontal = 8.dp, vertical = 6.dp).testTag("studio-preview-area"), contentAlignment = Alignment.Center) {
            if (!fullscreen) {
                if (scenePreview != null) scenePreview(Modifier.fillMaxSize())
                else StudioScenePreview(shown, frame, surah, { vm.timelineMs }, vm.previewPlaying, Modifier.fillMaxSize(), vm)
            }
            HeldBar(vm, Modifier.align(Alignment.TopCenter))
            EditorStatus(vm, Modifier.align(Alignment.BottomCenter))
        }
    }
    val bench: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.background(MaterialTheme.colorScheme.surface)) {
            Transport(vm, p, duration, loop, { loop = !loop }, { fullscreen = true })
            AnimatedContent(tool, Modifier.weight(1f).fillMaxWidth(), transitionSpec = { fadeThrough(false) }, label = "bench") { open ->
                if (open == null) places.SaveableStateProvider("timeline") { Column(Modifier.fillMaxSize()) {
                    MontageTimeline(vm, p, duration, clip, { clip = it }, Modifier.weight(1f).fillMaxWidth())
                    AnimatedContent(clip, transitionSpec = { (slideInVertically { it / 3 } + fadeIn()) togetherWith (slideOutVertically { it / 3 } + fadeOut()) }, label = "dock") { held ->
                        if (held == null) ToolDock(shelf, if (vm.televisionActive) null else timesWords, { openTiming() }, p.shape.takeIf { !vm.televisionActive }, { openTool(EditorTool.BACKGROUND, EditorTool.BACKGROUND.properties.lastIndex) }) { openTool(it, null) }
                        else ClipBar(vm, p, held, onClose = { clip = null }, onTool = openTool, onTiming = if (timesWords) ({ openTiming() }) else null, onMedia = { backgroundPicker.launch(media) }, onRelink = { relink.launch(media) })
                    }
                } } else Column(Modifier.fillMaxSize().testTag("editor-tool-panel").semantics { paneTitle = open.label }) {
                    InspectorHeader(vm, open, open.changesVerses(properties[open.ordinal]) && (open != EditorTool.CLARITY || vm.chosenTexts(p).any { it == com.ruttilat.studio.data.SceneParts.VERSE || it == com.ruttilat.studio.data.SceneParts.TRANSLATION && properties[open.ordinal] == 1 }), onCancel = { vm.cancelTool(); tool = null }, onSave = { vm.saveTool(); tool = null })
                    if (open.properties.size > 1) places.SaveableStateProvider("tabs-${open.name}") { PropertyTabs(open.properties, properties[open.ordinal], { properties[open.ordinal] = it }) }
                    val property = properties[open.ordinal]
                    key(open, property) { places.SaveableStateProvider("${open.name}-$property") {
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ToolContent(open, property, vm, p, surah, { backgroundPicker.launch(media) }, { mediaPicker.launch(media) }, { relink.launch(media) }, if (timesWords) ({ openTiming() }) else null)
                        }
                    } }
                }
            }
        }
    }
    Surface(Modifier.fillMaxSize().testTag("studio-editor"), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            EditorBar(vm, p, onClose = { leaveTool { close() } }, onExport = { leaveTool { vm.stopPlayback(); exporting = true } }, onPicture = { picture() })
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val width = maxWidth
                val height = maxHeight
                if (width > height) Row(Modifier.fillMaxSize()) {
                    picture(Modifier.weight(1f).fillMaxHeight())
                    bench(Modifier.width((width * .46f).coerceIn(320.dp, 460.dp)).fillMaxHeight())
                } else Column(Modifier.fillMaxSize()) {
                    picture(Modifier.weight(1f).fillMaxWidth())
                    bench(Modifier.height((height * .46f).coerceIn(292.dp, 430.dp)).fillMaxWidth())
                }
            }
        }
    }
    if (timing != null && timesWords) WordTimingPage(vm, p, timing ?: p.startAyah) { timing = null }
    leaving?.let { then ->
        AlertDialog({ leaving = null }, modifier = Modifier.testTag("leave-tool"), title = { Text(say(R.string.save_changes, tool?.label.orEmpty())) }, text = { Text(say(R.string.if_discard_them_project_returns_how)) },
            confirmButton = { TextButton({ leaving = null; vm.saveTool(); tool = null; then() }, Modifier.testTag("leave-tool-save")) { Text(say(R.string.save)) } },
            dismissButton = { TextButton({ leaving = null; vm.cancelTool(); tool = null; then() }, Modifier.testTag("leave-tool-discard")) { Text(say(R.string.discard)) } })
    }
    if (stopping) StopTelevisionDialog(vm.televisionPlaceName(), vm.keepsTelevisionPlace, vm::closeEditor) { stopping = false }
    if (exporting) ExportSheet(vm, p, onExport = { exporting = false; make() },
        onSaveProject = { exporting = false; projectFile.launch("${p.title}.json") },
        onSound = { chosen -> exporting = false; wave = chosen.wave; program = chosen.program.id; laid = chosen.laid; carried = chosen.carried; sceneToo = chosen.scene
            // The phone's own downloads need no choosing of a place, on every version that lets an app write there.
            if (chosen.program is PhoneExport && Build.VERSION.SDK_INT >= 29) vm.exportSound(SoundExport(null, true, chosen.wave, chosen.program, chosen.laid, chosen.carried, chosen.scene))
            else if (chosen.program is PhoneExport) phoneFile.launch(chosen.program.fileName(SoundPackage.nameOf(p)))
            else if (chosen.folder) soundFolder.launch(null) else soundFile.launch("${p.title}.zip") }, onTiming = { exporting = false; openTiming() }, onKeep = { exporting = false; keeping = true }, onDismiss = { exporting = false })
    if (keeping) KeepOwnSheet(vm, p) { keeping = false }
    if (fullscreen) Dialog({ fullscreen = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize().testTag("fullscreen-studio-preview"), color = Color.Black) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (scenePreview != null) scenePreview(Modifier.fillMaxSize()) else StudioScenePreview(shown, frame, surah, { vm.timelineMs }, vm.previewPlaying, Modifier.fillMaxSize(), vm)
                }
                val clock = vm.timelineMs.toFloat().coerceIn(0f, duration.toFloat())
                Slider(clock, { vm.scrubTimeline(it.toLong()) }, Modifier.padding(horizontal = 16.dp), valueRange = 0f..duration.toFloat().coerceAtLeast(1f), onValueChangeFinished = { vm.seekTimeline(vm.timelineMs) })
                Transport(vm, p, duration, loop, { loop = !loop }, { fullscreen = false }, expanded = true)
            }
        }
    }
}

@Composable
private fun EditorBar(vm: RuttilatViewModel, p: StudioProject, onClose: () -> Unit, onExport: () -> Unit, onPicture: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClose, Modifier.testTag("close-editor"), enabled = vm.exportProgress == null) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back_my_projects)) }
        // Three letters of a name say nothing: on a tight screen it is read in the menu instead.
        if (tightRow(360.dp)) Spacer(Modifier.weight(1f)) else Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.titleMedium.copy(lineHeight = 1.25.em), maxLines = 2, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.titleMedium.whole(.75f))
            Text(when {
                vm.televisionActive -> say(R.string.television_session)
                vm.savingProject -> say(R.string.saving)
                !vm.timingLoading && p.frames.isNotEmpty() && p.timingSource !in setOf("quran-api", "quran-mixed-api") -> say(R.string.estimated_timing_preview)
                else -> say(R.string.saved_on_your_device)
            }, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1)
        }
        IconButton(vm::undo, Modifier.testTag("editor-undo"), enabled = vm.canUndo) { Icon(Icons.AutoMirrored.Outlined.Undo, say(R.string.undo)) }
        IconButton(vm::redo, Modifier.testTag("editor-redo"), enabled = vm.canRedo) { Icon(Icons.AutoMirrored.Outlined.Redo, say(R.string.redo)) }
        Box {
            IconButton({ menu = true }, Modifier.testTag("editor-menu")) { Icon(Icons.Outlined.MoreVert, say(R.string.editor_options)) }
            DropdownMenu(menu, { menu = false }) {
                if (tightRow(360.dp)) Text(p.title, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
                if (!vm.televisionActive) {
                    DropdownMenuItem({ Text(say(R.string.hold_several)) }, { menu = false; vm.holdSeveral(!vm.holdsSeveral) }, Modifier.testTag("menu-hold-several"), leadingIcon = { Icon(Icons.Outlined.SelectAll, null) }, trailingIcon = { if (vm.holdsSeveral) Icon(Icons.Outlined.Check, say(R.string.selected_mark)) })
                    DropdownMenuItem({ Text(say(R.string.save_moment_picture)) }, { menu = false; onPicture() }, Modifier.testTag("save-moment"), leadingIcon = { Icon(Icons.Outlined.Image, null) },
                        enabled = p.ready && !vm.timingLoading && !p.backgroundNeedsRelink && p.mediaLayers.none { it.needsRelink } && p.mix.tracks.none { it.needsRelink && !it.muted } && vm.exportProgress == null)
                    if (p.shape == FrameShape.PORTRAIT) DropdownMenuItem({ Column { Text(say(R.string.safe_area)); Text(say(R.string.safe_area_about), style = MaterialTheme.typography.bodySmall, color = Muted) } }, { menu = false; vm.showSafeArea(!vm.safeArea) }, Modifier.testTag("safe-area"),
                        leadingIcon = { Icon(Icons.Outlined.CropFree, null) }, trailingIcon = { if (vm.safeArea) Icon(Icons.Outlined.Check, say(R.string.selected_mark)) })
                    HorizontalDivider()
                }
                Text(say(R.string.preview_quality), Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = Muted)
                listOf(360 to say(R.string.fast), 720 to say(R.string.balanced), 1080 to say(R.string.high)).forEach { (value, label) ->
                    DropdownMenuItem({ Text(label) }, { menu = false; vm.edit { it.copy(previewResolution = value) } }, Modifier.testTag("preview-resolution-$value"),
                        trailingIcon = { if (p.previewResolution == value) Icon(Icons.Outlined.Check, say(R.string.selected_mark)) })
                }
                if (vm.televisionActive) {
                    HorizontalDivider()
                    DropdownMenuItem({ Text(say(R.string.back_television_screen)) }, { menu = false; vm.showTelevision() }, Modifier.testTag("return-to-television"), leadingIcon = { Icon(Icons.Outlined.Tv, null) })
                    DropdownMenuItem({ Text(say(R.string.stop_television)) }, { menu = false; onClose() })
                }
            }
        }
        if (!vm.televisionActive) Button(onExport, Modifier.padding(start = 4.dp, end = 8.dp).heightIn(min = 44.dp).testTag("open-export"), enabled = vm.exportProgress == null, contentPadding = PaddingValues(horizontal = if (tightRow()) 10.dp else 16.dp)) { Text(say(R.string.export), maxLines = 1, softWrap = false) }
    }
}

@Composable
private fun EditorStatus(vm: RuttilatViewModel, modifier: Modifier) {
    val problem = vm.timingError ?: vm.playbackError
    val waiting = when {
        problem != null -> null
        vm.timingDownload != null -> say(R.string.downloading_recitation, numeral(vm.timingDownload ?: 0))
        vm.audioPreparing && vm.audioTotalPages > 1 -> say(R.string.preparing_sound_studio, numeral(vm.audioPreparedPages), numeral(vm.audioTotalPages))
        vm.audioPreparing && vm.audioTotalPages == 1 -> say(R.string.preparing_sound)
        vm.timingLoading -> say(R.string.preparing_recitation_word_timing)
        vm.playbackBuffering && vm.previewPlaying -> say(R.string.preparing_sound)
        else -> null
    }
    if (problem == null && waiting == null) return
    Surface(modifier.padding(8.dp).widthIn(max = 480.dp).testTag("editor-status"), shape = MaterialTheme.shapes.small, color = if (problem != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (waiting != null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(problem ?: waiting.orEmpty(), Modifier.weight(1f, fill = false).padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            if (problem != null) TextButton({ if (vm.timingError != null) vm.loadExactTiming() else vm.playPlayback() }) { Text(say(R.string.try_again)) }
        }
    }
}

@Composable
private fun Transport(vm: RuttilatViewModel, p: StudioProject, duration: Long, loop: Boolean, onLoop: () -> Unit, onFullscreen: () -> Unit, expanded: Boolean = false) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ vm.selectFrame((vm.previewIndex - 1).coerceAtLeast(0)) }, Modifier.testTag("previous-frame"), enabled = vm.previewIndex > 0) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, say(R.string.previous_frame)) }
        FilledIconButton({
            if (vm.previewPlaying) vm.stopPlayback() else if (p.includeRecitation && p.timingAudioUri == null) vm.loadExactTiming() else vm.playPlayback()
        }, Modifier.size(48.dp).testTag("editor-play"), enabled = !vm.timingLoading) { Icon(if (vm.previewPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (vm.previewPlaying) say(R.string.stop_preview) else say(R.string.play_preview)) }
        IconButton({ vm.selectFrame((vm.previewIndex + 1).coerceAtMost(p.frames.lastIndex)) }, Modifier.testTag("next-frame"), enabled = vm.previewIndex < p.frames.lastIndex) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, say(R.string.next_frame)) }
        Text(if (tightRow(360.dp)) timelineTime(vm.timelineMs) else "${timelineTime(vm.timelineMs)} / ${timelineTime(duration)}", Modifier.weight(1f).padding(horizontal = if (tightRow()) 0.dp else 8.dp).testTag("editor-clock"), style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr), color = Muted, maxLines = 1)
        IconToggleButton(loop, { onLoop() }, Modifier.testTag("loop-frame")) { Icon(Icons.Outlined.RepeatOne, if (loop) say(R.string.stop_repeating_frame) else say(R.string.repeat_frame), tint = if (loop) Accent else Muted) }
        IconButton(onFullscreen, Modifier.testTag("expand-studio-preview")) { Icon(if (expanded) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, if (expanded) say(R.string.back_editor) else say(R.string.full_screen)) }
    }
}

/** What can be done with the clip that is held. Every handle and long press on the timeline has its button here. */
@Composable
private fun ClipBar(vm: RuttilatViewModel, p: StudioProject, clip: String, onClose: () -> Unit, onTool: (EditorTool, Int?) -> Unit, onTiming: (() -> Unit)?, onMedia: () -> Unit, onRelink: () -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("clip-bar"), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClose, Modifier.padding(start = 4.dp).testTag("clip-close")) { Icon(Icons.Outlined.KeyboardArrowDown, say(R.string.end_clip_selection)) }
        VerticalDivider(Modifier.height(32.dp))
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp)) {
            when (clip) {
                Clip.VERSE -> {
                    val frame = p.frames.getOrNull(vm.previewIndex)
                    DockButton(say(R.string.split_here), Icons.Outlined.ContentCut, "clip-split", vm.splitPoint() != null, onClick = vm::splitAtPlayhead)
                    DockButton(say(R.string.merge_next), Icons.AutoMirrored.Outlined.MergeType, "clip-merge", vm.previewIndex < p.frames.lastIndex, onClick = vm::mergeSelectedFrame)
                    DockButton(say(R.string.one_word_less), Icons.Outlined.Remove, "clip-less", (frame?.wordCount ?: 0) > 1) { frame?.let { vm.setSelectedWordCount(it.wordCount - 1) } }
                    DockButton(say(R.string.one_word_more), Icons.Outlined.Add, "clip-more", vm.previewIndex < p.frames.lastIndex) { frame?.let { vm.setSelectedWordCount(it.wordCount + 1) } }
                    DockButton(say(R.string.frame_words), Icons.Outlined.Checklist, "clip-frame-words", frame?.words?.isNotEmpty() == true) { vm.wordsOfFrame = frame?.id; onTool(EditorTool.WORDS, 1) }
                    DockButton(say(R.string.word_timing), Icons.Outlined.TouchApp, "clip-timing", onTiming != null) { onTiming?.invoke() }
                    DockButton(say(R.string.text), EditorTool.TEXT.icon, "clip-text") { onTool(EditorTool.TEXT, 0) }
                    DockButton(EditorTool.CLARITY.label, EditorTool.CLARITY.icon, "clip-clarity") { onTool(EditorTool.CLARITY, null) }
                    DockButton(say(R.string.following_word), Icons.Outlined.Highlight, "clip-words") { onTool(EditorTool.MOTION, 0) }
                    DockButton(say(R.string.appearing), EditorTool.MOTION.icon, "clip-motion") { onTool(EditorTool.MOTION, 1) }
                }
                Clip.SOUND -> {
                    DockButton(say(R.string.reciter), Icons.Outlined.RecordVoiceOver, "clip-reciter") { onTool(EditorTool.SOUND, 0) }
                    DockButton(say(R.string.voice_treatment), Icons.Outlined.Equalizer, "clip-voice") { onTool(EditorTool.SOUND, 1) }
                    DockButton(say(R.string.other_sounds), Icons.Outlined.Audiotrack, "clip-sounds") { onTool(EditorTool.SOUND, 2) }
                    DockButton(say(R.string.start_and_end), Icons.Outlined.Timer, "clip-padding") { onTool(EditorTool.SOUND, 3) }
                }
                Clip.BACKGROUND -> {
                    DockButton(say(R.string.scenes), Icons.Outlined.Landscape, "clip-scenes") { onTool(EditorTool.BACKGROUND, 0) }
                    DockButton(say(R.string.your_file), Icons.Outlined.PermMedia, "clip-media", onClick = onMedia)
                    DockButton(say(R.string.colour), Icons.Outlined.Palette, "clip-colour") { onTool(EditorTool.BACKGROUND, 1) }
                    DockButton(say(R.string.background_colours), Icons.Outlined.InvertColors, "clip-grade") { onTool(EditorTool.BACKGROUND, 3) }
                    DockButton(say(R.string.dimming_motion), Icons.Outlined.Tonality, "clip-dim") { onTool(EditorTool.BACKGROUND, 4) }
                }
                else -> Clip.besideOf(clip)?.let { id -> p.mix.tracks.firstOrNull { it.id == id } }?.let { sound ->
                    DockButton(say(R.string.sound_volume), Icons.Outlined.Tune, "clip-sound") { vm.heldTrack = sound.id; onTool(EditorTool.SOUND, 2) }
                    DockButton(say(R.string.starts_here), Icons.AutoMirrored.Outlined.Login, "clip-start", vm.timelineMs < p.durationMs() - 500) { vm.changeTrack(sound.id) { it.movedTo(vm.timelineMs) } }
                    DockButton(say(R.string.ends_here), Icons.AutoMirrored.Outlined.Logout, "clip-end", vm.timelineMs > sound.startMs + SoundTrack.LEAST_MS && vm.timelineMs < sound.endIn(p.durationMs())) { vm.changeTrack(sound.id) { if (it.loops) it.copy(endMs = vm.timelineMs) else it.copy(untilMs = it.fromMs + vm.timelineMs - it.startMs) } }
                    DockButton(say(if (sound.muted) R.string.show_sound else R.string.hide_sound), if (sound.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp, "clip-mute") { vm.changeTrack(sound.id) { it.copy(muted = !it.muted) } }
                    DockButton(say(R.string.delete), Icons.Outlined.Delete, "clip-delete", danger = true) { vm.removeTrack(sound.id); onClose() }
                } ?: Clip.partsOf(clip)?.let { parts ->
                    val span = p.pinnedSpan(parts)
                    DockButton(say(R.string.starts_here), Icons.AutoMirrored.Outlined.Login, "clip-start", vm.timelineMs < span.last - 100) { vm.showPinned(parts, PinPeriod(PinPeriod.OWN, vm.timelineMs, span.last)) }
                    DockButton(say(R.string.ends_here), Icons.AutoMirrored.Outlined.Logout, "clip-end", vm.timelineMs > span.first + 100) { vm.showPinned(parts, PinPeriod(PinPeriod.OWN, span.first, vm.timelineMs)) }
                    DockButton(say(R.string.with_the_recitation), EditorTool.SOUND.icon, "clip-with-recitation", p.metadataDisplay.periodOf(parts.first()).kind != PinPeriod.RECITATION) { vm.showPinned(parts, PinPeriod()) }
                    DockButton(say(R.string.timing), Icons.Outlined.Timer, "clip-time") { onTool(EditorTool.LABELS, 5) }
                    DockButton(say(R.string.details), EditorTool.LABELS.icon, "clip-details") { onTool(EditorTool.LABELS, 0) }
                } ?: p.mediaLayers.firstOrNull { it.id == clip }?.let { layer ->
                    if (layer.words != null) {
                        var writing by rememberSaveable(layer.id) { mutableStateOf(false) }
                        DockButton(say(R.string.edit_words), Icons.Outlined.Edit, "clip-words-text") { writing = true }
                        if (writing) WordsDialog(layer.words.text, { writing = false }) { said -> writing = false; vm.changeWords(layer.id) { it.copy(text = said) } }
                    }
                    if (layer.needsRelink) DockButton(say(R.string.link_again), Icons.Outlined.Link, "clip-relink", onClick = onRelink)
                    DockButton(say(R.string.starts_here), Icons.AutoMirrored.Outlined.Login, "clip-start", !layer.locked && vm.timelineMs < layer.effectiveEnd(p) - 100) { vm.trimLayerToPlayhead(clip, true) }
                    DockButton(say(R.string.ends_here), Icons.AutoMirrored.Outlined.Logout, "clip-end", !layer.locked && vm.timelineMs > layer.startMs + 100) { vm.trimLayerToPlayhead(clip, false) }
                    DockButton(say(R.string.position), Icons.Outlined.OpenWith, "clip-place", !layer.locked) { onTool(EditorTool.LAYERS, 1) }
                    DockButton(say(R.string.layer_movement), Icons.Outlined.Animation, "clip-movement", !layer.locked) { onTool(EditorTool.LAYERS, 2) }
                    if (!layer.locked) layer.keyNear(vm.timelineMs).let { here -> DockButton(say(if (here == null) R.string.keep_place else R.string.drop_place), if (here == null) Icons.Outlined.AddCircleOutline else Icons.Outlined.RemoveCircleOutline, "clip-place-here") { vm.stopPlayback(); if (here == null) vm.keepPlace(layer.id) else vm.dropPlace(layer.id, here.atMs) } }
                    DockButton(say(R.string.timing), Icons.Outlined.Timer, "clip-time") { onTool(EditorTool.LAYERS, 3) }
                    DockButton(say(R.string.make_copy), Icons.Outlined.ContentCopy, "clip-copy") { vm.duplicateLayer(clip) }
                    DockButton(if (layer.visible) say(R.string.hide) else say(R.string.show), if (layer.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, "clip-visible") { vm.toggleSceneLayer(clip) }
                    DockButton(if (layer.locked) say(R.string.unlock) else say(R.string.lock), if (layer.locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, "clip-lock") { vm.toggleSceneLayerLock(clip) }
                    DockButton(say(R.string.delete), Icons.Outlined.Delete, "clip-delete", danger = true) { vm.removeLayer(clip); onClose() }
                }
            }
        }
    }
}

@Composable
internal fun DockButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val tint = when { !enabled -> Muted.copy(alpha = .4f); danger -> MaterialTheme.colorScheme.error; else -> Ink }
    Column(Modifier.clip(MaterialTheme.shapes.small).clickable(enabled, role = Role.Button, onClick = onClick).widthIn(min = 68.dp).heightIn(min = 64.dp).padding(8.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(24.dp), tint = tint)
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (enabled && !danger) Muted else tint, maxLines = 1)
    }
}

@Composable
private fun ToolDock(scroll: ScrollState, timing: Boolean?, onTiming: () -> Unit, shape: FrameShape?, onShape: () -> Unit, onTool: (EditorTool) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 6.dp, vertical = 4.dp).testTag("editor-tool-tabs")) {
        EditorTool.entries.forEach { tool ->
            DockButton(tool.label, tool.icon, "tool-${tool.name.lowercase()}") { onTool(tool) }
            if (tool == EditorTool.BACKGROUND && shape != null) DockButton(say(R.string.size_of_video), shape.icon, "open-shape", onClick = onShape)
            if (tool == EditorTool.WORDS && timing != null) DockButton(say(R.string.word_timing), Icons.Outlined.TouchApp, "open-word-timing", timing, onClick = onTiming)
        }
    }
}

/** The two ways out of a tool frame what it is and whom it changes. Where the words need more room than there is, whom it changes has a line of its own. */
@Composable
private fun InspectorHeader(vm: RuttilatViewModel, tool: EditorTool, scoped: Boolean, onCancel: () -> Unit, onSave: () -> Unit) {
    val scope = listOf("all" to say(R.string.all_verses), "verse" to if (vm.selectedEffectAyah == 0) say(R.string.basmalah) else say(R.string.verse_numbered, numeral(vm.selectedEffectAyah)))
    val (cancel, save) = say(R.string.cancel) to say(R.string.save)
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val whom: @Composable () -> Unit = { OptionBar(scope, if (vm.editsAllVerses) "all" else "verse", "scope", Modifier.widthIn(max = 640.dp)) { vm.editsAllVerses = it == "all" } }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val apart = scoped && with(LocalDensity.current) {
            fun wide(text: String) = measurer.measure(text, style, maxLines = 1).size.width.toDp()
            wide(cancel) + wide(save) + scope.maxOf { wide(it.second) } + 148.dp > maxWidth
        }
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onCancel, Modifier.heightIn(min = 48.dp).testTag("cancel-tool"), contentPadding = PaddingValues(horizontal = 12.dp)) { Text(cancel, maxLines = 1) }
                // The tabs below already say which tool this is, so whom it changes takes the title's place.
                if (scoped && !apart) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Box(Modifier.widthIn(max = 240.dp)) { whom() } }
                else Text(tool.label, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 1, autoSize = MaterialTheme.typography.titleMedium.whole())
                Button(onSave, Modifier.heightIn(min = 44.dp).testTag("save-tool"), contentPadding = PaddingValues(horizontal = 18.dp)) { Text(save, maxLines = 1) }
            }
            if (apart) Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { whom() }
        }
    }
}
