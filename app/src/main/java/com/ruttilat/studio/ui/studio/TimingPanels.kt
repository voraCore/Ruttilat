package com.ruttilat.studio.ui.studio

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.OwnRecitation
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.TimingWork
import com.ruttilat.studio.data.equalParts
import com.ruttilat.studio.data.mayStopAfter
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.FromTheRight
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.ValueRow
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.ui.RuttilatViewModel

/** A place that answers the moment a finger comes down, since that is when the ear heard it. Who does not see it presses it like any other button. */
private fun Modifier.touched(enabled: Boolean = true, onDown: (Boolean) -> Unit = {}, act: (Long) -> Unit): Modifier = if (!enabled) semantics { disabled() } else
    semantics(mergeDescendants = true) { role = Role.Button; onClick { act(SystemClock.uptimeMillis()); true } }.pointerInput(Unit) {
        awaitEachGesture { awaitFirstDown().let { it.consume(); onDown(true); act(it.uptimeMillis) }; waitForUpOrCancellation(); onDown(false) }
    }


/** The layer in hand and the ways to the ones beside it. */
@Composable
private fun LayerHead(timer: VerseTimer) {
    val layers = timer.layers
    val index = timer.selected.coerceIn(0, layers.layers.lastIndex)
    val layer = layers.layers[index]
    fun go(to: Int) { timer.selected = to; layers.layers[to].startMs?.let(timer::seek) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ go(index - 1) }, Modifier.testTag("layer-before"), enabled = index > 0) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, say(R.string.previous_verse)) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(layers.nameOf(index), Modifier.testTag("layer-in-hand").semantics { heading() }, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            Text(say(R.string.verses_timed_of, numeral(layers.placed), numeral(layers.layers.size)), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        if (layer.placed && !layer.sure) TextButton({ timer.change { it.agree(index) }; timer.layers.layers.withIndex().firstOrNull { it.index > index && it.value.placed && !it.value.sure }?.let { go(it.index) } }, Modifier.heightIn(min = 48.dp).testTag("agree-drawn")) {
            Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)); Text(say(R.string.is_right), Modifier.padding(start = 4.dp))
        }
        IconButton({ go(index + 1) }, Modifier.testTag("layer-after"), enabled = index < layers.layers.lastIndex) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, say(R.string.next_verse)) }
    }
}

/** The beginning and the end of the layer in hand, set where the ear is and moved by hundredths of a second. */
@Composable
internal fun PrecisePanel(vm: RuttilatViewModel, texts: TimedText, now: State<Long>, onFeel: (HapticFeedbackType) -> Unit, onDivide: () -> Unit) {
    val timer = vm.timer
    val layers = timer.layers
    val index = timer.selected.coerceIn(0, layers.layers.lastIndex)
    val layer = layers.layers[index]
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LayerHead(timer)
        Edge(say(R.string.verse_begins_here), layer.startMs, "begins", true, timer,
            onHere = { at -> if (timer.beginHere(at, vm.tapLeadMs)) onFeel(HapticFeedbackType.SegmentTick) },
            onMove = { by -> timer.change { it.dragStart(index, checkNotNull(layer.startMs) + by) } }) { start -> timer.playPart(start, start + 1_600) }
        Edge(say(R.string.verse_ends_here), layer.endMs, "ends", !layer.empty, timer,
            onHere = { at -> if (timer.endHere(at, vm.tapLeadMs)) { onFeel(HapticFeedbackType.SegmentTick); if (vm.timingAdvances && index < timer.layers.layers.lastIndex) timer.selected = index + 1 } },
            onMove = { by -> timer.change { it.dragEnd(index, checkNotNull(layer.endMs) + by) } }) { end -> timer.playPart(maxOf(checkNotNull(layer.startMs), end - 1_600), end) }
        LayerActions(timer, texts, onDivide)
    }
}

