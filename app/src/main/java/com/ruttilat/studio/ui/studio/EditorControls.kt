package com.ruttilat.studio.ui.studio

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.Line
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.data.numeral
import kotlin.math.roundToInt

/** Properties of one tool. Only one is open, so its control always fits under the unchanged picture. */
@Composable
internal fun PropertyTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).selectableGroup().testTag("editor-properties"), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            val line by animateDpAsState(if (active) 20.dp else 0.dp, label = "property")
            Column(Modifier.clip(MaterialTheme.shapes.extraSmall).selectable(active, role = Role.Tab) { onSelect(index) }.heightIn(min = 48.dp).padding(horizontal = 12.dp).testTag("property-$index"),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (active) Accent else Muted)
                Box(Modifier.padding(top = 3.dp).size(line, 3.dp).background(Accent, CircleShape))
            }
        }
    }
}

/** The picture follows the thumb; the project history receives one step when the finger leaves. */
@Composable
internal fun LiveSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, tag: String, step: Float = 1f, enabled: Boolean = true,
    onDone: () -> Unit, onLive: (Float) -> Unit) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val shown = dragged ?: value
    fun snap(raw: Float) = ((raw / step).roundToInt() * step).coerceIn(range)
    fun nudge(direction: Int) { onLive(snap(value + step * direction)); onDone() }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text("${amount(shown)}$unit", style = MaterialTheme.typography.labelLarge, color = Accent, modifier = Modifier.testTag("$tag-value"))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nudge(-1) }, Modifier.testTag("$tag-less"), enabled && value > range.start) { Icon(Icons.Outlined.Remove, say(R.string.decrease, label)) }
            Slider(shown.coerceIn(range), { dragged = snap(it); onLive(snap(it)) }, Modifier.weight(1f).testTag(tag).semantics { contentDescription = label }, enabled, valueRange = range,
                onValueChangeFinished = { dragged = null; onDone() })
            IconButton({ nudge(1) }, Modifier.testTag("$tag-more"), enabled && value < range.endInclusive) { Icon(Icons.Outlined.Add, say(R.string.increase, label)) }
        }
    }
}

/** For values that move the sound: the draft stays here until the finger leaves. */
@Composable
internal fun SettledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, unit: String, tag: String, step: Float = 1f, onSet: (Float) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value) }
    LiveSlider(label, draft, range, unit, tag, step, onDone = { if (draft != value) onSet(draft) }) { draft = it }
}

internal fun amount(value: Float): String {
    val tenths = (value * 10).roundToInt()
    val whole = numeral(tenths / 10).let { if (tenths < 0 && tenths > -10) "-$it" else it }
    return if (tenths % 10 == 0) whole else "$whole${say(R.string.decimal_separator)}${numeral(kotlin.math.abs(tenths % 10))}"
}

@Composable
internal fun EditorToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit, tag: String = label, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium, color = if (enabled) Ink else Muted)
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.testTag(tag).semantics { contentDescription = label })
    }
}

/** The same offer in the editor and in the defaults of new projects. */
internal val frameLineOptions get() = listOf(0 to say(R.string.automatic)) + (1..com.ruttilat.studio.data.MAX_FRAME_LINES).map { it to numeral(it) }

private val textColors get() = listOf(0xFFF8F3E8L to say(R.string.ivory), 0xFFFFFFFFL to say(R.string.white), 0xFFE7CC87L to say(R.string.gold), 0xFFBDE2B5L to say(R.string.light_green), 0xFFA5CDDCL to say(R.string.sky_blue), 0xFF000000L to say(R.string.black))

@Composable
internal fun ColorChoice(label: String, selected: Long, tag: String, presets: List<Pair<Long, String>> = textColors, others: Boolean = true, onSelect: (Long) -> Unit) {
    var custom by rememberSaveable { mutableStateOf(false) }
    Text(label, style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val all = if (!others || presets.any { it.first == selected }) presets else presets + (selected to say(R.string.current_colour))
        all.forEach { (color, name) ->
            val active = color == selected
            val fill = Color(color.toInt())
            Box(Modifier.size(48.dp).clip(CircleShape).selectable(active, role = Role.RadioButton) { onSelect(color) }.testTag("$tag-${color.toString(16)}")
                .semantics { contentDescription = name; stateDescription = if (active) say(R.string.selected_mark) else "" }.padding(3.dp).background(fill, CircleShape)
                .border(if (active) 3.dp else 1.dp, if (active) Accent else Line, CircleShape), contentAlignment = Alignment.Center) {
                if (active) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = if (fill.luminance() > .5f) Color.Black else Color.White)
            }
        }
        if (others) IconButton({ custom = true }, Modifier.testTag("$tag-custom").border(1.dp, Line, CircleShape)) { Icon(Icons.Outlined.Palette, say(R.string.another_colour)) }
    }
    if (custom) ColorSheet(label, selected, onSelect) { custom = false }
}

@Composable
private fun ColorSheet(title: String, initial: Long, onSelect: (Long) -> Unit, onDismiss: () -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toInt(), it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var saturation by remember { mutableFloatStateOf(hsv[1]) }
    var light by remember { mutableFloatStateOf(hsv[2]) }
    val color = Color.hsv(hue.coerceIn(0f, 360f), saturation, light)
    fun hex(value: Color) = String.format(java.util.Locale.ROOT, "%06X", value.toArgb() and 0xFFFFFF)
    var code by remember { mutableStateOf(hex(color)) }
    LaunchedEffect(color) { if (code.length != 6 || hex(color) != code) code = hex(color) }
    RuttilatSheet(onDismiss, title = title, scrolls = true) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().height(64.dp).background(color, MaterialTheme.shapes.small).border(1.dp, Line, MaterialTheme.shapes.small))
            Band(say(R.string.hue), hue / 360f, (0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }) { hue = it * 360f }
            Band(say(R.string.saturation), saturation, listOf(Color.hsv(hue.coerceIn(0f, 360f), 0f, light), Color.hsv(hue.coerceIn(0f, 360f), 1f, light))) { saturation = it }
            Band(say(R.string.lightness), light, listOf(Color.Black, Color.hsv(hue.coerceIn(0f, 360f), saturation, 1f))) { light = it }
            OutlinedTextField(code, { raw ->
                code = raw.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
                if (code.length == 6) FloatArray(3).also { android.graphics.Color.colorToHSV(0xFF000000.toInt() or code.toInt(16), it) }.let { hue = it[0]; saturation = it[1]; light = it[2] }
            }, Modifier.fillMaxWidth().testTag("color-code"), label = { Text(say(R.string.code)) }, prefix = { Text("#") }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
            Button({ onSelect(0xFF000000L or (color.toArgb().toLong() and 0xFFFFFF)); onDismiss() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("apply-color")) { Text(say(R.string.use_colour)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Band(label: String, value: Float, colors: List<Color>, onChange: (Float) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        // The gradient follows the thumb's direction in right-to-left layouts.
        Slider(value.coerceIn(0f, 1f), onChange, Modifier.semantics { contentDescription = label }, track = {
            Box(Modifier.fillMaxWidth().height(16.dp).clip(CircleShape).background(Brush.horizontalGradient(colors.reversed())).border(1.dp, Line, CircleShape))
        })
    }
}
