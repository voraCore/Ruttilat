package com.ruttilat.studio.ui.television

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.OpeningPhrase
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.SourceAudioPage
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.StudioReciter
import com.ruttilat.studio.data.TimedWord
import com.ruttilat.studio.data.Verse
import com.ruttilat.studio.data.framesForProject
import com.ruttilat.studio.data.independentWordClocks
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.prepareProjectAnnotations
import com.ruttilat.studio.data.publisherTokens
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.televisionLook
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningPhase
import com.ruttilat.studio.ui.listening.ListeningReciterAvatar
import com.ruttilat.studio.ui.listening.ListeningSyncedVerse
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.ui.listening.surahTitle
import com.ruttilat.studio.ui.listening.voice
import com.ruttilat.studio.ui.studio.StudioScenePreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The words of one verse with the times the player follows. A verse whose words were not timed stands as one. */
private fun timedWords(chapter: Int, verse: Verse, heard: ListeningSyncedVerse, endMs: Long, byWord: Boolean): List<TimedWord> {
    val text = verse.publisherTokens()
    val clocks = heard.timing.words
    val tokens = when {
        !byWord || clocks.isEmpty() || clocks.zipWithNext().any { (first, next) -> next.startMs < first.startMs } -> null
        independentWordClocks(text, clocks) -> text
        independentWordClocks(heard.words, clocks) -> heard.words
        else -> null
    } ?: return text.mapIndexed { index, word -> TimedWord(chapter, verse.number, index + 1, word, heard.timing.startMs, endMs, index == text.lastIndex) }
    return clocks.map { TimedWord(chapter, verse.number, it.wordIndex, tokens[it.wordIndex - 1], it.startMs, it.endMs, it.wordIndex == tokens.size) }
}

/** The basmalah before a surah is none of its verses, so it is numbered nought as in every project. */
private fun basmalahWords(chapter: Int, verse: Verse, phrase: OpeningPhrase): List<TimedWord> {
    val text = verse.publisherTokens()
    return if (phrase.words.size == text.size) phrase.words.map { TimedWord(chapter, 0, it.wordIndex, text[it.wordIndex - 1], it.startMs, it.endMs) }
    else text.mapIndexed { index, word -> TimedWord(chapter, 0, index + 1, word, phrase.startMs, phrase.endMs) }
}

/**
 * What the player recites, as a scene of the television. Its times are the ones the player already follows, in the time of the player, so the
 * scene needs no sound of its own. [verses] are those of the file that plays: all of them, or one where every verse is a file.
 */
internal fun heardProject(look: StudioProject, chapter: Int, texts: Map<Int, Verse>, verses: List<ListeningSyncedVerse>, opening: List<OpeningPhrase>, basmalah: Verse?, durationMs: Long): StudioProject? {
    if (verses.any { it.timing.number !in texts }) return null
    val first = verses.firstOrNull()
    val prefix = opening.firstOrNull { it.isBasmalah }?.takeIf { basmalah != null && look.riwayah.basmalahApart(chapter) }
    val refuge = opening.firstOrNull { !it.isBasmalah }
    val lead = if (prefix != null && basmalah != null) basmalahWords(chapter, basmalah, prefix) else emptyList()
    fun words(byWord: Boolean) = lead + verses.flatMapIndexed { index, heard ->
        val end = heard.timing.endMs ?: verses.getOrNull(index + 1)?.timing?.startMs ?: durationMs
        timedWords(chapter, texts.getValue(heard.timing.number), heard, maxOf(end, heard.timing.startMs + 1), byWord)
    }
    fun ordered(words: List<TimedWord>) = words.zipWithNext().all { (one, next) -> next.startMs >= one.startMs }
    val words = words(byWord = true).takeIf(::ordered) ?: words(byWord = false).takeIf(::ordered) ?: return null
    if (words.isEmpty()) return null
    val spoken = words.first().startMs
    // A verse that comes whole can be long, so it takes the lines it needs.
    val whole = words.filter { it.ayahNumber > 0 }.groupBy { it.ayahNumber }.any { (_, own) -> own.size > 1 && own.all { it.startMs == own.first().startMs } }
    val project = look.copy(surahId = chapter, startAyah = first?.timing?.number ?: 1, endAyah = verses.lastOrNull()?.timing?.number ?: 1, includeBasmalah = prefix != null,
        maxLines = if (whole) 0 else look.maxLines, leadInMs = 0, tailOutMs = 0,
        // Before the first word there is the refuge, or a silence. Neither shows the verse too early.
        sourceAudioPages = if (spoken <= 0) emptyList() else listOf(SourceAudioPage("heard", "", 0, durationMs, spoken, refuge?.startMs ?: 0, minOf(refuge?.endMs ?: 0, spoken))))
    val frames = framesForProject(project, words)
    return project.copy(frames = frames, sourceLayoutFrames = frames)
}

/** The scene of one recording, or its look while the text is not there. */
private class HeardWork(val track: ListeningTrackId, val apart: Boolean, val part: Int, val project: StudioProject)

