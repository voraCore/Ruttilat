package com.ruttilat.studio.studio

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.StaticLayout
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.ruttilat.studio.data.Ground
import com.ruttilat.studio.data.LetterEdges
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The soft shape of some letters: their shadow, or an outline without an edge. It is blurred once and then only laid down, in any colour and as
 * strongly as asked. Letters that touch each other stay one shape, and the film, the preview and every version of Android show the same.
 */
internal class LetterShade private constructor(private val mask: Bitmap, private val left: Float, private val top: Float) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** [strength] lays it down again, the last time as strongly as what is left of it. */
    fun lay(canvas: Canvas, color: Int, strength: Float = 1f, dx: Float = 0f, dy: Float = 0f) {
        var left = strength
        while (left > .02f) {
            paint.color = ColorUtils.setAlphaComponent(color, ((color ushr 24) * left.coerceAtMost(1f)).roundToInt())
            canvas.drawBitmap(mask, this.left + dx, top + dy, paint)
            left -= 1f
        }
    }

    companion object {
        /** [draw] writes the letters, which stand in [box] and reach over it by [reach] at most. */
        fun of(box: RectF, reach: Float, radius: Float, draw: (Canvas) -> Unit): LetterShade? {
            if (box.isEmpty) return null
            val x = floor(box.left - reach)
            val y = floor(box.top - reach)
            val letters = createBitmap(ceil(box.right + reach - x).toInt().coerceAtLeast(1), ceil(box.bottom + reach - y).toInt().coerceAtLeast(1))
            try {
                Canvas(letters).withTranslation(-x, -y) { draw(this) }
                val moved = IntArray(2)
                val mask = letters.extractAlpha(Paint().apply { if (radius > 0f) maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL) }, moved)
                // It has the size of the scene already, whatever the density of the screen it is shown on.
                mask.density = Bitmap.DENSITY_NONE
                return LetterShade(mask, x + moved[0], y + moved[1])
            } finally { letters.recycle() }
        }
    }
}

/** The radius that takes the edge from an outline. */
internal fun softness(edges: LetterEdges, unit: Float): Float = (edges.strokeSoftness * edges.strokeWidth * .8f * unit).coerceAtLeast(.5f)

/** Where the lines of a text stand in it, each as wide as what is written in it. */
internal fun linesOf(layout: StaticLayout): List<RectF> = (0 until layout.lineCount).map { line ->
    val top = layout.getLineTop(line).toFloat()
    // The space that parts a line from the next belongs to neither.
    val bottom = layout.getLineBottom(line).toFloat().let { if (line < layout.lineCount - 1) top + (it - top) / layout.spacingMultiplier.coerceAtLeast(1f) else it }
    RectF(minOf(layout.getLineLeft(line), layout.getLineRight(line)), top, maxOf(layout.getLineLeft(line), layout.getLineRight(line)), bottom)
}

/** The shape under a whole text: its shadow, or its outline without an edge. */
internal fun shadeOf(layout: StaticLayout, edges: LetterEdges, unit: Float, soft: Boolean, thicker: Float = 0f): LetterShade? {
    val thick = (if (soft) edges.strokeWidth else edges.strokeWidth + edges.shadowSpread * 2) * unit + thicker
    val paint = layout.paint
    val box = linesOf(layout).let { lines -> RectF(lines.first()).apply { lines.forEach(::union) } }
    return LetterShade.of(box, thick + paint.textSize * .4f, if (soft) softness(edges, unit) else edges.shadowRadius * unit) { canvas ->
        val tint = paint.color
        paint.color = Color.BLACK; paint.maskFilter = null
        paint.fillAs(thick)
        layout.draw(canvas)
        paint.color = tint; paint.style = Paint.Style.FILL
    }
}

/** From the lowest to the highest: the shadow, the outline and the letters. */
internal fun drawEdged(canvas: Canvas, layout: StaticLayout, edges: LetterEdges, unit: Float, thicker: Float = 0f, shade: (soft: Boolean) -> LetterShade? = { shadeOf(layout, edges, unit, it, thicker) }) {
    drawAround(canvas, layout, edges, unit, thicker, shade)
    drawLetters(canvas, layout, thicker)
}

