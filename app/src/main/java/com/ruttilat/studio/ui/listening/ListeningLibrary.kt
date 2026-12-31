package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.design.whole
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.EmptyPage
import com.ruttilat.studio.design.EmptyScene
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.ProgressRing
import com.ruttilat.studio.design.StartingPoint
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.pressScale
import com.ruttilat.studio.design.trackCount
import com.ruttilat.studio.ui.more.storedDownloadSize

/** The listener's own lists, each under the faces of its reciters, below one door to everything kept on the device. */
@Composable
internal fun ListeningLibrary(model: ListeningViewModel, actions: PlaylistActions, onOpen: (String) -> Unit, onFromReader: () -> Unit, onReady: () -> Unit, onDownloads: () -> Unit, own: @Composable () -> Unit = {}) {
    val state = model.playlists
    val grid = rememberLazyGridState()
    LazyVerticalGrid(GridCells.Adaptive(132.dp), Modifier.widthIn(max = 1200.dp).fillMaxSize().testTag("listening-playlists"), grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item("doors", span = { GridItemSpan(maxLineSpan) }) { RowGroup(Modifier.overMargin()) { FilesDoor(model, onDownloads); own() } }
        when (state) {
            ListeningLoad.Idle, ListeningLoad.Loading -> item("loading", span = { GridItemSpan(maxLineSpan) }) { WorkingLine(say(R.string.opening_lists)) }
            is ListeningLoad.Error -> item("error", span = { GridItemSpan(maxLineSpan) }) {
                StateNotice(state.message, action = say(R.string.try_again), onAction = model::loadPlaylists)
            }
            is ListeningLoad.Ready -> {
                val lists = state.value
                if (lists.isEmpty()) item("empty", span = { GridItemSpan(maxLineSpan) }) { NoPlaylists(onCreate = { actions.creating = true }, onFromReader, onReady) }
                else {
                    item("title", span = { GridItemSpan(maxLineSpan) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(say(R.string.lists), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                            Text(numeral(lists.size), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = Muted)
                            OutlinedButton({ actions.creating = true }, Modifier.heightIn(min = 48.dp).testTag("listening-create-playlist"), contentPadding = PaddingValues(start = 12.dp, end = 16.dp)) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(20.dp)); Text(say(R.string.new_list), Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                    item("ways", span = { GridItemSpan(maxLineSpan) }) {
                        Row { TextButton(onReady, Modifier.heightIn(min = 48.dp).testTag("ready-lists")) { Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(20.dp)); Text(say(R.string.ready_lists), Modifier.padding(start = 6.dp)) } }
                    }
                    items(lists, key = { it.id }) { playlist ->
                        PlaylistTile(playlist, model, actions, Modifier.animateItem().arrive(lists.indexOf(playlist).coerceAtMost(6)), onOpen)
                    }
                }
            }
        }
    }
}

/** What is on the device, and what is arriving now. */
@Composable
private fun FilesDoor(model: ListeningViewModel, onOpen: () -> Unit) {
    val downloads = model.downloads
    val lists = (model.playlists as? ListeningLoad.Ready)?.value.orEmpty()
    val stored = remember(lists, downloads.inventory) { lists.flatMap { downloads.inventory[it.id].orEmpty().entries }.associate { it.key to it.value } }
    val running = downloads.progress
    RuttilatRow(say(R.string.downloaded_files), Modifier.testTag("listening-downloads-open"), when {
        running != null -> say(R.string.downloading_item, running.track.displayTitle(), numeral(running.completed), numeral(running.total))
        downloads.held && downloads.waiting.isNotEmpty() -> say(R.string.download_paused)
        stored.isEmpty() -> say(R.string.everything_ruttilat_saved_device)
        else -> say(R.string.from_lists, trackCount(stored.size), storedDownloadSize(stored.values.sum()))
    }, leading = {
        if (running != null) {
            val share = running.share()
            ProgressRing(share ?: 0f, Modifier.size(44.dp), stroke = 4.dp) { Text(share?.let { say(R.string.percent, numeral((it * 100).toInt())) } ?: "…", style = MaterialTheme.typography.labelSmall) }
        } else IconSeat(Icons.Outlined.DownloadForOffline)
    }, trailing = { ForwardMark() }, onClickLabel = say(R.string.open_downloaded_files), onClick = onOpen)
}

/** The finished recordings and the arriving one as a single share of the request. */
@Composable
internal fun ListeningDownloadProgress.share(): Float? {
    val transfer by transfer.progress.collectAsState()
    transfer.fraction?.let { return it.coerceIn(0f, 1f) }
    if (measuring || total == 0) return null
    return ((completed + (transfer.activePercent ?: 0) / 100f) / total).coerceIn(0f, 1f)
}

@Composable
private fun NoPlaylists(onCreate: () -> Unit, onFromReader: () -> Unit, onReady: () -> Unit) {
    EmptyPage(EmptyScene.COVERS, say(R.string.first_list), say(R.string.gathers_recitations_from_any_reciter_plays), margin = 0.dp) { RowGroup(Modifier.overMargin()) {
        StartingPoint(Icons.Outlined.RecordVoiceOver, say(R.string.surahs_one_reciter), say(R.string.choose_reciter_then_surahs_want), Modifier.testTag("playlist-from-reader"), onFromReader)
        StartingPoint(Icons.AutoMirrored.Outlined.MenuBook, say(R.string.ready_lists), say(R.string.ready_lists_short), Modifier.testTag("ready-lists"), onReady)
        StartingPoint(Icons.AutoMirrored.Outlined.PlaylistAdd, say(R.string.empty_list), say(R.string.name_now_add_from_any_page), Modifier.testTag("listening-create-playlist"), onCreate)
    } }
}

@Composable
private fun PlaylistTile(playlist: ListeningPlaylist, model: ListeningViewModel, actions: PlaylistActions, modifier: Modifier, onOpen: (String) -> Unit) {
    val downloads = model.downloads
    val source = remember { MutableInteractionSource() }
    var menu by remember { mutableStateOf(false) }
    val stored = downloads.storedOf(playlist).size
    val running = downloads.progress?.takeIf { it.playlistId == playlist.id }
    val current = model.playingSavedPlaylistId == playlist.id
    val playing = current && model.steadyPlayback.showsPause
    val credits = remember(playlist.tracks) { playlist.voices { null }.credits() }
    Column(modifier.fillMaxWidth().pressScale(source)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)
            .combinedClickable(source, ripple(), onClickLabel = say(R.string.open_list), onLongClickLabel = say(R.string.list_options), onLongClick = { menu = true }) { onOpen(playlist.id) }
            .testTag("listening-playlist-${playlist.id}")) {
            PlaylistCover(playlist, model, Modifier.fillMaxSize())
            if (playlist.tracks.isNotEmpty()) FilledIconButton({ if (current) model.playPause() else model.playSavedPlaylist(playlist.id) },
                Modifier.align(Alignment.BottomEnd).padding(8.dp).size(48.dp).testTag("listening-play-${playlist.id}"), enabled = downloads.removingId != playlist.id,
                colors = IconButtonDefaults.filledIconButtonColors(com.ruttilat.studio.design.palette.heroGold, Color(0xFF2A1D04))) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) say(R.string.pause_list, playlist.name) else say(R.string.play_downloads, playlist.name))
            }
            if (stored > 0 && stored == playlist.tracks.size) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(28.dp).clip(CircleShape).background(Color(0xCC0C3730)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.DownloadDone, say(R.string.saved_device), Modifier.size(18.dp), tint = Color(0xFFCFF3E1))
            }
        }
        AnimatedVisibility(running != null) {
            val share = running?.share()
            if (share == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp)) else LinearProgressIndicator({ share }, Modifier.fillMaxWidth().padding(top = 6.dp))
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).clickable(source, null, onClickLabel = say(R.string.open_list)) { onOpen(playlist.id) }.padding(start = 2.dp, top = 6.dp)) {
                Text(playlist.name, style = MaterialTheme.typography.titleMedium, maxLines = 4, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.titleMedium.whole(.75f))
                Text(if (playlist.tracks.isEmpty()) say(R.string.empty) else "${trackCount(playlist.tracks.size)} · $credits", style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton({ menu = true }, Modifier.size(48.dp).testTag("listening-playlist-menu-${playlist.id}")) { Icon(Icons.Outlined.MoreVert, say(R.string.options_downloads, playlist.name), tint = Muted) }
                DropdownMenu(menu, { menu = false }) { PlaylistMenu(playlist, model, actions) { menu = false } }
            }
        }
    }
}

