package com.ruttilat.studio.studio.editors

import androidx.annotation.RawRes
import androidx.annotation.StringRes
import com.ruttilat.studio.R
import com.ruttilat.studio.data.LetterShape
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TimedRecitation
import com.ruttilat.studio.data.defaultVerseStyle
import com.ruttilat.studio.data.mushaf.Riwayah
import java.io.File
import java.io.OutputStream

/** Where a program runs, which is how the programs are offered. */
internal enum class EditorPlace(val stored: String) { PHONE("phone"), COMPUTER("computer"), FILES("files") }

/**
 * What one editing program is given. Every program has a file of its own here, with its own format, guide and test, and uses nothing of
 * another's: when a new version of one of them wants something else, only its file changes. What they share is the text and its times.
 */
internal interface EditorExport {
    /** By this name the choice is remembered. */
    val id: String
    val place: EditorPlace
    @get:StringRes val label: Int
    @get:StringRes val about: Int
    /** The versions this was written by, for whoever brings it up to date. */
    val writtenFor: String
    /** The ways its text can lie on the timeline. None, where the text is not laid in layers at all. */
    val lays: List<LaidText>
    /** How much of the look and the motion it can be given. */
    val carries: List<Carried> get() = Carried.entries
    /** It can be given what stands behind the text and over it. */
    val takesScene: Boolean get() = false
    /** It can be given the sound as it was recorded. */
    val takesWave: Boolean get() = true
    /** What this project shows that the program is not given, each by its name, when so much is carried. Nothing is left out in silence. */
    fun leftBehind(project: StudioProject, carried: Carried): List<Int>
    /** Why this project cannot be given to it at all. */
    fun refuses(project: StudioProject): Int? = null
    /** Every file but the sound and the pictures, by its path in the package. */
    fun files(m: ExportMaterial): List<Pair<String, ByteArray>> = emptyList()
}

/** A program that is given a package: files beside each other, with a page that explains them. */
internal interface PackageExport : EditorExport {
    /** The page in the package that explains it, in the language of the interface. */
    @get:RawRes val guide: Int
    /** Where a file of sound or picture goes in the package. */
    fun pathOf(m: ExportMaterial, file: String): String = file
}

/** A program on the phone. It is given one file that it opens as a project of its own, and the steps are told in the app. */
internal interface PhoneExport : EditorExport {
    override val place get() = EditorPlace.PHONE
    val packageName: String
    /** The page from which its makers give it out. */
    val page: String
    /** What is done to open the project, one step after another. */
    val steps: List<Int>
    /** It opens a file that is handed to it by another app. */
    val opensFiles: Boolean get() = false
    /** How its file is named after the verses it holds. */
    fun fileName(name: String): String
    fun project(m: ExportMaterial): ProjectFile
}

/** One file, whatever it is made of. */
internal class ProjectFile(val name: String, val mime: String, val write: (OutputStream) -> Unit)

/** How much of the project goes with its text. The words and their times always go, and stay open to editing. */
internal enum class Carried(val stored: String) {
    /** The text on its tracks, each piece from its beginning to its end. */
    TEXT("text"),
    /** With its colours, its size, its place, its outline and its shadow. */
    STYLED("styled"),
    /** With the motions that the program has as well. */
    FULL("full")
}

/** The picture behind the text and over it. It is no part of the text, and goes beside it where the program takes it. */
internal val StudioProject.hasPicture: Boolean get() = backgroundImageUri != null || backgroundVideoUri != null || backgroundSettings.scene != "none" || backgroundSettings.air != "none" || mediaLayers.any { it.visible }

internal fun pictureLeftBehind(project: StudioProject): List<Int> = buildList {
    if (project.backgroundImageUri != null || project.backgroundVideoUri != null || project.backgroundSettings.scene != "none") add(R.string.background)
    if (project.backgroundSettings.air != "none") add(R.string.air)
    if (project.mediaLayers.any { it.words == null }) add(R.string.added_pictures_and_clips)
}

/** What the look of a project has that one look for all of its verses cannot say. */
internal fun lookLeftBehind(project: StudioProject): List<Int> = buildList {
    if (project.riwayah == Riwayah.HAFS && project.fontId != "uthmanic") add(R.string.chosen_font_mushaf_font_instead)
    if (project.verseStyles.values.any { it != project.defaultVerseStyle() }) add(R.string.look_of_single_verses)
    if (project.metadataDisplay.showDivider && (project.translationEnabled || project.metadataDisplay.detailsPosition == "with-verse" && project.metadataDisplay.run { showSurah || showAyah || showReciter })) add(R.string.line_under_the_verse)
    if (project.metadataDisplay.edges.any { (part, edges) -> edges.seen && (if (part == SceneParts.TRANSLATION) project.translationEnabled else project.metadataDisplay.shows(part)) }) add(R.string.edges_of_details)
    val verses = listOf(project.textEffects) + project.verseEffects.values
    if (verses.any { it.strokeWidth > 0f && it.strokeSoftness > 0f || it.shadowRadius > 0f && (it.shadowStrength > 1f || it.shadowSpread > 0f) }) add(R.string.softness_and_depth)
    if (project.metadataDisplay.run { SceneParts.details.filter(::shows).map(::colorOf).distinct().size > 1 }) add(R.string.colours_of_single_details)
    if (verses.any { it.ground.seen }) add(R.string.what_lies_behind_text)
    if (project.metadataDisplay.shapes.any { (part, _) -> project.metadataDisplay.shows(part) } || project.mediaLayers.any { it.visible && it.words != null && it.words.run { shape != LetterShape() || edges.seen } }) add(R.string.shape_of_letters)
    if (project.mediaLayers.any { it.visible && it.words?.backed == true }) add(R.string.panel_behind_words)
}

