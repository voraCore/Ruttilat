package com.ruttilat.studio.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What will stand on a page that has nothing yet: the Mushaf's leaves, a pile of covers, a ribbon between pages, or the ring of a khatma. */
enum class EmptyScene { LEAVES, COVERS, RIBBON, RING }

/** A page before its first content. It draws what belongs there, says it in one line, and offers the ways to begin as they are. */
@Composable
fun EmptyPage(scene: EmptyScene, title: String, detail: String, modifier: Modifier = Modifier, margin: Dp = Space.l, actions: @Composable ColumnScope.() -> Unit = {}) {
    val words: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = Muted)
        }
    }
    if (shortWindow()) Row(modifier.fillMaxWidth().padding(horizontal = margin, vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.m)) { EmptyPicture(scene, Modifier.fillMaxWidth().height(170.dp)); words() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    } else Column(modifier.fillMaxWidth().padding(horizontal = margin, vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        EmptyPicture(scene, Modifier.fillMaxWidth().height(188.dp))
        words()
        Column(Modifier.padding(top = Space.xs), verticalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    }
}

/** One way to begin, with what it brings written under it. It is a row of a [RowGroup]. */
@Composable
fun StartingPoint(icon: ImageVector, title: String, detail: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    RuttilatRow(title, modifier, detail, leading = { IconSeat(icon) }, trailing = { ForwardMark() }, onClick = onClick)

@Composable
private fun EmptyPicture(scene: EmptyScene, modifier: Modifier) {
    val reduced = LocalReducedMotion.current
    val drawn = remember(scene) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(scene, reduced) { if (reduced) drawn.snapTo(1f) else drawn.animateTo(1f, tween(1_100, easing = RuttilatMotion.Emphasized)) }
    val colors = palette
    val primary = MaterialTheme.colorScheme.primary
    val second = MaterialTheme.colorScheme.primaryContainer
    Box(modifier.clip(MaterialTheme.shapes.large).background(colors.hero)) {
        Lattice(Modifier.matchParentSize(), moving = false)
        Canvas(Modifier.fillMaxSize()) {
            val open = drawn.value
            when (scene) {
                EmptyScene.LEAVES -> leaves(colors, primary, open, ribbon = false)
                EmptyScene.RIBBON -> leaves(colors, primary, 1f, ribbon = true, fall = open)
                EmptyScene.COVERS -> covers(colors, second, open)
                EmptyScene.RING -> ring(colors, open)
            }
        }
    }
}

/** The Mushaf opening from its spine. One word of the page is already gold, as it is while a reader recites. */
private fun DrawScope.leaves(colors: RuttilatPalette, primary: Color, open: Float, ribbon: Boolean, fall: Float = 0f) {
    val tall = size.height * .8f
    val wide = (tall * .7f).coerceAtMost(size.width * .4f) * (.25f + .75f * open)
    val top = (size.height - tall) / 2 + 6.dp.toPx()
    val lean = 9.dp.toPx() * (1.6f - open * .6f)
    for (side in listOf(1f, -1f)) {
        fun x(part: Float) = center.x + side * wide * part
        fun rise(part: Float) = lean * (1f - part)
        val leaf = Path().apply {
            moveTo(x(0f), top + rise(0f))
            quadraticTo(x(.45f), top - lean * .55f, x(1f), top)
            lineTo(x(1f), top + tall - lean)
            quadraticTo(x(.45f), top + tall - lean * 1.6f, x(0f), top + tall)
            close()
        }
        drawPath(leaf, colors.paper)
        drawPath(leaf, Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .16f), Color.Transparent), startX = x(0f), endX = x(.34f)))
        drawPath(leaf, colors.heroGold.copy(alpha = .75f), style = Stroke(1.2.dp.toPx()))
        val rows = 7
        repeat(rows) { row ->
            val y = top + tall * (.17f + row * .1f)
            val from = .14f
            val to = if (row == rows - 1) .56f else .88f
            // Both leaves are read from the right.
            val start = if (side > 0) to else from
            val end = if (side > 0) from else to
            fun at(part: Float) = Offset(x(part), y + rise(part) - lean * .9f * part * (1 - part) * 2)
            drawLine(colors.paperInk.copy(alpha = .3f), at(start), at(end), 3.dp.toPx(), StrokeCap.Round)
            if (!ribbon && side > 0 && row == 2) drawLine(colors.gold, at(start - (start - end) * .28f), at(start - (start - end) * .52f), 3.6.dp.toPx(), StrokeCap.Round)
        }
    }
    drawLine(primary.copy(alpha = .35f), Offset(center.x, top + lean), Offset(center.x, top + tall), 1.4.dp.toPx())
    if (ribbon) {
        val half = 7.dp.toPx()
        val x = center.x + wide * .52f
        val length = tall * .62f * fall
        val band = Path().apply {
            moveTo(x - half, top - 5.dp.toPx()); lineTo(x + half, top - 5.dp.toPx()); lineTo(x + half, top + length)
            lineTo(x, top + length - 9.dp.toPx()); lineTo(x - half, top + length); close()
        }
        drawPath(band, colors.heroGold)
    }
}

/** Covers of recitations, spread from one pile. */
private fun DrawScope.covers(colors: RuttilatPalette, second: Color, open: Float) {
    val side = size.height * .54f
    val corner = CornerRadius(14.dp.toPx())
    for (place in listOf(-2, 2, -1, 1, 0)) {
        val away = kotlin.math.abs(place)
        val scale = 1f - away * .13f
        val part = side * scale
        translate(center.x + place * side * .6f * open - part / 2, center.y - part / 2 + away * 5.dp.toPx()) {
            rotate(place * 5f * open, Offset(part / 2, part / 2)) {
                val fill = when (place) { 0 -> colors.heroGold; -1, 2 -> second; else -> colors.paper }
                val ink = when (place) { 0 -> Color(0xFF2A1D04); -1, 2 -> colors.onHero.takeIf { colors.dark } ?: colors.heroBottom; else -> colors.gold }
                drawRoundRect(Color.Black.copy(alpha = .22f), Offset(0f, 4.dp.toPx()), Size(part, part), corner)
                drawRoundRect(fill, Offset.Zero, Size(part, part), corner)
                val middle = Offset(part / 2, part / 2)
                drawPath(khatimPath(middle, part * .33f), ink.copy(alpha = .5f), style = Stroke(1.4.dp.toPx()))
                if (place == 0) listOf(.5f, 1f, .7f).forEachIndexed { index, tall ->
                    val x = middle.x + (index - 1) * part * .1f
                    val reach = part * .13f * tall * (.4f + .6f * open)
                    drawLine(ink, Offset(x, middle.y - reach), Offset(x, middle.y + reach), 4.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

/** Thirty marks for thirty juz, with the first already lit. */
private fun DrawScope.ring(colors: RuttilatPalette, open: Float) {
    val radius = size.height * .38f
    repeat(30) { juz ->
        if (juz > 30 * open) return@repeat
        val angle = (-PI / 2 - juz * 2 * PI / 30).toFloat()
        val lit = juz == 0
        val inner = radius * if (lit) .7f else .8f
        drawLine(if (lit) colors.heroGold else colors.onHero.copy(alpha = .42f), Offset(center.x + inner * cos(angle), center.y + inner * sin(angle)),
            Offset(center.x + radius * cos(angle), center.y + radius * sin(angle)), (if (lit) 4.5.dp else 3.dp).toPx(), StrokeCap.Round)
    }
    drawPath(khatimPath(center, radius * .42f, turn = (1f - open) * .6f), colors.heroGold.copy(alpha = open), style = Stroke(1.6.dp.toPx()))
}
