package com.ruttilat.studio.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.ruttilat.studio.data.Ground
import com.ruttilat.studio.data.LabelFonts
import com.ruttilat.studio.data.LayerWords
import com.ruttilat.studio.data.StudioMedia
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** A picture of a layer with the size it has in a scene whose shorter side is [LayerText.SHORT] points. */
internal class LayerPicture(val bitmap: Bitmap, val wide: Int, val tall: Int)

/** Draws what a person writes over the video: a title, or the name of their page. It is a picture like any other layer, made again when it changes. */
internal object LayerText {
    const val SHORT = 1080
    /** The height of the letters at the size a layer is added with, where the shorter side is 360. */
    const val SIZE = 19f

    /** As sharp as the scene needs it, also when it was made larger, and never drawn again for every step of a pinch. */
    fun sharpness(media: StudioMedia): Float = (ceil(maxOf(media.scale, media.keys.maxOfOrNull { it.scale } ?: 0f) * 2) / 2).coerceIn(1f, 3f)

    fun picture(context: Context, words: LayerWords, width: Int, height: Int, sharpness: Float = 1f): LayerPicture {
        val short = minOf(width, height) * sharpness
        val shape = words.shape
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = words.color.toInt(); textSize = SIZE * short / 360f; typeface = LabelFonts.typeface(context, shape.font) }.shapedAs(shape)
        val room = (width * sharpness * .88f).toInt().coerceAtLeast(1)
        val layout = SceneRenderer.textLayout(shapedText(context, words.text, shape, paint), paint, room, TextDirectionHeuristics.FIRSTSTRONG_RTL, shape.lines)
        val unit = short / 360f
        val edges = words.edges
        // What reaches out from the letters needs room in the picture, and so does a ground of its own.
        val around = edges.strokeWidth * unit + if (edges.shadowRadius > 0f) (edges.shadowRadius * 2 + edges.shadowSpread + maxOf(abs(edges.shadowDx), abs(edges.shadowDy))) * unit else 0f
        val ground = if (edges.ground.seen) (if (edges.ground.kind == Ground.SHADE) 60f else 26f) * edges.ground.room.coerceAtLeast(1f) * unit else 0f
        val side = maxOf(if (words.backed) paint.textSize * .7f else paint.textSize * (.15f + shape.weight * .07f + abs(shape.slant) * .5f), around, ground)
        val edge = maxOf(if (words.backed) paint.textSize * .3f else 0f, around, ground)
        val line = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
        val wide = line + side * 2
        val tall = layout.height + edge * 2
        val turn = Math.toRadians(shape.turn.toDouble())
        val bitmap = createBitmap(ceil(wide * abs(cos(turn)) + tall * abs(sin(turn))).toInt().coerceAtLeast(1), ceil(wide * abs(sin(turn)) + tall * abs(cos(turn))).toInt().coerceAtLeast(1))
        Canvas(bitmap).apply { turned(shape.turn, bitmap.width / 2f, bitmap.height / 2f) { withTranslation((bitmap.width - wide) / 2f, (bitmap.height - tall) / 2f) {
            val saved = if (shape.strength < 1f) saveLayerAlpha(null, (shape.strength * 255).roundToInt()) else save()
            if (words.backed) drawRoundRect(0f, 0f, wide, tall, paint.textSize * .5f, paint.textSize * .5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x8C000000.toInt() })
            withTranslation(wide / 2f - room / 2f, edge) {
                if (edges.ground.seen) drawGround(this, edges.ground, linesOf(layout), unit, room.toFloat(), 1f)
                drawEdged(this, layout, edges, unit, shape.thicker(paint.textSize))
            }
            restoreToCount(saved)
        } } }
        return LayerPicture(bitmap, (bitmap.width * SHORT / short).toInt().coerceAtLeast(1), (bitmap.height * SHORT / short).toInt().coerceAtLeast(1))
    }
}
