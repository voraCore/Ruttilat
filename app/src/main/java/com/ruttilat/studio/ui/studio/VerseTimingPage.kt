package com.ruttilat.studio.ui.studio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.OwnRecitation
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.TimingLayer
import com.ruttilat.studio.data.TimingLayers
import com.ruttilat.studio.data.TimingWork
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.data.publisherTokens
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.spokenName
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FromTheRight
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.timecode
import com.ruttilat.studio.ui.more.storedDownloadSize
import com.ruttilat.studio.ui.mushaf.WarshText

/** The words of every verse that is being timed, as they stand in the Mushaf of its narration. Verse 0 is the basmalah. */
internal class TimedText(private val work: TimingWork, private val verses: Map<Int, List<String>>) {
    val riwayah: Riwayah get() = work.riwayah
    fun words(verse: Int): List<String> = verses[verse].orEmpty()
    fun count(verse: Int): Int = words(verse).size
    fun of(layer: TimingLayer): List<String> = words(layer.verse).let { all -> layer.words?.let { range -> all.filterIndexed { at, _ -> at + 1 in range } } ?: all }
    fun text(layer: TimingLayer): String = of(layer).joinToString(" ")
    /** One word as it is drawn: Hafs with the signs of the printed Mushaf, which look at the letter that comes after. */
    fun drawn(verse: Int, word: Int): String = words(verse).let { all -> val text = all.getOrElse(word - 1) { "" }
        if (riwayah == Riwayah.WARSH) text else HafsSpelling.drawn(text, all.getOrNull(word)?.let(HafsSpelling::firstLetter) ?: if (verse == 0) null else HafsSpelling.after(AyahRef(work.surahId, verse)), true) }
    fun drawn(layer: TimingLayer): String = (layer.words ?: 1..count(layer.verse)).joinToString(" ") { drawn(layer.verse, it) }
}

/**
 * Times the verses of any recording by hand. A verse, or a part of it that a person cut out, is a layer over the voice: it is given its beginning and its
 * end exactly where they are heard, whether the recitation runs or stands still. Every step is kept as it is made, so leaving the page loses nothing.
 */
