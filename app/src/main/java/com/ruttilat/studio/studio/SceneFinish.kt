package com.ruttilat.studio.studio

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbMatrix
import com.ruttilat.studio.data.BackgroundSettings
import com.ruttilat.studio.data.StudioProject
import kotlin.math.roundToInt
import kotlin.random.Random

/** The colours of a background as they were chosen, for whatever draws it: a picture, a drawn scene or a film. */
internal object SceneGrade {
    /** On a canvas what is added counts to 255. */
    fun matrix(b: BackgroundSettings): FloatArray = b.grade().also { for (row in 0..3) it[row * 5 + 4] *= 255f }
    fun filter(b: BackgroundSettings): ColorMatrixColorFilter? = if (b.graded) ColorMatrixColorFilter(ColorMatrix(matrix(b))) else null

    /** Draws a scene with the chosen colours. */
    inline fun draw(canvas: Canvas, b: BackgroundSettings, scene: () -> Unit) {
        val filter = filter(b)
        if (filter == null) { scene(); return }
        val saved = canvas.saveLayer(null, Paint().apply { colorFilter = filter })
        try { scene() } finally { canvas.restoreToCount(saved) }
    }

    /** The same for a film. Its columns stand where the rows are on a canvas, and what is added rides on its alpha, which is one. */
    @OptIn(UnstableApi::class)
    fun film(b: BackgroundSettings): RgbMatrix? {
        if (!b.graded) return null
        val m = b.grade()
        val columns = floatArrayOf(m[0], m[5], m[10], 0f, m[1], m[6], m[11], 0f, m[2], m[7], m[12], 0f, m[4], m[9], m[14], 1f)
        return RgbMatrix { _, _ -> columns }
    }
}

/** What lies over the finished background and under the letters: the darker edges and the grain. */
internal class SceneFinish private constructor(private val edges: Float, private val grain: Float) {
    private val paint = Paint(Paint.DITHER_FLAG)
    private var size = 0 to 0
    private val dust = Paint().apply { shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT); alpha = (grain * 120).roundToInt() }
    val still: Boolean get() = grain == 0f

    fun draw(canvas: Canvas, width: Int, height: Int, timeMs: Long) {
        if (edges > 0f) {
            if (size != width to height) {
                size = width to height
                paint.shader = RadialGradient(width / 2f, height / 2f, kotlin.math.hypot(width / 2f, height / 2f), intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb((edges * 235).roundToInt(), 0, 0, 0)), floatArrayOf(0f, .38f, 1f), Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
        if (grain > 0f) {
            // A film changes its grain with every picture; here a dozen times in a second is enough to live.
            val turn = Random(timeMs / 83)
            val scale = minOf(width, height) / 720f
            dust.shader.setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(turn.nextInt(TILE) * scale, turn.nextInt(TILE) * scale) })
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dust)
        }
    }

    companion object {
        private const val TILE = 256
        private val tile: Bitmap by lazy {
            val random = Random(7)
            createBitmap(TILE, TILE).apply { setPixels(IntArray(TILE * TILE) { val light = random.nextFloat(); val strong = random.nextFloat(); if (light > .5f) Color.argb((strong * strong * 150).toInt(), 255, 255, 255) else Color.argb((strong * strong * 190).toInt(), 0, 0, 0) }, 0, TILE, 0, 0, TILE, TILE) }
        }
        fun of(b: BackgroundSettings): SceneFinish? = if (b.edges > 0f || b.grain > 0f) SceneFinish(b.edges, b.grain) else null
        fun of(p: StudioProject): SceneFinish? = of(p.backgroundSettings)
    }
}