@Composable
private fun Edge(name: String, at: Long?, tag: String, enabled: Boolean, timer: VerseTimer, onHere: (Long?) -> Unit, onMove: (Long) -> Unit, onHear: (Long) -> Unit) {
    val here by rememberUpdatedState(onHere)
    var down by remember { mutableStateOf(false) }
    val size by animateFloatAsState(if (down) .96f else 1f, label = "edge")
    val scheme = MaterialTheme.colorScheme
    // On a narrow screen the time stands under the name, so the word on the button keeps its room.
    val tight = LocalConfiguration.current.let { it.screenWidthDp < 380 * it.fontScale }
    val time = @Composable { Text(at?.let { preciseTime(it).dropLast(1).numerals() } ?: "—", Modifier.widthIn(min = 72.dp).testTag("edge-$tag"), style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Ltr), textAlign = TextAlign.Center) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(Modifier.weight(1f).heightIn(min = 52.dp).scale(size).testTag("verse-$tag-here").touched(enabled, { down = it }) { here(it) }, shape = MaterialTheme.shapes.medium,
            color = if (!enabled) scheme.surfaceContainerHigh else if (at == null) scheme.primary else scheme.primaryContainer, contentColor = if (!enabled) Muted else if (at == null) scheme.onPrimary else scheme.onPrimaryContainer) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, autoSize = MaterialTheme.typography.titleMedium.whole(), textAlign = TextAlign.Center)
                if (tight) time()
            }
        }
        if (!tight) time()
        for (by in listOf(-20L, 20L)) IconButton({ onMove(by) }, Modifier.size(48.dp).testTag("edge-$tag-$by"), enabled = at != null) {
            Icon(if (by < 0) Icons.Outlined.Remove else Icons.Outlined.Add, say(if (by < 0) R.string.move_earlier else R.string.move_later, name, numeral(20)))
        }
        IconButton({ if (timer.playing) timer.pause() else onHear(checkNotNull(at)) }, Modifier.size(48.dp).testTag("hear-$tag"), enabled = at != null) { Icon(Icons.AutoMirrored.Outlined.VolumeUp, say(if (tag == "begins") R.string.hear_beginning else R.string.hear_ending)) }
    }
}

/** One large place that is touched in time with the reciter, and beside it what ends a verse that no other follows at once. */
@Composable
internal fun TouchPanel(vm: RuttilatViewModel, texts: TimedText, onFeel: (HapticFeedbackType) -> Unit) {
    val timer = vm.timer
    val layers = timer.layers
    val index = timer.selected.coerceIn(0, layers.layers.lastIndex)
    val layer = layers.layers[index]
    val ends = timer.tapped == index || layer.begun
    val press by rememberUpdatedState { at: Long -> if (timer.touch(at, vm.tapLeadMs)) onFeel(HapticFeedbackType.SegmentTick) }
    var down by remember { mutableStateOf(false) }
    val size by animateFloatAsState(if (down) .97f else 1f, label = "press")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        LayerHead(timer)
        val next = layers.layers.getOrNull(index + 1)
        // Where layers meet, the touch that ends one begins the next, so the next is the one it is about.
        val about = if (ends && layers.joins && next != null) index + 1 else index
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = 96.dp).scale(size).testTag("touch-verse").touched(true, { down = it }) { press(it) }, shape = MaterialTheme.shapes.large,
            color = if (ends) Gold.copy(alpha = .9f) else MaterialTheme.colorScheme.primary, contentColor = if (ends) Color(0xFF2A1D04) else MaterialTheme.colorScheme.onPrimary) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(say(if (ends && about == index) R.string.touch_ends else R.string.touch_begins, layers.nameOf(about)), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                FromTheRight { LayerWordsText(texts, remember(texts, layers.layers[about]) { texts.drawn(layers.layers[about]) }, 24, Modifier.fillMaxWidth(), androidx.compose.material3.LocalContentColor.current, maxLines = 1, centered = true) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val rest by rememberUpdatedState { at: Long -> if (timer.rest(at, vm.tapLeadMs)) onFeel(HapticFeedbackType.SegmentTick) }
            if (layers.joins) FilledTonalButton({ }, Modifier.heightIn(min = 48.dp).testTag("verse-ended").touched(ends) { rest(it) }, enabled = ends) { Icon(Icons.Outlined.PauseCircle, null, Modifier.size(20.dp)); Text(say(R.string.verse_ended), Modifier.padding(start = 8.dp)) }
            Text(say(if (layers.joins) R.string.touch_joined_about else R.string.touch_apart_about), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

/** Draws layers for all that has no place yet, for a person to listen to and correct. */
@Composable
internal fun DrawPanel(timer: VerseTimer, texts: TimedText, now: State<Long>) {
    val layers = timer.layers
    val voice = timer.voice
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (layers.drawn > 0) LayerHead(timer)
        else Text(say(R.string.draw_layers_about), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = Muted)
        val ready = timer.measured && voice != null && !timer.drawing
        val (begins, ends) = remember(voice, timer.from, timer.until, layers.lengthMs) { voice?.let(timer::reach) ?: (0L to layers.lengthMs) }
        Reach(say(R.string.recitation_begins_at), begins, "from") { timer.from = now.value }
        Reach(say(R.string.recitation_ends_at), ends, "until") { timer.until = now.value }
        val waiting = layers.layers.any { !it.placed || !it.sure }
        // Where both do not fit beside each other, each has a line of its own.
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ timer.draw(texts::text) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("draw-layers"), enabled = ready && waiting) {
                if (timer.drawing || !timer.measured) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Outlined.AutoAwesome, null)
                Text(say(if (!timer.measured) R.string.reading_sound else if (timer.drawing) R.string.drawing_layers else if (layers.drawn > 0) R.string.draw_the_rest_again else R.string.draw_the_layers), Modifier.padding(start = 8.dp), maxLines = 2, autoSize = MaterialTheme.typography.titleMedium.whole())
            }
            if (layers.drawn > 0) OutlinedButton({ timer.change { it.withoutDrawn() } }, Modifier.weight(.7f).heightIn(min = 52.dp).testTag("erase-drawn")) { Text(say(R.string.erase_drawn)) }
        }
        if (layers.drawn > 0) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Text(say(R.string.left_to_check, numeral(layers.drawn)), Modifier.weight(1f).padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = Muted, autoSize = MaterialTheme.typography.bodySmall.whole())
            TextButton({ timer.change { it.agreeToAll() } }, Modifier.heightIn(min = 48.dp).testTag("agree-to-all")) { Text(say(R.string.agree_to_all)) }
        }
    }
}

