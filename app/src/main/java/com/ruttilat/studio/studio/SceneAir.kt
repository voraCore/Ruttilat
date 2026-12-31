package com.ruttilat.studio.studio

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.say
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * What lives between the background and the text, over a drawn scene, a colour, a picture or a video. It is drawn from the clock alone, so
 * the preview and the film show the same moment alike.
 */
enum class SceneAir(val id: String, @StringRes private val labelId: Int) {
    MOTES("motes", R.string.air_motes),
    RAYS("rays", R.string.air_rays),
    MIST("mist", R.string.air_mist),
    RAIN("rain", R.string.air_rain),
    EDGES("edges", R.string.air_edges);

    val label: String get() = say(labelId)
    val still: Boolean get() = this == EDGES

    fun draw(canvas: Canvas, width: Int, height: Int, timeMs: Long) {
        val w = width.toFloat()
        val h = height.toFloat()
        val short = minOf(w, h)
        val t = timeMs / 1000f
        val random = Random(ordinal * 53 + 11)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        when (this) {
            MOTES -> repeat(52) {
                val rise = .014f + random.nextFloat() * .034f
                val y = 1.05f - (random.nextFloat() + t * rise) % 1.1f
                val x = random.nextFloat() + .03f * sin(t * (.2f + random.nextFloat() * .4f) + random.nextFloat() * 6.3f)
                val near = random.nextFloat()
                val size = short * (.0016f + near * near * .0066f)
                val beat = .55f + .45f * sin(t * (.5f + random.nextFloat()) + random.nextFloat() * 6.3f)
                val strength = sin(y.coerceIn(0f, 1f) * PI.toFloat()) * beat * (.35f + .5f * (1 - near))
                Backdrop.glow(canvas, x * w, y * h, size * 4.5f, GOLDEN, strength * .4f)
                paint.color = tint(PALE, strength)
                canvas.drawCircle(x * w, y * h, size, paint)
            }
            RAYS -> {
                // Light through a high window: a few beams from one corner, each breathing by itself.
                val fromX = w * .9f
                val fromY = -h * .08f
                val reach = hypot(w, h) * 1.05f
                repeat(7) { index ->
                    val angle = (97f + index * 9.5f + random.nextFloat() * 5f + 1.6f * sin(t * .22f + index)) * PI.toFloat() / 180
                    val half = (1.6f + random.nextFloat() * 2.6f) * PI.toFloat() / 180
                    val strength = (.09f + random.nextFloat() * .12f) * (.62f + .38f * sin(t * (.25f + random.nextFloat() * .35f) + random.nextFloat() * 6.3f))
                    val beam = Path().apply {
                        moveTo(fromX, fromY)
                        lineTo(fromX + reach * cos(angle - half), fromY + reach * sin(angle - half))
                        lineTo(fromX + reach * cos(angle + half), fromY + reach * sin(angle + half))
                        close()
                    }
                    paint.shader = LinearGradient(fromX, fromY, fromX + reach * .86f * cos(angle), fromY + reach * .86f * sin(angle), intArrayOf(tint(PALE, strength), tint(GOLDEN, strength * .6f), tint(GOLDEN, 0f)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
                    canvas.drawPath(beam, paint)
                }
                Backdrop.glow(canvas, fromX, 0f, short * .62f, GOLDEN, .2f)
            }
            MIST -> repeat(7) {
                val speed = .01f + random.nextFloat() * .014f
                val x = (random.nextFloat() * 1.7f + t * speed) % 1.7f - .35f
                Backdrop.glow(canvas, x * w, h * (.12f + random.nextFloat() * .8f), short * (.42f + random.nextFloat() * .42f), 0xFFE9F1F0, .13f)
            }
            RAIN -> {
                paint.strokeCap = Paint.Cap.ROUND
                repeat(96) {
                    val near = random.nextFloat()
                    val fall = .5f + near * .6f
                    val y = (random.nextFloat() + t * fall) % 1.15f - .1f
                    val x = random.nextFloat() * 1.1f - .05f - y * .035f
                    val long = h * (.022f + near * .034f)
                    paint.strokeWidth = short * (.001f + near * .0016f)
                    paint.color = tint(0xFFD5E6EC, .1f + near * .22f)
                    canvas.drawLine(x * w, y * h, x * w - long * .035f, y * h + long, paint)
                }
            }
            EDGES -> {
                paint.shader = RadialGradient(w / 2, h / 2, hypot(w, h) / 2, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(205, 0, 0, 0)), floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
        }
    }

    companion object {
        private const val GOLDEN = 0xFFF0CD86
        private const val PALE = 0xFFFFF3D6
        private fun tint(color: Long, alpha: Float) = ColorUtils.setAlphaComponent(color.toInt(), (alpha.coerceIn(0f, 1f) * 255).roundToInt())
        fun of(project: StudioProject): SceneAir? = entries.firstOrNull { it.id == project.backgroundSettings.air }
    }
}
