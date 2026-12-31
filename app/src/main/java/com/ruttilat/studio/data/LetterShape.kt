package com.ruttilat.studio.data

import android.content.Context
import android.graphics.Typeface
import androidx.annotation.FontRes
import androidx.annotation.StringRes
import androidx.core.content.res.ResourcesCompat
import com.ruttilat.studio.R

/**
 * How written letters are shaped, for each thing in a scene by itself. It never says which letters or signs they are, and it never puts room between
 * the letters of a word: they stay joined as they are written.
 */
data class LetterShape(
    /** A font of [LabelFonts], for what is written beside the verses. The verses have the fonts of the Quran, and keep them. */
    val font: String = "",
    /** How much thicker than the font draws them. */
    val weight: Float = 0f,
    val width: Float = 1f,
    /** How far they lean, in parts of their height. */
    val slant: Float = 0f,
    /** How far the text is turned around its own middle, in degrees. */
    val turn: Float = 0f,
    val strength: Float = 1f,
    /** The room added between two words, in parts of the height of the letters. */
    val words: Float = 0f,
    /** The distance of the lines, where 1 is the one of the app. */
    val lines: Float = 1f,
    /** The brackets around the text. */
    val brackets: String = NONE,
) {
    val valid: Boolean get() = (font.isEmpty() || LabelFonts.known(font)) && weight in 0f..1f && width in WIDTHS && slant in SLANTS && turn in TURNS && strength in STRENGTHS && words in 0f..1.5f && lines in LINES && brackets in ALL

    companion object {
        const val NONE = "none"
        val WIDTHS = .6f..1.8f
        val SLANTS = -.4f..4f
        val TURNS = -90f..90f
        val STRENGTHS = .1f..1f
        val LINES = .8f..1.8f
        /** The ornate ones are signs of the fonts that hold them, and the last two are drawn by every font. */
        val ALL = listOf(NONE, "ornate", "naskh", "light", "round", "quotes")
    }
}

/** [latin] says that it has the letters of English, French and Spanish too. */
data class LabelFont(val id: String, @param:StringRes private val labelId: Int, @param:FontRes val resource: Int, val latin: Boolean = true) { val label: String get() = say(labelId) }

/** The fonts for names, details, meanings and a person's own words. */
object LabelFonts {
    val options: List<LabelFont> = listOf(
        LabelFont("", R.string.font_of_app, R.font.arabic),
        LabelFont("thuluth", R.string.font_thuluth, R.font.layla_thuluth, latin = false),
        LabelFont("naskh", R.string.noto_naskh_arabic, R.font.quran),
        LabelFont("scheherazade", R.string.scheherazade_new_naskh, R.font.scheherazade_new),
        LabelFont("amiri", R.string.amiri_quran_quranic_naskh, R.font.amiri_quran, latin = false),
        LabelFont("kufi", R.string.font_kufi, R.font.reem_kufi),
    )
    /** Each letter of these is the name of a surah. A name is written in them by [PartFormat], and they are not offered for anything else. */
    const val SURAH_FINE = "surah-fine"; const val SURAH_BOLD = "surah-bold"
    /** The font that has the circle around the number of a verse. */
    const val SIGNS = "signs"
    private val names = mapOf(SURAH_FINE to R.font.surah_names_fine, SURAH_BOLD to R.font.surah_names_bold, SIGNS to R.font.uthmanic_hafs)
    /** The fonts that have the letters of [text]. The others would only hand it over to the font of the app. */
    fun writing(text: String): List<LabelFont> = when (text.firstOrNull(Char::isLetter)?.let(Character.UnicodeBlock::of)) {
        Character.UnicodeBlock.ARABIC, null -> options
        Character.UnicodeBlock.BASIC_LATIN, Character.UnicodeBlock.LATIN_1_SUPPLEMENT, Character.UnicodeBlock.LATIN_EXTENDED_A -> options.filter { it.latin }
        else -> options.take(1)
    }
    fun of(id: String): Int = names[id] ?: (options.firstOrNull { it.id == id } ?: options.first()).resource
    fun known(id: String): Boolean = options.any { it.id == id }
    fun typeface(context: Context, id: String): Typeface = ResourcesCompat.getFont(context, of(id)) ?: Typeface.create("sans-serif", Typeface.NORMAL)
}