/** The motions that no program here has a likeness of. */
internal fun motionLeftBehind(project: StudioProject): List<Int> = buildList {
    val effects = listOf(project.textEffects) + project.verseEffects.values
    if (effects.any { it.entrance in setOf("wipe", "blur", "words", "lines", "light") }) add(R.string.wiping_entrance)
    if (effects.any { it.wordStyle in setOf("plate", "focus", "reveal", "bloom", "glow", "fill", "line") }) add(R.string.way_the_word_stands_out)
    if (project.verseEffects.values.any { it != project.textEffects }) add(R.string.motions_of_single_verses)
}

/** The sides of a file as they are seen, how long it lasts, and how far it is turned for being seen so. */
internal data class MediaFacts(val wide: Int, val tall: Int, val lengthMs: Long = 0, val turned: Int = 0, val sounds: Boolean = false)

/**
 * A picture or a film on the timeline, from the project itself. Its place is counted from the middle in parts of the scene, and its sides are
 * parts of the scene too. The same file can be on the timeline more than once. [over] tells that it lies over the text, and [shade]
 * that it is the plain darkness over a background.
 */
internal data class LaidMedia(
    val name: String, val file: File, val mime: String, val video: Boolean, val facts: MediaFacts, val fromMs: Long, val untilMs: Long, val sourceMs: Long = 0,
    val x: Float = 0f, val y: Float = 0f, val wide: Float = 1f, val tall: Float = 1f, val opacity: Float = 1f, val volume: Float = 0f, val over: Boolean = false, val shade: Boolean = false,
) {
    /** How much larger it is than when it stands whole in a scene of these sides, which is what the programs call its own size. */
    fun enlarged(width: Int, height: Int): Double = wide.toDouble() * width / (facts.wide * minOf(width.toDouble() / facts.wide, height.toDouble() / facts.tall))
}

/** Tracks for what is on the timeline, as few as there can be: a film that is repeated stays on one, and nothing lies over another. */
internal fun List<LaidMedia>.onTracks(): List<List<LaidMedia>> = fold(mutableListOf<MutableList<LaidMedia>>()) { tracks, media ->
    tracks.apply { if (isNotEmpty() && last().last().let { it.name == media.name && it.untilMs <= media.fromMs }) last() += media else add(mutableListOf(media)) }
}

/** All that a program can be given. [width] measures a word in ems in the font that goes with the text. */
internal class ExportMaterial(
    val r: TimedRecitation, val laid: LaidText, val carried: Carried, val name: String, val sound: String, val fontFile: String, val font: ByteArray, val nowMs: Long,
    val versesLabel: String, val translationLabel: String, val detailsLabel: String, val media: List<LaidMedia> = emptyList(), val soundFile: File? = null, val background: Long = 0xFF000000,
    /** The font of what is not of the Quran, with the letters of Arabic and Latin. */
    val plain: PlainFont? = null,
    val width: (String) -> Float,
) {
    /** That font, for a text whose letters it has. */
    fun plainFor(text: String): PlainFont? = plain?.takeIf { text.all { letter -> PLAIN_LETTERS.any { letter in it } } }
    /** Every file that is on the timeline, once. */
    val mediaFiles: List<LaidMedia> get() = media.distinctBy { it.name }
    /** The name of a file for one program. In a list of files the beginning of a name is what is seen. */
}

internal fun fileFor(program: String, name: String) = "$program-${name.substringAfter('-')}"

internal class PlainFont(val file: String, val family: String, val bytes: ByteArray)
/** Latin with its signs, Arabic with its forms, and what is written between words. Android 6 cannot tell the script of a letter by itself. */
private val PLAIN_LETTERS = listOf('\u0000'..'\u036F', '\u0600'..'\u06FF', '\u0750'..'\u077F', '\u08A0'..'\u08FF', '\u1E00'..'\u1EFF', '\u2000'..'\u20CF', '\uFB50'..'\uFDFF', '\uFE70'..'\uFEFF')

/** In the order they are offered. */
internal val editorExports: List<EditorExport> = listOf(AbsentMotionExport, CapCraftExport, CapCutExport, FinalCutExport, PlainFilesExport)

internal fun editorExport(id: String): EditorExport = editorExports.firstOrNull { it.id == id } ?: CapCutExport
