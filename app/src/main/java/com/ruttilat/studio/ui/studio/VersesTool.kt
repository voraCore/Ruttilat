package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.ruttilat.studio.R
import com.ruttilat.studio.data.isAyahTimedFrame
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.Repeats
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TimedWord
import com.ruttilat.studio.data.VerseStyle
import com.ruttilat.studio.data.division
import com.ruttilat.studio.data.equalParts
import com.ruttilat.studio.data.evenParts
import com.ruttilat.studio.data.letterAfter
import com.ruttilat.studio.data.mayStopAfter
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.withDivision
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FromTheRight
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ValueRow
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.design.ayahsLabel
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.design.partedInGroup
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.timecode
import com.ruttilat.studio.ui.mushaf.rememberWarshInk

@Composable
private fun Note(text: String, tag: String = "") = Text(text, if (tag.isEmpty()) Modifier else Modifier.testTag(tag), style = MaterialTheme.typography.bodySmall, color = Muted)

/** Which verses the video shows. Another choice asks the same reciter for their sound and times. */
@Composable
internal fun VerseRangeTool(vm: RuttilatViewModel, p: StudioProject) {
    val quran = LocalQuranText.current?.let { remember(it, p.riwayah) { it.of(p.riwayah) } }
    var surah by rememberSaveable(p.surahId) { mutableIntStateOf(p.surahId) }
    var first by rememberSaveable(p.surahId, p.startAyah) { mutableIntStateOf(p.startAyah) }
    var last by rememberSaveable(p.surahId, p.endAyah) { mutableIntStateOf(p.endAyah) }
    var basmalah by rememberSaveable(p.includeBasmalah) { mutableStateOf(p.includeBasmalah) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val count = QuranStructure.ayahCount(surah, p.riwayah)
    val opens = first == 1 && p.riwayah.basmalahApart(surah) && p.sound == null
    val changed = surah != p.surahId || first != p.startAyah || last != p.endAyah || basmalah != p.includeBasmalah && opens
    if (vm.televisionActive) { Note(say(R.string.television_has_its_verses)); return }
    PanelCard {
        ValueRow(say(R.string.repeat_surah), quran?.surahs?.firstOrNull { it.id == surah }?.name.orEmpty(), "studio-surah", note = "${ayahsLabel(count)} · ${p.riwayah.label}", icon = Icons.AutoMirrored.Outlined.MenuBook) { choosing = true }
    }
    if (p.sound == null) VerseRange(first, last, count, "studio-range") { from, to -> first = from; last = to } else Note(say(R.string.surah_of_sound_video))
    if (opens) EditorToggle(say(R.string.basmalah_frame_own), basmalah, { basmalah = it }, "include-basmalah")
    vm.changeVersesError?.let { Text(it, Modifier.testTag("range-error").semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    if (vm.changesVerses) Row(verticalAlignment = Alignment.CenterVertically) {
        WorkingLine(say(R.string.asking_for_verses), Modifier.weight(1f).overMargin())
        TextButton(vm::stopChangingVerses) { Text(say(R.string.cancel)) }
    } else Button({ vm.changeVerses(surah, first..last, basmalah && opens) {} }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("apply-range"), enabled = changed) { Text(say(R.string.show_these_verses)) }
    Note(say(R.string.changing_verses_about))
    if (choosing && quran != null) SurahChooser(quran.surahs, { choosing = false }) { chosen -> choosing = false; if (chosen.id != surah) { surah = chosen.id; first = 1; last = chosen.ayahCount } }
}

/** Every word that is heard, in the order of the sound, by verse. */
private fun StudioProject.heardWords(): Map<Int, List<TimedWord>> = frames.flatMap { it.words }.groupBy { it.ayahNumber }

/** How each verse is divided into what is seen at one time: by touching its words, or in one of the quick ways. */
@Composable
internal fun DivisionTool(vm: RuttilatViewModel, p: StudioProject, onTiming: (() -> Unit)?) {
    val style = vm.selectedVerseStyle
    if (p.frames.isEmpty()) { Note(say(R.string.frames_appear_once_word_timing_ready)); return }
    p.frames.firstOrNull { it.id == vm.wordsOfFrame }?.let { FrameWords(vm, p, it) { vm.wordsOfFrame = null }; return }
    val verses = remember(p.frames) { p.heardWords() }
    val division = remember(p.frames) { p.division() }
    val ayah = vm.selectedEffectAyah.takeIf { it in verses } ?: verses.keys.first()
    val words = verses.getValue(ayah)
    var most by rememberSaveable { mutableIntStateOf(6) }
    var parts by rememberSaveable { mutableIntStateOf(2) }
    fun stops(all: List<TimedWord>) = (1..all.lastIndex).filter { mayStopAfter(all[it - 1].text) && all[it].wordIndex == all[it - 1].wordIndex + 1 }.toSet()
    /** Divides the verse in hand, or every one of them. The quick ways begin each verse by itself. What shares one time in the sound cannot be parted, and that is said. */
    fun divide(only: Boolean = false, places: (List<TimedWord>) -> Set<Int>) {
        val chosen = if (only || !vm.editsAllVerses) listOf(ayah) else verses.keys.filter { it != 0 }
        val wanted = chosen.fold(division) { now, one -> now.with(one, places(verses.getValue(one))).let { if (only) it else it.joining(one, false) } }
        val next = p.withDivision(wanted)
        if (next.division() == division) Notices.tell(say(if (wanted == division) R.string.already_divided_so else R.string.words_share_one_time))
        else { vm.edit { next.copy(updatedAt = it.updatedAt) }; vm.scrubTimeline(vm.timelineMs) }
    }
    fun regroup(change: (VerseStyle) -> VerseStyle) { vm.editStyle("segmentation", change = change); vm.scrubTimeline(vm.timelineMs) }
    val cuts = division.of(ayah)
    VersePieces(p, words, cuts, { vm.wordsOfFrame = it.id }) { place -> divide(only = true) { if (place in cuts) cuts - place else cuts + place } }
    Note(say(R.string.touch_word_to_begin_part), "division-hint")
    Text(say(if (vm.editsAllVerses) R.string.divide_every_verse else R.string.divide_this_verse), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ divide { stops(it) } }, Modifier.heightIn(min = 48.dp).testTag("quick-stops")) { Text(say(R.string.at_stopping_signs)) }
        OutlinedButton({ divide { emptySet() } }, Modifier.heightIn(min = 48.dp).testTag("quick-whole")) { Text(say(R.string.whole_verse_on_screen)) }
    }
    Count(say(R.string.words_in_part_at_most), most, 1..20, "quick-words", { most = it }) { divide { evenParts(it.size, most, stops(it)) } }
    Count(say(R.string.equal_parts), parts, 2..12, "quick-equal", { parts = it }) { divide { equalParts(it.size, parts) } }
    Note(say(R.string.button_chooses_words))
    if (p.frames.any { frame -> isAyahTimedFrame(frame) } || onTiming != null) OutlinedButton({ onTiming?.invoke() }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("open-division-timing"), enabled = onTiming != null) {
        Icon(Icons.Outlined.TouchApp, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(say(R.string.divide_and_time_by_hand))
    }
    Text(say(R.string.when_verses_are_long), Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    EditorToggle(say(R.string.limit_words_frame), style.wordLimitEnabled, { on -> regroup { it.copy(wordLimitEnabled = on) } }, "word-limit-enabled")
    if (style.wordLimitEnabled) {
        SettledSlider(say(R.string.most_words), style.maxWordsPerFrame.toFloat(), 1f..30f, "", "words-per-frame") { value -> regroup { it.copy(maxWordsPerFrame = value.toInt()) } }
        EditorToggle(say(R.string.allow_two_verses_one_frame), style.mergeVerses, { on -> regroup { it.copy(mergeVerses = on) } }, "merge-verses")
    }
    Note(say(R.string.changing_limit_makes_frames_again_undo))
}

/** The verse in the parts it is seen in, one under the other. A touch on a word begins a part there, or joins it with the part before. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VersePieces(p: StudioProject, words: List<TimedWord>, cuts: Set<Int>, onWords: (StudioFrame) -> Unit, onWord: (Int) -> Unit) {
    val context = LocalContext.current
    val warsh = if (p.riwayah == Riwayah.WARSH) rememberWarshInk() else null
    if (p.riwayah == Riwayah.WARSH && warsh == null) { WorkingLine(say(R.string.preparing_font_pages), Modifier.overMargin()); return }
    val face = remember { ResourcesCompat.getFont(context, R.font.uthmanic_hafs) }
    val letters = remember(words, warsh) { words.map { word -> WordLetters(if (warsh != null) word.text else HafsSpelling.drawn(word.text, p.letterAfter(word), true), face, warsh) } }
    val pieces = (listOf(0) + cuts.filter { it in 1..words.lastIndex }.sorted()).let { from -> from.mapIndexed { index, first -> first until (from.getOrNull(index + 1) ?: words.size) } }
    val colors = meaningColors()
    val scheme = MaterialTheme.colorScheme
    val em = with(LocalDensity.current) { 22.sp.toPx() }
    FromTheRight { Column(Modifier.fillMaxWidth().testTag("verse-pieces")) {
        pieces.forEachIndexed { part, places ->
            val color = colors[part % colors.size]
            val frame = p.frames.firstOrNull { frame -> frame.words.any { it === words[places.first] } }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(MaterialTheme.shapes.small).background(color.copy(alpha = if (pieces.size > 1) .1f else .04f)).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PieceNumber(part, color)
                FlowRow(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    for (place in places) Canvas(Modifier.clip(MaterialTheme.shapes.small).clickable(place > 0, role = Role.Button) { onWord(place) }.testTag("piece-word-$place").semantics {
                        contentDescription = words[place].text
                        stateDescription = say(if (place == places.first) R.string.a_part_begins_here else R.string.goes_on_with_part)
                    }.size(with(LocalDensity.current) { letters[place].width(em).toDp() }.coerceAtLeast(30.dp) + 10.dp, 48.dp)) {
                        letters[place].draw(this, scheme.onSurface, em, (size.width + letters[place].width(em)) / 2, size.height / 2)
                        if (place == places.first && pieces.size > 1) drawRoundRect(color, Offset(size.width - 3.dp.toPx(), size.height * .25f), Size(3.dp.toPx(), size.height * .5f), CornerRadius(1.5.dp.toPx()))
                    }
                    if (frame?.span != null) Text(say(R.string.written_and_heard, numeral(frame.writtenIn(p).size), numeral(frame.written.size)), Modifier.padding(4.dp).testTag("piece-written-$part"), style = MaterialTheme.typography.labelMedium, color = Accent)
                }
                if (frame != null) IconButton({ onWords(frame) }, Modifier.size(48.dp).testTag("piece-words-$part")) { Icon(Icons.Outlined.Checklist, say(R.string.frame_words_of_part, numeral(part + 1)), tint = if (frame.span != null) Accent else Muted) }
            }
        }
    } }
}

@Composable
private fun Count(name: String, value: Int, range: IntRange, tag: String, onChange: (Int) -> Unit, onDo: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, autoSize = MaterialTheme.typography.bodyMedium.whole())
    IconButton({ onChange(value - 1) }, Modifier.testTag("$tag-less"), value > range.first) { Icon(Icons.Outlined.Remove, say(R.string.less)) }
    Text(numeral(value), Modifier.widthIn(min = 28.dp).testTag("$tag-value"), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
    IconButton({ onChange(value + 1) }, Modifier.testTag("$tag-more"), value < range.last) { Icon(Icons.Outlined.Add, say(R.string.more_of_it)) }
    com.ruttilat.studio.design.FilledTonalButton(onDo, Modifier.heightIn(min = 48.dp).testTag(tag)) { Text(say(R.string.divide)) }
}

/** How many lines the text is written in: as many as it needs, or exactly as many as are asked for. */
@Composable
internal fun LinesTool(vm: RuttilatViewModel) {
    val style = vm.selectedVerseStyle
    OptionBar(frameLineOptions.map { (lines, label) -> lines.toString() to label }, style.maxLines.toString(), "frame-lines") { value -> vm.editStyle("maxLines") { it.copy(maxLines = value.toInt()) } }
    Note(say(if (style.maxLines == 0) R.string.lines_as_needed else R.string.lines_exactly), "frame-lines-hint")
    LiveSlider(say(R.string.text_size), style.fontSize, 12f..120f, "", "lines-font-size", onDone = vm::commitLiveEdit) { size -> vm.editStyle("fontSize", true) { it.copy(fontSize = size) } }
}

/** One time the reciter goes back: from which word to which, and when. */
internal data class SaidAgain(val ayah: Int, val words: List<TimedWord>) { val startMs: Long get() = words.first().startMs }
internal fun StudioProject.saidAgain(): List<SaidAgain> {
    val found = mutableListOf<MutableList<TimedWord>>()
    val said = HashSet<Pair<Int, Int>>()
    var before: TimedWord? = null
    frames.flatMap { it.words }.forEach { word ->
        if (said.add(word.ayahNumber to word.wordIndex)) before = null
        else { val last = before; if (last == null || last.ayahNumber != word.ayahNumber || word.wordIndex <= last.wordIndex) found += mutableListOf(word) else found.last() += word; before = word }
    }
    return found.map { SaidAgain(it.first().ayahNumber, it) }
}

/** Where what the reciter says again is written, and how it is told apart from the first time. Nothing that is said again is left out of the sound. */
@Composable
internal fun RepeatsTool(vm: RuttilatViewModel, p: StudioProject) {
    val style = vm.selectedVerseStyle
    val places = remember(p.frames) { p.saidAgain() }
    if (places.isEmpty()) StateNotice(say(R.string.nothing_said_again), Modifier.overMargin(), say(R.string.nothing_said_again_about))
    else {
        Text(say(R.string.said_again_in, numeral(places.size)), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("said-again"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            places.take(60).forEachIndexed { index, one ->
                OutlinedButton({ vm.stopPlayback(); vm.seekTimeline(one.startMs) }, Modifier.heightIn(min = 48.dp).testTag("said-again-$index")) {
                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                    Text("${say(R.string.verse_numbered, numeral(one.ayah))} · ${timecode(one.startMs).numerals()}", maxLines = 1)
                }
            }
        }
    }
    Text(say(R.string.where_repeats_are_written), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    PanelCard { listOf(Triple(Repeats.LINE, R.string.repeat_line, R.string.repeat_line_about), Triple(Repeats.ALONE, R.string.repeat_alone, R.string.repeat_alone_about), Triple(Repeats.UNDER, R.string.repeat_under, R.string.repeat_under_about), Triple(Repeats.BACK, R.string.repeat_back, R.string.repeat_back_about)).forEach { (way, name, about) ->
        Row(Modifier.fillMaxWidth().partedInGroup().selectable(style.repeats == way, role = Role.RadioButton) { vm.editStyle("repeats") { it.copy(repeats = way) }; vm.scrubTimeline(vm.timelineMs) }.testTag("repeats-$way").heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RadioButton(style.repeats == way, null)
            Column(Modifier.weight(1f)) { Text(say(name), style = MaterialTheme.typography.titleSmall); Note(say(about)) }
        }
    } }
    Text(say(R.string.how_repeats_look), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    OptionBar(listOf(Repeats.NONE to say(R.string.repeat_look_none), Repeats.COLOUR to say(R.string.repeat_look_colour), Repeats.GLOW to say(R.string.repeat_look_glow), Repeats.SOFT to say(R.string.repeat_look_soft), Repeats.FOCUS to say(R.string.repeat_look_focus)), style.repeatLook, "repeat-look") { value -> vm.editStyle("repeatLook") { it.copy(repeatLook = value) } }
    if (style.repeatLook == Repeats.COLOUR || style.repeatLook == Repeats.GLOW) (p.verseEffects[vm.selectedEffectAyah] ?: p.textEffects).let { effects -> ColorChoice(say(R.string.word_colour), effects.wordColor, "repeat-color") { color -> vm.editEffects("wordColor") { it.copy(wordColor = color) } } }
}
