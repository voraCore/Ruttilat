package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.data.KeptText
import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.ruttilat.studio.R
import com.ruttilat.studio.data.PUBLISHER_METADATA_AGE_MS
import com.ruttilat.studio.data.OwnContent
import com.ruttilat.studio.data.PublicAssetCache
import com.ruttilat.studio.data.OpeningPhrase
import com.ruttilat.studio.data.PublisherStatusException
import com.ruttilat.studio.data.QuranPageAudioRepository
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.ReaderTimingLookup
import com.ruttilat.studio.data.StoredOnly
import com.ruttilat.studio.data.StoredPagePlayback
import com.ruttilat.studio.data.ToldIOException
import com.ruttilat.studio.data.independentWordClocks
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.publishedQuranWords
import com.ruttilat.studio.data.publisherHttpsUri
import com.ruttilat.studio.data.quranPublisherTokens
import com.ruttilat.studio.data.quranWordTokens
import com.ruttilat.studio.data.SourceOrder
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.tell
import com.ruttilat.studio.data.told
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.trackCount
import com.ruttilat.studio.studio.ListeningPlaybackService
import com.ruttilat.studio.ui.lessons.isLesson
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface ListeningLoad<out T> {
    data object Idle : ListeningLoad<Nothing>
    data object Loading : ListeningLoad<Nothing>
    data class Ready<T>(val value: T) : ListeningLoad<T>
    data class Error(val message: String) : ListeningLoad<Nothing>
}

internal enum class ListeningPhase { LOADING, PLAYING, PAUSED, ENDED, ERROR }

internal data class ListeningArchiveState(
    val page: ListeningArchivePage? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val visited: Set<String> = emptySet(),
)

internal data class ListeningPlayback(
    val track: ListeningTrack? = null,
    val phase: ListeningPhase = ListeningPhase.PAUSED,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val willPlay: Boolean = false,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val canSeek: Boolean = false,
    val failure: String? = null,
    val partNumber: Int? = null,
    val partCount: Int? = null,
    val awaitingResume: Boolean = false,
    val inOpening: Boolean = false,
    val openingBlocked: Boolean = false,
    /** How far the way to a moment of an uneven recording is read. Null while none is looked for. */
    val finding: Float? = null,
) {
    val showsPause: Boolean get() = phase == ListeningPhase.PLAYING || phase == ListeningPhase.LOADING && willPlay
    val canChooseVerse: Boolean get() = openingBlocked || !awaitingResume && phase != ListeningPhase.ERROR && (canSeek || partNumber != null)
    val canReadVerseTiming: Boolean get() = !awaitingResume && phase != ListeningPhase.ERROR &&
        (phase != ListeningPhase.LOADING || durationMs > 0 || partNumber != null)
}

internal data class ListeningSyncedVerse(val timing: ListeningVerseTiming, val text: String, val words: List<String>) {
    val hasWordTiming: Boolean get() = timing.words.isNotEmpty()
    val riwayah: Riwayah get() = timing.riwayah ?: Riwayah.HAFS

    fun withPublisherText(chapter: Int, published: List<String>?): ListeningSyncedVerse {
        // Only the word index of Hafs has positions that hold more than one word.
        if (riwayah != Riwayah.HAFS) return this
        val grouped = published?.let { publishedQuranWords(text, it) } ?: quranPublisherTokens(chapter, timing.number, words)
        val compound = grouped.indexOfFirst { ' ' in it && quranWordTokens(it).size > 1 }
        val positions = if (compound >= 0) timing.words.map { it.wordIndex }.toSet() else emptySet()
        val lexical = if (compound >= 0) grouped.flatMap(::quranWordTokens) else grouped
        fun complete(size: Int) = positions.size == size && positions.all { it in 1..size }
        val separate = compound >= 0 && complete(lexical.size)
        val tokens = if (separate) lexical else grouped
        val valid = timing.words.takeIf { independentWordClocks(tokens, it) }.orEmpty()
        if (tokens == words && valid == timing.words) return this
        return copy(timing = timing.copy(words = valid), words = tokens)
    }
}

internal fun List<ListeningSyncedVerse>.activeAt(state: ListeningPlayback): ListeningSyncedVerse? {
    val item = (state.partNumber ?: 1) - 1
    val position = state.positionMs
    val index = indexOfLast { it.timing.mediaItemIndex == item && it.timing.startMs <= position }
    val closest = if (index >= 0) index else indexOfFirst { it.timing.mediaItemIndex == item }
    if (closest < 0) return null
    var active: ListeningSyncedVerse? = null
    var latestStart = -1L
    // A word can begin before its own ayah summary or continue after it.
    for (candidate in maxOf(0, closest - 1)..minOf(lastIndex, closest + 1)) {
        val verse = this[candidate]
        if (verse.timing.mediaItemIndex != item) continue
        for (word in verse.timing.words) {
            if (word.startMs >= latestStart && position in word.startMs until word.endMs) {
                latestStart = word.startMs
                active = verse
            }
        }
    }
    return active ?: getOrNull(index)
}

private const val VERSE_START = "verse-start"

