package com.ruttilat.studio.ui.shell

import com.ruttilat.studio.design.whole
import com.ruttilat.studio.ui.listening.voice
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Equalizer
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatMotion
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.pressScale
import com.ruttilat.studio.ui.listening.ListeningPhase
import com.ruttilat.studio.ui.listening.ListeningReciterAvatar
import com.ruttilat.studio.ui.listening.ListeningViewModel
import com.ruttilat.studio.ui.listening.action
import com.ruttilat.studio.ui.listening.shortStatus
import com.ruttilat.studio.ui.listening.surahTitle

/** The five places of the app. Everything else opens above one of them and returns to it. */
internal enum class Place(@StringRes private val labelId: Int, val icon: ImageVector) {
    TODAY(R.string.today, Icons.Outlined.WbTwilight),
    MUSHAF(R.string.mushaf, Icons.AutoMirrored.Outlined.MenuBook),
    PLAYER(R.string.player, Icons.Outlined.Headphones),
    STUDIO(R.string.studio, Icons.Outlined.MovieCreation),
    MORE(R.string.more, Icons.Outlined.MoreHoriz);

    val label: String get() = say(labelId)

    val tag = "place-${name.lowercase()}"
}

/** One full-width surface under the content: the running recitation, then the places. */
@Composable
internal fun Dock(place: Place, onPlace: (Place) -> Unit, listening: ListeningViewModel, uncovered: Boolean, onOpenPlayer: () -> Unit) {
    Surface(color = palette.dock, contentColor = Ink, modifier = Modifier.fillMaxWidth()) {
        Column {
            HorizontalDivider(color = palette.hairline)
            MiniPlayer(listening, uncovered, onOpenPlayer)
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .heightIn(min = 68.dp).padding(horizontal = 6.dp).selectableGroup().testTag("ruttilat-dock"), verticalAlignment = Alignment.CenterVertically) {
                Place.entries.forEach { PlaceButton(it, it == place, { onPlace(it) }, Modifier.weight(1f)) }
            }
        }
    }
}

/** Wide and short windows keep their height for content and put the same places at the reading start. */
@Composable
internal fun Rail(place: Place, onPlace: (Place) -> Unit) {
    Surface(color = palette.dock, contentColor = Ink, modifier = Modifier.fillMaxHeight()) {
        Column(Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
            .width(88.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp).selectableGroup().testTag("ruttilat-dock"),
            verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Place.entries.forEach { PlaceButton(it, it == place, { onPlace(it) }, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun PlaceButton(place: Place, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val pill by animateDpAsState(if (selected) 56.dp else 32.dp, if (LocalReducedMotion.current) androidx.compose.animation.core.snap() else RuttilatMotion.snappy(), label = "pill")
    val fill by animateColorAsState(if (selected) palette.dockSelected else palette.dock, label = "pill fill")
    val ink by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else Muted, label = "place ink")
    Column(modifier.heightIn(min = 64.dp).pressScale(source, .94f)
        .selectable(selected, source, ripple(bounded = false, radius = 40.dp), role = Role.Tab, onClick = onClick).testTag(place.tag),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.height(32.dp).width(pill).background(fill, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
            Icon(place.icon, null, Modifier.size(23.dp), tint = ink)
        }
        Text(place.label, style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.labelSmall.whole(.6f))
    }
}

/**
 * The bar never leaves its surface: progress is drawn inside the top edge, so no corner shows another color. The position moves less
 * than a pixel at a time and is only drawn, so a long recitation costs no layout. Nothing moves while another screen covers the bar.
 */
@Composable
internal fun MiniPlayer(listening: ListeningViewModel, uncovered: Boolean, onOpen: () -> Unit) {
    val state = listening.steadyPlayback
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(state.track != null, enter = if (reduced) fadeIn() else expandVertically(RuttilatMotion.gentle()) + fadeIn(), exit = if (reduced) fadeOut() else shrinkVertically() + fadeOut()) {
        val track = state.track ?: remember { listening.steadyPlayback.track } ?: return@AnimatedVisibility
        val accent = MaterialTheme.colorScheme.primary
        val rest = palette.hairline
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).testTag("listening-mini-player")
            .drawBehind {
                val line = 2.dp.toPx()
                val now = listening.playback
                val filled = if (now.durationMs > 0) size.width * (now.positionMs.toFloat() / now.durationMs).coerceIn(0f, 1f) else 0f
                drawRect(rest, size = Size(size.width, line))
                drawRect(accent, Offset(if (layoutDirection == LayoutDirection.Rtl) size.width - filled else 0f, 0f), Size(filled, line))
            }.heightIn(min = 62.dp).padding(start = 12.dp, end = 4.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 56.dp).clickable(onClickLabel = say(R.string.open_player), onClick = onOpen), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ListeningReciterAvatar(listening.portraitFor(track), Modifier.size(42.dp), variant = track.id.hashCode())
                Column(Modifier.weight(1f)) {
                    Text(track.surahTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (state.phase == ListeningPhase.PAUSED) track.voice else state.shortStatus() ?: track.voice,
                        style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (state.phase == ListeningPhase.PLAYING) Equalizer(true, Modifier.size(20.dp), moving = uncovered)
            }
            val (icon, label) = state.action()
            IconButton(listening::playPause, Modifier.size(48.dp).testTag("listening-mini-play-pause")) { Icon(icon, label, Modifier.size(28.dp), tint = accent) }
            if (!state.showsPause) IconButton(listening::stopPlayback, Modifier.size(48.dp).testTag("listening-mini-stop")) {
                Icon(Icons.Outlined.Close, say(R.string.stop_listening), Modifier.size(20.dp), tint = Muted)
            }
        }
    }
}
