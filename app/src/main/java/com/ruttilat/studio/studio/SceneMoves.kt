package com.ruttilat.studio.studio

import com.ruttilat.studio.data.changedAt
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import com.ruttilat.studio.data.MetadataDisplay
import com.ruttilat.studio.data.PartPlace
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.StudioFrame
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.VerseStyle
import com.ruttilat.studio.data.defaultVerseStyle
import com.ruttilat.studio.data.withVerseStyle

/** Where everything that is written stands in one frame, in parts of the scene: what lies under the verses, and what has a place of its own. */
internal class SceneMap(val under: Map<String, RectF>, val apart: Map<String, RectF>, val versesTop: Float) {
    fun of(part: String): RectF? = apart[part] ?: under[part]

    companion object {
        fun of(context: Context, project: StudioProject, surah: String, frame: StudioFrame): SceneMap {
            val scene = project.copy(exportResolution = project.previewResolution)
            val sheet = SceneRenderer.layOut(context, scene, surah, frame)
            val point = createBitmap(1, 1)
            return try { SceneMap(sheet.underBounds(Canvas(point)), sheet.apartBounds(), sheet.versesTop / SceneRenderer.dimensions(scene).second) } finally { point.recycle() }
        }
    }
}

/** What stands under the verses in the order of the page and goes where they go. */
internal fun StudioProject.partsUnderVerses(): Set<String> = buildSet {
    if ((translationEnabled || verseStyles.values.any { it.translationEnabled }) && SceneParts.TRANSLATION !in metadataDisplay.places) add(SceneParts.TRANSLATION)
    if (metadataDisplay.detailsPosition == "with-verse") addAll(partsOfTheLine())
}
/** The details that share one line, with the name under them where it is a part of it. */
internal fun StudioProject.partsOfTheLine(): Set<String> = metadataDisplay.run {
    SceneParts.details.filterTo(linkedSetOf()) { it !in places && shows(it) }.also { if (showReciter && reciterPosition == "with-metadata") it += SceneParts.RECITER }
}

/** Puts the middle of a thing at a point of the scene. [grown] is how much larger the verses draw what lies under them. */
internal fun MetadataDisplay.standing(part: String, x: Float, y: Float, grown: Float = 1f): MetadataDisplay {
    val (right, down) = x.coerceIn(0f, 1f) to y.coerceIn(0f, 1f)
    fun size(value: Float) = (value * grown).coerceIn(PartPlace.SIZES)
    return when (part) {
        SceneParts.RECITER -> copy(reciterPosition = "custom", reciterX = right, reciterY = down, reciterFontSize = size(reciterFontSize))
        in SceneParts.placed -> placed(part, (places[part] ?: PartPlace(size = size(metadataFontSize))).copy(position = PartPlace.CUSTOM, x = right, y = down))
        else -> copy(detailsPosition = "custom", metadataX = right, metadataY = down, metadataFontSize = size(metadataFontSize), reciterFontSize = if (reciterPosition == "with-metadata") size(reciterFontSize) else reciterFontSize)
    }
}

private fun StudioProject.styles(change: (VerseStyle) -> VerseStyle): StudioProject = withVerseStyle(change(defaultVerseStyle())).copy(verseStyles = verseStyles.mapValues { change(it.value) })

/**
 * Only what is held moves. A thing that lies under the verses and is held without them leaves their column, and when the verses are held alone everything
 * under them does. Nothing is seen to change by it: each keeps the place and the size it has, and the verses keep theirs without it.
 */
internal fun StudioProject.loosened(held: Set<String>, measure: (StudioProject) -> SceneMap): StudioProject {
    val under = partsUnderVerses()
    val free = (if ("verse" in held) under - held else under.intersect(held)) + if (metadataDisplay.detailsPosition == "with-verse") emptySet() else partsOfTheLine().intersect(held)
    val corners = held.filterTo(hashSetOf()) { part -> metadataDisplay.places[part]?.let { it.position != PartPlace.CUSTOM } == true || part == SceneParts.RECITER && metadataDisplay.reciterPosition in PartPlace.corners }
    if (free.isEmpty() && corners.isEmpty()) return this
    val before = measure(this)
    val grown = defaultVerseStyle().textScale
    val display = (free + corners).fold(metadataDisplay) { now, part -> before.of(part)?.let { box -> now.standing(part, box.centerX(), box.centerY(), if (part in under) grown else 1f).keeping(part, part !in held) } ?: now }
    val apart = copy(metadataDisplay = display).let { now -> if (SceneParts.TRANSLATION in free && grown != 1f) now.styles { it.copy(translationFontSize = (it.translationFontSize * grown).coerceIn(10f, 40f)) } else now }
    if (free.none { it in under }) return apart
    val lift = before.versesTop - measure(apart).versesTop
    return apart.styles { it.copy(textY = (it.textY + lift * it.textScale).coerceIn(-4f, 4f)) }
}

/** Moves everything that is held but the verses by the same way, and makes it larger or smaller. */
internal fun StudioProject.movedBeside(held: Set<String>, dx: Float, dy: Float, zoom: Float, timeMs: Long = 0, turn: Float = 0f): StudioProject {
    fun size(value: Float) = (value * zoom).coerceIn(PartPlace.SIZES)
    val display = held.fold(metadataDisplay) { before, part ->
        val now = before.keeping(part, false)
        val place = now.places[part]
        when {
            part == SceneParts.RECITER && now.reciterPosition == "custom" -> now.standing(part, now.reciterX + dx, now.reciterY + dy).copy(reciterFontSize = size(now.reciterFontSize))
            place?.position == PartPlace.CUSTOM -> now.standing(part, place.x + dx, place.y + dy).let { it.placed(part, it.places.getValue(part).copy(size = size(place.size))) }
            else -> now
        }
    }
    val moved = copy(metadataDisplay = display, mediaLayers = mediaLayers.map { layer -> if (layer.id !in held || layer.locked || !layer.visible || layer.needsRelink) layer
        else layer.changedAt(timeMs) { it.copy(x = (it.x + dx).coerceIn(-4f, 4f), y = (it.y + dy).coerceIn(-4f, 4f), scale = (it.scale * zoom).coerceIn(.1f, 8f), turn = (it.turn + turn).coerceIn(-1080f, 1080f)) } })
    return if (SceneParts.TRANSLATION in held && SceneParts.TRANSLATION in display.places && zoom != 1f) moved.styles { it.copy(translationFontSize = (it.translationFontSize * zoom).coerceIn(10f, 40f)) } else moved
}
