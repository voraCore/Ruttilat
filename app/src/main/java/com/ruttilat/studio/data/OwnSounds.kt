package com.ruttilat.studio.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.ruttilat.studio.R
import com.ruttilat.studio.studio.cutSound
import com.ruttilat.studio.studio.Mp3Places
import com.ruttilat.studio.ui.listening.ListeningAyahRange
import com.ruttilat.studio.ui.listening.ListeningCatalog
import com.ruttilat.studio.ui.listening.ListeningDownloadStore
import com.ruttilat.studio.ui.listening.ListeningSource
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import java.io.File
import java.io.RandomAccessFile
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * One recording on the device without times: brought by a person from an address or from their files, or from a publisher for a video that is made of the
 * sound alone. [listed] ones were brought for themselves and stay until they are deleted. The others go with the last video that is made of them.
 */
internal data class OwnSound(val id: String, val title: String, val reader: String, val source: String, val address: String?, val origin: ListeningTrackId?,
    val lengthMs: Long, val bytes: Long, val addedAt: Long, val listed: Boolean) {
    /** What the timing studio, the project and the files of times call it. The surah is the one it is opened for. */
    fun track(surah: Int): ListeningTrack = origin?.let { ListeningTrack(it, title, reader, null, source) }
        ?: ListeningTrack(ListeningTrackId(OwnSounds.SOURCE, id, surah.toString()), title, reader.ifBlank { title }, null, source)

    fun toJson(): JSONObject = JSONObject().put("version", 1).put("id", id).put("title", title).put("reader", reader).put("source", source).put("address", address)
        .put("lengthMs", lengthMs).put("bytes", bytes).put("addedAt", addedAt).put("listed", listed)
        .apply { origin?.let { put("origin", trackJson(it)) } }

    companion object {
        fun read(json: JSONObject): OwnSound {
            require(json.getInt("version") == 1)
            return OwnSound(json.getString("id"), json.getString("title"), json.getString("reader"), json.getString("source"), json.optString("address").ifEmpty { null },
                json.optJSONObject("origin")?.let(::readTrack), json.getLong("lengthMs"), json.getLong("bytes"), json.getLong("addedAt"), json.getBoolean("listed"))
                .also { require(it.id.matches(OwnContent.ids) && it.lengthMs > 0 && it.title.isNotBlank()) }
        }
    }
}

internal fun trackJson(track: ListeningTrackId): JSONObject = JSONObject().put("source", track.sourceId).put("edition", track.readerId).put("chapter", track.chapterId)
    .apply { track.ayahs?.let { part -> put("from", part.first).put("to", part.last) } }
internal fun readTrack(json: JSONObject): ListeningTrackId = ListeningTrackId(json.getString("source"), json.getString("edition"), json.getString("chapter"),
    if (json.has("from")) ListeningAyahRange(json.getInt("from"), json.getInt("to")) else null)

/** The recording of a video whose verses have no times: it is heard from [fromMs] to [untilMs], and no verse is written over it. */
data class ProjectSound(val id: String, val title: String, val lengthMs: Long, val fromMs: Long = 0, val untilMs: Long = lengthMs) {
    val valid: Boolean get() = id.matches(OwnContent.ids) && title.length in 1..500 && lengthMs in 1..QuranStructure.MAX_TIMELINE_MS && fromMs >= 0 && untilMs <= lengthMs && untilMs - fromMs >= LEAST_MS
    companion object { const val LEAST_MS = 500L }
}

/** What a pasted address points to. */
internal sealed interface SoundAddress {
    data class File(val url: String) : SoundAddress
    /** The site plays its films and does not hand them over to other apps. */
    data object Films : SoundAddress
    data object Unreadable : SoundAddress

    companion object {
        private val films = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")

        fun of(written: String): SoundAddress {
            val text = written.trim().let { if (it.startsWith("http://", true)) "https" + it.substring(4) else if ("://" !in it) "https://$it" else it }
            val address = runCatching { URI(text.replace(" ", "%20")) }.getOrNull() ?: return Unreadable
            val host = address.host?.lowercase()?.removePrefix("www.") ?: return Unreadable
            if (!address.scheme.equals("https", true) || '.' !in host) return Unreadable
            if (films.any { host == it || host.endsWith(".$it") }) return Films
            // Two places where files are kept give the page of a file, and the file itself at an address beside it.
            if (host == "dropbox.com") return File(text.replace(Regex("([?&])dl=0"), "$1dl=1").let { if ("dl=1" in it) it else it + if ('?' in it) "&dl=1" else "?dl=1" })
            if (host == "drive.google.com") Regex("/file/d/([\\w-]+)").find(text)?.groupValues?.get(1)?.let { return File("https://drive.usercontent.google.com/download?id=$it&export=download&confirm=t") }
            return File(address.toASCIIString())
        }
    }
}

