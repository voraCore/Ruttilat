package com.ruttilat.studio.ui.mushaf

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import com.ruttilat.studio.data.mushaf.WarshInk
import com.ruttilat.studio.data.mushaf.WarshMushaf
import kotlin.math.roundToInt

internal const val WORD_SPACE = .26f

/** Words gathered into lines no wider than [width]. A word is never parted. */
internal fun WarshInk.lines(text: String, size: Float, width: Float): List<List<String>> = buildList {
    var line = mutableListOf<String>()
    var used = 0f
    text.split(' ').forEach { word ->
        val own = width(word) * size
        if (line.isNotEmpty() && used + WORD_SPACE * size + own > width) { add(line); line = mutableListOf(); used = 0f }
        used += own + if (line.isEmpty()) 0f else WORD_SPACE * size
        line += word
    }
    if (line.isNotEmpty()) add(line)
}

@Composable
internal fun rememberWarshInk(): WarshInk? {
    val context = LocalContext.current
    return produceState<WarshInk?>(null) { value = WarshMushaf.ready(context).ink }.value
}

/** Text of Warsh in its own font, the only way it is ever shown. */
@Composable
internal fun WarshText(text: String, size: TextUnit, lineHeight: TextUnit, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, centered: Boolean = false, maxLines: Int = Int.MAX_VALUE) {
    // Text that is not from this Mushaf has no letters here, and no other font may stand in for them.
    val ink = rememberWarshInk()?.takeIf { remember(it, text) { it.knows(text) } }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    class Lines(var value: List<List<String>> = emptyList())
    val placed = remember { Lines() }
    Layout({}, modifier.semantics { this.text = AnnotatedString(text) }.drawBehind {
        val drawn = ink ?: return@drawBehind
        paint.color = color.toArgb()
        val em = size.toPx()
        val pitch = lineHeight.toPx()
        drawIntoCanvas { canvas -> placed.value.forEachIndexed { row, words ->
            val widths = words.map { drawn.width(it) * em }
            val total = widths.sum() + WORD_SPACE * em * (words.size - 1)
            var right = if (centered) (this.size.width + total) / 2 else this.size.width
            words.forEachIndexed { at, word ->
                drawn.draw(canvas.nativeCanvas, word, em, right - widths[at], row * pitch + pitch / 2 + em * .24f, paint)
                right -= widths[at] + WORD_SPACE * em
            }
        } }
    }) { _, constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else Constraints.Infinity.coerceAtMost(4_000)
        placed.value = ink?.lines(text, size.toPx(), width.toFloat())?.take(maxLines).orEmpty()
        layout(width, (placed.value.size.coerceAtLeast(1) * lineHeight.toPx()).roundToInt()) { }
    }
}