@Composable
private fun Reach(name: String, at: Long, tag: String, onHere: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Text(preciseTime(at).dropLast(2).numerals(), Modifier.testTag("reach-$tag"), style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Ltr))
    TextButton(onHere, Modifier.heightIn(min = 48.dp).testTag("reach-$tag-here")) { Text(say(R.string.here_now)) }
}

/** The verse in hand in its parts. A touch on a word begins a part there, or gives it back to the part before. What the reciter says again is added here. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DividePanel(timer: VerseTimer, texts: TimedText, now: State<Long>) {
    val layers = timer.layers
    val index = timer.selected.coerceIn(0, layers.layers.lastIndex)
    val layer = layers.layers[index]
    val verse = layer.verse
    val count = texts.count(verse)
    var equal by rememberSaveable { mutableIntStateOf(2) }
    // The first of the words that the reciter goes back to, once it was touched.
    var again by remember(verse, layers.layers.size) { mutableStateOf<Int?>(null) }
    var repeating by remember(verse, layers.layers.size) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LayerHead(timer)
        Text(say(if (repeating) (if (again == null) R.string.touch_first_repeated else R.string.touch_last_repeated) else R.string.touch_word_to_divide_verse), Modifier.fillMaxWidth().padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = if (repeating) Accent else Muted, textAlign = TextAlign.Center)
        layers.of(verse).forEach { (at, part) ->
            val held = at == index
            FromTheRight { Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(MaterialTheme.shapes.small).background(if (held) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .5f) else Color.Transparent)
                .clickable { timer.selected = at; part.startMs?.let(timer::seek) }.testTag("divided-part-${at - layers.layers.indexOfFirst { it.verse == verse }}").padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (part.words != null) Text(if (layers.isRepeat(at)) "↻" else numeral(layers.partOf(at)), Modifier.widthIn(min = 22.dp), style = MaterialTheme.typography.labelLarge, color = Accent, textAlign = TextAlign.Center)
                FlowRow(Modifier.weight(1f)) {
                    for (word in part.words ?: 1..count) {
                        val begins = part.words != null && word == part.words.first
                        val picked = repeating && again == word && held
                        Box(Modifier.clip(MaterialTheme.shapes.extraSmall).background(if (picked) Gold.copy(alpha = .3f) else Color.Transparent).clickable(role = Role.Button) {
                            when {
                                repeating && !held -> { timer.selected = at; again = word }
                                repeating && again == null -> again = word
                                repeating -> { val from = checkNotNull(again); timer.change { it.again(at, minOf(from, word)..maxOf(from, word), count) }; timer.selected = at + 1; repeating = false; again = null }
                                begins && at > 0 && layers.layers[at - 1].verse == verse && !layers.isRepeat(at) -> { timer.change { it.merge(at - 1, count) }; timer.selected = at - 1 }
                                !begins && !layers.isRepeat(at) && word > 1 -> timer.cutBefore(at, word, texts)
                            }
                        }.testTag("divide-word-$at-$word").semantics { stateDescription = say(if (begins) R.string.a_part_begins_here else R.string.goes_on_with_part) }.heightIn(min = 44.dp).padding(horizontal = 6.dp), Alignment.Center) {
                            LayerWordsText(texts, remember(texts, verse, word) { texts.drawn(verse, word) }, 22, maxLines = 1)
                        }
                    }
                }
            } }
        }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            fun anew(words: (IntRange) -> List<Int>) { val first = layers.layers.indexOfFirst { it.verse == verse }; timer.hold(); timer.change { it.whole(verse) }; timer.selected = first; timer.divide(words(1..count), texts, first); timer.release() }
            FilledTonalButton({ anew { it.toList() } }, Modifier.heightIn(min = 48.dp).testTag("divide-each-word"), enabled = count > 1) { Text(say(R.string.each_word_apart)) }
            val stops = remember(texts, verse) { texts.words(verse).dropLast(1).mapIndexedNotNull { at, text -> (at + 2).takeIf { mayStopAfter(text) } } }
            if (stops.isNotEmpty()) FilledTonalButton({ anew { stops } }, Modifier.heightIn(min = 48.dp).testTag("divide-at-stops")) { Text(say(R.string.at_stopping_signs)) }
            FilledTonalButton({ repeating = !repeating; again = null }, Modifier.heightIn(min = 48.dp).testTag("add-repeat")) { Icon(if (repeating) Icons.Outlined.Close else Icons.Outlined.Replay, null, Modifier.size(18.dp)); Text(say(if (repeating) R.string.cancel else R.string.reciter_repeats_words), Modifier.padding(start = 6.dp)) }
            if (layers.isDivided(verse)) OutlinedButton({ val first = layers.layers.indexOfFirst { it.verse == verse }; timer.change { it.whole(verse) }; timer.selected = first }, Modifier.heightIn(min = 48.dp).testTag("divide-whole-verse")) { Text(say(R.string.one_verse_again)) }
        }
        if (count > 2) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(say(R.string.equal_parts), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, autoSize = MaterialTheme.typography.bodyMedium.whole())
            IconButton({ equal-- }, Modifier.testTag("equal-less"), enabled = equal > 2) { Icon(Icons.Outlined.Remove, say(R.string.less)) }
            Text(numeral(equal), Modifier.widthIn(min = 28.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            IconButton({ equal++ }, Modifier.testTag("equal-more"), enabled = equal < minOf(count, 20)) { Icon(Icons.Outlined.Add, say(R.string.more_of_it)) }
            FilledTonalIconButton({ val first = layers.layers.indexOfFirst { it.verse == verse }; timer.hold(); timer.change { it.whole(verse) }; timer.selected = first; timer.divide(equalParts(count, equal).map { it + 1 }, texts, first); timer.release() }, Modifier.testTag("divide-equal")) { Icon(Icons.Outlined.Check, say(R.string.divide_so)) }
        }
    }
}

/** How the studio of times behaves, and what is done to all layers at once. */
@Composable
internal fun TimingSettings(vm: RuttilatViewModel, onDismiss: () -> Unit) {
    val timer = vm.timer
    RuttilatSheet(onDismiss, title = say(R.string.timing_settings), scrolls = true) {
        RowGroup {
            ToggleRow(say(R.string.selection_follows), vm.timingFollows, { vm.timingFollows = it }, Modifier.testTag("timing-follows"), say(R.string.selection_follows_about))
            ToggleRow(say(R.string.goes_to_next), vm.timingAdvances, { vm.timingAdvances = it }, Modifier.testTag("timing-advances"), say(R.string.goes_to_next_about))
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(say(R.string.new_layers), style = MaterialTheme.typography.titleMedium)
            OptionBar(listOf("apart" to say(R.string.layers_apart), "joined" to say(R.string.layers_joined)), if (timer.layers.joins) "joined" else "apart", "layers-meet") { chosen -> timer.change { it.copy(joins = chosen == "joined") } }
            Text(say(if (timer.layers.joins) R.string.layers_joined_about else R.string.layers_apart_about), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        RowGroup {
            val some = timer.layers.placed > 0
            ValueRow(say(R.string.part_all_layers), say(R.string.part_all_layers_about), "part-all-layers", icon = Icons.Outlined.LinkOff) { if (some) { timer.change { it.partAll(timer.voice) }; onDismiss() } }
            ValueRow(say(R.string.join_all_layers), say(R.string.join_all_layers_about), "join-all-layers", icon = Icons.Outlined.Link) { if (some) { timer.change { it.joinAll() }; onDismiss() } }
            ValueRow(say(R.string.settle_beginnings), say(R.string.settle_beginnings_about), "settle-verses", icon = Icons.Outlined.GraphicEq) { timer.voice?.takeIf { some && timer.measured }?.let { sound -> timer.change { it.settle(sound) }; onDismiss() } }
        }
        TapLead(vm)
        Spacer(Modifier.height(24.dp))
    }
}

/** Other verses, or another surah, for the same recording. What was timed is kept with its verses, or handed to the new ones in its order. */
@Composable
internal fun TimedRangeSheet(repo: QuranRepository, timer: VerseTimer, onDismiss: () -> Unit) {
    val work = timer.work ?: return
    var surah by rememberSaveable { mutableIntStateOf(work.surahId) }
    var first by rememberSaveable { mutableIntStateOf(work.first) }
    var last by rememberSaveable { mutableIntStateOf(work.last) }
    var inOrder by rememberSaveable { mutableStateOf(false) }
    var basmalah by rememberSaveable { mutableStateOf(0 in timer.layers.verses) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val count = repo.surahs.first { it.id == surah }.ayahCount
    RuttilatSheet(onDismiss, title = say(R.string.change_verses), scrolls = true) {
        RowGroup { ValueRow(say(R.string.repeat_surah), MushafStructure.surahName(surah), "timed-surah") { choosing = true } }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            VerseRange(first, last, count, "timed-range") { from, to -> first = from; last = to }
            val lost = timer.layers.layers.count { !it.empty && (surah != work.surahId || it.verse != 0 && it.verse !in first..last) }
            if (surah == work.surahId && first == 1 && work.riwayah.basmalahApart(surah)) ToggleRow(say(R.string.basmalah_is_heard), basmalah, { basmalah = it }, Modifier.testTag("timed-basmalah"))
            if (timer.layers.placed > 0 && (surah != work.surahId || first != work.first)) ToggleRow(say(R.string.keep_places_in_order), inOrder || surah != work.surahId, { inOrder = it }, Modifier.testTag("keep-places"), say(R.string.keep_places_in_order_about), enabled = surah == work.surahId)
            else if (lost > 0) Text(say(R.string.places_leave_with_verses, numeral(lost)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Button({ timer.cover(surah, first..last, if (surah == work.surahId) basmalah else first == 1, inOrder); onDismiss() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("apply-timed-range")) { Text(say(R.string.apply)) }
        }
        Spacer(Modifier.height(12.dp))
    }
    if (choosing) SurahChooser(repo.surahs, { choosing = false }) { chosen -> if (chosen.id != surah) { surah = chosen.id; first = 1; last = minOf(chosen.ayahCount, work.last - work.first + 1) }; choosing = false }
}

/** Two numbers that are written or stepped, always in their order and inside the surah. */
@Composable
internal fun VerseRange(first: Int, last: Int, count: Int, tag: String, onChange: (Int, Int) -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    for (begins in listOf(true, false)) {
        val value = if (begins) first else last
        var typed by remember(value) { mutableStateOf(value.toString()) }
        fun set(to: Int) { val now = to.coerceIn(1, count); if (begins) onChange(now, maxOf(now, last)) else onChange(minOf(first, now), now) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            OutlinedTextField(typed.numerals(), { raw -> typed = raw.mapNotNull { it.digitToIntOrNull() }.joinToString("").take(3); typed.toIntOrNull()?.takeIf { it in 1..count && (if (begins) it <= last else it >= first) }?.let(::set) }, Modifier.fillMaxWidth().testTag("$tag-${if (begins) "from" else "to"}"),
                label = { Text(say(if (begins) R.string.from_verse else R.string.to_verse)) }, singleLine = true, shape = MaterialTheme.shapes.small, isError = typed.toIntOrNull() != value,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions { typed.toIntOrNull()?.let(::set); typed = value.toString() })
            Row {
                IconButton({ set(value - 1) }, Modifier.testTag("$tag-${if (begins) "from" else "to"}-less"), enabled = value > 1) { Icon(Icons.Outlined.Remove, say(R.string.less)) }
                IconButton({ set(value + 1) }, Modifier.testTag("$tag-${if (begins) "from" else "to"}-more"), enabled = value < count) { Icon(Icons.Outlined.Add, say(R.string.more_of_it)) }
            }
        }
    }
}

/** Keeps what was timed: which verses, under which name, and whether in the file it was opened from or in one of its own. */
@Composable
internal fun SaveTimingSheet(vm: RuttilatViewModel, timer: VerseTimer, onCheck: () -> Unit, onDone: (OwnRecitation, TimingWork) -> Unit, onDismiss: () -> Unit) {
    val work = timer.work ?: return
    val layers = timer.layers
    val stretches = remember(layers) { layers.stretches() }
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    val verses = stretches.getOrNull(chosen) ?: stretches.firstOrNull() ?: return
    val known by vm.ownContent.items.collectAsState()
    val opened = work.corrects?.let { id -> known.orEmpty().firstOrNull { it.id == id } }
    var name by rememberSaveable { mutableStateOf(work.project?.title?.takeIf { it.isNotBlank() } ?: opened?.title ?: timer.title) }
    fun range(of: IntRange) = (if (of.first == 0) 1 else of.first).let { from -> if (of.last > from) "${numeral(from)}–${numeral(of.last)}" else numeral(from) }
    RuttilatSheet({ if (!timer.keeping) onDismiss() }, title = say(R.string.save_timing_file), scrolls = true) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (timer.keeping) {
                val percent = timer.kept
                Text(say(R.string.saving_timing), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
                if (percent == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth())
                return@Column
            }
            OutlinedTextField(name, { name = it.take(120) }, Modifier.fillMaxWidth().testTag("timing-name"), label = { Text(say(R.string.timing_file_name)) }, singleLine = true, shape = MaterialTheme.shapes.small)
            if (stretches.size == 1 && layers.complete) Text(say(R.string.verses_of_file, range(verses)), style = MaterialTheme.typography.bodyMedium)
            else {
                Text(say(R.string.verses_not_all_timed_choose), style = MaterialTheme.typography.bodyMedium)
                stretches.forEachIndexed { at, one -> Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(at == chosen, role = Role.RadioButton) { chosen = at }.testTag("save-stretch-$at"), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(at == chosen, null); Text(say(R.string.verses_of_file, range(one)), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                } }
            }
            val drawn = layers.only(verses).drawn
            if (drawn > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(say(R.string.some_not_checked_about, numeral(drawn)), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Gold)
                TextButton(onCheck, Modifier.heightIn(min = 48.dp).testTag("check-drawn")) { Text(say(R.string.check_them)) }
            }
            if (opened != null) Button({ timer.finish(name, verses, false, onDone) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save-into-file")) { Text(say(R.string.save_into_file, opened.title), textAlign = TextAlign.Center) }
            val save: @Composable () -> Unit = { Text(say(if (opened == null) R.string.save else R.string.save_as_new_file)) }
            val asNew = { timer.finish(name.ifBlank { timer.title }, verses, true, onDone) }
            if (opened == null) Button(asNew, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save-timing"), content = { save() })
            else FilledTonalButton(asNew, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("save-timing"), content = { save() })
            Text(say(R.string.timing_file_about), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}