@Composable
internal fun VerseTimingPage(vm: RuttilatViewModel, repo: QuranRepository, onDone: (OwnRecitation, TimingWork) -> Unit) {
    val timer = vm.timer
    val work = timer.work ?: return
    val haptic = LocalHapticFeedback.current
    val narrated = remember(repo, work.riwayah) { repo.of(work.riwayah) }
    // The text may not be on the device yet. A verse is never shown by its number alone.
    val texts by produceState<TimedText?>(null, work.id, work.surahId, narrated) {
        value = null
        runCatching { narrated.ensureChapter(work.surahId) }
        if (0 in timer.layers.verses || work.first == 1) runCatching { narrated.ensureBasmalah() }
        value = runCatching { TimedText(work, narrated.verses(work.surahId).associate { it.number to it.publisherTokens() } + if (work.riwayah.basmalahApart(work.surahId)) mapOf(0 to narrated.basmalah().publisherTokens()) else emptyMap()) }.getOrNull()
    }
    fun leave() { val kept = !timer.layers.untouched; timer.close(); if (kept) Notices.tell(say(R.string.timing_stays_kept)) }
    BackHandler { leave() }
    var saving by rememberSaveable(work.id) { mutableStateOf(false) }
    var ranging by rememberSaveable(work.id) { mutableStateOf(false) }
    var options by rememberSaveable { mutableStateOf(false) }
    var mode by rememberSaveable(work.id) { mutableIntStateOf(PRECISELY) }
    val now = remember(work.id) { mutableLongStateOf(timer.positionMs) }
    LaunchedEffect(timer.playing, work.id) { if (timer.playing) while (true) withFrameMillis { now.longValue = timer.heardAt() } }
    LaunchedEffect(timer.positionMs, timer.playing) { if (!timer.playing) now.longValue = timer.positionMs }
    // The verse under the playhead is the one in hand. What a person chose stays until the playhead passes to another verse.
    LaunchedEffect(work.id, vm.timingFollows) {
        if (!vm.timingFollows) return@LaunchedEffect
        var layers = timer.layers
        var heard = layers.at(now.longValue)
        snapshotFlow { now.longValue }.collect { time ->
            val next = timer.layers.at(time)
            if (timer.layers === layers && next != heard && next != null && timer.tapped == null) timer.selected = next
            layers = timer.layers; heard = next
        }
    }

    Surface(Modifier.fillMaxSize().testTag("verse-timing-page"), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            // With large type on a small screen the word on the button would leave no room for what is being timed.
            val tight = LocalConfiguration.current.let { it.screenWidthDp < 380 * it.fontScale }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(::leave, Modifier.testTag("close-verse-timing")) { Icon(Icons.Outlined.Close, say(R.string.close)) }
                Row(Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(enabled = timer.stage == VerseTimer.Stage.READY, onClickLabel = say(R.string.change_verses), role = Role.Button) { timer.pause(); ranging = true }
                    .testTag("change-timed-range").padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (tight) timer.brief else timer.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.titleMedium.whole())
                        Text(spokenName(work.reader), style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = if (tight) 2 else 1, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.bodySmall.whole())
                    }
                    Icon(Icons.Outlined.UnfoldMore, null, Modifier.size(20.dp), tint = Accent)
                }
                IconButton(timer::back, Modifier.testTag("verse-undo"), enabled = timer.canGoBack) { Icon(Icons.AutoMirrored.Outlined.Undo, say(R.string.undo)) }
                if (!tight) IconButton(timer::forth, Modifier.testTag("verse-redo"), enabled = timer.canGoOn) { Icon(Icons.AutoMirrored.Outlined.Redo, say(R.string.redo)) }
                IconButton({ options = true }, Modifier.testTag("timing-settings-open"), enabled = timer.stage == VerseTimer.Stage.READY) { Icon(Icons.Outlined.Tune, say(R.string.timing_settings)) }
                val ready = timer.layers.stretches().isNotEmpty() && !timer.keeping
                fun save() { timer.pause(); saving = true }
                if (tight) FilledIconButton(::save, Modifier.size(48.dp).testTag("save-verse-timing"), enabled = ready) { Icon(Icons.Outlined.Check, say(R.string.save)) }
                else Button(::save, Modifier.heightIn(min = 44.dp).testTag("save-verse-timing"), enabled = ready, contentPadding = PaddingValues(horizontal = 18.dp)) { Text(say(R.string.save)) }
            }
            when (timer.stage) {
                VerseTimer.Stage.READY -> texts.let { known ->
                    if (known == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    else TimingBench(vm, known, now, mode, { mode = it }, haptic::performHapticFeedback)
                }
                VerseTimer.Stage.FAILED -> StateNotice(timer.error.orEmpty(), Modifier.testTag("recording-failed"), icon = Icons.Outlined.CloudOff, action = say(R.string.try_again), onAction = timer::prepare)
                VerseTimer.Stage.BRINGING -> Bringing(timer)
            }
        }
    }
    timer.notice?.let { said -> LaunchedEffect(said) { Notices.tell(said); timer.notice = null } }
    if (options) TimingSettings(vm) { options = false }
    if (ranging) TimedRangeSheet(narrated, timer, { ranging = false })
    if (saving) SaveTimingSheet(vm, timer, onCheck = { saving = false; mode = DRAWING; timer.selected = timer.layers.layers.indexOfFirst { it.placed && !it.sure }.coerceAtLeast(0) }, onDone = { item, done -> saving = false; onDone(item, done) }) { saving = false }
}
internal const val PRECISELY = 0
internal const val TOUCHING = 1
internal const val DRAWING = 2
internal const val DIVIDING = 3

