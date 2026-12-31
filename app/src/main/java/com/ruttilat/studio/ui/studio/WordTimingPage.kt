package com.ruttilat.studio.ui.studio

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.ruttilat.studio.R
import com.ruttilat.studio.data.OwnContent
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TimingFiles
import com.ruttilat.studio.data.VoiceLevels
import com.ruttilat.studio.data.WordClock
import com.ruttilat.studio.data.division
import com.ruttilat.studio.data.letterAfter
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sourceEndMs
import com.ruttilat.studio.data.styleForAyah
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.design.FromTheRight
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.studio.Waveform
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.mushaf.rememberWarshInk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Gives every word of the project its own time, whatever its publisher offers. A word is given its beginning by a tap while the recitation
 * is heard, or by its edges on the voice. Nothing in the project changes before it is saved.
 */
@Composable
internal fun WordTimingPage(vm: RuttilatViewModel, p: StudioProject, start: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val lead = p.leadInMs
    val end = p.sourceEndMs() - lead
    // What the page changes, a translation that is chosen in it included, is kept or left as one.
    LaunchedEffect(Unit) { vm.openTool() }
    val before = remember { Times(p.handTiming, p.meaningTiming, p.division()) }
    val timing = rememberSaveable(p.id, saver = WordTiming.saver(p.sourceWords, end, before)) { WordTiming(p.sourceWords, end, before, before, start, 0) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val precise = mode == 1
    val dividing = mode == 2
    val translating = mode == 3
    var choosing by rememberSaveable { mutableStateOf(false) }
    val style = p.styleForAyah(timing.ayah)
    val translation = p.verseAnnotations[timing.ayah]?.translation.orEmpty()
    val translator = style.translationResourceId?.takeIf { style.translationEnabled && style.translationMode == "ayah" }
    val meaning = remember(timing, translator, translation) { if (translator != null && translation.isNotBlank()) VerseMeaning(timing, translator, translation) else null }
    val colors = meaningColors()
    var tapping by remember { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var options by rememberSaveable { mutableStateOf(false) }
    val verse = timing.verse
    val playing = vm.previewPlaying
    val film = rememberSmoothClock({ vm.timelineMs }, playing)
    val now = remember(timing) { derivedStateOf { (if (vm.previewPlaying) film.value else vm.timelineMs) - lead - timing.baseMs } }
    val scope = rememberCoroutineScope()
    val sounds = remember(timing, p.sourceAudioPages) {
        VerseSounds(scope) { ayah ->
            val base = timing.baseOf(ayah) + lead
            val one = timing.verseAt(ayah)
            try { Waveform.levels(context, p, base + one.earliestMs - 1_500, base + one.latestMs + 1_500).let { VoiceLevels(it.levels, it.fromMs - lead, it.stepMs) } }
            catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        }
    }
    var listening by remember { mutableStateOf(true) }
    val sound by produceState<VoiceLevels?>(null, timing.ayah, sounds) { value = null; listening = true; try { value = sounds.of(timing.ayah) } finally { listening = false } }
    val warsh = if (p.riwayah == Riwayah.WARSH) rememberWarshInk() else null
    val face = remember { ResourcesCompat.getFont(context, R.font.uthmanic_hafs) }
    val letters = remember(timing.ayah, warsh) { timing.words.associate { word -> word.wordIndex to WordLetters(if (p.riwayah == Riwayah.WARSH) word.text else HafsSpelling.drawn(word.text, p.letterAfter(word), true), face, warsh) } }
    val ready = p.riwayah != Riwayah.WARSH || warsh != null
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch {
        val times = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readNBytesOrNull(4_000_000) }?.toString(Charsets.UTF_8)?.let { TimingFiles.read(it, p.surahId, p.sourceWords, lead) } }.getOrNull() }
        val taken = times?.let(timing::take) ?: 0
        if (taken > 0) Notices.tell(say(R.string.times_imported, numeral(taken))) else vm.message = say(R.string.no_times_for_these_verses)
    } }

    fun film(time: Long) = time + timing.baseMs + lead
    fun play(from: Long, until: Long) { tapping = false; vm.playRange(film(from), film(until)) }
    fun stop() { tapping = false; vm.stopPlayback() }
    fun beginTaps() {
        if (timing.shown.complete) timing.changeShown { it.openFrom(0) }
        val spoken = timing.shown.open
        timing.selected = spoken
        tapping = true
        // The reciter is joined a little before the word, so the ear is ready when it comes.
        vm.playFrom(film(timing.shown.clocks[spoken].startMs - if (spoken == 0) 900 else 1_800))
    }
    /** [touchedAt] is when the finger came down. What was heard then counts, however long the touch took to arrive here. */
    fun tap(touchedAt: Long) {
        if (!tapping) return beginTaps()
        val at = vm.heardAt() - (SystemClock.uptimeMillis() - touchedAt).coerceIn(0, 400) - lead - timing.baseMs - vm.tapLeadMs
        if (timing.shown.complete) return
        if (timing.changeShown { it.tap(at) }) { timing.selected = timing.shown.open; haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }
    fun choose(index: Int) {
        if (dividing) {
            // One touch begins a part at the word, and another gives it back to the part before. The first word does so with the verse before.
            stop()
            if (index == 0) { if (timing.previous != null) timing.join(timing.ayah !in timing.times.division.joined) }
            else timing.divide(if (index in timing.cuts) timing.cuts - index else timing.cuts + index)
            timing.part = timing.parts.indexOfFirst { index in it }.coerceAtLeast(0)
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            return
        }
        if (translating && meaning != null) {
            timing.selected = index
            val word = timing.verse.clocks[index].word
            if (timing.piece == 0 || meaning.division.pieces.size == 1) { stop(); vm.seekTimeline(film(timing.verse.clocks[index].startMs)) }
            else if (!meaning.tie(word) && meaning.division.pieces[timing.piece].word != word)
                Notices.tell(say(if (timing.verse.complete || timing.verse.open > 0) R.string.no_word_left_for_piece else R.string.time_words_to_tie))
            return
        }
        if (tapping && !timing.shown.complete) {
            if (timing.byParts) return
            // The reciter went back to a word he has said: it is written again where he says it.
            if (index <= timing.verse.open) { val at = vm.heardAt() - lead - timing.baseMs - vm.tapLeadMs; if (timing.change { it.repeatFrom(index, at) }) { timing.selected = timing.verse.open; haptic.performHapticFeedback(HapticFeedbackType.LongPress) } }
            return
        }
        timing.selected = timing.shownAt(index)
        stop()
        vm.seekTimeline(film(timing.shown.clocks[timing.selected].startMs))
    }
    fun giveAllBack() { val given = timing.giveBack(); if (given > 0) Notices.tell(say(R.string.published_times_returned, numeral(given))) }
    fun open(ayah: Int) { stop(); timing.open(ayah); vm.seekTimeline(film(timing.verse.startMs)) }
    fun changed() = timing.changed || vm.toolChanged()
    fun save() { stop(); if (vm.saveWordTimes(timing.hand, timing.times.meaning, timing.times.division) > 0) Notices.tell(say(R.string.parts_without_time_stay_joined)); onClose() }
    fun discard() { stop(); vm.cancelTool(); onClose() }
    fun leave() { stop(); if (changed()) leaving = true else discard() }

    // While words are tapped the text follows the reciter into the next verse, and the taps end with the last word that waits for one.
    LaunchedEffect(tapping) {
        if (!tapping) return@LaunchedEffect
        // The recitation takes a moment to begin.
        if (withTimeoutOrNull(5_000) { snapshotFlow { vm.previewPlaying }.first { it } } == null) { tapping = false; return@LaunchedEffect }
        while (vm.previewPlaying) withFrameMillis {
            val here = vm.heardAt() - lead - timing.baseMs
            val next = timing.next
            val follows = next?.takeIf { vm.tapsGoOn && !timing.isDone(it) }
            if (follows != null && here >= timing.baseOf(follows) - timing.baseMs) { timing.open(follows); timing.selected = 0 }
            else if (follows == null && here >= timing.verse.endMs + 350) stop()
        }
        tapping = false
    }
    LaunchedEffect(Unit) { if (now.value !in verse.startMs until verse.endMs) vm.seekTimeline(film(verse.startMs)) }
    DisposableEffect(Unit) { onDispose { vm.stopPlayback() } }
    BackHandler { leave() }

    val spoken by remember(timing) { derivedStateOf { if (vm.previewPlaying) timing.shown.at(now.value) else null } }
    val pieceHeard by remember(timing, meaning) { derivedStateOf { if (vm.previewPlaying) meaning?.pieceAt(now.value) else null } }
    val text: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val divided = meaning?.takeIf { translating && it.division.pieces.size > 1 }
                val size = (if (verse.count <= 8) 36 else if (verse.count <= 24) 30 else 26) - if (translating) 4 else 0
                // The words of a verse stand from the right in every language of the interface.
                FromTheRight {
                    if (ready && dividing) PartsText(timing, letters, colors, size, spoken, { choose(it) }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
                    else if (ready) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).testTag("timed-words"), horizontalArrangement = Arrangement.Center, verticalArrangement = Arrangement.Center) {
                        verse.clocks.forEachIndexed { index, clock ->
                            // A word belongs to the piece that is shown for most of it.
                            fun pieceOf(clock: WordClock) = divided?.pieceAt((clock.startMs + clock.endMs) / 2)
                            val piece = pieceOf(clock)
                            val mark = piece?.let { PieceMark(it, colors[it % colors.size], index == 0 || pieceOf(verse.clocks[index - 1]) != it, it == timing.piece) }
                            letters[clock.word]?.let { TimedWordChip(it, size, index, clock.word, verse.isRepeat(index), timing.shownAt(index) == timing.selected && !translating, timing.shownAt(index) == spoken, timing.shown.hasOwnTime(timing.shownAt(index)) || timing.shownAt(index) == timing.shown.open && timing.shown.open > 0, preciseTime(timing.baseMs + clock.startMs), timing.words.first { word -> word.wordIndex == clock.word }.text, mark) { choose(index) } }
                        }
                    }
                }
                if (translating && meaning != null) MeaningText(timing, meaning, colors, pieceHeard, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp))
            }
        }
    }
    val panel: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.heightIn(min = 156.dp), contentAlignment = Alignment.TopCenter) {
            if (translating && meaning != null) MeaningControls(timing, meaning, p.frames.mapNotNull { frame -> frame.words.firstOrNull { it.ayahNumber == timing.ayah }?.wordIndex }, letters, colors, playing, { now.value }, ::play, ::stop) { choosing = true }
            else if (translating) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.translationsLoading) WorkingLine(say(R.string.loading_translation))
                else {
                    Text(vm.translationError ?: say(if (style.translationEnabled && style.translationMode == "words") R.string.word_meanings_follow_words else R.string.no_translation_yet), style = MaterialTheme.typography.bodyMedium, color = Muted, textAlign = TextAlign.Center)
                    Button({ choosing = true }, Modifier.heightIn(min = 52.dp).testTag("add-translation")) { Icon(Icons.Outlined.Translate, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.add_translation)) }
                }
            }
            else if (dividing) PartControls(timing, { ayah -> sounds.of(ayah)?.let { VoiceLevels(it.levels, it.fromMs - timing.baseOf(ayah), it.stepMs) } }, playing, { word -> timing.words.first { it.wordIndex == word }.text }, ::play, ::stop) { mode = 0 }
            else if (precise) Edges(timing, onPlay = ::play, onHere = { timing.changeShown { it.moveStart(timing.selected, now.value) } }, playing = playing, onStop = ::stop)
            else Taps(timing, letters, tapping, playing, ::tap, onBack = {
                timing.back()
                if (tapping) vm.playFrom(film(timing.shown.clocks[timing.shown.open].startMs - 1_200))
            }, onHear = { if (playing) stop() else play(verse.startMs - 300, verse.endMs + 200) }, onAgain = { timing.changeShown { it.openFrom(0) }; beginTaps() })
        }
    }
    val strip: @Composable () -> Unit = {
        Column {
            val lane = meaning?.takeIf { translating }?.let { divided -> MeaningLane(divided.said.map { LanePiece(it.index, numeral(it.index + 1), it.startMs, it.endMs, it.word) }, colors, timing.piece, { timing.piece = it; timing.touched = null }) { piece, to, near ->
                val was = divided.division.pieces[piece].word
                divided.move(piece, to, near) && divided.division.pieces[piece].word.let { it != null && it != was }
            } }
            val divided = lane ?: if (dividing && timing.parts.size > 1) MeaningLane(timing.parts.mapIndexed { index, places -> LanePiece(index, numeral(index + 1), verse.clocks[places.first].startMs, verse.clocks[places.last].endMs, places.first) }, colors, timing.part.coerceIn(0, timing.parts.lastIndex), { timing.part = it }) { index, to, _ ->
                // A part of a verse whose words have times begins with one of its words. Where only parts have times, its beginning is moved by itself.
                if (timing.byParts) { timing.changeShown { it.moveStart(index, to) }; false }
                else {
                    val now = timing.parts[index].first
                    val near = (timing.parts[index - 1].first + 1..timing.parts[index].last).minBy { kotlin.math.abs(timing.verse.clocks[it].startMs - to) }
                    near != now && timing.divide(timing.cuts - now + near)
                }
            } else null
            Box(Modifier.fillMaxWidth().height(if (divided == null) 148.dp else 168.dp)) {
                VoiceStrip(timing, sound, now, playing, { letters.getValue(verse.clocks[timing.placeOf(it).coerceAtMost(verse.clocks.lastIndex)].word) }, { time, settled -> if (tapping) stop(); if (settled) vm.seekTimeline(film(time)) else vm.scrubTimeline(film(time)) }, Modifier.fillMaxSize(), divided)
                if (listening) LinearProgressIndicator(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).semantics { contentDescription = say(R.string.reading_sound) }, trackColor = Color.Transparent)
            }
            PageTabs(listOf(say(R.string.by_tapping), say(R.string.precisely), say(R.string.parts), say(R.string.translation)), mode, { mode = it; if (it != 0) stop() }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), listOf("timing-taps", "timing-edges", "timing-parts", "timing-translation"))
        }
    }

    Surface(Modifier.fillMaxSize().testTag("word-timing-page"), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { val low = maxWidth > maxHeight && maxHeight < 560.dp; Column(Modifier.fillMaxSize()) {
            val leaveButton: @Composable () -> Unit = {
                TextButton(::leave, Modifier.heightIn(min = 48.dp).testTag("cancel-timing"), contentPadding = PaddingValues(horizontal = 12.dp)) { Text(say(R.string.cancel)) }
            }
            val saveButton: @Composable () -> Unit = {
                Button(::save, Modifier.heightIn(min = 44.dp).testTag("save-timing"), enabled = changed(), contentPadding = PaddingValues(horizontal = 18.dp)) { Text(say(R.string.save)) }
            }
            // A recitation whose verses were timed here has no source for its times but the person.
            val ownTimes = remember(p.studioReciter) { vm.ownContent.items.value?.any { p.studioReciter?.sourceId == OwnContent.SOURCE && it.editionId == p.studioReciter?.editionId && it.timedByHand } == true }
            val verseLine: @Composable RowScope.() -> Unit = {
                IconButton({ timing.previous?.let(::open) }, Modifier.testTag("timing-previous"), enabled = timing.previous != null) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, say(R.string.previous_verse)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (timing.ayah == 0) say(R.string.basmalah) else say(R.string.verse_numbered, numeral(timing.ayah)), style = MaterialTheme.typography.titleMedium)
                    Text(when {
                        timing.byParts && timing.shown.complete -> say(R.string.timed_by_parts)
                        timing.byParts -> say(R.string.parts_left, numeral(timing.untimedParts))
                        !verse.complete && verse.open > 0 -> say(R.string.words_left, numeral(verse.left - 1))
                        !verse.complete -> say(R.string.timed_as_whole)
                        verse.isPublished && !ownTimes -> say(R.string.timed_by_source)
                        else -> say(R.string.timed_by_you)
                    }, Modifier.testTag("timing-state").semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = if (verse.isPublished) Muted else Accent, maxLines = 1, autoSize = MaterialTheme.typography.bodySmall.whole())
                }
                IconButton({ timing.next?.let(::open) }, Modifier.testTag("timing-next"), enabled = timing.next != null) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, say(R.string.next_verse)) }
                IconButton({ stop(); timing.back() }, Modifier.testTag("timing-undo"), enabled = timing.canGoBack) { Icon(Icons.AutoMirrored.Outlined.Undo, say(R.string.undo)) }
                Box {
                    IconButton({ stop(); menu = true }, Modifier.testTag("timing-menu")) { Icon(Icons.Outlined.MoreVert, say(R.string.options)) }
                    DropdownMenu(menu, { menu = false }) {
                        val full = sound
                        DropdownMenuItem({ Text(say(R.string.settle_beginnings)) }, { menu = false; if (full != null && timing.changeShown { it.settle(VoiceLevels(full.levels, full.fromMs - timing.baseMs, full.stepMs)) }) Notices.tell(say(R.string.beginnings_settled)) },
                            Modifier.testTag("settle-beginnings"), enabled = full != null && timing.shown.open > 0, leadingIcon = { Icon(Icons.Outlined.GraphicEq, null) })
                        DropdownMenuItem({ Text(say(R.string.tap_from_word)) }, { menu = false; val from = timing.selected; if (timing.changeShown { it.openFrom(from) }) { mode = 0; beginTaps() } }, Modifier.testTag("tap-from-word"),
                            enabled = timing.selected < timing.shown.clocks.lastIndex && timing.shown.hasOwnTime(timing.selected), leadingIcon = { Icon(Icons.Outlined.TouchApp, null) })
                        DropdownMenuItem({ Text(say(R.string.drop_repeat)) }, { menu = false; timing.change { it.dropRepeat(timing.selected) } }, Modifier.testTag("drop-repeat"),
                            enabled = !timing.byParts && verse.isRepeat(timing.selected) && verse.hasOwnTime(timing.selected), leadingIcon = { Icon(Icons.Outlined.Backspace, null) })
                        DropdownMenuItem({ Text(say(R.string.back_to_published_times)) }, { menu = false; timing.change { it.reset() } }, Modifier.testTag("published-times"), enabled = !verse.isPublished, leadingIcon = { Icon(Icons.Outlined.Restore, null) })
                        DropdownMenuItem({ Text(say(R.string.published_times_everywhere)) }, { menu = false; giveAllBack() }, Modifier.testTag("published-times-everywhere"), enabled = timing.hand.isNotEmpty(), leadingIcon = { Icon(Icons.Outlined.History, null) })
                        DropdownMenuItem({ Text(say(R.string.import_times)) }, { menu = false; runCatching { opener.launch(arrayOf("application/json", "text/*", "application/octet-stream")) } }, Modifier.testTag("import-times"), leadingIcon = { Icon(Icons.Outlined.FileOpen, null) })
                        HorizontalDivider()
                        DropdownMenuItem({ Text(say(R.string.tap_settings)) }, { menu = false; options = true }, Modifier.testTag("tap-settings"), leadingIcon = { Icon(Icons.Outlined.Tune, null) })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                leaveButton()
                if (low) verseLine() else
                    Text(say(R.string.word_timing), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 2, autoSize = MaterialTheme.typography.titleMedium.whole())
                saveButton()
            }
            if (!low) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { verseLine() }
            // The way back to the source is in sight as soon as one verse has left it.
            if (!low) AnimatedVisibility(timing.hand.isNotEmpty() && !tapping, Modifier.align(Alignment.CenterHorizontally)) {
                Box {
                    var asking by remember { mutableStateOf(false) }
                    TextButton({ stop(); asking = true }, Modifier.heightIn(min = 48.dp).testTag("back-to-source")) {
                        Icon(Icons.Outlined.History, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(say(R.string.back_to_published_times))
                    }
                    DropdownMenu(asking, { asking = false }) {
                        DropdownMenuItem({ Text(say(R.string.this_verse_only)) }, { asking = false; timing.change { it.reset() } }, Modifier.testTag("back-to-source-verse"), enabled = !verse.isPublished)
                        DropdownMenuItem({ Text(say(R.string.all_changed_verses, numeral(timing.hand.size))) }, { asking = false; giveAllBack() }, Modifier.testTag("back-to-source-all"))
                    }
                }
            }
            // On a phone that lies on its side the verse stands over what is pressed, beside the sound, so both are in reach at once.
            if (low) Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.weight(1f).fillMaxHeight()) { text(Modifier.weight(1f).fillMaxWidth()); panel(Modifier.fillMaxWidth().heightIn(max = 176.dp).verticalScroll(rememberScrollState())) }
                Column(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState())) { strip() }
            } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val room = maxHeight - (maxHeight * .3f).coerceIn(150.dp, 260.dp)
                val whole = maxHeight < 620.dp
                Column(Modifier.fillMaxSize()) {
                    text(Modifier.weight(1f).fillMaxWidth())
                    // The verse always has its place. The strip of the sound and the ways of timing stay in sight while what is under them scrolls;
                    // where the screen is short or the letters are large, all of it scrolls.
                    Column(Modifier.fillMaxWidth().widthIn(max = 720.dp).heightIn(max = room).align(Alignment.CenterHorizontally).let { if (whole) it.verticalScroll(rememberScrollState()) else it }) {
                        strip()
                        panel(if (whole) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().weight(1f, false).verticalScroll(rememberScrollState()))
                    }
                }
            }
        } }
    }
    LaunchedEffect(choosing) { if (choosing && vm.translationResources.isEmpty()) vm.loadTranslationResources() }
    if (choosing) LanguageTranslationPicker(vm.translationResources, translator, vm.translationsLoading, vm.translationError, vm::loadTranslationResources, onSelect = { choosing = false; vm.showTranslation(it) }, onDismiss = { choosing = false })
    if (leaving) AlertDialog({ leaving = false }, modifier = Modifier.testTag("leave-timing"), title = { Text(say(R.string.save_changes, say(R.string.word_timing))) }, text = { Text(say(R.string.times_lost_if_discarded)) },
        confirmButton = { TextButton({ leaving = false; save() }, Modifier.testTag("leave-timing-save")) { Text(say(R.string.save)) } },
        dismissButton = { TextButton({ leaving = false; discard() }, Modifier.testTag("leave-timing-discard")) { Text(say(R.string.discard)) } })
    if (options) TapSettings(vm) { options = false }
}

