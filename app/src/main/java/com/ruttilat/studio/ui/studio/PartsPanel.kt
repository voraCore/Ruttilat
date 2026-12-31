package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.QuickDivision
import com.ruttilat.studio.data.VoiceLevels
import com.ruttilat.studio.data.equalParts
import com.ruttilat.studio.data.evenParts
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.pausePlaces
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.stopPlaces
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.whole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** The strength of the voice in each verse, read once from the sound for all who ask, and no further once nobody waits for it. Times are those of the film. */
internal class VerseSounds(private val scope: CoroutineScope, private val read: suspend (Int) -> VoiceLevels?) {
    private class Reading(val found: Deferred<VoiceLevels?>, var waiting: Int = 0)
    private val readings = mutableMapOf<Int, Reading>()
    suspend fun of(ayah: Int): VoiceLevels? {
        val reading = readings.getOrPut(ayah) { Reading(scope.async { read(ayah) }) }
        reading.waiting++
        try { return reading.found.await().also { if (it == null) forget(ayah, reading) } }
        finally { if (--reading.waiting == 0 && !reading.found.isCompleted) { reading.found.cancel(); forget(ayah, reading) } }
    }
    private fun forget(ayah: Int, reading: Reading) { if (readings[ayah] === reading) readings.remove(ayah) }
}

/** The verse in its parts, one under another. A touch on a word begins a part there, or gives it back to the part before. */
@Composable
internal fun PartsText(timing: WordTiming, letters: Map<Int, WordLetters>, colors: List<Color>, textSize: Int, spoken: Int?, onWord: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val em = with(LocalDensity.current) { textSize.sp.toPx() }
    val joined = timing.ayah in timing.times.division.joined
    val heard = spoken?.let(timing::placeOf)
    Column(modifier.testTag("verse-parts"), horizontalAlignment = Alignment.CenterHorizontally) {
        timing.parts.forEachIndexed { part, places ->
            val color = colors[part % colors.size]
            val held = part == timing.part && timing.parts.size > 1
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(MaterialTheme.shapes.medium).background(color.copy(alpha = if (heard != null && heard in places) .2f else if (held) .13f else .05f)).testTag("part-$part"), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(8.dp))
                PieceNumber(part, color)
                FlowRow(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.Center) {
                    for (place in places) letters[timing.verse.clocks[place].word]?.let { word ->
                        val begins = place == places.first && (place > 0 || !joined)
                        val plain = timing.words.first { it.wordIndex == timing.verse.clocks[place].word }.text
                        Canvas(Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { onWord(place) }.testTag("part-word-$place").semantics {
                            contentDescription = plain
                            stateDescription = say(if (begins) R.string.a_part_begins_here else R.string.goes_on_with_part)
                        }.size(with(LocalDensity.current) { word.width(em).toDp() }.coerceAtLeast(34.dp) + 14.dp, (textSize * 1.3f + 18).dp.coerceAtLeast(48.dp))) {
                            word.draw(this, scheme.onSurface, em, (size.width + word.width(em)) / 2, size.height / 2)
                            if (begins && timing.parts.size > 1) drawRoundRect(color, Offset(size.width - 4.dp.toPx(), size.height * .22f), Size(3.dp.toPx(), size.height * .56f), CornerRadius(1.5.dp.toPx()))
                        }
                    }
                }
            }
        }
    }
}

