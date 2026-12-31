package com.ruttilat.studio.ui.shell

import com.ruttilat.studio.data.news.NewsStore
import com.ruttilat.studio.ui.news.NewsPage
import android.Manifest
import android.content.ClipData
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ruttilat.studio.ui.advice.AdvicePage
import com.ruttilat.studio.data.advice.AdviceStore
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.ui.lessons.LessonsViewModel
import com.ruttilat.studio.ui.lessons.LessonsScreen
import com.ruttilat.studio.ui.lessons.FilmPage
import com.ruttilat.studio.design.depthTransition
import com.ruttilat.studio.LastStop
import com.ruttilat.studio.R
import com.ruttilat.studio.RuttilatApplication
import com.ruttilat.studio.data.AppPreferences
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.khatma.Wird
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.more.LanguageWelcome
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.NoticeBar
import com.ruttilat.studio.design.RuttilatMotion
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.fadeThrough
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.riseIn
import com.ruttilat.studio.design.sinkOut
import com.ruttilat.studio.studio.ActiveTransfers
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.home.TodayScreen
import com.ruttilat.studio.ui.khatma.KhatmaScreen
import com.ruttilat.studio.ui.khatma.KhatmaSetup
import com.ruttilat.studio.ui.khatma.WirdFinished
import com.ruttilat.studio.ui.listening.ListeningHub
import com.ruttilat.studio.ui.listening.PlayerLayer
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.ui.listening.listeningPlayerBackground
import com.ruttilat.studio.ui.listening.text
import com.ruttilat.studio.ui.more.MoreScreen
import com.ruttilat.studio.ui.mushaf.MushafHome
import com.ruttilat.studio.ui.mushaf.MushafReader
import com.ruttilat.studio.ui.mushaf.MushafViewModel
import com.ruttilat.studio.ui.mushaf.RiwayahWelcome
import com.ruttilat.studio.ui.sources.SourcesScreen
import com.ruttilat.studio.ui.studio.CreateProjectSheet
import com.ruttilat.studio.ui.mushaf.LocalMushafDoor
import com.ruttilat.studio.ui.studio.LocalQuranText
import com.ruttilat.studio.ui.studio.LocalStudioDoor
import com.ruttilat.studio.ui.studio.surahOf
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.studio.UntimedRecording
import com.ruttilat.studio.ui.studio.VerseTimingPage
import com.ruttilat.studio.ui.studio.StudioEditor
import com.ruttilat.studio.ui.studio.StudioHome
import com.ruttilat.studio.ui.studio.StudioScenePreview
import com.ruttilat.studio.ui.television.FittedScene
import com.ruttilat.studio.ui.television.TelevisionPlaybackScreen
import com.ruttilat.studio.ui.television.TelevisionWindowEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a notification asked the app to open. */
enum class LaunchTarget { PLAYER, WIRD, MUSHAF, PROJECT, ADVICE, REMINDED_ADVICE, NEWS }

/** An open Mushaf: a page, the wird it belongs to, a verse to point at when it was reached by search, and the narration it is open in while another one is chosen. */
private data class Reading(val page: Int, val wird: Int = -1, val verse: AyahRef? = null, val guest: Riwayah? = null) {
    companion object {
        val Saver = listSaver<Reading?, Any>(save = { it?.let { r -> listOf(r.page, r.wird, r.verse?.key.orEmpty(), r.guest?.storageValue.orEmpty()) } ?: emptyList() },
            restore = { if (it.size < 4) null else Reading(it[0] as Int, it[1] as Int, AyahRef.restore(it[2] as String), Riwayah.from(it[3] as String)) })
    }
}

private enum class KhatmaLayer { NONE, DETAILS, SETUP }

