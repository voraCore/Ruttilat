package com.ruttilat.studio.ui.studio

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.ruttilat.studio.data.mushaf.WarshInk

/** One word of the text, ready to be drawn at any size: Hafs with its font, and Warsh from the outlines of its own. */
internal class WordLetters(private val text: String, private val face: Typeface?, private val ink: WarshInk?) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)

    fun width(em: Float): Float = if (ink != null) ink.width(text) * em else { paint.typeface = face; paint.textSize = em; paint.measureText(text) }

    /** [right] is where the word begins and [middle] the height it is centred on. */
    fun draw(scope: DrawScope, color: Color, em: Float, right: Float, middle: Float) = scope.drawIntoCanvas { canvas ->
        val left = right - width(em)
        paint.color = color.toArgb()
        if (ink != null) ink.draw(canvas.nativeCanvas, text, em, left, middle + em * .24f, paint)
        else canvas.nativeCanvas.drawText(text, left, middle + em * .22f, paint)
    }
}
