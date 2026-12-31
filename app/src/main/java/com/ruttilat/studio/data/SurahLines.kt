package com.ruttilat.studio.data

import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.MushafStructure

/** How a detail is written. The first of each is the one a new project has. */
object PartFormat {
    /** The name after the word that says what it is, or alone, or as calligraphy in one of two hands. */
    const val TITLED = ""; const val PLAIN = "plain"; const val FINE = "fine"; const val BOLD = "bold"
    /** The number alone, after its word, with the number of the surah, in the circle that closes a verse, or between ornate brackets. */
    const val NUMBER = ""; const val WORD = "word"; const val REFERENCE = "reference"; const val ORNAMENT = "ornament"; const val BRACKETS = "brackets"
    /** The name in Latin letters and what it means, or one of the two. */
    const val BOTH = ""; const val NAME = "name"; const val MEANING = "meaning"

    fun of(part: String): List<String> = when (part) {
        SceneParts.SURAH -> listOf(TITLED, PLAIN, FINE, BOLD)
        SceneParts.AYAH -> listOf(NUMBER, WORD, REFERENCE, ORNAMENT, BRACKETS)
        SceneParts.LATIN -> listOf(BOTH, NAME, MEANING)
        else -> listOf("")
    }
}

/** The names of the surahs in lines that are written over a video. */
object SurahLines {
    private const val LATIN = "al-Fatihah|al-Baqarah|Ali 'Imran|an-Nisa|al-Ma'idah|al-An'am|al-A'raf|al-Anfal|at-Tawbah|Yunus|Hud|Yusuf|ar-Ra'd|Ibrahim|al-Hijr|an-Nahl|al-Isra|al-Kahf|Maryam|Taha|al-Anbya|al-Hajj|al-Mu'minun|an-Nur|al-Furqan|ash-Shu'ara|an-Naml|al-Qasas|al-'Ankabut|ar-Rum|Luqman|as-Sajdah|al-Ahzab|Saba|Fatir|Ya-Sin|as-Saffat|Sad|az-Zumar|Ghafir|Fussilat|ash-Shuraa|az-Zukhruf|ad-Dukhan|al-Jathiyah|al-Ahqaf|Muhammad|al-Fath|al-Hujurat|Qaf|adh-Dhariyat|at-Tur|an-Najm|al-Qamar|ar-Rahman|al-Waqi'ah|al-Hadid|al-Mujadila|al-Hashr|al-Mumtahanah|as-Saf|al-Jumu'ah|al-Munafiqun|at-Taghabun|at-Talaq|at-Tahrim|al-Mulk|al-Qalam|al-Haqqah|al-Ma'arij|Nuh|al-Jinn|al-Muzzammil|al-Muddaththir|al-Qiyamah|al-Insan|al-Mursalat|an-Naba|an-Nazi'at|'Abasa|at-Takwir|al-Infitar|al-Mutaffifin|al-Inshiqaq|al-Buruj|at-Tariq|al-A'la|al-Ghashiyah|al-Fajr|al-Balad|ash-Shams|al-Layl|ad-Duhaa|ash-Sharh|at-Tin|al-'Alaq|al-Qadr|al-Bayyinah|az-Zalzalah|al-'Adiyat|al-Qari'ah|at-Takathur|al-'Asr|al-Humazah|al-Fil|Quraysh|al-Ma'un|al-Kawthar|al-Kafirun|an-Nasr|al-Masad|al-Ikhlas|al-Falaq|an-Nas"
    private val latin by lazy { LATIN.split('|') }
    /** In the calligraphic fonts each name is one letter, and so is the word before it in the bolder one. */
    private const val FIRST = 0xE000

    /** The Latin letters of the interface, and those of English where the interface has others. */
    fun latinName(surah: Int): String = if (InterfaceText.language.rightToLeft) "Surah " + latin[surah - 1] else say(R.string.surah_named, MushafStructure.surahName(surah))
    fun meaning(surah: Int): String = sayList(R.array.surah_meanings)[surah - 1]
    fun latinLine(surah: Int, format: String): String = when (format) { PartFormat.NAME -> latinName(surah); PartFormat.MEANING -> meaning(surah); else -> latinName(surah) + " – " + meaning(surah) }

    /** The fine font keeps one name, that of At-Takathur, apart from the others. */
    private const val APART = 102
    private const val APART_SIGN = '\uE102'
    /** The letter Ain is missing from the name of Al-Ma'arij in the fine font, so that surah is written in the other one. */
    private const val MISSPELT = 70
    fun writes(surah: Int, format: String): Boolean = surah != MISSPELT || format != PartFormat.FINE
    fun calligraphy(surah: Int, format: String): String = if (format == PartFormat.BOLD) "${Char(FIRST + surah)}${Char(FIRST)}" else if (surah == APART) "$APART_SIGN" else "${Char(FIRST + surah)}"
    /** What the letters of the calligraphic fonts say, for whoever reads them without those fonts. */
    fun readable(text: String): String = if (text.none { it.code in FIRST..FIRST + 114 || it == APART_SIGN }) text else
        text.map { if (it == APART_SIGN) Char(FIRST + APART) else it }.mapNotNull { if (it.code in FIRST + 1..FIRST + 114) "سورة " + MushafStructure.arabicSurahName(it.code - FIRST) else if (it.code == FIRST) null else it.toString() }.joinToString("")
}
