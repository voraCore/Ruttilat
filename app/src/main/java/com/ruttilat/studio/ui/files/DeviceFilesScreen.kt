package com.ruttilat.studio.ui.files

import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.ui.listening.timecode
import com.ruttilat.studio.ui.studio.UseInStudio
import com.ruttilat.studio.data.OwnSound
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lyrics
import com.ruttilat.studio.design.FilterStrip
import com.ruttilat.studio.design.FilterWord
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.design.surahsLabel
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.data.KeptAmount
import com.ruttilat.studio.design.rememberListOrder
import com.ruttilat.studio.design.ListOrderChoice
import com.ruttilat.studio.data.searchText
import com.ruttilat.studio.data.ListOrder
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.ui.listening.voice
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ruttilat.studio.R
import com.ruttilat.studio.data.OfflinePackage
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.EmptyPage
import com.ruttilat.studio.design.EmptyScene
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StartingPoint
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.depthTransition
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.DeviceRecordingLibrary
import com.ruttilat.studio.ui.listening.DeviceRecordingList
import com.ruttilat.studio.ui.listening.DeviceRecordingOrigin
import com.ruttilat.studio.ui.listening.DownloadStrip
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningPlaylist
import com.ruttilat.studio.ui.listening.MenuEntry
import com.ruttilat.studio.ui.listening.PlaylistCover
import com.ruttilat.studio.ui.listening.WholeRecitationSheet
import com.ruttilat.studio.ui.listening.concerns
import com.ruttilat.studio.ui.listening.credits
import com.ruttilat.studio.ui.listening.downloadedRecordingCount
import com.ruttilat.studio.ui.listening.matchesListeningSearch
import com.ruttilat.studio.ui.listening.voices
import com.ruttilat.studio.ui.more.DownloadProgressDetails
import com.ruttilat.studio.ui.more.storedDownloadSize
import com.ruttilat.studio.ui.mushaf.MushafViewModel
import com.ruttilat.studio.ui.own.OwnContentDoor
import com.ruttilat.studio.ui.own.OwnContentPage
import com.ruttilat.studio.ui.mushaf.MushafShelf
import com.ruttilat.studio.ui.mushaf.storedBytes

private const val NEW = "new"
private const val OWN = "own"

/** What is about to be deleted, in the person's words, and what will be left. */
internal data class DeviceDeletion(val title: String, val detail: String, val run: () -> Unit)