private data class Draft(val surah: Int, val first: Int, val last: Int, val recording: ListeningTrack? = null) {
    companion object {
        val Saver = listSaver<Draft?, Any>(save = { it?.let { d -> listOfNotNull(d.surah, d.first, d.last, d.recording?.let { one -> with(UntimedRecording.Saver) { save(UntimedRecording(one, null)) } }) } ?: emptyList() },
            restore = { if (it.size < 3) null else Draft(it[0] as Int, it[1] as Int, it[2] as Int, it.getOrNull(3)?.let(UntimedRecording.Saver::restore)?.track) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuttilatApp(vm: RuttilatViewModel = viewModel(), launch: LaunchTarget? = null, onLaunched: () -> Unit = {}) {
    val listening = (LocalContext.current.applicationContext as RuttilatApplication).listening
    val mushaf: MushafViewModel = viewModel()
    val khatma by mushaf.khatma.state.collectAsState()
    val reading by mushaf.store.state.collectAsState()
    val reduced = LocalReducedMotion.current
    val places = rememberSaveableStateHolder()
    var place by rememberSaveable { mutableStateOf(Place.TODAY) }
    var open by rememberSaveable(stateSaver = Reading.Saver) { mutableStateOf(null) }
    var khatmaLayer by rememberSaveable { mutableStateOf(KhatmaLayer.NONE) }
    var finished by rememberSaveable { mutableStateOf(false) }
    var lessons by rememberSaveable { mutableStateOf(false) }
    val lessonsModel: LessonsViewModel = viewModel()
    var player by rememberSaveable { mutableStateOf(false) }
    /** The page of the advices, with the one it opens at. */
    var advice by rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var sources by rememberSaveable { mutableStateOf(false) }
    var news by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(stateSaver = Draft.Saver) { mutableStateOf(null) }
    var request by rememberSaveable(stateSaver = RecitationRequest.Saver) { mutableStateOf(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val readerKey = vm.indexListeningReaderKey(reading.riwayah)
    val repo = vm.repository

    fun play(next: RecitationRequest, key: String) {
        val from = next.from ?: return
        mushaf.listen(key, from, next.until) { if (next.openPlayer) player = true }
    }
    fun recite(next: RecitationRequest) {
        request = next
        if (readerKey == null) choosing = true else play(next, readerKey)
    }
    fun reciteWird(wird: Wird) {
        val stretch = wird.stretches.first()
        recite(RecitationRequest(stretch.start, stretch.endInclusive))
        open = Reading(wird.print.structure.pageOf(stretch.start), khatma.active?.done ?: -1)
    }

    LaunchedEffect(launch, vm.televisionActive, listening.loadingResume, repo != null, vm.startupError) {
        if (launch != null && launch != LaunchTarget.PLAYER) vm.leaveFollowingTelevision()
        when (launch) {
            LaunchTarget.PLAYER -> if (listening.televisionQueueName != null) onLaunched() else if (!vm.televisionActive && !listening.loadingResume) {
                player = listening.hasPlayback
                onLaunched()
            }
            LaunchTarget.WIRD -> {
                val active = khatma.active
                val wird = active?.current
                player = false
                if (wird != null) open = Reading(active.resumePage ?: wird.pages.first(), active.done) else khatmaLayer = KhatmaLayer.DETAILS
                onLaunched()
            }
            LaunchTarget.MUSHAF -> {
                player = false
                open = Reading(reading.lastPage ?: 1)
                onLaunched()
            }
            LaunchTarget.PROJECT -> {
                player = false
                open = null
                place = Place.STUDIO
                if (repo != null && vm.editor == null) { draft = Draft(1, 1, reading.riwayah.mushaf.ayahCount(1)); onLaunched() } else if (vm.startupError != null || vm.editor != null) onLaunched()
            }
            LaunchTarget.ADVICE, LaunchTarget.REMINDED_ADVICE -> {
                player = false
                open = null
                val store = AdviceStore.from(context)
                advice = (if (launch == LaunchTarget.ADVICE) store.touched ?: store.shown()?.id else store.reminded).orEmpty()
                onLaunched()
            }
            LaunchTarget.NEWS -> { player = false; open = null; news = true; onLaunched() }
            null -> Unit
        }
    }
    LaunchedEffect(Unit) { AdviceStore.from(context).appOpened() }
    LaunchedEffect(Unit) { NewsStore.from(context).appOpened() }
    // A restored session waits in the dock; it never takes over the first screen.
    LaunchedEffect(listening.openRestoredPlayer) { if (listening.openRestoredPlayer) listening.restoredPlayerOpened() }
    LaunchedEffect(listening.hasPlayback) { if (!listening.hasPlayback) player = false }

    val lifecycleOwner = LocalLifecycleOwner.current
    AskAboutNotifications(listening.steadyPlayback.showsPause || vm.previewPlaying && vm.televisionActive)
    DisposableEffect(lifecycleOwner, listening) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                // A kept download continues behind a notification. One that could not be kept stops cleanly with its bytes.
                if (!ActiveTransfers.kept) ActiveTransfers.pauseAll()
                vm.onAppStopped()
            }
            if (event == Lifecycle.Event.ON_RESUME) { vm.onAppResumed(); vm.refreshProjects() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val scenePreview = remember(vm) { movableContentOf<Modifier> { TelevisionScene(vm, it) } }
    val television = vm.televisionActive && repo != null || vm.televisionFollows
    val editing = repo != null && vm.editor != null && !television
    val showsPlayer = player && listening.hasPlayback
    var spoken by remember { mutableStateOf(InterfaceText.answered(context)) }
    var introduced by rememberSaveable { mutableStateOf(false) }
    val timing = vm.timer.work != null && repo != null
    val covered = timing || television || lessonsModel.film != null || editing || showsPlayer || open != null || khatmaLayer != KhatmaLayer.NONE || sources || news || advice != null || reading.chosen == null || !spoken
    val current = when { timing -> "timing"; television -> "television"; editing -> "editor"; showsPlayer -> "player"; else -> place.name.lowercase() }
    LaunchedEffect(current) { withContext(Dispatchers.IO) { LastStop.at(context, current) } }
    TelevisionWindowEffect(vm.televisionActive && vm.televisionFullscreen || vm.televisionFollows, vm.televisionPortrait, vm.televisionKeepScreenOn)
    val view = LocalView.current
    val lightBars = MaterialTheme.colorScheme.background.luminance() > .5f && !television && !timing && (!editing || showsPlayer)
    SideEffect {
        (view.context as? android.app.Activity)?.let { activity ->
            WindowCompat.getInsetsController(activity.window, view).apply { isAppearanceLightStatusBars = lightBars; isAppearanceLightNavigationBars = lightBars }
        }
    }

    val studioDoor: (ListeningTrack) -> Unit = { chosen -> val surah = chosen.surahOf() ?: 1; val part = chosen.id.ayahs; draft = Draft(surah, part?.first ?: 1, part?.last ?: reading.riwayah.mushaf.ayahCount(surah), chosen) }
    CompositionLocalProvider(LocalQuranText provides repo, LocalStudioDoor provides studioDoor.takeIf { repo != null }, LocalMushafDoor provides { open = Reading(mushaf.store.state.value.lastPage ?: 1) }) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = Ink) {
        Box(Modifier.fillMaxSize()) {
            BackHandler(place != Place.TODAY) { place = Place.TODAY }
            fun go(target: Place) {
                if (target != place) vm.stopPlayback()
                place = target
            }
            val content: @Composable () -> Unit = {
                AnimatedContent(place, Modifier.fillMaxSize(), transitionSpec = { fadeThrough(reduced) }, label = "place") { shown ->
                    places.SaveableStateProvider(shown.name) {
                        when (shown) {
                            Place.TODAY -> TodayScreen(khatma, reading, vm.projects, listening.hasPlayback,
                                onReadWird = { _, page -> open = Reading(page, khatma.active?.done ?: -1) }, onListenWird = { reciteWird(it) },
                                onKhatma = { khatmaLayer = KhatmaLayer.DETAILS }, onNewKhatma = { khatmaLayer = KhatmaLayer.SETUP },
                                onOpenMushaf = { open = Reading(it) }, onPlayer = { go(Place.PLAYER) }, onOpenProject = vm::openProject,
                                onNewProject = { if (repo == null) go(Place.STUDIO) else draft = Draft(1, 1, reading.riwayah.mushaf.ayahCount(1)) }, onStudio = { go(Place.STUDIO) }, onNews = { news = true })
                            Place.MUSHAF -> AnimatedContent(lessons, transitionSpec = { depthTransition(targetState, reduced) }, label = "mushaf") { studying ->
                                if (studying) LessonsScreen(lessonsModel, listening) { lessons = false } else MushafHome(mushaf, onOpen = { page, verse -> open = Reading(page, verse = verse) }, onListen = { recite(RecitationRequest.surah(it, reading.riwayah)) },
                                onCreateProject = { surah, first, last -> if (repo == null) go(Place.STUDIO) else draft = Draft(surah, first, last) }, onLessons = { lessons = true })
                            }
                            Place.PLAYER -> ListeningHub(vm, listening, onOpenPlayer = { player = true }, onSources = { sources = true })
                            Place.STUDIO -> StudioHome(vm, repo, onCreate = { draft = Draft(1, 1, reading.riwayah.mushaf.ayahCount(1)) })
                            Place.MORE -> MoreScreen(vm, repo, reading.edition, mushaf::read, readerKey, onChooseReader = { request = RecitationRequest(); choosing = true }, onSources = { sources = true }, onAdvice = { advice = "" }, onNews = { news = true })
                        }
                    }
                }
            }
            // One instance for both window shapes. Built anew on a turn of the screen, the page underneath would take the back key from what covers it.
            val latest by rememberUpdatedState(content)
            val underneath = remember { movableContentOf { latest() } }
            // What is covered is neither read aloud nor reached with a remote control.
            BoxWithConstraints(Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics { }.focusProperties { onEnter = { cancelFocusChange() } }.focusGroup() else Modifier)) {
                val rail = maxWidth >= 840.dp || maxHeight < 480.dp && maxWidth > maxHeight
                if (rail) Row(Modifier.fillMaxSize()) {
                    Rail(place, ::go)
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End))) { underneath(); if (!covered) NoticeHost(Modifier.align(Alignment.BottomCenter)) }
                        Surface(color = palette.dock) { MiniPlayer(listening, !covered) { player = true } }
                    }
                } else Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        ) { underneath(); if (!covered) NoticeHost(Modifier.align(Alignment.BottomCenter)) }
                    // Typing needs the height; the dock returns with the keyboard gone.
                    if (!WindowInsets.isImeVisible) Dock(place, ::go, listening, !covered) { player = true }
                }
            }

