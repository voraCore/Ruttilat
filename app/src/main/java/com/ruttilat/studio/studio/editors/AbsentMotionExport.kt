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
import kotlin.math.ceil
import org.json.JSONArray
import org.json.JSONObject

/**
 * A package of AbsentMotion: its project as XML, with the sound, the film and the font beside it in one compressed file. The program is open,
 * and this is written by what its own importer reads. https://github.com/Comett1225/AbsentMotion
 */
internal object AbsentMotionExport : PhoneExport {
    override val id = "absentmotion"
    override val label = R.string.absentmotion
    override val about = R.string.absentmotion_about
    override val writtenFor = "AbsentMotion 5.7.1 for Android, package version 1"
    override val lays = LaidText.entries
    override val takesScene = true
    override val packageName = "app.absentmotion"
    override val page = "https://github.com/Comett1225/AbsentMotion/releases/latest"
    override val steps = listOf(R.string.open_in_the_program, if (Build.VERSION.SDK_INT >= 29) R.string.absentmotion_step_open else R.string.absentmotion_step_open_chosen)
    override val opensFiles = true

    override fun leftBehind(project: StudioProject, carried: Carried): List<Int> =
        (if (carried == Carried.TEXT) emptyList() else lookLeftBehind(project)) + if (carried == Carried.FULL) motionLeftBehind(project) else emptyList()

    override fun fileName(name: String) = "${fileFor("AbsentMotion", name)}.absproj"
    override fun project(m: ExportMaterial) = ProjectFile(fileName(m.name), "application/octet-stream") { out -> write(m, out) }

    private const val SOUND = "amproj:media/1_"
    private const val PICTURE = "amproj:media/2_"
    /** The program writes a size as a third of the height of its letters. */
    private const val SIZE = 3f

    private fun write(m: ExportMaterial, out: OutputStream) = ZipOutputStream(out).let { zip ->
        fun put(path: String, write: () -> Unit) { zip.putNextEntry(ZipEntry(path)); write(); zip.closeEntry() }
        val fonts = listOfNotNull(m.fontFile to m.font, m.plain?.let { it.file to it.bytes })
        val media = listOfNotNull(m.soundFile?.let { Triple(SOUND + m.sound, m.sound, it) }) + m.mediaFiles.map { Triple(PICTURE + it.name, it.name, it.file) }
        put("project.xml") { zip.write(xml(m).toByteArray()) }
        // Sound and film are compressed already.
        zip.setLevel(Deflater.NO_COMPRESSION)
        media.forEach { (uri, _, file) -> put(uri.removePrefix("amproj:")) { file.inputStream().use { it.copyTo(zip) } } }
        zip.setLevel(Deflater.DEFAULT_COMPRESSION)
        fonts.forEach { (file, bytes) -> put("fonts/1_$file") { zip.write(bytes) } }
        put("manifest.json") {
            zip.write(JSONObject().put("format", "absentmotion-package").put("version", 1).put("title", m.name).put("project", "project.xml")
                .put("media", JSONArray(media.map { (uri, name, _) -> JSONObject().put("uri", uri).put("file", name).put("entry", uri.removePrefix("amproj:")) })).put("fonts", JSONArray(fonts.map { (file, _) -> JSONObject().put("font", font(file)).put("entry", "fonts/1_$file") })).toString(1).toByteArray())
        }
        zip.finish()
    }

    private fun font(file: String) = "imported?name=$file"

