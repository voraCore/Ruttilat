package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.Removed
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.DeviceRecordingChanges
import com.ruttilat.studio.data.OwnContent
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.QuranOfflineStore
import com.ruttilat.studio.data.QuranPageAudioRepository
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.downloadPublisherFile
import com.ruttilat.studio.data.offlineQuranRecordingOriginPath
import com.ruttilat.studio.data.resolveQuranAudioUrl
import com.ruttilat.studio.data.ZipInPlace
import com.ruttilat.studio.data.ZippedFile
import com.ruttilat.studio.data.ruttilatContentLength
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.trackDownloadBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

internal data class LocalListeningRecording(
    val parts: List<Uri>, val origin: String?, val partOrigins: List<Uri> = emptyList(),
    val timings: List<ListeningVerseTiming> = emptyList(),
    val opening: ListeningOpening? = null,
    /** Its words were kept before they were moved to where the voice says them. */
    val early: Boolean = false,
)

/** A completed recording is published as one directory, with an ordered length for each audio part. */
internal class ListeningDownloadStore(context: Context) {
    private val application = context.applicationContext
    private val root = File(context.applicationContext.noBackupFilesDir, "listening-downloads")
    private val playlists = ListeningPlaylistStore(context)
    private val offline = QuranOfflineStore(context)
    private val text = QuranRepository(context)
    private val pages by lazy { QuranPageAudioRepository(context) }
    private val assets = PublicAssetCache.from(context.applicationContext)

    suspend fun savedEditionOpening(id: ListeningTrackId, cut: Long): ListeningOpening? = withContext(Dispatchers.IO) {
        for (playlist in playlists.load()) for (track in playlist.tracks) {
            if (track.id.sourceId != id.sourceId || track.id.readerId != id.readerId) continue
            val file = trackFolder(playlist.id, track.id)
            if (!File(file, "opening.audio").isFile) continue
            val opening = ListeningOpening.read(file, id.sourceId) ?: continue
            if (!opening.original && !opening.publisherPrelude) return@withContext opening.copy(bodyStart = cut, leadMs = 0, source = null)
        }
        null
    }

    /** Upgrade an exact legacy playlist download in place. The already verified body remains intact. */
    suspend fun retainOpening(track: ListeningTrackId, local: LocalListeningRecording, opening: ListeningOpening): ListeningOpening =
        withContext(Dispatchers.IO) {
            val folder = local.parts.firstOrNull()?.takeIf { it.scheme == "file" }?.path?.let(::File)?.parentFile
                ?.takeIf { it.parentFile?.parentFile == root && it.name == trackKey(track) } ?: return@withContext opening
            ListeningOpening.read(folder)?.takeIf { it == opening }?.let { return@withContext it }
            if (partsOnDisk(folder)?.map(Uri::fromFile) != local.parts) return@withContext opening
            val embedded = opening.uri == local.parts.first()
            val temp = File(folder, ".opening-${java.util.UUID.randomUUID()}")
            try {
                if (!embedded) {
                    val linked = opening.uri.scheme == "file" && runCatching {
                        android.system.Os.link(requireNotNull(opening.uri.path), temp.absolutePath)
                    }.isSuccess
                    if (!linked) downloadPart(opening.uri, temp)
                    verifyAudio(temp)
                    if (!temp.renameTo(File(folder, "opening.audio"))) return@withContext opening
                }
                if (!folder.isDirectory || partsOnDisk(folder)?.map(Uri::fromFile) != local.parts) return@withContext opening
                opening.save(folder, fromBody = embedded)
                DeviceRecordingChanges.changed()
                ListeningOpening.read(folder) ?: opening
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: IOException) { opening }
            finally { temp.delete() }
        }

