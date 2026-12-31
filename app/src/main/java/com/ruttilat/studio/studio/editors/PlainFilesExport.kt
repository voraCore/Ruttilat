package com.ruttilat.studio.studio.editors

import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TimingFiles

/** Captions, markers and data in formats that belong to no one program, for every program that has no project here. */
internal object PlainFilesExport : PackageExport {
    override val id = "files"
    override val label = R.string.files_for_any_program
    override val about = R.string.files_for_any_program_about
    override val guide = R.raw.timing_guide
    override val writtenFor = "SRT, ASS v4.00+, WebVTT, LRC, Audacity, Audition, REAPER, EDL, JSON, CSV"
    override val place = EditorPlace.FILES
    override val lays = emptyList<LaidText>()

    /** Captions hold words and times. Their look belongs to the program that shows them. */
    override fun leftBehind(project: StudioProject, carried: Carried): List<Int> = pictureLeftBehind(project) + R.string.look_and_motions_of_text

    override fun files(m: ExportMaterial): List<Pair<String, ByteArray>> = buildList {
        val r = m.r
        fun put(path: String, text: String) { add(path to text.toByteArray(Charsets.UTF_8)) }
        put("captions/verses.srt", TimingFiles.versesSrt(r)); put("captions/frames.srt", TimingFiles.framesSrt(r)); put("captions/words.srt", TimingFiles.wordsSrt(r))
        if (r.meaning.isNotEmpty()) { put("captions/translation.srt", TimingFiles.translationSrt(r)); put("captions/verses-and-translation.srt", TimingFiles.togetherSrt(r)); put("data/translation.csv", TimingFiles.translationCsv(r)) }
        put("karaoke/karaoke.ass", TimingFiles.ass(r, m.width)); put("karaoke/karaoke.vtt", TimingFiles.vtt(r)); put("karaoke/karaoke.lrc", TimingFiles.lrc(r))
        for ((part, words) in listOf("verses" to false, "words" to true)) {
            put("markers/audacity-$part.txt", TimingFiles.audacity(r, words)); put("markers/audition-$part.csv", TimingFiles.audition(r, words))
            put("markers/reaper-$part.csv", TimingFiles.reaper(r, words)); put("markers/resolve-$part.edl", TimingFiles.resolve(r, words))
        }
        put("data/timing.json", TimingFiles.json(r, m.sound)); put("data/timing.csv", TimingFiles.csv(r))
    }
}
