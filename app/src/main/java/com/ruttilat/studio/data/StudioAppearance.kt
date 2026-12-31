package com.ruttilat.studio.data

/** What lies between the letters and the background, so that they are read over any picture. [strength] is how much of the background it covers. */
data class Ground(val kind: String = NONE, val color: Long = 0xFF000000, val strength: Float = .5f, val round: Float = .5f, val room: Float = 1f) {
    val seen: Boolean get() = kind != NONE && strength > 0f
    companion object {
        const val NONE = "none"
        /** A soft darkness without an edge, one panel, a strip for each line, or a band from side to side. */
        const val SHADE = "shade"; const val PANEL = "panel"; const val LINES = "lines"; const val BAND = "band"
        val kinds = listOf(NONE, SHADE, PANEL, LINES, BAND)
    }
}

/** What stands around letters and behind them, in points of the scene. */
data class LetterEdges(
    val strokeWidth: Float = 0f, val strokeColor: Long = 0xFF000000,
    val shadowRadius: Float = 0f, val shadowDx: Float = 2f, val shadowDy: Float = 2f, val shadowColor: Long = 0xCC000000,
    /** From an outline with a clean edge to one that melts into the picture. */
    val strokeSoftness: Float = 0f,
    /** How often the shadow is laid down. Thin letters throw a faint one, and once more makes it deeper without making it larger. */
    val shadowStrength: Float = 1f,
    /** How much thicker than the letters their shadow is. */
    val shadowSpread: Float = 0f,
    val ground: Ground = Ground(),
) {
    val seen: Boolean get() = strokeWidth > 0f || shadowRadius > 0f || ground.seen
}

data class TextEffects(
    val fadeInMs: Long = 0,
    val fadeOutMs: Long = 0,
    val strokeWidth: Float = 0f,
    val strokeColor: Long = 0xFF000000,
    val shadowRadius: Float = 0f,
    val shadowDx: Float = 2f,
    val shadowDy: Float = 2f,
    val shadowColor: Long = 0xCC000000,
    val entrance: String = "none",
    val entranceDurationMs: Long = 350,
    /** How the word being recited stands out. It follows the published word clocks and is never estimated. */
    val wordStyle: String = "none",
    val wordColor: Long = 0xFFE6C27D,
    val strokeSoftness: Float = 0f,
    val shadowStrength: Float = 1f,
    val shadowSpread: Float = 0f,
    val ground: Ground = Ground(),
) {
    val edges: LetterEdges get() = LetterEdges(strokeWidth, strokeColor, shadowRadius, shadowDx, shadowDy, shadowColor, strokeSoftness, shadowStrength, shadowSpread, ground)
    fun with(edges: LetterEdges): TextEffects = copy(strokeWidth = edges.strokeWidth, strokeColor = edges.strokeColor, shadowRadius = edges.shadowRadius, shadowDx = edges.shadowDx, shadowDy = edges.shadowDy, shadowColor = edges.shadowColor,
        strokeSoftness = edges.strokeSoftness, shadowStrength = edges.shadowStrength, shadowSpread = edges.shadowSpread, ground = edges.ground)

    companion object {
        /** How the words of a new project arrive and leave: they fade in their own place. */
        val fading = TextEffects(fadeInMs = 400, fadeOutMs = 300)
        val entrances = setOf("none", "blur", "words", "lines", "light", "wipe", "slideUp", "slideDown", "zoomIn", "zoomOut")
        /** How long each arrival takes until another length is chosen. */
        fun usualLength(entrance: String): Long = when (entrance) { "words" -> 1_400; "lines", "light" -> 1_200; "blur" -> 800; "wipe" -> 700; else -> 350 }
        val wordStyles = setOf("none", "bloom", "glow", "color", "trail", "fill", "line", "plate", "focus", "reveal")
    }
}

