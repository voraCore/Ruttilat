package com.ruttilat.studio.studio

import com.ruttilat.studio.data.CameraWay
import androidx.annotation.StringRes
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.say
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** A slow camera. [x] and [y] are fractions of the picture, and never uncover its edge. */
internal data class Camera(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f)

/**
 * Backgrounds Ruttilat draws itself: nothing to download, sharp at every size, and the same in the preview and in the film. The still
 * part is drawn once; [drawLight] adds what lives in it.
 */
enum class Backdrop(val id: String, @StringRes private val labelId: Int, val ink: Long, val accent: Long) {
    LATTICE("lattice", R.string.pattern, 0xFFF8F3E8, 0xFFE6C27D),
    NIGHT("night", R.string.night, 0xFFF4F6F2, 0xFF93DDBB),
    DAWN("dawn", R.string.dawn, 0xFFFFF6E9, 0xFFFFD48A),
    SEA("sea", R.string.scene_sea, 0xFFF1FAF7, 0xFF9BE8E0),
    DUNES("dunes", R.string.dunes, 0xFFFFF3E0, 0xFFFFCB7D),
    MIST("mist", R.string.clouds, 0xFFF6FAF8, 0xFFB9EBD5),
    GARDEN("garden", R.string.scene_garden, 0xFFFFFFFF, 0xFFE4F5B0),
    PAPER("paper", R.string.parchment, 0xFF1E2C27, 0xFF8A4B12);

    val label: String get() = say(labelId)

    fun picture(width: Int, height: Int): Bitmap = createBitmap(width, height).also { drawStill(Canvas(it), width, height) }

