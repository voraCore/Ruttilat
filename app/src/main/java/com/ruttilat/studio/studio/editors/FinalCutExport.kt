package com.ruttilat.studio.studio.editors

import com.ruttilat.studio.R
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.TimedLook
import kotlin.math.roundToInt

/**
 * The project in the format Apple publishes for its editor and other editors import: the sound, and every piece of text as a title.
 * https://developer.apple.com/documentation/professional-video-applications/fcpxml-reference
 */
internal object FinalCutExport : PackageExport {
    override val id = "fcpxml"
    override val label = R.string.final_cut_and_resolve
    override val about = R.string.final_cut_about
    override val guide = R.raw.guide_final_cut
    override val writtenFor = "FCPXML 1.9: Final Cut Pro 10.4.9 and later, DaVinci Resolve 17 and later"
    override val place = EditorPlace.COMPUTER
    override val lays = LaidText.entries
    override val takesScene = true

    override fun leftBehind(project: StudioProject, carried: Carried): List<Int> =
        (if (carried == Carried.TEXT) emptyList() else lookLeftBehind(project)) + if (carried == Carried.FULL) motionLeftBehind(project) else emptyList()

    override fun files(m: ExportMaterial): List<Pair<String, ByteArray>> = listOf("${m.name}.fcpxml" to xml(m).toByteArray())

