package com.ruttilat.studio.ui.television

import com.ruttilat.studio.ui.listening.voice
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.TelevisionSessionState
import com.ruttilat.studio.data.TelevisionSpot
import com.ruttilat.studio.data.TelevisionTimeline
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.spotAt
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningPhase
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningVersePosition
import com.ruttilat.studio.ui.listening.ListeningVerseSelection
import com.ruttilat.studio.ui.listening.ListeningViewModel
import com.ruttilat.studio.ui.listening.activeAt
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.ui.listening.displayTitle
import com.ruttilat.studio.ui.listening.verseTexts
import com.ruttilat.studio.ui.studio.LocalQuranText
import com.ruttilat.studio.ui.studio.StudioEditor
import kotlinx.coroutines.CancellationException

/** Every entry point uses the same fullscreen controls, scene and editor. */
@Composable
internal fun TelevisionPlaybackScreen(vm: RuttilatViewModel, onOpenPlayer: () -> Unit, scene: @Composable (Modifier) -> Unit) {
    if (vm.televisionFollows) { FollowingTelevision(vm, onOpenPlayer); return }
    val repo = vm.repository ?: return
    if (!vm.televisionFullscreen && vm.editor != null) {
        StudioEditor(vm, repo, scene)
        return
    }
    val display by remember(vm) { derivedStateOf { vm.televisionDisplayState } }
    TelevisionScreen(display, vm::showTelevisionTools, vm::retryTelevision,
        vm::stopTelevision, vm.televisionPortrait, vm.televisionKeepScreenOn,
        vm::toggleTelevisionOrientation, vm::toggleTelevisionKeepScreenOn,
        vm.previewPlaying, vm::toggleTelevisionPlayback,
        preview = { modifier ->
            if (vm.televisionIsRecording) HeardScene(vm, modifier) else scene(modifier)
        },
        transport = rememberTelevisionTransport(vm, display, onOpenPlayer),
        audioReady = vm.televisionIsRecording, look = { close -> TelevisionLook(vm, close) })
}

/** What is on, and where it can go: the verses of its surah once its text is read, and the recitations of its list. */
@Composable
private fun rememberTelevisionTransport(vm: RuttilatViewModel, display: TelevisionSessionState, onOpenPlayer: () -> Unit): TelevisionTransport {
    val step = vm.televisionStep
    val entry = vm.television?.entry(step)?.takeIf { display.items > 0 }
    val repo = LocalQuranText.current
    val timeline = rememberTimeline(LocalQuranText.current, entry?.surahId, entry?.ayahs)
    val several = vm.televisionSteps > 1
    val (title, reader) = vm.televisionStepName(step)
    val detail = listOfNotNull(reader, vm.televisionPlaylistName?.takeIf { it != reader }, "${numeral(step + 1)} / ${numeral(vm.televisionSteps)}".takeIf { several }).joinToString(" · ")
    // A recording the television leaves to the player is followed by the words the player has for it.
    val heard = if (vm.televisionIsRecording) rememberHeardLine(vm) else null
    val line = heard ?: timeline?.takeIf { it.surahId == entry?.surahId }
    return TelevisionTransport(title, detail, line, spot = {
        if (vm.televisionIsRecording) return@TelevisionTransport vm.listening.heardSpot()
        val state = vm.televisionState
        if (state.preparing) state.target?.let { TelevisionSpot(it.ref.ayah, 0f) } else vm.editor?.takeIf { it.surahId == line?.surahId }?.spotAt(vm.timelineMs)
    }, onSpot = { if (vm.televisionIsRecording) vm.listening.seekInside(it.ayah, it.within) else vm.goToTelevisionVerse(it.ayah, it.within) }, several = several,
        onPrevious = vm::previousTelevisionTrack.takeIf { vm.previousTelevisionStep != null }, onNext = vm::nextTelevisionTrack.takeIf { vm.nextTelevisionStep != null },
        keepsPlace = vm.keepsTelevisionPlace, chooser = if (line == null && !several) null else { { onDismiss ->
            val places = TelevisionPlaces(vm.televisionSteps, step, vm::televisionStepName, vm::goToTelevisionStep)
            if (vm.televisionIsRecording) TelevisionChooser(places, rememberHeardText(vm), line, { vm.listening.heardSpot()?.ayah }, { vm.listening.seekInside(it, 0f) }, onDismiss)
            else TelevisionChooser(places, LocalQuranText.current, line, { vm.televisionState.target?.ref?.ayah ?: vm.editor?.spotAt(vm.timelineMs)?.ayah }, { vm.goToTelevisionVerse(it) }, onDismiss)
        } },
        onPlayer = { vm.continueInPlayer(onOpenPlayer) }.takeIf { vm.canContinueInPlayer }, openingPlayer = vm.openingPlayer)
}

