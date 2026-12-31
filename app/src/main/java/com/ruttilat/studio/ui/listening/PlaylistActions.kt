package com.ruttilat.studio.ui.listening

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Files about to be deleted: one playlist's, all of them or only [tracks]. The playlist itself stays. */
internal data class FileRemoval(val playlist: ListeningPlaylist, val tracks: Set<ListeningTrackId>? = null)

/** One owner for adding, creating, renaming and deleting, shared by the hub and the full player. */
@Stable
internal class PlaylistActions {
    var addition by mutableStateOf<ListeningPlaylistAddition?>(null)
    var wholeReader by mutableStateOf<ListeningTrack?>(null)
    var creating by mutableStateOf(false)
    var renaming by mutableStateOf<ListeningPlaylist?>(null)
    var deleting by mutableStateOf<ListeningPlaylist?>(null)
    var removal by mutableStateOf<FileRemoval?>(null)

    fun add(tracks: List<ListeningTrack>, name: String? = null) {
        addition = if (name == null) ListeningPlaylistAddition(tracks) else ListeningPlaylistAddition(tracks, name)
    }

    fun removeFiles(playlist: ListeningPlaylist, tracks: Set<ListeningTrackId>? = null) { removal = FileRemoval(playlist, tracks) }

    /** A list without files is deleted at once and can be brought back. With files, the person first sees what goes with it. */
    fun delete(playlist: ListeningPlaylist, model: ListeningViewModel) {
        if (model.downloads.inventory[playlist.id].isNullOrEmpty()) model.deletePlaylist(playlist.id) {} else deleting = playlist
    }
}

@Composable
internal fun PlaylistActionDialogs(actions: PlaylistActions, model: ListeningViewModel, onSaved: (String) -> Unit, onDeleted: () -> Unit) {
    LaunchedEffect(actions.addition, actions.creating, actions.renaming, actions.deleting) { model.clearPlaylistWriteError() }
    actions.wholeReader?.let { track ->
        WholeReaderSheet(track, model, onDismiss = { actions.wholeReader = null }) { addition ->
            actions.wholeReader = null
            actions.addition = addition
        }
    }
    if (!actions.creating) actions.addition?.let { addition ->
        AddToPlaylistSheet(addition, model, onDismiss = { actions.addition = null }, onCreate = { actions.creating = true })
    }
    if (actions.creating || actions.renaming != null) PlaylistNameSheet(actions.renaming, actions.addition, model,
        onDismiss = { actions.creating = false; actions.renaming = null },
        onSaved = { id ->
            val renamed = actions.renaming != null
            actions.creating = false
            actions.renaming = null
            actions.addition = null
            if (!renamed) onSaved(id)
        })
    actions.deleting?.let { selected ->
        DeletePlaylistDialog(selected, model, onDismiss = { actions.deleting = null }, onDeleted = { actions.deleting = null; onDeleted() })
    }
    actions.removal?.let { removal -> RemoveFilesDialog(removal, model) { actions.removal = null } }
}
