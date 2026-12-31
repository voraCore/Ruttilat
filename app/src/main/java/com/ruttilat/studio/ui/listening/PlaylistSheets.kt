package com.ruttilat.studio.ui.listening

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.trackCount
import com.ruttilat.studio.ui.more.storedDownloadSize

internal data class ListeningPlaylistAddition(val tracks: List<ListeningTrack>, val suggestedName: String? = null)

internal fun ListeningReader.playlistName() = name.take(80)

/** Every playlist with its own check: a recording can be in several, and a touch puts it in or takes it out. */
@Composable
internal fun AddToPlaylistSheet(addition: ListeningPlaylistAddition, model: ListeningViewModel, onDismiss: () -> Unit, onCreate: () -> Unit) {
    val state = model.playlists
    val wanted = remember(addition.tracks) { addition.tracks.mapTo(hashSetOf()) { it.id } }
    val first = addition.tracks.first()
    RuttilatSheet(onDismiss, title = say(R.string.add_list)) {
        Text(if (addition.tracks.size == 1) "${first.displayTitle()} · ${first.voice}" else "${trackCount(addition.tracks.size)} · ${first.voice}",
            Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        when (state) {
            ListeningLoad.Idle, ListeningLoad.Loading -> WorkingLine(say(R.string.opening_lists))
            is ListeningLoad.Error -> StateNotice(state.message, action = say(R.string.try_again), onAction = model::loadPlaylists)
            is ListeningLoad.Ready -> LazyColumn(Modifier.weight(1f, fill = false).testTag("add-to-playlists")) {
                item("new") {
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onCreate).heightIn(min = 64.dp).testTag("listening-new-playlist").padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                        Text(say(R.string.new_list), style = MaterialTheme.typography.titleMedium)
                    }
                }
                items(state.value, key = { it.id }) { playlist ->
                    val inside = playlist.tracks.count { it.id in wanted }
                    val check = if (inside == 0) ToggleableState.Off else if (inside == wanted.size) ToggleableState.On else ToggleableState.Indeterminate
                    Row(Modifier.fillMaxWidth().triStateToggleable(check, role = Role.Checkbox) { if (check == ToggleableState.On) model.removeTracks(playlist.id, wanted) else model.addTracks(playlist.id, addition.tracks) }
                        .heightIn(min = 68.dp).testTag("add-to-${playlist.id}").padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        PlaylistCover(playlist, model, Modifier.size(52.dp))
                        Column(Modifier.weight(1f)) {
                            Text(playlist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (check == ToggleableState.Indeterminate) say(R.string.holds, trackCount(playlist.tracks.size), numeral(inside), numeral(wanted.size)) else trackCount(playlist.tracks.size), style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        TriStateCheckbox(check, null)
                    }
                }
            }
        }
        model.playlistWriteError?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Button(onDismiss, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 52.dp).testTag("add-to-done")) { Text(say(R.string.done)) }
    }
}

@Composable
internal fun PlaylistNameSheet(existing: ListeningPlaylist?, addition: ListeningPlaylistAddition?, model: ListeningViewModel, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    var name by rememberSaveable(existing?.id, addition?.suggestedName) { mutableStateOf((existing?.name ?: addition?.suggestedName).orEmpty().take(80)) }
    val error = model.nameError(name, existing?.id)
    val ready = name.isNotBlank() && name.trim() != existing?.name && error == null && model.playlists is ListeningLoad.Ready
    val requester = remember { FocusRequester() }
    fun save() { if (ready) model.savePlaylist(name, existing?.id, addition?.tracks.orEmpty(), onSaved) }
    LaunchedEffect(Unit) { model.loadPlaylists(); runCatching { requester.requestFocus() } }
    RuttilatSheet(onDismiss, title = if (existing == null) say(R.string.new_list) else say(R.string.rename), scrolls = true) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (addition != null && existing == null) Text("${trackCount(addition.tracks.size)} · ${addition.tracks.first().voice}", style = MaterialTheme.typography.bodyMedium, color = Muted)
            OutlinedTextField(name, { if (it.length <= 80) name = it }, Modifier.fillMaxWidth().focusRequester(requester).testTag("listening-playlist-name"), label = { Text(say(R.string.list_name)) }, singleLine = true,
                isError = error != null, supportingText = error?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }))
            model.playlistWriteError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button({ save() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("listening-save-playlist"), ready) { Text(if (existing == null) say(R.string.create) else say(R.string.save)) }
        }
    }
}

