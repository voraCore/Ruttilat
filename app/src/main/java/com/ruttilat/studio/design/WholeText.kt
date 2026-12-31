package com.ruttilat.studio.design

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit

/**
 * Keeps a phrase whole where its place is narrow: the letters become a little smaller before a word is split or the end is left out.
 * One language says in five letters what another says in fifteen, so no label is measured for one of them.
 */
data class WholeWords(private val size: TextUnit, private val least: Float = .7f) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        var share = 1f
        while (share > least) {
            if (performLayout(constraints, text, size * share).whole()) return size * share
            share -= .05f
        }
        return size * least
    }

    private fun TextLayoutResult.whole(): Boolean {
        if (hasVisualOverflow) return false
        val text = layoutInput.text.text
        return (0 until lineCount).none { line ->
            val end = getLineEnd(line)
            isLineEllipsized(line) || line < lineCount - 1 && end in 1 until text.length && text[end - 1].isLetter() && text[end].isLetter()
        }
    }
}

fun TextStyle.whole(least: Float = .7f): TextAutoSize = WholeWords(fontSize, least)