/** The same commands wherever a playlist is held. */
@Composable
internal fun PlaylistMenu(playlist: ListeningPlaylist, model: ListeningViewModel, actions: PlaylistActions, onDone: () -> Unit) {
    val downloads = model.downloads
    val stored = downloads.storedOf(playlist)
    val active = downloads.progress?.playlistId == playlist.id || downloads.isWaiting(playlist.id)
    if (playlist.tracks.size > 1) MenuEntry(Icons.Outlined.Shuffle, say(R.string.play_shuffled)) { onDone(); model.playSavedPlaylist(playlist.id, shuffled = true) }
    if (active) MenuEntry(Icons.Outlined.DownloadForOffline, say(R.string.cancel_download)) { onDone(); downloads.cancel(playlist.id) }
    else if (stored.size < playlist.tracks.size) MenuEntry(Icons.Outlined.DownloadForOffline, if (stored.isEmpty()) say(R.string.download_list) else say(R.string.download_rest), Modifier.testTag("listening-download-playlist-${playlist.id}")) {
        onDone(); model.downloadPlaylist(playlist.id)
    }
    if (stored.isNotEmpty()) MenuEntry(Icons.Outlined.DownloadDone, say(R.string.delete_downloaded_files)) { onDone(); actions.removeFiles(playlist) }
    MenuEntry(Icons.Outlined.DriveFileRenameOutline, say(R.string.rename)) { onDone(); actions.renaming = playlist }
    MenuEntry(Icons.Outlined.ContentCopy, say(R.string.make_copy_player)) { onDone(); model.duplicatePlaylist(playlist.id) {} }
    MenuEntry(Icons.Outlined.Delete, say(R.string.delete_list), danger = true) { onDone(); actions.delete(playlist, model) }
}

@Composable
internal fun MenuEntry(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (!enabled) MaterialTheme.colorScheme.onSurface.copy(alpha = .38f) else if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem({ Text(label, color = ink) }, onClick, modifier.heightIn(min = 48.dp), leadingIcon = { Icon(icon, null, Modifier.size(20.dp), tint = if (danger) ink else Muted) }, enabled = enabled)
}
