package com.ruttilat.studio.data

import androidx.annotation.StringRes
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.HafsSpelling
import java.io.File

data class QuranFontOption(val id: String, @param:StringRes private val labelId: Int, @param:FontRes val resource: Int) {
    val label: String get() = say(labelId)
}

/** Eviction releases cache references only; active layouts keep their own live font handles. */
internal class FontTypefaceCache<T>(capacity: Int = 16) {
    init { require(capacity > 0) }
    private val entries = object : LinkedHashMap<String, T>(capacity, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>?): Boolean = size > capacity
    }
    fun getOrLoad(key: String, load: () -> T): T = synchronized(entries) { entries.getOrPut(key, load) }
    val size: Int get() = synchronized(entries) { entries.size }
}

/** Bundled Unicode fonts; changing the typeface never substitutes or rewrites Quran text. */
object QuranFonts {
    /** The font of a new project of Hafs. */
    const val DEFAULT_ID = "uthmanic"
    /** What a saved file means that names no font: it is from before the font of the Complex came first. */
    const val EARLIER_ID = "amiri"
    val options: List<QuranFontOption> = listOf(
        QuranFontOption("uthmanic", R.string.uthmanic_hafs_king_fahd_complex, R.font.uthmanic_hafs),
        QuranFontOption("amiri", R.string.amiri_quran_quranic_naskh, R.font.amiri_quran),
        QuranFontOption("scheherazade", R.string.scheherazade_new_naskh, R.font.scheherazade_new),
        QuranFontOption("naskh", R.string.noto_naskh_arabic, R.font.quran),
        QuranFontOption("qpc-hafs", R.string.qpc_hafs_as_quran_com, R.font.uthmanic_hafs),
        QuranFontOption("qcf-v1", R.string.madinah_mushaf_qcf_v1, R.font.uthmanic_hafs),
        QuranFontOption("qcf-v2", R.string.madinah_mushaf_qcf_v2, R.font.uthmanic_hafs),
        QuranFontOption("qcf-v4", R.string.coloured_tajwid_qcf_v4, R.font.uthmanic_hafs),
        QuranFontOption("indopak", R.string.indopak_nastaliq_quran_com, R.font.uthmanic_hafs),
    )
    internal val bundledOptions = options.filterNot { needsSourceGlyphs(it.id) }

    /** The font of the Complex, made for the letters and signs of its own text. */
    fun isOfTheComplex(id: String): Boolean = id == "uthmanic"

    // The copy of this font at Quran.com has one placeholder for these marks. The bundled one draws the same text whole.
    fun wordTypefaceId(fontId: String, word: CharSequence): String =
        if (fontId == "qpc-hafs" && word.any { it == '\u06DF' || it == '\u06E3' || it == '\u06EB' }) "uthmanic" else fontId

    private val cached = FontTypefaceCache<Typeface>(16)

    @FontRes fun resource(id: String): Int =
        (options.firstOrNull { it.id == id } ?: options.first { it.id == DEFAULT_ID }).resource

    fun needsSourceGlyphs(id:String)=id in setOf("qpc-hafs","qcf-v1","qcf-v2","qcf-v4","indopak")
    fun isPageFont(id:String)=id in setOf("qcf-v1","qcf-v2","qcf-v4")
    fun unavailableReason(id:String):String?=when {
        id=="indopak" -> say(R.string.source_does_not_offer_text_font)
        id=="qcf-v4" && Build.VERSION.SDK_INT<33 -> say(R.string.coloured_tajwid_needs_android_13_or)
        else -> null
    }
    /** [next] is the first letter of the word that follows, which decides how a tanwin is drawn. */
    fun wordText(fontId:String,glyph:QuranGlyphWord?,canonical:String,next:Char?=null):String {
        if(!needsSourceGlyphs(fontId))return HafsSpelling.drawn(canonical,next,isOfTheComplex(fontId))
        val text=when(fontId) {
            "qcf-v1" -> glyph?.codeV1
            "qcf-v2","qcf-v4" -> glyph?.codeV2
            "qpc-hafs" -> glyph?.qpcHafs
            "indopak" -> glyph?.indopak
            else -> canonical
        }
        return text?.takeIf { it.isNotBlank() } ?: tell(say(R.string.chosen_font_not_ready_load_again))
    }
    fun wordPage(fontId:String,glyph:QuranGlyphWord?):Int?=when(fontId) {
        "qcf-v1" -> glyph?.pageV1?.takeIf { it in 1..604 }
        "qcf-v2","qcf-v4" -> glyph?.pageV2?.takeIf { it in 1..604 }
        else -> null
    }
    fun fontFile(context:Context,id:String,page:Int?=null,palette:Int=0):File {
        require(needsSourceGlyphs(id))
        if(isPageFont(id))requireTold(page in 1..604) { say(R.string.chosen_font_not_ready_load_again) }
        return File(context.applicationContext.filesDir,"quran-fonts-v1/$id-${page ?: 0}${if(palette==1)"-dark" else ""}.ttf")
    }
    /** The font of the Mushaf of Warsh. Its words are drawn by [com.ruttilat.studio.data.mushaf.WarshInk]; the font itself gives the spaces their size. */
    fun warsh(context: Context): Typeface = cached.getOrLoad("warsh") {
        checkNotNull(ResourcesCompat.getFont(context.applicationContext, R.font.uthmanic_warsh)) { "The Warsh typeface could not be loaded." }
    }
    fun typeface(context: Context, id: String, page:Int?=null,textColor:Long=0xFFFFFFFF): Typeface {
        unavailableReason(id)?.let { error(it) }
        if(needsSourceGlyphs(id)) {
            val r=(textColor shr 16 and 255)/255.0;val g=(textColor shr 8 and 255)/255.0;val b=(textColor and 255)/255.0
            val palette=if(id=="qcf-v4" && .2126*r+.7152*g+.0722*b>=.5)1 else 0
            val file=fontFile(context,id,page,palette)
            checkTold(file.isFile && file.length()>0) { say(R.string.font_not_device_load_once_with) }
            return cached.getOrLoad("$id-${page ?: 0}-$palette") { Typeface.createFromFile(file) }
        }
        val option = options.firstOrNull { it.id == id } ?: options.first()
        return cached.getOrLoad(option.id) {
            checkNotNull(ResourcesCompat.getFont(context.applicationContext, option.resource)) {
                "The bundled Quran typeface could not be loaded: ${option.id}"
            }
        }
    }
}
