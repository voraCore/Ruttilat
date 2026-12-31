package com.ruttilat.studio.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Where the group begins, so that its first row knows that nothing is above it. */
private class GroupTop { var place: LayoutCoordinates? = null }
private val LocalGroup = staticCompositionLocalOf<GroupTop?> { null }

/** Rows that belong together, from one edge of the page to the other. A fine line parts them, and no box stands around them. */
@Composable
fun RowGroup(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainerLow, content: @Composable ColumnScope.() -> Unit) {
    val top = remember { GroupTop() }
    CompositionLocalProvider(LocalGroup provides top) {
        Column(modifier.fillMaxWidth().background(color).onPlaced { top.place = it }, content = content)
    }
}

/** Lets a [RowGroup] reach the edges of a page whose list keeps a margin on both sides. */
fun Modifier.overMargin(margin: Dp = Space.l): Modifier = layout { measurable, constraints ->
    val reach = margin.roundToPx()
    val placed = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + reach * 2, maxWidth = constraints.maxWidth + reach * 2))
    layout(constraints.maxWidth, placed.height) { placed.place(-reach, 0) }
}

/** A sheet has a window of its own, so its rows belong to no group of the page it was opened from. */
@Composable
internal fun OutsideGroups(content: @Composable () -> Unit) = CompositionLocalProvider(LocalGroup provides null, content = content)

/** The line between a row of a [RowGroup] and the one above it. */
@Composable
internal fun Modifier.partedInGroup(): Modifier {
    val group = LocalGroup.current ?: return this
    val line = palette.hairline
    var first by remember { mutableStateOf(true) }
    return onPlaced { own -> first = group.place?.takeIf { it.isAttached && own.isAttached }?.localPositionOf(own, Offset.Zero)?.y?.let { it < 1f } != false }.drawBehind {
        if (first) return@drawBehind
        val from = Space.l.toPx()
        val rtl = layoutDirection == LayoutDirection.Rtl
        drawLine(line, Offset(if (rtl) 0f else from, 0f), Offset(if (rtl) size.width - from else size.width, 0f), 1.dp.toPx())
    }
}

/** Peer views inside one destination: their names over one line, with a mark that slides, so the relation between them stays visible. */
@Composable
fun PageTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, tags: List<String>? = null) {
    val line = palette.hairline
    val style = MaterialTheme.typography.labelLarge
    BoxWithConstraints(modifier.fillMaxWidth().height(48.dp).drawBehind { drawRect(line, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx())) }) {
        val width = maxWidth / labels.size
        val offset by animateDpAsState(width * selected, if (LocalReducedMotion.current) androidx.compose.animation.core.snap() else RuttilatMotion.gentle(), label = "tab")
        Row(Modifier.fillMaxWidth().fillMaxHeight().selectableGroup()) {
            labels.forEachIndexed { index, label ->
                val color by animateColorAsState(if (index == selected) Accent else Muted, label = "tab text")
                Box(Modifier.weight(1f).fillMaxHeight().selectable(index == selected, role = Role.Tab) { onSelect(index) }
                    .then(tags?.getOrNull(index)?.let { Modifier.testTag(it) } ?: Modifier), contentAlignment = Alignment.Center) {
                    Text(label, Modifier.padding(horizontal = 4.dp), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = style.whole(.55f))
                }
            }
        }
        Box(Modifier.align(Alignment.BottomStart).offset { IntOffset(offset.roundToPx(), 0) }.width(width).height(3.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth(.62f).fillMaxHeight().background(Accent, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)))
        }
    }
}

/**
 * One of a few, all in sight, on one flat track. When the names are too long for the width they have, the same choice is a line that opens its
 * list, so no name is ever cut or hidden beyond the edge.
 */
@Composable
fun OptionBar(options: List<Pair<String, String>>, selected: String?, tag: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    if (options.isEmpty()) return
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widths = remember(options, style, density) { with(density) { options.map { measurer.measure(it.second, style, maxLines = 1).size.width + 20.dp.toPx() } } }
        val room = with(density) { constraints.maxWidth - TRACK_EDGE.toPx() * 2 }
        when {
            widths.max() * options.size <= room -> Track(options, selected, tag, options.map { 1f }, style, onSelect)
            widths.sum() <= room -> Track(options, selected, tag, widths, style, onSelect)
            else -> OptionField(options, selected, tag, onSelect = onSelect)
        }
    }
}

private val TRACK_EDGE = 3.dp

@Composable
private fun Track(options: List<Pair<String, String>>, selected: String?, tag: String, shares: List<Float>, style: TextStyle, onSelect: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val line = palette.hairline
    val chosen = options.indexOfFirst { it.first == selected }
    Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().height(48.dp).clip(MaterialTheme.shapes.small).background(scheme.surfaceContainerHigh).padding(TRACK_EDGE).selectableGroup()) {
        options.forEachIndexed { index, (value, label) ->
            val active = index == chosen
            val fill by animateColorAsState(if (active) scheme.surfaceBright else Color.Transparent, label = "option")
            val ink by animateColorAsState(if (active) Accent else Muted, label = "option text")
            Box(Modifier.weight(shares[index]).fillMaxHeight()
                // Two that are not chosen are parted by a line. The chosen one is parted by its own ground.
                .drawBehind { if (index > 0 && !active && index - 1 != chosen) (if (layoutDirection == LayoutDirection.Rtl) size.width else 0f).let { x -> drawLine(line, Offset(x, size.height * .28f), Offset(x, size.height * .72f), 1.dp.toPx()) } }
                .clip(MaterialTheme.shapes.extraSmall).background(fill).selectable(active, role = Role.RadioButton) { onSelect(value) }.testTag("$tag-$value"), contentAlignment = Alignment.Center) {
                Text(label, style = style, color = ink, maxLines = 1, textAlign = TextAlign.Center)
            }
        }
    }
}