/** The surahs one edition has, checked one by one or all together. What the playlist already holds is shown as such. */
@Composable
internal fun RecitationChecklist(reader: ListeningReader, playlist: ListeningPlaylist?, model: ListeningViewModel, onChooseAnother: () -> Unit, onDismiss: () -> Unit, wanted: List<Int>? = null, onDone: (List<ListeningTrack>) -> Unit) {
    LaunchedEffect(reader.key) { model.loadCatalogSource("quran.com"); model.loadReader(reader) }
    val state = model.recordingsForReader(reader)
    val published = (state as? ListeningLoad.Ready)?.value.orEmpty()
    // A ready list shows its own surahs, all of them taken, and any of them can be left out.
    val recordings = remember(published, wanted) { if (wanted == null) published else published.filter { it.id.ayahs == null && it.id.chapterId.chapterOrdinal() in wanted }.distinctBy { it.id.chapterId.chapterOrdinal() }.sortedBy { wanted.indexOf(it.id.chapterId.chapterOrdinal()) } }
    val present = remember(playlist?.tracks) { playlist?.tracks.orEmpty().mapTo(hashSetOf()) { it.id } }
    var picked by rememberSaveable(reader.key) { mutableStateOf(listOf<String>()) }
    var taken by rememberSaveable(reader.key) { mutableStateOf(false) }
    LaunchedEffect(recordings) { if (wanted != null && !taken && recordings.isNotEmpty()) { taken = true; picked = recordings.map { it.id.chapterId } } }
    var search by rememberSaveable(reader.key) { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val names = remember(model.catalog) { (model.catalog as? ListeningLoad.Ready)?.value?.chapters.orEmpty().associate { it.id to it.searchName } }
    val visible = remember(recordings, search, names) { recordings.filter { matchesListeningSearch("${it.surahTitle} ${names[it.id.chapterId].orEmpty()}", search, it.id.chapterId) } }
    val open = visible.filter { it.id !in present }.map { it.id.chapterId }
    val all = open.isNotEmpty() && picked.containsAll(open)
    RuttilatSheet(onDismiss, title = reader.voice) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(reader.editionLabel(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(onChooseAnother, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.change_reciter)) }
        }
        when (state) {
            ListeningLoad.Idle, ListeningLoad.Loading -> WorkingLine(say(R.string.loading_available_surahs), Modifier.padding(bottom = 24.dp))
            is ListeningLoad.Error -> StateNotice(state.message, action = say(R.string.try_again), onAction = { model.retryCatalogSource("quran.com"); model.loadReader(reader) })
            is ListeningLoad.Ready -> if (recordings.isEmpty()) StateNotice(say(R.string.edition_has_no_surah_recordings), action = say(R.string.change_reciter), onAction = onChooseAnother) else {
                if (recordings.size > 7) SearchField(search, { search = it }, say(R.string.surah_name_or_number), Modifier.padding(horizontal = 16.dp).testTag("checklist-search"), onDone = focus::clearFocus)
                Row(Modifier.fillMaxWidth().toggleable(all, enabled = open.isNotEmpty(), role = Role.Checkbox) { picked = if (it) (picked + open).distinct() else picked - open.toSet() }
                    .heightIn(min = 52.dp).testTag("checklist-all").padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (search.isBlank()) say(R.string.all_surahs) else say(R.string.all_results), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(numeral(open.size), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium, color = Muted)
                    Checkbox(all, null, enabled = open.isNotEmpty())
                }
                LazyColumn(Modifier.weight(1f, fill = false).testTag("recitation-checklist")) {
                    items(visible, key = { it.id.toString() }) { track ->
                        val inside = track.id in present
                        val on = inside || track.id.chapterId in picked
                        Row(Modifier.fillMaxWidth().toggleable(on, enabled = !inside, role = Role.Checkbox) { picked = if (it) picked + track.id.chapterId else picked - track.id.chapterId }
                            .heightIn(min = 60.dp).testTag("checklist-${track.id.chapterId}").padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            KhatimBadge(track.id.chapterId.chapterOrdinal()?.let(::numeral) ?: "•", size = 40.dp, selected = on && !inside)
                            Column(Modifier.weight(1f)) {
                                Text(track.surahTitle, style = MaterialTheme.typography.titleMedium, color = if (inside) Muted else MaterialTheme.colorScheme.onSurface)
                                if (inside) Text(say(R.string.list), style = MaterialTheme.typography.bodySmall, color = Muted)
                            }
                            Checkbox(on, null, enabled = !inside)
                        }
                    }
                }
                Button({ onDone(recordings.filter { it.id.chapterId in picked && it.id !in present }) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 52.dp).testTag("listening-playlist-confirm-add-reader"), picked.isNotEmpty()) {
                    Text(if (picked.isEmpty()) say(R.string.choose_one_or_more_surahs) else if (playlist == null) say(R.string.continue_with, trackCount(picked.size)) else say(R.string.add_count, trackCount(picked.size)))
                }
            }
        }
    }
}

