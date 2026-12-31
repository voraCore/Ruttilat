package com.ruttilat.studio.data

import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.WarshTables

/** Canonical verse counts used to validate Quran.com responses and saved word references. */
internal object QuranStructure {
    private val ayahCounts = intArrayOf(
        7, 286, 200, 176, 120, 165, 206, 75, 129, 109, 123, 111, 43, 52, 99, 128, 111, 110, 98,
        135, 112, 78, 118, 64, 77, 227, 93, 88, 69, 60, 34, 30, 73, 54, 45, 83, 182, 88, 75,
        85, 54, 53, 89, 59, 37, 35, 38, 29, 18, 45, 60, 49, 62, 55, 78, 96, 29, 22, 24, 13,
        14, 11, 11, 18, 12, 12, 30, 52, 52, 44, 28, 28, 20, 56, 40, 31, 50, 40, 46, 42, 29,
        19, 36, 25, 22, 17, 19, 26, 30, 20, 15, 21, 11, 8, 8, 19, 5, 8, 8, 11, 11, 8, 3, 9,
        5, 4, 7, 3, 6, 3, 5, 4, 5, 6,
    )

    fun ayahCount(surahId: Int, riwayah: Riwayah = Riwayah.HAFS): Int = (if (riwayah == Riwayah.WARSH) WarshTables.ayahCounts else ayahCounts).getOrNull(surahId - 1) ?: 0

    const val MAX_TIMELINE_MS = 86_400_000L
    const val MAX_FRAMES = 20_000
    const val MAX_WORDS = 100_000
    const val MAX_MEDIA = 1_000

    fun isValid(project: StudioProject): Boolean =
        validId(project.id) &&
            project.title.isNotBlank() && project.title.length <= 500 &&
            project.startAyah in 1..ayahCount(project.surahId, project.riwayah) &&
            project.endAyah in project.startAyah..ayahCount(project.surahId, project.riwayah) &&
            project.secondsPerVerse in 1..60 && project.fontSize.isFinite() &&
            project.fontSize in 12f..120f && project.updatedAt >= 0 &&
            project.defaultVerseStyle().valid() && project.verseStyles.size<=287 && project.verseStyles.all { (ayah,style) -> ayah in 0..ayahCount(project.surahId, project.riwayah) && style.valid() } &&
            project.leadInMs in 0..10000 && project.tailOutMs in 0..10000 &&
            project.exportResolution in setOf(720,1080,1440,2160) && project.exportFrameRate in setOf(30,60) && project.previewResolution in setOf(360,720,1080) &&
            project.background in 0..0xFFFFFFFFL && project.textColor in 0..0xFFFFFFFFL &&
            project.fontId.isNotBlank() && project.fontId.length <= 64 &&
            project.maxWordsPerFrame in 1..100 && project.timingOffsetMs in 0..MAX_TIMELINE_MS &&
            project.timingSource.isNotBlank() && project.timingSource.length <= 64 &&
            validUri(project.audioUri) && validUri(project.backgroundImageUri) &&
            validUri(project.backgroundVideoUri) && validUri(project.timingAudioUri) &&
            validPosition(project.textX) && validPosition(project.textY) && validScale(project.textScale) &&
            project.mediaLayers.size <= MAX_MEDIA && project.mediaLayers.all(::validMedia) &&
            project.mediaLayers.map { it.id }.distinct().size == project.mediaLayers.size && validFrames(project) && validHandTiming(project.handTiming, ayahCount(project.surahId, project.riwayah)) && validMeaningTiming(project.meaningTiming, ayahCount(project.surahId, project.riwayah)) && validAppearance(project) && validSourceAssets(project)

    internal fun validHandTiming(hand: Map<Int, List<WordClock>>, verses: Int): Boolean = hand.size <= verses + 1 && hand.all { (ayah, clocks) ->
        ayah in 0..verses && clocks.size in 1..1000 && clocks.fitsText(clocks.maxOf { it.word }) && clocks.first().startMs >= -MAX_TIMELINE_MS && clocks.all { it.endMs <= MAX_TIMELINE_MS }
    }