/** The recordings a person brought, and those behind videos of the sound alone. Each has a folder, which is whole or is not there. */
internal class OwnSounds private constructor(context: Context) {
    private val context = context.applicationContext
    private val root = File(this.context.filesDir, "own-sounds")
    private val lock = Mutex()
    private val shown = MutableStateFlow<List<OwnSound>?>(null)
    /** Null until it was read once. The latest is first. */
    val items: StateFlow<List<OwnSound>?> = shown.asStateFlow()

    suspend fun all(): List<OwnSound> = shown.value ?: lock.withLock { shown.value ?: withContext(Dispatchers.IO) { scan() }.also { shown.value = it } }

    private fun scan() = root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { folder ->
        if (!folder.name.matches(OwnContent.ids)) { folder.deleteRecursively(); return@mapNotNull null }
        runCatching { OwnSound.read(JSONObject(String(SafeFile.read(File(folder, ABOUT))))) }.getOrNull()?.takeIf { it.id == folder.name && File(folder, SOUND).length() == it.bytes }
    }.sortedByDescending { it.addedAt }

    suspend fun find(id: String): OwnSound? = all().firstOrNull { it.id == id }
    fun file(item: OwnSound): File = File(File(root, item.id), SOUND)
    fun file(id: String): File? = File(File(root, id), SOUND).takeIf { id.matches(OwnContent.ids) && it.isFile }

    /** The sound behind an address that ends in a file, of a recording or of a film. */
    suspend fun fromAddress(address: SoundAddress.File, onProgress: (Int) -> Unit): OwnSound = make { folder ->
        val brought = File(folder, "brought")
        downloadPublisherFile(address.url, brought, MOST_BYTES, readTimeoutMs = 25_000, onProgress = { loaded, total -> if (total > 0) withContext(Dispatchers.Main) { onProgress((loaded * 100 / total).toInt()) } })
        if (looksLikeAPage(brought)) throw ToldIOException(say(R.string.address_is_a_page))
        val name = runCatching { Uri.parse(address.url).lastPathSegment }.getOrNull()?.substringBeforeLast('.')?.replace('_', ' ')?.replace('+', ' ')?.trim().orEmpty()
        Brought(brought, name.takeIf { it.any(Char::isLetter) && it != "download" } ?: say(R.string.recording_from_address), "", Uri.parse(address.url).host.orEmpty().removePrefix("www."), address.url, null, true)
    }

