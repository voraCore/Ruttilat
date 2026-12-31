package com.ruttilat.studio.data.advice

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.LruCache
import androidx.core.content.res.ResourcesCompat
import com.ruttilat.studio.R
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.studio.FaceSpan
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Draws an advice over its scene: white letters, golden where they matter, and the words of the Quran in the font of the Mushaf. The page, the widget, the notification and a shared picture are all this drawing. */
internal class AdvicePicture(private val context: Context) {
    private val bold: Typeface = Typeface.create(ResourcesCompat.getFont(context, R.font.arabic), Typeface.BOLD)
    private val mushaf: Typeface = checkNotNull(ResourcesCompat.getFont(context, R.font.uthmanic_hafs))
    private val ornate: Typeface = checkNotNull(ResourcesCompat.getFont(context, R.font.amiri_quran))

    private class Block(val layout: StaticLayout, val gapBefore: Float) { val wide = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) } }

    /** [corner] rounds the picture itself, for the launchers that do not round a widget. Where little room is left the small line of [notes] could not be read, and stays on the page. */
    fun bitmap(advice: Advice, width: Int, height: Int, corner: Float = 0f, notes: Boolean = true): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it), advice, width.toFloat(), height.toFloat(), corner, notes) }

    private fun draw(canvas: Canvas, advice: Advice, width: Float, height: Float, corner: Float, notes: Boolean) {
        canvas.save()
        if (corner > 0) canvas.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, width, height), corner, corner, Path.Direction.CW) })
        val scene = scene(context, advice.scene, max(width, height * 3 / 4).toInt())
        val scale = max(width / scene.width, height / scene.height)
        // Where little of the height is seen, the horizon is what stays.
        val top = ((scene.height * scale - height) * .4f) / scale
        val left = (scene.width - width / scale) / 2
        canvas.drawBitmap(scene, Rect(left.toInt(), top.toInt(), ceil(left + width / scale).toInt().coerceAtMost(scene.width), ceil(top + height / scale).toInt().coerceAtMost(scene.height)), RectF(0f, 0f, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.drawRect(0f, 0f, width, height, Paint().apply { shader = RadialGradient(width / 2, height / 2, max(width, height) * .62f, intArrayOf(0x9A04070A.toInt(), 0x5204070A), null, Shader.TileMode.CLAMP) })
        val blocks = fitted(advice, width, height, notes)
        var y = (height - blocks.tall) / 2
        for (block in blocks) {
            y += block.gapBefore
            canvas.save()
            canvas.translate((width - block.layout.width) / 2, y)
            block.layout.draw(canvas)
            canvas.restore()
            y += block.layout.height
        }
        canvas.restore()
    }

    private val List<Block>.tall: Float get() = sumOf { (it.gapBefore + it.layout.height).toDouble() }.toFloat()

    /** Whether a text can still be read in a picture of this size, where [density] is what one dp is in it. */
    fun legible(advice: Advice, width: Int, height: Int, density: Float, notes: Boolean): Boolean {
        val made = blocks(advice, SMALLEST * density, width * WIDE, notes)
        return made.tall <= height * tallest(width.toFloat(), height.toFloat()) && made.none { it.wide > width * WIDE }
    }

    private fun tallest(width: Float, height: Float) = if (height < width * .6f) .86f else .8f

    /** The largest letters with which everything is seen whole. Nothing is ever left out. */
    private fun fitted(advice: Advice, width: Float, height: Float, notes: Boolean): List<Block> {
        val room = height * tallest(width, height)
        val wide = width * WIDE
        var size = min(min(width, height * 1.4f) * .064f, context.resources.displayMetrics.density * 30)
        var made = blocks(advice, size, wide, notes)
        while ((made.tall > room || made.any { it.wide > wide }) && size > 4f) { size *= .95f; made = blocks(advice, size, wide, notes) }
        return made
    }

    private fun blocks(advice: Advice, size: Float, wide: Float, notes: Boolean): List<Block> {
        val language = InterfaceText.language.tag
        val rtl = !advice.texts.containsKey(language) || InterfaceText.language.rightToLeft
        val made = ArrayList<Block>()
        for (paragraph in advice.text(language).split(Regex("\n\\s*\n"))) {
            val lines = paragraph.trim()
            if (lines.isEmpty()) continue
            // Lines that each begin with a golden name are a table: they start under one another.
            val table = lines.lines().size > 1 && lines.lines().all { it.startsWith("*") && !it.endsWith("*") }
            made += laid(dressed(lines), paint(bold, size, WHITE), wide, if (table) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER, 1.04f, rtl, if (made.isEmpty()) 0f else size * .85f, table)
        }
        advice.verse?.let { verse ->
            made += laid(quoted(verse.words), paint(mushaf, size * 1.22f, GOLD), wide, Layout.Alignment.ALIGN_CENTER, 1f, true, if (made.isEmpty()) 0f else size * .55f)
            val place = "${MushafStructure.surahName(verse.surah)} ${verse.first}${if (verse.last > verse.first) "–${verse.last}" else ""}".numerals()
            made += laid(place, paint(bold, size * .62f, FAINT), wide, Layout.Alignment.ALIGN_CENTER, 1f, rtl, size * .4f)
        }
        if (notes) advice.note(language)?.let { made += laid(it, paint(bold, size * .56f, FAINT), wide, Layout.Alignment.ALIGN_CENTER, 1f, rtl, size * .7f) }
        return made
    }

    /** Golden words, and the words of the Quran inside a text as the Mushaf writes them. */
    private fun dressed(text: String): CharSequence = SpannableStringBuilder(golden(text)).apply {
        for (found in verses.findAll(toString()).toList().asReversed()) {
            val words = quoted(found.groupValues[1])
            // In a line that runs from the left, these marks keep the opening sign before the first word.
            replace(found.range.first, found.range.last + 1, "\u200F\u200F")
            insert(found.range.first + 1, words)
            val from = found.range.first + 1
            val until = from + words.length
            // The two marks have their own font already, which the one of the words must not cover.
            setSpan(FaceSpan(mushaf), from + 1, until - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(RelativeSizeSpan(1.22f), from, until, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(GOLD), from, until, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun paint(face: Typeface, size: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = face; textSize = size; this.color = color; setShadowLayer(size * .22f, 0f, size * .05f, 0xE6000000.toInt()) }

    /** The words between their two marks, which the font of the Mushaf does not draw as the Mushaf does, and each number inside the sign that ends a verse. */
    private fun quoted(words: String): CharSequence = SpannableStringBuilder("\uFD3F\u00A0").append(numbers.replace(words) { "\u06DD${it.value}" }).append("\u00A0\uFD3E").apply {
        for (at in listOf(0, length - 1)) setSpan(FaceSpan(ornate), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun laid(text: CharSequence, paint: TextPaint, wide: Float, alignment: Layout.Alignment, spacing: Float, rtl: Boolean, gap: Float, narrow: Boolean = false): Block {
        fun make(width: Int) = StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(alignment).setLineSpacing(0f, spacing).setIncludePad(false).setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED)
            .setTextDirection(if (rtl) android.text.TextDirectionHeuristics.RTL else android.text.TextDirectionHeuristics.LTR).build()
        val whole = make(wide.toInt().coerceAtLeast(1))
        // A table is as wide as its longest line, so that it stands in the middle.
        return Block(if (narrow) make(ceil((0 until whole.lineCount).maxOf { whole.getLineWidth(it) }).toInt().coerceIn(1, wide.toInt().coerceAtLeast(1))) else whole, gap)
    }

    companion object {
        private val numbers = Regex("[٠-٩]+")
        private val verses = Regex("\uFD3F\\s*([^\uFD3E\\n]+?)\\s*\uFD3E")
        private const val WIDE = .86f
        /** In dp. Smaller letters over a picture are no longer read at a glance. */
        private const val SMALLEST = 10.5f
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val GOLD = 0xFFFFB92E.toInt()
        private const val FAINT = 0xB8FFFFFF.toInt()
        private val scenes = object : LruCache<String, Bitmap>(12 * 1024 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount }

        /** The scene at about the size it is shown in. */
        fun scene(context: Context, scene: AdviceScene, wide: Int): Bitmap {
            val sample = if (wide <= 540) 2 else 1
            return scenes.get("${scene.stored}$sample") ?: checkNotNull(BitmapFactory.decodeResource(context.resources, scene.picture, BitmapFactory.Options().apply { inSampleSize = sample; inScaled = false })).also { scenes.put("${scene.stored}$sample", it) }
        }

        fun golden(text: String): CharSequence = SpannableStringBuilder().apply {
            text.split('*').forEachIndexed { index, part ->
                val from = length
                append(part)
                if (index % 2 == 1 && part.isNotEmpty()) setSpan(ForegroundColorSpan(GOLD), from, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }
}
