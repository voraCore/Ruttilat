package com.ruttilat.studio.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.ui.listening.action
import com.ruttilat.studio.ui.listening.text

/** One title bar for every level below a tab. Tab roots use [ScreenTitle]. */
@Composable
fun RuttilatTopBar(title: String, onBack: (() -> Unit)? = null, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back)) }
        else Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f).padding(horizontal = Space.xs, vertical = Space.xs)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.titleLarge.whole(),
                modifier = Modifier.semantics { heading() })
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** Large quiet title on a tab root: the content starts right below it, on the same paper. */
@Composable
fun ScreenTitle(title: String, modifier: Modifier = Modifier, supporting: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val short = shortWindow()
    Row(modifier.fillMaxWidth().padding(start = Space.l, end = Space.s, top = if (short) 0.dp else Space.s, bottom = if (short) 0.dp else Space.xs), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = if (short) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        actions()
    }
}

@Composable
fun GroupLabel(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = Space.l, end = Space.s, top = Space.l, bottom = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (action != null) TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) { Text(action) }
    }
}

/** A pressable plate, told from the page by its ground alone. Callers choose it only when its content acts as one unit; rows stand in a [RowGroup]. */
@Composable
fun Plate(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    shape: Shape = MaterialTheme.shapes.medium,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    padding: PaddingValues = PaddingValues(Space.l),
    content: @Composable ColumnScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val base = if (onClick != null) modifier.pressScale(source) else modifier
    Column(base.clip(shape).background(color)
        .then(if (onClick != null) Modifier.clickable(source, androidx.compose.material3.ripple(), onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
        .padding(padding), content = content)
}

/** The shared list row: leading mark, two lines, one trailing slot. */
@Composable
fun RuttilatRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth().partedInGroup()
        .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 64.dp).padding(horizontal = Space.l, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l)) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) Ink else Muted, maxLines = 3, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.titleMedium.whole())
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        trailing?.invoke()
    }
}

@Composable
fun IconSeat(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 44.dp, tint: Color = MaterialTheme.colorScheme.primary,
    container: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .7f)) {
    Box(modifier.size(size).background(container, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * .5f))
    }
}

@Composable
fun ForwardMark() { Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp), tint = Muted) }

@Composable
fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, subtitle: String? = null,
    icon: ImageVector? = null, enabled: Boolean = true) {
    Row(modifier.fillMaxWidth().partedInGroup().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 60.dp).padding(horizontal = Space.l, vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.l)) {
        if (icon != null) IconSeat(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) Ink else Muted)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, numeric: Boolean = false, opened: Boolean = false, onDone: () -> Unit = {}) {
    // A field that a button just opened is ready for typing; one that is always there waits to be touched.
    val focus = remember { FocusRequester() }
    if (opened) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    TextField(value, onChange, modifier.focusRequester(focus).fillMaxWidth(), singleLine = true, shape = MaterialTheme.shapes.small,
        placeholder = { Text(hint, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.bodyLarge.whole()) },
        leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Muted) },
        trailingIcon = { AnimatedVisibility(value.isNotEmpty()) { IconButton(onClick = { onChange("") }) { Icon(Icons.Outlined.Clear, say(R.string.clear_search)) } } },
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onDone() }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent))
}

/** Emptiness, failure and waiting share a layout but name their own cause and next step. */
@Composable
fun StateNotice(title: String, modifier: Modifier = Modifier, detail: String? = null, icon: ImageVector? = null,
    busy: Boolean = false, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.m).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .padding(Space.l).semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        // A gold edge marks what the page has to say, at the side reading begins from.
        if (busy) CircularProgressIndicator(Modifier.padding(top = 2.dp).size(22.dp), strokeWidth = 2.5.dp)
        else if (icon != null) Icon(icon, null, Modifier.padding(top = 1.dp).size(24.dp), tint = Gold)
        else Box(Modifier.padding(top = 5.dp).size(width = 4.dp, height = 16.dp).background(Gold, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = Muted)
            if (action != null) FilledTonalButton(onAction, Modifier.padding(top = Space.s).heightIn(min = 48.dp)) { Text(action) }
        }
    }
}

@Composable
fun WorkingLine(text: String, modifier: Modifier = Modifier, progress: Float? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = Space.l, vertical = Space.s).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        Text(text, style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuttilatSheet(onDismiss: () -> Unit, modifier: Modifier = Modifier, title: String? = null, scrolls: Boolean = false,
    /** A long list is moved up and down all the time, so its sheet does not follow the finger away. It is left by its button or by going back. */
    stays: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = modifier, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = !stays, properties = remember(stays) { ModalBottomSheetProperties(shouldDismissOnBackPress = true, shouldDismissOnClickOutside = !stays) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = Ink,
        // The library's own handle explains itself in the device's language, in a bubble over the title.
        dragHandle = null) {
        // First to be focused, so that a search field below it does not raise the keyboard before it is asked to.
        Box(Modifier.align(Alignment.CenterHorizontally).clearAndSetSemantics {}.focusable().padding(vertical = 14.dp).size(width = 36.dp, height = 4.dp).background(if (stays) Color.Transparent else MaterialTheme.colorScheme.outlineVariant, CircleShape))
        if (stays) Row(Modifier.fillMaxWidth().padding(start = Space.l, end = Space.xs).padding(bottom = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Text(title.orEmpty(), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            IconButton(onDismiss, Modifier.testTag("sheet-close")) { Icon(Icons.Outlined.Close, say(R.string.close)) }
        }
        else if (title != null) Text(title, Modifier.padding(horizontal = Space.l).padding(bottom = Space.s).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        // Large type or a short window can make any sheet taller than the screen; what it asks for must stay reachable.
        OutsideGroups { if (scrolls) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), content = content) else content() }
    }
}

@Composable
fun MetaChip(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    container: Color = MaterialTheme.colorScheme.secondaryContainer) {
    Surface(modifier, shape = MaterialTheme.shapes.extraSmall, color = container, contentColor = color, border = BorderStroke(0.dp, Color.Transparent)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(13.dp))
            Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
