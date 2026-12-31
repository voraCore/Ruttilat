package com.ruttilat.studio.data

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.studio.Mp3Places
import com.ruttilat.studio.studio.VOICE_BITRATE
import com.ruttilat.studio.studio.soundItem
import com.ruttilat.studio.studio.writeAudio
import com.ruttilat.studio.ui.listening.ListeningAyahRange
import com.ruttilat.studio.ui.listening.ListeningDownloadStore
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import java.io.File
import java.util.UUID
import kotlin.math.log10
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Verses that are being timed by hand on a recording without times: which recording, which verses, and what has its place so far. It is kept while it is
 * unfinished, with the sound it is about, and gives way to the recitation that is made of it.
 */
internal data class TimingWork(
    val id: String,
    val recording: ListeningTrackId,
    /** What the publisher calls the recording, and who recites it. */
    val recordingTitle: String, val reader: String, val source: String,
    val surahId: Int, val first: Int, val last: Int, val riwayah: Riwayah,
    val layers: TimingLayers,
    val changedAt: Long,
    /** The video that was asked for, with its look and its shape. Null where the recitation is timed for its own sake. */
    val project: StudioProject? = null,
    /** The recitation of the person's own whose verses are being timed anew. */
    val corrects: String? = null,
) {
    val folder: String get() = id

    /** The same recording with other verses of it, or of another surah. */
    fun over(surah: Int, range: IntRange, basmalah: Boolean, inOrder: Boolean): TimingWork {
        val same = surah == surahId
        val changed = layers.over(range.first, range.last, basmalah && range.first == 1 && riwayah.basmalahApart(surah), inOrder || !same)
        return copy(surahId = surah, first = range.first, last = range.last, layers = changed, project = project?.copy(surahId = surah, startAyah = range.first, endAyah = range.last,
            verseStyles = if (same) project.verseStyles else emptyMap(), verseEffects = if (same) project.verseEffects else emptyMap()))
    }

    fun toJson(): JSONObject = JSONObject().put("version", 1).put("id", id).put("source", recording.sourceId).put("edition", recording.readerId).put("chapter", recording.chapterId)
        .put("title", recordingTitle).put("reader", reader).put("publisher", source).put("surah", surahId).put("first", first).put("last", last).put("riwayah", riwayah.storageValue)
        .put("marks", layers.toJson()).put("changedAt", changedAt)
        .apply {
            recording.ayahs?.let { put("fromAyah", it.first).put("toAyah", it.last) }
            project?.let { put("project", StudioProjectCodec.encode(it)) }
            corrects?.let { put("corrects", it) }
        }

    companion object {
        fun begin(track: ListeningTrack, surah: Int, range: IntRange, riwayah: Riwayah, project: StudioProject?, nowMs: Long) = TimingWork(
            UUID.randomUUID().toString().replace("-", "").take(16), track.id, track.title.take(300), track.readerName.take(300), track.sourceName.take(100),
            surah, range.first, range.last, riwayah, TimingLayers.of(range.first, range.last, range.first == 1 && riwayah.basmalahApart(surah), 0), nowMs, project)

        fun read(json: JSONObject): TimingWork {
            require(json.getInt("version") == 1)
            val riwayah = requireNotNull(Riwayah.from(json.getString("riwayah")))
            val ayahs = if (json.has("fromAyah")) ListeningAyahRange(json.getInt("fromAyah"), json.getInt("toAyah")) else null
            return TimingWork(json.getString("id"), ListeningTrackId(json.getString("source"), json.getString("edition"), json.getString("chapter"), ayahs), json.getString("title"), json.getString("reader"), json.getString("publisher"),
                json.getInt("surah"), json.getInt("first"), json.getInt("last"), riwayah, TimingLayers.read(json.getJSONObject("marks")), json.getLong("changedAt"),
                json.optString("project").ifEmpty { null }?.let(StudioProjectCodec::decode), json.optString("corrects").ifEmpty { null }).also {
                require(it.id.matches(OwnContent.ids) && it.surahId in 1..114 && it.first >= 1 && it.last in it.first..QuranStructure.ayahCount(it.surahId, riwayah))
                require(it.layers.verses.all { verse -> verse == 0 && it.first == 1 || verse in it.first..it.last })
            }
        }
    }
}

/** The unfinished ones, each in a folder with its recording and what was measured of it. The recording can be brought again, what was timed cannot. */
internal class TimingWorks private constructor(context: Context) {
    private val context = context.applicationContext
    private val root = File(this.context.filesDir, "verse-timing")
    private val lock = Mutex()
    private val shown = MutableStateFlow<List<TimingWork>?>(null)
    /** Null until it was read once. The latest is first. */
    val items: StateFlow<List<TimingWork>?> = shown.asStateFlow()

    private fun folder(work: TimingWork) = File(root, work.folder)
    private fun soundOf(work: TimingWork) = File(folder(work), "sound")
    fun sound(work: TimingWork): File? = soundOf(work).takeIf { it.length() > 0 }
    fun bytes(work: TimingWork): Long = folder(work).listFiles().orEmpty().sumOf(File::length)

    suspend fun all(): List<TimingWork> = shown.value ?: lock.withLock { shown.value ?: scan().also { shown.value = it } }

