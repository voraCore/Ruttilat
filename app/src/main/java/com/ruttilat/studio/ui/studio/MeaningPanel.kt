package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.MeaningTiming
import com.ruttilat.studio.data.SaidPiece
import com.ruttilat.studio.data.join
import com.ruttilat.studio.data.meaningWords
import com.ruttilat.studio.data.move
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.said
import com.ruttilat.studio.data.split
import com.ruttilat.studio.data.suggestedMeaning
import com.ruttilat.studio.data.tie
import com.ruttilat.studio.data.untie
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.whole

/** The translation of the verse in hand, with everything that can be done to its division. */
internal class VerseMeaning(private val timing: WordTiming, val resourceId: Int, val text: String) {
    val words = meaningWords(text)
    val division: MeaningTiming get() = timing.meaningOf(resourceId, text)
    val said: List<SaidPiece> get() = division.said(text, timing.heard).orEmpty()
    fun change(make: (MeaningTiming) -> MeaningTiming) = timing.changeMeaning(resourceId, text, make)

    fun splitAt(word: Int): Boolean = change { it.split(word, timing.heard) }.also { if (it) { timing.piece = division.pieces.indexOfFirst { piece -> piece.from == word }; timing.touched = null } }
    fun joinBack() { val piece = timing.piece; if (change { it.join(piece) }) timing.piece = piece - 1 }
    fun tie(word: Int): Boolean = change { it.tie(timing.piece, word, timing.heard) }
    fun untie() = change { it.untie(timing.piece, timing.heard) }
    fun move(piece: Int, toMs: Long, reachMs: Long = 0) = change { it.move(piece, toMs, timing.heard, reachMs) }
    fun suggest(opens: List<Int>) = change { suggestedMeaning(resourceId, text, timing.heard, opens) }.also { if (it) { timing.piece = minOf(1, division.pieces.lastIndex); timing.touched = null } }
    /** The piece that each word of the verse is said in. */
    fun pieceAt(timeMs: Long): Int = said.lastOrNull { it.startMs <= timeMs }?.index ?: 0
}

/** Colours that tell the pieces apart beside their numbers, in both appearances. */
@Composable
internal fun meaningColors(): List<Color> = listOf(Gold, Accent) + if (palette.dark) listOf(Color(0xFF8FB8F2), Color(0xFFEBA0B4), Color(0xFFBCA6F0)) else listOf(Color(0xFF2F62A8), Color(0xFFA23F5C), Color(0xFF6A4FB0))

/** The translation in its own direction. Each piece has a colour and a number, and any of its words can be touched. */
@Composable
internal fun MeaningText(timing: WordTiming, meaning: VerseMeaning, colors: List<Color>, spoken: Int?, modifier: Modifier = Modifier) {
    val division = meaning.division
    val scheme = MaterialTheme.colorScheme
    val rightToLeft = remember(meaning.text) { androidx.core.text.BidiFormatter.getInstance().isRtl(meaning.text) }
    CompositionLocalProvider(LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        FlowRow(modifier.testTag("meaning-text"), horizontalArrangement = Arrangement.Center) {
            meaning.words.forEachIndexed { at, word ->
                val piece = division.pieces.indexOfLast { it.from <= at }
                val color = colors[piece % colors.size]
                val chosen = piece == timing.piece && division.pieces.size > 1
                val first = division.pieces[piece].from == at
                val last = at + 1 == (division.pieces.getOrNull(piece + 1)?.from ?: division.count)
                Row(Modifier.clip(if (timing.touched == at) RoundedCornerShape(6.dp) else RoundedCornerShape(topStart = if (first) 6.dp else 0.dp, bottomStart = if (first) 6.dp else 0.dp, topEnd = if (last) 6.dp else 0.dp, bottomEnd = if (last) 6.dp else 0.dp)).background(when { timing.touched == at -> scheme.primaryContainer; chosen -> color.copy(alpha = .16f); piece == spoken -> color.copy(alpha = .1f); else -> Color.Transparent })
                    .clickable(role = Role.Button) { timing.piece = piece; timing.touched = at.takeIf { division.pieces[piece].from != at } }.testTag("meaning-word-$at")
                    .semantics { contentDescription = say(R.string.word_of_piece, word.trim(), numeral(piece + 1)); selected = timing.touched == at }
                    .drawBehind { if (division.pieces.size > 1) drawRoundRect(color.copy(alpha = .85f), Offset(0f, size.height - 9.dp.toPx()), Size(size.width, 2.dp.toPx()), CornerRadius(1.dp.toPx())) }
                    .heightIn(min = 40.dp).padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (division.pieces.size > 1 && first) PieceNumber(piece, color, Modifier.padding(end = 4.dp))
                    Text(word.trim(), style = MaterialTheme.typography.bodyLarge, color = if (timing.touched == at) scheme.onPrimaryContainer else scheme.onSurface)
                }
            }
        }
    }
}