    private fun validSourceAssets(p:StudioProject):Boolean {
        val known=p.mediaLayers.map { it.id }.toSet()+"verse"
        val m=p.metadataDisplay
        return p.studioReciter?.isValid() != false && p.reciterDisplayName.length<=500 && p.sourceAudioPages.size<=1000 &&
            p.sourceAudioPages.all { it.key.matches(Regex("[a-f0-9]{64}")) && (it.uri.isEmpty() || validUri(it.uri)) &&
                validTime(it.startMs,it.startMs+it.durationMs) && it.preludeEndMs in 0..it.durationMs &&
                it.istiadhaEndMs in 0..it.preludeEndMs && it.istiadhaStartMs in 0..it.istiadhaEndMs } &&
            p.sourceAudioPages.map { it.key to it.startMs }.distinct().size==p.sourceAudioPages.size &&
            p.heldAudio.size<=4000 && p.heldAudio.all { it.matches(Regex("[a-f0-9]{64}")) } &&
            (p.sourceAudioManifestKey==null || p.sourceAudioManifestKey.length in 1..200) &&
            p.sourceLayoutFrames.size<=MAX_FRAMES && (p.sourceLayoutFrames.isEmpty() || validFrames(p.copy(frames=p.sourceLayoutFrames))) &&
            p.layerOrder.size<=known.size && p.layerOrder.distinct().size==p.layerOrder.size && p.layerOrder.all { it in known } &&
            m.reciterPosition in setOf("with-metadata","top-left","top-right","bottom-left","bottom-right","custom") &&
            m.detailsPosition in setOf("with-verse","top-left","top-right","bottom-left","bottom-right","custom") && m.pinned.all { it in SceneParts.all } && m.periods.all { (part,p) -> part in SceneParts.all && p.kind in PinPeriod.kinds && p.startMs >= 0 && p.endMs >= p.startMs } &&
            listOfNotNull(m.detailsFrom,m.reciterFrom,m.dividerFrom).all { it.matches(Regex("\\d{1,3}:\\d{1,4}")) } &&
            listOf(m.reciterX,m.reciterY,m.metadataX,m.metadataY).all { it.isFinite() && it in 0f..1f } &&
            m.shapes.all { (part,s) -> part in SceneParts.lettered && s.valid } && m.places.all { (part,p) -> part in SceneParts.placed && p.valid } && m.formats.all { (part,f) -> f in PartFormat.of(part) } && p.sound?.valid != false && listOf(m.reciterFontSize,m.metadataFontSize).all { it.isFinite() && it in PartPlace.SIZES } && m.metadataColor in 0..0xFFFFFFFFL && m.colors.all { (part, color) -> part in SceneParts.coloured && color in 0..0xFFFFFFFFL }
    }

    private fun edge(e: LetterEdges) = e.strokeWidth.isFinite() && e.strokeWidth in 0f..20f && e.strokeColor in 0..0xFFFFFFFFL &&
        e.shadowRadius.isFinite() && e.shadowRadius in 0f..40f && e.shadowDx.isFinite() && e.shadowDx in -40f..40f && e.shadowDy.isFinite() && e.shadowDy in -40f..40f && e.shadowColor in 0..0xFFFFFFFFL &&
        e.strokeSoftness.isFinite() && e.strokeSoftness in 0f..1f && e.shadowStrength.isFinite() && e.shadowStrength in 1f..5f && e.shadowSpread.isFinite() && e.shadowSpread in 0f..20f &&
        e.ground.run { kind in Ground.kinds && color in 0..0xFFFFFFFFL && listOf(strength, round).all { it.isFinite() && it in 0f..1f } && room.isFinite() && room in 0f..3f }

