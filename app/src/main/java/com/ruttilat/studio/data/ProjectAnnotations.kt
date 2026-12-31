package com.ruttilat.studio.data

import android.content.Context
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.VerseMap

/** Hydrates source-only annotations; the project file contains references and preferences only. */
suspend fun prepareProjectAnnotations(context: Context, project: StudioProject, repo: QuranRepository): Map<Int, VerseAnnotation> {
    repo.ensureChapter(project.surahId)
    val hasPrefix=project.opensWithBasmalah
    if(hasPrefix)repo.ensureBasmalah()
    val info=annotations(repo,project.surahId).toMutableMap()
    if(hasPrefix) info[0]=VerseAnnotation()
    val glyphs=QuranFontRepository(context).prepare(project,repo)
    glyphs.forEach { (ayah,value) -> info[ayah]=(info[ayah] ?: VerseAnnotation()).copy(wordGlyphs=value.wordGlyphs) }
    val selected=(project.startAyah..project.endAyah).toMutableList().apply { if(hasPrefix)add(0) }
    val source=QuranTranslationRepository(context)
    val translations=mutableMapOf<Pair<Int,Int>,Map<Int,String>>()
    val words=mutableMapOf<Int,Map<Int,Map<Int,String>>>()
    for(ayah in selected) {
        val style=project.styleForAyah(ayah)
        if(!style.translationEnabled)continue
        val chapter=if(ayah==0)1 else project.surahId
        // Translations are published under the numbers of Hafs, so another narration asks for the verses that hold the same words.
        val numbers=if(ayah==0)1..1 else VerseMap.convert(AyahRef(chapter,ayah),project.riwayah,Riwayah.HAFS)
        val old=info[ayah] ?: VerseAnnotation()
        if(style.translationMode=="words" && project.riwayah==Riwayah.HAFS) {
            val meanings=words[chapter] ?: source.fetchWordTranslations(chapter).also { words[chapter]=it }
            info[ayah]=old.copy(wordTranslations=meanings[numbers.first].orEmpty(),wordTranslationLanguage="english")
        } else {
            val id=style.translationResourceId ?: tell(say(R.string.choose_verse_translation_from_quran_com))
            val text=translations[id to chapter] ?: source.chapter(id,chapter).also { translations[id to chapter]=it }
            info[ayah]=old.copy(translation=numbers.joinToString(" ") { text.getValue(it) })
        }
    }
    return info
}