/** The recitation of the player on the whole screen, in its own narration. Without published times it shows whose recitation it is. */
@Composable
internal fun HeardScene(vm: RuttilatViewModel, modifier: Modifier) {
    val model = vm.listening
    val context = LocalContext.current
    DisposableEffect(model) { model.watch(closely = true); onDispose { model.unwatch(closely = true) } }
    val audio = model.steadyPlayback
    val track = audio.track ?: return
    val chapter = track.id.chapterId.chapterOrdinal()
    val said = model.synchronizedText
    LaunchedEffect(track.id, audio.canReadVerseTiming, said == ListeningLoad.Idle) { if (audio.canReadVerseTiming && said == ListeningLoad.Idle) model.loadVersePositions() }
    val verses = (said as? ListeningLoad.Ready)?.value.orEmpty()
    val riwayah = verses.firstOrNull()?.riwayah ?: Riwayah.HAFS
    val part = (audio.partNumber ?: 1) - 1
    val apart by remember(model) { derivedStateOf { model.openingApart } }
    val look = remember(track.id, vm.televisionBackground, vm.televisionPortrait, vm.televisionLabels, vm.defaultSettings, riwayah) {
        televisionLook(vm.defaultSettings, vm.televisionBackground, chapter ?: 1, vm.televisionPortrait, riwayah, vm.televisionLabels).copy(id = "heard:${track.id}",
            studioReciter = StudioReciter(track.id.sourceId, track.id.readerId, track.readerName), reciterDisplayName = track.voice)
    }
    val repository = vm.repository
    val opening by remember(model, part) { derivedStateOf { if (part == 0) model.openingPhrases else emptyList() } }
    val work by produceState<HeardWork?>(null, look, verses, part, apart, opening, audio.durationMs, repository) {
        if (repository == null || chapter == null || verses.isEmpty()) return@produceState
        value = try {
            withContext(Dispatchers.Default) {
                val text = repository.of(riwayah)
                text.ensureChapter(chapter)
                val basmalah = if (opening.any { it.isBasmalah }) { text.ensureBasmalah(); text.basmalah() } else null
                heardProject(look, chapter, text.verses(chapter).associateBy { it.number }, if (apart) emptyList() else verses.filter { it.timing.mediaItemIndex == part }, opening, basmalah, audio.durationMs)
                    ?.let { HeardWork(track.id, apart, part, annotated(context, it, text)) }
            }
        } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
    }
    val scene = work?.takeIf { it.track == track.id && it.apart == apart && it.part == part }?.project
    val frame by remember(scene, model) { derivedStateOf { scene?.frameAt(model.clockMs) } }
    val playing = audio.phase == ListeningPhase.PLAYING
    // Without its verses the scene is only its background, and whose recitation it is stands over it.
    val shown = scene ?: remember(look) { look.copy(textLayerVisible = false) }
    FittedScene(shown, spread = true, modifier.testTag("television-heard")) { fit ->
        StudioScenePreview(shown, frame, MushafStructure.surahName(chapter ?: 1).takeIf { chapter != null }.orEmpty(), { model.clockMs }, playing, fit)
        if (scene == null) HeardName(vm, track, Color(look.textColor.toInt()), fit)
    }
}

/** Meanings and page letters come from their publisher. Without them the verses are shown alone. */
private suspend fun annotated(context: android.content.Context, project: StudioProject, text: QuranRepository): StudioProject = try {
    project.copy(verseAnnotations = prepareProjectAnnotations(context, project, text))
} catch (cancel: CancellationException) { throw cancel } catch (_: Exception) {
    val plain = project.copy(translationEnabled = false, fontId = "uthmanic")
    plain.copy(verseAnnotations = prepareProjectAnnotations(context, plain, text))
}

private fun StudioProject.frameAt(timeMs: Long): StudioFrame? {
    var low = 0; var high = frames.lastIndex; var found = 0
    while (low <= high) { val middle = (low + high) ushr 1; if (frames[middle].startMs <= timeMs) { found = middle; low = middle + 1 } else high = middle - 1 }
    return frames.getOrNull(found)
}

/** Whose recitation this is, where its verses cannot be followed. While they are being read it waits a moment, so it does not flash between two surahs. */
@Composable
private fun HeardName(vm: RuttilatViewModel, track: ListeningTrack, ink: Color, modifier: Modifier) {
    val model = vm.listening
    val settled = model.synchronizedText.let { it is ListeningLoad.Ready && it.value.isEmpty() || it is ListeningLoad.Error }
    var waited by remember(track.id) { mutableStateOf(false) }
    LaunchedEffect(track.id) { delay(900); waited = true }
    val text = model.synchronizedText.let { it is ListeningLoad.Ready && it.value.isNotEmpty() }
    if (text || !settled && !waited) return
    Column(modifier.padding(24.dp).testTag("television-heard-name"), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        ListeningReciterAvatar(model.portraitFor(track), Modifier.size(112.dp))
        Text(track.surahTitle, style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center, color = ink)
        Text("${track.voice} · ${track.sourceName}", color = ink.copy(alpha = .86f), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (settled) Text(say(if (model.synchronizedText is ListeningLoad.Error) R.string.timing_could_not_loaded else R.string.recording_has_no_published_timing_so), color = ink.copy(alpha = .72f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}

/** A scene at its own proportions in the middle of the screen. One colour has no edges, so with [spread] it fills a screen longer than the scene. */
@Composable
internal fun FittedScene(project: StudioProject, spread: Boolean, modifier: Modifier, scene: @Composable BoxScope.(Modifier) -> Unit) {
    val around = project.takeIf { spread && it.backgroundSettings.scene == "none" && it.backgroundImageUri == null && it.backgroundVideoUri == null }?.background
    BoxWithConstraints(if (around == null) modifier else modifier.background(Color(around.toInt())), contentAlignment = Alignment.Center) {
        val ratio = project.shape.ratio
        scene(if (maxWidth / maxHeight > ratio) Modifier.height(maxHeight).aspectRatio(ratio) else Modifier.width(maxWidth).aspectRatio(ratio))
    }
}