/** Crop coordinates address the original media, independent of RTL interface direction. */
data class BackgroundSettings(
    val cropLeft: Float = 0f, val cropTop: Float = 0f,
    val cropRight: Float = 1f, val cropBottom: Float = 1f,
    val scale: Float = 1f, val offsetX: Float = 0f, val offsetY: Float = 0f,
    val rotationDegrees: Int = 0, val mirrorX: Boolean = false,
    val fit: String = "cover",
    val videoStartMs: Long = 0, val videoEndMs: Long? = null,
    val videoMuted: Boolean = true, val videoVolume: Float = 1f,
    val videoLoop: Boolean = true,
    /** A background Ruttilat draws itself, used while no picture or video is chosen. */
    val scene: String = "none",
    /** A slow camera over a still background, and the light that lives in a drawn one. */
    val moving: Boolean = false,
    /** A veil between the background and the text, so any picture carries it. */
    val dim: Float = 0f,
    /** What moves in the air between the background and the text, over a drawn scene and over the user's own picture alike. */
    val air: String = "none",
    /** How far a picture or a film is out of focus, so that the letters stand out from it. */
    val soft: Float = 0f,
    /** Light, contrast, colour and warmth of the background, each from -1 to 1. The letters keep their own colours. */
    val light: Float = 0f, val contrast: Float = 0f, val colour: Float = 0f, val warmth: Float = 0f,
    /** Darker towards the edges, and the grain of an old film, 0 to 1. */
    val edges: Float = 0f, val grain: Float = 0f,
    /** Which way the slow camera goes, by the names of [CameraWay], and how far. */
    val camera: String = CameraWay.IN, val reach: Float = .5f,
) {
    val graded: Boolean get() = light != 0f || contrast != 0f || colour != 0f || warmth != 0f

    /** The same change of colour for a picture, a drawn scene and a film: four rows of red, green, blue, alpha and what is added, all of them from 0 to 1. */
    fun grade(): FloatArray {
        val strong = if (contrast >= 0) 1f + contrast * .9f else 1f + contrast * .6f
        val full = if (colour >= 0) 1f + colour * 1.2f else 1f + colour
        val red = .2126f * (1 - full); val green = .7152f * (1 - full); val blue = .0722f * (1 - full)
        val base = .5f - .5f * strong + light * .4f
        // Warmth takes from one end of the colours what it gives to the other, so that the light of the picture stays.
        val warm = 1f + warmth * .16f; val cool = 1f - warmth * .22f; val between = 1f + warmth * .02f
        return floatArrayOf(
            (red + full) * strong * warm, green * strong * warm, blue * strong * warm, 0f, base * warm,
            red * strong * between, (green + full) * strong * between, blue * strong * between, 0f, base * between,
            red * strong * cool, green * strong * cool, (blue + full) * strong * cool, 0f, base * cool,
            0f, 0f, 0f, 1f, 0f)
    }
}

object CameraWay {
    const val IN = "in"
    val all = listOf(IN, "out", "right", "left", "up", "down")
}

/** Each thing written in a scene, by the name it is pinned under. */
object SceneParts {
    const val VERSE = "verse"
    const val TRANSLATION = "translation"
    const val SURAH = "surah"
    const val AYAH = "ayah"
    /** The name of the surah in Latin letters, with what it means. */
    const val LATIN = "latin"
    const val RECITER = "reciter"
    /** The short line between the verse and what stands under it. */
    const val DIVIDER = "divider"
    /** The line of details, in its order. All but the first say something of the verse itself. */
    val details = listOf(SURAH, LATIN, AYAH, "page", "juz", "hizb", "rub", "ruku", "manzil")
    val all = listOf(VERSE, DIVIDER, TRANSLATION) + details + RECITER
    /** What can leave the text for a place of its own. The reciter has one of the same kind. */
    val placed = details + TRANSLATION
    /** A person's own words over the video, by the layer that holds them. */
    fun words(layer: String): String = "words:$layer"
    /** What has an outline and a shadow of its own. Those of the verses belong to their effects. */
    val edged = all - VERSE - DIVIDER
    /** What has a shape of letters of its own. */
    val lettered = all - DIVIDER
    /** What can have a colour that the other details do not have. */
    val coloured = details + RECITER
}

/** When a pinned thing is seen: from the first verse to the end of the last, through the whole film, or between two moments of it. */
data class PinPeriod(val kind: String = RECITATION, val startMs: Long = 0, val endMs: Long = 0) {
    companion object { const val RECITATION = "recitation"; const val FILM = "film"; const val OWN = "own"; val kinds = setOf(RECITATION, FILM, OWN) }
}

/** Where a single detail stands when it is not in the line of the others: in a corner, or with its middle at a point of the scene. */
data class PartPlace(val position: String = CUSTOM, val x: Float = .5f, val y: Float = .12f, val size: Float = 14f) {
    val valid: Boolean get() = position in corners + CUSTOM + ABOVE && x in 0f..1f && y in 0f..1f && size in SIZES
    companion object {
        const val CUSTOM = "custom"
        /** Over the first line of the verses, wherever they are. */
        const val ABOVE = "above-verse"
        val corners = listOf("top-right", "top-left", "bottom-right", "bottom-left")
        /** How large a detail or a name can be. */
        val SIZES = 10f..72f
    }
}

