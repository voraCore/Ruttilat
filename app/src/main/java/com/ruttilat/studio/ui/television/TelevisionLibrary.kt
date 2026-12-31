package com.ruttilat.studio.ui.television

import com.ruttilat.studio.data.spokenName
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.PlaylistRemove
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.DownloadedTelevisionCycle
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.TelevisionCycleStatus
import com.ruttilat.studio.data.TelevisionLibraryState
import com.ruttilat.studio.data.presentation
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.HeroSurface
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.trackCount
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.DownloadStrip
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningPlaylist
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.MenuEntry
import com.ruttilat.studio.ui.listening.PlaylistCover
import com.ruttilat.studio.ui.listening.VoiceTile
import com.ruttilat.studio.ui.listening.concerns
import com.ruttilat.studio.ui.listening.credits
import com.ruttilat.studio.ui.listening.displayTitle
import com.ruttilat.studio.ui.listening.voice
import com.ruttilat.studio.ui.listening.voices
import com.ruttilat.studio.data.OwnPlace
import com.ruttilat.studio.ui.own.OwnContentDoor
import com.ruttilat.studio.ui.more.DownloadProgressDetails
import com.ruttilat.studio.ui.more.storedDownloadSize

/** What a cycle's question is about: the whole cycle, its files, or one surah's files. */
private data class CycleDeletion(val id: String, val cycle: Boolean, val chapter: Int? = null)

