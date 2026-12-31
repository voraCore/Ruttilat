package com.ruttilat.studio.data

import androidx.annotation.StringRes
import com.ruttilat.studio.R

/**
 * A finished look: letters, colours, the way the recited word is marked and the background. In all of them the words fade in and out where they
 * stand. It changes appearance only.
 * The verses, their division, the voice, the labels chosen and the user's own media stay as they are. A look that has places of its own for what is
 * written ([arrangement]) uses only what the tools of the editor offer, so a person can make the same by hand, change it and keep it.
 */
data class StudioLook(val id: String, @StringRes private val labelId: Int, val fontId: String, val fontSize: Float, val ink: Long, val scene: String,
    val effects: TextEffects, val dim: Float = 0f, val moving: Boolean = true, val soft: Long = ink, val background: Long = 0xFF000000, val air: String = "none",
    /** How this look lays what is written, by [SceneArrangement], and nothing where it leaves the places alone. */
    val arrangement: String = "", val veil: Float = .35f) {
    val label: String get() = say(labelId)

    fun dress(project: StudioProject): StudioProject {
        val own = project.backgroundImageUri != null || project.backgroundVideoUri != null || project.backgroundNeedsRelink
        val project = project.unarranged().let { if (arrangement.isEmpty()) it else it.arranged(arrangement, ink) }
        fun VerseStyle.dressed() = copy(fontId = this@StudioLook.fontId, fontSize = this@StudioLook.fontSize, textColor = ink, translationColor = soft)
        // Paper letters are dark, and only their own page is light enough for them.
        val letters = if (own && ink in dark) bright else ink
        return project.withVerseStyle(project.defaultVerseStyle().dressed().copy(textColor = letters, translationColor = if (own && soft in dark) bright else soft)).copy(
            verseStyles = project.verseStyles.mapValues { (_, style) -> style.dressed().copy(textColor = letters, translationColor = if (own && soft in dark) bright else soft) },
            textEffects = effects, verseEffects = emptyMap(),
            metadataDisplay = project.metadataDisplay.copy(metadataColor = if (own && soft in dark) bright else soft),
            background = if (own) project.background else background,
            backgroundSettings = if (own) project.backgroundSettings.copy(dim = maxOf(dim, veil), moving = moving, air = if (air == "none") project.backgroundSettings.air else air)
                else BackgroundSettings(scene = scene, moving = moving, dim = dim, air = air))
    }

    companion object {
        internal const val bright = 0xFFF8F3E8L
        private val dark = setOf(0xFF1E2C27L, 0xFF5A4322L)
        internal const val gold = 0xFFE6C27DL

        val all = listOf(
            StudioLook("khatim", R.string.khatim, "uthmanic", 34f, bright, "lattice", TextEffects(fadeInMs = 400, fadeOutMs = 300, wordStyle = "color", wordColor = gold), soft = 0xFFD9E5DC),
            StudioLook("corners", R.string.look_brackets, "uthmanic", 27f, 0xFFFFFFFF, "mist", TextEffects(fadeInMs = 500, fadeOutMs = 400, shadowRadius = 4f, shadowDx = 0f, shadowDy = 1f, shadowStrength = 2f, shadowColor = 0x99000000), arrangement = SceneArrangement.CORNERS, veil = .15f),
            StudioLook("crown", R.string.look_crown, "uthmanic", 27f, 0xFFFFFFFF, "garden", TextEffects(fadeInMs = 600, fadeOutMs = 400, shadowRadius = 5f, shadowDx = 0f, shadowDy = 1f, shadowStrength = 1.6f, shadowColor = 0x8A000000), arrangement = SceneArrangement.CROWN, veil = .12f),
            StudioLook("frame", R.string.look_frame, "uthmanic", 31f, bright, "lattice", TextEffects(fadeInMs = 450, fadeOutMs = 350, wordStyle = "color", wordColor = gold), soft = gold, arrangement = SceneArrangement.FRAME, veil = .3f),
            StudioLook("lower", R.string.look_lower, "uthmanic", 26f, 0xFFFFFFFF, "dawn", TextEffects(fadeInMs = 400, fadeOutMs = 350, shadowRadius = 5f, shadowDx = 0f, shadowDy = 1f, shadowStrength = 1.8f, shadowColor = 0xAA000000), arrangement = SceneArrangement.LOWER, veil = .1f),
            StudioLook("light", R.string.effect_bloom, "uthmanic", 37f, bright, "none", TextEffects(fadeInMs = 300, fadeOutMs = 400, wordStyle = "bloom", wordColor = gold), soft = 0xFFD9E5DC, background = 0xFF0A1A16, air = "motes"),
            StudioLook("night", R.string.still_night, "amiri", 33f, 0xFFF4F6F2, "night", TextEffects(fadeInMs = 600, fadeOutMs = 400, wordStyle = "focus", shadowRadius = 5f, shadowDx = 0f, shadowDy = 1f, shadowColor = 0x99000000), soft = 0xFFB9CFCB),
            StudioLook("dawn", R.string.at_dawn, "scheherazade", 35f, 0xFFFFF6E9, "dawn", TextEffects(fadeInMs = 400, fadeOutMs = 300, wordStyle = "reveal", shadowRadius = 6f, shadowDx = 0f, shadowDy = 2f, shadowColor = 0xAA1A1026), soft = 0xFFFFE7C6),
            StudioLook("sea", R.string.look_sea, "uthmanic", 34f, 0xFFF1FAF7, "sea", TextEffects(fadeInMs = 400, fadeOutMs = 300, wordStyle = "plate", wordColor = 0xFF9BE8E0, shadowRadius = 4f, shadowDx = 0f, shadowDy = 1f, shadowColor = 0x99000000), soft = 0xFFCDEBE5),
            StudioLook("page", R.string.page, "uthmanic", 35f, 0xFF1E2C27, "paper", TextEffects(fadeInMs = 400, fadeOutMs = 300, wordStyle = "color", wordColor = 0xFF9A3B12), moving = false, soft = 0xFF5A4322, background = 0xFFF1E6CE),
            StudioLook("dunes", R.string.dunes, "naskh", 32f, 0xFFFFF3E0, "dunes", TextEffects(fadeInMs = 400, fadeOutMs = 300, wordStyle = "trail", wordColor = 0xFFFFCB7D, shadowRadius = 5f, shadowDx = 0f, shadowDy = 2f, shadowColor = 0xAA24120A), soft = 0xFFFFE3BF),
            StudioLook("mist", R.string.clouds, "amiri", 33f, 0xFFF6FAF8, "mist", TextEffects(fadeInMs = 600, fadeOutMs = 400, wordStyle = "focus", shadowRadius = 4f, shadowDx = 0f, shadowDy = 1f, shadowColor = 0x80000000), soft = 0xFFD5E6DF),
            StudioLook("plain", R.string.quiet_black, "amiri", 32f, bright, "none", TextEffects.fading, moving = false, soft = 0xFFE6E9E3),
        )
    }
}