@Composable
internal fun PieceNumber(piece: Int, color: Color, modifier: Modifier = Modifier) = Box(modifier.size(18.dp).background(color.copy(alpha = .28f), CircleShape), contentAlignment = Alignment.Center) {
    Text(numeral(piece + 1), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
}

/** What is done to the piece in hand: where it begins, what it follows, and where another begins. */
@Composable
internal fun MeaningControls(timing: WordTiming, meaning: VerseMeaning, opens: List<Int>, letters: Map<Int, WordLetters>, colors: List<Color>, playing: Boolean, now: () -> Long, onPlay: (Long, Long) -> Unit, onStop: () -> Unit, onOther: () -> Unit) {
    val division = meaning.division
    val index = timing.piece.coerceIn(0, division.pieces.lastIndex)
    val piece = division.pieces[index]
    val said = meaning.said
    val here = said.lastOrNull { it.index <= index }
    val timed = timing.verse.complete || timing.shown.complete || timing.shown.open > 0
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val touched = timing.touched
        if (touched != null) {
            Button({ meaning.splitAt(touched) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("split-meaning")) {
                Icon(Icons.Outlined.ContentCut, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                Text(say(R.string.begin_piece_from, meaning.words[touched].trim()), maxLines = 2, autoSize = MaterialTheme.typography.labelLarge.whole())
            }
        }
        if (division.pieces.size == 1) {
            if (touched == null) Text(say(R.string.touch_word_of_translation), Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Muted, textAlign = TextAlign.Center)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                if (opens.size > 1 && timed) FilledTonalButton({ meaning.suggest(opens) }, Modifier.heightIn(min = 48.dp).testTag("suggest-meaning")) { Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(say(R.string.suggest_division)) }
                OutlinedButton(onOther, Modifier.heightIn(min = 48.dp).testTag("other-translation")) { Text(say(R.string.another_translation)) }
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) { stateDescription = say(if (index == 0 || piece.word != null) R.string.follows_its_word else R.string.has_own_time) }.testTag("piece-tie"), verticalAlignment = Alignment.CenterVertically) {
            PieceNumber(index, colors[index % colors.size])
            Spacer(Modifier.width(8.dp))
            Icon(if (index == 0 || piece.word != null) Icons.Outlined.Link else Icons.Outlined.LinkOff, null, Modifier.size(20.dp), tint = if (index == 0 || piece.word != null) Accent else Muted)
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(say(when { index == 0 -> R.string.begins_with_verse; piece.word != null -> R.string.begins_with_word; else -> R.string.has_own_time }), style = MaterialTheme.typography.titleSmall)
                    // The word is drawn from the font of its narration and in no other.
                    if (index > 0 && piece.word != null) letters[piece.word]?.let { word ->
                        val em = with(LocalDensity.current) { 20.sp.toPx() }
                        val ink = MaterialTheme.colorScheme.onSurface
                        Canvas(Modifier.size(with(LocalDensity.current) { word.width(em).toDp() } + 4.dp, 34.dp)) { word.draw(this, ink, em, (size.width + word.width(em)) / 2, size.height / 2) }
                    }
                }
                Text(say(when { index == 0 -> R.string.first_piece_about; piece.word != null -> R.string.moves_with_word; timed -> R.string.touch_verse_word_to_tie; else -> R.string.time_words_to_tie }), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            if (index > 0 && piece.word != null) TextButton({ meaning.untie() }, Modifier.heightIn(min = 48.dp).testTag("untie-piece")) { Text(say(R.string.untie)) }
            else if (index > 0 && timed && here != null) TextButton({ timing.heard.filter { word -> word.startMs > (said.getOrNull(said.indexOf(here) - 1)?.startMs ?: 0) }.minByOrNull { kotlin.math.abs(it.startMs - here.startMs) }?.let { meaning.tie(it.wordIndex) } }, Modifier.heightIn(min = 48.dp).testTag("tie-piece")) { Text(say(R.string.tie_to_nearest)) }
        }
        if (index > 0 && here != null) Edge(say(R.string.piece_start), preciseTime(timing.baseMs + here.startMs), "piece", here.index == index) { by -> meaning.move(index, here.startMs + by) }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            if (here != null) FilledTonalButton({ if (playing) onStop() else onPlay(here.startMs, here.endMs) }, Modifier.heightIn(min = 48.dp).testTag("play-piece")) { Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(say(R.string.the_piece)) }
            if (index > 0) {
                OutlinedButton({ meaning.move(index, now()) }, Modifier.heightIn(min = 48.dp).testTag("piece-begins-here")) { Text(say(R.string.piece_begins_here)) }
                OutlinedButton({ meaning.joinBack() }, Modifier.heightIn(min = 48.dp).testTag("join-piece")) { Icon(Icons.AutoMirrored.Outlined.MergeType, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text(say(R.string.join_with_previous)) }
            }
            OutlinedButton(onOther, Modifier.heightIn(min = 48.dp).testTag("other-translation")) { Text(say(R.string.another_translation)) }
        }
    }
}
