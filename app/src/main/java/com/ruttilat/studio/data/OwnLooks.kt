package com.ruttilat.studio.data

/**
 * A look a person kept from a project: everything that is seen and nothing of the verses, their reader or their sound. It is held as a small
 * project, so the same strict reader opens it that opens the projects.
 */
internal fun StudioProject.asLook(id: String, name: String): StudioProject = StudioProject(
    id = id, title = name.trim().take(60), surahId = 1, startAyah = 1, endAyah = 1, riwayah = riwayah, includeRecitation = false,
    shape = shape, background = background, backgroundImageUri = backgroundImageUri, backgroundVideoUri = backgroundVideoUri, backgroundSettings = backgroundSettings, backgroundNeedsRelink = backgroundNeedsRelink,
    textEffects = textEffects, metadataDisplay = metadataDisplay.standingFrom(null).let { shown -> shown.copy(periods = shown.periods.filterValues { it.kind != PinPeriod.OWN }) }, maxLines = maxLines,
    // Only what is there from the beginning to the end belongs to a look, such as the name of a page or its sign.
    mediaLayers = mediaLayers.filter { it.kind != "video" && it.startMs == 0L && it.endAtProjectEnd }.map { it.copy(endMs = 1) },
).withVerseStyle(defaultVerseStyle()).let { look -> look.copy(layerOrder = resolvedLayerOrder().filter { id -> id == "verse" || look.mediaLayers.any { it.id == id } }) }

/** Dresses a project in a look. Its verses, reader, sound, division and translation stay its own, and so do the clips that were laid in it. */
internal fun StudioProject.wearing(look: StudioProject, others: List<StudioProject> = emptyList()): StudioProject {
    val worn = (others + look).flatMapTo(hashSetOf()) { one -> one.mediaLayers.map { it.id } }
    val seen = look.defaultVerseStyle()
    fun VerseStyle.dressed() = seen.copy(fontId = if (look.riwayah == riwayah) seen.fontId else fontId, translationEnabled = translationEnabled, translationResourceId = translationResourceId,
        translationMode = translationMode, wordLimitEnabled = wordLimitEnabled, maxWordsPerFrame = maxWordsPerFrame, mergeVerses = mergeVerses)
    val own = mediaLayers.filter { it.id !in worn }
    val brought = look.mediaLayers.map { it.copy(endMs = durationMs()) }
    val here = frames.firstOrNull()?.words?.firstOrNull()?.let { "${it.ayahNumber}:${it.wordIndex}" }
    val under = look.resolvedLayerOrder().takeWhile { it != "verse" }
    return withVerseStyle(defaultVerseStyle().dressed()).copy(
        shape = look.shape, background = look.background, backgroundImageUri = look.backgroundImageUri, backgroundVideoUri = look.backgroundVideoUri,
        backgroundSettings = look.backgroundSettings, backgroundNeedsRelink = look.backgroundNeedsRelink, textEffects = look.textEffects, verseEffects = emptyMap(), verseStyles = verseStyles.mapValues { (_, style) -> style.dressed() },
        metadataDisplay = look.metadataDisplay.standingFrom(here),
        mediaLayers = own + brought,
        layerOrder = under + resolvedLayerOrder().filter { id -> id == "verse" || own.any { it.id == id } } + (look.resolvedLayerOrder() - under.toSet() - "verse"),
    )
}

/** Whether nothing would change if the project put the look on now. */
internal fun StudioProject.wears(look: StudioProject): Boolean = wearing(look) == this
