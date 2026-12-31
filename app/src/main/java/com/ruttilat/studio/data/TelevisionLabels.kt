package com.ruttilat.studio.data

/**
 * The name of the reciter on the television, what the entrance and the exit of the verses leave alone, each by itself, and how the word that is
 * recited stands out. Without [words] it does so as in the look of the television.
 */
data class TelevisionLabels(val reciter: Boolean = false, val pinned: Set<String> = emptySet(), val words: String? = null) {
    fun on(project: StudioProject): StudioProject = project.copy(metadataDisplay = project.metadataDisplay.copy(showReciter = reciter, reciterPosition = "with-metadata", pinned = pinned, periods = pinned.associateWith { PinPeriod(PinPeriod.FILM) }).standingFrom(null),
        textEffects = if (words == null) project.textEffects else project.textEffects.copy(wordStyle = words), verseEffects = if (words == null) project.verseEffects else project.verseEffects.mapValues { it.value.copy(wordStyle = words) })

    companion object {
        /** Before each thing was pinned by itself, one switch kept the details and the name still. */
        val together: Set<String> = SceneParts.details.toSet() + SceneParts.RECITER + SceneParts.DIVIDER
    }
}