data class MetadataDisplay(
    val showSurah: Boolean = true, val showAyah: Boolean = true,
    val showPage: Boolean = false, val showJuz: Boolean = false,
    val showHizb: Boolean = false, val showRub: Boolean = false,
    val showRuku: Boolean = false, val showManzil: Boolean = false,
    val showTranslationReference: Boolean = true,
    val showReciter: Boolean = false,
    /** Whether the name follows the word that says what it is. */
    val reciterTitled: Boolean = true,
    val reciterPosition: String = "with-metadata",
    val reciterX: Float = .5f, val reciterY: Float = .1f,
    val reciterFontSize: Float = 14f,
    /** What the entrance and the exit of the verses leave alone, each by itself. Pinning takes nothing from its place. */
    val pinned: Set<String> = emptySet(),
    /** "with-verse" keeps the details under the verse; "custom" puts their middle at [metadataX] and [metadataY]. */
    val detailsPosition: String = "with-verse",
    /** The first word, as "verse:word", of the frame a line was pinned in. Where it stood there it stands in every frame. */
    val detailsFrom: String? = null, val reciterFrom: String? = null, val dividerFrom: String? = null,
    val showDivider: Boolean = true,
    val metadataX: Float = .5f, val metadataY: Float = .86f,
    val metadataFontSize: Float = 14f,
    val metadataColor: Long = 0xFFF8F3E8,
    /** The outline and the shadow of each thing that is written beside the verses, by its name in [SceneParts]. */
    val edges: Map<String, LetterEdges> = emptyMap(),
    /** The colour of a single detail, where it is not [metadataColor]. */
    val colors: Map<String, Long> = emptyMap(),
    /** When each pinned thing is seen. What is not named here is there with the recitation. */
    val periods: Map<String, PinPeriod> = emptyMap(),
    /** The shape of the letters of each thing that is written, the verses among them. */
    val shapes: Map<String, LetterShape> = emptyMap(),
    /** What left the text or the line of the others, each with a place and a size of its own. The size of the translation stays with the verses. */
    val places: Map<String, PartPlace> = emptyMap(),
    val showLatin: Boolean = false,
    /** How each detail is written, by [PartFormat]. */
    val formats: Map<String, String> = emptyMap(),
    /** What the verses keep clear of when they are long. What a person laid somewhere by hand is not among it: it stands where it was laid. */
    val kept: Set<String> = emptySet(),
    /** The look that laid the places, so that the next one can clear them. */
    val arrangement: String = "",
) {
    /** The details that stand by themselves in this scene. */
    val alone: List<String> get() = SceneParts.details.filter { it in places && shows(it) }
    /** Gives a detail a place of its own, or takes it back into the line. */
    fun placed(part: String, place: PartPlace?): MetadataDisplay = copy(places = if (place == null) places - part else places + (part to place))

    fun shapeOf(part: String): LetterShape = shapes[part] ?: LetterShape()
    fun shaped(parts: Collection<String>, change: (LetterShape) -> LetterShape): MetadataDisplay = copy(shapes = (shapes + parts.associateWith { change(shapeOf(it)) }).filterValues { it != LetterShape() })
    fun periodOf(part: String): PinPeriod = periods[part] ?: PinPeriod()
    fun seen(parts: Collection<String>, period: PinPeriod): MetadataDisplay = copy(periods = (periods + parts.associateWith { period }).filterValues { it != PinPeriod() })
    fun edgesOf(part: String): LetterEdges = edges[part] ?: LetterEdges()
    fun edged(parts: Collection<String>, change: (LetterEdges) -> LetterEdges): MetadataDisplay = copy(edges = (edges + parts.associateWith { change(edgesOf(it)) }).filterValues { it != LetterEdges() })
    fun colorOf(part: String): Long = colors[part] ?: metadataColor
    /** What is written in one colour altogether has no colours of its own. */
    fun coloured(parts: Collection<String>, color: Long): MetadataDisplay =
        if (parts.containsAll((SceneParts.details + SceneParts.RECITER).filter(::shows))) copy(metadataColor = color, colors = emptyMap())
        else copy(colors = (colors + parts.associateWith { color }).filterValues { it != metadataColor })
    fun shows(part: String): Boolean = when (part) {
        SceneParts.SURAH -> showSurah; SceneParts.LATIN -> showLatin; SceneParts.AYAH -> showAyah; "page" -> showPage; "juz" -> showJuz; "hizb" -> showHizb
        "rub" -> showRub; "ruku" -> showRuku; "manzil" -> showManzil; SceneParts.RECITER -> showReciter; SceneParts.DIVIDER -> showDivider; else -> true
    }
    /** Shows a detail or hides it. In a scene whose details have places of their own a new one stands under the last of them, and never falls under the verse. */
    fun show(part: String, on: Boolean): MetadataDisplay {
        val now = when (part) {
            SceneParts.SURAH -> copy(showSurah = on); SceneParts.LATIN -> copy(showLatin = on); SceneParts.AYAH -> copy(showAyah = on); "page" -> copy(showPage = on); "juz" -> copy(showJuz = on); "hizb" -> copy(showHizb = on)
            "rub" -> copy(showRub = on); "ruku" -> copy(showRuku = on); "manzil" -> copy(showManzil = on); SceneParts.RECITER -> copy(showReciter = on); SceneParts.DIVIDER -> copy(showDivider = on); else -> this
        }
        val beside = alone.lastOrNull() ?: return now
        if (!on || shows(part) || part !in SceneParts.details || part in places || detailsPosition != "with-verse" || SceneParts.details.any { it !in places && shows(it) }) return now
        val place = places.getValue(beside)
        return now.placed(part, if (place.position == PartPlace.CUSTOM) place.copy(y = (place.y + if (place.y < .5f) .05f else -.05f).coerceIn(0f, 1f), size = minOf(place.size, metadataFontSize)) else place.copy(size = minOf(place.size, metadataFontSize)))
            .copy(shapes = shapes, edges = if (part in edges || beside !in edges) edges else edges + (part to edges.getValue(beside)))
    }
    fun keeping(part: String, on: Boolean): MetadataDisplay = if (on == (part in kept)) this else copy(kept = if (on) kept + part else kept - part)
    fun formatOf(part: String): String = formats[part].orEmpty()
    fun written(part: String, format: String): MetadataDisplay = copy(formats = if (format.isEmpty()) formats - part else formats + (part to format))
    /** The same details for this surah, whose name one of the fonts may not have right. */
    fun spelled(surah: Int): MetadataDisplay = if (SurahLines.writes(surah, formatOf(SceneParts.SURAH))) this else written(SceneParts.SURAH, PartFormat.BOLD)
    /** The shape of the letters with the font that a way of writing brings with it. */
    fun drawnShapeOf(part: String): LetterShape = shapeOf(part).let { shape -> when {
        part == SceneParts.SURAH && formatOf(part) == PartFormat.FINE -> shape.copy(font = LabelFonts.SURAH_FINE)
        part == SceneParts.SURAH && formatOf(part) == PartFormat.BOLD -> shape.copy(font = LabelFonts.SURAH_BOLD)
        part == SceneParts.AYAH && formatOf(part) == PartFormat.ORNAMENT -> shape.copy(font = LabelFonts.SIGNS)
        else -> shape
    } }
    val detailsPinned: Boolean get() = SceneParts.details.any { it in pinned && shows(it) }
    val reciterPinned: Boolean get() = showReciter && SceneParts.RECITER in pinned
    val dividerPinned: Boolean get() = showDivider && SceneParts.DIVIDER in pinned

    /** [here] is the first word of the frame in view, so a line that starts to stand still stands where it is seen now. */
    fun pin(parts: Collection<String>, on: Boolean, here: String?): MetadataDisplay = if (!on) held(copy(pinned = pinned - parts.toSet(), periods = periods - parts.toSet()), here) else {
        // What is pinned beside others is seen as long as they are.
        val shared = pinned.map(::periodOf).distinct().singleOrNull() ?: PinPeriod()
        held(copy(pinned = pinned + parts).seen(parts - pinned, shared), here)
    }

    /** What stood already keeps its place in [now], and what begins to stand takes the one it has [here]. */
    private fun held(now: MetadataDisplay, here: String?): MetadataDisplay =
        now.copy(detailsFrom = if (!now.detailsPinned) null else if (detailsPinned) detailsFrom else here, reciterFrom = if (!now.reciterPinned) null else if (reciterPinned) reciterFrom else here,
            dividerFrom = if (!now.dividerPinned) null else if (dividerPinned) dividerFrom else here)

    /** The places of what is pinned, taken from the frame that begins with the word [here], or none. */
    fun standingFrom(here: String?): MetadataDisplay = copy(detailsFrom = here.takeIf { detailsPinned }, reciterFrom = here.takeIf { reciterPinned }, dividerFrom = here.takeIf { dividerPinned })
}