/** How the taps are taken: the lateness of the finger, and whether they go on into the next verse. */
@Composable
internal fun TapSettings(vm: RuttilatViewModel, onDismiss: () -> Unit) {
    RuttilatSheet(onDismiss, title = say(R.string.tap_settings)) {
        Column(Modifier.padding(bottom = 24.dp)) {
            TapLead(vm)
            ToggleRow(say(R.string.taps_go_on), vm.tapsGoOn, { vm.tapsGoOn = it }, Modifier.testTag("taps-go-on"), say(R.string.taps_go_on_about))
        }
    }
}

/** How much earlier than the finger the ear was. */
@Composable
internal fun TapLead(vm: RuttilatViewModel) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(say(R.string.tap_lead), style = MaterialTheme.typography.titleMedium)
            Text(say(R.string.tap_lead_about), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        IconButton({ vm.tapLeadMs -= 10 }, Modifier.testTag("tap-lead-less"), enabled = vm.tapLeadMs > 0) { Icon(Icons.Outlined.Remove, say(R.string.less)) }
        Text(say(R.string.milliseconds, numeral(vm.tapLeadMs)), Modifier.widthIn(min = 64.dp).testTag("tap-lead"), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
        IconButton({ vm.tapLeadMs += 10 }, Modifier.testTag("tap-lead-more"), enabled = vm.tapLeadMs < 300) { Icon(Icons.Outlined.Add, say(R.string.more_of_it)) }
    }
}