    private suspend fun scan() = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { folder ->
            if (!folder.name.matches(OwnContent.ids)) { folder.deleteRecursively(); return@mapNotNull null }
            // A folder without its work is what was left of one that never began.
            runCatching { TimingWork.read(JSONObject(String(SafeFile.read(File(folder, WORK))))) }.getOrNull()?.takeIf { it.id == folder.name } ?: run { if (!File(folder, WORK).exists()) folder.deleteRecursively(); null }
        }.sortedByDescending { it.changedAt }
    }

    suspend fun keep(work: TimingWork) {
        all()
        lock.withLock {
            // One that was finished or deleted meanwhile does not come back.
            if (work.id in gone) return
            withContext(Dispatchers.IO) { folder(work).mkdirs(); SafeFile.write(File(folder(work), WORK), work.toJson().toString().toByteArray()) }
            shown.value = (listOf(work) + shown.value.orEmpty().filterNot { it.id == work.id }).sortedByDescending { it.changedAt }
        }
    }
    private val gone = HashSet<String>()

    suspend fun delete(work: TimingWork) {
        all()
        lock.withLock {
            gone += work.id
            shown.value = shown.value.orEmpty().filterNot { it.id == work.id }
            withContext(Dispatchers.IO) { folder(work).deleteRecursively() }
        }
    }

    /** Takes it off the list and holds its files, so the deletion can be taken back until [Removed.forget]. */
    suspend fun remove(id: String): Removed? {
        val work = all().firstOrNull { it.id == id } ?: return null
        val aside = File(root, ".gone-${UUID.randomUUID()}")
        return lock.withLock { withContext(Dispatchers.IO) {
            checkTold(folder(work).renameTo(aside)) { say(R.string.device_save_failed) }
            shown.value = shown.value.orEmpty().filterNot { it.id == id }
            Removed(work, aside)
        } }
    }
    inner class Removed(val work: TimingWork, private val aside: File) {
        suspend fun takeBack() = withContext(Dispatchers.IO) { lock.withLock { if (aside.renameTo(folder(work))) shown.value = (shown.value.orEmpty() + work).sortedByDescending { it.changedAt } } }
        suspend fun forget() = withContext(Dispatchers.IO) { aside.deleteRecursively(); Unit }
    }

    /** The recording as one file on the device: what is already kept of it, or what its publisher gives. */
    suspend fun bring(work: TimingWork, sources: StudioSourceAudioResolver, downloads: ListeningDownloadStore): File = withContext(Dispatchers.IO) {
        val sound = soundOf(work)
        sound(work)?.let { return@withContext it }
        folder(work).mkdirs()
        bringRecording(context, work.recording, sources, downloads, folder(work), sound)
        sound
    }

    /** What was measured of the voice, so a long recording is read once. A step is one byte, by the ear's measure of loudness. */
    suspend fun voice(work: TimingWork): VoiceLevels? = withContext(Dispatchers.IO) {
        runCatching { File(folder(work), VOICE).takeIf(File::isFile)?.readBytes() }.getOrNull()?.let { bytes -> VoiceLevels(FloatArray(bytes.size) { heard[bytes[it].toInt() and 0xFF] }, 0) }
    }
    suspend fun keepVoice(work: TimingWork, voice: VoiceLevels) = withContext(Dispatchers.IO) {
        if (folder(work).isDirectory) runCatching { File(folder(work), VOICE).writeBytes(ByteArray(voice.levels.size) { at -> val level = voice.levels[at]
            (if (level <= 0f) 0 else (255 + 63.75 * log10(level.coerceAtMost(1f).toDouble())).toInt().coerceIn(1, 255)).toByte() }) }
        Unit
    }

    companion object {
        private const val WORK = "work.json"
        private const val VOICE = "voice"
        private val heard = FloatArray(256) { if (it == 0) 0f else 10.0.pow((it - 255) / 63.75).toFloat() }
        private var shared: TimingWorks? = null

        @Synchronized fun from(context: Context): TimingWorks {
            val app = context.applicationContext
            return shared?.takeIf { it.context === app } ?: TimingWorks(app).also { shared = it }
        }
    }
}

/** How long the sound of a file is, as the file says. */
internal fun soundLength(file: File): Long {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(file.absolutePath)
        (0 until extractor.trackCount).map(extractor::getTrackFormat).first { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }.getLong(MediaFormat.KEY_DURATION) / 1000
    } finally { extractor.release() }
}

/** A recording as one file: what is already kept of it, or what its publisher gives. A film is kept as its sound, and several files as one, so there is one clock for all of it. */
internal suspend fun bringRecording(context: Context, track: ListeningTrackId, sources: StudioSourceAudioResolver, downloads: ListeningDownloadStore, folder: File, out: File) {
    val source = sources.source(track.sourceId) ?: throw ToldIOException(say(R.string.source_recitations_not_available_now))
    val parts = downloads.findRecording(track)?.parts ?: source.recordingParts(track)
    if (parts.isEmpty()) throw ToldIOException(say(R.string.publisher_has_no_sound_file_recording))
    val brought = parts.mapIndexed { index, part -> File(folder, "part-$index").also { downloads.bring(part, it) } }
    if (brought.size == 1 && !hasFilm(brought[0])) {
        Mp3Places.write(brought[0])
        checkTold(brought[0].renameTo(out)) { say(R.string.device_save_failed) }
        return
    }
    val joined = File(folder, "joined.m4a")
    brought.forEach { Mp3Places.write(it) }
    writeAudio(context, brought.map { soundItem(Uri.fromFile(it), 0, soundLength(it)) }, joined, say(R.string.device_save_failed), VOICE_BITRATE)
    checkTold(joined.renameTo(out)) { say(R.string.device_save_failed) }
    brought.forEach(File::delete)
}

internal fun hasFilm(file: File): Boolean = MediaExtractor().run {
    try { setDataSource(file.absolutePath); (0 until trackCount).any { getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true } } catch (_: Exception) { false } finally { release() }
}
