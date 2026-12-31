package com.ruttilat.studio.ui.listening

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Equalizer
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.Lattice
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.ProgressRing
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StartingPoint
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.carriedBy
import com.ruttilat.studio.design.carryHandle
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.rememberReorderState
import com.ruttilat.studio.design.trackCount
import com.ruttilat.studio.ui.more.storedDownloadSize
import com.ruttilat.studio.ui.studio.UseInStudio

private val ListeningTrack.rowKey: String get() = id.toString()

/** One playlist: who recites in it, what can be done with it, and its recordings, which can be searched, chosen together and carried into order. */
@Composable
internal fun PlaylistPage(
    playlist: ListeningPlaylist, model: ListeningViewModel, actions: PlaylistActions,
    onBack: () -> Unit, onAddRecitations: () -> Unit, onTelevision: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val list = rememberLazyListState()
    var searching by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var search by rememberSaveable(playlist.id) { mutableStateOf("") }
    var editing by rememberSaveable(playlist.id) { mutableStateOf(false) }
    var chosen by rememberSaveable(playlist.id) { mutableStateOf(listOf<String>()) }
    // The order under the finger; the saved one follows when the row is let go.
    var order by remember(playlist.id, playlist.tracks) { mutableStateOf(playlist.tracks) }
    val closeSearch = { focus.clearFocus(); search = ""; searching = false }
    val closeEditing = { editing = false; chosen = emptyList() }
    BackHandler(searching, closeSearch)
    BackHandler(editing, closeEditing)
    LaunchedEffect(playlist.tracks) {
        val present = playlist.tracks.mapTo(hashSetOf()) { it.rowKey }
        chosen = chosen.filter { it in present }
        if (playlist.tracks.isEmpty()) closeEditing()
    }
    val single = remember(playlist.tracks) { playlist.voices { null }.size == 1 }
    val visible = remember(order, search, editing) {
        order.withIndex().filter { (_, track) -> editing || search.isBlank() ||
            matchesListeningSearch("${track.surahTitle} ${track.readerName} ${track.voice}", search, track.id.chapterId) }
    }
    val keys = remember(order) { order.mapTo(hashSetOf<Any>()) { it.rowKey } }
    val reorder = rememberReorderState(list, movable = { _, to -> to in keys }, onMove = { from, to ->
        order = order.toMutableList().apply { add(indexOfFirst { it.rowKey == to }, removeAt(indexOfFirst { it.rowKey == from })) }
        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }, onDropped = { model.arrangePlaylist(playlist.id, order.map { it.id }) })
    fun move(tracks: Set<String>, up: Boolean) {
        val moving = order.filterTo(hashSetOf()) { it.rowKey in tracks }
        order = order.nudged(moving, up)
        model.arrangePlaylist(playlist.id, order.map { it.id })
    }
    fun toggle(key: String) { chosen = if (key in chosen) chosen - key else chosen + key }

    val rows: LazyListScope.() -> Unit = {
        if (model.downloads.concerns(playlist.id)) item("download") { DownloadStrip(playlist, model, Modifier.animateItem().padding(horizontal = 16.dp).padding(top = 12.dp)) }
        if (playlist.tracks.isEmpty()) item("empty") { EmptyPlaylist(onAddRecitations) }
        else {
            item("tools") {
                Tools(playlist, model, searching, editing, onAdd = onAddRecitations, onSearch = { if (searching) closeSearch() else searching = true },
                    onEdit = { closeSearch(); if (editing) closeEditing() else editing = true })
            }
            item("search") {
                AnimatedVisibility(searching && !editing) {
                    val requester = remember { FocusRequester() }
                    SearchField(search, { search = it }, say(R.string.surah_or_reciter), Modifier.padding(horizontal = 16.dp).focusRequester(requester).testTag("playlist-search"), onDone = focus::clearFocus)
                    LaunchedEffect(Unit) { requester.requestFocus() }
                }
            }
            if (visible.isEmpty()) item("none") { ListeningStatus(say(R.string.no_matching_recitation_list)) }
            itemsIndexed(visible, key = { _, entry -> entry.value.rowKey }) { shown, (index, track) ->
                val key = track.rowKey
                val carried = reorder.carried == key
                val fill by animateColorAsState(when { carried -> MaterialTheme.colorScheme.surfaceContainerHighest; editing && key in chosen -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f)
                    else -> Color.Transparent }, label = "row")
                Row((if (carried) Modifier.carriedBy(reorder, key) else Modifier.animateItem()).fillMaxWidth().background(fill)
                    .semantics { if (editing) customActions = listOf(CustomAccessibilityAction(say(R.string.move_track_up)) { move(setOf(key), true); true }, CustomAccessibilityAction(say(R.string.move_track_down)) { move(setOf(key), false); true }) },
                    verticalAlignment = Alignment.CenterVertically) {
                    PlaylistTrackRow(track, playlist, model, single, editing, key in chosen, Modifier.weight(1f),
                        onPlay = { focus.clearFocus(); if (search.isBlank()) model.playSavedPlaylist(playlist.id, index) else model.playSavedPlaylist(playlist.id, visible.map { it.value }, shown) },
                        onToggle = { toggle(key) }, onHold = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); closeSearch(); editing = true; if (key !in chosen) toggle(key) })
                    if (editing) Box(Modifier.size(56.dp).carryHandle(reorder, key).testTag("playlist-handle-$index"), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.DragHandle, say(R.string.drag_move, track.displayTitle()), tint = Muted) }
                    else TrackMenu(track, playlist, model, actions)
                }
            }
        }
    }

    Column(Modifier.widthIn(max = 1200.dp).fillMaxSize().testTag("listening-playlist-page")) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 840.dp || maxWidth >= 600.dp && maxWidth > maxHeight
            val passed by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 300 } }
            val solid = !wide && passed
            if (wide) Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(.44f).fillMaxHeight().verticalScroll(rememberScrollState())) { PlaylistHead(playlist, model, onTelevision) }
                VerticalDivider()
                LazyColumn(Modifier.weight(.56f).fillMaxHeight().testTag("listening-playlist-detail"), list, contentPadding = PaddingValues(bottom = 28.dp), content = rows)
            } else LazyColumn(Modifier.fillMaxSize().testTag("listening-playlist-detail"), list, contentPadding = PaddingValues(bottom = 28.dp)) {
                item("head") { PlaylistHead(playlist, model, onTelevision) }
                rows()
            }
            val bar by animateColorAsState(if (solid) MaterialTheme.colorScheme.surface else Color.Transparent, label = "bar")
            val ink = if (solid) MaterialTheme.colorScheme.onSurface else palette.onHero
            Row(Modifier.fillMaxWidth().background(bar).heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onBack, Modifier.size(48.dp).testTag("listening-playlist-back")) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back), tint = ink) }
                AnimatedVisibility(solid, Modifier.weight(1f)) { Text(playlist.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (!solid) Spacer(Modifier.weight(1f))
                if (!wide) PageMenu(playlist, model, actions, ink)
            }
            if (wide) Box(Modifier.fillMaxWidth(.44f), contentAlignment = Alignment.TopEnd) { Box(Modifier.padding(4.dp)) { PageMenu(playlist, model, actions, palette.onHero) } }
        }
        AnimatedVisibility(editing) {
            val picked = playlist.tracks.filter { it.rowKey in chosen }
            EditBar(playlist, model, picked, onAll = { chosen = if (chosen.size == playlist.tracks.size) emptyList() else playlist.tracks.map { it.rowKey } },
                onMove = { move(chosen.toSet(), it) }, onDownload = { model.downloadTracks(playlist.id, picked.mapTo(hashSetOf()) { it.id }) },
                onDeleteFiles = { actions.removeFiles(playlist, picked.mapTo(hashSetOf()) { it.id }) },
                onRemove = { model.removeTracks(playlist.id, picked.mapTo(hashSetOf()) { it.id }) }, onClose = closeEditing)
        }
    }
}