    fun drawStill(canvas: Canvas, width: Int, height: Int) {
        val w = width.toFloat()
        val h = height.toFloat()
        val short = minOf(w, h)
        when (this) {
            LATTICE -> {
                sky(canvas, w, h, 0f to 0xFF0A211B, .5f to 0xFF14473A, 1f to 0xFF0A1F1A)
                glow(canvas, w * .5f, h * .42f, maxOf(w, h) * .62f, 0xFF2E7A62, .62f)
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = short * .0022f; color = argb(0xFFE6C27D, .19f) }
                val cell = short / 4.5f
                for (row in -1..(h / cell).toInt() + 1) for (column in -1..(w / cell).toInt() + 1) {
                    canvas.drawPath(khatim(column * cell, row * cell, cell * .5f), line)
                    canvas.drawPath(khatim(column * cell, row * cell, cell * .27f, PI.toFloat() / 8), line)
                }
                vignette(canvas, w, h, .62f)
            }
            NIGHT -> {
                sky(canvas, w, h, 0f to 0xFF050A14, .55f to 0xFF0B2430, 1f to 0xFF174A46)
                glow(canvas, w * .7f, h * .16f, short * .9f, 0xFF7FB7C9, .2f)
                val star = Paint(Paint.ANTI_ALIAS_FLAG)
                val random = Random(7)
                repeat(150) {
                    star.color = argb(0xFFFFFFFF, .08f + random.nextFloat() * .34f)
                    canvas.drawCircle(random.nextFloat() * w, random.nextFloat() * h * .74f, short * (.0008f + random.nextFloat() * .0018f), star)
                }
                ridge(canvas, w, h, .84f, .035f, 1.3f, .4f, 0xFF0A2524)
                ridge(canvas, w, h, .91f, .03f, 1.9f, 2.1f, 0xFF061614)
            }
            DAWN -> {
                sky(canvas, w, h, 0f to 0xFF141B38, .4f to 0xFF4B3560, .66f to 0xFFB0605F, .82f to 0xFFE79B5C, 1f to 0xFFF3C27B)
                glow(canvas, w * .5f, h * .8f, maxOf(w, h) * .5f, 0xFFFFE0A3, .75f)
                ridge(canvas, w, h, .81f, .03f, 1.1f, .3f, 0xFF8A4A57)
                ridge(canvas, w, h, .87f, .036f, 1.7f, 1.8f, 0xFF4C2F48)
                ridge(canvas, w, h, .935f, .028f, 2.3f, 3.2f, 0xFF1E1830)
            }
            SEA -> {
                sky(canvas, w, h, 0f to 0xFF082029, .5f to 0xFF276C70, .56f to 0xFF3D8C89, .561f to 0xFF1B5C62, 1f to 0xFF04181F)
                glow(canvas, w * .5f, h * .54f, short * .95f, 0xFFC9F4E6, .38f)
                val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
                repeat(26) { index ->
                    val depth = index / 25f
                    wave.strokeWidth = short * (.0012f + depth * .004f)
                    wave.color = argb(0xFFBDEFE6, .2f - depth * .13f)
                    canvas.drawPath(wavePath(w, h * (.575f + depth * depth * .43f), short * (.002f + depth * .012f), 3.4f - depth * 2.2f, index * 1.7f), wave)
                }
            }
            DUNES -> {
                sky(canvas, w, h, 0f to 0xFF2A1A1C, .42f to 0xFF7B4430, .68f to 0xFFD0905A, 1f to 0xFFEBC58D)
                glow(canvas, w * .3f, h * .6f, short * .9f, 0xFFFFE2B0, .55f)
                ridge(canvas, w, h, .7f, .05f, .8f, .6f, 0xFFB06E42)
                ridge(canvas, w, h, .78f, .06f, 1f, 2.4f, 0xFF7E4529)
                ridge(canvas, w, h, .88f, .055f, .9f, 4.2f, 0xFF3F2117)
            }
            MIST -> {
                sky(canvas, w, h, 0f to 0xFF1B2C2B, .6f to 0xFF4A625E, 1f to 0xFF24393A)
                val random = Random(21)
                repeat(22) { glow(canvas, random.nextFloat() * w, h * (.1f + random.nextFloat() * .85f), short * (.3f + random.nextFloat() * .5f), 0xFFD6E8E1, .05f + random.nextFloat() * .13f) }
                vignette(canvas, w, h, .42f)
            }
            GARDEN -> {
                sky(canvas, w, h, 0f to 0xFF1D3A16, .55f to 0xFF3F6B22, 1f to 0xFF23451A)
                val random = Random(41)
                // Light that comes through far leaves is on one side, and the near leaves are on the other.
                repeat(46) { glow(canvas, w * (.38f + random.nextFloat() * .72f), h * random.nextFloat(), short * (.08f + random.nextFloat() * .26f), if (it % 3 == 0) 0xFFE9F5A8 else 0xFF9CCB45, .1f + random.nextFloat() * .26f) }
                repeat(16) { glow(canvas, w * random.nextFloat() * .5f, h * random.nextFloat(), short * (.2f + random.nextFloat() * .3f), 0xFF0F260C, .5f) }
                for (depth in 0..2) repeat(20 - depth * 3) {
                    val x = w * (random.nextFloat() * (.62f - depth * .12f) - .06f)
                    val y = h * (random.nextFloat() * 1.1f - .05f)
                    leaf(canvas, x, y, short * (.1f + depth * .045f + random.nextFloat() * .08f), 28f + random.nextFloat() * 78f, listOf(0xFF2E5A1B, 0xFF4A8226, 0xFF6BA535)[depth], short * (.012f - depth * .005f))
                }
                vignette(canvas, w, h, .5f)
            }
            PAPER -> {
                sky(canvas, w, h, 0f to 0xFFF6EEDC, .5f to 0xFFF1E6CE, 1f to 0xFFE9DBBD)
                val fibre = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = short * .0009f }
                val random = Random(3)
                repeat(420) {
                    fibre.color = argb(0xFF8B6B3A, .03f + random.nextFloat() * .06f)
                    val x = random.nextFloat() * w
                    val y = random.nextFloat() * h
                    canvas.drawLine(x, y, x + short * (random.nextFloat() - .5f) * .05f, y + short * (random.nextFloat() - .5f) * .02f, fibre)
                }
                val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = argb(0xFF9C6B22, .62f); strokeWidth = short * .004f }
                val edge = short * .045f
                canvas.drawRect(edge, edge, w - edge, h - edge, frame)
                frame.strokeWidth = short * .0014f
                canvas.drawRect(edge * 1.34f, edge * 1.34f, w - edge * 1.34f, h - edge * 1.34f, frame)
                val seal = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1C5B4B.toInt() }
                listOf(edge to edge, w - edge to edge, edge to h - edge, w - edge to h - edge).forEach { (x, y) ->
                    canvas.drawPath(khatim(x, y, edge * .74f), seal)
                    canvas.drawPath(khatim(x, y, edge * .48f, PI.toFloat() / 8), frame)
                }
            }
        }
    }

    /** Light in motion. Few shapes, so a whole film of it costs little. */
    fun drawLight(canvas: Canvas, width: Int, height: Int, timeMs: Long) {
        if (this == PAPER) return
        val w = width.toFloat()
        val h = height.toFloat()
        val short = minOf(w, h)
        val t = timeMs / 1000f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val random = Random(ordinal * 31 + 5)
        when (this) {
            NIGHT -> repeat(34) {
                val x = random.nextFloat() * w
                val y = random.nextFloat() * h * .7f
                val beat = .5f + .5f * sin(t * (.6f + random.nextFloat() * 1.1f) + random.nextFloat() * 6.3f)
                val size = short * (.0016f + random.nextFloat() * .0024f)
                paint.color = argb(0xFFFFFFFF, .1f * beat)
                canvas.drawCircle(x, y, size * 3.4f, paint)
                paint.color = argb(0xFFFFFFFF, .25f + .65f * beat)
                canvas.drawCircle(x, y, size, paint)
            }
            SEA -> {
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                repeat(30) {
                    val depth = random.nextFloat()
                    val beat = sin(t * (.5f + random.nextFloat() * .8f) + random.nextFloat() * 6.3f).coerceAtLeast(0f)
                    val length = short * (.02f + depth * .09f) * (.5f + beat * .5f)
                    val x = w * (.5f + (random.nextFloat() - .5f) * (.35f + depth * .8f)) + short * .012f * sin(t * .5f + random.nextFloat() * 6f)
                    val y = h * (.575f + depth * depth * .4f)
                    paint.strokeWidth = short * (.0014f + depth * .0032f)
                    paint.color = argb(0xFFE8FFF8, .42f * beat * (1f - depth * .5f))
                    canvas.drawLine(x - length / 2, y, x + length / 2, y, paint)
                }
            }
            MIST -> repeat(5) {
                val speed = .008f + random.nextFloat() * .012f
                val x = (((random.nextFloat() + t * speed) % 1.6f) - .3f) * w
                glow(canvas, x, h * (.2f + random.nextFloat() * .65f), short * (.45f + random.nextFloat() * .35f), 0xFFE6F3EE, .1f)
            }
            else -> repeat(38) {
                // Motes rise through the light and return from below.
                val rise = .012f + random.nextFloat() * .03f
                val y = 1.04f - (random.nextFloat() + t * rise) % 1.08f
                val x = random.nextFloat() + .018f * sin(t * (.25f + random.nextFloat() * .4f) + random.nextFloat() * 6.3f)
                val size = short * (.0014f + random.nextFloat() * .0032f)
                val strength = sin(y.coerceIn(0f, 1f) * PI.toFloat()) * (.25f + random.nextFloat() * .5f)
                paint.color = argb(accent, strength * .22f)
                canvas.drawCircle(x * w, y * h, size * 3f, paint)
                paint.color = argb(accent, strength)
                canvas.drawCircle(x * w, y * h, size, paint)
            }
        }
    }

    companion object {
        fun of(id: String): Backdrop? = entries.firstOrNull { it.id == id }

        /** The drawn background in use, or null while the user's own picture, video or colour is. */
        fun of(project: StudioProject): Backdrop? =
            if (project.backgroundImageUri != null || project.backgroundVideoUri != null) null else of(project.backgroundSettings.scene)

        /** One unhurried approach over the whole film. A video already has its own movement. */
        /** How close the slow movement towards a still background comes. */
        internal const val CLOSEST = 1.16f
        internal const val FARTHEST = 1.4f
        /** The closest this project comes to its background. */
        internal fun closest(b: com.ruttilat.studio.data.BackgroundSettings) = maxOf(CLOSEST, 1.03f + (CLOSEST - 1.03f) * (b.reach * 2f).coerceAtMost(1f) + (FARTHEST - CLOSEST) * (b.reach * 2f - 1f).coerceAtLeast(0f))

        internal fun camera(project: StudioProject, timeMs: Long, durationMs: Long = project.durationMs()): Camera {
            if (!project.backgroundSettings.moving || project.backgroundVideoUri != null || project.backgroundImageUri == null && of(project) == null) return Camera()
            val passed = (timeMs.toFloat() / durationMs.coerceAtLeast(1)).coerceIn(0f, 1f)
            val b = project.backgroundSettings
            // Half of the reach is the pace it always had.
            val near = 1.03f + (CLOSEST - 1.03f) * (b.reach * 2f).coerceAtMost(1f) + (FARTHEST - CLOSEST) * (b.reach * 2f - 1f).coerceAtLeast(0f)
            if (b.camera == CameraWay.IN || b.camera == "out") {
                val part = if (b.camera == "out") 1f - passed else passed
                val scale = 1.03f + (near - 1.03f) * part
                val room = (scale - 1f) / 2f
                return Camera(scale, room * .55f * (1f - 2f * part), -room * .5f * part)
            }
            // Sideways it keeps one distance and goes from one edge of the picture to the other.
            val room = (near - 1f) / 2f * .96f
            val along = room * (2f * passed - 1f)
            return when (b.camera) { "right" -> Camera(near, -along, 0f); "left" -> Camera(near, along, 0f); "up" -> Camera(near, 0f, along); else -> Camera(near, 0f, -along) }
        }

        private fun argb(color: Long, alpha: Float) = ColorUtils.setAlphaComponent(color.toInt(), (alpha.coerceIn(0f, 1f) * 255).roundToInt())

        private fun sky(canvas: Canvas, w: Float, h: Float, vararg stops: Pair<Float, Long>) = canvas.drawRect(0f, 0f, w, h, Paint(Paint.DITHER_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h, stops.map { it.second.toInt() }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
        })

        internal fun glow(canvas: Canvas, x: Float, y: Float, radius: Float, color: Long, strength: Float) = canvas.drawCircle(x, y, radius, Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = RadialGradient(x, y, radius, intArrayOf(argb(color, strength), argb(color, strength * .36f), argb(color, 0f)), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
        })

        private fun vignette(canvas: Canvas, w: Float, h: Float, strength: Float) = canvas.drawRect(0f, 0f, w, h, Paint(Paint.DITHER_FLAG).apply {
            shader = RadialGradient(w / 2, h / 2, maxOf(w, h) * .68f, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, argb(0xFF000000, strength)), floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP)
        })

        /** A leaf with its rib, the more softened the farther it is. */
        private fun leaf(canvas: Canvas, x: Float, y: Float, length: Float, turn: Float, color: Long, soft: Float) {
            val wide = length * .19f
            val shape = Path().apply { moveTo(0f, 0f); cubicTo(length * .3f, -wide * 1.3f, length * .72f, -wide, length, 0f); cubicTo(length * .72f, wide, length * .3f, wide * 1.3f, 0f, 0f); close() }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, -wide, length, wide, argb(color, 1f), argb(0xFFBFE36A, .85f), Shader.TileMode.CLAMP); if (soft > 0f) maskFilter = BlurMaskFilter(soft, BlurMaskFilter.Blur.NORMAL) }
            val saved = canvas.save()
            canvas.translate(x, y); canvas.rotate(turn)
            canvas.drawPath(shape, paint)
            canvas.drawLine(length * .04f, 0f, length * .92f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = argb(0xFFE8F6BE, .3f); strokeWidth = length * .012f; if (soft > 0f) maskFilter = BlurMaskFilter(soft * .6f, BlurMaskFilter.Blur.NORMAL) })
            canvas.restoreToCount(saved)
        }

        private fun wavePath(w: Float, y: Float, height: Float, turns: Float, phase: Float) = Path().apply {
            val steps = 48
            for (step in 0..steps) {
                val x = w * step / steps
                val at = y + height * sin(step / steps.toFloat() * turns * 2 * PI.toFloat() + phase)
                if (step == 0) moveTo(x, at) else lineTo(x, at)
            }
        }

        private fun ridge(canvas: Canvas, w: Float, h: Float, level: Float, height: Float, turns: Float, phase: Float, color: Long) = canvas.drawPath(Path().apply {
            moveTo(0f, h)
            val steps = 64
            for (step in 0..steps) {
                val at = step / steps.toFloat()
                lineTo(w * at, h * (level + height * (sin(at * turns * 2 * PI.toFloat() + phase) * .7f + sin(at * turns * 4.7f * PI.toFloat() + phase * 2) * .3f)))
            }
            lineTo(w, h)
            close()
        }, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toInt() })

        /** The eight-pointed star of the identity: two squares, one turned. */
        private fun khatim(x: Float, y: Float, radius: Float, turn: Float = 0f) = Path().apply {
            val inner = radius * .765f
            for (point in 0 until 16) {
                val angle = turn + point * PI.toFloat() / 8
                val reach = if (point % 2 == 0) radius else inner
                if (point == 0) moveTo(x + reach * cos(angle), y + reach * sin(angle)) else lineTo(x + reach * cos(angle), y + reach * sin(angle))
            }
            close()
        }
    }
}
