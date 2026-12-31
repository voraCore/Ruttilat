package com.ruttilat.studio.ui.own

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.OwnPlace
import com.ruttilat.studio.data.OwnRecitation
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TimingWork
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.spokenName
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.EmptyPage
import com.ruttilat.studio.design.EmptyScene
import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.partedInGroup
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.MenuEntry
import com.ruttilat.studio.ui.listening.VoiceTile
import com.ruttilat.studio.ui.listening.downloadedRecordingCount
import com.ruttilat.studio.ui.listening.timecode
import com.ruttilat.studio.ui.more.storedDownloadSize
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val OwnPlace.label: String get() = say(when (this) { OwnPlace.STUDIO -> R.string.studio; OwnPlace.PLAYER -> R.string.player; OwnPlace.TELEVISION -> R.string.television })
private val OwnPlace.icon: ImageVector get() = when (this) { OwnPlace.STUDIO -> Icons.Outlined.MovieCreation; OwnPlace.PLAYER -> Icons.Outlined.Headphones; OwnPlace.TELEVISION -> Icons.Outlined.Tv }
private fun Set<OwnPlace>.named() = OwnPlace.entries.filter { it in this }.joinToString(say(R.string.list_separator)) { it.label }

/** The way into what a person kept for one section, or what this is for while there is nothing in it. It is a row of a group. */
@Composable
internal fun OwnContentDoor(vm: RuttilatViewModel, place: OwnPlace?, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val kept by vm.ownContent.items.collectAsState()
    val here = kept.orEmpty().filter { place == null || place in it.places }
    val begun by vm.timingWorks.items.collectAsState()
    val works = if (place == null || place == OwnPlace.STUDIO) begun.orEmpty().size else 0
    val line = listOfNotNull("${downloadedRecordingCount(here.size)} · ${storedDownloadSize(here.sumOf { it.bytes })}".takeIf { here.isNotEmpty() },
        "${say(R.string.unfinished_timing)}: ${numeral(works)}".takeIf { works > 0 }).joinToString(" · ").ifEmpty { say(R.string.own_content_about) }
    RuttilatRow(say(R.string.own_content), modifier.testTag("own-content-${place?.stored ?: "files"}"), line, leading = { IconSeat(Icons.Outlined.InsertDriveFile) }, trailing = { ForwardMark() }, onClick = onOpen)
}