/** The ways a look lays what is written. Everything in them is set with the tools of the editor, and can be moved, changed and hidden there. */
object SceneArrangement {
    /** The names in the two upper corners, and the verse in one line at the bottom between its brackets, with its number inside them. */
    const val CORNERS = "corners"
    /** The name of the surah in ornate letters at the top with its Latin line, and the reference over the verse. */
    const val CROWN = "crown"
    /** The verse between brackets in the middle, the name over it and the number in its circle under it. */
    const val FRAME = "frame"
    /** One line at the bottom with the name and the number small at its side, for films whose picture should be seen. */
    const val LOWER = "lower"
}
private val named = listOf(SceneParts.SURAH, SceneParts.RECITER)
private const val CORNER_FONT = "thuluth"
private val shade = LetterEdges(shadowRadius = 4f, shadowDx = 0f, shadowDy = 1f, shadowStrength = 2f, shadowColor = 0x99000000)

private fun StudioProject.styled(change: (VerseStyle) -> VerseStyle): StudioProject = withVerseStyle(change(defaultVerseStyle())).copy(verseStyles = verseStyles.mapValues { change(it.value) })

internal fun StudioProject.arranged(way: String, ink: Long): StudioProject {
    val tall = shape == FrameShape.PORTRAIT
    val clean = metadataDisplay.copy(showSurah = true, showAyah = false, showLatin = false, showDivider = false, reciterTitled = false, arrangement = way, metadataColor = ink,
        // A name that was shown stays, small and out of the way.
        reciterPosition = "custom", reciterX = .5f, reciterY = .955f, reciterFontSize = 11f)
    fun place(y: Float, size: Float, position: String = PartPlace.CUSTOM) = PartPlace(position, .5f, y, size)
    return when (way) {
        SceneArrangement.CORNERS -> styled { it.copy(textX = 0f, textY = .34f, textScale = 1f, maxLines = 1, verseNumberStyle = "auto") }.copy(metadataDisplay = clean.copy(showReciter = true, reciterPosition = "top-right", reciterFontSize = 30f)
            .placed(SceneParts.SURAH, PartPlace("top-left", size = 30f)).shaped(named) { it.copy(font = CORNER_FONT) }.shaped(listOf(SceneParts.VERSE)) { it.copy(brackets = "ornate") }.edged(named) { shade }.pin(named, true, null))
        SceneArrangement.CROWN -> styled { it.copy(textX = 0f, textY = if (tall) 0f else -.04f, textScale = 1f, maxLines = if (tall) 0 else 1, verseNumberStyle = "auto", translationFontSize = 14f) }.copy(metadataDisplay = clean.copy(showLatin = true, showAyah = true, showTranslationReference = false)
            .written(SceneParts.SURAH, PartFormat.FINE).written(SceneParts.AYAH, PartFormat.REFERENCE)
            .placed(SceneParts.SURAH, place(if (tall) .11f else .1f, if (tall) 46f else 40f)).placed(SceneParts.LATIN, place(if (tall) .155f else .178f, 10f)).placed(SceneParts.AYAH, place(.33f, 15f, PartPlace.ABOVE))
            .edged(listOf(SceneParts.SURAH, SceneParts.LATIN, SceneParts.AYAH)) { shade }.pin(listOf(SceneParts.SURAH, SceneParts.LATIN), true, null).let { it.copy(kept = setOf(SceneParts.SURAH, SceneParts.LATIN)) })
        SceneArrangement.FRAME -> styled { it.copy(textX = 0f, textY = 0f, textScale = 1f, maxLines = 0, verseNumberStyle = "none") }.copy(metadataDisplay = clean.copy(showAyah = true, showTranslationReference = false)
            .written(SceneParts.SURAH, PartFormat.BOLD).written(SceneParts.AYAH, PartFormat.ORNAMENT)
            .placed(SceneParts.SURAH, place(if (tall) .2f else .14f, if (tall) 38f else 34f)).placed(SceneParts.AYAH, place(if (tall) .8f else .86f, 26f)).shaped(listOf(SceneParts.VERSE)) { it.copy(brackets = "ornate") }
            .pin(listOf(SceneParts.SURAH), true, null).let { it.copy(kept = setOf(SceneParts.SURAH, SceneParts.AYAH)) })
        else -> styled { it.copy(textX = 0f, textY = if (tall) .24f else .36f, textScale = 1f, maxLines = if (tall) 2 else 1, verseNumberStyle = "auto") }.copy(metadataDisplay = clean.copy(showAyah = true, showTranslationReference = false, reciterPosition = "top-left", reciterFontSize = 14f)
            .written(SceneParts.SURAH, PartFormat.FINE).written(SceneParts.AYAH, PartFormat.WORD).placed(SceneParts.SURAH, PartPlace("top-right", size = 30f)).placed(SceneParts.AYAH, PartPlace("top-right", size = 12f))
            .edged(listOf(SceneParts.SURAH, SceneParts.AYAH)) { shade }.pin(listOf(SceneParts.SURAH), true, null))
    }
}