/** Everything kept on the device for use without a connection, whoever put it there. One page, wherever it is opened from. */
@Composable
internal fun DeviceFilesScreen(vm: RuttilatViewModel, repo: QuranRepository, onBack: () -> Unit, onOpenPlaylist: ((String) -> Unit)? = null) {
    val reduced = LocalReducedMotion.current
    val state = rememberDeviceRecordings(vm)
    var page by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf<DeviceRecordingOrigin?>(null) }
    var deleting by remember { mutableStateOf<DeviceDeletion?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var reciting by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val group = state.library?.lists?.firstOrNull { it.key == page }
    LaunchedEffect(vm) { vm.refreshOfflinePackages(); vm.listening.loadPlaylists() }
    // The last file of an open group was deleted: back to the list it came from.
    LaunchedEffect(page, state.library) { if (page.isNotEmpty() && page != NEW && page != OWN && state.library != null && group == null) page = "" }
    BackHandler(page.isNotEmpty()) { page = "" }
    AnimatedContent(page, Modifier.fillMaxSize().testTag("offline-downloads-screen"), transitionSpec = { depthTransition(targetState.isNotEmpty(), reduced) }, label = "files", contentAlignment = Alignment.TopCenter) { shown ->
        val opened = state.library?.lists?.firstOrNull { it.key == shown }
        when {
            shown == NEW -> NewDownloadPage(vm, repo, onBack = { page = "" })
            shown == OWN -> OwnContentPage(vm, null, onBack = { page = "" })
            shown.isNotEmpty() && opened != null -> DeviceGroupPage(opened, checkNotNull(state.library), vm, onBack = { page = "" }, onOpenPlaylist = onOpenPlaylist, onDelete = { deleting = it })
            shown.isNotEmpty() -> Box(Modifier.fillMaxSize())
            else -> Files(vm, repo, state, list, filter, { filter = it }, onBack, onAdd = { adding = true }, onNew = { vm.clearOfflineResult(); page = NEW }, onRecitation = { reciting = true }, onOwn = { page = OWN }, onOpen = { page = it.key }, onDelete = { deleting = it })
        }
    }
    if (adding) RuttilatSheet({ adding = false }, title = say(R.string.what_do_want_download), scrolls = true) {
        RowGroup(Modifier.padding(bottom = 24.dp)) {
            StartingPoint(Icons.Outlined.Headphones, say(R.string.reciters_recitation), say(R.string.whole_mushaf_or_juz_amma_with), Modifier.testTag("download-recitation")) { adding = false; reciting = true }
            StartingPoint(Icons.Outlined.MovieCreation, say(R.string.surah_studio), say(R.string.text_recitation_word_timing), Modifier.testTag("download-surah")) { adding = false; vm.clearOfflineResult(); page = NEW }
        }
    }
    if (reciting) WholeRecitationSheet(vm.listening) { reciting = false }
    deleting?.let { target ->
        AlertDialog({ deleting = null }, title = { Text(target.title) }, text = { Text(target.detail) },
            confirmButton = { TextButton({ target.run(); deleting = null }, Modifier.heightIn(min = 48.dp).testTag("confirm-delete-offline")) { Text(say(R.string.delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleting = null }, Modifier.heightIn(min = 48.dp).testTag("cancel-delete-offline")) { Text(say(R.string.cancel)) } })
    }
}

@Composable
private fun Files(vm: RuttilatViewModel, repo: QuranRepository, state: DeviceRecordingState, list: androidx.compose.foundation.lazy.LazyListState, filter: DeviceRecordingOrigin?, onFilter: (DeviceRecordingOrigin?) -> Unit,
    onBack: () -> Unit, onAdd: () -> Unit, onNew: () -> Unit, onRecitation: () -> Unit, onOwn: () -> Unit, onOpen: (DeviceRecordingList) -> Unit, onDelete: (DeviceDeletion) -> Unit) {
    val listening = vm.listening
    val mushaf = viewModel<MushafViewModel>()
    val leaves by mushaf.download.state.collectAsState()
    val mushafBytes by produceState(0L, leaves.running, leaves.stored) { if (!leaves.running) value = mushaf.storedBytes() }
    val heardChange by vm.keptText.changes.collectAsState()
    val heard by produceState(KeptAmount(), heardChange) { value = vm.keptText.amount() }
    val library = state.library
    val kept by vm.ownContent.items.collectAsState()
    val own = kept.orEmpty()
    val brought = vm.ownSounds.items.collectAsState().value.orEmpty()
    val focus = LocalFocusManager.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    val closeSearch = { focus.clearFocus(); search = ""; searching = false }
    BackHandler(searching, closeSearch)
    val storage = remember(state, listening.downloads.inventory, vm.offlinePackages, vm.televisionLibraryState.cycles) { state.storage(vm) }
    var order by rememberListOrder("downloads", ListOrder.downloads)
    val packs = remember(vm.offlinePackages, search, order) {
        vm.offlinePackages.filter { it.surahId != null }.groupBy { checkNotNull(it.surahId) }.toSortedMap()
            .filter { (surah, items) -> matchesListeningSearch(repo.surahs.first { it.id == surah }.name + " " + items.joinToString(" ") { it.shown }, search, surah.toString()) }.entries.toList().let { all -> when (order) {
                ListOrder.NAME -> all.sortedBy { (surah) -> searchText(repo.surahs.first { it.id == surah }.name) }
                ListOrder.SIZE -> all.sortedByDescending { it.value.sumOf { part -> part.bytes } }
                else -> all
            } }
    }
    // Recordings inside surah packs are shown with the rest of their pack.
    val groups = library?.lists.orEmpty().filter { it.origin != DeviceRecordingOrigin.CHAPTER_PACK }
    val matches = remember(groups, search, filter, order, listening.downloads.inventory) {
        groups.filter { (filter == null || it.origin == filter) && (matchesListeningSearch(it.name, search) || it.items.any { item -> matchesListeningSearch("${item.track.title} ${item.track.readerName} ${item.track.voice}", search, item.track.id.chapterId) }) }.let { all -> when (order) {
            ListOrder.NAME -> all.sortedBy { searchText(it.name) }
            ListOrder.SIZE -> all.sortedByDescending { it.ownBytes(vm) }
            else -> all
        } }
    }
    val origins = DeviceRecordingOrigin.entries.filter { origin -> if (origin == DeviceRecordingOrigin.CHAPTER_PACK) vm.offlinePackages.any { it.surahId != null } else groups.any { it.origin == origin } }
    val showsPacks = packs.isNotEmpty() && (filter == null || filter == DeviceRecordingOrigin.CHAPTER_PACK)
    val empty = library != null && groups.isEmpty() && vm.offlinePackages.isEmpty() && own.isEmpty() && brought.isEmpty()
    LaunchedEffect(origins, filter) { if (filter != null && filter !in origins) onFilter(null) }
    Column(Modifier.fillMaxSize()) {
        RuttilatTopBar(say(R.string.manage_downloads), onBack) {
            if (groups.size + packs.size > 4 || searching) IconButton({ if (searching) closeSearch() else searching = true }, Modifier.testTag("files-search-toggle")) { Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) say(R.string.close_search) else say(R.string.search_files)) }
            if (!empty) IconButton(onAdd, Modifier.testTag("new-offline-download")) { Icon(Icons.Outlined.Add, say(R.string.new_download)) }
        }
        AnimatedVisibility(searching) { SearchField(search, { search = it }, say(R.string.list_reciter_or_surah), Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("files-search"), opened = true, onDone = focus::clearFocus) }
        LazyColumn(Modifier.widthIn(max = 900.dp).fillMaxSize().testTag("offline-downloads-list"), list, contentPadding = PaddingValues(bottom = 28.dp)) {
            // Always the first item, so that sizes read a moment later are not laid out above the top of the page.
            item("storage") { if (!searching && !empty && (storage.isNotEmpty() || mushafBytes > 0 || own.isNotEmpty() || brought.isNotEmpty())) StorageCard(storage.map { (origin, bytes) -> StoredShare(origin.label, bytes, originTone(origin)) } + listOfNotNull(StoredShare(say(R.string.mushaf), mushafBytes, mushafTone).takeIf { mushafBytes > 0 }, StoredShare(say(R.string.own_content), own.sumOf { it.bytes } + brought.sumOf { it.bytes }, ownTone).takeIf { own.isNotEmpty() || brought.isNotEmpty() }), state.free) }
            item("transfers") { Transfers(vm) }
            if (state.failed) item("failed") { StateNotice(say(R.string.saved_files_could_not_read), action = say(R.string.try_again), onAction = state.retry) }
            if (library == null && !state.failed) item("reading") { WorkingLine(say(R.string.reading_saved_files)) }
            if (empty) item("empty") {
                // The Mushaf has its own card, with its own progress, so what is offered here is only what the reader still has to choose.
                EmptyPage(EmptyScene.LEAVES, say(R.string.ruttilat_without_connection), say(R.string.downloads_about)) {
                    RowGroup(Modifier.overMargin()) {
                        MushafShelf(mushaf)
                        StartingPoint(Icons.Outlined.Headphones, say(R.string.reciters_recitation), say(R.string.whole_mushaf_or_juz_amma_with), Modifier.testTag("download-recitation"), onRecitation)
                        StartingPoint(Icons.Outlined.MovieCreation, say(R.string.surah_studio), say(R.string.text_recitation_word_timing), Modifier.testTag("download-surah"), onNew)
                    }
                }
            }
            if (empty && !heard.isEmpty) item("heard") { HeardVerses(heard, vm, Modifier.animateItem(), onDelete) }
            if (library != null && !empty && !searching) {
                item("mushaf") {
                    Column {
                        GroupLabel(say(R.string.mushafs_by_riwayah))
                        MushafShelf(mushaf)
                    }
                }
                if (!heard.isEmpty) item("heard") { HeardVerses(heard, vm, Modifier.animateItem(), onDelete) }
                if (own.isNotEmpty()) item("own") { RowGroup(Modifier.animateItem().padding(top = 12.dp)) { OwnContentDoor(vm, null, onOpen = onOwn) } }
                if (brought.isNotEmpty()) item("brought") { BroughtSounds(brought, vm, Modifier.animateItem(), onDelete) }
                if (groups.isNotEmpty() || packs.isNotEmpty() || (own.isEmpty() && brought.isEmpty())) item("files") { GroupLabel(say(R.string.downloaded_files)) }
            }
            if (origins.size > 1 || groups.size + packs.size > 1) item("filters") {
                FilterStrip(Modifier.selectableGroup()) {
                    if (groups.size + packs.size > 1) ListOrderChoice("downloads", ListOrder.downloads, order, { order = it })
                    if (origins.size > 1) FilterWord(say(R.string.all), filter == null, { onFilter(null) }, Modifier.testTag("files-filter-all"))
                    if (origins.size > 1) origins.forEach { origin -> FilterWord(origin.label, filter == origin, { onFilter(origin) }, Modifier.testTag("files-filter-${origin.name}")) }
                }
            }
            items(matches, key = { "group-${it.key}" }) { group ->
                GroupRow(group, checkNotNull(library), vm, Modifier.animateItem().arrive(matches.indexOf(group).coerceAtMost(6)), onOpen, onDelete)
            }
            if (showsPacks) {
                item("packs") { PackHeading(library, vm) }
                items(packs, key = { "surah-${it.key}" }) { (surah, items) -> SurahPack(repo.surahs.first { it.id == surah }.name, surah, items, vm, Modifier.animateItem(), onDelete) }
            }
            if (library != null && !empty && matches.isEmpty() && !showsPacks && (searching || own.isEmpty() && brought.isEmpty())) item("none") { StateNotice(say(R.string.no_matching_file), action = if (searching) say(R.string.clear_search) else null, onAction = closeSearch) }
        }
    }
}