@Composable
private fun PageMenu(playlist: ListeningPlaylist, model: ListeningViewModel, actions: PlaylistActions, tint: Color) {
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton({ menu = true }, Modifier.size(48.dp).testTag("listening-playlist-options")) { Icon(Icons.Outlined.MoreVert, say(R.string.list_options), tint = tint) }
        DropdownMenu(menu, { menu = false }) { PlaylistMenu(playlist, model, actions) { menu = false } }
    }
}

@Composable
private fun PlaylistHead(playlist: ListeningPlaylist, model: ListeningViewModel, onTelevision: () -> Unit) {
    val downloads = model.downloads
    val stored = downloads.storedOf(playlist)
    val credits = remember(playlist.tracks) { playlist.voices { null }.credits() }
    val current = model.playingSavedPlaylistId == playlist.id
    val playing = current && model.steadyPlayback.showsPause
    val available = playlist.tracks.isNotEmpty() && downloads.removingId != playlist.id
    Box(Modifier.fillMaxWidth().clipToBounds().background(palette.hero)) {
        Lattice(Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 60.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.background(palette.heroGold, MaterialTheme.shapes.medium).padding(1.5.dp)) { PlaylistCover(playlist, model, Modifier.size(116.dp)) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(playlist.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, color = palette.onHero, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (credits.isNotEmpty() && credits != playlist.name) Text(credits, Modifier.testTag("listening-playlist-readers"), style = MaterialTheme.typography.bodyMedium, color = palette.heroGold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(when {
                        playlist.tracks.isEmpty() -> say(R.string.empty_list)
                        stored.isEmpty() -> trackCount(playlist.tracks.size)
                        stored.size == playlist.tracks.size -> say(R.string.list_on_device, trackCount(playlist.tracks.size), storedDownloadSize(stored.values.sum()))
                        else -> say(R.string.list_partly_on_device, trackCount(playlist.tracks.size), numeral(stored.size), storedDownloadSize(stored.values.sum()))
                    }, style = MaterialTheme.typography.bodySmall, color = palette.onHeroMuted)
                }
            }
            if (playlist.tracks.isNotEmpty()) Row(Modifier.arrive(1, playlist.id), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val quiet = IconButtonDefaults.filledTonalIconButtonColors(palette.onHero.copy(alpha = .14f), palette.onHero, palette.onHero.copy(alpha = .06f), palette.onHeroMuted)
                Button({ if (current) model.playPause() else model.playSavedPlaylist(playlist.id) }, Modifier.weight(1f).heightIn(min = 54.dp).testTag("listening-play-playlist"), available, contentPadding = PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.buttonColors(palette.heroGold, Color(0xFF2A1D04), palette.onHero.copy(alpha = .1f), palette.onHeroMuted)) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null)
                    Text(if (playing) say(R.string.pause_button) else say(R.string.play), Modifier.padding(start = 6.dp), maxLines = 1)
                }
                FilledTonalIconButton({ model.playSavedPlaylist(playlist.id, shuffled = true) }, Modifier.size(52.dp).testTag("listening-shuffle-playlist"), available && playlist.tracks.size > 1, colors = quiet) { Icon(Icons.Outlined.Shuffle, say(R.string.play_random_order)) }
                DownloadButton(playlist, model, quiet)
                FilledTonalIconButton(onTelevision, Modifier.size(52.dp).testTag("listening-tv-playlist"), available, colors = quiet) { Icon(Icons.Outlined.Tv, say(R.string.play_list_quran_television)) }
            }
        }
    }
}

