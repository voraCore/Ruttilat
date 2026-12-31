package com.ruttilat.studio.data

import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import java.util.UUID

data class Surah(
    val id: Int,
    /** As the publisher writes it in Arabic. */
    val publishedName: String,
    val englishName: String,
    val ayahCount: Int,
    val revelation: String,
) {
    /** In the language of the interface. */
    val name: String get() = MushafStructure.surahName(id)
}

data class Verse(
    val surahId: Int,
    val number: Int,
    val text: String,
    val page: Int = 0,
    val juz: Int = 0,
    val hizb: Int = 0,
    val rub: Int = 0,
    val ruku: Int = 0,
    val manzil: Int = 0,
    val riwayah: Riwayah = Riwayah.HAFS,
)

internal fun Verse.publisherTokens(): List<String> =
    if (riwayah == Riwayah.HAFS) quranPublisherTokens(surahId, number, text) else quranWordTokens(text)

/** The proportions of a video, as the places it is shown in ask for them. */
enum class FrameShape(val stored: String, val wide: Int, val tall: Int) {
    PORTRAIT("portrait", 9, 16), POST("post", 4, 5), SQUARE("square", 1, 1), LANDSCAPE("landscape", 16, 9);

    val ratio: Float get() = wide.toFloat() / tall

    companion object {
        fun of(portrait: Boolean) = if (portrait) PORTRAIT else LANDSCAPE
        fun from(value: String?): FrameShape? = entries.firstOrNull { it.stored == value }
    }
}

data class StudioProject(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val surahId: Int,
    val startAyah: Int,
    val endAyah: Int,
    val secondsPerVerse: Int = 5,
    val shape: FrameShape = FrameShape.PORTRAIT,
    val background: Long = 0xFF000000,
    val textColor: Long = 0xFFF8F3E8,
    val fontSize: Float = 30f,
    val reciterId: Int = 7,
    val audioUri: String? = null,
    val includeRecitation: Boolean = true,
    val backgroundImageUri: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val fontId: String = QuranFonts.DEFAULT_ID,
    val backgroundVideoUri: String? = null,
    val mediaLayers: List<StudioMedia> = emptyList(),
    val frames: List<StudioFrame> = emptyList(),
    val mergeVerses: Boolean = false,
    val maxWordsPerFrame: Int = 6,
    val timingAudioUri: String? = null,
    val timingOffsetMs: Long = 0,
    val timingSource: String = "manual",
    val textX: Float = 0f,
    val textY: Float = 0f,
    val textScale: Float = 1f,
    val includeBasmalah: Boolean = true,
    val wordLimitEnabled: Boolean = true,
    val textEffects: TextEffects = TextEffects(),
    val verseEffects: Map<Int, TextEffects> = emptyMap(),
    val backgroundSettings: BackgroundSettings = BackgroundSettings(),
    val translationEnabled: Boolean = false,
    val translationResourceId: Int? = null,
    val translationFontSize: Float = 18f,
    val translationColor: Long = 0xFFE6E9E3,
    val metadataDisplay: MetadataDisplay = MetadataDisplay(),
    val verseAnnotations: Map<Int, VerseAnnotation> = emptyMap(),
    val verseStyles: Map<Int, VerseStyle> = emptyMap(),
    val maxLines: Int = 0,
    val verseNumberStyle: String = "auto",
    val translationMode: String = "ayah",
    val previewResolution: Int = 720,
    val exportResolution: Int = 1080,
    val exportFrameRate: Int = 30,
    val leadInMs: Long = 0,
    val tailOutMs: Long = 0,
    val sourceAudioPages: List<SourceAudioPage> = emptyList(),
    val sourceAudioManifestKey: String? = null,
    /** Every recording on the device that this project asked for, whether it plays it now or is about to replace it. */
    val heldAudio: Set<String> = emptySet(),
    val sourceAudioComplete: Boolean = true,
    val sourceLayoutFrames: List<StudioFrame> = emptyList(),
    val sourceMode: ProjectSourceMode = ProjectSourceMode.QURAN_COM,
    val reciterDisplayName: String = "",
    val layerOrder: List<String> = emptyList(),
    val textLayerVisible: Boolean = true,
    val textLayerLocked: Boolean = false,
    val backgroundNeedsRelink: Boolean = false,
    val studioReciter: StudioReciter? = null,
    val usesQuaTiming: Boolean = false,
    val requireWordTiming: Boolean = false,
    /** The narration of the text and of every recitation this project may use. It never changes after the project is made. */
    val riwayah: Riwayah = Riwayah.HAFS,
    /** The times this person gave the words of some verses, for the recording the project plays. Zero is the basmalah. */
    val handTiming: Map<Int, List<WordClock>> = emptyMap(),
    /** How the translation of a verse is divided and what each piece of it follows. The text is not kept here. Zero is the basmalah. */
    val meaningTiming: Map<Int, MeaningTiming> = emptyMap(),
    /** The words as their publisher times them, without the silence before them. Read with the recording and never stored. */
    val sourceWords: List<TimedWord> = emptyList(),
    val repeats: String = Repeats.LINE,
    val repeatLook: String = Repeats.NONE,
    /** Set where the video is made of a recording without times: nothing of the verses is written then. */
    val sound: ProjectSound? = null,
    /** What is done to the voice in this video, and the sounds beside it. */
    val mix: SoundMix = SoundMix(),
) {
    val portrait: Boolean get() = shape != FrameShape.LANDSCAPE
    /** A basmalah of its own stands before the first verse. */
    val opensWithBasmalah: Boolean get() = includeBasmalah && startAyah == 1 && riwayah.basmalahApart(surahId)
}