/** Every recitation a person kept with its times: those of one section, or of all of them where [place] is null. */
@Composable
internal fun OwnContentPage(vm: RuttilatViewModel, place: OwnPlace?, onBack: () -> Unit, onOpenPlayer: () -> Unit = {}) {
    val kept by vm.ownContent.items.collectAsState()
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var placing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val all = kept.orEmpty()
    val here = all.filter { place == null || place in it.places }
    val elsewhere = all - here.toSet()
    val begun by vm.timingWorks.items.collectAsState()
    val works = if (place == null || place == OwnPlace.STUDIO) begun.orEmpty() else emptyList()
    var dropping by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().testTag("own-content-page"), horizontalAlignment = Alignment.CenterHorizontally) {
        RuttilatTopBar(say(R.string.own_content), onBack, place?.label)
        LazyColumn(Modifier.widthIn(max = 900.dp).fillMaxSize().testTag("own-content-list"), contentPadding = PaddingValues(bottom = 28.dp)) {
            if (kept == null) item("reading") { WorkingLine(say(R.string.reading_saved_files)) }
            if (works.isNotEmpty()) item("unfinished") { GroupLabel(say(R.string.unfinished_timing)) }
            items(works, key = { "work-${it.id}" }) { work -> UnfinishedCard(work, vm, Modifier.animateItem().padding(horizontal = 16.dp, vertical = 6.dp)) { dropping = work.id } }
            if (works.isNotEmpty() && here.isNotEmpty()) item("finished") { GroupLabel(say(R.string.own_content)) }
            if (kept != null && here.isEmpty() && works.isEmpty()) item("empty") { EmptyPage(EmptyScene.RIBBON, say(R.string.own_content_empty), say(R.string.own_content_how)) }
            items(here, key = { it.id }) { item ->
                OwnCard(item, vm, place, Modifier.animateItem().arrive(here.indexOf(item).coerceAtMost(6)).padding(horizontal = 16.dp, vertical = 6.dp), onOpenPlayer,
                    onRename = { renaming = item.id }, onPlaces = { placing = item.id }, onDelete = { deleting = item.id })
            }
            if (elsewhere.isNotEmpty() && place != null) {
                item("elsewhere") { GroupLabel(say(R.string.own_content_elsewhere)) }
                items(elsewhere, key = { it.id }) { item ->
                    Plate(Modifier.animateItem().fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("own-elsewhere-${item.id}"), padding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp)) {
                        Told(item, vm, Modifier)
                        Text(say(R.string.own_content_shown_in, item.places.named()), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Muted)
                        TextButton({ vm.placeOwn(item.id, item.places + place) }, Modifier.heightIn(min = 48.dp).testTag("own-add-${item.id}")) { Text(say(R.string.own_content_add_here)) }
                    }
                }
            }
        }
    }
    works.firstOrNull { it.id == dropping }?.let { work ->
        AlertDialog({ dropping = null }, title = { Text(say(R.string.delete_named, work.name())) }, text = { Text(say(R.string.delete_timing_about)) },
            confirmButton = { TextButton({ dropping = null; vm.deleteTiming(work.id) }, Modifier.heightIn(min = 48.dp).testTag("confirm-delete-timing")) { Text(say(R.string.delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ dropping = null }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.cancel)) } })
    }
    all.firstOrNull { it.id == renaming }?.let { item ->
        var title by rememberSaveable(item.id) { mutableStateOf(item.title) }
        fun rename() { if (title.isNotBlank()) { vm.renameOwn(item.id, title); renaming = null } }
        AlertDialog({ renaming = null }, title = { Text(say(R.string.rename)) },
            text = { OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth().testTag("own-name"), singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { rename() }) },
            confirmButton = { TextButton(::rename, Modifier.heightIn(min = 48.dp).testTag("own-save-name"), enabled = title.isNotBlank()) { Text(say(R.string.save)) } }, dismissButton = { TextButton({ renaming = null }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.cancel)) } })
    }
    all.firstOrNull { it.id == placing }?.let { item ->
        RuttilatSheet({ placing = null }, Modifier.testTag("own-places"), title = say(R.string.own_content_where), scrolls = true) {
            OwnPlace.entries.forEach { one ->
                val on = one in item.places
                // The last one stays: a recitation in no section could not be found again.
                ToggleRow(one.label, on, { vm.placeOwn(item.id, if (it) item.places + one else item.places - one) }, Modifier.testTag("own-place-${one.stored}"), icon = one.icon, enabled = !on || item.places.size > 1)
            }
            Text(say(R.string.own_content_last_place), Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 24.dp), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
    all.firstOrNull { it.id == deleting }?.let { item ->
        AlertDialog({ deleting = null }, title = { Text(say(R.string.delete_named, item.title)) }, text = { Text(say(R.string.own_content_delete_about, storedDownloadSize(item.bytes))) },
            confirmButton = { TextButton({ deleting = null; vm.deleteOwn(item.id) }, Modifier.heightIn(min = 48.dp).testTag("own-confirm-delete")) { Text(say(R.string.delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleting = null }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.cancel)) } })
    }
}

private fun TimingWork.name() = "${say(R.string.surah_named, MushafStructure.surahName(surahId))} ${numeral(first)}" + if (last > first) "–${numeral(last)}" else ""