/** One button for the whole download: ask, watch its share, pause, continue, and a mark once everything is here. */
@Composable
private fun DownloadButton(playlist: ListeningPlaylist, model: ListeningViewModel, quiet: androidx.compose.material3.IconButtonColors) {
    val downloads = model.downloads
    val running = downloads.progress?.takeIf { it.playlistId == playlist.id }
    val waiting = downloads.isWaiting(playlist.id)
    val stored = downloads.storedOf(playlist).size
    if (running != null) {
        val share = running.share()
        ProgressRing(share ?: 0f, Modifier.size(52.dp).clip(CircleShape), stroke = 3.dp) {
            IconButton(downloads::pause, Modifier.size(48.dp), !running.pausing) { Icon(Icons.Filled.Pause, say(R.string.pause_download_at, share?.let { say(R.string.percent_done_suffix, numeral((it * 100).toInt())) }.orEmpty()), tint = palette.onHero) }
        }
    } else if (stored == playlist.tracks.size) Box(Modifier.size(52.dp).semantics { contentDescription = say(R.string.list_saved_device) }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.DownloadDone, null, tint = palette.heroGold) }
    else FilledTonalIconButton({ if (waiting && downloads.held) downloads.resume() else model.downloadPlaylist(playlist.id) }, Modifier.size(52.dp).testTag("listening-download-playlist-${playlist.id}"),
        enabled = !waiting || downloads.held, colors = quiet) { Icon(Icons.Outlined.DownloadForOffline, if (waiting) say(R.string.continue_download) else if (stored > 0) say(R.string.download_rest) else say(R.string.download_list)) }
}

