package com.ruttilat.studio.studio.editors

import android.os.Build
import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.TimedLook
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.pow
import org.json.JSONArray
import org.json.JSONObject

/**
 * A project of CapCraft Forge as the program itself saves one to a file: its folder compressed, with the document of the edit in it. The
 * program is open, and this is written by what it reads. https://github.com/android-forge/capcraft-forge
 */
internal object CapCraftExport : PhoneExport {
    override val id = "capcraft"
    override val label = R.string.capcraft
    override val about = R.string.capcraft_about
    override val writtenFor = "CapCraft Forge 0.0.10 for Android, document version 2"
    override val lays = LaidText.entries
    override val takesScene = true
    override val packageName = "io.github.praveenkrishna16nsys.capcraftforge"
    override val page = "https://github.com/android-forge/capcraft-forge/releases/latest"
    override val steps = listOf(R.string.capcraft_step_projects, if (Build.VERSION.SDK_INT >= 29) R.string.capcraft_step_open else R.string.capcraft_step_open_chosen)

    override fun leftBehind(project: StudioProject, carried: Carried): List<Int> =
        (if (carried == Carried.TEXT) emptyList() else lookLeftBehind(project)) + if (carried == Carried.FULL) motionLeftBehind(project) else emptyList()

    override fun fileName(name: String) = "${fileFor("CapCraft", name)}.zip"
    override fun project(m: ExportMaterial) = ProjectFile(fileName(m.name), "application/zip") { out -> write(m, out) }

    /** The folder the project would have been made in. The program puts its own in the place of it, wherever a path begins so. */
    private const val HOME = "/ruttilat/project"

    private fun write(m: ExportMaterial, out: OutputStream) = ZipOutputStream(out).let { zip ->
        fun put(path: String, write: () -> Unit) { zip.putNextEntry(ZipEntry(path)); write(); zip.closeEntry() }
        put("capcraft-project.json") { zip.write(JSONObject().put("version", 1).put("root", HOME).toString().toByteArray()) }
        put("project/concat.json") { zip.write(document(m).toString().toByteArray()) }
        put("project/fonts/${m.fontFile}") { zip.write(m.font) }
        m.plain?.let { put("project/fonts/${it.file}") { zip.write(it.bytes) } }
        zip.setLevel(Deflater.NO_COMPRESSION)
        (listOfNotNull(m.soundFile?.let { m.sound to it }) + m.mediaFiles.map { it.name to it.file }).forEach { (name, file) -> put("project/media/$name") { file.inputStream().use { it.copyTo(zip) } } }
        zip.finish()
    }