    /** A recording or a film a person chose from their files. */
    suspend fun fromFile(uri: Uri): OwnSound = make { folder ->
        val brought = File(folder, "brought")
        context.contentResolver.openInputStream(uri)?.use { input -> brought.outputStream().use { output ->
            val buffer = ByteArray(256 * 1024)
            var size = 0L
            while (true) { currentCoroutineContext().ensureActive(); val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count); size += count; if (size > MOST_BYTES) throw FileTooLargeException() }
        } } ?: throw ToldIOException(say(R.string.chosen_file_not_opened))
        val name = runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
        Brought(brought, name?.substringBeforeLast('.')?.trim()?.ifEmpty { null } ?: say(R.string.recording_from_device), "", say(R.string.from_your_device), null, null, true)
    }

    /** The recording of a publisher for a video that is made of its sound alone. One that is here already serves again. */
    suspend fun ofRecording(track: ListeningTrack, sources: StudioSourceAudioResolver, downloads: ListeningDownloadStore): OwnSound {
        if (track.id.sourceId == SOURCE) return find(track.id.readerId) ?: throw ToldIOException(say(R.string.saved_recording_no_longer_device))
        all().firstOrNull { it.origin == track.id }?.let { return it }
        return make { folder ->
            val brought = File(folder, "brought")
            bringRecording(context, track.id, sources, downloads, folder, brought)
            Brought(brought, track.title, track.readerName, track.sourceName, null, track.id, false)
        }
    }

    private class Brought(val file: File, val title: String, val reader: String, val source: String, val address: String?, val origin: ListeningTrackId?, val listed: Boolean)

    private suspend fun make(bring: suspend (File) -> Brought): OwnSound = withContext(Dispatchers.IO) {
        all()
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val folder = File(root, ".new-$id")
        try {
            checkTold(folder.mkdirs()) { say(R.string.device_save_failed) }
            requireTold(root.usableSpace > 20_000_000) { say(R.string.device_save_failed) }
            val brought = bring(folder)
            val sound = File(folder, SOUND)
            if (brought.origin == null && brought.file != sound) {
                val length = runCatching { soundLength(brought.file) }.getOrDefault(0L)
                requireTold(length > ProjectSound.LEAST_MS) { say(R.string.no_sound_in_file) }
                // Of a film only the sound is kept.
                if (hasFilm(brought.file)) cutSound(context, brought.file, 0, length, sound, onlySound = true) else { Mp3Places.write(brought.file); checkTold(brought.file.renameTo(sound)) { say(R.string.device_save_failed) } }
            } else checkTold(brought.file.renameTo(sound)) { say(R.string.device_save_failed) }
            folder.listFiles().orEmpty().filter { it != sound }.forEach(File::delete)
            val item = OwnSound(id, brought.title.take(200), brought.reader.take(200), brought.source.take(200), brought.address, brought.origin, soundLength(sound), sound.length(), System.currentTimeMillis(), brought.listed)
            requireTold(item.lengthMs in 1..QuranStructure.MAX_TIMELINE_MS) { say(R.string.no_sound_in_file) }
            SafeFile.write(File(folder, ABOUT), item.toJson().toString().toByteArray())
            withContext(NonCancellable) { lock.withLock { checkTold(folder.renameTo(File(root, id))) { say(R.string.device_save_failed) }; shown.value = listOf(item) + shown.value.orEmpty() } }
            item
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { throw if (error is Told) error else ToldIOException(say(R.string.address_not_brought), error) }
        finally { withContext(NonCancellable) { folder.deleteRecursively() } }
    }

    suspend fun rename(id: String, title: String, reader: String) = change(id) { it.copy(title = title.trim().take(200).ifBlank { it.title }, reader = reader.trim().take(200)) }
    private suspend fun change(id: String, make: (OwnSound) -> OwnSound) = withContext(Dispatchers.IO) {
        all()
        lock.withLock {
            val item = shown.value.orEmpty().firstOrNull { it.id == id } ?: return@withLock
            val next = make(item)
            SafeFile.write(File(File(root, id), ABOUT), next.toJson().toString().toByteArray())
            shown.value = shown.value.orEmpty().map { if (it.id == id) next else it }
        }
    }

    /** Takes a recording off the list. While a video in [used] is made of it, its sound stays with that video. */
    suspend fun remove(id: String, used: Set<String>): Gone? {
        val item = find(id) ?: return null
        if (id in used) { change(id) { it.copy(listed = false) }; return Gone(item, null) }
        return takeAway(listOf(item)).firstOrNull()
    }
    /** The sounds that were brought for a video alone, and that no video in [used] is made of any more. */
    suspend fun releaseUnused(used: Set<String>): List<Gone> = takeAway(all().filter { !it.listed && it.id !in used })

    private suspend fun takeAway(items: List<OwnSound>): List<Gone> = withContext(Dispatchers.IO) { lock.withLock { items.mapNotNull { item ->
        val aside = File(root, ".gone-${UUID.randomUUID()}")
        if (!File(root, item.id).renameTo(aside)) return@mapNotNull null
        shown.value = shown.value.orEmpty().filterNot { it.id == item.id }
        Gone(item, aside)
    } } }

    /** What was taken away, until it is let go. */
    inner class Gone(val item: OwnSound, private val aside: File?) {
        suspend fun takeBack() {
            if (aside == null) return change(item.id) { it.copy(listed = true) }
            withContext(Dispatchers.IO) { lock.withLock { if (aside.renameTo(File(root, item.id))) shown.value = (shown.value.orEmpty() + item).sortedByDescending { it.addedAt } } }
        }
        suspend fun forget() = withContext(Dispatchers.IO) { aside?.deleteRecursively(); Unit }
    }

    /** The same as a source, for whoever only knows sources. */
    val source: ListeningSource = object : ListeningSource {
        override val id = SOURCE
        override val name get() = say(R.string.own_content)
        override suspend fun catalog() = ListeningCatalog(emptyList(), emptyList())
        override suspend fun availableChapterIds(readerId: String) = emptySet<String>()
        override suspend fun recording(track: ListeningTrackId): Uri = find(track.readerId)?.let { Uri.fromFile(file(it)) } ?: throw ToldIOException(say(R.string.saved_recording_no_longer_device))
        override suspend fun recordingOrigin(track: ListeningTrackId, recording: Uri): String? = null
    }

    companion object {
        const val SOURCE = "sound"
        private const val ABOUT = "about.json"
        private const val SOUND = "sound"
        private const val MOST_BYTES = 2L * 1024 * 1024 * 1024
        private var shared: OwnSounds? = null

        /** Whoever gives a page instead of a file says so in its first letters. */
        internal fun looksLikeAPage(file: File): Boolean = RandomAccessFile(file, "r").use { ByteArray(minOf(512, it.length().toInt())).also(it::readFully) }
            .decodeToString().trimStart('\uFEFF', ' ', '\n', '\r', '\t').lowercase().let { it.startsWith("<!doctype html") || it.startsWith("<html") || it.startsWith("<?xml") || it.startsWith("{") }

        @Synchronized fun from(context: Context): OwnSounds {
            val app = context.applicationContext
            return shared?.takeIf { it.context === app } ?: OwnSounds(app).also { shared = it }
        }
    }
}