/** The verses of [surahId] that are recited, once their text is read. */
@Composable
private fun rememberTimeline(repo: QuranRepository?, surahId: Int?, ayahs: IntRange?): TelevisionTimeline? {
    val timeline by produceState<TelevisionTimeline?>(null, repo, surahId, ayahs) {
        value = if (repo == null || surahId == null || ayahs == null) null else try {
            repo.ensureChapter(surahId)
            repo.verses(surahId).filter { it.number in ayahs }.takeIf { it.isNotEmpty() }?.let { TelevisionTimeline(surahId, it) }
        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
    }
    return timeline
}

/**
 * The television over the player. The recitation is the one the player already plays, in the narration it is recited in: nothing is fetched or
 * begun again, and leaving shows the player at the same word.
 */
@Composable
private fun FollowingTelevision(vm: RuttilatViewModel, onLeave: () -> Unit) {
    val model = vm.listening
    val leave = { vm.leaveFollowingTelevision(); onLeave() }
    val audio = model.steadyPlayback
    LaunchedEffect(audio.track == null) { if (audio.track == null) vm.leaveFollowingTelevision() }
    val track = audio.track ?: return
    val state = TelevisionSessionState(active = true, chapterId = track.id.chapterId.chapterOrdinal(), preparing = audio.phase == ListeningPhase.LOADING, error = audio.failure,
        finished = audio.phase == ListeningPhase.ENDED, pausedByUser = !audio.showsPause, status = say(R.string.preparing_recitation))
    TelevisionScreen(state, leave, model::resumePlayback, leave, vm.televisionPortrait, vm.televisionKeepScreenOn, vm::toggleTelevisionOrientation, vm::toggleTelevisionKeepScreenOn,
        audio.phase == ListeningPhase.PLAYING, model::playPause, { HeardScene(vm, it) }, rememberFollowingTransport(vm, track), audioReady = true,
        look = { close -> TelevisionLook(vm, close) }, overPlayer = true)
}

@Composable
private fun rememberFollowingTransport(vm: RuttilatViewModel, track: ListeningTrack): TelevisionTransport {
    val model = vm.listening
    val queue = model.playbackQueue
    val index = model.playbackQueueIndex
    val several = queue.size > 1
    val text = rememberHeardText(vm)
    val line = rememberHeardLine(vm)
    val detail = listOfNotNull(track.voice, "${numeral(index + 1)} / ${numeral(queue.size)}".takeIf { several }).joinToString(" · ")
    fun name(step: Int): Pair<String, String?> = queue.getOrNull(step)?.let { it.displayTitle() to it.voice } ?: ("" to null)
    return TelevisionTransport(track.displayTitle(), detail, line, spot = { model.heardSpot() }, onSpot = { model.seekInside(it.ayah, it.within) }, several = several,
        onPrevious = { model.playFromQueue(index - 1) }.takeIf { index > 0 }, onNext = model::next.takeIf { index < queue.lastIndex },
        chooser = if (line == null && !several) null else { { onDismiss ->
            TelevisionChooser(TelevisionPlaces(queue.size, index, ::name, model::playFromQueue), text, line, { model.heardSpot()?.ayah }, { model.seekInside(it, 0f) }, onDismiss)
        } })
}

/** The text of the narration the player recites. */
@Composable
private fun rememberHeardText(vm: RuttilatViewModel): QuranRepository? {
    val riwayah = (vm.listening.synchronizedText as? ListeningLoad.Ready)?.value?.firstOrNull()?.riwayah
    return remember(vm.repository, riwayah) { riwayah?.let { vm.repository?.of(it) } }
}

/** The verses the player follows, as a line to move along. */
@Composable
private fun rememberHeardLine(vm: RuttilatViewModel): TelevisionTimeline? {
    val verses = (vm.listening.synchronizedText as? ListeningLoad.Ready)?.value.orEmpty()
    val chapter = vm.listening.steadyPlayback.track?.id?.chapterId?.chapterOrdinal()?.takeIf { verses.isNotEmpty() }
    return rememberTimeline(rememberHeardText(vm), chapter, if (verses.isEmpty()) null else verses.first().timing.number..verses.last().timing.number)?.takeIf { it.surahId == chapter }
}

/** The verse that is heard and how much of it has passed. */
private fun ListeningViewModel.heardSpot(): TelevisionSpot? {
    val verses = (synchronizedText as? ListeningLoad.Ready)?.value?.takeIf { it.isNotEmpty() } ?: return null
    val state = playback
    if (state.inOpening || openingText != null) return TelevisionSpot(verses.first().timing.number, 0f)
    val verse = verses.activeAt(state) ?: return TelevisionSpot(verses.first().timing.number, 0f)
    val timing = verse.timing
    val end = timing.endMs ?: verses.getOrNull(verses.indexOf(verse) + 1)?.timing?.takeIf { it.mediaItemIndex == timing.mediaItemIndex }?.startMs ?: state.durationMs
    return TelevisionSpot(timing.number, if (end <= timing.startMs) 0f else ((state.positionMs - timing.startMs).toFloat() / (end - timing.startMs)).coerceIn(0f, 1f))
}

/** The recitations of a list, by their places in it. */
private class TelevisionPlaces(val count: Int, val on: Int, val name: (Int) -> Pair<String, String?>, val go: (Int) -> Unit)

/** The verses of the surah that is on with their first words, and the recitations of the list. */
@Composable
private fun TelevisionChooser(places: TelevisionPlaces, repo: QuranRepository?, line: TelevisionTimeline?, heard: () -> Int?, onVerse: (Int) -> Unit, onDismiss: () -> Unit) {
    val several = places.count > 1
    var page by rememberSaveable { mutableIntStateOf(0) }
    val surahs = line == null || several && page == 1
    RuttilatSheet(onDismiss, title = places.name(places.on).first) {
        if (line != null && several) PageTabs(listOf(say(R.string.verses), say(R.string.surahs)), page, { page = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), listOf("television-verses", "television-surahs"))
        if (surahs) {
            val list = rememberLazyListState(initialFirstVisibleItemIndex = (places.on - 2).coerceAtLeast(0))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).testTag("television-surah-list"), list, contentPadding = PaddingValues(bottom = 20.dp)) {
                items(places.count) { step ->
                    val (title, reader) = places.name(step)
                    val on = step == places.on
                    RuttilatRow(title, Modifier.background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).semantics { selected = on }.testTag("television-surah-$step"), reader,
                        leading = { KhatimBadge(numeral(step + 1), size = 40.dp, selected = on) }) { places.go(step); onDismiss() }
                }
            }
        } else if (line != null) {
            val texts by produceState(emptyMap<Int, String>(), repo, line) { value = repo?.let { verseTexts(it, line.surahId) }.orEmpty() }
            val verses = remember(line) { line.verses.map { ListeningVersePosition(it, 0) } }
            val current by remember(line) { derivedStateOf(heard) }
            ListeningVerseSelection(verses, current, showTime = false, forceFollow = false, texts = texts, warsh = repo?.riwayah == Riwayah.WARSH) { onVerse(it.number); onDismiss() }
        }
    }
}
