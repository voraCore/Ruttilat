package com.ruttilat.studio.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.createBitmap
import com.ruttilat.studio.data.Ground
import com.ruttilat.studio.data.LetterEdges
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.StudioLook
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.coloured
import com.ruttilat.studio.data.edged
import com.ruttilat.studio.data.soundFrame
import com.ruttilat.studio.data.sourceEndMs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * How well the text of a scene is read over its background. The background is measured where the text stands, at several moments of a film, and
 * the lightest and the darkest tenth of it decide: letters are lost in the worst part of a picture, not in the middle of it.
 */
internal object Legibility {
    /** The light behind the text, from 0 to 1, as the contrast rules of the web count it. */
    data class Light(val darkest: Float, val lightest: Float)
    /** What makes the text plain: light or dark letters, and how much of the background is covered behind them. */
    data class Advice(val lightLetters: Boolean, val cover: Float)

    const val BRIGHT = 0xFFFFFFFFL
    const val DARK = 0xFF14201BL
    /** The contrast that small letters need, and those of the Quran are full of small signs. */
    private const val WANTED = 5.5f

    fun of(color: Long): Float = listOf(16 to .2126f, 8 to .7152f, 0 to .0722f).sumOf { (shift, part) -> linear((color ushr shift and 0xFF).toInt() / 255f) * part.toDouble() }.toFloat()
    private fun linear(part: Float): Float = if (part <= .04045f) part / 12.92f else ((part + .055f) / 1.055f).pow(2.4f)
    private fun shown(light: Float): Float = if (light <= .0031308f) light * 12.92f else 1.055f * light.pow(1 / 2.4f) - .055f
    fun contrast(one: Float, other: Float): Float = (maxOf(one, other) + .05f) / (minOf(one, other) + .05f)

    /** Whichever letters need less help. Where both are read as they are, light ones, as the scenes of the app have them. */
    fun advise(behind: Light): Advice {
        val bright = of(BRIGHT)
        val dark = of(DARK)
        val forLight = ((bright + .05f) / WANTED - .05f).let { most -> if (behind.lightest <= most) 0f else 1 - shown(most) / shown(behind.lightest) }
        val forDark = (WANTED * (dark + .05f) - .05f).let { least -> if (behind.darkest >= least) 0f else shown(behind.darkest).let { now -> (shown(least) - now) / (1 - now) } }
        return if (forLight <= forDark + .05f) Advice(true, forLight) else Advice(false, forDark)
    }

    /** The project with letters that are read over its background. What moves in it, its fonts and its places stay as they are. */
    fun cleared(project: StudioProject, parts: List<String>, advice: Advice, ayah: Int? = null): StudioProject {
        val under = if (advice.lightLetters) 0xFF000000L else 0xFFFFFFFFL
        val edges = LetterEdges(shadowRadius = 5f, shadowDx = 0f, shadowDy = 1f, shadowStrength = 2f, shadowColor = (under and 0xFFFFFF) or 0xB3000000,
            ground = if (advice.cover < .06f) Ground() else Ground(Ground.SHADE, under, (((advice.cover + .1f) * 20).roundToInt() / 20f).coerceIn(.2f, .9f)))
        val made = project.coloured(parts, if (advice.lightLetters) BRIGHT else DARK, ayah).edged(parts, ayah) { _, _ -> edges }
        // The word that is heard is marked in a colour that is seen beside the letters.
        val mark = if (advice.lightLetters) StudioLook.gold else 0xFF9A3B12L
        fun lost(color: Long) = if (advice.lightLetters) of(color) < .3f else of(color) > .3f
        return if (SceneParts.VERSE !in parts || ayah != null || !lost(made.textEffects.wordColor)) made
            else made.copy(textEffects = made.textEffects.copy(wordColor = mark), verseEffects = made.verseEffects.mapValues { it.value.copy(wordColor = mark) })
    }

    /** Reads the background behind the text around [timeMs]. It decodes pictures of a film, so it is called off the main thread. */
    fun measure(context: Context, project: StudioProject, surah: String, timeMs: Long): Light? {
        val scene = project.copy(exportResolution = 360, mediaLayers = emptyList())
        val frame = scene.frames.lastOrNull { it.startMs <= timeMs } ?: scene.frames.firstOrNull() ?: scene.soundFrame() ?: return null
        val (width, height) = SceneRenderer.dimensions(scene)
        val area = RectF()
        val point = createBitmap(1, 1)
        try {
            val sheet = SceneRenderer.layOut(context, scene, surah, frame)
            sheet.measure(Canvas(point), width, height) { _, _, box -> area.union(RectF(box.left, box.top, box.right, box.bottom)) }
            sheet.apartBounds().values.forEach(area::union)
        } finally { point.recycle() }
        if (area.isEmpty) return null
        val pictures = ScenePicture(context)
        val end = scene.sourceEndMs()
        // A film changes behind the text, a picture does not.
        val moments = if (scene.backgroundVideoUri == null) listOf(timeMs) else (listOf(timeMs) + (0..3).map { frame.startMs / 2 + end * it / 4 }).distinct()
        val lights = moments.map { moment ->
            val picture = pictures.background(scene, moment)
            try {
                // The darkness over a film is drawn with the text, not with the film.
                if (scene.backgroundVideoUri != null) SceneRenderer.drawVeil(Canvas(picture), scene)
                lights(picture, area)
            } finally { picture.recycle() }
        }.reduce { all, next -> all + next }
        return tenths(lights)
    }

    private fun lights(picture: Bitmap, area: RectF): FloatArray {
        val left = (area.left * picture.width).toInt().coerceIn(0, picture.width - 1)
        val top = (area.top * picture.height).toInt().coerceIn(0, picture.height - 1)
        val wide = ((area.right - area.left) * picture.width).toInt().coerceIn(1, picture.width - left)
        val tall = ((area.bottom - area.top) * picture.height).toInt().coerceIn(1, picture.height - top)
        val points = IntArray(wide * tall).also { picture.getPixels(it, 0, wide, left, top, wide, tall) }
        return FloatArray((points.size + 2) / 3) { of(points[it * 3].toLong() and 0xFFFFFFFFL) }
    }

    @VisibleForTesting fun tenths(lights: FloatArray): Light = lights.sorted().let { Light(it[it.size / 10], it[it.size - 1 - it.size / 10]) }
}
