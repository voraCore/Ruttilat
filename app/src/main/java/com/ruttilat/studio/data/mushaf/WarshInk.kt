package com.ruttilat.studio.data.mushaf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.fonts.Font
import android.os.Build
import android.util.LruCache
import android.util.SparseArray
import androidx.annotation.RequiresApi
import com.ruttilat.studio.R
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.say
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Draws the words of Warsh with the font made for them.
 *
 * Their text uses letters that Unicode gained in 2021, which the shaper of Android 12 and earlier does not join or place. So the place of
 * every glyph in every word was recorded once from the untouched font, and each version of Android puts the same glyphs in the same places.
 * The font file itself is never changed.
 */
class WarshInk internal constructor(font: ByteArray, shapes: ByteArray, words: Sequence<String>) {
    private class Placed(val glyph: Int, val advance: Int, val rise: Int)
    private class Shape(val start: Int, val count: Int, val width: Int)

    private val font = ByteBuffer.wrap(font)
    private val glyphs: Int
    private val offsets: Int
    private val placed: Array<Placed>
    private val sequence: IntArray
    private val shapes = HashMap<String, Shape>(48_000)
    private val outlines = SparseArray<Path>()
    private val drawn = LruCache<String, Path>(700)

    init {
        val tables = (0 until this.font.getShort(4)).associate { at -> String(font, 12 + at * 16, 4, Charsets.US_ASCII) to this.font.getInt(20 + at * 16) }
        glyphs = tables.getValue("glyf")
        offsets = tables.getValue("loca")
        val source = ByteBuffer.wrap(shapes)
        val count = source.getInt()
        fun column(size: Int): IntArray = IntArray(size).also { values ->
            for (at in 0 until size) values[at] = (source.get().toInt() and 0xFF) shl 8
            for (at in 0 until size) values[at] = values[at] or (source.get().toInt() and 0xFF)
        }
        val kinds = source.getInt()
        val ids = column(kinds)
        val advances = column(kinds)
        val rises = column(kinds)
        placed = Array(kinds) { Placed(ids[it], advances[it].toShort().toInt(), rises[it].toShort().toInt()) }
        val lengths = IntArray(count) { source.get().toInt() and 0xFF }
        val widths = column(count)
        sequence = column(lengths.sum())
        var start = 0
        var at = 0
        words.forEach { word ->
            if (word !in this.shapes) {
                this.shapes[word] = Shape(start, lengths[at], widths[at])
                start += lengths[at++]
            }
        }
        checkTold(at == count) { say(R.string.text_warsh_mushaf_incomplete_device_reinstall) }
    }

    fun knows(text: String): Boolean = text.split(' ').all(shapes::containsKey)

    /** Width in ems. Words are parted by the font's own space. */
    fun width(text: String): Float = tokens(text).sumOf { shape(it).width } / EM

    /** The text in ems, from the left end of its baseline. It is shared, so it is not to be changed. */
    fun path(text: String): Path = synchronized(drawn) {
        drawn[text] ?: Path().also { path ->
            var left = tokens(text).sumOf { shape(it).width }
            val matrix = Matrix()
            tokens(text).forEach { token ->
                val shape = shape(token)
                left -= shape.width
                var x = left
                for (at in shape.start until shape.start + shape.count) {
                    val glyph = placed[sequence[at]]
                    x += glyph.advance
                    matrix.setTranslate(x.toFloat(), glyph.rise.toFloat())
                    path.addPath(outline(glyph.glyph), matrix)
                }
            }
            matrix.setScale(1 / EM, 1 / EM)
            path.transform(matrix)
            drawn.put(text, path)
        }
    }

    fun path(text: String, size: Float, left: Float, baseline: Float, stretch: Float = 1f): Path = Path().also { target ->
        path(text).transform(Matrix().apply { setScale(size * stretch, size); postTranslate(left, baseline) }, target)
    }