/** From a single recitation to everything the same edition has. */
@Composable
internal fun WholeReaderSheet(track: ListeningTrack, model: ListeningViewModel, onDismiss: () -> Unit, onReady: (ListeningPlaylistAddition) -> Unit) {
    // A saved track keeps its exact edition even when its provider's directory has not been opened.
    val reader = remember(track) {
        ListeningReader(track.id.sourceId, track.sourceName, track.id.readerId, track.readerName, track.readerDetail, track.readerName,
            portraitUrl = track.portraitUrl, personKey = track.personKey ?: listeningPersonKey(track.readerName))
    }
    RecitationChecklist(reader, null, model, onChooseAnother = onDismiss, onDismiss) { onReady(ListeningPlaylistAddition(it, reader.playlistName())) }
}

@Composable
internal fun DeletePlaylistDialog(playlist: ListeningPlaylist, model: ListeningViewModel, onDismiss: () -> Unit, onDeleted: () -> Unit) {
    val stored = model.downloads.inventory[playlist.id].orEmpty()
    AlertDialog(onDismiss, title = { Text(say(R.string.delete_named, playlist.name)) },
        text = { Text(if (stored.isEmpty()) say(R.string.list_will_deleted_from_device) else say(R.string.delete_list_and_files, trackCount(stored.size), storedDownloadSize(stored.values.sum()))) },
        confirmButton = { TextButton({ model.deletePlaylist(playlist.id, onDeleted) }, Modifier.heightIn(min = 48.dp).testTag("listening-confirm-delete-playlist")) { Text(say(R.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.cancel)) } })
}

@Composable
internal fun RemoveFilesDialog(removal: FileRemoval, model: ListeningViewModel, onDismiss: () -> Unit) {
    val playlist = removal.playlist
    val files = model.downloads.inventory[playlist.id].orEmpty().filterKeys { removal.tracks == null || it in removal.tracks }
    val one = files.keys.singleOrNull()?.let { id -> playlist.tracks.firstOrNull { it.id == id } }
    AlertDialog(onDismiss, title = { Text(if (one != null) say(R.string.delete_file_question) else say(R.string.delete_files_question)) },
        text = {
            Text(say(R.string.deletes_from_device, if (one != null) say(R.string.file, one.displayTitle()) else trackCount(files.size), storedDownloadSize(files.values.sum())) +
                say(R.string.list_recitations_stay_play_from_internet_player, playlist.name))
        },
        confirmButton = { TextButton({ model.removeDownloads(playlist.id, removal.tracks); onDismiss() }, Modifier.heightIn(min = 48.dp).testTag("listening-confirm-remove-download"), files.isNotEmpty()) { Text(say(R.string.delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.cancel)) } })
}