/** The verses that stayed after they were heard. They come without being asked for, so what they are is said beside their size. */
@Composable
private fun HeardVerses(heard: KeptAmount, vm: RuttilatViewModel, modifier: Modifier, onDelete: (DeviceDeletion) -> Unit) = Column(modifier) {
    GroupLabel(say(R.string.kept_while_used))
    RowGroup(Modifier.testTag("heard-verses")) {
        RuttilatRow(say(R.string.heard_verses), subtitle = say(R.string.heard_verses_about, surahsLabel(heard.surahs), downloadedRecordingCount(heard.recordings), storedDownloadSize(heard.bytes)),
            leading = { IconSeat(Icons.Outlined.Lyrics) }, trailing = {
                IconButton({ onDelete(DeviceDeletion(say(R.string.delete_heard_verses), say(R.string.delete_heard_verses_about)) { vm.deleteHeardVerses() }) }, Modifier.size(48.dp).testTag("delete-heard-verses")) {
                    Icon(Icons.Outlined.DeleteOutline, say(R.string.delete_heard_verses), tint = MaterialTheme.colorScheme.error)
                }
            })
    }
}

/** The recordings that came from an address or from the files of the device, and those behind videos of the sound alone, which go with their video. */
@Composable
private fun BroughtSounds(sounds: List<OwnSound>, vm: RuttilatViewModel, modifier: Modifier, onDelete: (DeviceDeletion) -> Unit) = Column(modifier) {
    GroupLabel(say(R.string.brought_recordings))
    RowGroup(Modifier.testTag("brought-sounds")) {
        sounds.forEach { sound ->
            val video = vm.projects.firstOrNull { it.sound?.id == sound.id }
            RuttilatRow(sound.title, Modifier.testTag("sound-${sound.id}"), listOfNotNull(timecode(sound.lengthMs).numerals(), storedDownloadSize(sound.bytes), video?.let { say(R.string.sound_of_video, it.title) } ?: sound.source.ifBlank { null }).joinToString(" · "),
                leading = { IconSeat(Icons.Outlined.GraphicEq) }, trailing = {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton({ menu = true }, Modifier.size(48.dp).testTag("sound-menu-${sound.id}")) { Icon(Icons.Outlined.MoreVert, say(R.string.options_for, sound.title), tint = Muted) }
                        DropdownMenu(menu, { menu = false }) {
                            UseInStudio(sound.track(1)) { menu = false }
                            MenuEntry(Icons.Outlined.Delete, say(R.string.delete_file), Modifier.testTag("sound-delete-${sound.id}"), enabled = video == null, danger = true) {
                                menu = false
                                onDelete(DeviceDeletion(say(R.string.delete_named, sound.title), say(R.string.brought_deleted_about, storedDownloadSize(sound.bytes))) { vm.deleteBrought(sound.id) })
                            }
                        }
                    }
                })
        }
    }
}