    /**
     * Draws the text with the font itself, glyph by glyph, as Android draws any text. On a screen a word is otherwise one figure of some
     * twenty separate parts, and there are graphics chips that leave the smallest of them out: a dot, a vowel, a sign of pause. Android
     * before version 12 cannot be given a glyph by its number, so there the word is painted without the chip and handed to it as a picture.
     * [plain] is false for letters with an outline or a shadow.
     */
    fun draw(canvas: Canvas, text: String, size: Float, left: Float, baseline: Float, paint: Paint, stretch: Float = 1f, plain: Boolean = true) {
        val font = face
        when {
            !canvas.isHardwareAccelerated -> canvas.drawPath(path(text, size, left, baseline, stretch), paint)
            Build.VERSION.SDK_INT >= 31 && font is Font -> glyphs(canvas, font, text, size, left, baseline, paint, stretch)
            plain -> picture(canvas, text, size, left, baseline, paint, stretch)
            else -> canvas.drawPath(path(text, size, left, baseline, stretch), paint)
        }
    }

    internal fun picture(canvas: Canvas, text: String, size: Float, left: Float, baseline: Float, paint: Paint, stretch: Float) =
        mask(text, size, stretch).let { canvas.drawBitmap(it.picture, (left.roundToInt() + it.left).toFloat(), (baseline.roundToInt() + it.top).toFloat(), paint) }

    /** The untouched font as Android reads it. */
    private val face: Any? = if (Build.VERSION.SDK_INT < 31) null else runCatching { Font.Builder(ByteBuffer.allocateDirect(font.size).put(font).also { it.rewind() }).build() }.getOrNull()

    private class Run(val glyphs: IntArray, val places: FloatArray)
    private val runs = LruCache<String, Run>(1_200)
    private val pen = Paint()

    /** The glyphs of the text and where each stands, in ems from the left end of the baseline. */
    private fun run(text: String): Run = runs[text] ?: tokens(text).map(::shape).let { words ->
        val count = words.sumOf { it.count }
        val glyphs = IntArray(count); val places = FloatArray(count * 2)
        var left = words.sumOf { it.width }
        var into = 0
        words.forEach { word ->
            left -= word.width
            var x = left
            for (at in word.start until word.start + word.count) {
                val glyph = placed[sequence[at]]
                x += glyph.advance
                glyphs[into] = glyph.glyph; places[into * 2] = x / EM; places[into * 2 + 1] = glyph.rise / EM
                into++
            }
        }
        Run(glyphs, places).also { runs.put(text, it) }
    }

    @RequiresApi(31)
    internal fun glyphs(canvas: Canvas, font: Font, text: String, size: Float, left: Float, baseline: Float, paint: Paint, stretch: Float) = synchronized(pen) {
        val run = run(text)
        pen.set(paint)
        pen.textSize = size; pen.textScaleX = stretch; pen.textSkewX = 0f; pen.textAlign = Paint.Align.LEFT; pen.hinting = Paint.HINTING_OFF
        pen.flags = pen.flags or Paint.SUBPIXEL_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG
        val places = FloatArray(run.places.size) { if (it % 2 == 0) left + run.places[it] * size * stretch else baseline + run.places[it] * size }
        canvas.drawGlyphs(run.glyphs, 0, places, 0, run.glyphs.size, font, pen)
    }

