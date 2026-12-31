package com.ruttilat.studio.ui.listening

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Equalizer
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.ui.studio.UseInStudio

@Composable
internal fun Modifier.listeningFocusOutline(shape: Shape): Modifier {
    var focused by remember { mutableStateOf(false) }
    return onFocusChanged { focused = it.isFocused }
        .then(if (focused) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier)
}

@Composable
internal fun ListeningTrackTitle(
    track: ListeningTrack, style: TextStyle, centered: Boolean = false,
    maxLines: Int = 2, color: Color = Color.Unspecified,
) {
    val alignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    val textAlign = if (centered) TextAlign.Center else TextAlign.Start
    Column(horizontalAlignment = alignment) {
        Text(track.surahTitle, style = style, color = color, textAlign = textAlign, maxLines = maxLines,
            overflow = TextOverflow.Ellipsis)
        track.ayahLabel?.let { range ->
            Text(range, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign)
        }
    }
}

/** One recording in a reciter's page: touch to hear it, or take it further from its menu. */
@Composable
internal fun ListeningTrackRow(track: ListeningTrack, model: ListeningViewModel, chapterNumber: Int?, onPlay: () -> Unit, onAdd: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val phase by remember(model, track.id) { derivedStateOf { model.steadyPlayback.takeIf { it.track?.id == track.id }?.phase } }
    val playing = phase == ListeningPhase.PLAYING
    val range = track.id.ayahs?.let { "-${it.first}-${it.last}" }.orEmpty()
    Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 64.dp).listeningFocusOutline(MaterialTheme.shapes.small)
            .clickable(onClickLabel = if (playing) say(R.string.pause) else say(R.string.play), onClick = { if (playing || phase == ListeningPhase.PAUSED) model.playPause() else onPlay() })
            .testTag("listening-track-${track.id.readerId}-${track.id.chapterId}$range").padding(start = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                if (phase != null) Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) { Equalizer(playing, Modifier.size(20.dp)) }
                else if (chapterNumber != null) Text(numeral(chapterNumber), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else ListeningReciterAvatar(model.portraitFor(track), Modifier.size(44.dp), variant = track.id.hashCode())
            }
            Column(Modifier.weight(1f)) {
                ListeningTrackTitle(track, MaterialTheme.typography.titleMedium, color = if (phase != null) MaterialTheme.colorScheme.primary else Color.Unspecified)
                if (chapterNumber == null) Text(track.voice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box {
            IconButton({ menu = true }, Modifier.size(48.dp).listeningFocusOutline(CircleShape)) { Icon(Icons.Outlined.MoreVert, say(R.string.options_for, track.displayTitle())) }
            DropdownMenu(menu, { menu = false }) {
                MenuEntry(Icons.AutoMirrored.Outlined.PlaylistPlay, say(R.string.play_next)) { menu = false; model.playNext(listOf(track)) }
                MenuEntry(Icons.AutoMirrored.Outlined.PlaylistAdd, say(R.string.add_list)) { menu = false; onAdd() }
                UseInStudio(track) { menu = false }
            }
        }
    }
}

internal fun ListeningPlayback.action(): Pair<ImageVector, String> = when {
    showsPause -> Icons.Filled.Pause to say(R.string.pause)
    phase == ListeningPhase.ERROR -> Icons.Outlined.Refresh to say(R.string.try_again)
    phase == ListeningPhase.ENDED -> Icons.Outlined.Replay to say(R.string.play_again)
    else -> Icons.Filled.PlayArrow to say(R.string.play)
}

internal fun ListeningPlayback.shortStatus(): String? = when (phase) {
    ListeningPhase.LOADING -> finding?.let { say(R.string.finding_place, say(R.string.percent, numeral((it * 100).toInt()))) } ?: say(R.string.loading_recitation)
    ListeningPhase.ERROR -> say(R.string.could_not_play)
    ListeningPhase.ENDED -> say(R.string.recitation_has_ended)
    ListeningPhase.PAUSED -> say(R.string.paused)
    ListeningPhase.PLAYING -> null
}
