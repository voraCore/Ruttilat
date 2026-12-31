package com.ruttilat.studio.ui.files

import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.ui.listening.voice
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Equalizer
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.DeviceRecording
import com.ruttilat.studio.ui.listening.DeviceRecordingLibrary
import com.ruttilat.studio.ui.listening.DeviceRecordingList
import com.ruttilat.studio.ui.listening.DeviceRecordingOrigin
import com.ruttilat.studio.ui.listening.ListeningPhase
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.ListeningTrackTitle
import com.ruttilat.studio.ui.listening.MenuEntry
import com.ruttilat.studio.ui.listening.PlaylistActionDialogs
import com.ruttilat.studio.ui.listening.PlaylistActions
import com.ruttilat.studio.ui.listening.PlaylistCover
import com.ruttilat.studio.ui.listening.VoiceTile
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.ui.listening.credits
import com.ruttilat.studio.ui.listening.displayTitle
import com.ruttilat.studio.ui.listening.downloadedRecordingCount
import com.ruttilat.studio.ui.listening.matchesListeningSearch
import com.ruttilat.studio.ui.listening.surahTitle
import com.ruttilat.studio.ui.listening.voices
import com.ruttilat.studio.ui.more.storedDownloadSize
import com.ruttilat.studio.ui.studio.UseInStudio

/** The files of one playlist, project or cycle: to hear them, take them elsewhere, or let some of them go. */
@Composable
internal fun DeviceGroupPage(group: DeviceRecordingList, library: DeviceRecordingLibrary, vm: RuttilatViewModel, onBack: () -> Unit, onOpenPlaylist: ((String) -> Unit)?, onDelete: (DeviceDeletion) -> Unit) {
    val listening = vm.listening
    val focus = LocalFocusManager.current
    val actions = remember { PlaylistActions() }
    val list = remember(group) { group.asPlaylist() }
    val tracks = list.tracks
    var search by rememberSaveable(group.key) { mutableStateOf("") }
    var picking by rememberSaveable(group.key) { mutableStateOf(false) }
    var chosen by rememberSaveable(group.key) { mutableStateOf(listOf<String>()) }
    val single = remember(list) { list.voices { null }.size == 1 }
    val visible = remember(group, search) { group.items.withIndex().filter { (_, item) -> matchesListeningSearch("${item.track.surahTitle} ${item.track.readerName} ${item.track.voice}", search, item.track.id.chapterId) } }
    val close = { picking = false; chosen = emptyList() }
    BackHandler(picking, close)
    val busy = vm.removingDeviceFiles || vm.offlineDeleting || vm.offlineBusy && group.origin == DeviceRecordingOrigin.CHAPTER_PACK ||
        vm.televisionLibraryState.busy && group.origin == DeviceRecordingOrigin.TELEVISION || listening.downloads.removingId == list.id
    // A playlist may play recordings that another place keeps. Only its own files are deleted from here.
    fun deletable(item: DeviceRecording) = group.origin != DeviceRecordingOrigin.PLAYER || item.track.id in listening.downloads.inventory[list.id].orEmpty()
    fun delete(items: List<DeviceRecording>) {
        val own = items.filter(::deletable).ifEmpty { return }
        if (own.size == group.items.size) { onDelete(group.deletion(library, vm)); return }
        val ids: Set<ListeningTrackId> = own.mapTo(hashSetOf()) { it.track.id }
        onDelete(DeviceDeletion(if (own.size == 1) say(R.string.delete_named, own.single().track.displayTitle()) else say(R.string.delete_item_question, downloadedRecordingCount(own.size)),
            say(R.string.they_deleted_from_device_only_other, storedDownloadSize(own.sumOf { it.bytes }), group.name)) { vm.removeDeviceRecordings(group, library, ids); close() })
    }
    Column(Modifier.widthIn(max = 900.dp).fillMaxSize().testTag("device-group-page")) {
        RuttilatTopBar(group.name, onBack, subtitle = "${group.origin.label} · ${group.summary(vm)}") {
            IconButton({ if (picking) close() else picking = true }, Modifier.testTag("device-pick")) { Icon(if (picking) Icons.Outlined.Close else Icons.Outlined.Checklist, if (picking) say(R.string.finish_selecting) else say(R.string.select_files)) }
        }
        LazyColumn(Modifier.weight(1f).testTag("device-list-recordings"), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("head") {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlaylistCover(list, listening, Modifier.size(92.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(remember(list) { list.voices { null }.credits() }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Button({ listening.playDownloaded(tracks) }, Modifier.heightIn(min = 48.dp).testTag("device-list-play"), contentPadding = PaddingValues(start = 14.dp, end = 20.dp)) { Icon(Icons.Filled.PlayArrow, null); Text(say(R.string.play_all), Modifier.padding(start = 6.dp)) }
                    }
                }
            }
            item("actions") {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (tracks.size > 1) Shortcut(Icons.Outlined.Shuffle, say(R.string.shuffle), "device-list-shuffle") { listening.playDownloaded(tracks.shuffled()) }
                    Shortcut(Icons.Outlined.Tv, say(R.string.quran_television), "device-list-tv") { vm.startTelevisionPlaylist(group.name, tracks) }
                    if (group.origin == DeviceRecordingOrigin.PLAYER) { if (onOpenPlaylist != null) Shortcut(Icons.Outlined.LibraryMusic, say(R.string.open_list), "device-open-playlist") { onOpenPlaylist(list.id) } }
                    else Shortcut(Icons.AutoMirrored.Outlined.PlaylistAdd, say(R.string.save_as_list), "device-save-playlist") { actions.add(tracks, group.name.take(80)); actions.creating = true }
                    if (group.items.any(::deletable)) Shortcut(Icons.Outlined.Delete, say(R.string.delete_files), "device-list-delete", !busy, true) { delete(group.items) }
                }
            }
            if (group.items.size > 7) item("search") { SearchField(search, { search = it }, say(R.string.surah_or_reciter), Modifier.padding(horizontal = 16.dp, vertical = 6.dp), onDone = focus::clearFocus) }
            if (visible.isEmpty()) item("none") { StateNotice(say(R.string.no_matching_file)) }
            itemsIndexed(visible, key = { _, entry -> entry.value.track.id.toString() }) { _, (index, item) ->
                val track = item.track
                val key = track.id.toString()
                val picked = key in chosen
                val fill by animateColorAsState(if (picking && picked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f) else Color.Transparent, label = "row")
                fun toggle() { chosen = if (picked) chosen - key else chosen + key }
                Row(Modifier.animateItem().fillMaxWidth().background(fill), verticalAlignment = Alignment.CenterVertically) {
                    val phase = listening.steadyPlayback.takeIf { it.track?.id == track.id }?.phase
                    val touch = if (picking) Modifier.toggleable(picked, role = Role.Checkbox) { toggle() }
                        else Modifier.combinedClickable(onClickLabel = if (phase == ListeningPhase.PLAYING) say(R.string.pause) else say(R.string.play), onLongClickLabel = say(R.string.select), onLongClick = { picking = true; toggle() },
                            onClick = { focus.clearFocus(); if (phase == ListeningPhase.PLAYING || phase == ListeningPhase.PAUSED) listening.playPause() else listening.playDownloaded(tracks, index) })
                    Row(Modifier.weight(1f).then(touch).heightIn(min = 68.dp).testTag("offline-recording-$key").padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        val chapter = track.id.chapterId.chapterOrdinal()
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            if (picking) Checkbox(picked, null)
                            else if (phase != null) Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) { Equalizer(phase == ListeningPhase.PLAYING, Modifier.size(20.dp)) }
                            else if (single && chapter != null) KhatimBadge(numeral(chapter))
                            else VoiceTile(track.voice, listening.portraitFor(track), track.personKey ?: track.readerName, Modifier.size(44.dp).clip(CircleShape))
                        }
                        Column(Modifier.weight(1f)) {
                            ListeningTrackTitle(track, MaterialTheme.typography.titleMedium, color = if (phase != null) MaterialTheme.colorScheme.primary else Color.Unspecified)
                            Text(listOf(track.voice, storedDownloadSize(item.bytes)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!picking) RowMenu(item, vm, actions, deletable(item) && !busy) { delete(listOf(item)) }
                }
            }
        }
        AnimatedVisibility(picking) {
            val picked = group.items.filter { it.track.id.toString() in chosen }
            Surface(Modifier.fillMaxWidth().testTag("device-pick-bar"), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ chosen = if (chosen.size == tracks.size) emptyList() else tracks.map { it.id.toString() } }, Modifier.heightIn(min = 48.dp).testTag("device-pick-all")) { Text(if (chosen.size == tracks.size) say(R.string.clear_selection) else say(R.string.select_all)) }
                    Text(if (picked.isEmpty()) "" else "${numeral(picked.size)} · ${storedDownloadSize(picked.sumOf { it.bytes })}", Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1)
                    IconButton({ actions.add(picked.map { it.track }) }, Modifier.size(48.dp), picked.isNotEmpty()) { Icon(Icons.AutoMirrored.Outlined.PlaylistAdd, say(R.string.add_selected_list)) }
                    IconButton({ delete(picked) }, Modifier.size(48.dp).testTag("device-delete-picked"), picked.any(::deletable) && !busy) { Icon(Icons.Outlined.Delete, say(R.string.delete_selected), tint = if (picked.any(::deletable) && !busy) MaterialTheme.colorScheme.error else Muted) }
                }
            }
        }
    }
    PlaylistActionDialogs(actions, listening, onSaved = {}, onDeleted = {})
}

