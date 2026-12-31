package com.ruttilat.studio.ui.television

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.TelevisionSpot
import com.ruttilat.studio.data.TelevisionTimeline
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.palette

/** What the controls of the television move: the verse on the line of its surah, and the surah in its list. */
internal class TelevisionTransport(
    val title: String,
    val detail: String,
    /** Null for a recording without verse timing, which has only its place in the list. */
    val timeline: TelevisionTimeline?,
    val spot: () -> TelevisionSpot?,
    val onSpot: (TelevisionSpot) -> Unit,
    /** The list has more than one recitation. */
    val several: Boolean,
    val onPrevious: (() -> Unit)?,
    val onNext: (() -> Unit)?,
    /** The place is kept for the next time. */
    val keepsPlace: Boolean = false,
    val chooser: (@Composable (onDismiss: () -> Unit) -> Unit)? = null,
    /** Takes the recitation to the player. While the player is made ready the television goes on. */
    val onPlayer: (() -> Unit)? = null,
    val openingPlayer: Boolean = false,
) {
    /** One verse on or back. Past the end of the surah it goes to the one beside it. */
    fun step(by: Int) {
        val line = timeline ?: return
        val here = spot()?.ayah ?: return
        val verse = if (by > 0) line.after(here) else line.before(here)
        if (verse != null) onSpot(TelevisionSpot(verse, 0f)) else if (by > 0) onNext?.invoke() else onSpot(TelevisionSpot(here, 0f))
    }
    /** Where the recitation is, in words. */
    fun place(): String = spot()?.takeIf { timeline != null }?.let { say(R.string.verse_reference, title, numeral(it.ayah)) } ?: title
}

@Composable
internal fun Modifier.televisionFocus(shape: Shape = CircleShape): Modifier {
    var focused by remember { mutableStateOf(false) }
    return onFocusChanged { focused = it.isFocused }.then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier)
}

@Composable
internal fun TelevisionButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, size: Dp = 26.dp) {
    IconButton(onClick, modifier.size(48.dp).televisionFocus().testTag(tag), enabled) {
        Icon(icon, label, Modifier.size(size), tint = Color.White.copy(alpha = if (enabled) 1f else .36f))
    }
}

/** The bar at the bottom, as in a video player. The words of the Quran in the middle of the screen stay clear of it. */
@Composable
internal fun TelevisionBar(transport: TelevisionTransport?, canToggle: Boolean, canPause: Boolean, onToggle: () -> Unit, onTouched: () -> Unit, playFocus: FocusRequester, modifier: Modifier = Modifier) {
    var choosing by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, .3f to Color.Black.copy(alpha = .62f), 1f to Color.Black.copy(alpha = .88f)))) {
        val wide = maxWidth >= 600.dp
        // Going from one recitation to another reads the same in every language, as on every player.
        val buttons = @Composable { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (transport?.several == true) TelevisionButton(Icons.Outlined.SkipPrevious, say(R.string.previous_surah), "television-playlist-previous", { transport.onPrevious?.invoke(); onTouched() }, enabled = transport.onPrevious != null)
                if (transport?.timeline != null) TelevisionButton(Icons.Outlined.ChevronLeft, say(R.string.previous_verse), "television-previous-verse", { transport.step(-1); onTouched() }, size = 30.dp)
                FilledIconButton(onToggle, Modifier.size(60.dp).focusRequester(playFocus).televisionFocus().testTag("television-play-pause"), canToggle,
                    colors = IconButtonDefaults.filledIconButtonColors(Color.White, Color.Black, Color.White.copy(alpha = .3f), Color.Black.copy(alpha = .6f))) {
                    Icon(if (canPause) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (canPause) say(R.string.pause_recitation) else say(R.string.continue_recitation), Modifier.size(34.dp))
                }
                if (transport?.timeline != null) TelevisionButton(Icons.Outlined.ChevronRight, say(R.string.next_verse), "television-next-verse", { transport.step(1); onTouched() }, size = 30.dp)
                if (transport?.several == true) TelevisionButton(Icons.Outlined.SkipNext, say(R.string.next_surah), "television-playlist-next", { transport.onNext?.invoke(); onTouched() }, enabled = transport.onNext != null)
            }
        } }
        val choose = @Composable { Row {
            if (transport?.openingPlayer == true) Box(Modifier.size(48.dp).semantics { contentDescription = say(R.string.recitation_moves_to_player); liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
            } else if (transport?.onPlayer != null) TelevisionButton(Icons.Outlined.Headphones, say(R.string.continue_in_player), "television-to-player", { transport.onPlayer.invoke(); onTouched() })
            if (transport?.chooser != null) TelevisionButton(Icons.AutoMirrored.Outlined.FormatListBulleted, say(R.string.choose_place), "television-choose-place", { choosing = true; onTouched() })
            else if (transport?.onPlayer == null) Spacer(Modifier.size(48.dp))
        } }
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(horizontal = 16.dp).padding(top = 28.dp, bottom = 8.dp)) {
            // The label says which verse is under the finger, so it and the line share it.
            val dragged = remember(transport?.timeline) { mutableStateOf<Float?>(null) }
            if (wide) {
                SurahLine(transport, dragged, onTouched)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlaceLabel(transport, dragged.value, Modifier.weight(1f))
                    buttons()
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { choose() }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) { PlaceLabel(transport, dragged.value, Modifier.weight(1f)); choose() }
                SurahLine(transport, dragged, onTouched)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { buttons() }
            }
        }
    }
    if (choosing) transport?.chooser?.invoke { choosing = false; onTouched() }
}

