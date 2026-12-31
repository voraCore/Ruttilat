package com.ruttilat.studio.data

/** What stands behind the verses on the television: a scene Ruttilat draws, one colour when there is no scene, or one picture or video from the device. */
data class TelevisionBackground(val scene: String = "lattice", val picture: String? = null, val video: String? = null, val color: Long = BLACK) {
    val own: Boolean get() = picture != null || video != null

    /** What another device can show too: a picture or video of this one stays with it. */
    val portable: TelevisionBackground get() = copy(picture = null, video = null)

    /** Only what is behind the words changes, and the colours that are read over it. Letters, size, motion and division stay. */
    fun behind(project: StudioProject): StudioProject {
        val look = StudioLook.all.firstOrNull { it.scene == scene && it.air == "none" && it.arrangement.isEmpty() } ?: StudioLook.all.firstOrNull { it.scene == scene } ?: StudioLook.all.first()
        val page = StudioLook.all.first { it.scene == "paper" }
        // Dark letters on a light colour, as on the light page.
        val letters = if (!own && scene == "none" && light(color)) page else look
        val ink = if (own) StudioLook.bright else letters.ink
        val soft = if (own) StudioLook.bright else letters.soft
        fun VerseStyle.over() = copy(textColor = ink, translationColor = soft)
        fun TextEffects.over() = copy(wordColor = if (own) StudioLook.gold else letters.effects.wordColor, shadowStrength = if (own) 2f else letters.effects.shadowStrength, shadowRadius = if (own) 6f else letters.effects.shadowRadius,
            shadowDx = 0f, shadowDy = if (own) 2f else letters.effects.shadowDy, shadowColor = if (own) 0xAA000000 else letters.effects.shadowColor)
        return project.withVerseStyle(project.defaultVerseStyle().over()).copy(
            verseStyles = project.verseStyles.mapValues { it.value.over() }, textEffects = project.textEffects.over(), verseEffects = project.verseEffects.mapValues { it.value.over() },
            metadataDisplay = project.metadataDisplay.copy(metadataColor = soft), background = if (scene == "none") color else look.background,
            backgroundImageUri = picture, backgroundVideoUri = video, backgroundNeedsRelink = false,
            // A film behind the recitation is always silent.
            backgroundSettings = if (own) BackgroundSettings(dim = .35f, moving = video == null) else BackgroundSettings(scene = look.scene, moving = look.moving, dim = look.dim))
    }

    companion object {
        const val BLACK = 0xFF000000L
        private fun light(color: Long): Boolean = ((color shr 16 and 0xFF) * 299 + (color shr 8 and 0xFF) * 587 + (color and 0xFF) * 114) / 1000 > 150
    }
}