internal class ListeningViewModel(
    application: Application,
    private val currentSources: () -> Map<String, ListeningSource>,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, ListeningSourceDirectory.from(application)::current)

    private val sources get() = currentSources()
    private val own = OwnContent.from(application)
    /** A publisher, or what the person kept for themself. */
    private fun sourceOf(id: String): ListeningSource? = when (id) { OwnContent.SOURCE -> own.source; com.ruttilat.studio.data.OwnSounds.SOURCE -> com.ruttilat.studio.data.OwnSounds.from(getApplication()).source; else -> sources[id] }
    val listeningProviders = com.ruttilat.studio.ui.listening.listeningProviders
    private val loadedCatalogs = mutableMapOf<String, ListeningCatalog>()
    private val catalogCheckedAt = mutableMapOf<String, Long>()
    private val catalogPermits = Semaphore(5)
    private val textRepository = QuranRepository(application)
    private val choices = com.ruttilat.studio.data.AppPreferences(application)
    /** People the listener marked, and the last ones heard. Both stay on the device and lead the directory. */
    var favoriteReciters by mutableStateOf(choices.favoriteReciters())
        private set
    var recentReciters by mutableStateOf(choices.recentReciters())
        private set
    private val pageAudio = QuranPageAudioRepository(application)
    private val openingResolver = ListeningOpeningResolver(application, pageAudio, textRepository)
    private var opening: ListeningOpening? = null
    private var requestedInteriorTime: Long? = null
    val openingText: String? get() = openingTextAt(playback)
    private fun openingTextAt(state: ListeningPlayback): String? {
        if (state.inOpening) return opening?.caption(state.positionMs)
        if ((state.partNumber ?: 1) != 1) return null
        val first = (synchronizedText as? ListeningLoad.Ready)?.value?.firstOrNull()?.timing ?: downloadedClocks.firstOrNull()
        return first?.recordingOpening?.caption(state.positionMs)?.takeIf { first.number == 1 }
    }

    /** What is said before the first verse, in the time of [playback]. */
    internal val openingPhrases: List<OpeningPhrase> get() {
        if (playback.inOpening || opening?.original == true) return opening?.phrases(playback.durationMs).orEmpty()
        return (synchronizedText as? ListeningLoad.Ready)?.value?.firstOrNull()?.timing?.takeIf { it.number == 1 }?.recordingOpening?.phrases().orEmpty()
    }
    /** The opening that plays now comes from another file, so its time is not the time of the recording. */
    internal val openingApart: Boolean get() = playback.inOpening && opening?.original == false

    /** What the reciter is saying at this moment: the opening phrase, or one word of one verse. */
    private fun heardAt(state: ListeningPlayback): Any? {
        val verse = (synchronizedText as? ListeningLoad.Ready)?.value?.activeAt(state)
        val word = verse?.timing?.words?.lastOrNull { state.positionMs in it.startMs until it.endMs }
        return Triple(openingTextAt(state), verse?.timing?.number, word?.startMs)
    }
    val canPickSourceTime get() = playback.openingBlocked && recordingLayout == "recording"
    private val openingItems: Int get() = opening?.itemCount ?: 0
    private fun isIntro(player: Player): Boolean {
        val intro = opening ?: return false
        return if (intro.original) player.currentMediaItemIndex == 0 && player.currentPosition < intro.bodyStart
            else player.currentMediaItemIndex in 0 until intro.itemCount
    }
    private fun partIndex(player: Player) = (player.currentMediaItemIndex - openingItems).coerceAtLeast(0)
    private fun bodyOffset(player: Player) = opening?.takeUnless { it.original }?.let {
        when (player.currentMediaItemIndex) { openingItems -> it.bodyStart; 1 -> it.leadMs; else -> 0L }
    } ?: 0L
    private fun logicalPosition(player: Player) = player.currentPosition.coerceAtLeast(0) + bodyOffset(player)
    private var pagePlayback: StoredPagePlayback? = null
    private val publicAssets = PublicAssetCache.from(application)
    private val keptText = KeptText.from(application)
    private val playlistStore = ListeningPlaylistStore(application)
    private val resumeStore = ListeningResumeStore(application)
    private var sessionToken: String? = null
    private var pendingResume: ListeningResumePoint? = null
    private var recordingLayout: String? = null
    private var lastSavedPoint: ListeningResumePoint? = null
    private var lastCheckpointAt = 0L
    var loadingResume by mutableStateOf(true)
        private set
    var openRestoredPlayer by mutableStateOf(false)
        private set
    private val deviceDownloads = ListeningDownloadStore(application)
    val downloads = ListeningDownloads(deviceDownloads, viewModelScope) { sourceOf(it) }
    private var player: ExoPlayer? = null
    private var queue by mutableStateOf<List<ListeningTrack>>(emptyList())
    private var queueIndex by mutableIntStateOf(0)
    var televisionQueueName by mutableStateOf<String?>(null)
        private set
    private var repeatTelevisionQueue = false
    internal var pageTelevisionOwnsAudio by mutableStateOf(false)
    val usesMediaService: Boolean get() = !pageTelevisionOwnsAudio
    private var requestId = 0L
    private var mediaRequest: Job? = null
    private var verseRequest: Job? = null
    private var wordFormsRequest: Job? = null
    private var recordingOrigin: String? = null
    private var recordingPartOrigins: List<Uri> = emptyList()
    private var downloadedClocks: List<ListeningVerseTiming> = emptyList()
    private var earlyWords: LocalListeningRecording? = null
    private var watchers = 0
    private var closeWatchers = 0
    private val synchronizedTextVisible: Boolean get() = watchers > 0
    /** A screen that shows the words. One screen can open before the one under it has closed, so they are counted. [closely] is for a scene that moves with the sound. */
    internal fun watch(closely: Boolean = false) { watchers++; if (closely) closeWatchers++ }
    internal fun unwatch(closely: Boolean = false) { watchers--; if (closely) closeWatchers-- }
    private var closeClock by mutableLongStateOf(-1L)
    /** The position at the rate a moving scene needs. [playback] keeps to the rate of a page, so nothing else is drawn that often. */
    internal val clockMs: Long get() = closeClock.takeIf { it >= 0 } ?: playback.positionMs
    private val readerRequests = mutableMapOf<String, Job>()
    private val archives = mutableStateMapOf<String, ListeningArchiveState>()
    fun archiveState(reader: ListeningReader) = archives[reader.key] ?: ListeningArchiveState()
    var catalogWindow by mutableLongStateOf(publicAssets.publisherWindow())
        private set
    private var playlistRequest: Job? = null
    private var discoveryRequest: Job? = null
    private var positionUpdates: Job? = null

    var catalog by mutableStateOf<ListeningLoad<ListeningCatalog>>(ListeningLoad.Idle)
        private set
    var catalogChecks by mutableStateOf(emptyMap<String, ListeningCatalogCheck>())
        private set
    /** Publishers that answered with a refusal. Asking again at once would not change it, so the list does not nag about them. */
    internal var catalogRefusedIds by mutableStateOf(emptySet<String>()); private set
    /** Publishers whose last complete list is shown because they do not answer now. */
    internal var catalogHeldIds by mutableStateOf(emptySet<String>()); private set
    val catalogPendingSourceIds by derivedStateOf { catalogChecks.filterValues { it == ListeningCatalogCheck.LOADING }.keys }
    val catalogUnavailableSourceIds by derivedStateOf { catalogChecks.filterValues { it == ListeningCatalogCheck.FAILED }.keys }
    val catalogSourceIds get() = sources.keys
    var readerEditions by mutableStateOf<Map<String, ListeningLoad<List<ListeningReader>>>>(emptyMap())
        private set
    var readerChapters by mutableStateOf<Map<String, ListeningLoad<Set<String>>>>(emptyMap())
        private set
    var playlists by mutableStateOf<ListeningLoad<List<ListeningPlaylist>>>(ListeningLoad.Idle)
        private set
    var playingSavedPlaylistId by mutableStateOf<String?>(null)
        private set
    var playlistSaving by mutableStateOf(false)
        private set
    var playlistWriteError by mutableStateOf<String?>(null)
        private set
    var playback by mutableStateOf(ListeningPlayback())
        private set
    /** [playback] without its moving position, for a screen that shows what is playing and not where it has reached. */
    val steadyPlayback by derivedStateOf { playback.copy(positionMs = 0) }
    var versePositions by mutableStateOf<ListeningLoad<List<ListeningVersePosition>>>(ListeningLoad.Idle)
        private set
    var synchronizedText by mutableStateOf<ListeningLoad<List<ListeningSyncedVerse>>>(ListeningLoad.Idle)
        private set
    /** The narration of the recording that plays, once its publisher has said it. A Mushaf of another narration does not follow it. */
    internal var spokenRiwayah by mutableStateOf<Riwayah?>(null)
        private set
    val hasPlayback by derivedStateOf { playback.track != null }
    val playbackQueue: List<ListeningTrack> get() = queue
    val playbackQueueIndex: Int get() = queueIndex
    var discoveryStart by mutableStateOf<ListeningLoad<Unit>>(ListeningLoad.Idle)
        private set
    var discoverySourceId by mutableStateOf<String?>(null)
        private set

    init {
        restoreListeningSession(openPlayer = true)
        viewModelScope.launch { CountedMp3.finding.collect { part -> if (playback.finding != part) playback = playback.copy(finding = part) } }
    }

    private fun restoreListeningSession(openPlayer: Boolean) {
        val generation = requestId
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { resumeStore.read() }
            if (saved != null && requestId == generation && televisionQueueName == null) {
                val point = saved.point
                sessionToken = saved.token
                queue = saved.queue
                queueIndex = point.index
                playingSavedPlaylistId = saved.playlistId
                pendingResume = point
                lastSavedPoint = point
                playback = ListeningPlayback(queue[queueIndex], ListeningPhase.PAUSED, point.positionMs, point.durationMs,
                    hasPrevious = queueIndex > 0, hasNext = queueIndex < queue.lastIndex,
                    partNumber = (point.part + 1).takeIf { point.partCount > 1 },
                    partCount = point.partCount.takeIf { it > 1 }, awaitingResume = true)
                openRestoredPlayer = openPlayer
            }
            loadingResume = false
        }
    }

    fun restoredPlayerOpened() { openRestoredPlayer = false }

    fun savePlaybackPosition(durable: Boolean = false) {
        val token = sessionToken ?: return
        val point = pendingResume ?: run {
            val current = player?.takeIf { it.currentMediaItem?.mediaId == requestId.toString() &&
                it.playbackState != Player.STATE_ENDED } ?: return
            val part = partIndex(current)
            val position = logicalPosition(current)
            val isOpening = isIntro(current)
            val timings = (versePositions as? ListeningLoad.Ready)?.value
            val ayah = timings?.lastOrNull { it.mediaItemIndex == part && it.positionMs <= position }
                ?: pagePlayback?.verses?.lastOrNull { it.timing.mediaItemIndex == part && it.timing.startMs <= position }?.timing?.seekPosition()
                ?: downloadedClocks.lastOrNull { it.mediaItemIndex == part && it.startMs <= position }?.seekPosition()
                ?: if (recordingLayout == "ayahs") ListeningVersePosition((playback.track?.id?.ayahs?.first ?: 1) + part) else null
            ListeningResumePoint(queueIndex, part, position, current.duration.coerceAtLeast(0) + bodyOffset(current),
                (current.mediaItemCount - openingItems).coerceAtLeast(1), recordingLayout, ayah?.number.takeUnless { isOpening },
                ayah?.let { position - it.positionMs } ?: 0, isOpening)
        }
        resumeStore.save(token, point, durable)
        lastSavedPoint = point
        lastCheckpointAt = SystemClock.elapsedRealtime()
    }

    fun taskRemoved() {
        if (televisionQueueName != null) { stopTelevisionQueue(); return }
        if (!hasPlayback || playback.phase == ListeningPhase.ENDED) return
        pausePlayback()
        savePlaybackPosition(durable = true)
        openRestoredPlayer = true
    }

    fun enter() {
        loadPlaylists()
    }

    fun stopPlayback() {
        if (televisionQueueName != null) {
            stopTelevisionQueue()
            return
        }
        resumeStore.clear()
        sessionToken = null
        pendingResume = null
        lastSavedPoint = null
        openRestoredPlayer = false
        releasePlayback()
    }

    private fun releasePlayback() {
        playingSavedPlaylistId = null
        setSleepTimer(null)
        requestId++
        mediaRequest?.cancel()
        clearVersePositions()
        positionUpdates?.cancel()
        player?.release()
        player = null
        cancelDiscoverySetup()
        queue = emptyList()
        playback = ListeningPlayback()
    }

    fun cancelDiscoverySetup() {
        discoveryRequest?.cancel()
        discoveryStart = ListeningLoad.Idle
        discoverySourceId = null
    }

    fun pausePlayback() {
        playback = playback.copy(willPlay = false, phase = if (playback.phase == ListeningPhase.PLAYING)
            ListeningPhase.PAUSED else playback.phase)
        player?.pause()
        savePlaybackPosition()
    }

    /** A pending source request must not acquire focus after the TV decoder takes ownership. */
    internal fun suspendForTelevision() {
        pausePlayback()
        savePlaybackPosition(durable = true)
        requestId++
        mediaRequest?.cancel(); mediaRequest = null
        positionUpdates?.cancel(); positionUpdates = null
        player?.pause()
    }

    fun loadCatalog() {
        val initial = sources.values.filter { it.publishesChapterIndex }.mapTo(linkedSetOf()) { it.id }
        playback.track?.id?.sourceId?.takeIf { it in sources }?.let(initial::add)
        loadSources(initial.ifEmpty { sources.keys })
    }

    fun loadFullCatalog() = loadSources(sources.keys)

    suspend fun readerTiming(reader: ListeningReader, chapter: Int? = null): ReaderTiming? =
        sources[reader.sourceId]?.let { ReaderTimingLookup.timing(it, reader, chapter) }

    /** The narration a publisher gives this recording, asked of the recording itself when the list does not say. */
    suspend fun riwayahOf(reader: ListeningReader, chapter: Int): Riwayah? = reader.riwayah ?: try {
        withTimeoutOrNull(20_000) { sources[reader.sourceId]?.riwayah(ListeningTrackId(reader.sourceId, reader.id, chapter.toString())) }
    } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }

    fun loadCatalogSource(id: String) = loadSources(setOf(id))

    fun retryCatalogSource(id: String) {
        publicAssets.refreshPublishers()
        catalogCheckedAt.remove(id)
        loadSources(setOf(id), retry = true)
    }

    /** What was done to keep the recitation going, until another one is chosen. */
    var repairNotice by mutableStateOf<String?>(null); private set
    fun dismissRepairNotice() { repairNotice = null }
    private val repairedParts = mutableMapOf<ListeningTrackId, List<Uri>>()
    private val repairsTried = mutableMapOf<ListeningTrackId, Long>()
    private val brokenRecording = setOf(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE, PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED)

    /** One repair for a recording in ten minutes. False when there is nothing left to try. */
    private fun repairPlayback(answered: Boolean = recordingOrigin != null): Boolean {
        val track = playback.track ?: return false
        val now = android.os.SystemClock.elapsedRealtime()
        if (track.id.ayahs != null || pagePlayback != null || !answered || track.id.sourceId !in sources) return false
        if (repairsTried[track.id]?.let { now - it < 10 * 60_000L } == true) return false
        repairsTried[track.id] = now
        val id = requestId
        val index = queueIndex
        val fixedReader = televisionQueueName != null
        playback = playback.copy(phase = ListeningPhase.LOADING, failure = null)
        mediaRequest?.cancel()
        mediaRequest = viewModelScope.launch {
            val readers = if (fixedReader) emptyList() else (catalog as? ListeningLoad.Ready)?.value?.readers.orEmpty()
            val repaired = withTimeoutOrNull(60_000) { repairRecording(track, sources, readers, publicAssets) }
            if (id != requestId) return@launch
            if (repaired == null) { playbackFailed(say(R.string.surah_not_available_at_publisher_now)); return@launch }
            repairedParts[repaired.track.id] = repaired.parts
            if (repaired.replaced) {
                queue = queue.toMutableList().also { it[index] = repaired.track }
                sessionToken = resumeStore.newQueue(queue, playingSavedPlaylistId)
            }
            playIndex(index)
            repairNotice = if (repaired.replaced) say(R.string.file_from_did_not_work_so, track.sourceName, repaired.track.sourceName) else say(R.string.publisher_moved_recitation_new_address_found)
        }
        return true
    }

    /** A recitation that lost its network goes on by itself; one that failed for another reason waits for a choice. */
    private var stoppedByNetwork = false

    fun connectionReturned() {
        if (catalogUnavailableSourceIds.any { it !in catalogRefusedIds } && catalogPendingSourceIds.isEmpty()) retryUnavailableSources()
        if (stoppedByNetwork && playback.phase == ListeningPhase.ERROR && televisionQueueName == null) { stoppedByNetwork = false; resumePlayback() }
    }

    fun retryUnavailableSources() {
        val failed = catalogUnavailableSourceIds
        publicAssets.refreshPublishers()
        failed.forEach(catalogCheckedAt::remove)
        loadSources(failed, retry = true)
    }

    private fun refreshReaderDetails() {
        val current = publicAssets.publisherWindow()
        if (catalogWindow == current) return
        readerRequests.values.forEach(Job::cancel)
        readerRequests.clear()
        archives.clear()
        readerEditions = emptyMap()
        readerChapters = emptyMap()
        catalogWindow = current
    }

    private fun loadSources(sourceIds: Set<String>, retry: Boolean = false) {
        refreshReaderDetails()
        val now = android.os.SystemClock.elapsedRealtime()
        val requested = sourceIds.filter { sourceId ->
            sourceId in sources && sourceId !in catalogPendingSourceIds &&
                (catalogCheckedAt[sourceId]?.let { now - it >= PUBLISHER_METADATA_AGE_MS } != false ||
                    retry && sourceId in catalogUnavailableSourceIds)
        }
        if (requested.isEmpty()) return
        catalogChecks += requested.associateWith { ListeningCatalogCheck.LOADING }
        if (loadedCatalogs.isEmpty()) catalog = ListeningLoad.Loading
        requested.forEach { sourceId ->
            viewModelScope.launch {
                var refused = false
                if (sourceId !in loadedCatalogs) showStoredCatalog(sourceId)
                val result = try {
                    catalogPermits.withPermit {
                        withTimeout(45_000) { sources.getValue(sourceId).catalog() }
                    }
                } catch (_: TimeoutCancellationException) { null }
                catch (error: CancellationException) { throw error }
                catch (answer: PublisherStatusException) { refused = answer.status == 401 || answer.status == 403; null }
                catch (_: Exception) { null }
                catalogRefusedIds = if (refused) catalogRefusedIds + sourceId else catalogRefusedIds - sourceId
                val domain = listeningProviders.firstOrNull { it.id == sourceId }?.website?.let { publisherHttpsUri(it)?.host?.removePrefix("www.") }
                val held = result != null && domain != null && PublicAssetCache.from(getApplication()).showsHeldCopy(domain)
                catalogHeldIds = if (held) catalogHeldIds + sourceId else catalogHeldIds - sourceId
                catalogCheckedAt[sourceId] = android.os.SystemClock.elapsedRealtime()
                if (result != null) {
                    loadedCatalogs[sourceId] = result
                    // Whoever waits for this source reads the merged list next, so it is ready only once merged.
                    updateCatalog()
                    catalogChecks += sourceId to ListeningCatalogCheck.READY
                } else {
                    catalogChecks += sourceId to ListeningCatalogCheck.FAILED
                    if (loadedCatalogs.isEmpty() && catalogPendingSourceIds.isEmpty()) {
                        catalog = ListeningLoad.Error(say(R.string.list_recitations_could_not_loaded_check))
                    }
                }
            }
        }
    }

    /** The last list opens at once from the device while the publisher is asked for the present one. */
    private suspend fun showStoredCatalog(sourceId: String) {
        val stored = try { withContext(StoredOnly()) { withTimeout(8_000) { sources.getValue(sourceId).catalog() } } }
            catch (_: TimeoutCancellationException) { null } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        if (stored == null || stored.readers.isEmpty() || sourceId in loadedCatalogs) return
        loadedCatalogs[sourceId] = stored
        updateCatalog()
    }

    private var asked = 0
    private var merged = 0
    private val merging = Mutex()

    /** Lists arrive together. One merge covers all that have arrived, away from the screen's thread. */
    private suspend fun updateCatalog() {
        val wanted = ++asked
        merging.withLock {
            if (merged >= wanted) return
            merged = asked
            val catalogs = sources.keys.mapNotNull(loadedCatalogs::get)
            val silent = choices.silentReciters()
            val chosen = favoriteReciters + recentReciters
            val (next, readers, moved) = withContext(Dispatchers.Default) {
                val readers = catalogs.flatMap { it.readers }.filterNot { it.key in silent }.distinctBy { it.key }.withPublishedPeople()
                val portraits = readers.filter { it.portraitUrl != null }.associateBy { it.personKey }
                ListeningCatalog(catalogs.flatMap { it.chapters }.distinctBy { it.id }.sortedBy { it.id.toIntOrNull() },
                    readers.map { reader -> if (reader.portraitUrl != null) reader else reader.copy(portraitUrl = portraits[reader.personKey]?.portraitUrl) }).let { Triple(it, readers, readers.currentPersonKeys(chosen)) }
            }
            catalog = ListeningLoad.Ready(next)
            nameSavedTracks(readers, moved)
        }
    }

    private fun nameSavedTracks(readers: List<ListeningReader>, moved: Map<String, String>) {
        val directory = readers.associateBy { it.key }
        fun updated(track: ListeningTrack): ListeningTrack {
            val reader = directory["${track.id.sourceId}:${track.id.readerId}"]
            if (reader != null) return track.withDownloadedReader(reader)
            if (track.id.sourceId != "quran.com" || track.id.sourceId !in loadedCatalogs) return track
            val detail = track.readerDetail?.split(" · ")?.filterNot { it == "تجريبي — وسم من Quran.com" }?.joinToString(" · ")?.ifBlank { null }
            return track.copy(readerDetail = detail)
        }
        queue = queue.map(::updated)
        playback.track?.let { track -> playback = playback.copy(track = updated(track)) }
        if (moved.isNotEmpty()) {
            favoriteReciters = favoriteReciters.mapTo(linkedSetOf()) { moved[it] ?: it }.also(choices::setFavoriteReciters)
            recentReciters = recentReciters.map { moved[it] ?: it }.distinct().also(choices::setRecentReciters)
        }
        (playlists as? ListeningLoad.Ready)?.value?.let { saved ->
            playlists = ListeningLoad.Ready(saved.map { it.copy(tracks = it.tracks.map(::updated)) })
        }
    }

    fun loadEditions(reader: ListeningReader) {
        refreshReaderDetails()
        val current = readerEditions[reader.key]
        if (current is ListeningLoad.Loading || current is ListeningLoad.Ready) return
        readerEditions = readerEditions + (reader.key to ListeningLoad.Loading)
        readerRequests["editions:${reader.key}"] = viewModelScope.launch {
            val result = try {
                val editions = withTimeout(20_000) { sources.getValue(reader.sourceId).editions(reader) }
                // A name with nothing behind it is not offered again until its publisher may have added something.
                choices.setSilentReciter(reader.key, editions.isEmpty())
                ListeningLoad.Ready(editions.map { edition ->
                    edition.copy(portraitUrl = edition.portraitUrl ?: reader.portraitUrl)
                })
            } catch (_: TimeoutCancellationException) {
                ListeningLoad.Error(say(R.string.loading_reciters_editions_took_too_long))
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) {
                ListeningLoad.Error(say(R.string.reciters_editions_could_not_loaded))
            }
            readerEditions = readerEditions + (reader.key to result)
        }
    }

    fun loadReader(reader: ListeningReader) {
        refreshReaderDetails()
        if (reader.isArchive) {
            if (!reader.needsEditions && archives[reader.key]?.page == null) loadArchivePage(reader)
            return
        }
        if (readerRequests[reader.key]?.isActive == true || readerChapters[reader.key] is ListeningLoad.Ready) return
        if (reader.chapterIds != null) {
            readerChapters = readerChapters + (reader.key to ListeningLoad.Ready(reader.chapterIds))
            return
        }
        readerChapters = readerChapters + (reader.key to ListeningLoad.Loading)
        readerRequests[reader.key] = viewModelScope.launch {
            val result = try {
                val ids = withTimeout(30_000) { sources.getValue(reader.sourceId).availableChapterIds(reader.id) }
                ListeningLoad.Ready(ids)
            } catch (_: TimeoutCancellationException) {
                ListeningLoad.Error(say(R.string.loading_recitations_took_too_long_check))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ListeningLoad.Error(say(R.string.recordings_failed))
            }
            readerChapters = readerChapters + (reader.key to result)
        }
    }

    /** Adds saved lists that are not here. Their recordings can be downloaded again from each list. */
    suspend fun restorePlaylists(saved: List<ListeningPlaylist>): Int = playlistWrites.withLock {
        // What is on the screen is newer than the file while an edit is still being written.
        val present = (playlists as? ListeningLoad.Ready)?.value ?: playlistStore.load()
        val added = saved.filter { list -> present.none { it.id == list.id } }
        if (added.isEmpty()) return@withLock 0
        playlistStore.save(present + added)
        playlistRequest?.cancel()
        playlists = ListeningLoad.Ready(present + added)
        downloads.restore(present + added)
        added.size
    }

    fun restoreFavorites(keys: Set<String>) {
        favoriteReciters = favoriteReciters + keys
        choices.setFavoriteReciters(favoriteReciters)
    }

    fun loadPlaylists() {
        if (playlistRequest?.isActive == true || playlists is ListeningLoad.Ready) return
        playlists = ListeningLoad.Loading
        playlistRequest = viewModelScope.launch {
            playlists = try {
                val saved = playlistStore.load()
                downloads.restore(saved)
                ListeningLoad.Ready(saved)
            }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { ListeningLoad.Error(say(R.string.lists_saved_device_could_not_opened)) }
            if (loadedCatalogs.isNotEmpty()) updateCatalog()
        }
    }

    fun loadArchivePage(reader: ListeningReader) {
        refreshReaderDetails()
        if (!reader.isArchive || reader.needsEditions) return
        val previous = archiveState(reader)
        if (previous.loading) return
        val cursor = previous.page?.let { it.nextCursor ?: return }
        archives[reader.key] = previous.copy(loading = true, error = null)
        readerRequests[reader.key] = viewModelScope.launch {
            try {
                val next = withTimeout(30_000) { sources.getValue(reader.sourceId).archivePage(reader, cursor) }
                    ?: throw ToldIOException(say(R.string.archive_could_not_loaded_try_again))
                require(next.tracks.all { it.id.sourceId == reader.sourceId && it.id.readerId == reader.id })
                val visited = if (cursor == null) previous.visited else previous.visited + cursor
                val items = (previous.page?.tracks.orEmpty() + next.tracks).distinctBy { it.id }
                val nextCursor = next.nextCursor?.takeIf { it.isNotBlank() && it !in visited }
                archives[reader.key] = ListeningArchiveState(ListeningArchivePage(items, nextCursor), visited = visited)
            } catch (changed: StaleListeningArchiveCursor) {
                archives[reader.key] = ListeningArchiveState(error = changed.message)
            } catch (_: TimeoutCancellationException) {
                archives[reader.key] = previous.copy(loading = false, error = say(R.string.archive_could_not_loaded_try_again))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                archives[reader.key] = previous.copy(loading = false, error = say(R.string.archive_could_not_loaded_try_again))
            }
        }
    }

    fun recordingsForReader(
        reader: ListeningReader,
        sourceChapters: List<ListeningChapter> = (catalog as? ListeningLoad.Ready)?.value?.chapters.orEmpty(),
    ): ListeningLoad<List<ListeningTrack>> {
        if (reader.isArchive) {
            val state = archiveState(reader)
            return when {
                state.page != null -> ListeningLoad.Ready(state.page.tracks)
                state.error != null -> ListeningLoad.Error(state.error)
                state.loading -> ListeningLoad.Loading
                else -> ListeningLoad.Idle
            }
        }
        return when (val chapters = readerChapters[reader.key]) {
            null, ListeningLoad.Idle -> ListeningLoad.Idle
            ListeningLoad.Loading -> ListeningLoad.Loading
            is ListeningLoad.Error -> chapters
            is ListeningLoad.Ready -> {
                val tracks = sourceChapters.filter { it.id in chapters.value }.map(reader::track)
                when {
                    tracks.size == chapters.value.size -> ListeningLoad.Ready(tracks)
                    catalogPendingSourceIds.isNotEmpty() -> ListeningLoad.Loading
                    else -> ListeningLoad.Error(say(R.string.list_surahs_could_not_loaded_connect))
                }
            }
        }
    }

    fun nameError(name: String, existingId: String?): String? {
        val list = (playlists as? ListeningLoad.Ready)?.value.orEmpty()
        return if (list.any { it.id != existingId && it.name.equals(name.trim(), ignoreCase = true) })
            say(R.string.another_list_has_name) else null
    }

    fun savePlaylist(name: String, existingId: String?, tracks: List<ListeningTrack>, onSaved: (String) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isBlank() || trimmed.length > 80 || nameError(trimmed, existingId) != null) return
        val id = existingId ?: UUID.randomUUID().toString()
        val notice = when {
            existingId != null -> say(R.string.list_now_called, trimmed)
            tracks.isEmpty() -> say(R.string.list_created, trimmed)
            else -> say(R.string.saved_in_list, trackCount(tracks.distinctBy { it.id }.size), trimmed)
        }
        editPlaylists(notice, { onSaved(id) }) { list ->
            if (existingId == null) listOf(ListeningPlaylist(id, trimmed, tracks.distinctBy { it.id })) + list
            else list.map { if (it.id == id) it.copy(name = trimmed) else it }
        }
    }

    fun deletePlaylist(id: String, onDeleted: () -> Unit) {
        val name = savedPlaylist(id)?.name ?: return
        editPlaylists(say(R.string.list_deleted, name), onDeleted, undoable = true) { list -> list.filterNot { it.id == id } }
    }

    fun duplicatePlaylist(id: String, onSaved: (String) -> Unit) {
        val source = savedPlaylist(id) ?: return
        val taken = (playlists as? ListeningLoad.Ready)?.value.orEmpty().mapTo(hashSetOf()) { it.name }
        val base = say(R.string.copy_of, source.name).take(72)
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ${numeral(it)}" }.first { it !in taken }
        savePlaylist(name, null, source.tracks, onSaved)
    }

    fun addTracks(id: String, tracks: List<ListeningTrack>, onAdded: () -> Unit = {}) {
        val playlist = savedPlaylist(id) ?: return
        val known = playlist.tracks.mapTo(hashSetOf()) { it.id }
        val added = tracks.distinctBy { it.id }.filterNot { it.id in known }
        editPlaylists(say(R.string.added, trackCount(added.size), playlist.name), onAdded, undoable = true) { list ->
            list.map { if (it.id == id) it.copy(tracks = it.tracks + added) else it }
        }
    }

    fun removeTracks(id: String, tracks: Set<ListeningTrackId>) {
        val playlist = savedPlaylist(id) ?: return
        val count = playlist.tracks.count { it.id in tracks }
        editPlaylists(say(R.string.removed_from, trackCount(count), playlist.name), undoable = true) { list ->
            list.map { if (it.id == id) it.copy(tracks = it.tracks.filterNot { entry -> entry.id in tracks }) else it }
        }
    }

    fun removeTrack(id: String, track: ListeningTrackId) = removeTracks(id, setOf(track))

    /** The new order of the same recordings. Anything that is not a reordering is ignored. */
    fun arrangePlaylist(id: String, order: List<ListeningTrackId>, notice: String? = null) {
        val playlist = savedPlaylist(id) ?: return
        val byId = playlist.tracks.associateBy { it.id }
        if (order.size != byId.size || order.toSet() != byId.keys) return
        editPlaylists(notice, undoable = notice != null) { list -> list.map { if (it.id == id) it.copy(tracks = order.map(byId::getValue)) else it } }
    }

    fun clearPlaylistWriteError() { playlistWriteError = null }

    fun downloadPlaylist(id: String) { savedPlaylist(id)?.let(downloads::start) }

    fun downloadTracks(id: String, tracks: Set<ListeningTrackId>) {
        savedPlaylist(id)?.let { list -> downloads.startSelection(list, list.tracks.filter { it.id in tracks }) }
    }

    /** A share of one edition as an ordinary playlist. Asking for the same share again completes the same one. */
    internal fun downloadRecitation(reader: ListeningReader, share: RecitationShare, tracks: List<ListeningTrack>) =
        downloadRecordingCycle(UUID.nameUUIDFromBytes("${share.name}:${reader.key}".toByteArray()).toString(), say(R.string.list_by_reciter, share.playlist, reader.voice), tracks, say(R.string.download_started_recitations_lists))

    fun downloadRecordingCycle(id: String, name: String, tracks: List<ListeningTrack>, message: String = say(R.string.recitations_cycle_lists_their_download_started)) {
        loadPlaylists()
        viewModelScope.launch {
            playlistRequest?.join()
            if (playlists !is ListeningLoad.Ready) {
                Notices.tell(say(R.string.lists_could_not_opened_save_cycle))
                return@launch
            }
            val existing = savedPlaylist(id)
            // A cycle owns a normal, visible playlist. Keep tracks the user may have added there.
            val complete = (existing?.tracks.orEmpty() + tracks).distinctBy { it.id }
            val wanted = tracks.mapTo(mutableSetOf()) { it.id }
            fun download() { savedPlaylist(id)?.let { downloads.startSelection(it, it.tracks.filter { track -> track.id in wanted }) } }
            if (existing != null && complete == existing.tracks) { download(); return@launch }
            val saved = ListeningPlaylist(id, existing?.name ?: name.trim().ifEmpty { say(R.string.quran_television_cycle) }.take(80), complete)
            editPlaylists(message, ::download) { list -> listOf(saved) + list.filterNot { it.id == id } }
        }
    }

    /** Deletes files and keeps the playlist. Null means every file of it. */
    fun removeDownloads(id: String, tracks: Set<ListeningTrackId>? = null) {
        val playlist = savedPlaylist(id) ?: return
        downloads.remove(playlist, tracks, beforeRemove = {
            if (playingSavedPlaylistId == id && (tracks == null || playback.track?.id in tracks)) stopPlayback()
        }) { files ->
            Notices.offer(say(R.string.files_deleted), key = id.takeIf { tracks == null }, undo = { downloads.putBack(playlist, files) },
                forget = { withContext(Dispatchers.IO) { files.forget() } })
        }
    }

    fun playSavedPlaylist(id: String, index: Int = 0, shuffled: Boolean = false) {
        if (downloads.removingId == id) return
        val playlist = savedPlaylist(id) ?: return
        playQueue(if (shuffled) playlist.tracks.shuffled() else playlist.tracks, index, id)
    }

    /** Plays one recording of a playlist and goes on with the others as they are shown. */
    fun playSavedPlaylist(id: String, tracks: List<ListeningTrack>, index: Int) {
        if (downloads.removingId != id) playQueue(tracks, index, id)
    }

    private fun savedPlaylist(id: String): ListeningPlaylist? =
        (playlists as? ListeningLoad.Ready)?.value?.firstOrNull { it.id == id }

    private val playlistWrites = Mutex()
    private var writesInProgress = 0
    private var cleanup: PendingCleanup? = null

    /** Files of what was just removed stay until the removal can no longer be taken back. */
    private class PendingCleanup(val before: List<ListeningPlaylist>, val after: List<ListeningPlaylist>)

    /** Shown at once and written behind. A change that could not be written is taken back and said so. */
    private fun editPlaylists(message: String?, onSaved: () -> Unit = {}, undoable: Boolean = false, transform: (List<ListeningPlaylist>) -> List<ListeningPlaylist>) {
        val current = (playlists as? ListeningLoad.Ready)?.value ?: return
        val next = transform(current)
        if (next == current) return
        finishCleanup()
        playlists = ListeningLoad.Ready(next)
        playlistWriteError = null
        val nextById = next.associateBy { it.id }
        val removed = current.any { old -> val left = nextById[old.id]?.tracks?.mapTo(hashSetOf()) { it.id }; left == null || old.tracks.any { it.id !in left } }
        val pending = if (removed) PendingCleanup(current, next) else null
        if (removed) stopRemovedPlayback(current, nextById)
        cleanup = pending
        // Only the files of this change: another one may be waiting by the time its line leaves.
        val finish = { if (pending != null && cleanup === pending) finishCleanup() }
        writePlaylists(next, current) {
            if (message != null && undoable) Notices.offer(message, undo = { restorePlaylists(current, next) }, forget = finish)
            else { if (message != null) Notices.tell(message); finish() }
            onSaved()
        }
    }

    private fun writePlaylists(next: List<ListeningPlaylist>, before: List<ListeningPlaylist>, onWritten: () -> Unit) {
        writesInProgress++
        playlistSaving = true
        viewModelScope.launch {
            try {
                playlistWrites.withLock { playlistStore.save(next) }
                onWritten()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if ((playlists as? ListeningLoad.Ready)?.value == next) playlists = ListeningLoad.Ready(before)
                dropCleanup()
                val failure = say(R.string.changes_not_saved)
                playlistWriteError = failure
                Notices.tell(failure)
            } finally {
                writesInProgress--
                playlistSaving = writesInProgress > 0
            }
        }
    }

    private fun restorePlaylists(before: List<ListeningPlaylist>, after: List<ListeningPlaylist>) {
        fun List<ListeningPlaylist>.shape() = map { list -> Triple(list.id, list.name, list.tracks.map { it.id }) }
        if ((playlists as? ListeningLoad.Ready)?.value?.shape() != after.shape()) return
        dropCleanup()
        playlists = ListeningLoad.Ready(before)
        writePlaylists(before, after) {}
        // What was added and taken back may already have files.
        val kept = before.associateBy { it.id }
        viewModelScope.launch {
            for (list in after) {
                val left = kept[list.id]
                if (left == null || list.tracks.any { track -> left.tracks.none { it.id == track.id } }) downloads.discardRemoved(list, left)
            }
        }
    }

    private fun dropCleanup() { cleanup = null }

    private fun finishCleanup() {
        val pending = cleanup ?: return
        cleanup = null
        val left = pending.after.associateBy { it.id }
        viewModelScope.launch {
            val deleted = pending.before.filter { left[it.id] != it }.map { downloads.discardRemoved(it, left[it.id]) }.all { it }
            if (!deleted) Notices.tell(say(R.string.some_downloaded_files_could_not_deleted))
        }
    }

    private fun stopRemovedPlayback(before: List<ListeningPlaylist>, after: Map<String, ListeningPlaylist>) {
        val id = playingSavedPlaylistId ?: return
        val old = before.firstOrNull { it.id == id } ?: return
        val playing = playback.track?.id
        val now = after[id]
        val lost = playing != null && playing in downloads.inventory[id].orEmpty() && old.tracks.any { it.id == playing } && now?.tracks?.none { it.id == playing } == true
        if (now == null || lost) stopPlayback()
    }

    /** Placed right after what is being recited. With nothing playing, it starts. */
    fun playNext(tracks: List<ListeningTrack>) {
        if (tracks.isEmpty()) return
        if (!hasPlayback || televisionQueueName != null) { play(tracks); return }
        changeQueue(queue.take(queueIndex + 1) + tracks + queue.drop(queueIndex + 1), queueIndex)
        Notices.tell(if (tracks.size == 1) say(R.string.next_after_one, tracks.single().displayTitle()) else say(R.string.next_after_one, trackCount(tracks.size)))
    }

    fun removeFromQueue(index: Int) {
        if (index !in queue.indices || index == queueIndex) return
        changeQueue(queue.filterIndexed { at, _ -> at != index }, if (index < queueIndex) queueIndex - 1 else queueIndex)
    }

    fun moveInQueue(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        val moved = queue.toMutableList().apply { add(to, removeAt(from)) }
        changeQueue(moved, when (queueIndex) {
            from -> to
            in minOf(from, to)..maxOf(from, to) -> if (from < to) queueIndex - 1 else queueIndex + 1
            else -> queueIndex
        })
    }

    private fun changeQueue(next: List<ListeningTrack>, index: Int) {
        queue = next
        queueIndex = index
        pendingResume = pendingResume?.copy(index = index)
        playback = playback.copy(hasPrevious = index > 0, hasNext = index < next.lastIndex)
        if (televisionQueueName != null) return
        val last = lastSavedPoint?.copy(index = index)
        val token = resumeStore.newQueue(next, playingSavedPlaylistId)
        sessionToken = token
        savePlaybackPosition(durable = true)
        // Between two recordings there is no position to read; the last one still belongs to this queue.
        if (last != null && lastSavedPoint?.index != index) { resumeStore.save(token, last, durable = true); lastSavedPoint = last }
    }

    fun play(tracks: List<ListeningTrack>, index: Int = 0) = playQueue(tracks, index, null)

    /** Opens a recording at a verse the publisher timed. Verse one keeps the recording's own opening. */
    fun playFromVerse(tracks: List<ListeningTrack>, index: Int, ayah: Int) = playQueue(tracks, index, null,
        if (ayah <= 1) null else ListeningResumePoint(index, positionMs = 1, layout = VERSE_START, ayah = ayah))

    /** Resolves a remembered edition after loading only its own publisher. */
    suspend fun findReader(key: String): ListeningReader? {
        val sourceId = key.substringBefore(':')
        if (sourceId !in sources) return null
        loadCatalog()
        loadCatalogSource(sourceId)
        withTimeoutOrNull(25_000) { snapshotFlow { catalogChecks[sourceId] }.first { it == ListeningCatalogCheck.READY || it == ListeningCatalogCheck.FAILED } }
        val readers = (catalog as? ListeningLoad.Ready)?.value?.readers.orEmpty()
        readers.firstOrNull { it.key == key }?.let { return it }
        val parent = readers.firstOrNull { it.ownsEditionKey(key) } ?: return null
        loadEditions(parent)
        withTimeoutOrNull(20_000) { snapshotFlow { readerEditions[parent.key] }.first { it is ListeningLoad.Ready || it is ListeningLoad.Error } }
        return (readerEditions[parent.key] as? ListeningLoad.Ready)?.value?.firstOrNull { it.key == key }
    }

    /** Chapters this edition recorded, or null when the publisher could not be checked. */
    suspend fun recordedChapters(reader: ListeningReader): Set<String>? = reader.chapterIds ?: run {
        loadReader(reader)
        withTimeoutOrNull(20_000) { snapshotFlow { readerChapters[reader.key] }.first { it is ListeningLoad.Ready || it is ListeningLoad.Error } }
        (readerChapters[reader.key] as? ListeningLoad.Ready)?.value
    }

    /** Files on the device, played in the order shown. */
    fun playDownloaded(tracks: List<ListeningTrack>, index: Int = 0) {
        val chosen = tracks.getOrNull(index) ?: return
        val owner = downloads.inventory.entries.firstOrNull { chosen.id in it.value }?.key?.takeIf { it != downloads.removingId }
        playQueue(tracks, index, owner)
    }

    fun playTelevisionQueue(name: String, tracks: List<ListeningTrack>, index: Int, repeat: Boolean) {
        if (index !in tracks.indices) return
        if (televisionQueueName == null) {
            pausePlayback()
            savePlaybackPosition(durable = true)
        }
        televisionQueueName = name
        repeatTelevisionQueue = repeat
        playingSavedPlaylistId = null
        sessionToken = null
        lastSavedPoint = null
        openRestoredPlayer = false
        cancelDiscoverySetup()
        queue = tracks.toList()
        playIndex(index)
    }

    /** Opens a recording at a verse without a sound, while the television is still heard. Until [adoptTelevisionQueue] it can be put aside again. */
    internal fun prepareForTelevision(name: String, tracks: List<ListeningTrack>, index: Int, ayah: Int) {
        if (index !in tracks.indices) return
        if (televisionQueueName == null) { pausePlayback(); savePlaybackPosition(durable = true) }
        televisionQueueName = name
        repeatTelevisionQueue = false
        playingSavedPlaylistId = null; sessionToken = null; lastSavedPoint = null
        openRestoredPlayer = false
        cancelDiscoverySetup()
        queue = tracks.toList()
        playIndex(index, ListeningResumePoint(index, positionMs = 1, layout = VERSE_START, ayah = ayah), silent = true)
    }

    /** True once the recording stands at its verse with its text and times, false when it could not be opened. */
    internal suspend fun preparedForTelevision(): Boolean = snapshotFlow { playback to (synchronizedText to versePositions) }.mapNotNull { (state, text) ->
        when {
            state.phase == ListeningPhase.ERROR -> false
            state.phase == ListeningPhase.LOADING || state.durationMs <= 0 -> null
            text.first is ListeningLoad.Error -> false
            text.first is ListeningLoad.Ready -> (text.second as? ListeningLoad.Ready)?.value?.isNotEmpty() == true
            else -> { loadVersePositions(); null }
        }
    }.first()

    /** What the television played, or what was prepared beside it, becomes the list of the player where it stands. */
    internal fun adoptTelevisionQueue(tracks: List<ListeningTrack>, index: Int) {
        if (televisionQueueName == null || tracks.getOrNull(index)?.id != playback.track?.id) return
        televisionQueueName = null
        repeatTelevisionQueue = false
        queue = tracks.toList()
        queueIndex = index
        playback = playback.copy(hasPrevious = index > 0, hasNext = index < queue.lastIndex)
        sessionToken = resumeStore.newQueue(queue, null)
        savePlaybackPosition(durable = true)
        playback.track?.let(::rememberHeard)
    }

    fun stopTelevisionQueue() {
        if (televisionQueueName == null) return
        releasePlayback()
        televisionQueueName = null
        repeatTelevisionQueue = false
        pendingResume = null
        lastSavedPoint = null
        restoreListeningSession(openPlayer = false)
    }

    private fun playQueue(tracks: List<ListeningTrack>, index: Int, playlistId: String?, start: ListeningResumePoint? = null) {
        if (index !in tracks.indices) return
        televisionQueueName = null
        repeatTelevisionQueue = false
        playingSavedPlaylistId = playlistId
        cancelDiscoverySetup()
        queue = tracks.toList()
        openRestoredPlayer = false
        sessionToken = resumeStore.newQueue(queue, playlistId)
        playIndex(index, start)
    }

    fun playRandomReader(sourceId: String? = null, onStarted: () -> Unit) {
        val initialCatalog = (catalog as? ListeningLoad.Ready)?.value ?: return
        cancelDiscoverySetup()
        discoverySourceId = sourceId
        discoveryStart = ListeningLoad.Loading
        discoveryRequest = viewModelScope.launch {
            if (sourceId == null) {
                loadFullCatalog()
                withTimeoutOrNull(12_000) { snapshotFlow { catalogPendingSourceIds.isEmpty() }.first { it } }
            }
            val contents = (catalog as? ListeningLoad.Ready)?.value ?: initialCatalog
            val chapters = contents.chapters.associateBy { it.id }
            val people = contents.readers
                .filter { !it.isArchive && !it.translation && (sourceId == null || it.sourceId == sourceId) }
                .groupBy { it.personKey }.values.shuffled()
            val chosen = withTimeoutOrNull(20_000) {
                people.asSequence().take(10).firstNotNullOfOrNull { editions ->
                    editions.shuffled().firstNotNullOfOrNull { reader ->
                        withTimeoutOrNull(5_000) { randomTrack(reader, chapters) }
                    }
                }
            }
            if (chosen == null) {
                discoveryStart = ListeningLoad.Error(say(R.string.no_random_recitation_available_now_check))
                return@launch
            }
            discoveryStart = ListeningLoad.Ready(Unit)
            playingSavedPlaylistId = null
            // A new queue is a new session: the previous one must not be saved over it.
            sessionToken = null
            queue = listOf(chosen)
            playIndex(0)
            onStarted()
        }
    }

    private suspend fun randomTrack(reader: ListeningReader, chapters: Map<String, ListeningChapter>): ListeningTrack? {
        val source = sources.getValue(reader.sourceId)
        return try {
            val editions = if (reader.needsEditions) {
                val loaded = (readerEditions[reader.key] as? ListeningLoad.Ready)?.value
                    ?: source.editions(reader).also { readerEditions = readerEditions + (reader.key to ListeningLoad.Ready(it)) }
                loaded.shuffled()
            } else listOf(reader)
            editions.firstNotNullOfOrNull { edition ->
                val sampleFirst = Random.nextBoolean()
                fun trackFor(id: ListeningTrackId): ListeningTrack =
                    edition.track(chapters.getValue(id.chapterId)).copy(id = id)
                suspend fun excerpt(): ListeningTrackId? = try {
                    withTimeoutOrNull(3_000) { source.randomExcerpt(edition.id, chapters.keys, Random.Default) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                if (sampleFirst) excerpt()?.let {
                    return@firstNotNullOfOrNull trackFor(it)
                }
                val available = edition.chapterIds
                    ?: (readerChapters[edition.key] as? ListeningLoad.Ready)?.value
                    ?: source.availableChapterIds(edition.id).also {
                        readerChapters = readerChapters + (edition.key to ListeningLoad.Ready(it))
                    }
                val chapter = available.filter(chapters::containsKey).randomOrNull()
                if (chapter != null) edition.track(chapters.getValue(chapter))
                else if (!sampleFirst) excerpt()?.let(::trackFor)
                else null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    fun portraitFor(track: ListeningTrack): String? = portraitFor(track.reciterPortrait())

    fun portraitFor(reciter: ReciterPortrait): String? =
        (catalog as? ListeningLoad.Ready)?.value?.readers.orEmpty().publishedPortrait(reciter)

    fun playPause() {
        if (playback.showsPause) pausePlayback() else resumePlayback()
    }

    fun resumePlayback() {
        if (playback.track == null) return
        if (playback.awaitingResume || playback.phase == ListeningPhase.ERROR) {
            playIndex(queueIndex, pendingResume)
            return
        }
        if (!startAudioService()) return
        when (playback.phase) {
            ListeningPhase.ENDED -> playIndex(queueIndex)
            ListeningPhase.LOADING -> {
                playback = playback.copy(willPlay = true)
                player?.takeIf { it.currentMediaItem?.mediaId == requestId.toString() }?.playWhenReady = true
            }
            ListeningPhase.PAUSED, ListeningPhase.PLAYING -> player?.play()
            ListeningPhase.ERROR -> Unit
        }
    }

    fun previous() {
        if (playback.awaitingResume && ((playback.partNumber ?: 1) > 1 || playback.positionMs > 3_000 || !playback.hasPrevious)) {
            val point = pendingResume ?: return
            val start = point.copy(part = 0, positionMs = 0, durationMs = if (point.part == 0) point.durationMs else 0,
                ayah = null, ayahOffsetMs = 0)
            pendingResume = start
            playback = playback.copy(positionMs = 0, durationMs = start.durationMs, partNumber = playback.partNumber?.let { 1 })
            savePlaybackPosition()
            return
        }
        if ((playback.partNumber ?: 1) > 1 || playback.canSeek && playback.positionMs > 3_000L)
            player?.seekToDefaultPosition(0)
        else if (queueIndex > 0) playIndex(queueIndex - 1)
        else player?.seekToDefaultPosition(0)
    }

    fun next() {
        if (queueIndex >= queue.lastIndex) return
        playIndex(queueIndex + 1)
    }

    fun playFromQueue(index: Int) {
        if (index in queue.indices && index != queueIndex) playIndex(index)
    }

    fun seek(position: Long) {
        val current = player ?: return
        if (!playback.canSeek) return
        val target = position.coerceIn(0, playback.durationMs)
        if (isIntro(current) && opening?.original == false) {
            val (index, time) = checkNotNull(opening).itemAt(target)
            current.seekTo(index, time)
        } else current.seekTo((target - bodyOffset(current)).coerceAtLeast(0))
        closeClock = -1
        playback = playback.copy(positionMs = target, inOpening = isIntro(current))
        repeatedVerse = null
        savePlaybackPosition()
    }

    /** In which order the publishers stand wherever a reciter is looked for. */
    var sourceOrder by mutableStateOf(choices.sourceOrder())
        private set
    fun arrangeSources(order: SourceOrder) { sourceOrder = order; choices.setSourceOrder(order) }
    fun pinSource(id: String) = arrangeSources(sourceOrder.toggled(id))

    fun toggleFavorite(personKey: String) {
        favoriteReciters = if (personKey in favoriteReciters) favoriteReciters - personKey else favoriteReciters + personKey
        choices.setFavoriteReciters(favoriteReciters)
    }

    private fun rememberHeard(track: ListeningTrack) {
        if (track.id.isLesson) return
        val key = track.personKey ?: listeningPersonKey(track.readerName)
        if (key.isBlank() || recentReciters.firstOrNull() == key) return
        recentReciters = (listOf(key) + (recentReciters - key)).take(12)
        choices.setRecentReciters(recentReciters)
    }

    var repeat by mutableStateOf(ListeningRepeat.OFF)
        private set
    var sleepTimer by mutableStateOf<SleepTimer?>(null)
        private set
    private var repeatedVerse: Int? = null
    private var sleepJob: Job? = null

    fun changeRepeat(mode: ListeningRepeat) {
        repeat = mode
        repeatedVerse = null
        if (mode == ListeningRepeat.VERSE && versePositions == ListeningLoad.Idle) loadVersePositions()
    }

    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        sleepTimer = minutes?.let { SleepTimer.At(SystemClock.elapsedRealtime() + it * 60_000L, it) }
        val until = sleepTimer as? SleepTimer.At ?: return
        sleepJob = viewModelScope.launch {
            delay((until.elapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            sleepTimer = null
            pausePlayback()
        }
    }

    fun sleepAtEndOfTrack() {
        setSleepTimer(null)
        sleepTimer = SleepTimer.EndOfTrack
    }

    private fun repeatVerseIfPassed(ended: Boolean = false): Boolean {
        val track = playback.track?.id ?: return false
        if (repeat != ListeningRepeat.VERSE || playback.inOpening || televisionQueueName != null) return false
        val positions = (versePositions as? ListeningLoad.Ready)?.value.orEmpty()
        val verse = repeatedVerse ?: positions.currentAt(playback)?.number?.also { repeatedVerse = it } ?: return false
        val target = repeatedVerseRestart(positions, verse, (playback.partNumber ?: 1) - 1, playback.positionMs, ended) ?: return false
        seekVerse(track, target)
        return true
    }

    /** The verse a recitation rests at until it goes on. */
    internal val restingAyah: Int? get() = pendingResume?.ayah?.takeIf { playback.awaitingResume }

    /** A recitation that waits to go on has no times yet, but its publisher can already say which narration it is. */
    internal fun askNarration() {
        val track = playback.track?.id?.takeIf { playback.awaitingResume && spokenRiwayah == null } ?: return
        val id = requestId
        viewModelScope.launch {
            val said = try { withTimeoutOrNull(20_000) { sourceOf(track.sourceId)?.riwayah(track) } } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
            if (requestId == id && playback.track?.id == track && playback.awaitingResume) spokenRiwayah = said
        }
    }

    fun loadVersePositions() {
        val state = playback
        val track = state.track ?: return
        if (track.id.chapterId.chapterOrdinal() == null) {
            versePositions = ListeningLoad.Ready(emptyList())
            synchronizedText = ListeningLoad.Ready(emptyList())
            return
        }
        pagePlayback?.let { pages ->
            if (synchronizedText !is ListeningLoad.Ready) {
                spokenRiwayah = pages.verses.firstOrNull()?.riwayah
                publishVerseText(requestId, track.id.chapterId.chapterOrdinal(), pages.verses)
                versePositions = ListeningLoad.Ready(pages.verses.map { it.timing.seekPosition() })
            }
            return
        }
        if (!state.canReadVerseTiming || synchronizedText is ListeningLoad.Ready || verseRequest?.isActive == true) return
        val origin = recordingOrigin
        val partOrigins = recordingPartOrigins
        val source = sourceOf(track.id.sourceId) ?: return
        val id = requestId
        val parts = state.partCount
        val knownPositions = versePositions as? ListeningLoad.Ready
        if (knownPositions == null) versePositions = ListeningLoad.Loading
        synchronizedText = ListeningLoad.Loading
        verseRequest = viewModelScope.launch {
            try {
                withTimeout(45_000) {
                    val published = when {
                        downloadedClocks.isNotEmpty() -> renewedClocks(track.id, source, origin) ?: downloadedClocks
                        parts != null || track.id.ayahs != null -> {
                            val wordClocks = partClocks(track.id, partOrigins)
                                .associateBy { it.number }
                            listeningVerseParts(track.id, parts ?: 1).map { part ->
                                wordClocks[part.number] ?: ListeningVerseTiming(part.number, startMs = 0,
                                    endMs = null, mediaItemIndex = part.mediaItemIndex)
                            }
                        }
                        origin != null -> source.clocks(track.id, origin)
                            .filter { state.durationMs == 0L || it.startMs < state.durationMs }
                        else -> emptyList()
                    }
                    if (requestId != id) return@withTimeout
                    val chapter = track.id.chapterId.chapterOrdinal()
                    if (published.isEmpty()) {
                        // Without timing there is no verse to follow, but the Mushaf that opens beside it is still the one that is recited.
                        publishVerseText(id, track.id.chapterId.chapterOrdinal(), emptyList())
                        versePositions = ListeningLoad.Ready(emptyList())
                        val said = try { source.riwayah(track.id) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
                        if (requestId == id) spokenRiwayah = said
                        return@withTimeout
                    }
                    val spoken = published.mapNotNull { it.riwayah }.distinct().singleOrNull()
                        ?: if (downloadedClocks.isNotEmpty()) Riwayah.HAFS else source.riwayah(track.id)
                    if (requestId != id) return@withTimeout
                    spokenRiwayah = spoken
                    versePositions = ListeningLoad.Ready(published.map(ListeningVerseTiming::seekPosition))
                    val verses = if (chapter == null || spoken == null) emptyList() else {
                        val narrated = textRepository.of(spoken)
                        narrated.ensureChapter(chapter)
                        val textByVerse = narrated.verses(chapter)
                        withContext(Dispatchers.Default) {
                            published.map { it.copy(riwayah = spoken) }.map { timing ->
                                val text = textByVerse[timing.number - 1].text
                                val tokens = quranWordTokens(text)
                                ListeningSyncedVerse(timing, text, tokens)
                            }
                        }
                    }
                    if (requestId == id) publishVerseText(id, chapter, verses)
                }
            } catch (_: TimeoutCancellationException) {
                synchronizationFailed(id, say(R.string.loading_verse_timing_took_too_long))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                synchronizationFailed(id, say(R.string.timing_could_not_loaded_from_source))
            }
        }
    }

    private fun publishVerseText(id: Long, chapter: Int?, verses: List<ListeningSyncedVerse>) {
        synchronizedText = ListeningLoad.Ready(if (chapter == null) verses else verses.map { it.withPublisherText(chapter, null) })
        if (chapter == null || verses.isEmpty() || verses.first().riwayah != Riwayah.HAFS) return
        wordFormsRequest?.cancel()
        wordFormsRequest = viewModelScope.launch {
            val enriched = try {
                val forms = withTimeoutOrNull(15_000) { textRepository.publishedWords(chapter) } ?: return@launch
                withContext(Dispatchers.Default) { verses.map { it.withPublisherText(chapter, forms[it.timing.number]) } }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { return@launch }
            if (requestId == id) synchronizedText = ListeningLoad.Ready(enriched)
        }
    }

    private fun synchronizationFailed(id: Long, message: String) {
        if (requestId != id) return
        val error = ListeningLoad.Error(message)
        if (versePositions !is ListeningLoad.Ready) versePositions = error
        synchronizedText = error
    }

    /** A place inside a verse, as the line of the television gives it. */
    fun seekInside(ayah: Int, within: Float) {
        val track = playback.track?.id ?: return
        val positions = (versePositions as? ListeningLoad.Ready)?.value ?: return
        val at = positions.indexOfFirst { it.number == ayah }.takeIf { it >= 0 } ?: return
        val verse = positions[at]
        val end = (synchronizedText as? ListeningLoad.Ready)?.value?.firstOrNull { it.timing.number == ayah }?.timing?.endMs
            ?: positions.getOrNull(at + 1)?.takeIf { it.mediaItemIndex == verse.mediaItemIndex }?.positionMs
            ?: playback.durationMs.takeIf { verse.mediaItemIndex == (playback.partNumber ?: 1) - 1 }
        seekVerse(track, verse, ((end ?: 0L) - verse.positionMs).coerceAtLeast(0).times(within.toDouble().coerceIn(0.0, 1.0)).toLong())
    }

    /** The word [wordIndex] of a verse and how long it has been said, or the time since the verse began where words are not timed. */
    fun seekWord(ayah: Int, wordIndex: Int?, sinceWordMs: Long, sinceVerseMs: Long) {
        val track = playback.track?.id ?: return
        val verse = (versePositions as? ListeningLoad.Ready)?.value?.firstOrNull { it.number == ayah } ?: return
        val clocks = (synchronizedText as? ListeningLoad.Ready)?.value?.firstOrNull { it.timing.number == ayah }?.timing?.words.orEmpty()
        val word = clocks.firstOrNull { it.wordIndex == wordIndex }
        val place = if (word != null) word.startMs + sinceWordMs else (clocks.firstOrNull()?.startMs ?: verse.positionMs) + sinceVerseMs
        seekVerse(track, verse, (place - verse.positionMs).coerceAtLeast(0))
    }

    fun seekVerse(track: ListeningTrackId, verse: ListeningVersePosition, inside: Long = 0) {
        if (playback.track?.id != track || !playback.canChooseVerse ||
            verse !in (versePositions as? ListeningLoad.Ready)?.value.orEmpty()) return
        if (playback.openingBlocked) {
            if (verse.number > 1) playIndex(queueIndex, ListeningResumePoint(queueIndex, verse.mediaItemIndex,
                verse.positionMs, partCount = playback.partCount ?: 1, layout = recordingLayout, ayah = verse.number))
            return
        }
        val current = player ?: return
        val offset = opening?.takeUnless { it.original }?.bodyStart?.takeIf { verse.mediaItemIndex == 0 } ?: 0
        val target = if (verse.mediaItemIndex == 0 && verse.number == 1) maxOf(verse.positionMs + inside, opening?.bodyStart ?: 0) else verse.positionMs + inside
        current.seekTo(verse.mediaItemIndex + openingItems, (target - offset).coerceAtLeast(0))
        repeatedVerse = verse.number
        closeClock = -1
        playback = playback.copy(positionMs = target, inOpening = false,
            partNumber = playback.partCount?.let { verse.mediaItemIndex + 1 })
        savePlaybackPosition()
    }

    fun playFromSourceTime(track: ListeningTrackId, seconds: Long) {
        if (playback.track?.id != track || !canPickSourceTime || seconds !in 1 until 86_400) return
        val position = seconds * 1_000
        playIndex(queueIndex, ListeningResumePoint(queueIndex, positionMs = position, layout = "recording"), interiorTime = position)
    }

    /** The times of a recording that was heard before are on the device already. The address of its sound is part of what they belong to. */
    private suspend fun ListeningSource.clocks(track: ListeningTrackId, origin: String) = keptClocks(track, listOf(origin)) { synchronizedVerses(track, origin) }
    private suspend fun partClocks(track: ListeningTrackId, origins: List<Uri>) = keptClocks(track, origins.map(Uri::toString)) { publicAssets.everyAyahPublishedTiming(track, origins) }
    private suspend fun keptClocks(track: ListeningTrackId, origins: List<String>, fetch: suspend () -> List<ListeningVerseTiming>): List<ListeningVerseTiming> {
        val surah = track.chapterId.chapterOrdinal() ?: return fetch()
        return keptText.kept(KeptText.Kind.TIMES, surah, listOf(track.sourceId, track.readerId, track.chapterId, "${track.ayahs?.first}-${track.ayahs?.last}").plus(origins).joinToString("\n"), { readVerseTiming(it, track.sourceId) },
            { clocks -> clocks.takeIf { it.isNotEmpty() }?.let { verseTimingText(it, track.wordsAreHeard()) } }, { !track.wordsAreEarly(it) }, fetch)
    }

    /** The words of a downloaded surah that were kept before they were moved to where the voice says them. Without a connection the old ones serve. */
    private suspend fun renewedClocks(track: ListeningTrackId, source: ListeningSource, origin: String?): List<ListeningVerseTiming>? {
        val local = earlyWords?.takeIf { origin != null && publicAssets.isOnline() } ?: return null
        val clocks = try { withTimeoutOrNull(8_000) { source.clocks(track, checkNotNull(origin)) } } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
        if (clocks.isNullOrEmpty() || earlyWords !== local) return null
        deviceDownloads.retainVerseTiming(track, local, clocks)
        earlyWords = null
        downloadedClocks = clocks
        return clocks
    }

    private fun clearVersePositions() {
        verseRequest?.cancel()
        wordFormsRequest?.cancel()
        verseRequest = null
        recordingOrigin = null
        recordingPartOrigins = emptyList()
        pagePlayback = null
        opening = null
        downloadedClocks = emptyList()
        earlyWords = null
        spokenRiwayah = null
        versePositions = ListeningLoad.Idle
        synchronizedText = ListeningLoad.Idle
    }

    private fun playIndex(index: Int, resume: ListeningResumePoint? = null, interiorTime: Long? = null, silent: Boolean = false) {
        val track = queue.getOrNull(index) ?: return
        queueIndex = index
        repeatedVerse = null
        val id = ++requestId
        repairNotice = null
        mediaRequest?.cancel()
        clearVersePositions()
        requestedInteriorTime = interiorTime
        positionUpdates?.cancel()
        player?.apply { stop(); clearMediaItems() }
        recordingLayout = null
        pendingResume = resume ?: ListeningResumePoint(index)
        if (sessionToken == null && televisionQueueName == null) sessionToken = resumeStore.newQueue(queue, playingSavedPlaylistId)
        savePlaybackPosition()
        closeClock = -1
        playback = ListeningPlayback(track, ListeningPhase.LOADING, willPlay = !silent,
            hasPrevious = index > 0, hasNext = index < queue.lastIndex)
        if (!silent && !startAudioService()) return
        mediaRequest = viewModelScope.launch {
            try {
                val savedPages = if (resume?.layout?.startsWith("pages:") == true) pageAudio.listeningRecording(track.id) else null
                val local = if (savedPages == null) deviceDownloads.findRecording(track.id, playingSavedPlaylistId) else null
                val pages = savedPages ?: if (local == null) pageAudio.listeningRecording(track.id) else null
                val source = sourceOf(track.id.sourceId)
                val parts = local?.parts ?: pages?.parts?.map { it.uri } ?: repairedParts[track.id] ?: withTimeout(30_000) {
                    (source ?: tell(say(R.string.source_recitations_not_available_now))).recordingParts(track.id)
                }
                val origin = if (pages != null) null else local?.origin ?: parts.singleOrNull()?.let { source?.recordingOrigin(track.id, it) }
                if (id != requestId) return@launch
                if (parts.isEmpty()) throw ToldIOException(say(R.string.surah_not_at_source))
                recordingOrigin = origin
                recordingPartOrigins = local?.partOrigins ?: if (pages == null) parts else emptyList()
                downloadedClocks = local?.timings.orEmpty()
                earlyWords = local?.takeIf { it.early }
                pagePlayback = pages
                val layout = when {
                    pages != null -> "pages:" + pages.parts.joinToString("|") {
                        "${it.verses.first().timing.number}-${it.verses.last().timing.number}:${it.startMs}-${it.endMs}"
                    }
                    parts.size > 1 || track.id.ayahs != null && track.id.sourceId in setOf("everyayah.com", "alquran.cloud") -> "ayahs"
                    else -> "recording"
                }
                recordingLayout = layout
                val needsOpening = track.id.startsAtFirstAyah() && (resume == null || resume.inOpening ||
                    resume.part == 0 && resume.positionMs == 0L && (resume.ayah ?: 1) == 1)
                if (needsOpening) opening = resolveOpening(track.id, layout, parts, origin, pages, local, source, id)
                val seek = if (resume == null || resume.inOpening) ListeningVersePosition(1) else {
                    val clocks = when {
                        resume.layout == layout && resume.partCount == parts.size -> emptyList()
                        pages != null -> pages.verses.map(ListeningSyncedVerse::timing)
                        downloadedClocks.isNotEmpty() -> downloadedClocks
                        layout == "ayahs" -> listeningVerseParts(track.id, parts.size).map {
                            ListeningVerseTiming(it.number, 0, null, it.mediaItemIndex)
                        }
                        resume.ayah != null && origin != null && source != null ->
                            withTimeout(30_000) { source.clocks(track.id, origin) }
                        else -> emptyList()
                    }
                    resume.target(layout, parts.size, clocks)
                        ?: error(if (resume.layout == VERSE_START) say(R.string.edition_has_no_timing_chosen_verse)
                            else say(R.string.recording_changed_so_saved_place_no))
                }
                if (id != requestId) return@launch
                val autoPlay = playback.willPlay
                audioPlayer().apply {
                    val body = pages?.mediaItems(id.toString()) ?: parts.map { uri -> MediaItem.Builder().setMediaId(id.toString()).setUri(uri).build() }
                    val intro = opening
                    if (intro == null || intro.original) setMediaItems(body, seek.mediaItemIndex,
                        if (intro != null && resume?.inOpening == true) resume.positionMs else seek.positionMs)
                    else {
                        val (item, time) = intro.itemAt(if (resume?.inOpening == true) resume.positionMs else 0L)
                        setMediaItems(intro.items(body.first(), id.toString()) + intro.body(body), item, time)
                    }
                    prepare()
                    playWhenReady = autoPlay && interiorTime == null
                }
            } catch (error: UnverifiedOpening) {
                if (id == requestId) {
                    val positions = (versePositions as? ListeningLoad.Ready)?.value.orEmpty()
                    versePositions = ListeningLoad.Ready(positions)
                    playbackFailed(error.told() ?: missingOpeningBoundary)
                    playback = playback.copy(openingBlocked = true,
                        partCount = if (recordingLayout == "ayahs") positions.size else null)
                }
            } catch (_: TimeoutCancellationException) {
                if (id == requestId) playbackFailed(say(R.string.recitation_not_opened))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // The publisher answered without the recording. A missing network is not something to look elsewhere for.
                if (id == requestId && recordingLayout == null && publicAssets.isOnline() && error !is java.net.UnknownHostException && repairPlayback(answered = true)) return@launch
                if (id == requestId) playbackFailed(error.told()
                    ?: say(R.string.recitation_not_opened))
            }
        }
    }

    private suspend fun resolveOpening(
        track: ListeningTrackId, layout: String, parts: List<Uri>, origin: String?,
        pages: StoredPagePlayback?, local: LocalListeningRecording?, source: ListeningSource?, id: Long,
    ): ListeningOpening? {
        if (layout == "ayahs") versePositions = ListeningLoad.Ready(listeningVerseParts(track, parts.size))
        try {
            return withTimeout(45_000) {
                if (layout == "ayahs") {
                    val separate = local?.opening?.takeIf { it.publisherPrelude }
                        ?: openingResolver.publisherPrelude(track, recordingPartOrigins.firstOrNull())
                    if (separate != null) return@withTimeout if (local == null || separate.uri.scheme == "file") separate
                        else deviceDownloads.retainOpening(track, local, separate)
                }
                val clocks = when {
                    pages != null -> pages.verses.map(ListeningSyncedVerse::timing)
                    downloadedClocks.isNotEmpty() -> downloadedClocks
                    layout == "ayahs" -> partClocks(track, recordingPartOrigins)
                    origin != null && source != null -> source.clocks(track, origin)
                    else -> emptyList()
                }
                if (clocks.isNotEmpty() && id == requestId) {
                    versePositions = ListeningLoad.Ready(clocks.map(ListeningVerseTiming::seekPosition))
                    val spoken = clocks.mapNotNull { it.riwayah }.distinct().singleOrNull() ?: source?.riwayah(track)
                    if (pages == null && spoken != null) {
                        downloadedClocks = clocks.map { it.copy(riwayah = spoken) }
                        if (local != null) deviceDownloads.retainVerseTiming(track, local, downloadedClocks)
                    }
                }
                val first = clocks.firstOrNull()
                val cut = firstRecitedWordStart(first) ?: return@withTimeout first?.takeIf {
                    it.number == 1 && it.mediaItemIndex == 0 && it.startMs > 0
                }?.let { verse ->
                    // A positive ayah boundary keeps this prelude audible on the uncut recording.
                    // It cannot identify what is said there or authorize borrowing a basmalah.
                    val base = pages?.parts?.first()?.startMs ?: 0L
                    ListeningOpening(parts.first(), base, base + verse.startMs, verse.startMs, "", original = true)
                }
                if (cut == 0L && !track.startsWithOpening()) return@withTimeout null
                val resolved = openingResolver.opening(track, cut, parts.first(), first, pages?.parts?.first()?.startMs ?: 0L) {
                    local?.opening?.takeUnless { it.original } ?: deviceDownloads.savedEditionOpening(track, cut)
                }
                if (local == null || resolved.original) resolved else withTimeoutOrNull(8_000) { deviceDownloads.retainOpening(track, local, resolved) } ?: resolved
            }
        } catch (timeout: TimeoutCancellationException) {
            return null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            return null
        }
    }

    private fun startAudioService(): Boolean {
        if (pageTelevisionOwnsAudio) return false
        if (ListeningPlaybackService.start(getApplication<Application>())) return true
        playbackFailed(say(R.string.players_sound_could_not_start_open))
        return false
    }

    private fun audioPlayer(): ExoPlayer = player ?: soundPlayer(getApplication<Application>())
        .setWakeMode(C.WAKE_MODE_NETWORK).build().withoutPictures().also { created ->
        player = created
        created.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        created.setHandleAudioBecomingNoisy(true)
        created.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (player.currentMediaItem?.mediaId != requestId.toString() || player.playerError != null) return
                val finished = player.playbackState == Player.STATE_ENDED && playback.phase != ListeningPhase.ENDED &&
                    !playback.openingBlocked && requestedInteriorTime == null && player.playWhenReady
                when {
                    finished && sleepTimer == SleepTimer.EndOfTrack -> { sleepTimer = null; updatePlayback(player) }
                    finished && repeatVerseIfPassed(ended = true) -> Unit
                    finished && repeat == ListeningRepeat.SURAH && televisionQueueName == null -> playIndex(queueIndex)
                    finished && (playback.hasNext || repeatTelevisionQueue) -> playIndex(if (playback.hasNext) queueIndex + 1 else 0)
                    else -> updatePlayback(player)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (created.currentMediaItem?.mediaId == requestId.toString()) {
                    stoppedByNetwork = error.errorCode in setOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
                    if (error.errorCode in brokenRecording && repairPlayback()) return
                    playbackFailed(when (error.errorCode) {
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> say(R.string.connection_dropped)
                        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ->
                            say(R.string.surah_not_available_at_publisher_now_player)
                        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                            say(R.string.publisher_sent_file_not_valid_recitation)
                        else -> say(R.string.recitation_not_played)
                    })
                }
            }
        })
    }

    private fun updatePlayback(player: Player) {
        if (playback.openingBlocked && playback.phase == ListeningPhase.ERROR) return
        closeClock = -1
        val requested = requestedInteriorTime
        if (requested != null && (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_ENDED)) {
            requestedInteriorTime = null
            val outside = player.duration > 0 && requested >= player.duration
            if (outside || !player.isCurrentMediaItemSeekable || player.currentPosition < requested - 250) {
                pendingResume = ListeningResumePoint(queueIndex)
                savePlaybackPosition()
                playback = playback.copy(phase = ListeningPhase.ERROR, willPlay = false, openingBlocked = true,
                    canSeek = false, durationMs = player.duration.coerceAtLeast(0), failure = if (outside)
                        say(R.string.chosen_time_goes_past_end_recording, timecode(player.duration))
                    else say(R.string.place_recording_cannot_reached_choose_another))
                player.pause()
                return
            }
            if (playback.willPlay) player.play()
        }
        val phase = when {
            player.playbackState == Player.STATE_BUFFERING -> ListeningPhase.LOADING
            player.playbackState == Player.STATE_ENDED -> ListeningPhase.ENDED
            player.isPlaying -> ListeningPhase.PLAYING
            player.playbackState == Player.STATE_READY -> ListeningPhase.PAUSED
            else -> return
        }
        if (phase == ListeningPhase.PLAYING && playback.phase != phase && televisionQueueName == null) playback.track?.let(::rememberHeard)
        val bodyCount = player.mediaItemCount - openingItems
        val separatedAyahs = bodyCount > 1
        val changedPart = (playback.partNumber ?: 1) != partIndex(player) + 1 || playback.inOpening != isIntro(player)
        playback = playback.copy(phase = phase, positionMs = logicalPosition(player),
            durationMs = player.duration.coerceAtLeast(0) + bodyOffset(player),
            willPlay = if (requestedInteriorTime == null) player.playWhenReady else playback.willPlay,
            canSeek = player.duration > 0 && player.isCurrentMediaItemSeekable,
            partNumber = (partIndex(player) + 1).takeIf { separatedAyahs }, inOpening = isIntro(player),
            partCount = bodyCount.takeIf { separatedAyahs })
        if (phase == ListeningPhase.ENDED) {
            if (sessionToken != null) resumeStore.clear()
            sessionToken = null
            pendingResume = null
            lastSavedPoint = null
        } else if (player.playbackState == Player.STATE_READY) {
            val prepared = pendingResume != null
            pendingResume = null
            if (prepared || changedPart || phase == ListeningPhase.PAUSED) savePlaybackPosition()
        }
        if (phase == ListeningPhase.PLAYING && positionUpdates?.isActive != true) {
            positionUpdates = viewModelScope.launch {
                var shownAt = 0L
                var heard: Any? = null
                while (player.isPlaying && player.currentMediaItem?.mediaId == requestId.toString()) {
                    val wordTiming = synchronizedTextVisible &&
                        (synchronizedText as? ListeningLoad.Ready)?.value?.any(ListeningSyncedVerse::hasWordTiming) == true
                    delay(if (closeWatchers > 0) 40L else if (wordTiming || repeat == ListeningRepeat.VERSE) 32L else 250L)
                    if (player.isPlaying && player.currentMediaItem?.mediaId == requestId.toString()) {
                        // The clock is read often so that a word lights up on time, but the page is drawn again only when what is heard changes.
                        val next = playback.copy(positionMs = logicalPosition(player), inOpening = isIntro(player))
                        val now = SystemClock.elapsedRealtime()
                        val hearing = if (wordTiming) heardAt(next) else null
                        closeClock = if (closeWatchers > 0) next.positionMs else -1
                        if (hearing != heard || next.inOpening != playback.inOpening || now - shownAt >= 240 || repeat == ListeningRepeat.VERSE) {
                            playback = next
                            shownAt = now
                            heard = hearing
                        }
                        repeatVerseIfPassed()
                        if (SystemClock.elapsedRealtime() - lastCheckpointAt >= 1_000) savePlaybackPosition()
                    }
                }
            }
        }
    }

    private fun playbackFailed(message: String) {
        if (pendingResume == null) {
            savePlaybackPosition()
            pendingResume = lastSavedPoint
        }
        playback = playback.copy(phase = ListeningPhase.ERROR, willPlay = false, canSeek = false, failure = message)
    }

    override fun onCleared() {
        savePlaybackPosition(durable = true)
        releasePlayback()
    }
}