            // The page is drawn once its narration is open, and that narration stays until the page has gone.
            var turned by remember(open) { mutableStateOf(reading.guest == open?.guest) }
            LaunchedEffect(open) {
                if (open == null && !reduced) delay(RuttilatMotion.STANDARD.toLong())
                mushaf.store.visit(open?.guest)
                turned = true
            }
            Layer(open != null && turned, reduced) {
                val current = open ?: remember { open } ?: return@Layer
                val active = khatma.active
                val wird = active?.takeIf { current.wird in 0 until it.days }?.wird(current.wird)
                MushafReader(mushaf, current.page, wird, spotlight = current.verse,
                    onListen = { from, until -> recite(RecitationRequest(from, until)) }, onChooseReader = { request = RecitationRequest(it); choosing = true },
                    onOpenPlayer = { player = true },
                    onCreateProject = { from, to -> if (repo == null) { open = null; go(Place.STUDIO) } else draft = Draft(from.surah, from.ayah, if (to.surah == from.surah) to.ayah else reading.riwayah.mushaf.ayahCount(from.surah)) },
                    onFinishWird = if (active != null && current.wird == active.done) ({ mushaf.khatma.finishWird(); open = null; finished = true }) else null,
                    onClose = { open = null })
            }
            Layer(khatmaLayer != KhatmaLayer.NONE && open == null, reduced) {
                if (khatmaLayer == KhatmaLayer.SETUP) KhatmaSetup(reading.edition, onStart = { mushaf.khatma.start(it); khatmaLayer = KhatmaLayer.NONE; place = Place.TODAY }, onBack = { khatmaLayer = KhatmaLayer.NONE })
                else if (khatmaLayer == KhatmaLayer.DETAILS) KhatmaScreen(mushaf.khatma, onRead = { wird, page ->
                    open = Reading(page, khatma.active?.let { plan -> plan.ends.indices.firstOrNull { plan.wird(it) == wird } } ?: -1)
                }, onListen = { reciteWird(it) }, onNew = { khatmaLayer = KhatmaLayer.SETUP }, onBack = { khatmaLayer = KhatmaLayer.NONE })
            }
            val film = lessonsModel.film
            Layer(film != null, reduced) { (film ?: remember { film })?.let { FilmPage(lessonsModel, it) } }
            Layer(advice != null, reduced) { var asked by rememberSaveable { mutableStateOf("") }; advice?.let { asked = it }; AdvicePage(asked.ifEmpty { null }) { advice = null } }
            Layer(news, reduced) { NewsPage({ vm.message = it }) { news = false } }
            Layer(sources, reduced) { SourcesScreen(listening, onBack = { sources = false }) }
            Layer(editing, reduced) {
                val source = vm.repository
                if (source != null && vm.editor != null) { StudioEditor(vm, source); com.ruttilat.studio.design.RuttilatEditorTheme { StudioFirstLook(vm.projects.size <= 1) } }
            }
            Layer(timing, reduced) {
                val source = vm.repository
                if (source != null && vm.timer.work != null) com.ruttilat.studio.design.RuttilatEditorTheme { VerseTimingPage(vm, source, vm::timedByHand) }
            }
            if (introduced) FirstLook { introduced = false }
            if (reading.chosen == null) RiwayahWelcome { mushaf.read(it); introduced = true }
            if (!spoken) LanguageWelcome { InterfaceText.answer(context); spoken = true }
            if (television) TelevisionPlaybackScreen(vm, onOpenPlayer = { player = true }, scenePreview)
            // Between the player and the television one screen gives way to the other in its place.
            var afterTelevision by remember { mutableStateOf(false) }
            LaunchedEffect(television) { if (television) afterTelevision = true else { delay(RuttilatMotion.EXPRESSIVE.toLong()); afterTelevision = false } }
            AnimatedVisibility(showsPlayer && !television, Modifier.fillMaxSize(),
                enter = if (reduced) fadeIn(tween(0)) else if (afterTelevision) fadeIn(tween(RuttilatMotion.STANDARD)) else slideInVertically(tween(RuttilatMotion.EXPRESSIVE, easing = RuttilatMotion.Emphasized)) { it } + fadeIn(),
                exit = if (reduced) fadeOut(tween(0)) else if (television) fadeOut(tween(RuttilatMotion.STANDARD)) else slideOutVertically(tween(RuttilatMotion.STANDARD, easing = RuttilatMotion.Accelerate)) { it } + fadeOut()) {
                Surface(Modifier.fillMaxSize(), color = listeningPlayerBackground) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                        val surah = listening.steadyPlayback.track?.id?.chapterId?.chapterOrdinal()
                        PlayerLayer(vm, listening, onOpenMushaf = {
                            val page = mushaf.openHeard()
                            if (page != null) { open = Reading(page, guest = mushaf.store.state.value.guest); player = false }
                        }.takeIf { vm.editor == null && surah != null }, onBack = { player = false })
                    }
                }
            }
            // What covers the pages keeps its main button at the bottom, so there the line stands under the bar at the top.
            if (covered && !television) NoticeHost(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 60.dp))
            if (mushaf.preparingAudio && open == null) Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp).padding(horizontal = 16.dp).testTag("preparing-recitation"),
                shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.inversePrimary)
                    Text(say(R.string.preparing_recitation), style = MaterialTheme.typography.labelLarge)
                    TextButton(mushaf::cancelListen) { Text(say(R.string.cancel), color = MaterialTheme.colorScheme.inversePrimary) }
                }
            }
        }
    } }

    mushaf.audioError?.let { error ->
        AlertDialog(mushaf::clearAudioError, title = { Text(say(R.string.recitation_did_not_start)) }, text = { Text(error) },
            confirmButton = { TextButton({ mushaf.clearAudioError(); choosing = request != null }) { Text(say(R.string.choose_reciter_shared)) } },
            dismissButton = { TextButton(mushaf::clearAudioError) { Text(say(R.string.close)) } })
    }
    val pending = request
    if (choosing && pending != null) RecitationPicker(listening, pending, reading.riwayah, readerKey, onForget = { vm.setIndexListeningReaderKey(reading.riwayah, null) }, onReader = { chosen ->
        vm.setIndexListeningReaderKey(reading.riwayah, chosen.key)
        choosing = false
        play(pending, chosen.key)
    }, onDismiss = { choosing = false })
    if (finished) khatma.active?.let { active ->
        WirdFinished(active, onDetails = { finished = false; khatmaLayer = KhatmaLayer.DETAILS }, onDismiss = { finished = false })
    } ?: LaunchedEffect(Unit) { finished = false }

    // The draft stays behind progress and errors until the editor really opens.
    val creating = draft
    if (creating != null && vm.editor != null) LaunchedEffect(Unit) { draft = null }
    else if (creating != null && repo != null) CreateProjectSheet(vm, repo, onDismiss = { if (!vm.projectOpening) draft = null }, onCreate = vm::createProject,
        initialRiwayah = reading.riwayah, initialSurahId = creating.surah, initialAyah = creating.first, finalAyah = creating.last, recording = creating.recording,
        onTime = { chosen, project -> draft = null; vm.timeVerses(chosen.track, project.surahId, project.startAyah..project.endAyah, project.riwayah, project) })
    // Over the editor a dialog has the colours of the editor.
    if (vm.editor != null) com.ruttilat.studio.design.RuttilatEditorTheme { StudioDialogs(vm) } else StudioDialogs(vm)
    StoppedBefore()
}