/** The saved runs of recitation for the big screen. Each one plays, downloads and is deleted from its own row. */
@Composable
internal fun TelevisionLibraryScreen(vm: RuttilatViewModel, repo: QuranRepository, state: TelevisionLibraryState, onCreate: () -> Unit, onOpenCycle: (DownloadedTelevisionCycle, fromStart: Boolean) -> Unit, onResume: (String) -> Unit,
    onCancel: () -> Unit, onRemove: (String) -> Unit, onRemoveDownload: (String, Int?) -> Unit, onFiles: () -> Unit, onOwn: () -> Unit) {
    var deleting by remember { mutableStateOf<CycleDeletion?>(null) }
    var showing by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingPlaylist by rememberSaveable { mutableStateOf(false) }
    var choosingBackground by rememberSaveable { mutableStateOf(false) }
    val playlists = (vm.listening.playlists as? ListeningLoad.Ready)?.value.orEmpty().filter { it.tracks.isNotEmpty() }
    LaunchedEffect(vm) { vm.listening.loadPlaylists() }
    LazyColumn(Modifier.widthIn(max = 900.dp).fillMaxSize().testTag("television-library"), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("head") {
            HeroSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(say(R.string.unbroken_recitation_screen), style = MaterialTheme.typography.headlineSmall)
                    Text(say(R.string.one_reciter_range_surahs_with_verses), style = MaterialTheme.typography.bodyMedium, color = palette.onHeroMuted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        Button(onCreate, Modifier.heightIn(min = 50.dp).testTag("create-television-cycle"), !state.busy, contentPadding = PaddingValues(start = 14.dp, end = 20.dp),
                            colors = ButtonDefaults.buttonColors(palette.heroGold, Color(0xFF2A1D04), palette.onHero.copy(alpha = .12f), palette.onHeroMuted)) { Icon(Icons.Outlined.Add, null); Text(say(R.string.new_cycle), Modifier.padding(start = 6.dp)) }
                        if (playlists.isNotEmpty()) TextButton({ choosingPlaylist = true }, Modifier.heightIn(min = 50.dp).testTag("television-choose-playlist"), colors = ButtonDefaults.textButtonColors(contentColor = palette.onHero)) {
                            Icon(Icons.Outlined.LibraryMusic, null, Modifier.size(20.dp)); Text(say(R.string.play_list), Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        }
        val heard = vm.listening.steadyPlayback.track
        if (heard != null && vm.listening.televisionQueueName == null && !vm.televisionActive) item("heard") {
            RuttilatRow(say(R.string.show_what_is_heard), Modifier.testTag("television-show-heard"), "${heard.displayTitle()} · ${heard.voice}", leading = { IconSeat(Icons.Outlined.Tv) }, trailing = { ForwardMark() }) { vm.followOnTelevision() }
        }
        item("doors") { RowGroup(Modifier.padding(vertical = 8.dp)) {
            RuttilatRow(say(R.string.downloaded_files), Modifier.testTag("device-recordings"), say(R.string.play_television_what_saved_device), leading = { IconSeat(Icons.Outlined.DownloadForOffline) }, trailing = { ForwardMark() }, onClick = onFiles)
            OwnContentDoor(vm, OwnPlace.TELEVISION, onOpen = onOwn)
            RuttilatRow(say(R.string.television_look), Modifier.testTag("television-background"), vm.televisionBackground.label, leading = { IconSeat(Icons.Outlined.Wallpaper) }, trailing = { ForwardMark() }, onClick = { choosingBackground = true })
        } }
        item("news") {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                if (state.busy && state.downloadingId == null) WorkingLine(state.status ?: say(R.string.saving_cycle))
                else if (!state.busy) state.status?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Muted) }
                state.error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            }
        }
        item("label") { GroupLabel(say(R.string.saved_cycles)) }
        if (state.cycles.isEmpty()) item("none") { Text(say(R.string.every_cycle_make_kept_here_one), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Muted) }
        items(state.cycles, key = { it.id }) { cycle ->
            CycleCard(cycle, vm, repo, state, Modifier.animateItem().arrive(state.cycles.indexOf(cycle).coerceAtMost(5)).padding(horizontal = 16.dp, vertical = 6.dp),
                onOpen = { onOpenCycle(cycle, it) }, onResume = { onResume(cycle.id) }, onCancel = onCancel, onShow = { showing = cycle.id }, onDelete = { deleting = it })
        }
    }
    if (choosingBackground) RuttilatSheet({ choosingBackground = false }, title = say(R.string.television_look), scrolls = true) {
        TelevisionLook(vm)
        Spacer(Modifier.height(24.dp))
    }
    if (choosingPlaylist) RuttilatSheet({ choosingPlaylist = false }, title = say(R.string.play_list_on_television)) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(playlists, key = { it.id }) { list ->
                RuttilatRow(list.name, subtitle = "${list.voices { null }.credits()} · ${trackCount(list.tracks.size)}", leading = { PlaylistCover(list, vm.listening, Modifier.size(52.dp)) },
                    onClick = { choosingPlaylist = false; vm.startTelevisionPlaylist(list.name, list.tracks) })
            }
        }
    }
    state.cycles.firstOrNull { it.id == showing }?.let { cycle ->
        val chapters = cycle.pages.filter { it.downloaded }.groupBy { it.surahId }
        RuttilatSheet({ showing = null }, title = say(R.string.downloaded_surahs)) {
            if (chapters.isEmpty()) Text(say(R.string.cycle_has_no_downloaded_surahs), Modifier.padding(16.dp).padding(bottom = 24.dp))
            else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(chapters.entries.toList(), key = { it.key }) { (chapter, pages) ->
                    val name = repo.surahs.first { it.id == chapter }.name
                    RuttilatRow(say(R.string.surah_named, name), subtitle = storedDownloadSize(pages.sumOf { it.bytes }), leading = { com.ruttilat.studio.design.KhatimBadge(numeral(chapter)) }, trailing = {
                        IconButton({ deleting = CycleDeletion(cycle.id, false, chapter) }, Modifier.size(48.dp).testTag("television-chapter-delete-$chapter"), !state.busy) { Icon(Icons.Outlined.Delete, say(R.string.delete_download_television, name), tint = Muted) }
                    })
                }
            }
        }
    }
    deleting?.let { target ->
        val cycle = state.cycles.firstOrNull { it.id == target.id } ?: return@let
        val chapter = target.chapter?.let { id -> repo.surahs.first { it.id == id }.name }
        val recordings = vm.listening.downloads.inventory[cycle.id].orEmpty().values.sum()
        AlertDialog({ deleting = null }, title = { Text(when { target.cycle -> say(R.string.delete_named, cycle.title(repo)); chapter != null -> say(R.string.delete_download_surah, chapter); else -> say(R.string.delete_files_downloads, cycle.title(repo)) }) }, text = { Text(when {
            target.cycle && cycle.bytes > 0 -> say(R.string.cycle_files_will_deleted_from_device, storedDownloadSize(cycle.bytes))
            target.cycle && recordings > 0 -> say(R.string.cycle_will_deleted_recitations_stay_device, storedDownloadSize(recordings))
            target.cycle -> say(R.string.cycle_will_deleted_from_saved_list)
            chapter != null -> say(R.string.only_download_surah_will_deleted_cycle)
            else -> say(R.string.files_will_deleted_from_device_cycle, storedDownloadSize(cycle.bytes + recordings))
        }) }, confirmButton = {
            TextButton({
                if (target.cycle) onRemove(cycle.id) else {
                    if (cycle.bytes > 0) onRemoveDownload(cycle.id, target.chapter)
                    if (target.chapter == null && recordings > 0) vm.listening.removeDownloads(cycle.id)
                }
                deleting = null
            }, Modifier.heightIn(min = 48.dp).testTag("confirm-delete-cycle"), !state.busy) {
                Text(if (target.cycle) say(R.string.delete_cycle) else say(R.string.delete_download), color = MaterialTheme.colorScheme.error)
            }
        }, dismissButton = { TextButton({ deleting = null }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.cancel)) } })
    }
}