/** The piece of the translation a word is said in. [begins] marks the word it is tied to, and [held] the piece in hand. */
private class PieceMark(val piece: Int, val color: Color, val begins: Boolean, val held: Boolean)

@Composable
private fun TimedWordChip(letters: WordLetters, textSize: Int, index: Int, word: Int, repeat: Boolean, chosen: Boolean, heard: Boolean, timed: Boolean, starts: String, plain: String, mark: PieceMark? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val gold = Gold
    val muted = Muted
    val em = with(LocalDensity.current) { textSize.sp.toPx() }
    val width = with(LocalDensity.current) { letters.width(em).toDp() }
    val glow by animateFloatAsState(if (heard) 1f else 0f, label = "heard")
    Box(Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).testTag("timed-word-$index").semantics {
        contentDescription = say(R.string.word_begins_at, numeral(word), plain, starts)
        selected = chosen
    }.padding(horizontal = 3.dp)) {
        Canvas(Modifier.size(width.coerceAtLeast(30.dp) + 8.dp, (textSize * 1.3f + 21).dp)) {
            if (chosen) drawRoundRect(scheme.primaryContainer, Offset(0f, 4.dp.toPx()), Size(size.width, size.height - 8.dp.toPx()), CornerRadius(12.dp.toPx()))
            if (glow > 0f) drawRoundRect(gold.copy(alpha = .28f * glow), Offset(0f, 4.dp.toPx()), Size(size.width, size.height - 8.dp.toPx()), CornerRadius(12.dp.toPx()))
            letters.draw(this, if (chosen) scheme.onPrimaryContainer else if (timed) scheme.onSurface else muted.copy(alpha = .62f), em, (size.width + letters.width(em)) / 2, size.height / 2)
            if (mark != null) {
                drawRoundRect(mark.color.copy(alpha = if (mark.held) .9f else .6f), Offset(0f, size.height - 8.dp.toPx()), Size(size.width, (if (mark.held) 3 else 2).dp.toPx()), CornerRadius(1.5.dp.toPx()))
                if (mark.begins) drawCircle(mark.color, 3.dp.toPx(), Offset(size.width - 5.dp.toPx(), 7.dp.toPx()))
            }
            // A line under the word says it has its own time; two say it is said again.
            else if (timed) for (line in 0..if (repeat) 1 else 0) drawRoundRect(gold.copy(alpha = .8f), Offset(size.width / 2 - 9.dp.toPx(), size.height - 7.dp.toPx() - line * 4.dp.toPx()), Size(18.dp.toPx(), 2.dp.toPx()), CornerRadius(1.dp.toPx()))
        }
    }
}