/** Shown once after the app stopped by itself, with the reason ready to be copied. */
@Composable
private fun StoppedBefore() {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(context) { reason = withContext(Dispatchers.IO) { LastStop.read(context) } }
    val text = reason ?: return
    fun close() { LastStop.forget(context); reason = null }
    RuttilatSheet(::close, title = say(R.string.ruttilat_stopped_last_time)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).testTag("last-stop"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(say(R.string.last_stop_about), style = MaterialTheme.typography.bodyMedium)
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(text, Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()).padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            Button({ scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Ruttilat", text))); close() } }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(say(R.string.copy_reason)) }
            TextButton(::close, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(say(R.string.close)) }
        }
    }
}

/** What just happened, wherever it was done. */
@Composable
internal fun NoticeHost(modifier: Modifier = Modifier) {
    val accessibility = LocalAccessibilityManager.current
    SideEffect { Notices.patience = { ms, button -> accessibility?.calculateRecommendedTimeoutMillis(ms, containsText = true, containsControls = button) ?: ms } }
    NoticeBar(Notices.current, Notices::undo, modifier)
}

/** The system question appears once, with the first recitation: its controls are then shown wherever the listener goes. */
@Composable
private fun AskAboutNotifications(reciting: Boolean) {
    if (Build.VERSION.SDK_INT < 33) return
    val context = LocalContext.current
    val preferences = remember(context) { AppPreferences(context) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(reciting) {
        if (!reciting || preferences.askedAboutNotifications()) return@LaunchedEffect
        preferences.setAskedAboutNotifications()
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

/** Full screens rise over the place that opened them and leave it exactly as it was. */
@Composable
private fun Layer(visible: Boolean, reduced: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, Modifier.fillMaxSize(), enter = riseIn(reduced), exit = sinkOut(reduced)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = Ink) { content() }
    }
}

@Composable
private fun TelevisionScene(vm: RuttilatViewModel, modifier: Modifier) {
    val project = vm.editor
    val source = vm.repository
    val frame = project?.frames?.getOrNull(vm.previewIndex)
    if (project != null && source != null && frame != null) FittedScene(project, spread = vm.televisionFullscreen, modifier) { fit ->
        StudioScenePreview(project, frame, source.surahs.first { it.id == project.surahId }.name, { vm.timelineMs }, vm.previewPlaying, fit,
            if (vm.televisionFullscreen) null else vm, keepVisualsPlaying = vm.televisionActive && vm.televisionState.pausedByUser)
    }
}