@Composable
private fun Shortcut(icon: ImageVector, label: String, tag: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger && enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    OutlinedButton(onClick, Modifier.heightIn(min = 48.dp).testTag(tag), enabled, contentPadding = PaddingValues(start = 12.dp, end = 16.dp)) { Icon(icon, null, Modifier.size(20.dp), tint = ink); Text(label, Modifier.padding(start = 8.dp), color = ink, maxLines = 1) }
}

@Composable
private fun RowMenu(item: DeviceRecording, vm: RuttilatViewModel, actions: PlaylistActions, canDelete: Boolean, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val track = item.track
    val key = track.id.toString()
    Box(Modifier.padding(end = 4.dp)) {
        IconButton({ menu = true }, Modifier.size(48.dp).testTag("offline-recording-menu-$key")) { Icon(Icons.Outlined.MoreVert, say(R.string.options_for, track.displayTitle()), tint = Muted) }
        DropdownMenu(menu, { menu = false }) {
            MenuEntry(Icons.AutoMirrored.Outlined.PlaylistPlay, say(R.string.play_next)) { menu = false; vm.listening.playNext(listOf(track)) }
            MenuEntry(Icons.AutoMirrored.Outlined.PlaylistAdd, say(R.string.add_list)) { menu = false; actions.add(listOf(track)) }
            UseInStudio(track) { menu = false }
            MenuEntry(Icons.Outlined.Delete, say(R.string.delete_file), Modifier.testTag("offline-delete-recording-$key"), enabled = canDelete, danger = true) { menu = false; onDelete() }
        }
    }
}