@Composable
private fun PlaceLabel(transport: TelevisionTransport?, dragged: Float?, modifier: Modifier) {
    val line = transport?.timeline ?: return Spacer(modifier)
    val spot = dragged?.let(line::spot) ?: transport.spot() ?: return Spacer(modifier)
    Text(placeText(line, spot), modifier.testTag("television-place"), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
        style = if (dragged != null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
}

private fun placeText(line: TelevisionTimeline, spot: TelevisionSpot): String = line.page(spot.ayah).let { page ->
    if (page in 1..604) say(R.string.verse_place_page, numeral(spot.ayah), numeral(line.last), numeral(page)) else say(R.string.verse_place, numeral(spot.ayah), numeral(line.last))
}

/** The surah from its first verse to its last. The recitation goes to a verse when the finger leaves it. */
@Composable
private fun SurahLine(transport: TelevisionTransport?, finger: MutableState<Float?>, onTouched: () -> Unit) {
    val line = transport?.timeline ?: return
    var dragged by finger
    val spot = transport.spot()
    val value = dragged ?: spot?.let(line::place) ?: 0f
    val source = remember { MutableInteractionSource() }
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionLeft else Key.DirectionRight
    val colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = palette.heroGold, inactiveTrackColor = Color.White.copy(alpha = .32f))
    @OptIn(ExperimentalMaterial3Api::class)
    Slider(value, { dragged = it; onTouched() }, onValueChangeFinished = { dragged?.let { transport.onSpot(line.spot(it)) }; dragged = null; onTouched() },
        interactionSource = source, colors = colors,
        thumb = { SliderDefaults.Thumb(source, colors = colors, thumbSize = DpSize(if (dragged != null) 8.dp else 5.dp, 26.dp)) },
        track = { SliderDefaults.Track(it, Modifier.height(6.dp), colors = colors, drawStopIndicator = null, thumbTrackGapSize = 3.dp) },
        modifier = Modifier.fillMaxWidth().height(48.dp).televisionFocus(MaterialTheme.shapes.small).onPreviewKeyEvent { event ->
            if (event.key != Key.DirectionLeft && event.key != Key.DirectionRight) false
            else { if (event.type == KeyEventType.KeyDown) { transport.step(if (event.key == forward) 1 else -1); onTouched() }; true }
        }.testTag("television-line").semantics {
            contentDescription = say(R.string.recitation_place)
            (dragged?.let(line::spot) ?: spot)?.let { stateDescription = placeText(line, it) }
        })
}

/** Leaving ends the recitation, so it is asked about once. */
@Composable
internal fun StopTelevisionDialog(place: String?, kept: Boolean, onStop: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismiss, modifier = Modifier.testTag("stop-television"), title = { Text(say(R.string.stop_television_question)) },
        text = { Text(when { place == null -> say(R.string.stop_television_plain); kept -> say(R.string.stop_television_kept, place); else -> say(R.string.stop_television_at, place) }) },
        confirmButton = { TextButton({ onDismiss(); onStop() }, Modifier.heightIn(min = 48.dp).testTag("stop-television-confirm")) { Text(say(R.string.stop_now), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp).testTag("stop-television-stay")) { Text(say(R.string.keep_listening)) } })
}
