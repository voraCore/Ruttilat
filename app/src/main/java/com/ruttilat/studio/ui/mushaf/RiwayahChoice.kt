package com.ruttilat.studio.ui.mushaf

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.MushafEdition
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.palette

/** What a narration opens into once it is chosen. The colours of tajwid are a drawing of Hafs, kept with the options of the page. */
private val Riwayah.offered get() = MushafEdition.of(this).filter { it != MushafEdition.TAJWEED }
private val MushafEdition.sample get() = when (this) {
    MushafEdition.WARSH_AZRAQ -> R.drawable.riwayah_warsh_azraq
    MushafEdition.WARSH -> R.drawable.riwayah_warsh
    else -> R.drawable.riwayah_hafs
}

/** Asked once, before anything is opened. None is offered as the usual one. */
@Composable
internal fun RiwayahWelcome(onChoose: (MushafEdition) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf<MushafEdition?>(null) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing).testTag("riwayah-welcome"), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f).widthIn(max = 720.dp)) {
            val view = constraints.maxHeight
            val short = maxHeight < 560.dp
            val around = with(LocalDensity.current) { 56.dp.roundToPx() }
            var question by remember { mutableIntStateOf(0) }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.onSizeChanged { question = it.height }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(say(R.string.which_riwayah_do_read), Modifier.semantics { heading() }, style = if (short) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge)
                    Text(say(R.string.riwayah_choice_about), style = MaterialTheme.typography.bodyMedium, color = Muted)
                }
                // On a short screen each picture shows fewer lines, so that both narrations are seen before one is chosen.
                RiwayahCards(chosen, { view - question - around }) { chosen = it }
            }
        }
        Button({ chosen?.let(onChoose) }, Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(16.dp).heightIn(min = 56.dp).testTag("riwayah-continue"), enabled = chosen != null) { Text(say(R.string.continue_button)) }
    }
}

@Composable
internal fun RiwayahSheet(current: MushafEdition, onChoose: (MushafEdition) -> Unit, onDismiss: () -> Unit) {
    RuttilatSheet(onDismiss, Modifier.testTag("riwayah-sheet"), title = say(R.string.riwayah), scrolls = true) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(say(R.string.riwayah_change_about), style = MaterialTheme.typography.bodyMedium, color = Muted)
            var chosen by rememberSaveable { mutableStateOf(current) }
            RiwayahCards(chosen) { edition ->
                // A narration with several Mushafs opens first, so the one wanted can be pointed at.
                val opened = edition.riwayah != chosen.riwayah && edition.riwayah.offered.size > 1
                chosen = edition
                onChoose(edition)
                if (!opened) onDismiss()
            }
        }
    }
}

/** The narrations, and under the chosen one its own Mushafs. Nothing of the other is shown before it is chosen. */
@Composable
private fun RiwayahCards(selected: MushafEdition?, room: (() -> Int)? = null, onSelect: (MushafEdition) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val beside = maxWidth >= 560.dp
        val cards: @Composable (Modifier) -> Unit = { modifier -> Riwayah.entries.forEach { RiwayahCard(it, selected?.takeIf { edition -> edition.riwayah == it }, modifier, room.takeIf { !beside }, onSelect) } }
        if (beside) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { cards(Modifier.weight(1f)) }
        else Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { cards(Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun RiwayahCard(riwayah: Riwayah, chosen: MushafEdition?, modifier: Modifier, room: (() -> Int)?, onSelect: (MushafEdition) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val selected = chosen != null
    val edge by animateColorAsState(if (selected) scheme.primary else scheme.outlineVariant, label = "edge")
    val fill by animateColorAsState(if (selected) scheme.primaryContainer else scheme.surfaceContainerLow, label = "fill")
    val shape = MaterialTheme.shapes.medium
    val offered = riwayah.offered
    val shown = chosen?.takeIf { it in offered } ?: offered.first()
    Column(modifier.clip(shape).background(fill).border(2.dp, edge, shape)) {
        Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { onSelect(shown) }.testTag("riwayah-${riwayah.storageValue}").padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(riwayah.label, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = if (selected) scheme.onPrimaryContainer else Color.Unspecified)
            if (selected) Icon(Icons.Outlined.CheckCircle, null, tint = scheme.onPrimaryContainer)
        }
        // Between the name and the picture, so they are in sight as soon as they open, and the picture follows the choice.
        AnimatedVisibility(selected && offered.size > 1) {
            Column(Modifier.fillMaxWidth().selectableGroup().padding(bottom = 4.dp)) {
                offered.forEach { edition ->
                    Row(Modifier.fillMaxWidth().selectable(edition == shown, role = Role.RadioButton) { onSelect(edition) }.heightIn(min = 52.dp).padding(start = 6.dp, end = 16.dp).testTag("print-${edition.storageValue}"),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(edition == shown, null, Modifier.padding(12.dp))
                        Text(edition.label, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall, color = scheme.onPrimaryContainer)
                    }
                }
            }
        }
        Image(painterResource(shown.sample), say(R.string.riwayah_sample, shown.label), Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) { onSelect(shown) }
            .background(palette.paper).padding(horizontal = 16.dp, vertical = 12.dp).wholeLines(room), contentScale = ContentScale.FillWidth, colorFilter = ColorFilter.tint(palette.paperInk))
    }
}

/** The three equal lines of a sample, or as many of them as leave place for the other narration. Never part of one. */
private fun Modifier.wholeLines(room: (() -> Int)?) = clipToBounds().layout { measurable, constraints ->
    val picture = measurable.measure(constraints)
    val line = picture.height / 3
    val name = maxOf(32.dp.roundToPx(), 28.sp.roundToPx()) + 24.dp.roundToPx()
    val own = room?.let { (it() - 16.dp.roundToPx()) / 2 - name - 24.dp.roundToPx() } ?: picture.height
    val lines = if (line == 0) 3 else (own / line).coerceIn(1, 3)
    layout(picture.width, if (lines == 3) picture.height else line * lines) { picture.place(0, 0) }
}
