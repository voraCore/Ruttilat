package com.ruttilat.studio.data

/** Zero lets the text take the lines it needs. */
const val MAX_FRAME_LINES = 6

/** A limit saved outside the offered ones becomes automatic. */
internal fun frameLines(saved: Int): Int = if (saved in 1..MAX_FRAME_LINES) saved else 0

/** Rendering preferences, never source strings or translated Quran content. */
data class VerseStyle(
    val fontId: String = QuranFonts.DEFAULT_ID, val fontSize: Float = 30f, val textColor: Long = 0xFFF8F3E8,
    val textX: Float = 0f, val textY: Float = 0f, val textScale: Float = 1f,
    val maxLines: Int = 0, val verseNumberStyle: String = "auto",
    val translationEnabled: Boolean = false, val translationResourceId: Int? = null,
    val translationFontSize: Float = 18f, val translationColor: Long = 0xFFE6E9E3,
    val translationMode: String = "ayah", val wordLimitEnabled: Boolean = true,
    val maxWordsPerFrame: Int = 6, val mergeVerses: Boolean = false,
    /** Where what the reciter says again is written, and how it is told apart, by [Repeats]. */
    val repeats: String = Repeats.LINE, val repeatLook: String = Repeats.NONE,
)

/** What a reciter says again is never left out of the sound or the text. These are the ways it is shown. */
object Repeats {
    /** At the beginning of a new line that goes on with what follows, alone, under the first time on the same screen, or not written again: the marking goes back to it. */
    const val LINE = "line"; const val ALONE = "alone"; const val UNDER = "under"; const val BACK = "back"
    val ways = listOf(LINE, ALONE, UNDER, BACK)
    /** What is said again is coloured, lit, softened, or stays clear while the words around it are dimmed. */
    const val NONE = "none"; const val COLOUR = "colour"; const val GLOW = "glow"; const val SOFT = "soft"; const val FOCUS = "focus"
    val looks = listOf(NONE, COLOUR, GLOW, SOFT, FOCUS)
}

data class QuranGlyphWord(val codeV1: String = "", val codeV2: String = "", val pageV1: Int = 0,
    val pageV2: Int = 0, val qpcHafs: String = "", val indopak: String = "")

fun StudioProject.defaultVerseStyle() = VerseStyle(fontId,fontSize,textColor,textX,textY,textScale,maxLines,
    verseNumberStyle,translationEnabled,translationResourceId,translationFontSize,translationColor,
    translationMode,wordLimitEnabled,maxWordsPerFrame,mergeVerses,repeats,repeatLook)
fun StudioProject.styleForAyah(ayah: Int): VerseStyle = verseStyles[ayah] ?: defaultVerseStyle()
fun StudioProject.withVerseStyle(s: VerseStyle): StudioProject = copy(fontId=s.fontId,fontSize=s.fontSize,
    textColor=s.textColor,textX=s.textX,textY=s.textY,textScale=s.textScale,maxLines=s.maxLines,
    verseNumberStyle=s.verseNumberStyle,translationEnabled=s.translationEnabled,
    translationResourceId=s.translationResourceId,translationFontSize=s.translationFontSize,
    translationColor=s.translationColor,translationMode=s.translationMode,wordLimitEnabled=s.wordLimitEnabled,
    maxWordsPerFrame=s.maxWordsPerFrame,mergeVerses=s.mergeVerses,repeats=s.repeats,repeatLook=s.repeatLook)

fun VerseStyle.valid(): Boolean = fontId.isNotBlank() && fontId.length<=64 && fontSize.isFinite() && fontSize in 12f..120f &&
    textColor in 0..0xFFFFFFFFL && textX.isFinite() && textX in -4f..4f && textY.isFinite() && textY in -4f..4f &&
    textScale.isFinite() && textScale in .1f..8f && maxLines in 0..MAX_FRAME_LINES &&
    verseNumberStyle in setOf("auto","ornament","plain","parentheses","none") &&
    (translationResourceId==null || translationResourceId>0) && translationFontSize.isFinite() && translationFontSize in 10f..40f &&
    translationColor in 0..0xFFFFFFFFL && translationMode in setOf("ayah","words") && maxWordsPerFrame in 1..100 && repeats in Repeats.ways && repeatLook in Repeats.looks

/** Shift source frames without modifying the publisher's audio offsets. */
fun shiftFrames(frames: List<StudioFrame>, delta: Long): List<StudioFrame> = frames.map { f ->
    f.copy(startMs=f.startMs+delta,endMs=f.endMs+delta,words=f.words.map { it.copy(startMs=it.startMs+delta,endMs=it.endMs+delta) })
}

fun framesWithProjectRules(project: StudioProject, source: List<TimedWord>): List<StudioFrame> {
    if(source.isEmpty()) return emptyList()
    val result=mutableListOf<StudioFrame>()
    val global=project.defaultVerseStyle()
    fun style(ayah:Int)=project.verseStyles[ayah] ?: global
    var pending=mutableListOf<TimedWord>()
    fun flush() {
        if(pending.isEmpty())return
        val s=style(pending.first().ayahNumber)
        result += if(s.wordLimitEnabled) rebuildFrames(pending,s.maxWordsPerFrame,s.mergeVerses,s.repeats)
            else listOf(StudioFrame(words=pending.toList(),startMs=pending.first().startMs,endMs=pending.maxOf { it.endMs }))
        pending=mutableListOf()
    }
    source.forEach { word ->
        val prior=pending.lastOrNull()
        val currentStyle=style(word.ayahNumber)
        val previousStyle=style(prior?.ayahNumber ?: word.ayahNumber)
        if(prior!=null && (prior.surahId!=word.surahId || prior.ayahNumber!=word.ayahNumber) &&
            (!currentStyle.mergeVerses || !previousStyle.mergeVerses || !currentStyle.wordLimitEnabled || !previousStyle.wordLimitEnabled || currentStyle.repeats!=previousStyle.repeats || currentStyle.maxWordsPerFrame!=previousStyle.maxWordsPerFrame)) flush()
        pending+=word
    }
    flush(); return result
}