@Composable
private fun Bringing(timer: VerseTimer) = Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
    val now = timer.progress
    val percent = now?.activePercent
    Icon(Icons.Outlined.GraphicEq, null, Modifier.size(48.dp), tint = Accent)
    Text(say(R.string.bringing_recording), Modifier.padding(top = 16.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge)
    timer.work?.let { Text(it.recordingTitle, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Muted, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis) }
    val wide = Modifier.padding(top = 20.dp).widthIn(max = 420.dp).fillMaxWidth().testTag("bringing-recording")
    if (percent == null) LinearProgressIndicator(wide) else LinearProgressIndicator({ percent / 100f }, wide)
    if (now != null && now.activeBytes > 0) Text(storedDownloadSize(now.activeBytes) + now.activeTotalBytes?.let { " / ${storedDownloadSize(it)}" }.orEmpty(), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr), color = Muted)
    Text(say(R.string.bringing_recording_about), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Muted, textAlign = TextAlign.Center)
}

@Composable
private fun TimingBench(vm: RuttilatViewModel, texts: TimedText, now: MutableLongState, mode: Int, onMode: (Int) -> Unit, onFeel: (HapticFeedbackType) -> Unit) {
    val timer = vm.timer
    val layers = timer.layers
    val heard by remember(timer) { derivedStateOf { if (timer.work != null) timer.layers.at(now.longValue) else null } }
    val list = rememberLazyListState(timer.selected.coerceAtLeast(1) - 1)
    LaunchedEffect(timer.selected, layers.layers.size) { if (timer.selected !in list.layoutInfo.visibleItemsInfo.drop(1).dropLast(1).map { it.index }) list.animateScrollToItem((timer.selected - 1).coerceAtLeast(0)) }
    fun choose(index: Int) {
        timer.selected = index
        layers.layers[index].startMs?.let { start -> if (heard != index || !timer.playing) timer.seek(start) }
    }
    val verses: @Composable (Modifier) -> Unit = { modifier ->
        LazyColumn(modifier.testTag("verses-to-time"), list, contentPadding = PaddingValues(vertical = 4.dp)) {
            itemsIndexed(layers.layers) { index, layer -> LayerLine(texts, layers, index, layer, index == timer.selected, index == heard) { choose(index) } }
        }
    }
    val transport: @Composable () -> Unit = {
        FromTheRight { Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(preciseTime(now.longValue).dropLast(1).numerals(), Modifier.weight(1f).testTag("recording-time"), style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Ltr), textAlign = TextAlign.Right)
            IconButton({ timer.seek(timer.heardAt() - 5_000) }, Modifier.size(48.dp).testTag("recording-back")) { Icon(Icons.Outlined.Replay5, say(R.string.five_seconds_back)) }
            FilledIconButton(timer::toggle, Modifier.padding(horizontal = 6.dp).size(48.dp).testTag("recording-play")) { Icon(if (timer.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, say(if (timer.playing) R.string.pause else R.string.play)) }
            IconButton({ timer.seek(timer.heardAt() + 5_000) }, Modifier.size(48.dp).testTag("recording-on")) { Icon(Icons.Outlined.Forward5, say(R.string.five_seconds_on)) }
            Text(timecode(layers.lengthMs).numerals(), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Ltr), textAlign = TextAlign.Left, color = Muted)
        } }
    }
    val view = rememberSaveable(saver = StripView.Saver) { StripView() }
    val strip: @Composable () -> Unit = {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) {
                RecordingMap(timer, now, Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).height(32.dp))
                if (!timer.measured) LinearProgressIndicator(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 12.dp, end = 4.dp).height(2.dp).semantics { contentDescription = say(R.string.reading_sound) }, trackColor = Color.Transparent)
            }; view.Buttons() }
            RecordingStrip(timer, now, view, Modifier.fillMaxWidth().height(128.dp))
            transport()
            PageTabs(listOf(say(R.string.precisely), say(R.string.by_tapping), say(R.string.draw_layers), say(R.string.divide_verse)), mode, onMode, Modifier.padding(horizontal = 12.dp),
                listOf("verse-mode-exact", "verse-mode-tap", "verse-mode-draw", "verse-mode-divide"))
        }
    }
    val panel: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.heightIn(min = 188.dp).padding(top = 8.dp, bottom = 8.dp), contentAlignment = Alignment.TopCenter) {
            when (mode) {
                PRECISELY -> PrecisePanel(vm, texts, now, onFeel) { onMode(DIVIDING) }
                TOUCHING -> TouchPanel(vm, texts, onFeel)
                DRAWING -> DrawPanel(timer, texts, now)
                else -> DividePanel(timer, texts, now)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val low = maxWidth > maxHeight && maxHeight < 560.dp
        if (low) Row(Modifier.fillMaxSize()) {
            // The buttons that are touched all the time stand under the verse they are about, so nothing has to be scrolled to reach them.
            Column(Modifier.weight(1f).fillMaxHeight()) {
                verses(Modifier.weight(1f).fillMaxWidth())
                panel(Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * .64f).verticalScroll(rememberScrollState()))
            }
            Column(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState())) { strip() }
        } else {
            val room = maxHeight - (maxHeight * .26f).coerceIn(128.dp, 300.dp)
            val whole = maxHeight < 660.dp
            Column(Modifier.fillMaxSize()) {
                verses(Modifier.weight(1f).fillMaxWidth().widthIn(max = 720.dp).align(Alignment.CenterHorizontally))
                Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.widthIn(max = 720.dp).heightIn(max = room).let { if (whole) it.verticalScroll(rememberScrollState()) else it }, horizontalAlignment = Alignment.CenterHorizontally) {
                        strip()
                        panel(if (whole) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().weight(1f, false).verticalScroll(rememberScrollState()))
                    }
                }
            }
        }
    }
}