internal fun drawAround(canvas: Canvas, layout: StaticLayout, edges: LetterEdges, unit: Float, thicker: Float, shade: (soft: Boolean) -> LetterShade?) {
    val paint = layout.paint
    if (edges.shadowRadius > 0f) shade(false)?.lay(canvas, edges.shadowColor.toInt(), edges.shadowStrength, edges.shadowDx * unit, edges.shadowDy * unit)
    if (edges.strokeWidth > 0f && edges.strokeSoftness > 0f) shade(true)?.lay(canvas, edges.strokeColor.toInt(), 1f + edges.strokeSoftness / 2)
    else if (edges.strokeWidth > 0f) {
        val tint = paint.color
        paint.color = edges.strokeColor.toInt(); paint.style = Paint.Style.STROKE; paint.strokeWidth = edges.strokeWidth * unit + thicker; paint.strokeJoin = Paint.Join.ROUND
        layout.draw(canvas)
        paint.color = tint; paint.style = Paint.Style.FILL
    }
}

internal fun drawLetters(canvas: Canvas, layout: StaticLayout, thicker: Float) {
    val paint = layout.paint
    paint.fillAs(thicker)
    layout.draw(canvas)
    paint.style = Paint.Style.FILL
}

/** Boxes without an edge. They are made at a quarter of their size, which nobody can tell once they are blurred, and serve as long as the size stays. */
private object SoftBoxes {
    class Box(val mask: Bitmap, val spill: Float) {
        fun lay(canvas: Canvas, box: RectF, paint: Paint) = canvas.drawBitmap(mask, null, RectF(box).apply { inset(-spill, -spill) }, paint.apply { isFilterBitmap = true })
    }
    private const val PART = .25f
    private val made = object : LinkedHashMap<List<Int>, Box>(16, .75f, true) { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<Int>, Box>) = size > 24 }

    @Synchronized fun of(width: Float, height: Float, corner: Float, radius: Float): Box = made.getOrPut(listOf(width, height, corner, radius).map { it.roundToInt() }) {
        val spill = radius * 2
        val mask = createBitmap(ceil((width + spill * 2) * PART).toInt().coerceAtLeast(1), ceil((height + spill * 2) * PART).toInt().coerceAtLeast(1), Bitmap.Config.ALPHA_8)
        Canvas(mask).drawRoundRect(spill * PART, spill * PART, (spill + width) * PART, (spill + height) * PART, corner * PART, corner * PART,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(radius * PART, BlurMaskFilter.Blur.NORMAL) })
        Box(mask.apply { density = Bitmap.DENSITY_NONE }, spill)
    }
}

/**
 * Lays [ground] behind [lines]. Between [above] and [below] nothing else is written, so it ends there. [unit] is a point of the scene, and
 * [width] how wide the scene is.
 */
internal fun drawGround(canvas: Canvas, ground: Ground, lines: List<RectF>, unit: Float, width: Float, alpha: Float, above: Float = Float.NEGATIVE_INFINITY, below: Float = Float.POSITIVE_INFINITY) {
    if (lines.isEmpty() || alpha <= 0f) return
    val aside = 14f * unit * ground.room
    val over = 7f * unit * ground.room
    val whole = RectF(lines.first()).apply { lines.forEach(::union) }
    fun RectF.roomy() = apply { left -= aside; right += aside; top = maxOf(top - over, above); bottom = minOf(bottom + over, below) }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.setAlphaComponent(ground.color.toInt(), (ground.strength * alpha * 255).roundToInt().coerceIn(0, 255)) }
    when (ground.kind) {
        Ground.PANEL -> whole.roomy().let { box -> (ground.round * minOf(box.height() / 2, 34f * unit)).let { canvas.drawRoundRect(box, it, it, paint) } }
        Ground.LINES -> lines.forEachIndexed { index, line ->
            // Strips never lie over each other: where two meet they share the space between their lines.
            val box = RectF(line).roomy()
            lines.getOrNull(index - 1)?.let { box.top = maxOf(box.top, (it.bottom + line.top) / 2 + unit) }
            lines.getOrNull(index + 1)?.let { box.bottom = minOf(box.bottom, (line.bottom + it.top) / 2 - unit) }
            (ground.round * box.height() / 2).let { canvas.drawRoundRect(box, it, it, paint) }
        }
        Ground.BAND -> whole.roomy().let { box ->
            // The rounder it is, the softer it ends above and below.
            val soft = ground.round * .5f
            if (soft > .01f) paint.shader = LinearGradient(0f, box.top, 0f, box.bottom, intArrayOf(ColorUtils.setAlphaComponent(paint.color, 0), paint.color, paint.color, ColorUtils.setAlphaComponent(paint.color, 0)), floatArrayOf(0f, soft, 1 - soft, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(-width, box.top, width * 2, box.bottom, paint)
        }
        Ground.SHADE -> {
            val radius = (10f + 14f * ground.room) * unit
            val box = whole.apply { inset(-aside * .7f, -over * .7f) }
            SoftBoxes.of(box.width(), box.height(), (minOf(box.height(), box.width()) / 2).coerceAtMost(40f * unit), radius).lay(canvas, box, paint)
        }
    }
}