@Composable
private fun Taps(timing: WordTiming, letters: Map<Int, WordLetters>, tapping: Boolean, playing: Boolean, onTap: (Long) -> Unit, onBack: () -> Unit, onHear: () -> Unit, onAgain: () -> Unit) {
    val verse = timing.shown
    val next = verse.next
    val parted = timing.byParts
    val press by rememberUpdatedState(onTap)
    var down by remember { mutableStateOf(false) }
    val size by animateFloatAsState(if (down) .97f else 1f, label = "press")
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!tapping && verse.complete) {
            Button(onHear, Modifier.fillMaxWidth().heightIn(min = 60.dp).testTag("hear-timing")) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text(if (playing) say(R.string.pause) else say(R.string.hear_with_timing))
            }
            TextButton(onAgain, Modifier.heightIn(min = 48.dp).testTag("tap-again")) { Text(say(R.string.tap_again)) }
            return@Column
        }
        // A verse in parts can still have a time for every word.
        if (!tapping && timing.parts.size > 1 && !timing.verse.complete) OptionBar(listOf("parts" to say(R.string.part_by_part), "words" to say(R.string.laid_words)), if (parted) "parts" else "words", "tap") { timing.takeWordByWord(it == "words") }
        // The finger's first touch is the moment that counts, not when it leaves.
        Surface(Modifier.fillMaxWidth().heightIn(min = 96.dp).scale(size).testTag("tap-word").semantics(mergeDescendants = true) { role = Role.Button; onClick { press(SystemClock.uptimeMillis()); true } }.pointerInput(Unit) {
            awaitEachGesture { awaitFirstDown().let { it.consume(); down = true; press(it.uptimeMillis) }; waitForUpOrCancellation(); down = false }
        }, shape = MaterialTheme.shapes.large, color = if (tapping) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                // Written at once: the next word may come before a transition ends.
                val (what, said) = when {
                    tapping && next != null -> say(R.string.tap_when_begins) to next
                    tapping -> say(R.string.verse_words_done) to null
                    verse.open == 0 -> say(R.string.start_tapping) to null
                    else -> say(R.string.go_on_from) to verse.open
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(what, style = if (said == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                    // A word, or all the words of the part that begins with the tap, as large as the button lets them be.
                    val spoken = said?.let { at -> if (parted) timing.parts[at].toList() else listOf(at) }.orEmpty().map { timing.verse.clocks[it].word }
                    val drawn = spoken.mapNotNull(letters::get)
                    if (drawn.isNotEmpty()) {
                        val largest = with(LocalDensity.current) { 34.sp.toPx() }
                        val ink = LocalContentColor.current
                        Canvas(Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = spoken.joinToString(" ") { word -> timing.words.first { it.wordIndex == word }.text } }) {
                            fun wide(em: Float) = drawn.sumOf { it.width(em).toDouble() }.toFloat() + em * .28f * (drawn.size - 1)
                            val em = largest * (this.size.width / wide(largest)).coerceAtMost(1f)
                            var right = (this.size.width + wide(em)) / 2
                            drawn.forEach { it.draw(this, ink, em, right, this.size.height / 2); right -= it.width(em) + em * .28f }
                        }
                    }
                }
            }
        }
        if (tapping) TextButton(onBack, Modifier.heightIn(min = 48.dp).testTag("tap-back"), enabled = timing.canGoBack && verse.open > 0) { Icon(Icons.AutoMirrored.Outlined.Undo, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(say(if (parted) R.string.back_one_part else R.string.back_one_word)) }
        else Text(say(if (parted) R.string.tapping_parts_about else if (verse.open == 0) R.string.tapping_about else R.string.repeating_about), style = MaterialTheme.typography.bodySmall, color = Muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Edges(timing: WordTiming, onPlay: (Long, Long) -> Unit, onHere: () -> Unit, playing: Boolean, onStop: () -> Unit) {
    val verse = timing.shown
    val index = timing.selected.coerceIn(0, verse.clocks.lastIndex)
    val clock = verse.clocks[index]
    val own = verse.hasOwnTime(index) || index == verse.open
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Edge(say(if (timing.byParts) R.string.part_start else R.string.word_start), preciseTime(timing.baseMs + clock.startMs), "start", own) { by -> timing.changeShown { it.moveStart(index, clock.startMs + by) } }
        Edge(say(if (timing.byParts) R.string.part_end else R.string.word_end), preciseTime(timing.baseMs + clock.endMs), "end", own) { by -> timing.changeShown { it.moveEnd(index, clock.endMs + by) } }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton({ if (playing) onStop() else onPlay(clock.startMs, clock.endMs) }, Modifier.heightIn(min = 48.dp).testTag("play-word")) { Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(if (playing) say(R.string.pause) else say(R.string.the_word)) }
            OutlinedButton({ onPlay((verse.clocks.getOrNull(index - 1)?.startMs ?: (clock.startMs - 800)), (verse.clocks.getOrNull(index + 1)?.endMs?.takeIf { verse.hasOwnTime(index + 1) } ?: (clock.endMs + 800))) }, Modifier.heightIn(min = 48.dp).testTag("play-around")) { Text(say(R.string.with_neighbours)) }
            OutlinedButton(onHere, Modifier.heightIn(min = 48.dp).testTag("begins-here"), enabled = own) { Text(say(if (timing.byParts) R.string.part_begins_here else R.string.word_begins_here)) }
        }
    }
}

private fun java.io.InputStream.readNBytesOrNull(most: Int): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(32 * 1024)
    while (true) { val count = read(buffer); if (count < 0) return out.toByteArray(); if (out.size() + count > most) return null; out.write(buffer, 0, count) }
}

/** Where a word begins or ends, moved by a hundredth or a twentieth of a second. */
@Composable
internal fun Edge(name: String, time: String, tag: String, enabled: Boolean, onMove: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.labelMedium, color = Muted)
            Text(time, Modifier.testTag("edge-$tag"), style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Ltr))
        }
        for (by in listOf(-50L, -10L, 10L, 50L)) TextButton({ onMove(by) }, Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).testTag("edge-$tag-$by").semantics {
            contentDescription = say(if (by < 0) R.string.move_earlier else R.string.move_later, name, numeral(kotlin.math.abs(by).toInt()))
        }, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp)) { Text((if (by < 0) "−" else "+") + numeral(kotlin.math.abs(by).toInt()), maxLines = 1) }
    }
}