@Composable
private fun Tools(playlist: ListeningPlaylist, model: ListeningViewModel, searching: Boolean, editing: Boolean, onAdd: () -> Unit, onSearch: () -> Unit, onEdit: () -> Unit) {
    var sorting by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onAdd, Modifier.heightIn(min = 48.dp).testTag("listening-playlist-add-reader")) { Icon(Icons.Outlined.Add, null, Modifier.size(20.dp)); Text(say(R.string.add_recitations), Modifier.padding(start = 6.dp), maxLines = 1) }
        Spacer(Modifier.weight(1f))
        if (playlist.tracks.size > 7 && !editing) IconButton(onSearch, Modifier.size(48.dp).testTag("playlist-search-toggle")) { Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) say(R.string.close_search) else say(R.string.search_list)) }
        if (playlist.tracks.size > 1) Box {
            IconButton({ sorting = true }, Modifier.size(48.dp).testTag("playlist-sort")) { Icon(Icons.AutoMirrored.Outlined.Sort, say(R.string.sort_list)) }
            DropdownMenu(sorting, { sorting = false }) {
                MenuEntry(Icons.AutoMirrored.Outlined.Sort, say(R.string.order_mushaf), Modifier.testTag("sort-mushaf")) { sorting = false; model.arrangePlaylist(playlist.id, playlist.tracks.inMushafOrder().map { it.id }, say(R.string.now_order_mushaf, playlist.name)) }
                MenuEntry(Icons.Outlined.PersonOutline, say(R.string.by_reciter)) { sorting = false; model.arrangePlaylist(playlist.id, playlist.tracks.groupBy { it.readerName }.values.flatMap { it.inMushafOrder() }.map { it.id }, say(R.string.now_sorted_by_reciter, playlist.name)) }
            }
        }
        IconButton(onEdit, Modifier.size(48.dp).testTag("playlist-edit")) { Icon(if (editing) Icons.Outlined.Close else Icons.Outlined.Checklist, if (editing) say(R.string.finish_selecting) else say(R.string.select_sort)) }
    }
}

@Composable
private fun PlaylistTrackRow(track: ListeningTrack, playlist: ListeningPlaylist, model: ListeningViewModel, single: Boolean, editing: Boolean, picked: Boolean, modifier: Modifier,
    onPlay: () -> Unit, onToggle: () -> Unit, onHold: () -> Unit) {
    val phase by remember(model, track.id, playlist.id) { derivedStateOf { model.steadyPlayback.takeIf { it.track?.id == track.id && model.playingSavedPlaylistId == playlist.id }?.phase } }
    val active = phase != null
    val playing = phase == ListeningPhase.PLAYING
    val state = model.downloads.stateOf(playlist.id, track.id)
    val range = track.id.ayahs?.let { "-${it.first}-${it.last}" }.orEmpty()
    val touch = if (editing) Modifier.toggleable(picked, role = Role.Checkbox) { onToggle() }
        else Modifier.combinedClickable(onClickLabel = if (playing) say(R.string.pause) else say(R.string.play), onLongClickLabel = say(R.string.select), onLongClick = onHold,
            onClick = { if (playing || phase == ListeningPhase.PAUSED) model.playPause() else onPlay() }, enabled = model.downloads.removingId != playlist.id)
    Row(modifier.then(touch).heightIn(min = 68.dp).testTag("listening-track-${track.id.readerId}-${track.id.chapterId}$range").padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val chapter = track.id.chapterId.chapterOrdinal()
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            if (editing) Checkbox(picked, null)
            else if (active) Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) { Equalizer(playing, Modifier.size(20.dp)) }
            else if (single && chapter != null) KhatimBadge(numeral(chapter))
            else VoiceTile(track.voice, model.portraitFor(track), track.personKey ?: track.readerName, Modifier.size(44.dp).clip(CircleShape))
        }
        Column(Modifier.weight(1f)) {
            ListeningTrackTitle(track, MaterialTheme.typography.titleMedium, color = if (active) MaterialTheme.colorScheme.primary else Color.Unspecified)
            // One reader from one source is already named above the list.
            if (!single || playlist.tracks.any { it.sourceName != track.sourceName }) Text(listOfNotNull(track.voice, track.sourceName).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (state == RecordingState.FAILED) model.downloads.failed[playlist.id]?.get(track.id)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        RecordingMark(state, model)
    }
}

