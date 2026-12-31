package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.Removed
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ruttilat.studio.R
import com.ruttilat.studio.data.DownloadTransfer
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.tell
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.trackCount
import com.ruttilat.studio.studio.ActiveTransfers
import com.ruttilat.studio.studio.Transfer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

internal data class ListeningDownloadProgress(
    val playlistId: String,
    val track: ListeningTrack,
    val completed: Int,
    val total: Int,
    val transfer: DownloadTransfer,
    val measuring: Boolean = false,
    val singleBody: Boolean = false,
    val pausing: Boolean = false,
)

/** Recordings of one playlist that wait for their turn, in the order they were asked for. */
internal data class WaitingDownload(val playlistId: String, val tracks: List<ListeningTrack>)

/** What a playlist's recordings are doing, as every row and button shows it. */
internal enum class RecordingState { REMOTE, WAITING, ARRIVING, STORED, FAILED }

/**
 * Downloads run one recording at a time and queue behind each other, so asking for a second playlist is never refused. A recording that
 * cannot be fetched is set aside with its reason and the rest go on. Playlists stay editable: what is taken out is simply not fetched.
 */
internal class ListeningDownloads(
    private val store: ListeningDownloadStore,
    private val scope: CoroutineScope,
    private val sourceFor: (String) -> ListeningSource?,
) {
    var inventory by mutableStateOf<Map<String, Map<ListeningTrackId, Long>>>(emptyMap())
        private set
    private val shownProgress = mutableStateOf<ListeningDownloadProgress?>(null)
    var progress: ListeningDownloadProgress?
        get() = shownProgress.value
        private set(value) {
            shownProgress.value = value
            ActiveTransfers.set("recitations", value?.let { Transfer("${it.track.surahTitle} · ${it.track.voice}", it.completed, it.total, ::pause) })
        }
    var waiting by mutableStateOf<List<WaitingDownload>>(emptyList())
        private set
    /** The person paused, or the connection did. Everything asked for is still in [waiting]. */
    var held by mutableStateOf(false)
        private set
    var removingId by mutableStateOf<String?>(null)
        private set
    var errors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var failed by mutableStateOf<Map<String, Map<ListeningTrackId, String>>>(emptyMap())
        private set
    private var downloadJob: Job? = null
    private var current: Deferred<Long>? = null
    private val dropped = mutableSetOf<Pair<String, ListeningTrackId>>()

    suspend fun localRecordingOrigin(playlistId: String, track: ListeningTrackId): String? =
        store.localRecordingOrigin(playlistId, track)

    suspend fun localPartOrigins(playlistId: String, track: ListeningTrackId, count: Int): List<Uri>? =
        store.localPartOrigins(playlistId, track, count)

    suspend fun restore(playlists: List<ListeningPlaylist>) {
        inventory = store.restore(playlists)
    }

    suspend fun localParts(playlistId: String, track: ListeningTrackId): List<Uri>? {
        val wasIndexed = track in inventory[playlistId].orEmpty()
        val parts = store.localParts(playlistId, track)
        if (parts == null && wasIndexed) {
            setInventory(playlistId, inventory[playlistId].orEmpty() - track)
        }
        return parts
    }

    /** The files of what is in the list now. Those of a recording just taken out wait a moment for the removal to be undone. */
    fun storedOf(playlist: ListeningPlaylist): Map<ListeningTrackId, Long> {
        val files = inventory[playlist.id] ?: return emptyMap()
        return if (files.isEmpty()) files else playlist.tracks.mapTo(hashSetOf()) { it.id }.let { present -> files.filterKeys { it in present } }
    }

    fun stateOf(playlistId: String, track: ListeningTrackId): RecordingState = when {
        track in inventory[playlistId].orEmpty() -> RecordingState.STORED
        progress?.let { it.playlistId == playlistId && it.track.id == track } == true -> RecordingState.ARRIVING
        waiting.any { request -> request.playlistId == playlistId && request.tracks.any { it.id == track } } -> RecordingState.WAITING
        track in failed[playlistId].orEmpty() -> RecordingState.FAILED
        else -> RecordingState.REMOTE
    }

    fun isWaiting(playlistId: String): Boolean = waiting.any { it.playlistId == playlistId }

    fun start(playlist: ListeningPlaylist) = startSelection(playlist, playlist.tracks)

    fun startSelection(playlist: ListeningPlaylist, tracks: List<ListeningTrack>) {
        val known = inventory[playlist.id].orEmpty()
        val asked = waiting.filter { it.playlistId == playlist.id }.flatMap { it.tracks }.map { it.id } +
            listOfNotNull(progress?.takeIf { it.playlistId == playlist.id && !it.pausing }?.track?.id)
        val pending = tracks.distinctBy { it.id }.filterNot { it.id in known || it.id in asked }
        held = false
        if (pending.isNotEmpty()) {
            dropped -= pending.map { playlist.id to it.id }.toSet()
            forget(playlist.id, pending.map { it.id })
            waiting = if (waiting.any { it.playlistId == playlist.id })
                waiting.map { if (it.playlistId == playlist.id) it.copy(tracks = it.tracks + pending) else it }
            else waiting + WaitingDownload(playlist.id, pending)
        }
        next()
    }

    /** Continues everything that was paused, in its order. */
    fun resume() {
        held = false
        next()
    }

    private fun next() {
        // The previous run clears itself once its last bytes are written, and then calls back here.
        if (held || downloadJob != null) return
        val request = waiting.firstOrNull() ?: return
        run(request)
    }

    private fun run(request: WaitingDownload) {
        val id = request.playlistId
        val transfer = DownloadTransfer()
        val stored = inventory[id].orEmpty()
        val measure = request.tracks.none { it.id.startsWithOpening() } && (request.tracks.size <= 8 || request.tracks.size <= 114 && request.tracks.all { it.id.ayahs == null })
        progress = ListeningDownloadProgress(id, request.tracks.first(), 0, request.tracks.size, transfer, measuring = measure)
        waiting = waiting.mapNotNull { if (it === request) it.copy(tracks = it.tracks.drop(1)).takeIf { left -> left.tracks.isNotEmpty() } else it }
        errors = errors - id
        downloadJob = scope.launch(transfer) {
            var track: ListeningTrack? = request.tracks.first()
            var streak = 0
            var done = 0
            var stored = 0
            try {
                val planned = if (measure) measured(request.tracks, transfer) else emptyMap()
                progress = progress?.copy(measuring = false)
                while (track != null) {
                    val wanted = track
                    val key = id to wanted.id
                    if (key !in dropped) {
                        val left = waiting.firstOrNull { it.playlistId == id }?.tracks.orEmpty().size
                        progress = progress?.copy(track = wanted, completed = done, total = done + 1 + left)
                        try {
                            val bytes = supervisorScope {
                                async {
                                    store.download(id, wanted.id, sourceFor(wanted.id.sourceId)) { recording ->
                                        (planned[recording] ?: resolveParts(recording)).also { parts ->
                                            withContext(Dispatchers.Main.immediate) {
                                                progress = progress?.copy(singleBody = left == 0 && done == 0 && parts.size == 1 && !recording.startsWithOpening())
                                            }
                                        }
                                    }
                                }.also { current = it }.await()
                            }
                            if (key in dropped) store.delete(id, wanted.id) else { setInventory(id, inventory[id].orEmpty() + (wanted.id to bytes)); stored++ }
                            streak = 0
                        } catch (_: TimeoutCancellationException) {
                            streak++
                            fail(id, wanted.id, say(R.string.download_took_too_long))
                        } catch (stopped: CancellationException) {
                            // Only this recording was taken out; the rest of the queue continues.
                            if (!currentCoroutineContext().isActive) throw stopped
                        } catch (error: Exception) {
                            streak++
                            fail(id, wanted.id, error.downloadMessage(say(R.string.download_failed_check_connection_free_space)))
                        } finally { current = null }
                    }
                    done++
                    dropped -= key
                    if (streak >= FAILURES_IN_A_ROW && waiting.any { it.playlistId == id }) {
                        errors = errors + (id to say(R.string.download_stopped_after_failures_row_check, numeral(streak)))
                        held = true
                        break
                    }
                    track = takeNext(id)
                }
                transfer.complete()
                summarize(id)
                // What did not arrive is told where it is listed, and once here for the person who has gone elsewhere.
                if (stored > 0 || id in errors) Notices.tell(errors[id] ?: say(R.string.recitations_downloaded, trackCount(stored)))
            } catch (stopped: CancellationException) {
                // A pause keeps the interrupted recording at the head of the queue, with the bytes it has.
                val interrupted = track
                if (interrupted != null && id to interrupted.id !in dropped) putBack(id, interrupted)
                throw stopped
            } finally {
                withContext(NonCancellable) {
                    progress = null
                    downloadJob = null
                }
                next()
            }
        }
    }

    private fun takeNext(id: String): ListeningTrack? {
        val request = waiting.firstOrNull { it.playlistId == id } ?: return null
        waiting = waiting.mapNotNull { if (it === request) it.copy(tracks = it.tracks.drop(1)).takeIf { left -> left.tracks.isNotEmpty() } else it }
        return request.tracks.first()
    }

    private fun putBack(id: String, track: ListeningTrack) {
        val rest = waiting.firstOrNull { it.playlistId == id }?.tracks.orEmpty().filterNot { it.id == track.id }
        waiting = listOf(WaitingDownload(id, listOf(track) + rest)) + waiting.filterNot { it.playlistId == id }
    }

    private fun fail(id: String, track: ListeningTrackId, reason: String) {
        failed = failed + (id to failed[id].orEmpty() + (track to reason))
    }

    private fun forget(id: String, tracks: Collection<ListeningTrackId>) {
        val left = failed[id].orEmpty() - tracks.toSet()
        failed = if (left.isEmpty()) failed - id else failed + (id to left)
        if (left.isEmpty()) errors = errors - id
    }

    private fun summarize(id: String) {
        val reasons = failed[id].orEmpty()
        if (reasons.isEmpty() || id in errors) return
        errors = errors + (id to if (reasons.size == 1) reasons.values.single() else say(R.string.not_downloaded, trackCount(reasons.size), reasons.values.last()))
    }

    private suspend fun measured(tracks: List<ListeningTrack>, transfer: DownloadTransfer): Map<ListeningTrackId, List<Uri>?> = withTimeoutOrNull(20_000) {
        val recordings = tracks.associate { it.id to optionalDownloadMetadata { resolveParts(it.id) } }
        val parts = recordings.values.filterNotNull().flatten()
        if (recordings.values.all { it != null } && parts.size in 2..114) transfer.expect(measureParts(parts))
        recordings
    }.orEmpty()

    private suspend fun resolveParts(id: ListeningTrackId): List<Uri> {
        store.findRecording(id)?.let { return it.parts }
        val source = sourceFor(id.sourceId) ?: tell(say(R.string.source_recitations_not_available_now))
        return withTimeout(45_000) { source.recordingParts(id) }
    }

    /** Asks the source how large each recording is, and says so as answers arrive. Null when it does not publish one. */
    suspend fun measure(tracks: List<ListeningTrack>, onSize: (ListeningTrackId, Long?) -> Unit) = coroutineScope {
        val permits = Semaphore(8)
        tracks.forEach { track -> launch {
            val size = permits.withPermit { optionalDownloadMetadata { resolveParts(track.id).singleOrNull()?.let { store.sizeOf(it) } } }
            onSize(track.id, size)
        } }
    }

    private suspend fun measureParts(parts: List<Uri>): Long? = coroutineScope {
        val permits = Semaphore(6)
        val sizes = parts.distinct().map { uri ->
            async { uri to permits.withPermit { optionalDownloadMetadata { store.sizeOf(uri) } } }
        }.awaitAll().toMap()
        parts.map { sizes[it] ?: return@coroutineScope null }.sum()
    }

    private suspend fun <T> optionalDownloadMetadata(block: suspend () -> T): T? = try { block() }
        catch (_: TimeoutCancellationException) { null }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { null }

    /** Stops where it is. [resume], or asking for anything new, continues from the same bytes. */
    fun pause() {
        val running = progress ?: return
        held = true
        progress = running.copy(pausing = true)
        downloadJob?.cancel()
    }

    /** Takes a playlist out of the queue. What has already arrived stays on the device. */
    fun cancel(playlistId: String) {
        waiting = waiting.filterNot { it.playlistId == playlistId }
        progress?.takeIf { it.playlistId == playlistId }?.let { running ->
            dropped += playlistId to running.track.id
            progress = running.copy(pausing = true)
            current?.cancel()
        }
        if (waiting.isEmpty()) held = false
    }

    /** Deletes files and hands over what puts them back. */
    fun remove(playlist: ListeningPlaylist, tracks: Set<ListeningTrackId>? = null, beforeRemove: () -> Unit, onRemoved: (Removed) -> Unit) {
        if (removingId != null) return
        removingId = playlist.id
        beforeRemove()
        scope.launch {
            try {
                takeOut(playlist.id, tracks)
                val aside = store.setAside(playlist.id, tracks)
                if (tracks == null) inventory = inventory - playlist.id
                else setInventory(playlist.id, inventory[playlist.id].orEmpty() - tracks)
                forget(playlist.id, tracks ?: playlist.tracks.map { it.id })
                aside?.let(onRemoved)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                errors = errors + (playlist.id to error.downloadMessage(say(R.string.download_could_not_deleted_try_again)))
                setInventory(playlist.id, store.inventory(playlist))
            } finally {
                removingId = null
            }
        }
    }

    suspend fun putBack(playlist: ListeningPlaylist, files: Removed) {
        store.putBack(files)
        setInventory(playlist.id, store.inventory(playlist))
    }

    /** Files of recordings that left a playlist. Returns false when some of them could not be deleted. */
    suspend fun discardRemoved(previous: ListeningPlaylist, current: ListeningPlaylist?): Boolean {
        val remaining = current?.tracks?.map { it.id }?.toSet().orEmpty()
        val removed = previous.tracks.map { it.id }.filterNot { it in remaining }.toSet()
        if (current != null && removed.isEmpty()) return true
        takeOut(previous.id, removed.takeIf { current != null })
        var deleted = true
        try {
            if (current == null) store.delete(previous.id)
            else removed.forEach { store.delete(previous.id, it) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            deleted = false
        }
        if (current == null) {
            inventory = inventory - previous.id
            failed = failed - previous.id
            errors = errors - previous.id
        } else {
            setInventory(current.id, inventory[current.id].orEmpty().filterKeys { it in remaining })
            forget(current.id, removed)
        }
        return deleted
    }

    /** Ends what is being fetched for these recordings before their files are touched. Null means the whole playlist. */
    private suspend fun takeOut(playlistId: String, tracks: Set<ListeningTrackId>?) {
        waiting = waiting.mapNotNull { request ->
            if (request.playlistId != playlistId) request
            else if (tracks == null) null
            else request.copy(tracks = request.tracks.filterNot { it.id in tracks }).takeIf { it.tracks.isNotEmpty() }
        }
        val running = progress?.takeIf { it.playlistId == playlistId && (tracks == null || it.track.id in tracks) } ?: return
        dropped += playlistId to running.track.id
        current?.let { it.cancel(); it.join() }
    }

    private fun setInventory(id: String, tracks: Map<ListeningTrackId, Long>) {
        inventory = inventory + (id to tracks)
    }

    private fun Exception.downloadMessage(fallback: String): String =
        message?.takeIf { text -> text.any { it in '\u0600'..'\u06ff' } } ?: fallback

    private companion object {
        /** One missing file is the publisher's; three in a row is the connection. */
        const val FAILURES_IN_A_ROW = 3
    }
}