/** Verses that were begun to be timed and are not all timed yet. */
@Composable
private fun UnfinishedCard(work: TimingWork, vm: RuttilatViewModel, modifier: Modifier, onDelete: () -> Unit) = Plate(modifier.fillMaxWidth().testTag("unfinished-${work.id}"), padding = PaddingValues(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 10.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(work.name(), style = MaterialTheme.typography.titleMedium)
            Text(spokenName(work.reader), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            val bytes by produceState(0L, work) { value = withContext(Dispatchers.IO) { vm.timingWorks.bytes(work) } }
            Text(say(R.string.verses_timed_of, numeral(work.layers.placed), numeral(work.layers.layers.size)) + if (bytes > 0) " · ${storedDownloadSize(bytes)}" else "", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        IconButton(onDelete, Modifier.size(48.dp).testTag("delete-timing")) { Icon(Icons.Outlined.Delete, say(R.string.delete_named, work.name()), tint = Muted) }
    }
    Act(Icons.Outlined.Timer, say(R.string.continue_timing), "continue-timing") { vm.continueTiming(work) }
}

/** What it is: its name, who recites, which verses and for how long, and how closely the text follows. */
@Composable
private fun Told(item: OwnRecitation, vm: RuttilatViewModel, modifier: Modifier, actions: @Composable () -> Unit = {}) = Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    val voice = spokenName(item.reader)
    VoiceTile(voice, vm.listening.portraitFor(item.track()), item.reader, Modifier.size(56.dp).clip(MaterialTheme.shapes.small))
    Column(Modifier.weight(1f)) {
        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(voice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val verses = if (item.firstAyah == item.lastAyah) say(R.string.verse_numbered, numeral(item.firstAyah)) else say(R.string.verses_range, numeral(item.firstAyah), numeral(item.lastAyah))
        Text(listOf(say(R.string.surah_named, MushafStructure.surahName(item.surahId)), verses, timecode(item.durationMs).numerals()).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Muted)
        Text(listOfNotNull(say(if (item.timesWords) R.string.word_by_word else R.string.verse_by_verse), say(R.string.own_content_timed_by_you).takeIf { item.timedByHand }, item.riwayah.shortLabel.takeIf { item.riwayah != Riwayah.HAFS }).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = Muted)
    }
    actions()
}

@Composable
private fun OwnCard(item: OwnRecitation, vm: RuttilatViewModel, place: OwnPlace?, modifier: Modifier, onOpenPlayer: () -> Unit, onRename: () -> Unit, onPlaces: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val current = vm.listening.playback.track?.id?.let { it.sourceId == item.track().id.sourceId && it.readerId.substringBefore('-') == item.id } == true
    val playing = current && vm.listening.steadyPlayback.showsPause
    Plate(modifier.fillMaxWidth().testTag("own-${item.id}"), padding = PaddingValues(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 10.dp)) {
        Told(item, vm, Modifier) {
            Box {
                IconButton({ menu = true }, Modifier.size(48.dp).testTag("own-menu-${item.id}")) { Icon(Icons.Outlined.MoreVert, say(R.string.options_downloads, item.title), tint = Muted) }
                DropdownMenu(menu, { menu = false }) {
                    MenuEntry(Icons.Outlined.DriveFileRenameOutline, say(R.string.rename), Modifier.testTag("own-rename")) { menu = false; onRename() }
                    MenuEntry(Icons.Outlined.Timer, say(R.string.edit_verse_timing), Modifier.testTag("own-time-anew")) { menu = false; vm.timeAnew(item) }
                    MenuEntry(Icons.Outlined.Widgets, say(R.string.own_content_where), Modifier.testTag("own-where")) { menu = false; onPlaces() }
                    if (place != null && item.places.size > 1) MenuEntry(Icons.Outlined.RemoveCircleOutline, say(R.string.own_content_remove_here), Modifier.testTag("own-remove-here")) { menu = false; vm.placeOwn(item.id, item.places - place) }
                    MenuEntry(Icons.Outlined.Delete, say(R.string.own_content_delete), Modifier.testTag("own-delete"), danger = true) { menu = false; onDelete() }
                }
            }
        }
        Row(Modifier.padding(top = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            when (place) {
                OwnPlace.STUDIO -> Act(Icons.Outlined.MovieCreation, say(R.string.new_video), "own-open-${item.id}", !vm.projectOpening) { vm.createProject(item) }
                OwnPlace.PLAYER -> Act(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, say(if (playing) R.string.pause else R.string.play), "own-open-${item.id}") {
                    if (current) vm.listening.playPause() else { vm.listening.play(listOf(item.track())); onOpenPlayer() } }
                OwnPlace.TELEVISION -> Act(Icons.Outlined.Tv, say(R.string.show_on_television), "own-open-${item.id}") { vm.startTelevisionPlaylist(item.title, listOf(item.track())) }
                null -> Unit
            }
            Text(if (place == null) say(R.string.own_content_shown_in, item.places.named()) + " · " + storedDownloadSize(item.bytes) else storedDownloadSize(item.bytes), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

@Composable
private fun Act(icon: ImageVector, label: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) =
    FilledTonalButton(onClick, Modifier.heightIn(min = 48.dp).testTag(tag), enabled, contentPadding = PaddingValues(start = 12.dp, end = 18.dp)) { Icon(icon, null, Modifier.size(22.dp)); Text(label, Modifier.padding(start = 8.dp)) }

/** Keeps the recitation of the open project: under what name, and in which sections. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeepOwnSheet(vm: RuttilatViewModel, p: StudioProject, onDismiss: () -> Unit) {
    val kept by vm.ownContent.items.collectAsState()
    val before = kept.orEmpty().firstOrNull { it.projectId == p.id && it.surahId == p.surahId }
    var title by rememberSaveable(before?.id) { mutableStateOf(before?.title ?: p.title) }
    var places by remember(before?.id) { mutableStateOf(before?.places ?: OwnPlace.entries.toSet()) }
    val blocker = when {
        vm.timingLoading -> say(R.string.recitation_still_being_prepared)
        !p.sourceAudioComplete || p.sourceWords.isEmpty() -> say(R.string.recitation_still_being_downloaded)
        else -> null
    }
    val ready = blocker == null && !vm.keepingOwn && title.isNotBlank() && places.isNotEmpty()
    RuttilatSheet({ if (!vm.keepingOwn) onDismiss() }, Modifier.testTag("keep-own"), title = say(R.string.keep_in_ruttilat), scrolls = true) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(say(R.string.keep_in_ruttilat_about), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth().testTag("keep-own-name"), label = { Text(say(R.string.own_content_name)) }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
            Text(say(R.string.own_content_where), style = MaterialTheme.typography.titleSmall)
            RowGroup(Modifier.clip(MaterialTheme.shapes.small), MaterialTheme.colorScheme.surfaceContainerHigh) {
                OwnPlace.entries.forEach { one ->
                    Row(Modifier.fillMaxWidth().partedInGroup().toggleable(one in places, role = Role.Checkbox) { places = if (it) places + one else places - one }.testTag("keep-own-${one.stored}").heightIn(min = 52.dp).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(one.icon, null, Modifier.size(22.dp), tint = Muted)
                        Text(one.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Checkbox(one in places, null)
                    }
                }
            }
            val size by produceState(0L, p.sourceAudioPages) { value = withContext(Dispatchers.IO) { p.sourceAudioPages.sumOf { page -> Uri.parse(page.uri).path?.let { File(it).length() } ?: 0L } } }
            if (size > 0) Text(storedDownloadSize(size), style = MaterialTheme.typography.bodySmall, color = Muted)
            if (before != null) Text(say(R.string.own_content_kept_before), Modifier.testTag("kept-before"), style = MaterialTheme.typography.bodyMedium)
            if (blocker != null) StateNotice(blocker)
            vm.keepOwnError?.let { StateNotice(it) }
            Button({ vm.keepOwn(title, places, before, onDismiss) }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("keep-own-save"), enabled = ready) {
                if (vm.keepingOwn) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.SaveAlt, null)
                Text(say(if (before == null) R.string.save else R.string.own_content_update), Modifier.padding(start = 8.dp))
            }
            if (before != null) OutlinedButton({ vm.keepOwn(title, places, null, onDismiss) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("keep-own-another"), enabled = ready) { Text(say(R.string.own_content_another)) }
        }
    }
}
