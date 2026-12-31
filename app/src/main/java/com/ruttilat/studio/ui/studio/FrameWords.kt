package com.ruttilat.studio.ui.studio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.ruttilat.studio.R
import com.ruttilat.studio.data.FrameText
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TimedWord
import com.ruttilat.studio.data.WrittenSpan
import com.ruttilat.studio.data.letterAfter
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.textOf
import com.ruttilat.studio.data.withWritten
import com.ruttilat.studio.data.writtenWords
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.FromTheRight
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.timecode
import com.ruttilat.studio.ui.mushaf.rememberWarshInk

/** How many words are offered on each side of the text of a frame before the rest is asked for. */
private const val AROUND = 14

/** What is written in one frame: from any word to any other, whichever of them is heard there. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FrameWords(vm: RuttilatViewModel, p: StudioProject, frame: StudioFrame, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    LaunchedEffect(frame.id) { p.frames.indexOfFirst { it.id == frame.id }.let { if (it >= 0 && it != vm.previewIndex) vm.selectFrame(it) } }
    var last by rememberSaveable(frame.id) { mutableStateOf(false) }
    var all by rememberSaveable(frame.id) { mutableStateOf(false) }
    val words = remember(p.frames) { p.writtenWords() }
    val heard = remember(frame) { WrittenSpan.of(frame.written) } ?: return
    val span = frame.span ?: heard
    val from = words.indexOfFirst { it in span }.coerceAtLeast(0)
    val until = words.indexOfLast { it in span }.coerceAtLeast(from)
    // The verse in hand with the one before it and the one after, and of long verses what is near.
    val near = words.indices.filter { place -> words[place].ayahNumber in heard.fromAyah - 1..heard.toAyah + 1 }
    val offered = if (all || near.size <= AROUND * 3) near else near.filter { it in from - AROUND..until + AROUND }
    fun choose(place: Int) {
        val (one, other) = if (last) minOf(from, place) to place else place to maxOf(until, place)
        val next = WrittenSpan(words[one].ayahNumber, words[one].wordIndex, words[other].ayahNumber, words[other].wordIndex)
        if (frame.written.none { it in next }) { Notices.tell(say(R.string.one_heard_word_stays)); return }
        vm.edit { it.withWritten(frame.id, next) }
        // The one end is chosen, and the other is what is asked for next.
        last = !last
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack, Modifier.testTag("frame-words-back")) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back)) }
        Column(Modifier.weight(1f)) {
            Text(say(R.string.frame_words), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text("${timecode(frame.startMs).numerals()} · ${say(R.string.written_and_heard, numeral(until - from + 1), numeral(frame.written.size))}", Modifier.testTag("frame-words-count"), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
    OptionBar(listOf("first" to say(R.string.first_word), "last" to say(R.string.last_word)), if (last) "last" else "first", "frame-edge") { last = it == "last" }
    TouchedWords(p, offered.map { it to words[it] }, { it in from..until }, { word -> frame.written.any { it.ayahNumber == word.ayahNumber && it.wordIndex == word.wordIndex } }, { choose(it) })
    if (offered.size < near.size) TextButton({ all = true }, Modifier.heightIn(min = 48.dp).testTag("frame-more-words")) { Text(say(R.string.more_words)) }
    Text(say(R.string.touch_words_of_frame), style = MaterialTheme.typography.bodySmall, color = Muted)
    val way = p.textOf(frame)
    OptionBar(listOf(FrameText.HEARD.name to say(R.string.frame_text_heard), FrameText.SO_FAR.name to say(R.string.frame_text_so_far), FrameText.WHOLE.name to say(R.string.frame_text_whole)), way?.name.orEmpty(), "frame-text") { chosen ->
        vm.edit { it.withWritten(FrameText.valueOf(chosen)) { one -> one.id == frame.id } }
    }
    Text(say(R.string.frame_words_about), style = MaterialTheme.typography.bodySmall, color = Muted)
    if (way != null) OutlinedButton({
        val verses = frame.words.map { it.ayahNumber }.toSet()
        val every = vm.editsAllVerses
        vm.edit { it.withWritten(way) { one -> every || one.words.any { word -> word.ayahNumber in verses } } }
        Notices.tell(say(R.string.every_frame_done))
    }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("frame-text-everywhere")) { Text(say(if (vm.editsAllVerses) R.string.every_frame_so else R.string.every_frame_of_verse_so)) }
}

/** Words to touch, those of the frame on one ground and those that are heard in it over a line. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TouchedWords(p: StudioProject, words: List<Pair<Int, TimedWord>>, written: (Int) -> Boolean, heard: (TimedWord) -> Boolean, onWord: (Int) -> Unit) {
    val context = LocalContext.current
    val warsh = if (p.riwayah == Riwayah.WARSH) rememberWarshInk() else null
    if (p.riwayah == Riwayah.WARSH && warsh == null) { WorkingLine(say(R.string.preparing_font_pages), Modifier.overMargin()); return }
    val face = remember { ResourcesCompat.getFont(context, R.font.uthmanic_hafs) }
    val letters = remember(words, warsh) { words.associate { (place, word) -> place to WordLetters(if (warsh != null) word.text else HafsSpelling.drawn(word.text, p.letterAfter(word), true), face, warsh) } }
    val scheme = MaterialTheme.colorScheme
    val accent = Accent
    val density = LocalDensity.current
    val em = with(density) { 22.sp.toPx() }
    FromTheRight { FlowRow(Modifier.fillMaxWidth().testTag("frame-words"), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        words.forEach { (place, word) ->
            val here = written(place)
            val said = heard(word)
            val ink = letters.getValue(place)
            Canvas(Modifier.clip(MaterialTheme.shapes.small).background(if (here) scheme.primaryContainer else scheme.surfaceContainerHigh.copy(alpha = .5f)).clickable(role = Role.Button) { onWord(place) }.testTag("frame-word-${word.ayahNumber}-${word.wordIndex}").semantics {
                contentDescription = word.text
                selected = here
                stateDescription = say(if (here && said) R.string.word_written_heard else if (here) R.string.word_written_only else if (said) R.string.word_heard_only else R.string.word_elsewhere)
            }.size(with(density) { ink.width(em).toDp() }.coerceAtLeast(32.dp) + 12.dp, 48.dp)) {
                ink.draw(this, if (here) scheme.onPrimaryContainer else scheme.onSurface.copy(alpha = .55f), em, (size.width + ink.width(em)) / 2, size.height / 2 - 2.dp.toPx())
                if (said) drawRoundRect(accent, Offset(size.width * .2f, size.height - 6.dp.toPx()), Size(size.width * .6f, 2.5.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
            // Where a verse ends its number stands, so nobody goes on into the next without knowing.
            if (word.isVerseEnd && word.ayahNumber > 0) Text("﴿${numeral(word.ayahNumber)}﴾", Modifier.align(Alignment.CenterVertically).padding(horizontal = 4.dp), style = MaterialTheme.typography.labelMedium, color = Muted)
        }
    } }
}
