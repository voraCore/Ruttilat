package com.ruttilat.studio.studio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import androidx.core.graphics.withRotation
import com.ruttilat.studio.data.LabelFonts
import com.ruttilat.studio.data.LetterShape

/** The signs that open and close a text, from where it begins, and the font that holds them where the font of the text does not. */
internal class Brackets(val opens: String, val closes: String, val font: String?) {
    companion object {
        fun of(kind: String, fromTheRight: Boolean): Brackets? = when (kind) {
            // These two are not turned around by the direction of the text, as round ones and quotation marks are.
            "ornate", "naskh", "light" -> (if (fromTheRight) "\uFD3F" to "\uFD3E" else "\uFD3E" to "\uFD3F").let { (opens, closes) -> Brackets(opens, closes, when (kind) { "ornate" -> "amiri"; "naskh" -> "naskh"; else -> "scheherazade" }) }
            "round" -> Brackets("(", ")", "")
            "quotes" -> Brackets("«", "»", "")
            else -> null
        }
    }
}

/** How much a stroke around the letters makes them thicker, for letters of this height. */
internal fun LetterShape.thicker(em: Float): Float = weight * em * .07f

internal fun TextPaint.shapedAs(shape: LetterShape): TextPaint = apply { textScaleX = shape.width; textSkewX = -shape.slant }

/** The letters as a plain shape, as thick as [shape] wants them. */
internal fun Paint.fillAs(thicker: Float) {
    style = if (thicker > 0f) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
    strokeWidth = thicker
    strokeJoin = Paint.Join.ROUND
}

/** How much wider a space is drawn, so that two words stand [LetterShape.words] farther apart. */
internal fun LetterShape.space(paint: Paint): Float = if (words <= 0f) 1f else 1f + words * paint.textSize / paint.measureText(" ").coerceAtLeast(paint.textSize * .05f)

/** A text with its brackets and the room between its words. No letter of it is changed. */
internal fun shapedText(context: Context, text: String, shape: LetterShape, paint: TextPaint, fromTheRight: Boolean? = null): CharSequence {
    val right = fromTheRight ?: (text.firstOrNull(Char::isLetter)?.let { Character.getDirectionality(it) }.let { it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC })
    val around = Brackets.of(shape.brackets, right)
    if (around == null && shape.words <= 0f) return text
    val whole = if (around == null) text else around.opens + "\u00A0" + text + "\u00A0" + around.closes
    return SpannableString(whole).apply {
        if (around?.font != null) LabelFonts.typeface(context, around.font).let { font ->
            setSpan(FaceSpan(font), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); setSpan(FaceSpan(font), whole.length - 1, whole.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (shape.words > 0f) shape.space(paint).let { wider -> whole.forEachIndexed { at, letter -> if (letter == ' ') setSpan(RoomSpan(wider), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) } }
    }
}

/** A sign from another font. It stands upright, whatever the letters beside it do. */
internal class FaceSpan(private val font: Typeface) : MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) { paint.typeface = font; paint.textSkewX = 0f }
    override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)
}

private class RoomSpan(private val wider: Float) : MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) { paint.textScaleX *= wider }
    override fun updateDrawState(paint: TextPaint) = updateMeasureState(paint)
}

internal inline fun Canvas.turned(degrees: Float, x: Float, y: Float, draw: Canvas.() -> Unit) = if (degrees == 0f) draw() else withRotation(degrees, x, y) { draw() }