/** What a layer is called: its verse, and which part of it where it was divided. */
internal fun TimingLayers.nameOf(index: Int): String {
    val layer = layers[index]
    val verse = if (layer.verse == 0) say(R.string.basmalah) else say(R.string.verse_numbered, numeral(layer.verse))
    if (layer.words == null) return verse
    return verse + " · " + if (isRepeat(index)) say(R.string.said_again) else say(R.string.part_numbered, numeral(partOf(index)))
}
/** The number of a part among those that say something new. */
internal fun TimingLayers.partOf(index: Int): Int = (layers.indexOfFirst { it.verse == layers[index].verse }..index).count { !isRepeat(it) }

/** A layer with its place in the recording. The words are never cut short: what is timed is the whole of them. */
@Composable
private fun LayerLine(texts: TimedText, layers: TimingLayers, index: Int, layer: TimingLayer, chosen: Boolean, heard: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val fill by animateColorAsState(when { chosen -> scheme.primaryContainer.copy(alpha = .55f); heard -> Gold.copy(alpha = .16f); else -> Color.Transparent }, label = "verse")
    val opens = index == 0 || layers.layers[index - 1].verse != layer.verse
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp).clip(MaterialTheme.shapes.small).background(fill).clickable(role = Role.Button, onClick = onClick)
        .testTag(if (layer.words == null) "verse-to-time-${layer.verse}" else "part-to-time-${layer.verse}-${index - layers.layers.indexOfFirst { it.verse == layer.verse }}").semantics { selected = chosen }
        .padding(horizontal = 8.dp, vertical = if (layer.words == null) 6.dp else 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!opens || layer.verse == 0) Box(Modifier.size(38.dp), Alignment.Center) { if (layer.words != null && !opens) Text(if (layers.isRepeat(index)) "↻" else numeral(layers.partOf(index)), style = MaterialTheme.typography.labelMedium, color = Muted) }
        else KhatimBadge(numeral(layer.verse), size = 38.dp, selected = !layer.empty)
        Column(Modifier.weight(1f)) {
            val text = remember(texts, layer.verse, layer.words) { texts.drawn(layer) }
            FromTheRight { LayerWordsText(texts, text, if (text.length > 160) 18 else 21, Modifier.fillMaxWidth(), if (layer.empty && !chosen) Muted else scheme.onSurface) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(when {
                    layer.placed -> "${preciseTime(layer.startMs!!).dropLast(1)} – ${preciseTime(layer.endMs!!).dropLast(1)}".numerals()
                    layer.begun -> say(R.string.begins_and_waits_for_end, "\u2066" + preciseTime(layer.startMs!!).dropLast(1).numerals() + "\u2069")
                    else -> say(R.string.no_place_yet)
                }, style = MaterialTheme.typography.bodySmall.let { if (layer.placed) it.copy(textDirection = TextDirection.Ltr) else it }, color = if (layer.begun) Accent else Muted)
                if (layer.placed && !layer.sure) Mark(say(R.string.drawn_layer))
                if (layers.isRepeat(index)) Mark(say(R.string.said_again))
            }
        }
    }
}