/** The ways to divide quickly, what is done with the part in hand, and the parts that wait for a time. */
@Composable
internal fun PartControls(timing: WordTiming, levels: suspend (Int) -> VoiceLevels?, playing: Boolean, text: (Int) -> String, onPlay: (Long, Long) -> Unit, onStop: () -> Unit, onTap: () -> Unit) {
    val scope = rememberCoroutineScope()
    var words by rememberSaveable { mutableIntStateOf(6) }
    var equal by rememberSaveable { mutableIntStateOf(2) }
    var all by rememberSaveable { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    val verse = timing.verse
    val part = timing.part.coerceIn(0, timing.parts.lastIndex)
    fun divide(how: QuickDivision) {
        if (working) return
        onStop()
        scope.launch {
            working = true
            listening = how == QuickDivision.PAUSES
            try {
                val chosen = if (all) timing.verses.filter { it != 0 } else listOf(timing.ayah)
                val found = chosen.associateWith { ayah ->
                    val one = timing.verseAt(ayah)
                    val spelling = timing.textOf(ayah)
                    when (how) {
                        QuickDivision.STOPS -> one.stopPlaces(spelling)
                        QuickDivision.PAUSES -> one.pausePlaces(if (one.complete) levels(ayah) else null)
                        QuickDivision.WORDS -> evenParts(one.clocks.size, words, one.stopPlaces(spelling))
                        QuickDivision.EQUAL -> equalParts(one.clocks.size, equal)
                        QuickDivision.WHOLE -> emptySet()
                    }
                }
                val changed = timing.divide(found)
                timing.part = 0
                if (!changed && how != QuickDivision.WHOLE) Notices.tell(say(when (how) { QuickDivision.STOPS -> R.string.no_stopping_signs_here; QuickDivision.PAUSES -> R.string.no_pauses_here; else -> R.string.already_divided_so }))
            } finally { working = false; listening = false }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (timing.untimedParts > 0) Button(onTap, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("time-parts")) {
            Icon(Icons.Outlined.TouchApp, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(say(R.string.give_parts_their_times))
        }
        else if (timing.parts.size == 1) Text(say(R.string.touch_word_to_divide), Modifier.fillMaxWidth().padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = Muted, textAlign = TextAlign.Center)
        else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            val places = timing.parts[part]
            FilledTonalButton({ if (playing) onStop() else onPlay(verse.clocks[places.first].startMs, verse.clocks[places.last].endMs) }, Modifier.heightIn(min = 48.dp).testTag("play-part")) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(say(R.string.part_numbered, numeral(part + 1)))
            }
            OutlinedButton({ onStop(); timing.divide(timing.cuts - places.first); timing.part = part - 1 }, Modifier.heightIn(min = 48.dp).testTag("join-part-before"), enabled = part > 0) { Icon(Icons.AutoMirrored.Outlined.MergeType, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(say(R.string.join_with_previous)) }
            OutlinedButton({ onStop(); timing.divide(timing.cuts - timing.parts[part + 1].first) }, Modifier.heightIn(min = 48.dp).testTag("join-part-after"), enabled = part < timing.parts.lastIndex) { Text(say(R.string.join_with_after)) }
        }
        Text(say(R.string.quick_division), style = MaterialTheme.typography.titleSmall)
        if (listening) WorkingLine(say(R.string.listening_for_pauses))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton({ divide(QuickDivision.STOPS) }, Modifier.heightIn(min = 48.dp).testTag("divide-stops"), enabled = !working) { Text(say(R.string.at_stopping_signs)) }
            // Where the reciter stops is known in the sound. Which word he stops after is only known when the words have times.
            OutlinedButton({ divide(QuickDivision.PAUSES) }, Modifier.heightIn(min = 48.dp).testTag("divide-pauses"), enabled = !working && (all || verse.complete)) { Text(say(R.string.at_reciter_pauses)) }
            OutlinedButton({ divide(QuickDivision.WHOLE) }, Modifier.heightIn(min = 48.dp).testTag("divide-whole"), enabled = !working && (all || timing.cuts.isNotEmpty())) { Text(say(R.string.one_part)) }
        }
        Amount(say(R.string.words_in_part_at_most), words, 1..20, "divide-words", !working, { words = it }) { divide(QuickDivision.WORDS) }
        Amount(say(R.string.equal_parts), equal, 2..12, "divide-equal", !working, { equal = it }) { divide(QuickDivision.EQUAL) }
        ToggleRow(say(R.string.for_every_verse), all, { all = it }, Modifier.testTag("divide-all"), say(R.string.for_every_verse_about))
        if (timing.previous.let { it != null && it != 0 }) ToggleRow(say(R.string.with_verse_before), timing.ayah in timing.times.division.joined, { onStop(); timing.join(it) }, Modifier.testTag("join-verse"), say(R.string.with_verse_before_about))
        if (!verse.complete && !timing.byParts && timing.parts.size == 1) Text(say(R.string.parts_of_untimed_verse), style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}

/** A number that is raised and lowered beside what is done with it. */
@Composable
private fun Amount(name: String, value: Int, range: IntRange, tag: String, enabled: Boolean, onChange: (Int) -> Unit, onDo: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, autoSize = MaterialTheme.typography.bodyMedium.whole())
    IconButton({ onChange(value - 1) }, Modifier.testTag("$tag-less"), enabled = enabled && value > range.first) { Icon(Icons.Outlined.Remove, say(R.string.less)) }
    Text(numeral(value), Modifier.widthIn(min = 28.dp).testTag("$tag-value"), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
    IconButton({ onChange(value + 1) }, Modifier.testTag("$tag-more"), enabled = enabled && value < range.last) { Icon(Icons.Outlined.Add, say(R.string.more_of_it)) }
    FilledTonalButton(onDo, Modifier.heightIn(min = 48.dp).testTag(tag), enabled = enabled) { Text(say(R.string.divide)) }
}