    private fun validAppearance(p: StudioProject): Boolean {
        fun effect(e: TextEffects) = e.fadeInMs in 0..10000 && e.fadeOutMs in 0..10000 && e.entranceDurationMs in 0..10000 && edge(e.edges) &&
            e.entrance in TextEffects.entrances && e.wordStyle in TextEffects.wordStyles && e.wordColor in 0..0xFFFFFFFFL
        val b = p.backgroundSettings
        return effect(p.textEffects) && p.metadataDisplay.edges.all { (part, e) -> part in SceneParts.edged && edge(e) } && p.verseEffects.size <= 287 && p.verseEffects.all { (ayah, e) -> ayah in 0..ayahCount(p.surahId, p.riwayah) && effect(e) } &&
            listOf(b.cropLeft,b.cropTop,b.cropRight,b.cropBottom).all { it.isFinite() && it in 0f..1f } && b.cropRight - b.cropLeft >= .01f && b.cropBottom - b.cropTop >= .01f &&
            b.scale.isFinite() && b.scale in .25f..8f && b.offsetX.isFinite() && b.offsetX in -2f..2f && b.offsetY.isFinite() && b.offsetY in -2f..2f &&
            b.rotationDegrees in setOf(0,90,180,270) && b.fit in setOf("cover","contain") && b.videoStartMs in 0..MAX_TIMELINE_MS &&
            (b.videoEndMs == null || b.videoEndMs in (b.videoStartMs+1)..MAX_TIMELINE_MS) && b.videoVolume.isFinite() && b.videoVolume in 0f..1f &&
            b.scene.length <= 24 && b.air.length <= 24 && b.dim.isFinite() && b.dim in 0f..1f && b.soft.isFinite() && b.soft in 0f..1f && listOf(b.light, b.contrast, b.colour, b.warmth).all { it.isFinite() && it in -1f..1f } && listOf(b.edges, b.grain, b.reach).all { it.isFinite() && it in 0f..1f } && b.camera in CameraWay.all && p.mix.valid &&
            (p.translationResourceId == null || p.translationResourceId > 0) && p.translationFontSize.isFinite() && p.translationFontSize in 10f..40f && p.translationColor in 0..0xFFFFFFFFL
    }

    private fun validFrames(project: StudioProject): Boolean {
        val frames = project.frames
        if (frames.size > MAX_FRAMES || frames.sumOf { it.words.size.toLong() } > MAX_WORDS) return false
        if (frames.map { it.id }.distinct().size != frames.size) return false
        return frames.all { frame ->
            validId(frame.id) && validTime(frame.startMs, frame.endMs) && frame.words.size in 1..1000 && frame.span?.let { it.valid && it.toAyah <= project.endAyah } != false &&
                frame.words.all { word ->
                    val verseInRange = word.ayahNumber in project.startAyah..project.endAyah ||
                        (word.ayahNumber == 0 && project.startAyah == 1 && project.riwayah.basmalahApart(project.surahId) && word.wordIndex in 1..4)
                    word.surahId == project.surahId && verseInRange &&
                        // Stored projects contain keys/times with empty text until online hydration.
                        word.wordIndex in 1..1000 && word.text.length <= 512 &&
                        validTime(word.startMs, word.endMs) && word.startMs >= frame.startMs && word.endMs <= frame.endMs
                } && frame.words.zipWithNext().all { (a, b) -> b.startMs >= a.startMs }
        } && frames.zipWithNext().all { (a, b) -> b.startMs >= a.startMs }
    }

    const val MAX_LAYER_TEXT = 300
    private fun validMedia(media: StudioMedia): Boolean =
        validId(media.id) && (media.words != null || media.needsRelink || media.uri.isNotBlank()) && (media.uri.isBlank() || validUri(media.uri)) &&
            (media.kind == "text") == (media.words != null) && media.words?.let { it.text.isNotBlank() && it.text.length <= MAX_LAYER_TEXT && it.shape.valid && edge(it.edges) } != false &&
            media.kind in setOf("image", "video", "audio", "text") && media.name.length <= 500 &&
            validTime(media.startMs, media.endMs) && validPosition(media.x) && validPosition(media.y) &&
            validScale(media.scale) && media.opacity.isFinite() && media.opacity in 0f..1f && validTurn(media.turn) && media.corners.isFinite() && media.corners in 0f..1f &&
            media.enters in LayerMoves.all && media.leaves in LayerMoves.all && media.moveMs in 0..10_000 && media.keys.size <= LayerKey.MOST && media.keys.zipWithNext().all { (one, next) -> next.atMs > one.atMs } &&
            media.keys.all { it.atMs in 0..MAX_TIMELINE_MS && validPosition(it.x) && validPosition(it.y) && validScale(it.scale) && validTurn(it.turn) && it.opacity.isFinite() && it.opacity in 0f..1f && it.pace in LayerKey.paces }

    private fun validTurn(value: Float): Boolean = value.isFinite() && value in -1080f..1080f

    private fun validTime(start: Long, end: Long): Boolean = start >= 0 && end > start && end <= MAX_TIMELINE_MS
    private fun validPosition(value: Float): Boolean = value.isFinite() && value in -4f..4f
    private fun validScale(value: Float): Boolean = value.isFinite() && value in 0.1f..8f
    private fun validId(value: String): Boolean = value.isNotBlank() && value.length <= 200
    private fun validUri(value: String?): Boolean = value == null || value.length in 1..8192
}