    fun xml(m: ExportMaterial): String {
        val r = m.r
        val styled = m.carried != Carried.TEXT
        val look = if (styled) r.look else TimedLook(color = 0xFFFFFFFF, translationColor = 0xFFFFFFFF, detailColor = 0xFFFFFFFF, heard = r.look.heard)
        val motion = if (m.carried == Carried.FULL) r.look.motion else null
        val sound = m.sound
        val name = m.name
        val text = LaidRecitation(r, m.laid, m.width, styled = styled)
        fun time(frames: Long) = if (frames == 0L) "0s" else "${frames * 100}/${text.rate * 100}s"
        fun frame(ms: Long) = ms * text.rate / 1000
        val short = minOf(r.width, r.height)
        val drawn = if (styled) r.look.motion else TextEffects()
        val scale = short / 360.0
        val edges = buildString {
            if (drawn.strokeWidth > 0) append(" strokeColor=\"${color(drawn.strokeColor)}\" strokeWidth=\"${number(drawn.strokeWidth * scale / 2)}\"")
            if (drawn.shadowRadius > 0) append(" shadowColor=\"${color(drawn.shadowColor)}\" shadowOffset=\"${number(kotlin.math.hypot(drawn.shadowDx, drawn.shadowDy) * scale)} 315\" shadowBlurRadius=\"${number(drawn.shadowRadius * scale)}\"")
        }
        /** The motions, in the elements the format has for them: first the change of place or size, then the opacity. */
        fun motions(row: TextLayer): String {
            if (motion == null) return ""
            val length = row.until - row.from
            fun frames(ms: Long, most: Long) = (ms * text.rate / 1000).coerceAtMost(most)
            val lasts = if (row.opens) frames(motion.entranceDurationMs, length - 1) else 0
            fun curve(name: String, value: (Double) -> String) = "       <adjust-transform><param name=\"$name\"><keyframeAnimation>" +
                listOf(0L to 1.0, lasts to 0.0).joinToString("") { (at, left) -> "<keyframe time=\"${time(at)}\" value=\"${value(left)}\" interp=\"easeOut\"/>" } + "</keyframeAnimation></param></adjust-transform>\n"
            // Places are counted in hundredths of the height, upwards.
            val arrival = if (lasts < 2) "" else when (motion.entrance) {
                "slideUp" -> curve("position") { "0 ${number(-3.6 * it)}" }; "slideDown" -> curve("position") { "0 ${number(3.6 * it)}" }
                "zoomIn" -> curve("scale") { number(1 - .14 * it).let { size -> "$size $size" } }; "zoomOut" -> curve("scale") { number(1 + .16 * it).let { size -> "$size $size" } }
                else -> ""
            }
            val most = if (row.arrives && row.leaves) length / 2 else length
            val coming = if (row.arrives) frames(motion.fadeInMs, most) else 0
            val going = if (row.leaves) frames(motion.fadeOutMs, most) else 0
            return arrival + if (coming + going <= 0) "" else "       <adjust-blend><param name=\"amount\">" + (if (coming > 0) "<fadeIn type=\"linear\" duration=\"${time(coming)}\"/>" else "") +
                (if (going > 0) "<fadeOut type=\"linear\" duration=\"${time(going)}\"/>" else "") + "</param></adjust-blend>\n"
        }
        val styles = StringBuilder()
        var count = 0
        fun title(row: TextLayer, lane: Int, font: String, color: Long, edges: String = ""): String {
            val lit = row.lit
            val runs = if (lit == null) listOf(row.text to color) else listOf(row.text.substring(0, lit.first) to color, row.text.substring(lit) to look.heard, row.text.substring(lit.last + 1) to color).filter { it.first.isNotEmpty() }
            val first = count + 1
            count += runs.size
            val place = "${(row.x * r.width).roundToInt()} ${(-row.y * r.height).roundToInt()}"
            return "      <title ref=\"r3\" lane=\"$lane\" offset=\"${time(row.from)}\" start=\"0s\" duration=\"${time(row.until - row.from)}\" name=\"${safe(row.text.replace('\n', ' ').take(60))}\">\n" +
                "       <param name=\"Position\" key=\"9999/999166631/999166633/1/100/101\" value=\"$place\"/>\n" +
                "       <text>" + runs.withIndex().joinToString("") { (i, run) -> "<text-style ref=\"ts${first + i}\">${safe(run.first)}</text-style>" } + "</text>\n" +
                runs.withIndex().joinToString("") { (i, run) -> "       <text-style-def id=\"ts${first + i}\"><text-style font=\"${safe(font)}\" fontSize=\"${row.px.roundToInt()}\" fontColor=\"${color(run.second)}\"$edges alignment=\"center\"/></text-style-def>\n" } + motions(row) + "      </title>\n"
        }
        // Every track of the picture is under those of the text.
        val texts = maxOf(1, m.media.filter { !it.over }.onTracks().size)
        text.verses.forEach { styles.append(title(it, texts + 2, r.font, look.color, edges)) }
        text.meaning.forEach { styles.append(title(it, texts + 1, m.plainFor(it.text)?.family ?: "Helvetica", look.translationColor)) }
        text.details.forEachIndexed { index, rows -> rows.forEach { styles.append(title(it, texts + 3 + index, m.plainFor(it.text)?.family ?: "Helvetica", it.color ?: look.detailColor)) } }
        val length = time(text.length)
        val under = m.media.filter { !it.over }.onTracks()
        fun picture(it: LaidMedia, lane: Int): String {
            val name = m.mediaFiles.indexOfFirst { file -> file.name == it.name }
            val size = number(it.enlarged(r.width, r.height))
            val span = "lane=\"$lane\" offset=\"${time(frame(it.fromMs))}\" name=\"${it.name}\" start=\"${time(frame(it.sourceMs))}\" duration=\"${time((frame(it.untilMs) - frame(it.fromMs)).coerceAtLeast(1))}\""
            // Places are counted in hundredths of the height, upwards.
            val look = (if (it.volume <= 0 && it.facts.sounds) "<adjust-volume amount=\"-96dB\"/>" else "").let { quiet ->
                "<adjust-conform type=\"fit\"/><adjust-transform position=\"${number(it.x * 100.0 * r.width / r.height)} ${number(it.y * -100.0)}\" scale=\"$size $size\"/>" + (if (it.opacity < 1) "<adjust-blend amount=\"${number(it.opacity.toDouble())}\"/>" else "") + quiet }
            return if (it.video) "      <asset-clip ref=\"m$name\" $span>$look</asset-clip>\n" else "      <video ref=\"m$name\" $span>$look</video>\n"
        }
        val pictures = under.withIndex().joinToString("") { (lane, rows) -> rows.joinToString("") { picture(it, lane + 1) } } +
            m.media.filter { it.over }.onTracks().withIndex().joinToString("") { (lane, rows) -> rows.joinToString("") { picture(it, under.size + 4 + text.details.size + lane) } }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE fcpxml>\n<fcpxml version=\"1.9\">\n <resources>\n" +
            "  <format id=\"r1\" name=\"FFVideoFormatRateUndefined\" frameDuration=\"100/${text.rate * 100}s\" width=\"${r.width}\" height=\"${r.height}\" colorSpace=\"1-1-1 (Rec. 709)\"/>\n" +
            "  <asset id=\"r2\" name=\"${safe(sound)}\" start=\"0s\" duration=\"$length\" hasAudio=\"1\" audioSources=\"1\" audioChannels=\"2\"><media-rep kind=\"original-media\" src=\"./$sound\"/></asset>\n" +
            m.mediaFiles.withIndex().joinToString("") { (i, it) ->
                "  <format id=\"f$i\" ${if (it.video) "" else "name=\"FFVideoFormatRateUndefined\" "}${if (it.video) "frameDuration=\"100/${text.rate * 100}s\" " else ""}width=\"${it.facts.wide}\" height=\"${it.facts.tall}\"/>\n" +
                    "  <asset id=\"m$i\" name=\"${it.name}\" start=\"0s\" duration=\"${if (it.video) time(frame(it.facts.lengthMs)) else "0s"}\" hasVideo=\"1\" format=\"f$i\"${if (it.facts.sounds) " hasAudio=\"1\" audioSources=\"1\" audioChannels=\"2\"" else ""}><media-rep kind=\"original-media\" src=\"./${it.name}\"/></asset>\n" } +
            "  <effect id=\"r3\" name=\"Basic Title\" uid=\".../Titles.localized/Bumper:Opener.localized/Basic Title.localized/Basic Title.moti\"/>\n </resources>\n" +
            " <library>\n  <event name=\"${safe(name)}\">\n   <project name=\"${safe(name)}\">\n    <sequence format=\"r1\" duration=\"$length\" tcStart=\"0s\" tcFormat=\"NDF\" audioLayout=\"stereo\" audioRate=\"48k\">\n     <spine>\n" +
            "      <gap name=\"Gap\" offset=\"0s\" start=\"0s\" duration=\"$length\">\n" +
            "      <asset-clip ref=\"r2\" lane=\"-1\" offset=\"0s\" name=\"${safe(sound)}\" start=\"0s\" duration=\"$length\" audioRole=\"dialogue\"/>\n" + pictures + styles +
            "      </gap>\n     </spine>\n    </sequence>\n   </project>\n  </event>\n </library>\n</fcpxml>\n"
    }

    private fun number(value: Double) = "%.3f".format(java.util.Locale.US, value).trimEnd('0').trimEnd('.')
    private fun safe(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun color(value: Long) = listOf(16, 8, 0).joinToString(" ") { "%.4f".format(java.util.Locale.US, (value shr it and 0xFF) / 255.0) } + " 1"
}
