package com.ruttilat.studio.studio

import android.graphics.Bitmap
import androidx.core.graphics.scale
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** A picture out of focus. It is made small, where a blur costs nothing, and is as smooth as before once it fills the scene again. */
internal object SoftPicture {
    /** The shorter side a picture or a film is blurred at. */
    const val SHORT = 270f
    /** The blur in points of that size, up to a twentieth of the shorter side. */
    fun sigma(soft: Float): Float = (soft.coerceIn(0f, 1f) * SHORT * .05f).coerceAtLeast(.4f)

    private var source: WeakReference<Bitmap>? = null
    private var step = 0
    private var made: Bitmap? = null

    @Synchronized fun of(picture: Bitmap, soft: Float): Bitmap {
        val wanted = (soft * 100).roundToInt()
        made?.takeIf { source?.get() === picture && step == wanted }?.let { return it }
        val part = (SHORT / minOf(picture.width, picture.height)).coerceAtMost(1f)
        val wide = (picture.width * part).roundToInt().coerceAtLeast(1)
        val tall = (picture.height * part).roundToInt().coerceAtLeast(1)
        val small = picture.scale(wide, tall)
        val points = IntArray(wide * tall).also { small.getPixels(it, 0, wide, 0, 0, wide, tall) }
        // Three plain averages after each other come as close to a true blur as the eye can tell.
        val reach = (sigma(soft) * minOf(wide, tall) / SHORT).roundToInt().coerceAtLeast(1)
        repeat(3) { average(points, wide, tall, reach, along = true); average(points, wide, tall, reach, along = false) }
        return Bitmap.createBitmap(points, wide, tall, Bitmap.Config.ARGB_8888).also { source = WeakReference(picture); step = wanted; made = it }
    }

    private fun average(points: IntArray, wide: Int, tall: Int, reach: Int, along: Boolean) {
        val length = if (along) wide else tall
        val line = IntArray(length)
        val span = reach * 2 + 1
        for (row in 0 until if (along) tall else wide) {
            fun at(place: Int) = if (along) row * wide + place else place * wide + row
            for (place in 0 until length) line[place] = points[at(place)]
            val sum = IntArray(4)
            fun count(color: Int, sign: Int) { for (part in 0..3) sum[part] += sign * (color ushr part * 8 and 0xFF) }
            for (place in -reach..reach) count(line[place.coerceIn(0, length - 1)], 1)
            for (place in 0 until length) {
                points[at(place)] = (sum[3] / span shl 24) or (sum[2] / span shl 16) or (sum[1] / span shl 8) or (sum[0] / span)
                count(line[(place + reach + 1).coerceAtMost(length - 1)], 1)
                count(line[(place - reach).coerceAtLeast(0)], -1)
            }
        }
    }
}