/** Another look has places of its own or none, so what the one before laid is taken back, with everything it wrote in its own way. */
internal fun StudioProject.unarranged(): StudioProject {
    if (metadataDisplay.arrangement.isEmpty() && !standsInCorners) return this
    val laid = named + SceneParts.LATIN + SceneParts.AYAH
    val plain = MetadataDisplay()
    val shown = laid.fold(metadataDisplay) { now, part -> if (part == SceneParts.RECITER) now else now.placed(part, null).written(part, "") }
        .copy(showAyah = true, showLatin = false, showDivider = true, showTranslationReference = plain.showTranslationReference, reciterTitled = true, reciterPosition = plain.reciterPosition, reciterX = plain.reciterX, reciterY = plain.reciterY, reciterFontSize = plain.reciterFontSize, kept = emptySet(), arrangement = "")
        .shaped(laid + SceneParts.VERSE) { LetterShape() }.edged(laid) { LetterEdges() }.pin(laid, false, null)
    return styled { it.copy(textY = 0f, maxLines = 0, verseNumberStyle = "auto") }.copy(metadataDisplay = shown)
}

/** The corners as they were laid before a look said that it had laid them. */
internal val StudioProject.standsInCorners: Boolean get() = metadataDisplay.run {
    reciterPosition == "top-right" && places[SceneParts.SURAH]?.position == "top-left" && shapeOf(SceneParts.VERSE).brackets == "ornate" && named.all { shapeOf(it).font == CORNER_FONT }
}