/** The chosen one on a line of its own, and the rest in its list. */
@Composable
fun OptionField(options: List<Pair<String, String>>, selected: String?, tag: String, modifier: Modifier = Modifier, name: String? = null, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(role = Role.DropdownList) { open = true }.testTag(tag)
            .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(name ?: options.firstOrNull { it.first == selected }?.second.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(Icons.Outlined.UnfoldMore, null, Modifier.size(20.dp), tint = Accent)
        }
        OptionMenu(open, options, selected, tag, { open = false }, onSelect = onSelect)
    }
}

/** What can be chosen, with a mark at what is chosen now. */
@Composable
internal fun <T> OptionMenu(open: Boolean, options: List<Pair<T, String>>, selected: T?, tag: String, onClose: () -> Unit, offers: (T) -> Boolean = { true }, name: (T) -> String = { it.toString() }, onSelect: (T) -> Unit) {
    DropdownMenu(open, onClose, shape = MaterialTheme.shapes.medium, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        options.forEach { (value, label) ->
            val chosen = value == selected
            DropdownMenuItem({ Text(label, style = MaterialTheme.typography.bodyLarge, color = if (!offers(value)) Muted.copy(alpha = .55f) else if (chosen) Accent else Ink) }, { onClose(); onSelect(value) },
                Modifier.widthIn(min = 200.dp).heightIn(min = 48.dp).testTag("$tag-${name(value)}").semantics { this.selected = chosen }, enabled = offers(value),
                trailingIcon = if (chosen) { { Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = Accent) } } else null)
        }
    }
}

/** A setting on one line: what it is, and what it is now. A touch shows what else it can be. */
@Composable
fun <T> ValueRow(title: String, options: List<Pair<T, String>>, selected: T, tag: String, modifier: Modifier = Modifier, note: String? = null, icon: ImageVector? = null, offers: (T) -> Boolean = { true },
    name: (T) -> String = { it.toString() }, extra: @Composable RowScope.() -> Unit = {}, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val value = options.firstOrNull { it.first == selected }?.second.orEmpty()
    ValueLine(title, value, tag, modifier, note, icon, { open = true }, extra) {
        Icon(Icons.Outlined.UnfoldMore, null, Modifier.size(20.dp), tint = Muted)
        OptionMenu(open, options, selected, tag, { open = false }, offers, name, onSelect)
    }
}

/** The same line where the choice has a page or a sheet of its own. */
@Composable
fun ValueRow(title: String, value: String, tag: String, modifier: Modifier = Modifier, note: String? = null, icon: ImageVector? = null, extra: @Composable RowScope.() -> Unit = {}, onClick: () -> Unit) =
    ValueLine(title, value, tag, modifier, note, icon, onClick, extra) { ForwardMark() }

@Composable
private fun ValueLine(title: String, value: String, tag: String, modifier: Modifier, note: String?, icon: ImageVector?, onClick: () -> Unit, extra: @Composable RowScope.() -> Unit, mark: @Composable () -> Unit) {
    // Beside each other while both have room, and under each other where they would push one another into narrow columns.
    val style = MaterialTheme.typography.titleMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().partedInGroup()) {
        val taken = if (icon != null) 60.dp else 0.dp
        // A note keeps a column it can be read in as well.
        val beside = remember(title, value, note, style, density, maxWidth) {
            with(density) { maxOf(measurer.measure(title, style, maxLines = 1).size.width.toFloat(), if (note == null) 0f else 168.sp.toPx()) + measurer.measure(value, style, maxLines = 1).size.width <= (maxWidth - taken - 88.dp).toPx() }
        }
        Row(Modifier.fillMaxWidth().clickable(role = Role.DropdownList, onClick = onClick).semantics { stateDescription = value }.testTag(tag).heightIn(min = 60.dp).padding(horizontal = Space.l, vertical = Space.s),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (icon != null) Space.l else Space.m)) {
            if (icon != null) IconSeat(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = style)
                if (!beside) Text(value, style = MaterialTheme.typography.labelLarge, color = Accent)
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            if (beside) Text(value, style = MaterialTheme.typography.labelLarge, color = Accent)
            Box { mark() }
            extra()
        }
    }
}

/** What narrows a list, in one row of words that can be moved. */
@Composable
fun FilterStrip(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically, content = content)

/** One of a few, as a word. A chosen one is marked by a line under it as well as by its colour. */
@Composable
fun FilterWord(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, trailing: ImageVector? = null) {
    val ink by animateColorAsState(if (!enabled) Muted.copy(alpha = .5f) else if (selected) Accent else MaterialTheme.colorScheme.onSurfaceVariant, label = "filter")
    val mark by animateFloatAsState(if (selected) 1f else 0f, label = "filter mark")
    Row(modifier.clip(MaterialTheme.shapes.extraSmall).selectable(selected, enabled, Role.RadioButton, onClick = onClick).heightIn(min = 48.dp).drawBehind {
        if (mark > 0f) { val wide = (size.width - 24.dp.toPx()) * mark; drawRoundRect(ink, Offset((size.width - wide) / 2, size.height - 8.dp.toPx()), Size(wide, 2.5.dp.toPx()), CornerRadius(2.dp.toPx())) }
    }.padding(horizontal = Space.m), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = ink)
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1)
        if (trailing != null) Icon(trailing, null, Modifier.size(18.dp), tint = ink)
    }
}