    private class Mask(val picture: Bitmap, val left: Int, val top: Int)
    private val masks = object : LruCache<String, Mask>(8 * 1024 * 1024) { override fun sizeOf(key: String, value: Mask) = value.picture.byteCount }
    private fun mask(text: String, size: Float, stretch: Float): Mask {
        val key = "$size $stretch $text"
        return masks[key] ?: path(text, size, 0f, 0f, stretch).let { path ->
            val bounds = RectF().also { @Suppress("DEPRECATION") path.computeBounds(it, true) }
            val left = floor(bounds.left).toInt() - 1; val top = floor(bounds.top).toInt() - 1
            val picture = Bitmap.createBitmap((ceil(bounds.right).toInt() + 1 - left).coerceAtLeast(1), (ceil(bounds.bottom).toInt() + 1 - top).coerceAtLeast(1), Bitmap.Config.ALPHA_8)
            Canvas(picture).apply { translate(-left.toFloat(), -top.toFloat()); drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG)) }
            Mask(picture, left, top).also { masks.put(key, it) }
        }
    }

    private fun shape(token: String): Shape = shapes[token] ?: error("Not a word of the Mushaf of Warsh")
    private fun tokens(text: String): List<String> = if (text == " " || ' ' !in text) listOf(text) else buildList {
        text.split(' ').forEach { if (isNotEmpty()) add(" "); add(it) }
    }

    private fun outline(glyph: Int): Path = outlines[glyph] ?: Path().also { path ->
        val from = glyphs + font.getInt(offsets + glyph * 4)
        if (font.getInt(offsets + glyph * 4 + 4) > font.getInt(offsets + glyph * 4)) {
            val contours = font.getShort(from).toInt()
            if (contours >= 0) contours(path, from + 10, contours) else parts(path, from + 10)
        }
        outlines.put(glyph, path)
    }

    /** A glyph assembled from others, each moved and sometimes scaled. */
    private fun parts(path: Path, start: Int) {
        var at = start
        while (true) {
            val flags = font.getShort(at).toInt()
            val glyph = font.getShort(at + 2).toInt() and 0xFFFF
            at += 4
            val dx: Int
            val dy: Int
            if (flags and 1 != 0) { dx = font.getShort(at).toInt(); dy = font.getShort(at + 2).toInt(); at += 4 }
            else { dx = font.get(at).toInt(); dy = font.get(at + 1).toInt(); at += 2 }
            fun scale() = (font.getShort(at) / 16384f).also { at += 2 }
            var a = 1f; var b = 0f; var c = 0f; var d = 1f
            when {
                flags and 0x08 != 0 -> { a = scale(); d = a }
                flags and 0x40 != 0 -> { a = scale(); d = scale() }
                flags and 0x80 != 0 -> { a = scale(); b = scale(); c = scale(); d = scale() }
            }
            // The outlines are already turned over, so the cross terms change sign with them.
            path.addPath(outline(glyph), Matrix().apply { setValues(floatArrayOf(a, -c, dx.toFloat(), -b, d, -dy.toFloat(), 0f, 0f, 1f)) })
            if (flags and 0x20 == 0) return
        }
    }

    private fun contours(path: Path, start: Int, count: Int) {
        if (count == 0) return
        val ends = IntArray(count) { font.getShort(start + it * 2).toInt() and 0xFFFF }
        val points = ends.last() + 1
        var at = start + count * 2
        at += 2 + (font.getShort(at).toInt() and 0xFFFF)
        val flags = IntArray(points)
        var point = 0
        while (point < points) {
            val flag = font.get(at++).toInt() and 0xFF
            flags[point++] = flag
            if (flag and 8 != 0) repeat(font.get(at++).toInt() and 0xFF) { flags[point++] = flag }
        }
        fun axis(short: Int, same: Int): FloatArray {
            var value = 0
            return FloatArray(points) {
                if (flags[it] and short != 0) { val step = font.get(at++).toInt() and 0xFF; value += if (flags[it] and same != 0) step else -step }
                else if (flags[it] and same == 0) { value += font.getShort(at); at += 2 }
                value.toFloat()
            }
        }
        val x = axis(2, 16)
        val y = axis(4, 32)
        var first = 0
        ends.forEach { end ->
            val size = end - first + 1
            if (size >= 2) {
                fun on(k: Int) = flags[first + k % size] and 1 != 0
                fun px(k: Int) = x[first + k % size]
                fun py(k: Int) = -y[first + k % size]
                // A contour may start on a control point; its real beginning then lies between two of them.
                val origin = (0 until size).firstOrNull(::on)
                val base = origin ?: 0
                if (origin != null) path.moveTo(px(base), py(base)) else path.moveTo((px(size - 1) + px(0)) / 2, (py(size - 1) + py(0)) / 2)
                var step = if (origin != null) 1 else 0
                val until = if (origin != null) size else size - 1
                while (step <= until) {
                    val k = base + step
                    if (on(k)) { path.lineTo(px(k), py(k)); step++ }
                    else if (on(k + 1)) { path.quadTo(px(k), py(k), px(k + 1), py(k + 1)); step += 2 }
                    else { path.quadTo(px(k), py(k), (px(k) + px(k + 1)) / 2, (py(k) + py(k + 1)) / 2); step++ }
                }
                path.close()
            }
            first = end + 1
        }
    }

    companion object {
        private const val EM = 2048f
        /** The font's own line, above and below the baseline, in ems. */
        const val ASCENT = 2375 / EM
        const val DESCENT = 1175 / EM
    }
}
