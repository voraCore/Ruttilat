package com.ruttilat.studio.studio

import com.ruttilat.studio.data.voicePlan
import android.content.Context
import android.graphics.Paint
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.OptIn
import androidx.core.content.res.ResourcesCompat
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.transformer.Composition
import androidx.media3.transformer.Effects
import android.os.Build
import com.ruttilat.studio.data.tell
import android.annotation.SuppressLint
import com.ruttilat.studio.R
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.TimingFiles
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.Verse
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.WarshMushaf
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.requireTold
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sourceEndMs
import com.ruttilat.studio.data.timedRecitation
import com.ruttilat.studio.data.told
import com.ruttilat.studio.studio.editors.Carried
import com.ruttilat.studio.studio.editors.EditorExport
import com.ruttilat.studio.studio.editors.ExportMaterial
import com.ruttilat.studio.studio.editors.LaidText
import com.ruttilat.studio.studio.editors.PackageExport
import com.ruttilat.studio.studio.editors.PhoneExport
import com.ruttilat.studio.studio.editors.PlainFont
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * What is taken out of a project for another program, and where it goes: one compressed file, a folder, or, where [destination] is null, the
 * downloads of the phone. [scene] asks for the picture behind the text as a film.
 */
internal class SoundExport(val destination: Uri?, val folder: Boolean, val wave: Boolean, val program: EditorExport, val laid: LaidText = LaidText.FRAMES, val carried: Carried = Carried.STYLED, val scene: Boolean = false)

/** What was made: the file that is opened, or shared, and the folder of the phone it is in when the app chose it. */
internal class HandedOver(val file: Uri?, val mime: String, val folder: String?)

/**
 * The recitation of a project beside everything another program needs to put its text over it: captions, markers, data, the font and how to
 * use them. All of it runs on one clock that begins with the first moment of the sound.
 */