/** Changes what stands around the letters of [parts]. The verses are changed all at once, or the one that [ayah] names. */
fun StudioProject.edged(parts: Collection<String>, ayah: Int? = null, change: (String, LetterEdges) -> LetterEdges): StudioProject {
    fun TextEffects.changed() = with(change(SceneParts.VERSE, edges))
    val verses = when {
        SceneParts.VERSE !in parts -> this
        ayah == null -> copy(textEffects = textEffects.changed(), verseEffects = verseEffects.mapValues { it.value.changed() })
        else -> copy(verseEffects = verseEffects + (ayah to (verseEffects[ayah] ?: textEffects).changed()))
    }
    return verses.reworded(parts) { it.copy(edges = change(SceneParts.VERSE, it.edges)) }
        .copy(metadataDisplay = parts.filter { it in SceneParts.edged }.fold(metadataDisplay) { shown, part -> shown.edged(listOf(part)) { change(part, it) } })
}

/** The person's own words that are seen, by the names other texts have in [SceneParts]. */
val StudioProject.ownWords: List<String> get() = mediaLayers.filter { it.words != null && it.visible }.map { SceneParts.words(it.id) }

private fun StudioProject.reworded(parts: Collection<String>, change: (LayerWords) -> LayerWords): StudioProject =
    if (mediaLayers.none { SceneParts.words(it.id) in parts }) this else copy(mediaLayers = mediaLayers.map { layer -> if (layer.words != null && SceneParts.words(layer.id) in parts) layer.copy(words = change(layer.words)) else layer })