    /** Resolve by the exact publisher, edition, chapter and interval, independently of the open screen. */
    suspend fun findRecording(track: ListeningTrackId, preferredPlaylistId: String? = null): LocalListeningRecording? =
        withContext(Dispatchers.IO) {
            if (track.sourceId == OwnContent.SOURCE) OwnContent.from(application).recording(track)?.let { return@withContext it }
            val folders = try { playlists.load().sortedByDescending { it.id == preferredPlaylistId } }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: IOException) { emptyList() }
                catch (_: org.json.JSONException) { emptyList() }
            val chapter = track.chapterId.chapterOrdinal()
            if (chapter == null) {
                if (track.ayahs != null) return@withContext null
                return@withContext folders.firstNotNullOfOrNull { playlist ->
                    if (playlist.tracks.none { it.id == track }) return@firstNotNullOfOrNull null
                    val files = localParts(playlist.id, track) ?: return@firstNotNullOfOrNull null
                    LocalListeningRecording(files, localRecordingOrigin(playlist.id, track),
                        localPartOrigins(playlist.id, track, files.size).orEmpty())
                }
            }
            val count = QuranStructure.ayahCount(chapter)
            val requested = track.ayahs ?: ListeningAyahRange(1, count)
            if (requested.last > count) return@withContext null
            var best: LocalListeningRecording? = null
            if (track.sourceId == "quran.com" && track.ayahs == null) {
                val reader = track.readerId.toIntOrNull() ?: return@withContext null
                offline.audioFile(reader, chapter)?.let { file ->
                    val url = offline.readJson(offlineQuranRecordingOriginPath(reader, chapter))?.optString("audio_url")
                        ?.takeIf { it.isNotBlank() }?.let { runCatching { resolveQuranAudioUrl(it) }.getOrNull() }
                    best = LocalListeningRecording(listOf(Uri.fromFile(file)), url)
                }
            }
            val perAyah = track.sourceId in setOf("everyayah.com", "alquran.cloud")
            var savedOpening: ListeningOpening? = null
            val ayahFiles = mutableMapOf<Int, SharedAyahFile>()
            for (playlist in folders) {
                val variants = playlist.tracks.asSequence().map { it.id }
                    .filter { it.sourceId == track.sourceId && it.readerId == track.readerId && it.chapterId == track.chapterId }
                    .sortedByDescending { it == track }
                for (stored in variants) {
                    val coverage = stored.ayahs ?: ListeningAyahRange(1, count)
                    if (coverage.last > count || requested.last < coverage.first || coverage.last < requested.first) continue
                    val files = localParts(playlist.id, stored) ?: continue
                    val opening = if (track.startsAtFirstAyah() && coverage.first == 1)
                        ListeningOpening.read(trackFolder(playlist.id, stored), track.sourceId) else null
                    if (opening != null && savedOpening == null) savedOpening = opening
                    val separate = perAyah && files.size == coverage.last - coverage.first + 1
                    if (!separate && (files.size != 1 || track.sourceId == "everyayah.com" ||
                            track.sourceId == "alquran.cloud" && stored.ayahs != null)) continue
                    val origins = localPartOrigins(playlist.id, stored, files.size).orEmpty()
                    val origin = if (files.size == 1) localRecordingOrigin(playlist.id, stored) else null
                    val clocks = downloadedVerseTiming(trackFolder(playlist.id, stored), track.sourceId).takeIf { timings ->
                        timings.zipWithNext().all { (a, b) -> a.number < b.number } && timings.all { timing ->
                            timing.number in coverage.first..coverage.last &&
                                timing.mediaItemIndex == (if (separate) timing.number - coverage.first else 0)
                        }
                    }.orEmpty()
                    if (requested == coverage) {
                        val candidate = LocalListeningRecording(files, origin, origins, clocks, opening, clocks.isNotEmpty() && track.wordsAreEarly(trackFolder(playlist.id, stored)))
                        val previous = best
                        if (previous == null || candidate.timings.size > previous.timings.size ||
                            candidate.timings.size == previous.timings.size && previous.origin == null && candidate.origin != null) best = candidate
                    }
                    if (separate) {
                        val byNumber = clocks.associateBy { it.number }
                        for (ayah in maxOf(requested.first, coverage.first)..minOf(requested.last, coverage.last)) {
                            val i = ayah - coverage.first
                            val candidate = SharedAyahFile(files[i], origins.getOrNull(i) ?: origin?.let(Uri::parse), byNumber[ayah])
                            val previous = ayahFiles[ayah]
                            if (previous == null || previous.timing == null && candidate.timing != null ||
                                previous.timing == null && candidate.timing == null && previous.origin == null && candidate.origin != null) {
                                ayahFiles[ayah] = candidate
                            }
                        }
                    }
                }
            }
            if (ayahFiles.size != requested.last - requested.first + 1) return@withContext best
            val ordered = (requested.first..requested.last).map(ayahFiles::getValue)
            val timings = if (ordered.none { it.timing != null }) emptyList() else ordered.mapIndexed { i, part ->
                part.timing?.copy(mediaItemIndex = i) ?: ListeningVerseTiming(requested.first + i, 0, null, i)
            }
            LocalListeningRecording(ordered.map { it.uri }, ordered.singleOrNull()?.origin?.toString(),
                ordered.mapNotNull { it.origin }.takeIf { it.size == ordered.size }.orEmpty(), timings, savedOpening)
        }

    /** Persist recovered release clocks beside the existing media, including pre-versioned playlist downloads. */
    suspend fun retainVerseTiming(track: ListeningTrackId, local: LocalListeningRecording, clocks: List<ListeningVerseTiming>) =
        withContext(Dispatchers.IO) {
            if (track.sourceId != "quran.com" || local.timings.isNotEmpty() && !local.early || local.origin == null || clocks.isEmpty()) return@withContext
            if (local.early && clocks.map { it.words } == local.timings.map { it.words }) return@withContext
            val file = local.parts.singleOrNull()?.path?.let(::File) ?: return@withContext
            val folder = file.parentFile ?: return@withContext
            if (folder.parentFile?.parentFile != root || folder.name != trackKey(track) ||
                partsOnDisk(folder)?.singleOrNull() != file || File(folder, "origin.txt").takeIf(File::isFile)?.readText() != local.origin) return@withContext
            saveDownloadedVerseTiming(folder, clocks, track.wordsAreHeard())
        }

    private data class SharedAyahFile(val uri: Uri, val origin: Uri?, val timing: ListeningVerseTiming?)

    suspend fun restore(playlists: List<ListeningPlaylist>): Map<String, Map<ListeningTrackId, Long>> =
        withContext(Dispatchers.IO) {
            val knownDirectories = playlists.associateBy { digest(it.id) }
            root.listFiles().orEmpty().filterNot { it.name in knownDirectories }.forEach(File::deleteRecursively)
            playlists.associate { playlist ->
                val keys = playlist.tracks.map { trackKey(it.id) }.toSet()
                playlistFolder(playlist.id).listFiles().orEmpty()
                    .filterNot { it.name in keys || it.name.removeSuffix(PENDING) in keys && System.currentTimeMillis() - it.lastModified() < PendingAgeMs }.forEach(File::deleteRecursively)
                playlist.id to inventoryOnDisk(playlist)
            }
        }

    suspend fun inventory(playlist: ListeningPlaylist): Map<ListeningTrackId, Long> =
        withContext(Dispatchers.IO) { inventoryOnDisk(playlist) }

    suspend fun localParts(playlistId: String, track: ListeningTrackId): List<Uri>? =
        withContext(Dispatchers.IO) { partsOnDisk(trackFolder(playlistId, track))?.map(Uri::fromFile) }

    suspend fun localRecordingOrigin(playlistId: String, track: ListeningTrackId): String? = withContext(Dispatchers.IO) {
        val origin = File(trackFolder(playlistId, track), "origin.txt")
        if (origin.length() !in 1..4_096L) return@withContext null
        try { httpsListeningUrl(origin.readText()) } catch (_: IOException) { null }
    }

    suspend fun localPartOrigins(playlistId: String, track: ListeningTrackId, count: Int): List<Uri>? =
        withContext(Dispatchers.IO) {
            val origin = File(trackFolder(playlistId, track), "origins.json")
            if (origin.length() !in 1..MaxOriginBytes) return@withContext null
            try {
                val urls = JSONArray(origin.readText())
                if (urls.length() != count) return@withContext null
                List(count) { index ->
                    val url = httpsListeningUrl(urls.getString(index)) ?: return@withContext null
                    Uri.parse(url)
                }
            } catch (_: IOException) { null }
            catch (_: org.json.JSONException) { null }
        }

    suspend fun delete(playlistId: String, track: ListeningTrackId? = null) = withContext(Dispatchers.IO) {
        val folder = if (track == null) playlistFolder(playlistId) else trackFolder(playlistId, track)
        if (track != null) File(folder.parentFile, folder.name + PENDING).deleteRecursively()
        if (!folder.deleteRecursively()) throw ToldIOException(say(R.string.download_could_not_deleted_from_device))
        DeviceRecordingChanges.changed()
    }

    /** The recordings leave a playlist's files, or the whole of its folder, and can still be put back. */
    suspend fun setAside(playlistId: String, tracks: Set<ListeningTrackId>? = null): Removed? = withContext(Dispatchers.IO) {
        tracks?.forEach { track -> trackFolder(playlistId, track).let { File(it.parentFile, it.name + PENDING).deleteRecursively() } }
        Removed.take(application, tracks?.map { trackFolder(playlistId, it) } ?: listOf(playlistFolder(playlistId))).also { DeviceRecordingChanges.changed() }
    }

    suspend fun putBack(files: Removed) = withContext(Dispatchers.IO) { files.putBack(); DeviceRecordingChanges.changed() }

    suspend fun sizeOf(uri: Uri): Long? = withContext(Dispatchers.IO) {
        val size = if (uri.scheme == "file") uri.path?.let(::File)?.length() else ZippedFile.of(uri.toString())?.size ?: run {
            readListeningResponse(uri.toString(), timeoutMs = 5_000, requestMethod = "HEAD") { it.ruttilatContentLength }
        }
        size?.takeIf { it in 1..MaxPartBytes }
    }

    suspend fun download(
        playlistId: String, track: ListeningTrackId, source: ListeningSource? = null,
        resolve: suspend (ListeningTrackId) -> List<Uri>,
    ): Long = withContext(Dispatchers.IO) {
        val completed = trackFolder(playlistId, track)
        partsOnDisk(completed)?.let { return@withContext it.sumOf(File::length) + File(completed, "opening.audio").length() }
        val staging = File(completed.parentFile, completed.name + PENDING)
        // A pause keeps the bytes already received; anything else starts from an empty folder.
        val plan = File(staging, "plan.txt")
        var keep = false
        try {
            val local = findRecording(track)
            val parts = local?.parts ?: withTimeout(45_000) { resolve(track) }
            if (parts.size !in 1..MaxParts) throw ToldIOException(say(R.string.source_has_no_files_recitation))
            val wanted = digest(parts.joinToString("\n"))
            if (runCatching { plan.readText() }.getOrNull() != wanted) {
                if (!staging.deleteRecursively() || !staging.mkdirs()) throw ToldIOException(say(R.string.device_save_failed))
                plan.writeText(wanted)
            }
            staging.setLastModified(System.currentTimeMillis())
            val lengths = parts.mapIndexed { index, uri ->
                currentCoroutineContext().ensureActive()
                val destination = part(staging, index)
                withTimeout(15 * 60_000L) { downloadPart(uri, destination) }
                try { verifyAudio(destination) } catch (error: IOException) { destination.delete(); throw error }
                destination.length()
            }
            plan.delete()
            File(staging, "parts.json").writeText(JSONArray(lengths).toString())
            val chapterOrigin = local?.origin ?: parts.singleOrNull()?.let { uri ->
                httpsListeningUrl(uri.toString()) ?: source?.recordingOrigin(track, uri)?.let(::httpsListeningUrl)
            }
            chapterOrigin?.let { origin ->
                File(staging, "origin.txt").writeText(origin)
            }
            if (track.sourceId in setOf("everyayah.com", "alquran.cloud")) {
                val origins = local?.partOrigins?.takeIf { it.size == parts.size }?.map { it.toString() }
                    ?: parts.mapNotNull { httpsListeningUrl(it.toString()) }
                if (origins.size == parts.size) {
                    val metadata = JSONArray(origins).toString().toByteArray(Charsets.UTF_8)
                    if (metadata.size <= MaxOriginBytes) File(staging, "origins.json").writeBytes(metadata)
                }
            }
            val clocks = local?.takeUnless { it.early }?.timings.orEmpty().ifEmpty {
                if (source == null) emptyList() else try {
                    withTimeoutOrNull(35_000) {
                        val published = if (track.sourceId == "everyayah.com")
                            assets.everyAyahPublishedTiming(track, local?.partOrigins?.ifEmpty { parts } ?: parts)
                        else chapterOrigin?.let { source.synchronizedVerses(track, it) }.orEmpty()
                        val spoken = published.mapNotNull { it.riwayah }.distinct().singleOrNull() ?: source.riwayah(track) ?: return@withTimeoutOrNull emptyList()
                        val chapter = track.chapterId.chapterOrdinal() ?: return@withTimeoutOrNull emptyList()
                        val narrated = text.of(spoken)
                        narrated.ensureChapter(chapter)
                        pages.persistChapterSource(narrated, chapter)
                        published.map { it.copy(riwayah = spoken) }
                    }.orEmpty()
                } catch (error: CancellationException) { throw error }
                catch (_: Exception) { emptyList() } // The verified audio remains playable on its own.
            }
            saveDownloadedVerseTiming(staging, clocks, track.wordsAreHeard() || local != null && !local.early && clocks === local.timings)
            if (track.startsAtFirstAyah() && source != null) {
                val start = firstRecitedWordStart(clocks.firstOrNull())
                val resolver = ListeningOpeningResolver(application, pages, text)
                val prelude = local?.opening?.takeIf { it.publisherPrelude }
                    ?: resolver.publisherPrelude(track, local?.partOrigins?.firstOrNull() ?: parts.first())
                if (prelude != null || start != null && track.startsWithOpening()) try {
                    val opening = prelude ?: resolver.opening(track, requireNotNull(start), parts.first(), clocks.firstOrNull()) {
                        local?.opening?.takeUnless { it.original || it.publisherPrelude } ?: savedEditionOpening(track, requireNotNull(start))
                    }
                    val embedded = opening.uri == parts.first() && opening.original
                    if (!embedded) {
                        val target = File(staging, "opening.audio")
                        val linked = opening.uri.scheme == "file" && runCatching {
                            android.system.Os.link(requireNotNull(opening.uri.path), target.absolutePath)
                        }.isSuccess
                        if (!linked) downloadPart(opening.uri, target)
                        verifyAudio(target)
                    }
                    opening.save(staging, fromBody = embedded)
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: IOException) { File(staging, "opening.audio").delete() }
            }
            currentCoroutineContext().ensureActive()
            if (!completed.deleteRecursively() || !staging.renameTo(completed))
                throw ToldIOException(say(R.string.device_save_failed))
            DeviceRecordingChanges.changed()
            lengths.sum() + File(completed, "opening.audio").length()
        } catch (stopped: Exception) {
            keep = plan.isFile
            throw stopped
        } finally {
            if (!keep) staging.deleteRecursively()
        }
    }

    private fun inventoryOnDisk(playlist: ListeningPlaylist): Map<ListeningTrackId, Long> =
        playlist.tracks.mapNotNull { track ->
            val folder = trackFolder(playlist.id, track.id)
            partsOnDisk(folder)?.let { track.id to it.sumOf(File::length) + File(folder, "opening.audio").length() }
        }.toMap()

    private fun partsOnDisk(folder: File): List<File>? {
        val manifest = File(folder, "parts.json")
        if (manifest.length() !in 1..MaxManifestBytes) return null
        val sizes = try {
            JSONArray(manifest.readText())
        } catch (_: IOException) {
            return null
        } catch (_: org.json.JSONException) {
            return null
        }
        if (sizes.length() !in 1..MaxParts) return null
        return List(sizes.length()) { index ->
            val expected = sizes.optLong(index)
            part(folder, index).takeIf { expected in 1..MaxPartBytes && it.isFile && it.length() == expected } ?: return null
        }
    }

    private fun playlistFolder(playlistId: String) = File(root, digest(playlistId))
    private fun trackFolder(playlistId: String, track: ListeningTrackId) = File(playlistFolder(playlistId), trackKey(track))
    private fun part(folder: File, index: Int) = File(folder, "$index.audio")

    /** One file of a recording, wherever it is, checked to be a sound. */
    suspend fun bring(uri: Uri, destination: File) = withContext(Dispatchers.IO) { downloadPart(uri, destination); verifyAudio(destination) }

    private suspend fun downloadPart(uri: Uri, destination: File) {
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File)?.takeIf(File::isFile) ?: throw ToldIOException(say(R.string.saved_recording_no_longer_device))
            // The same recording in two playlists is one file on the disk.
            destination.delete()
            if (runCatching { android.system.Os.link(file.absolutePath, destination.absolutePath) }.isSuccess) return
            file.inputStream().use { writePart(it, file.length(), destination) }
            return
        }
        val zipped = ZippedFile.of(uri.toString())
        if (zipped != null) { ZipInPlace.open(zipped).use { writePart(it, zipped.size, destination) }; return }
        downloadPublisherFile(uri.toString(), destination, MaxPartBytes, readTimeoutMs = 20_000, keepPartial = true)
    }

    private suspend fun writePart(input: java.io.InputStream, expected: Long, destination: File) {
        if (expected > MaxPartBytes) throw ToldIOException(say(R.string.file_larger_than_app_can_take))
        val transfer = trackDownloadBody(expected)
        try {
            destination.outputStream().buffered().use { output ->
                val buffer = ByteArray(64 * 1024)
                var size = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    if (size > MaxPartBytes) throw ToldIOException(say(R.string.file_larger_than_app_can_take))
                    output.write(buffer, 0, count)
                    transfer?.report(size)
                }
                if (size == 0L || expected > 0L && size != expected)
                    throw ToldIOException(say(R.string.download_cut_off_check_connection_then))
            }
        } finally { transfer?.close() }
    }

    private fun verifyAudio(file: File) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val hasAudio = (0 until extractor.trackCount).any { index ->
                val format = extractor.getTrackFormat(index)
                format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true &&
                    format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) > 0
            }
            if (!hasAudio) throw ToldIOException(say(R.string.file_from_source_not_valid_recitation))
        } finally {
            extractor.release()
        }
    }

    private companion object {
        const val PENDING = ".pending"
        const val PendingAgeMs = 7 * 24 * 60 * 60_000L
        const val MaxParts = 286
        const val MaxOriginBytes = 128 * 1024L
        const val MaxManifestBytes = 8_192L
        const val MaxPartBytes = 1024L * 1024 * 1024

        fun trackKey(track: ListeningTrackId): String = digest(JSONArray(listOf(
            track.sourceId, track.readerId, track.chapterId, track.ayahs?.first, track.ayahs?.last,
        )).toString())

        fun digest(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