@Composable
private fun TrackMenu(track: ListeningTrack, playlist: ListeningPlaylist, model: ListeningViewModel, actions: PlaylistActions) {
    var menu by remember { mutableStateOf(false) }
    val state = model.downloads.stateOf(playlist.id, track.id)
    Box(Modifier.padding(end = 4.dp)) {
        IconButton({ menu = true }, Modifier.size(48.dp)) { Icon(Icons.Outlined.MoreVert, say(R.string.options_for, track.displayTitle()), tint = Muted) }
        DropdownMenu(menu, { menu = false }) {
            MenuEntry(Icons.AutoMirrored.Outlined.PlaylistPlay, say(R.string.play_next)) { menu = false; model.playNext(listOf(track)) }
            MenuEntry(Icons.AutoMirrored.Outlined.PlaylistAdd, say(R.string.add_another_list)) { menu = false; actions.add(listOf(track)) }
            UseInStudio(track) { menu = false }
            when (state) {
                RecordingState.STORED -> MenuEntry(Icons.Outlined.DownloadDone, say(R.string.delete_downloaded_file)) { menu = false; actions.removeFiles(playlist, setOf(track.id)) }
                RecordingState.REMOTE, RecordingState.FAILED -> MenuEntry(Icons.Outlined.DownloadForOffline, if (state == RecordingState.FAILED) say(R.string.download_again) else say(R.string.download), Modifier.testTag("listening-download-track")) { menu = false; model.downloadTracks(playlist.id, setOf(track.id)) }
                RecordingState.WAITING, RecordingState.ARRIVING -> Unit
            }
            MenuEntry(Icons.Outlined.RemoveCircleOutline, say(R.string.remove_from_list), Modifier.testTag("listening-remove-track"), danger = true) { menu = false; model.removeTrack(playlist.id, track.id) }
        }
    }
}

@Composable
private fun EditBar(playlist: ListeningPlaylist, model: ListeningViewModel, picked: List<ListeningTrack>, onAll: () -> Unit, onMove: (Boolean) -> Unit, onDownload: () -> Unit, onDeleteFiles: () -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    val stored = model.downloads.storedOf(playlist)
    val any = picked.isNotEmpty()
    Surface(Modifier.fillMaxWidth().testTag("playlist-edit-bar"), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose, Modifier.size(48.dp)) { Icon(Icons.Outlined.Close, say(R.string.finish_selecting)) }
                Text(if (any) say(R.string.selected_count, trackCount(picked.size)) else say(R.string.touch_recitations_select_them), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton(onAll, Modifier.heightIn(min = 48.dp).testTag("playlist-select-all")) { Icon(Icons.Outlined.SelectAll, null, Modifier.size(18.dp)); Text(if (picked.size == playlist.tracks.size) say(R.string.clear_selection) else say(R.string.select_all), Modifier.padding(start = 6.dp)) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                EditAction(Icons.Outlined.ArrowUpward, say(R.string.move_up), "playlist-move-up", any) { onMove(true) }
                EditAction(Icons.Outlined.ArrowDownward, say(R.string.move_down), "playlist-move-down", any) { onMove(false) }
                if (any && picked.all { it.id in stored }) EditAction(Icons.Outlined.DeleteSweep, say(R.string.delete_files), "playlist-delete-files", true, onDeleteFiles)
                else EditAction(Icons.Outlined.DownloadForOffline, say(R.string.download), "playlist-download-picked", any, onDownload)
                EditAction(Icons.Outlined.RemoveCircleOutline, say(R.string.remove), "playlist-remove-picked", any, onRemove)
            }
        }
    }
}

@Composable
private fun EditAction(icon: ImageVector, label: String, tag: String, enabled: Boolean, onClick: () -> Unit) =
    TextButton(onClick, Modifier.heightIn(min = 52.dp).widthIn(min = 64.dp).testTag(tag), enabled, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, null, Modifier.size(22.dp)); Text(label, style = MaterialTheme.typography.labelMedium) }
    }

@Composable
private fun EmptyPlaylist(onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RowGroup(Modifier.overMargin()) { StartingPoint(Icons.Outlined.RecordVoiceOver, say(R.string.add_first_recitation), say(R.string.choose_reciter_then_surahs_want_player), Modifier.testTag("listening-playlist-add-reader"), onAdd) }
        Text(say(R.string.can_also_add_from_options_any), style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}