private fun StudioProject.wordsOf(part: String): LayerWords? = mediaLayers.firstOrNull { it.words != null && SceneParts.words(it.id) == part }?.words

fun StudioProject.shapeOf(part: String): LetterShape = wordsOf(part)?.shape ?: metadataDisplay.shapeOf(part)
fun StudioProject.edgesOf(part: String, ayah: Int): LetterEdges = if (part == SceneParts.VERSE) (verseEffects[ayah] ?: textEffects).edges else wordsOf(part)?.edges ?: metadataDisplay.edgesOf(part)
fun StudioProject.colorOf(part: String, ayah: Int): Long = when (part) {
    SceneParts.VERSE -> styleForAyah(ayah).textColor
    SceneParts.TRANSLATION -> styleForAyah(ayah).translationColor
    else -> wordsOf(part)?.color ?: metadataDisplay.colorOf(part)
}

/** Changes the shape of the letters of [parts]. The verses have one shape for all of them, so that a frame never mixes two. */
fun StudioProject.lettered(parts: Collection<String>, change: (LetterShape) -> LetterShape): StudioProject =
    reworded(parts) { it.copy(shape = change(it.shape)) }.copy(metadataDisplay = metadataDisplay.shaped(parts.filter { it in SceneParts.lettered }, change))

/** Gives [parts] one colour. */
fun StudioProject.coloured(parts: Collection<String>, color: Long, ayah: Int? = null): StudioProject {
    fun VerseStyle.changed() = copy(textColor = if (SceneParts.VERSE in parts) color else textColor, translationColor = if (SceneParts.TRANSLATION in parts) color else translationColor)
    val verses = if (SceneParts.VERSE !in parts && SceneParts.TRANSLATION !in parts) this
        else if (ayah != null) copy(verseStyles = verseStyles + (ayah to styleForAyah(ayah).changed()))
        else withVerseStyle(defaultVerseStyle().changed()).copy(verseStyles = verseStyles.mapValues { it.value.changed() })
    val details = parts.filter { it in SceneParts.coloured }
    return if (details.isEmpty()) verses.reworded(parts) { it.copy(color = color) } else verses.reworded(parts) { it.copy(color = color) }.copy(metadataDisplay = metadataDisplay.coloured(details, color))
}

/** API content is session-only and deliberately omitted from the project codec. */
data class VerseAnnotation(
    val page: Int = 0, val juz: Int = 0, val hizb: Int = 0,
    val rub: Int = 0, val ruku: Int = 0, val manzil: Int = 0,
    val translation: String = "",
    val wordTranslations: Map<Int, String> = emptyMap(),
    val wordTranslationLanguage: String = "english",
    val wordGlyphs: Map<Int, QuranGlyphWord> = emptyMap(),
)

fun framesForProject(project: StudioProject, words: List<TimedWord>): List<StudioFrame> {
    return framesWithProjectRules(project, words)
}