@OptIn(UnstableApi::class)
internal class SoundPackage(private val context: Context) {
    /** Writes what was asked for at the place that was chosen. */
    @SuppressLint("ResourceType") // A font is read as the bytes of its file.
    suspend fun export(project: StudioProject, surahName: String, verses: List<Verse>, source: String, translator: String, wanted: SoundExport, onProgress: (Int) -> Unit): HandedOver = withContext(Dispatchers.IO) {
        val program = wanted.program
        val phone = program as? PhoneExport
        requireTold(project.includeRecitation && project.sourceAudioComplete && project.frames.isNotEmpty()) { say(R.string.project_not_ready) }
        val work = File(context.cacheDir, "ruttilat-sound-${UUID.randomUUID()}")
        val room = if (wanted.destination == null) { if (Build.VERSION.SDK_INT >= 29) DownloadsRoom(context) else tell(say(R.string.chosen_place_cannot_opened_choose_another)) } else if (phone != null) FileRoom(context, wanted.destination) else if (wanted.folder) TreeRoom(context, wanted.destination) else null
        var done = false
        try {
            checkTold(work.mkdirs()) { say(R.string.device_save_failed) }
            val name = nameOf(project)
            room?.open(name)
            val scene = if (wanted.scene && program.takesScene) SceneMedia(context, project, work) else null
            // The film takes most of the time where there is one.
            val filmed = scene?.needsFilm == true
            suspend fun report(value: Int) = withContext(Dispatchers.Main) { onProgress(if (filmed) FILM + value * (100 - FILM) / 100 else value) }
            val media = scene?.lay { behind, file -> VideoExporter(context).export(behind, surahName, verses, null, file) { value -> onProgress((value * FILM / 100).coerceAtLeast(1)) } }.orEmpty()
            report(2)
            val (width, height) = SceneRenderer.dimensions(project)
            val timed = project.timedRecitation(surahName, source, width, height, translator) { frame -> if (program.lays.isEmpty()) null else VerseSheet(context, project, surahName, frame, width, height).written() }
            val wave = wanted.wave && program.takesWave
            val whole = File(work, "audio.wav")
            writeWave(project, whole, File(work, "voice.m4a"))
            report(if (wave) 70 else 45)
            val sound = if (wave) whole else File(work, "audio.m4a").also { writeAudio(context, listOf(soundItem(whole.toUri(), 0, project.durationMs())), it, say(R.string.sound_files_failed)); report(70) }
            val warsh = timed.riwayah == Riwayah.WARSH
            val letters = context.resources.openRawResource(if (warsh) R.font.uthmanic_warsh else R.font.uthmanic_hafs).use { it.readBytes() }
            val material = ExportMaterial(timed, wanted.laid, wanted.carried, name, sound.name, if (warsh) WARSH_FONT else HAFS_FONT, letters, System.currentTimeMillis(), say(R.string.verses), say(R.string.translation), say(R.string.details),
                media, sound, project.background, PlainFont("NotoSansArabic.ttf", "Noto Sans Arabic", context.resources.openRawResource(R.font.arabic).use { it.readBytes() }).takeIf { program.lays.isNotEmpty() }, wordWidth(timed.riwayah))
            val made = if (phone != null) {
                val file = phone.project(material)
                val place = checkNotNull(room)
                val opened = place.put(file.name, file.mime) { file.write(it) }
                report(90)
                HandedOver(opened, file.mime, place.shown)
            } else {
                val files = listOf(GUIDE to guide(program as PackageExport, material).toByteArray()) + program.files(material) + font(material, warsh)
                val media = (listOf(sound) + material.mediaFiles.map { it.file }).map { program.pathOf(material, it.name) to it }
                if (room != null) {
                    media.forEach { (path, file) -> room.put(path, "application/octet-stream") { copy(file, it) } }
                    files.forEachIndexed { index, (path, bytes) -> room.put(path, "application/octet-stream") { it.write(bytes) }; report(80 + 19 * (index + 1) / files.size) }
                    HandedOver(null, "", null)
                } else {
                    val place = checkNotNull(wanted.destination)
                    context.contentResolver.openOutputStream(place, "w")?.buffered()?.let { stream -> ZipOutputStream(stream).use { zip ->
                        // The names of the files are plain Latin letters, so every program opens them.
                        files.first { it.first == GUIDE }.let { (path, bytes) -> zip.putNextEntry(ZipEntry(path)); zip.write(bytes); zip.closeEntry() }
                        media.forEach { (path, file) ->
                            zip.setLevel(if (file.extension == "wav") Deflater.BEST_SPEED else Deflater.NO_COMPRESSION)
                            zip.putNextEntry(ZipEntry(path)); copy(file, zip); zip.closeEntry()
                        }
                        report(92)
                        zip.setLevel(Deflater.DEFAULT_COMPRESSION)
                        files.filter { it.first != GUIDE }.forEach { (path, bytes) -> zip.putNextEntry(ZipEntry(path)); zip.write(bytes); zip.closeEntry() }
                    } } ?: throw ToldIOException(say(R.string.chosen_place_cannot_opened_choose_another))
                    HandedOver(place, "application/zip", null)
                }
            }
            currentCoroutineContext().ensureActive()
            room?.finish()
            done = true
            report(100)
            made
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { throw IOException(error.told() ?: say(R.string.sound_files_failed), error) }
        finally {
            withContext(NonCancellable) {
                // Half a package is of no use to anyone.
                if (!done) {
                    room?.undo()
                    if (room == null) wanted.destination?.let { runCatching { DocumentsContract.deleteDocument(context.contentResolver, it) } }
                }
                work.deleteRecursively()
            }
        }
    }

    private suspend fun copy(from: File, to: OutputStream) = from.inputStream().use { input ->
        val buffer = ByteArray(256 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            to.write(buffer, 0, count)
        }
    }

    /** The voice as the film plays it, untouched by another encoding, with its silence before and after. */
    private suspend fun writeWave(project: StudioProject, target: File, besides: File) {
        val lengthMs = project.sourceEndMs() - project.leadInMs
        val single = project.timingAudioUri?.let { SoundPart(it.toUri(), project.timingOffsetMs, lengthMs) }
        requireTold(project.sourceAudioPages.isNotEmpty() || single != null) { say(R.string.load_recitation_project_before_exporting) }
        val beside = besideVoice(project)
        // Sounds beside the voice may begin before it, so the silence is a part of the whole then.
        val lead = if (beside.isEmpty()) 0L else project.leadInMs
        WaveFile(target, project.leadInMs - lead).use { wave ->
            writeAudio(context, Composition.Builder(listOf(narration(project.sourceAudioPages, single, lead, if (beside.isEmpty()) 0 else project.tailOutMs, project.voicePlan(), project.leadInMs)) + beside).setEffects(Effects(listOf(TeeAudioProcessor(wave)), emptyList())).build(), besides, say(R.string.sound_files_failed))
            wave.finish(project.durationMs())
        }
        besides.delete()
        checkTold(target.length() > 44) { say(R.string.sound_files_failed) }
    }

    /** The width of a word in ems, in the font that goes with the text. */
    private fun wordWidth(riwayah: Riwayah): (String) -> Float {
        val paint = Paint().apply { typeface = ResourcesCompat.getFont(context, if (riwayah == Riwayah.WARSH) R.font.uthmanic_warsh else R.font.uthmanic_hafs); textSize = 100f }
        // The signs of Warsh have places of their own that not every phone gives them. A space is a space everywhere.
        val ink = if (riwayah == Riwayah.WARSH) WarshMushaf.from(context).ink else null
        return { word -> if (ink == null || word == " ") paint.measureText(word) / 100f else ink.width(word) }
    }

    /** The font that draws every sign of this text, as its makers distribute it, with their conditions. */
    private fun font(m: ExportMaterial, warsh: Boolean): List<Pair<String, ByteArray>> {
        fun asset(path: String) = context.assets.open(path).use { it.readBytes() }
        return listOfNotNull(m.plain?.let { "font/${it.file}" to it.bytes }, m.plain?.let { "font/NotoSansArabic-OFL.txt" to asset("fonts/NotoSansArabic-OFL.txt") }) + listOf("font/${m.fontFile}" to m.font, "font/KFGQPC-EULA.txt" to asset("fonts/KFGQPC-Hafs-EULA.txt")) + if (warsh) listOf("font/KFGQPC-Warsh-NOTICE.txt" to asset("fonts/KFGQPC-Warsh-NOTICE.txt")) else emptyList()
    }

    /** The page of the program itself, with what this recitation is written into it. */
    private fun guide(program: PackageExport, m: ExportMaterial): String {
        val r = m.r
        fun safe(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val whole = r.verses.filter { it.words == null }.joinToString(say(R.string.list_separator)) { if (it.ayah == 0) say(R.string.basmalah) else numeral(it.ayah) }
        return InterfaceText.resources().openRawResource(program.guide).use { it.readBytes().toString(Charsets.UTF_8) }
            .let { if (r.meaning.isEmpty()) it.replace(Regex("<!--translation-->.*?<!--/translation-->", RegexOption.DOT_MATCHES_ALL), "") else it.replace("{translator}", safe(r.translator)) }
            .replace("{folder}", m.name)
            .replace("{title}", safe("${r.surahName} ${numeral(r.fromAyah)}" + if (r.toAyah > r.fromAyah) " - ${numeral(r.toAyah)}" else ""))
            .replace("{reader}", safe(r.reader)).replace("{source}", safe(r.source)).replace("{sound}", m.sound).replace("{font}", r.font)
            .replace("{fontfile}", m.fontFile).replace("{plainfont}", m.plain?.file.orEmpty()).replace("{rate}", r.frameRate.toString())
            .replace("{timing}", if (r.usesQua) "<p dir=\"ltr\">${TimingFiles.QUA_NOTICE}</p>" else "")
            .replace("{whole}", if (whole.isEmpty()) "" else "<p>${say(R.string.verses_timed_whole, whole)}</p>")
    }

    companion object {
    fun nameOf(project: StudioProject) = "Ruttilat-%03d-%03d-%03d".format(Locale.US, project.surahId, project.startAyah, project.endAyah)
        /** How much of the whole the film takes, in hundredths. */
        private const val FILM = 80
        const val GUIDE = "guide.html"
        const val HAFS_FONT = "UthmanicHafs-v-3.0.ttf"
        const val WARSH_FONT = "UthmanicWarsh-v-3.0.ttf"
        /** Two channels of sixteen bits at 48 thousand samples in a second, the most a recording here has. */
        fun waveBytes(durationMs: Long): Long = durationMs * 192
        fun compactBytes(durationMs: Long): Long = durationMs * 16
        /** Older programs do not read a longer wave file. */
        const val LONGEST_WAVE_MS = 3 * 60 * 60_000L
    }
}

/** Sixteen-bit sound as it comes, with silence before it, written as a wave file. */
@OptIn(UnstableApi::class)
internal class WaveFile(target: File, private val leadMs: Long) : TeeAudioProcessor.AudioBufferSink, AutoCloseable {
    private val file = RandomAccessFile(target, "rw").apply { setLength(0); write(ByteArray(HEADER)) }
    private val out = java.io.BufferedOutputStream(object : OutputStream() {
        override fun write(value: Int) = file.write(value)
        override fun write(bytes: ByteArray, offset: Int, length: Int) = file.write(bytes, offset, length)
    }, 256 * 1024)
    private var rate = 0
    private var channels = 0
    private var encoding = C.ENCODING_INVALID
    private var written = 0L

    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        if (written > 0) { check(sampleRateHz == rate && channelCount == channels) { "The sound changed its shape" }; this.encoding = encoding; return }
        rate = sampleRateHz; channels = channelCount; this.encoding = encoding
    }

    override fun handleBuffer(buffer: ByteBuffer) {
        if (written == 0L) silence(leadMs * rate / 1000)
        val source = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if (encoding == C.ENCODING_PCM_16BIT) { val bytes = ByteArray(source.remaining()); source.get(bytes); out.write(bytes); written += bytes.size }
        else while (source.hasRemaining()) {
            val value = (pcmSample(source, encoding) * 32767).toInt().coerceIn(-32768, 32767)
            out.write(value and 0xFF); out.write(value shr 8 and 0xFF); written += 2
        }
    }

    private fun silence(frames: Long) {
        val empty = ByteArray(64 * 1024)
        var left = frames * channels * 2
        written += left
        while (left > 0) { val part = minOf(left, empty.size.toLong()).toInt(); out.write(empty, 0, part); left -= part }
    }

    /** Exactly as long as the film, to the sample. */
    fun finish(durationMs: Long) {
        checkTold(rate > 0 && channels > 0 && written > 0) { say(R.string.sound_files_failed) }
        val frames = durationMs * rate / 1000
        val missing = frames - written / (channels * 2)
        if (missing > 0) silence(missing)
        out.flush()
        val size = frames * channels * 2
        file.setLength(HEADER + size)
        file.seek(0)
        file.write(ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt((36 + size).toInt()).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(channels.toShort()).putInt(rate).putInt(rate * channels * 2).putShort((channels * 2).toShort()).putShort(16).put("data".toByteArray()).putInt(size.toInt()).array())
    }

    override fun close() { runCatching { out.flush() }; file.close() }
    private companion object { const val HEADER = 44 }
}
