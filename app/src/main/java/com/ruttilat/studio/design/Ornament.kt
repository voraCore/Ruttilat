package com.ruttilat.studio.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.ui.listening.text
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Two overlaid squares: the eight-pointed khatim that ties badges, lattice and progress together. */
fun khatimPath(center: Offset, radius: Float, inner: Float = .765f, turn: Float = 0f): Path = Path().apply {
    for (i in 0 until 16) {
        val r = if (i % 2 == 0) radius else radius * inner
        val angle = (i * PI / 8 - PI / 2 + turn).toFloat()
        val x = center.x + r * cos(angle)
        val y = center.y + r * sin(angle)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** A star-and-cross field that settles into place once, then stays still so an idle screen draws nothing. */
@Composable
fun Lattice(modifier: Modifier = Modifier, color: Color = palette.heroOrnament, cell: Dp = 64.dp, moving: Boolean = true) {
    val animated = moving && !LocalReducedMotion.current
    val drift = remember { Animatable(if (animated) 0f else 1f) }
    LaunchedEffect(animated) { if (animated) drift.animateTo(1f, tween(5_200, easing = LinearOutSlowInEasing)) else drift.snapTo(1f) }
    Box(modifier.drawWithCache {
        val step = cell.toPx()
        val field = Path()
        val columns = (size.width / step).toInt() + 3
        val rows = (size.height / step).toInt() + 3
        for (row in -1 until rows) for (column in -1 until columns) {
            val center = Offset(column * step, row * step)
            field.addPath(khatimPath(center, step * .5f))
            field.addPath(khatimPath(center, step * .27f, turn = (PI / 8).toFloat()))
        }
        val line = Stroke(1.dp.toPx())
        onDrawBehind {
            val shift = drift.value * step * .8f
            translate(shift, shift * .5f) { drawPath(field, color, style = line) }
        }
    })
}

/** The deep emerald surface reserved for the one thing a screen wants done next. */
@Composable
fun HeroSurface(modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.large, content: @Composable BoxScope.() -> Unit) {
    val colors = palette
    Box(modifier.clip(shape).background(colors.hero)) {
        Lattice(Modifier.matchParentSize().graphicsLayer { alpha = .9f })
        Box(Modifier.matchParentSize().background(Brush.radialGradient(
            listOf(colors.gold.copy(alpha = if (colors.dark) .13f else .16f), Color.Transparent), Offset.Zero, 900f)))
        CompositionLocalProvider(LocalContentColor provides colors.onHero) { content() }
    }
}

@Composable
fun KhatimBadge(text: String, modifier: Modifier = Modifier, size: Dp = 44.dp, selected: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    val scheme = MaterialTheme.colorScheme
    val fill = if (selected) scheme.primary else scheme.primaryContainer
    val ink = if (selected) scheme.onPrimary else scheme.onPrimaryContainer
    Box(modifier.size(size).drawWithCache {
        val star = khatimPath(Offset(this.size.width / 2, this.size.height / 2), this.size.minDimension / 2, .82f)
        onDrawBehind { drawPath(star, fill) }
    }, contentAlignment = Alignment.Center) {
        if (icon != null) androidx.compose.material3.Icon(icon, null, Modifier.size(size * .46f), tint = ink)
        else Text(text, style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1)
    }
}

@Composable
fun ProgressRing(progress: Float, modifier: Modifier = Modifier, stroke: Dp = 8.dp,
    track: Color = palette.onHero.copy(alpha = .16f), color: Color = palette.heroGold, content: @Composable BoxScope.() -> Unit = {}) {
    val reduced = LocalReducedMotion.current
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(if (reduced) 0 else 900, easing = RuttilatMotion.Emphasized), label = "ring")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val width = stroke.toPx()
            val area = Size(size.width - width, size.height - width)
            val corner = Offset(width / 2, width / 2)
            drawArc(track, 0f, 360f, false, corner, area, style = Stroke(width))
            // Right-to-left reading: progress sweeps counter-clockwise from the top.
            if (shown > 0f) drawArc(color, -90f, -360f * shown, false, corner, area, style = Stroke(width, cap = StrokeCap.Round))
        }
        content()
    }
}

@Composable
fun Equalizer(playing: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, moving: Boolean = true) {
    val transition = if (playing && moving && !LocalReducedMotion.current) rememberInfiniteTransition(label = "equalizer") else null
    val levels = listOf(420, 560, 360).map { period ->
        transition?.animateFloat(.28f, 1f, infiniteRepeatable(tween(period), RepeatMode.Reverse), label = "bar")
    }
    Row(modifier.size(18.dp), horizontalArrangement = Arrangement.spacedBy(2.5.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.Bottom) {
        levels.forEach { level ->
            Box(Modifier.width(3.5.dp).fillMaxHeight().graphicsLayer {
                scaleY = level?.value ?: if (playing) .7f else .3f
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, 1f)
            }.clip(MaterialTheme.shapes.extraSmall).background(color))
        }
    }
}
