package com.ruttilat.studio.ui.listening

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.LocalSharedShown
import com.ruttilat.studio.design.LocalSharedStage
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.ScreenTitle
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.design.depthTransition
import com.ruttilat.studio.design.fadeThrough
import com.ruttilat.studio.design.shortWindow
import com.ruttilat.studio.data.OwnPlace
import com.ruttilat.studio.ui.own.OwnContentDoor
import com.ruttilat.studio.ui.own.OwnContentPage
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.files.DeviceFilesScreen
import com.ruttilat.studio.ui.television.TelevisionLibraryScreen
import com.ruttilat.studio.ui.television.TelevisionSetupScreen

private const val EXPLORE = 0
private const val PLAYLISTS = 1
private const val TELEVISION = 2

/** The listening place: discovery, saved playlists and the television, side by side. */
@Composable
internal fun ListeningHub(studio: RuttilatViewModel, model: ListeningViewModel, onOpenPlayer: () -> Unit, onSources: () -> Unit) {
    val focus = LocalFocusManager.current
    val holder = rememberSaveableStateHolder()
    val discoveryList = rememberLazyListState()
    val actions = remember { PlaylistActions() }
    val reduced = LocalReducedMotion.current
    var section by rememberSaveable { mutableIntStateOf(EXPLORE) }
    var search by rememberSaveable { mutableStateOf("") }
    var readerKey by rememberSaveable { mutableStateOf<String?>(null) }
    var playlistId by rememberSaveable { mutableStateOf<String?>(null) }
    var downloads by rememberSaveable { mutableStateOf(false) }
    var ownContent by rememberSaveable { mutableStateOf(false) }
    var origin by rememberSaveable { mutableStateOf<String?>(null) }
    var creatingCycle by rememberSaveable { mutableStateOf(false) }
    var pickedChapter by rememberSaveable { mutableStateOf<String?>(null) }
    var addingReader by rememberSaveable { mutableStateOf(false) }
    var ready by rememberSaveable { mutableStateOf<ReadyList?>(null) }
    var choosingReady by rememberSaveable { mutableStateOf(false) }
    var playlistReader by remember { mutableStateOf<ListeningReader?>(null) }

    DisposableEffect(model) {
        model.enter()
        onDispose { model.cancelDiscoverySetup() }
    }
    val repo = studio.repository
    LaunchedEffect(section, repo) { if (section == TELEVISION && repo != null && !studio.televisionActive) studio.showTelevisionSetup() }
    DisposableEffect(section) { onDispose { studio.televisionSetup = false } }
    LaunchedEffect(pickedChapter, addingReader) { if (pickedChapter != null || addingReader) model.loadFullCatalog() }
    val catalog = (model.catalog as? ListeningLoad.Ready)?.value
    val reader = catalog?.readers?.firstOrNull { it.key == readerKey } ?: remember(readerKey) { readerKey?.let(::typedArchiveReader) }
    val playlist = (model.playlists as? ListeningLoad.Ready)?.value.orEmpty().firstOrNull { it.id == playlistId }
    LaunchedEffect(readerKey, reader) { reader?.let(model::loadReader) }

    fun open(target: Int) {
        focus.clearFocus()
        if (target != EXPLORE && model.discoveryStart == ListeningLoad.Loading) model.cancelDiscoverySetup()
        section = target
    }
    BackHandler(section != EXPLORE) { open(EXPLORE) }

    // Depth inside the place: 0 for the peer sections, 1 for a reader, a playlist, downloads or a new cycle.
    val level = when {
        section == EXPLORE && reader != null -> "reader"
        section == PLAYLISTS && playlist != null -> "playlist"
        downloads && repo != null -> "downloads"
        ownContent && section != EXPLORE -> "own"
        section == TELEVISION && creatingCycle && repo != null -> "cycle"
        else -> "root"
    }
    BackHandler(level != "root") {
        when (level) {
            "reader" -> readerKey = null
            "playlist" -> playlistId = null
            "downloads" -> downloads = false
            "own" -> ownContent = false
            "cycle" -> creatingCycle = false
        }
    }
    SharedTransitionLayout { CompositionLocalProvider(LocalSharedStage provides this) {
    AnimatedContent(level, Modifier.fillMaxSize().imePadding().testTag("listening-mode"),
        // The portrait travels to its page, so the page itself only fades; other levels slide.
        transitionSpec = { if ("reader" in setOf(targetState, initialState) && origin != null) fadeThrough(reduced) else depthTransition(targetState != "root", reduced) },
        contentAlignment = Alignment.TopCenter, label = "listening") { shown -> CompositionLocalProvider(LocalSharedShown provides this) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            when (shown) {
                "reader" -> reader?.let {
                    ReciterPage(it, catalog?.chapters.orEmpty(), model, origin, onBack = { readerKey = null }, onAdd = { track -> actions.add(listOf(track)) },
                        onSaveReader = { tracks, name -> actions.add(tracks, name) })
                }
                "playlist" -> playlist?.let {
                    PlaylistPage(it, model, actions, onBack = { playlistId = null }, onAddRecitations = { addingReader = true },
                        onTelevision = { studio.startTelevisionPlaylist(it.name, it.tracks) })
                }
                "downloads" -> repo?.let { DeviceFilesScreen(studio, it, onBack = { downloads = false }, onOpenPlaylist = { id -> section = PLAYLISTS; playlistId = id }) }
                "own" -> OwnContentPage(studio, if (section == TELEVISION) OwnPlace.TELEVISION else OwnPlace.PLAYER, onBack = { ownContent = false }, onOpenPlayer)
                "cycle" -> repo?.let {
                    TelevisionSetupScreen(studio, it, onStart = { queue, name -> studio.saveAndStartTelevision(queue, name) { creatingCycle = false } },
                        onBack = { creatingCycle = false }, onDownload = { queue, name -> studio.downloadTelevision(queue, name); creatingCycle = false })
                }
                else -> Column(Modifier.fillMaxSize()) {
                    val short = shortWindow()
                    val tabs: @Composable (Modifier) -> Unit = { shape ->
                        PageTabs(listOf(say(R.string.reciters), say(R.string.my_lists), say(R.string.television)), section, ::open, shape, listOf("listening-home", "listening-library", "open-television"))
                    }
                    ScreenTitle(say(R.string.player)) {
                        if (short) tabs(Modifier.width(400.dp).padding(end = 8.dp))
                        IconButton({ model.cancelDiscoverySetup(); onSources() }, Modifier.testTag("listening-sources")) { Icon(Icons.Outlined.Hub, say(R.string.sources)) }
                    }
                    if (!short) tabs(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    AnimatedContent(section, Modifier.weight(1f), transitionSpec = { fadeThrough(reduced) }, label = "section") { target ->
                        when (target) {
                            PLAYLISTS -> ListeningLibrary(model, actions, onOpen = { playlistId = it }, onFromReader = { ready = null; addingReader = true }, onReady = { choosingReady = true }, onDownloads = { downloads = true },
                                own = { OwnContentDoor(studio, OwnPlace.PLAYER) { ownContent = true } })
                            TELEVISION -> if (repo == null) StateNotice(studio.startupError ?: say(R.string.preparing_television_list), busy = studio.startupError == null,
                                action = say(R.string.try_again).takeIf { studio.startupError != null }, onAction = { studio.refreshConnection(); studio.loadQuran() })
                            else TelevisionLibraryScreen(studio, repo, studio.televisionLibraryState, onCreate = { creatingCycle = true }, onOpenCycle = studio::openTelevisionCycle,
                                onResume = { studio.televisionLibrary?.resume(it) }, onCancel = { studio.televisionLibrary?.cancel() },
                                onRemove = { studio.televisionLibrary?.remove(it) }, onRemoveDownload = { id, chapter -> studio.televisionLibrary?.removeDownload(id, chapter) }, onFiles = { downloads = true }, onOwn = { ownContent = true })
                            else -> holder.SaveableStateProvider("discovery") {
                                ReciterDirectory(model, search, onSearch = { search = it },
                                    onPerson = { person, from -> model.cancelDiscoverySetup(); focus.clearFocus(); origin = from; readerKey = person.readers.first().key },
                                    onArchive = { model.cancelDiscoverySetup(); origin = null; readerKey = it.key },
                                    onChapter = { focus.clearFocus(); pickedChapter = it.id },
                                    onPlay = { chosen, chapter -> focus.clearFocus(); model.play(listOf(chosen.track(chapter))); onOpenPlayer() },
                                    onRandomStarted = { focus.clearFocus(); onOpenPlayer() }, listState = discoveryList)
                            }
                        }
                    }
                }
            }
        }
    } }
    } }
    val chapter = pickedChapter?.let { id -> catalog?.chapters?.firstOrNull { it.id == id } }
    if (chapter != null && catalog != null) ReciterSheet(chapter, catalog.readers, model = model, onDismiss = { pickedChapter = null }, onSelect = { chosen ->
        pickedChapter = null
        model.play(listOf(chosen.track(chapter)))
        onOpenPlayer()
    })
    if (addingReader) {
        val chosen = playlistReader
        val close = { addingReader = false; playlistReader = null; ready = null }
        val set = ready.takeIf { playlist == null }
        when {
            chosen != null -> RecitationChecklist(chosen, playlist, model, onChooseAnother = { playlistReader = null }, onDismiss = close, wanted = set?.chapters) { tracks ->
                close()
                if (playlist != null) model.addTracks(playlist.id, tracks)
                else { actions.add(tracks, set?.let { say(R.string.list_by_reciter, it.label, chosen.voice) } ?: chosen.playlistName()); actions.creating = true }
            }
            catalog != null -> ReciterSheet(null, catalog.readers, model = model, onDismiss = close, onSelect = { playlistReader = it }, title = say(R.string.which_reciter))
            else -> RuttilatSheet(close, title = say(R.string.which_reciter)) {
                val failure = model.catalog as? ListeningLoad.Error
                if (failure != null) StateNotice(failure.message, action = say(R.string.try_again), onAction = model::retryUnavailableSources)
                else WorkingLine(say(R.string.loading_reciters), Modifier.padding(bottom = 24.dp))
            }
        }
    }
    if (choosingReady) ReadyListsSheet({ choosingReady = false }) { ready = it; choosingReady = false; addingReader = true }
    PlaylistActionDialogs(actions, model, onSaved = { if (section == PLAYLISTS) playlistId = it }, onDeleted = { playlistId = null })
}

/** The full player covers whichever place started it, and hands the reader back to the same spot. */
@Composable
internal fun PlayerLayer(studio: RuttilatViewModel, model: ListeningViewModel, onOpenMushaf: (() -> Unit)?, onBack: () -> Unit) {
    val actions = remember { PlaylistActions() }
    BackHandler(onBack = onBack)
    ListeningNowPlaying(model, settings = studio, onBack = onBack, onAdd = { actions.add(listOf(it)) }, onAddReader = { actions.wholeReader = it }, onOpenMushaf = onOpenMushaf)
    PlaylistActionDialogs(actions, model, onSaved = {}, onDeleted = {})
}