private class StoredShare(val label: String, val bytes: Long, val tone: Color)

private val ownTone: Color @Composable get() = if (palette.dark) Color(0xFFD09BBB) else Color(0xFF8A3F6B)
private val mushafTone: Color @Composable get() = if (palette.dark) Color(0xFFB9A7DC) else Color(0xFF5E4B8B)

@Composable
private fun originTone(origin: DeviceRecordingOrigin): Color = when (origin) {
    DeviceRecordingOrigin.PLAYER -> MaterialTheme.colorScheme.primary
    DeviceRecordingOrigin.STUDIO -> palette.gold
    DeviceRecordingOrigin.TELEVISION -> if (palette.dark) Color(0xFF8FB6D9) else Color(0xFF2F5F86)
    DeviceRecordingOrigin.CHAPTER_PACK -> if (palette.dark) Color(0xFFD59A85) else Color(0xFF8C4A36)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageCard(storage: List<StoredShare>, free: Long) {
    val total = storage.sumOf { it.bytes }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val grow by animateFloatAsState(if (shown || LocalReducedMotion.current) 1f else 0f, com.ruttilat.studio.design.RuttilatMotion.gentle(), label = "storage")
    Plate(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("files-storage")) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(storedDownloadSize(total), style = MaterialTheme.typography.headlineMedium)
            Text(if (free > 0) say(R.string.saved_free, storedDownloadSize(free).replace(' ', '\u00a0')) else say(R.string.saved), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Row(Modifier.fillMaxWidth(grow.coerceIn(.02f, 1f)).padding(vertical = 12.dp).height(10.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            storage.forEach { Box(Modifier.weight((it.bytes.toFloat() / total).coerceAtLeast(.02f)).fillMaxHeight().background(it.tone)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            storage.forEach { share ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(share.tone))
                    Text("${share.label} ${storedDownloadSize(share.bytes)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** Every download under way or waiting, whichever part of the app asked for it. */
@Composable
private fun Transfers(vm: RuttilatViewModel) {
    val listening = vm.listening
    val downloads = listening.downloads
    val lists = (listening.playlists as? ListeningLoad.Ready)?.value.orEmpty().filter { downloads.concerns(it.id) }
        .sortedBy { list -> if (downloads.progress?.playlistId == list.id) -1 else downloads.waiting.indexOfFirst { it.playlistId == list.id }.takeIf { it >= 0 } ?: Int.MAX_VALUE }
    val television = vm.televisionLibraryState.takeIf { it.busy && it.downloadingId != null }
    if (lists.isEmpty() && television == null && !vm.offlineBusy) return
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("files-transfers"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lists.forEach { DownloadStrip(it, listening, title = it.name) }
        if (television != null) Working(say(R.string.quran_television_cycle), television.status, "cancel-television-download", { vm.televisionLibrary?.cancel() }) {
            vm.televisionLibrary?.transfer?.let { meter -> val progress by meter.progress.collectAsState(); DownloadProgressDetails(progress, television.progress) }
        }
        if (vm.offlineBusy) Working(say(R.string.surah_data_studio), vm.offlineStatus, "cancel-offline-download", vm::cancelOfflineDownload) {
            vm.offlineTransfer?.let { meter -> val progress by meter.progress.collectAsState(); DownloadProgressDetails(progress, vm.offlineProgress, vm.offlineSingleBody) }
        }
    }
}

@Composable
private fun Working(title: String, status: String?, tag: String, onStop: () -> Unit, progress: @Composable () -> Unit) {
    Plate(Modifier.fillMaxWidth(), padding = PaddingValues(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            IconButton(onStop, Modifier.testTag(tag)) { Icon(Icons.Filled.Pause, say(R.string.stop_download)) }
        }
        Box(Modifier.padding(end = 10.dp, top = 4.dp)) { progress() }
    }
}

/** The bytes that belong to the group itself: a playlist may also play recordings that others keep. */
internal fun DeviceRecordingList.ownBytes(vm: RuttilatViewModel): Long =
    if (origin == DeviceRecordingOrigin.PLAYER) vm.listening.downloads.inventory[key.substringAfter(':')].orEmpty().values.sum() else items.sumOf { it.bytes }

internal fun DeviceRecordingList.summary(vm: RuttilatViewModel): String {
    val bytes = ownBytes(vm)
    return listOfNotNull(downloadedRecordingCount(items.size), if (bytes > 0) storedDownloadSize(bytes) else say(R.string.from_other_files_device), say(R.string.incomplete).takeIf { partial }).joinToString(" · ")
}

internal fun DeviceRecordingList.asPlaylist() = ListeningPlaylist(key.substringAfter(':'), name, items.map { it.track })

internal fun DeviceRecordingList.deletion(library: DeviceRecordingLibrary, vm: RuttilatViewModel): DeviceDeletion = DeviceDeletion(say(R.string.delete_files_downloads, name),
    say(R.string.deletes_from_device, downloadedRecordingCount(items.size), storedDownloadSize(ownBytes(vm))) + when {
        origin == DeviceRecordingOrigin.PLAYER -> say(R.string.list_recitations_stay_play_from_internet)
        key.startsWith("project:") -> say(R.string.project_stays_as_sound_downloaded_again)
        key.startsWith("cycle:") -> say(R.string.cycle_stays_saved_can_download_again)
        else -> say(R.string.projects_lists_stay_as_they)
    }) { vm.removeDeviceRecordings(this, library) }

@Composable
private fun GroupRow(group: DeviceRecordingList, library: DeviceRecordingLibrary, vm: RuttilatViewModel, modifier: Modifier, onOpen: (DeviceRecordingList) -> Unit, onDelete: (DeviceDeletion) -> Unit) {
    val listening = vm.listening
    var menu by remember { mutableStateOf(false) }
    val list = remember(group) { group.asPlaylist() }
    val playing = listening.steadyPlayback.showsPause && listening.playbackQueue.size == group.items.size && group.items.any { it.track.id == listening.steadyPlayback.track?.id }
    val busy = vm.removingDeviceFiles || vm.offlineDeleting || vm.televisionLibraryState.busy && group.origin == DeviceRecordingOrigin.TELEVISION || listening.downloads.removingId == list.id
    Row(modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = say(R.string.show_files)) { onOpen(group) }.heightIn(min = 76.dp).testTag("device-group-${group.key}").padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PlaylistCover(list, listening, Modifier.size(58.dp))
        Column(Modifier.weight(1f)) {
            Text(group.name, style = MaterialTheme.typography.titleMedium, maxLines = 4, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.titleMedium.whole(.75f))
            Text(remember(list) { list.voices { null }.credits() }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(originTone(group.origin)))
                Text("${group.origin.label} · ${group.summary(vm)}", style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }
        IconButton({ if (playing) listening.playPause() else listening.playDownloaded(group.items.map { it.track }) }, Modifier.size(48.dp).testTag("device-play-${group.key}")) {
            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) say(R.string.pause) else say(R.string.play_downloads, group.name), tint = MaterialTheme.colorScheme.primary)
        }
        Box {
            IconButton({ menu = true }, Modifier.size(48.dp).testTag("device-menu-${group.key}")) { Icon(Icons.Outlined.MoreVert, say(R.string.options_downloads, group.name), tint = Muted) }
            DropdownMenu(menu, { menu = false }) {
                MenuEntry(Icons.Outlined.Tv, say(R.string.play_quran_television)) { menu = false; vm.startTelevisionPlaylist(group.name, group.items.map { it.track }) }
                MenuEntry(Icons.Outlined.Delete, say(R.string.delete_files), Modifier.testTag("device-delete-${group.key}"), enabled = !busy && group.ownBytes(vm) > 0, danger = true) { menu = false; onDelete(group.deletion(library, vm)) }
            }
        }
    }
}

@Composable
private fun PackHeading(library: DeviceRecordingLibrary?, vm: RuttilatViewModel) {
    val recordings = library?.lists.orEmpty().filter { it.origin == DeviceRecordingOrigin.CHAPTER_PACK }.flatMap { it.items }.map { it.track }
    GroupLabel(say(R.string.surah_packages), action = say(R.string.play_their_recitations).takeIf { recordings.isNotEmpty() }) { vm.listening.playDownloaded(recordings) }
    val status = if (vm.offlineDeleting) say(R.string.deleting) else vm.offlineStatus.takeIf { !vm.offlineBusy }
    (vm.offlineError ?: status)?.let { Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = if (vm.offlineError != null) MaterialTheme.colorScheme.error else Muted) }
}

private fun OfflinePackage.contents(): String = when (kind) { "text" -> say(R.string.text); "timing" -> say(R.string.timing); "audio" -> say(R.string.recitation); "translation" -> say(R.string.translation); else -> label.substringAfter(" · ") }

/** One surah's saved parts under its name. They open in place, each with its own size and deletion. */
@Composable
private fun SurahPack(name: String, surah: Int, items: List<OfflinePackage>, vm: RuttilatViewModel, modifier: Modifier, onDelete: (DeviceDeletion) -> Unit) {
    var open by rememberSaveable(surah) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "expand")
    val busy = vm.offlineBusy || vm.offlineDeleting
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.semantics { stateDescription = if (open) say(R.string.parts_shown) else say(R.string.collapsed) }.heightIn(min = 68.dp).testTag("offline-chapter-$surah").padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            KhatimBadge(numeral(surah))
            Column(Modifier.weight(1f)) {
                Text(say(R.string.surah_named, name), style = MaterialTheme.typography.titleMedium)
                Text("${items.map { it.contents() }.distinct().joinToString(say(R.string.list_separator))} · ${storedDownloadSize(items.sumOf { it.bytes })}", style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ExpandMore, null, Modifier.graphicsLayer { rotationZ = turn }, tint = Muted)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 74.dp, end = 4.dp, bottom = 8.dp)) {
                items.forEach { item ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.shown.substringAfter(" · "), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(storedDownloadSize(item.bytes), style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        IconButton({ onDelete(DeviceDeletion(say(R.string.delete_named, item.shown), say(R.string.delete_part_about, storedDownloadSize(item.bytes))) { vm.deleteOfflinePackages(listOf(item.id)) }) },
                            Modifier.size(48.dp).testTag("offline-package-delete-${item.id}"), !busy) { Icon(Icons.Outlined.Delete, say(R.string.delete_item, item.shown), tint = Muted) }
                    }
                }
                if (items.size > 1) TextButton({ onDelete(DeviceDeletion(say(R.string.delete_package_surah, name), say(R.string.delete_package_about, numeral(items.size), storedDownloadSize(items.sumOf { it.bytes }))) { vm.deleteOfflinePackages(items.map { it.id }) }) },
                    Modifier.heightIn(min = 48.dp).testTag("offline-chapter-delete-$surah"), !busy) { Text(say(R.string.delete_whole_package), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