    fun document(m: ExportMaterial): JSONObject {
        val r = m.r
        val styled = m.carried != Carried.TEXT
        val look = if (styled) r.look else TimedLook(color = 0xFFFFFFFF, translationColor = 0xFFFFFFFF, detailColor = 0xFFFFFFFF, heard = r.look.heard)
        val motion = if (m.carried == Carried.FULL) r.look.motion else null
        val drawn = if (styled) r.look.motion else TextEffects()
        val text = LaidRecitation(r, m.laid, m.width, styled = styled)
        val short = minOf(r.width, r.height).toDouble()
        val tall = r.height.toDouble()
        fun seconds(frame: Long) = frame.toDouble() / text.rate
        var count = 0
        fun clip(track: String, kind: String, name: String, from: Long, until: Long, media: String = "") = JSONObject().put("id", "c${++count}").put("trackId", track).put("mediaId", media).put("name", name).put("kind", kind)
            .put("start", seconds(from)).put("duration", seconds(until) - seconds(from)).put("sourceStart", 0.0).put("volume", 1.0).put("fadeIn", 0.0).put("fadeOut", 0.0).put("scale", 1.0).put("offsetX", 0.0).put("offsetY", 0.0)
            .put("rotation", 0.0).put("opacity", 1.0).put("speed", 1.0).put("preservePitch", true).put("filters", JSONArray()).put("videoEffects", JSONArray())
        fun layer(track: String, row: TextLayer, tint: Long, family: String, most: Double = 0.0, edged: Boolean = false): JSONObject {
            val y = row.y
            val length = seconds(row.until) - seconds(row.from)
            val half = if (row.arrives && row.leaves) length / 2 else length
            val coming = if (motion == null || !row.arrives) 0.0 else (motion.fadeInMs / 1000.0).coerceAtMost(half)
            val going = if (motion == null || !row.leaves) 0.0 else (motion.fadeOutMs / 1000.0).coerceAtMost(half)
            val lasts = if (motion == null || !row.opens || length <= 0) 0.0 else (motion.entranceDurationMs / 1000.0 / length).coerceAtMost(1.0)
            fun curve(property: String, first: Double, then: Double) = listOf(JSONObject().put("property", property).put("at", 0.0).put("value", first), JSONObject().put("property", property).put("at", lasts).put("value", then).put("ease", "out"))
            val keys = if (lasts <= 0) emptyList() else when (motion?.entrance) {
                "slideUp" -> curve("offsetY", y + .036, y.toDouble()); "slideDown" -> curve("offsetY", y - .036, y.toDouble())
                "zoomIn" -> curve("scale", .86, 1.0); "zoomOut" -> curve("scale", 1.16, 1.0); else -> emptyList()
            }
            fun fade(length: Double) = JSONObject().put("kind", "fade").put("seconds", length)
            return clip(track, "text", row.text.replace('\n', ' ').take(60), row.from, row.until).put("offsetX", row.x.toDouble()).put("offsetY", y.toDouble()).put("text", JSONObject().put("content", row.text).put("fontFamily", family).put("fontSize", row.px / tall).put("fontWeight", 400)
                .put("color", hex(tint)).put("align", "center").put("strokeWidth", if (edged) drawn.strokeWidth / 720.0 * short / tall else 0.0).put("strokeColor", hex(drawn.strokeColor)).put("shadow", edged && drawn.shadowRadius > 0).put("maxWidth", most)
                .apply { row.lit?.let { lit -> put("runs", JSONArray(listOf(JSONObject().put("start", lit.first).put("end", lit.last + 1).put("color", hex(look.heard))))) } })
                .apply {
                    if (keys.isNotEmpty()) put("keys", JSONArray(keys))
                    if (coming + going > 0) put("motion", JSONObject().apply { if (coming > 0) put("in", fade(coming)); if (going > 0) put("out", fade(going)) })
                }
        }
        val tracks = JSONArray()
        val clips = JSONArray()
        fun track(): String = "T${tracks.length() + 1}".also { tracks.put(JSONObject().put("id", it).put("visible", true).put("muted", false)) }
        val media = JSONArray()
        fun file(id: String, name: String, kind: String, lasts: Double, sounds: Boolean) = JSONObject().put("id", id).put("path", "$HOME/media/$name").put("name", name).put("duration", lasts).put("kind", kind).put("hasAudio", sounds)
        // On the phone the first track is the main one, under all the others, and it closes its gaps by itself: so it is only for a background that is there all the time, or empty.
        m.mediaFiles.forEachIndexed { index, it -> media.put(file("m${index + 2}", it.name, if (it.video) "video" else "image", if (it.video) it.facts.lengthMs / 1000.0 else 0.0, it.facts.sounds).put("width", it.facts.wide).put("height", it.facts.tall).apply { if (it.video) put("frameRate", text.rate.toDouble()) }) }
        fun picture(track: String, it: LaidMedia) = clip(track, if (it.video) "video" else "image", it.name, 0, 0, "m${m.mediaFiles.indexOfFirst { file -> file.name == it.name } + 2}").put("start", it.fromMs / 1000.0).put("duration", (it.untilMs - it.fromMs) / 1000.0)
            .put("sourceStart", it.sourceMs / 1000.0).put("scale", it.enlarged(r.width, r.height)).put("offsetX", it.x.toDouble()).put("offsetY", it.y.toDouble()).put("opacity", if (it.shade) 1 - (1.0 - it.opacity).pow(LIGHT) else it.opacity.toDouble()).put("volume", it.volume.toDouble())
        val under = m.media.filter { !it.over }.onTracks()
        track().let { main -> under.firstOrNull()?.takeIf { it.first().fromMs == 0L && it.last().untilMs >= r.durationMs }?.forEach { clips.put(picture(main, it)) } }
        under.drop(if (clips.length() > 0) 1 else 0).forEach { rows -> track().let { id -> rows.forEach { clips.put(picture(id, it)) } } }
        text.details.forEach { rows -> track().let { id -> rows.forEach { clips.put(layer(id, it, it.color ?: look.detailColor, m.plainFor(it.text)?.family ?: PLAIN, text.most.toDouble())) } } }
        if (text.meaning.isNotEmpty()) track().let { id -> text.meaning.forEach { clips.put(layer(id, it, look.translationColor, m.plainFor(it.text)?.family ?: PLAIN, text.most.toDouble())) } }
        track().let { id -> text.verses.forEach { clips.put(layer(id, it, look.color, r.font, edged = true)) } }
        m.media.filter { it.over }.onTracks().forEach { rows -> track().let { id -> rows.forEach { clips.put(picture(id, it)) } } }
        media.put(file("m1", m.sound, "audio", r.durationMs / 1000.0, true)); clips.put(clip(track(), "audio", m.sound, 0, text.length, "m1"))
        val video = JSONObject().put("width", r.width).put("height", r.height).put("rateNum", text.rate).put("rateDen", 1)
        val timeline = JSONObject().put("id", "TL1").put("name", m.name).put("video", video).put("tracks", tracks).put("clips", clips)
        if (styled && m.background and 0xFFFFFF != 0L) timeline.put("background", JSONObject().put("kind", "color").put("color", hex(m.background)))
        return JSONObject().put("concat", "0.1.0").put("version", 2).put("name", m.name).put("video", video).put("media", media).put("tracks", tracks).put("clips", clips)
            .put("fonts", JSONArray(listOfNotNull(r.font to m.fontFile, m.plain?.let { it.family to it.file }).map { (family, file) -> JSONObject().put("family", family).put("path", "$HOME/fonts/$file") })).put("timelines", JSONArray(listOf(timeline))).put("activeTimelineId", "TL1")
    }

    /** The face the program ships. Letters it lacks are drawn with those of the phone. */
    private const val PLAIN = "Hanken Grotesk"
    /** It mixes light as light is, and the studio mixes the numbers of the screen: so a darkness has to be stronger here to look the same. */
    private const val LIGHT = 2.2
    private fun hex(color: Long) = "#%06x".format(java.util.Locale.US, color and 0xFFFFFF)
}