    fun xml(m: ExportMaterial): String {
        val r = m.r
        val styled = m.carried != Carried.TEXT
        val look = if (styled) r.look else TimedLook(color = 0xFFFFFFFF, translationColor = 0xFFFFFFFF, detailColor = 0xFFFFFFFF, heard = r.look.heard)
        val motion = if (m.carried == Carried.FULL) r.look.motion else null
        val drawn = if (styled) r.look.motion else TextEffects()
        val text = LaidRecitation(r, m.laid, m.width, over = true, styled)
        val short = minOf(r.width, r.height)
        fun ms(frame: Long) = frame * 1000 / text.rate
        val last = ms(text.length) - 1
        var count = 0
        fun times(from: Long, until: Long) = "startTime=\"${ms(from)}\" endTime=\"${ms(until) - 1}\""
        /** The outline and the shadow. Only the verses have them in the studio. */
        val edges = buildString {
            val part = short / 360.0
            if (drawn.strokeWidth > 0) append("<border direction=\"outside\" id=\"1\"><color value=\"${color(drawn.strokeColor)}\"/><size value=\"${number(drawn.strokeWidth * part)}\"/></border>")
            if (drawn.shadowRadius > 0) append("<shadow direction=\"outside\"><color value=\"${color(drawn.shadowColor or 0xFF000000)}\"/><opacity value=\"${number((drawn.shadowColor shr 24 and 0xFF) / 255.0)}\"/><size value=\"${number(drawn.shadowRadius * part)}\"/>" +
                "<offset value=\"${number(drawn.shadowDx * part)},${number(drawn.shadowDy * part)}\"/></shadow>")
        }
        /** The place, the size and the opacity, still or as points in the part of the layer they come at. */
        fun transform(row: TextLayer, x: Double, y: Double): String {
            val length = (ms(row.until) - ms(row.from)).coerceAtLeast(1).toDouble()
            fun point(at: Double, value: String, curve: String = "") = "<kf t=\"${number(at.coerceIn(0.0, 1.0))}\" v=\"$value\"$curve/>"
            val arrival = if (motion == null || !row.opens) 0.0 else motion.entranceDurationMs / length
            val still = "${number(x)},${number(y)},0"
            fun arrive(first: String, then: String) = point(0.0, first) + point(arrival, then, " e=\"cubicBezier 0 0 0.3 1\"")
            val travel = .036 * r.height
            val place = when (motion?.entrance.takeIf { arrival > 0 }) {
                "slideUp" -> "<location>${arrive("${number(x)},${number(y + travel)},0", still)}</location>"; "slideDown" -> "<location>${arrive("${number(x)},${number(y - travel)},0", still)}</location>"
                "zoomIn" -> "<location value=\"$still\"/><scale>${arrive("0.86,0.86", "1,1")}</scale>"; "zoomOut" -> "<location value=\"$still\"/><scale>${arrive("1.16,1.16", "1,1")}</scale>"
                else -> "<location value=\"$still\"/>"
            }
            val most = if (row.arrives && row.leaves) .5 else 1.0
            val coming = if (motion == null || !row.arrives) 0.0 else (motion.fadeInMs / length).coerceAtMost(most)
            val going = if (motion == null || !row.leaves) 0.0 else (motion.fadeOutMs / length).coerceAtMost(most)
            val fade = if (coming + going <= 0) "" else "<opacity>" + (if (coming > 0) point(0.0, "0") + point(coming, "1") else point(0.0, "1")) + (if (going > 0) (if (coming < 1 - going) point(1 - going, "1") else "") + point(1.0, "0") else "") + "</opacity>"
            return "<transform>$place$fade</transform>"
        }
        fun layer(row: TextLayer, name: String, tint: Long, face: String, wide: Float, edges: String = ""): String =
            " <text id=\"${++count}\" label=\"${safe(name)}\" ${times(row.from, row.until)} fillType=\"color\" mediaFillMode=\"fill\" size=\"${number(row.px / SIZE.toDouble())}\" font=\"${safe(face)}\" wrapWidth=\"${ceil(wide).toInt()}\" align=\"center\" textMetrics=\"pixel\">" +
                "${transform(row, (.5 + row.x) * r.width, (.5 + row.y) * r.height)}<fillColor value=\"${color(tint)}\"/>$edges<content>${safe(row.text)}</content></text>\n"
        val face = font(m.fontFile)
        fun plain(row: TextLayer) = m.plainFor(row.text)?.let { font(it.file) } ?: PLAIN
        val media = buildString {
            append(" <media uri=\"$SOUND${m.sound}\" filename=\"${m.sound}\" title=\"${m.sound}\" type=\"${if (m.sound.endsWith("wav")) "audio/x-wav" else "audio/mp4"}\" duration=\"${r.durationMs * 1000}\" size=\"${m.soundFile?.length() ?: 0}\"/>\n")
            m.mediaFiles.forEach {
                val (wide, tall) = if (it.facts.turned % 180 == 0) it.facts.wide to it.facts.tall else it.facts.tall to it.facts.wide
                append(" <media uri=\"$PICTURE${it.name}\" filename=\"${it.name}\" title=\"${it.name}\" type=\"${it.mime}\" size=\"${it.file.length()}\" orientation=\"${it.facts.turned}\" width=\"$wide\" height=\"$tall\"" +
                    (if (it.video) " duration=\"${it.facts.lengthMs * 1000}\" fps=\"${text.rate}\"" else "") + "/>\n")
            }
        }
        fun picture(it: LaidMedia): String {
            val from = it.fromMs.coerceAtMost(last)
            val until = (it.untilMs - 1).coerceIn(from, last)
            return " <shape id=\"${++count}\" label=\"${safe(it.name)}\" startTime=\"$from\" endTime=\"$until\" fillType=\"media\" mediaFillMode=\"fill\" s=\".rect\" ${if (it.video) "fillVideo" else "fillImage"}=\"$PICTURE${it.name}\"" +
                (if (it.video) " inTime=\"${it.sourceMs}\" outTime=\"${it.sourceMs + until + 1 - from}\" speed=\"1\"" else "") +
                "><transform><location value=\"${number((.5 + it.x) * r.width)},${number((.5 + it.y) * r.height)},0\"/>" + (if (it.opacity < 1) "<opacity value=\"${number(it.opacity)}\"/>" else "") +
                "</transform>" + (if (it.video) "<gain value=\"${number(it.volume)}\"/>" else "") + "<property name=\"size\" type=\"vec2\" value=\"${number(it.wide * r.width / 2.0)},${number(it.tall * r.height / 2.0)}\"/></shape>\n"
        }
        val layers = buildString {
            m.media.filter { !it.over }.forEach { append(picture(it)) }
            append(" <audio id=\"${++count}\" label=\"${m.sound}\" startTime=\"0\" endTime=\"$last\" src=\"$SOUND${m.sound}\" inTime=\"0\" outTime=\"${last + 1}\"/>\n")
            val most = r.width * text.most
            text.details.forEach { rows -> rows.asReversed().forEach { append(layer(it, m.detailsLabel, it.color ?: look.detailColor, plain(it), most)) } }
            text.meaning.asReversed().forEach { append(layer(it, m.translationLabel, look.translationColor, plain(it), most)) }
            // The last that is written lies on top, and is the first in the list: so the first word is found there. A verse is given the room its lines need.
            text.verses.asReversed().forEach { append(layer(it, m.versesLabel, look.color, face, text.wide(it), edges)) }
            text.heard.asReversed().forEach { append(layer(it, it.text.trim(), look.heard, face, text.wide(it), edges)) }
            m.media.filter { it.over }.forEach { append(picture(it)) }
        }
        return "<?xml version='1.0' encoding='UTF-8' ?>\n<scene title=\"${safe(m.name)}\" width=\"${r.width}\" height=\"${r.height}\" exportWidth=\"${r.width}\" exportHeight=\"${r.height}\" precompose=\"dynamicResolution\" bgcolor=\"${color(if (styled) m.background else 0xFF000000)}\" totalTime=\"$last\" fps=\"${text.rate}\" am=\"app.absentmotion\" amplatform=\"android\" retime=\"freeze\" retimeAdaptFPS=\"false\">\n$media$layers</scene>\n"
    }

    /** A face the program has. Letters it lacks are drawn with those of the phone. */
    private const val PLAIN = "googlefonts?name=Roboto&weight=400"
    private fun number(value: Double) = "%.6f".format(java.util.Locale.US, value)
    private fun number(value: Float) = number(value.toDouble())
    private fun color(value: Long) = "#%08x".format(java.util.Locale.US, value and 0xFFFFFFFF)
    private fun safe(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("\n", "&#10;")
}