@Composable
private fun Mark(text: String) = Text(text, Modifier.background(Gold.copy(alpha = .2f), MaterialTheme.shapes.extraSmall).padding(horizontal = 8.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall)

private val hafsWords = FontFamily(Font(R.font.uthmanic_hafs))

/** Words that are drawn already, in the font of their Mushaf. */
@Composable
internal fun LayerWordsText(texts: TimedText, drawn: String, size: Int, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, maxLines: Int = Int.MAX_VALUE, centered: Boolean = false) {
    if (texts.riwayah == Riwayah.WARSH) WarshText(drawn, size.sp, (size * 1.9f).sp, modifier, color, centered, maxLines)
    else Text(drawn, modifier, color, fontFamily = hafsWords, fontSize = size.sp, lineHeight = 1.85.em, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = if (centered) TextAlign.Center else TextAlign.Start)
}

/** What can be done with the layer in hand, in one line under the buttons that place it. */
@Composable
internal fun LayerActions(timer: VerseTimer, texts: TimedText, onDivide: () -> Unit) {
    val layers = timer.layers
    val index = timer.selected.coerceIn(0, layers.layers.lastIndex)
    val layer = layers.layers[index]
    val next = layers.layers.getOrNull(index + 1)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp).testTag("layer-actions"), verticalAlignment = Alignment.CenterVertically) {
        if (layer.joined) DockButton(say(R.string.part_from_next), Icons.Outlined.LinkOff, "layer-part") { timer.change { it.part(index, timer.voice) } }
        else DockButton(say(R.string.join_to_next), Icons.Outlined.Link, "layer-join", layer.startMs != null && next?.startMs != null) { timer.change { it.join(index) } }
        DockButton(say(R.string.time_its_words), Icons.Outlined.TouchApp, "layer-words", texts.count(layer.verse) > 1) { timer.cutIntoWords(texts); onDivide() }
        DockButton(say(R.string.divide_verse), Icons.Outlined.ContentCut, "layer-divide", texts.count(layer.verse) > 1, onClick = onDivide)
        if (layer.words != null && next?.verse == layer.verse && next.words?.first == layer.words.last + 1) DockButton(say(R.string.merge_next), Icons.AutoMirrored.Outlined.MergeType, "layer-merge") { timer.change { it.merge(index, texts.count(layer.verse)) } }
        if (layers.isRepeat(index)) DockButton(say(R.string.delete_repeat), Icons.Outlined.Delete, "layer-drop", danger = true) { timer.change { it.dropRepeat(index, texts.count(layer.verse)) } }
        DockButton(say(R.string.clear_its_place), Icons.Outlined.Backspace, "layer-clear", !layer.empty) { timer.change { it.clear(index..index) } }
        DockButton(say(R.string.clear_from_here), Icons.Outlined.LayersClear, "layer-clear-rest", layers.layers.drop(index).any { !it.empty }) { timer.change { it.clear(index..it.layers.lastIndex) } }
        val last = layers.verses.last()
        DockButton(say(R.string.delete_verses_after), Icons.Outlined.DeleteSweep, "layer-delete-after", layer.verse in 1..<last, danger = true) { timer.cover(checkNotNull(timer.work).surahId, checkNotNull(timer.work).first..layer.verse, 0 in layers.verses, false) }
        DockButton(say(R.string.delete_verses_before), Icons.Outlined.DeleteSweep, "layer-delete-before", layer.verse > maxOf(1, layers.verses.first()), danger = true) { timer.cover(checkNotNull(timer.work).surahId, layer.verse..checkNotNull(timer.work).last, false, false) }
        if (layer.verse == 0) DockButton(say(R.string.basmalah_not_heard), Icons.Outlined.Delete, "basmalah-absent", danger = true) { timer.cover(checkNotNull(timer.work).surahId, checkNotNull(timer.work).first..checkNotNull(timer.work).last, false, false) }
    }
}