private fun DownloadedTelevisionCycle.range(repo: QuranRepository): String {
    val queue = configuration
    fun name(id: Int) = repo.surahs.first { it.id == id }.name
    return if (queue.startChapter == queue.endChapter) say(R.string.surah_named, name(queue.startChapter)) else say(R.string.surah_range, name(queue.firstChapter), name(if (queue.reverse) queue.startChapter else queue.endChapter))
}

private fun DownloadedTelevisionCycle.title(repo: QuranRepository) = name.ifBlank { range(repo) }

@Composable
private fun CycleCard(cycle: DownloadedTelevisionCycle, vm: RuttilatViewModel, repo: QuranRepository, state: TelevisionLibraryState, modifier: Modifier,
    onOpen: (fromStart: Boolean) -> Unit, onResume: () -> Unit, onCancel: () -> Unit, onShow: () -> Unit, onDelete: (CycleDeletion) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val listening = vm.listening
    val queue = cycle.configuration
    val title = cycle.title(repo)
    val source = queue.studioReciter?.sourceId ?: "quran.com"
    val edition = queue.studioReciter?.editionId ?: queue.reciterId.toString()
    val native = vm.studioReciters.firstOrNull { queue.studioReciter == null && it.id == queue.reciterId }?.presentation()
    val reader = (queue.studioReciter?.name ?: native?.name ?: cycle.reciterName).ifBlank { null }?.let(::spokenName) ?: run { say(R.string.reciter_numbered, numeral(queue.reciterId)) }
    // A cycle without published clocks plays whole recordings, and their files are kept as a playlist of the same id.
    val recorded = queue.recordedChapters
    val files = listening.downloads.inventory[cycle.id].orEmpty()
    val here = recorded?.count { chapter -> files.keys.any { it.chapterId == chapter.toString() && it.readerId == edition && it.sourceId == source && it.ayahs == null } } ?: 0
    val complete = if (recorded == null) cycle.ready else recorded.isNotEmpty() && here == recorded.size
    val downloading = state.busy && state.downloadingId == cycle.id
    val stopped = vm.televisionPlaces[cycle.id]?.ref?.takeIf { it.surah in queue.startChapter..queue.endChapter }
    Plate(modifier.fillMaxWidth().testTag("television-cycle-${cycle.id}"), padding = PaddingValues(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val track = remember(cycle) { ListeningTrack(ListeningTrackId(source, edition, queue.startChapter.toString()), title, reader, null, source) }
            VoiceTile(reader, listening.portraitFor(track), reader, Modifier.size(64.dp).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(reader, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(cycle.range(repo).takeIf { cycle.name.isNotBlank() }, say(R.string.reverse_order).takeIf { queue.reverse }, if (queue.repeat) say(R.string.repeats) else say(R.string.once)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton({ menu = true }, Modifier.size(48.dp).testTag("television-cycle-menu-${cycle.id}"), !state.busy) { Icon(Icons.Outlined.MoreVert, say(R.string.options_downloads, title), tint = Muted) }
                DropdownMenu(menu, { menu = false }) {
                    if (stopped != null) MenuEntry(Icons.Outlined.Replay, say(R.string.from_beginning)) { menu = false; onOpen(true) }
                    if (cycle.completedPages > 0) MenuEntry(Icons.Outlined.DownloadDone, say(R.string.downloaded_surahs)) { menu = false; onShow() }
                    if (cycle.bytes > 0 || files.isNotEmpty()) MenuEntry(Icons.Outlined.FolderOff, say(R.string.delete_download)) { menu = false; onDelete(CycleDeletion(cycle.id, false)) }
                    MenuEntry(Icons.Outlined.PlaylistRemove, say(R.string.delete_cycle), danger = true) { menu = false; onDelete(CycleDeletion(cycle.id, true)) }
                }
            }
        }
        stopped?.let { Text(say(R.string.stopped_at, if (recorded == null) say(R.string.verse_reference, repo.surahs.first { surah -> surah.id == it.surah }.name, numeral(it.ayah)) else say(R.string.surah_named, repo.surahs.first { surah -> surah.id == it.surah }.name)),
            Modifier.padding(top = 10.dp, end = 8.dp).testTag("television-place-${cycle.id}"), style = MaterialTheme.typography.bodySmall, color = Muted) }
        Row(Modifier.padding(top = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ onOpen(false) }, Modifier.heightIn(min = 48.dp).testTag("open-television-cycle-${cycle.id}"), !state.busy, contentPadding = PaddingValues(start = 12.dp, end = 18.dp)) {
                Icon(Icons.Filled.PlayArrow, null); Text(say(if (stopped != null) R.string.continue_from_place else R.string.play), Modifier.padding(start = 6.dp))
            }
            Text(when {
                complete -> say(R.string.cycle_on_device, storedDownloadSize(cycle.bytes + files.values.sum()))
                downloading -> say(R.string.count_of_total, numeral(cycle.completedPages), numeral(cycle.pages.size))
                recorded != null && here > 0 -> say(R.string.cycle_partly_on_device, numeral(here), numeral(recorded.size))
                cycle.status == TelevisionCycleStatus.Failed -> cycle.error ?: say(R.string.cycle_download_unfinished)
                cycle.completedPages > 0 -> say(R.string.part_download_left, storedDownloadSize(cycle.bytes))
                else -> ""
            }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = if (cycle.status == TelevisionCycleStatus.Failed && !complete) MaterialTheme.colorScheme.error else Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                complete -> Icon(Icons.Outlined.DownloadDone, say(R.string.cycle_saved_device), Modifier.padding(12.dp).size(24.dp), tint = MaterialTheme.colorScheme.primary)
                downloading -> IconButton(onCancel, Modifier.size(48.dp).testTag("cancel-television-download")) { Icon(Icons.Filled.Pause, say(R.string.pause_download)) }
                recorded != null && listening.downloads.concerns(cycle.id) -> Unit
                else -> IconButton({ if (recorded == null) onResume() else vm.downloadRecordingCycle(cycle) }, Modifier.size(48.dp).testTag("download-cycle-${cycle.id}"), !state.busy) {
                    Icon(Icons.Outlined.DownloadForOffline, if (cycle.status == TelevisionCycleStatus.Saved && here == 0) say(R.string.download_cycle) else say(R.string.resume_download), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (downloading) vm.televisionLibrary?.transfer?.let { meter ->
            val progress by meter.progress.collectAsState()
            Column(Modifier.padding(top = 8.dp, end = 8.dp)) { DownloadProgressDetails(progress, state.progress) }
        }
        if (recorded != null) DownloadStrip(ListeningPlaylist(cycle.id, title, emptyList()), listening, Modifier.padding(top = 10.dp, end = 8.dp))
    }
}
