package com.ruttilat.studio.ui

import com.ruttilat.studio.data.LetterEdges
import com.ruttilat.studio.data.OwnPlace
import com.ruttilat.studio.data.PinPeriod
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.coloured
import com.ruttilat.studio.data.edged
import com.ruttilat.studio.data.soundFrame
import com.ruttilat.studio.studio.Legibility
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.OwnRecitation
import com.ruttilat.studio.data.KeptText
import com.ruttilat.studio.studio.loosened
import com.ruttilat.studio.studio.movedBeside
import com.ruttilat.studio.studio.partsOfTheLine
import com.ruttilat.studio.studio.standing
import com.ruttilat.studio.ui.studio.standingThings
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import com.ruttilat.studio.data.withWordTimes
import com.ruttilat.studio.data.withHandTiming
import com.ruttilat.studio.data.KeepingChoice
import com.ruttilat.studio.studio.HandedOver
import com.ruttilat.studio.studio.SoundExport
import com.ruttilat.studio.studio.SoundPackage
import com.ruttilat.studio.studio.ScenePicture
import com.ruttilat.studio.ui.studio.besideIds
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ruttilat.studio.R
import com.ruttilat.studio.RuttilatApplication
import com.ruttilat.studio.data.*
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.checkTold
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.tell
import com.ruttilat.studio.data.told
import com.ruttilat.studio.studio.ActiveTransfers
import com.ruttilat.studio.studio.StudioPlaybackController
import com.ruttilat.studio.studio.TelevisionPlaybackService
import com.ruttilat.studio.studio.Transfer
import com.ruttilat.studio.studio.VideoExporter
import com.ruttilat.studio.ui.listening.DeviceRecordingLibrary
import com.ruttilat.studio.ui.listening.DeviceRecordingList
import com.ruttilat.studio.ui.listening.DeviceRecordingOrigin
import com.ruttilat.studio.ui.listening.ListeningPhase
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.displayTitle
import com.ruttilat.studio.ui.listening.ReaderTiming
import com.ruttilat.studio.ui.listening.catalog
import com.ruttilat.studio.ui.listening.chapterIds
import com.ruttilat.studio.ui.listening.listeningProviders
import com.ruttilat.studio.ui.listening.text
import com.ruttilat.studio.ui.more.awayFromItsMedia
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class RuttilatViewModel @JvmOverloads constructor(
    application: Application,
    private val annotationLoader: suspend (Context, StudioProject, QuranRepository) -> Map<Int, VerseAnnotation> = ::prepareProjectAnnotations,
) : AndroidViewModel(application) {
    internal val listening get() = getApplication<RuttilatApplication>().listening
    val preferences = AppPreferences(application)
    internal val keeping = KeepingChoice.from(application)
    internal val keptText = KeptText.from(application)
    private var savedThemeMode by mutableStateOf(preferences.themeMode())
    val themeMode: AppThemeMode get() = savedThemeMode
    fun setThemeMode(mode: AppThemeMode) { preferences.setThemeMode(mode); savedThemeMode = mode }
    internal var listeningAyahFont by mutableStateOf(preferences.listeningAyahFont())
        private set
    internal fun setListeningAyahFont(font: QuranFontOption) {
        preferences.setListeningAyahFont(font)
        listeningAyahFont = font
    }
    internal var listeningWordHighlight by mutableStateOf(preferences.listeningWordHighlight())
        private set
    internal fun changeListeningWordHighlight(mode: ListeningWordHighlight) {
        preferences.setListeningWordHighlight(mode)
        listeningWordHighlight = mode
    }
    internal var underlineListeningWord by mutableStateOf(preferences.underlineListeningWord())
        private set
    internal fun changeUnderlineListeningWord(enabled: Boolean) {
        preferences.setUnderlineListeningWord(enabled)
        underlineListeningWord = enabled
    }
    internal var forceListeningVerseFollow by mutableStateOf(preferences.forceListeningVerseFollow())
        private set
    internal fun changeForceListeningVerseFollow(enabled: Boolean) {
        preferences.setForceListeningVerseFollow(enabled)
        forceListeningVerseFollow = enabled
    }
    /** The Mushaf of each narration remembers its own reader. */
    private var indexListeningReaderKeys by mutableStateOf(Riwayah.entries.associateWith(preferences::indexListeningReaderKey))
    internal fun indexListeningReaderKey(riwayah: Riwayah): String? = indexListeningReaderKeys[riwayah]
    internal fun setIndexListeningReaderKey(riwayah: Riwayah, key: String?) {
        preferences.setIndexListeningReaderKey(riwayah, key)
        indexListeningReaderKeys = indexListeningReaderKeys + (riwayah to key)
    }
    val playback = StudioPlaybackController(application, viewModelScope)
    private var appInForeground = true
    /** A recitation somebody started goes on by itself; only the Studio's preview belongs to the open screen. */
    fun onAppStopped() {
        appInForeground = false
        timer.pause()
        if (!televisionActive || !TelevisionPlaybackService.isAttached(playback)) stopPlayback()
    }
    fun onAppResumed() {
        appInForeground = true
        syncTelevisionService()
    }
    private fun syncTelevisionService() {
        val session = television
        if (session != null && session.state.value.active && !session.state.value.finished) {
            val started = TelevisionPlaybackService.attach(getApplication(), playback, session,
                description = { current ->
                    val chapter = repository?.surahs?.firstOrNull { it.id == current.chapterId }?.name
                    val reader = current.configuration?.let { it.studioReciter?.name ?: readerLabel(it.reciterId) }?.let(::spokenName).orEmpty()
                    (chapter?.let { say(R.string.quran_television_titled, it) } ?: say(R.string.quran_television)) to reader
                }, onStop = ::stopTelevision)
            if (!started) message = say(R.string.television_sound_could_not_start_keep)
        } else TelevisionPlaybackService.detach(playback)
    }
    var selectedLayerId by mutableStateOf<String?>("verse")
    var previewEditing by mutableStateOf(true)
    private var selectedAyahOverride by mutableStateOf<Int?>(null)
    private var previewGestureBefore: StudioProject? = null
    private val redoHistory = ArrayDeque<StudioProject>()
    var canRedo by mutableStateOf(false); private set
    var audioPreparing by mutableStateOf(false); private set
    var audioPreparedPages by mutableIntStateOf(0); private set
    var audioTotalPages by mutableIntStateOf(0); private set
    var savingProject by mutableStateOf(false); private set
    private var pendingProjectSaves=0
    private val projectSaveMutex=Mutex()
    private val pendingProjectSnapshots=mutableMapOf<String,StudioProject>()
    var televisionLibrary by mutableStateOf<TelevisionLibraryController?>(null); private set
    var televisionLibraryState by mutableStateOf(TelevisionLibraryState()); private set
    fun downloadTelevision(queue: TelevisionQueue, name: String) {
        val reader = queue.studioReciter?.name ?: readerLabel(queue.reciterId)
        if (queue.recordedChapters == null) televisionLibrary?.download(queue, defaultSettings, reader, name)
        else televisionLibrary?.saveConfiguration(queue, defaultSettings, reader, name, ::downloadRecordingCycle)
    }
    fun saveAndStartTelevision(queue: TelevisionQueue, name: String, onSaved: () -> Unit) {
        televisionLibrary?.saveConfiguration(queue, defaultSettings, queue.studioReciter?.name ?: readerLabel(queue.reciterId), name) { cycle ->
            onSaved()
            if (televisionSetup && appInForeground) openTelevisionCycle(cycle)
        }
    }
    /** A cycle goes on from where it stopped, unless it is asked to begin again. */
    fun openTelevisionCycle(cycle: DownloadedTelevisionCycle, fromStart: Boolean = false) {
        if (televisionActive) stopTelevision()
        televisionPortrait = false
        val queue = cycle.configuration.copy(portrait = false)
        if (queue.recordedChapters != null) {
            val tracks = recordingCycleTracks(queue, cycle.reciterName)
            val index = televisionPlaces[cycle.id]?.takeUnless { fromStart }?.let { place -> tracks.indexOfFirst { it.id.chapterId == place.ref.surah.toString() } } ?: 0
            startTelevisionPlaylist(cycle.name.ifBlank { cycle.reciterName }, tracks, index.coerceAtLeast(0), queue.repeat, cycle.id)
        } else {
            val from = televisionPlaces[cycle.id].takeUnless { fromStart }
            beginTelevision { session ->
                if (cycle.ready) session.startDownloaded(cycle.copy(configuration = queue), from)
                else session.start(queue, cycle.defaults, from)
            }
            televisionPlaceId = cycle.id
        }
    }

    internal fun downloadRecordingCycle(cycle: DownloadedTelevisionCycle) {
        val tracks = recordingCycleTracks(cycle.configuration, cycle.reciterName)
        if (tracks.isNotEmpty()) listening.downloadRecordingCycle(cycle.id, cycle.name.ifBlank { cycle.reciterName }, tracks)
    }

    private fun recordingCycleTracks(queue: TelevisionQueue, reader: String): List<ListeningTrack> {
        val chapters = queue.recordedChapters ?: return emptyList()
        val edition = queue.studioReciter
        val publisher = edition?.sourceId ?: "quran.com"
        val source = listeningProviders.firstOrNull { it.id == publisher }?.name ?: publisher
        val names = repository?.surahs?.associate { it.id to it.publishedName } ?: return emptyList()
        return (if (queue.reverse) chapters.asReversed() else chapters).map { chapter ->
            ListeningTrack(ListeningTrackId(publisher, edition?.editionId ?: queue.reciterId.toString(), chapter.toString()),
                names.getValue(chapter), reader, null, source)
        }
    }

    /** Null selects the synchronized page renderer. A finite list selects the exact recording queue. */
    internal suspend fun televisionRecordingChapters(nativeId: Int?, edition: StudioReciter?, first: Int, last: Int): List<Int>? {
        val native = studioReciters.firstOrNull { edition == null && it.id == nativeId }
        if (native != null && pageReciterAvailability(native, (first..last).toSet(), offlinePackages).available) return null
        val publisher = edition?.sourceId ?: "quran.com"
        val source = studioRecitationSources.source(publisher) ?: tell(say(R.string.source_recitations_not_available_now))
        val editionId = edition?.editionId ?: requireNotNull(nativeId).toString()
        val reader = source.catalog().readers.let { readers ->
            readers.firstOrNull { it.id == editionId } ?: readers.firstOrNull { it.ownsEditionKey("$publisher:$editionId") }
                ?.let { parent -> source.editions(parent).firstOrNull { it.id == editionId } }
        }
        val available = reader?.chapterIds ?: source.availableChapterIds(editionId)
        val chapters = (first..last).filter { it.toString() in available }
        checkTold(chapters.isNotEmpty()) { say(R.string.edition_has_no_recording_range_choose) }
        if (edition != null && reader?.timing != null && chapters.size == last - first + 1) {
            val ranges = chapters.associateWith { 1..QuranStructure.ayahCount(it) }.toMutableMap()
            if (1 !in ranges && chapters.any { it != 9 }) ranges[1] = 1..1
            val timed = try {
                withTimeoutOrNull(20_000) { studioRecitationSources.validateStudioRanges(edition, ranges); true } == true
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { false }
            if (timed) return null
        }
        return chapters
    }
    /** Several things can be held at once. Then they move together, and otherwise only the one that is touched does. */
    var holdsSeveral by mutableStateOf(false); private set
    private var heldTogether by mutableStateOf<Set<String>>(emptySet())
    /** Everything that is held in the scene now. */
    val held: Set<String> get() = if (holdsSeveral) heldTogether else setOfNotNull(selectedLayerId)
    fun selectSceneLayer(id: String, ayah: Int? = null) { selectedLayerId = id; selectedAyahOverride = ayah; if (holdsSeveral) heldTogether = heldTogether + id }
    fun letGoOf(id: String) { heldTogether = heldTogether - id; if (selectedLayerId == id) selectedLayerId = heldTogether.lastOrNull() ?: "verse" }
    fun holdSeveral(on: Boolean, all: Boolean = false) {
        val p = editor ?: return
        heldTogether = when { !on -> emptySet(); all -> p.standingThings(); else -> setOfNotNull(selectedLayerId?.takeIf { it != "background" }) }
        holdsSeveral = on
    }
    private fun surahOf(p: StudioProject) = com.ruttilat.studio.data.mushaf.MushafStructure.surahName(p.surahId)
    private fun mapOf(p: StudioProject): com.ruttilat.studio.studio.SceneMap? = (p.frames.getOrNull(previewIndex) ?: p.soundFrame())?.let { com.ruttilat.studio.studio.SceneMap.of(getApplication(), p, surahOf(p), it) }
    /** What is held becomes free to move by itself, and nothing is seen to change by that. */
    private fun loosen(p: StudioProject, held: Set<String>): StudioProject = if (p.textLayerLocked || !p.textLayerVisible) p else try { p.loosened(held) { checkNotNull(mapOf(it)) } } catch (_: Exception) { p }
    fun beginPreviewTransform(target: String, ayah: Int? = null) {
        val p = editor ?: return
        if (target == "verse" || target in besideIds) { if (p.textLayerLocked || !p.textLayerVisible) return }
        else if (p.mediaLayers.none { it.id == target && !it.locked && it.visible && !it.needsRelink }) return
        stopPlayback(); if (target !in held) selectSceneLayer(target, ayah) else { selectedLayerId = target; if (ayah != null) selectedAyahOverride = ayah }
        previewGestureBefore = editor
        updateProject(loosen(p, held), recordHistory = false, persist = false)
    }
    fun transformPreview(dx: Float, dy: Float, zoom: Float, turn: Float = 0f) {
        val p = editor ?: return
        updateProject(p.movedBy(held.ifEmpty { setOf("verse") }, dx, dy, zoom, turn), recordHistory = false, persist = false)
    }
    private fun StudioProject.movedBy(held: Set<String>, dx: Float, dy: Float, zoom: Float, turn: Float = 0f): StudioProject {
        val beside = if (textLayerLocked || !textLayerVisible) movedBeside(held - besideIds, dx, dy, zoom, timelineMs, turn) else movedBeside(held, dx, dy, zoom, timelineMs, turn)
        if ("verse" !in held || textLayerLocked || !textLayerVisible) return beside
        val ayah = selectedEffectAyah
        val style = beside.styleForAyah(ayah)
        val moved = style.copy(textX = (style.textX + dx).coerceIn(-4f, 4f), textY = (style.textY + dy).coerceIn(-4f, 4f), textScale = (style.textScale * zoom).coerceIn(.1f, 8f))
        return if (editsAllVerses) beside.withStyleForAll(moved, "position") else beside.copy(verseStyles = beside.verseStyles + (ayah to moved))
    }
    fun endPreviewTransform() {
        val before = previewGestureBefore ?: return; previewGestureBefore = null
        if (editor != before) { commitSliderEdit(before); saveCurrent(); if (televisionActive) editor?.let { television?.updateSettings(it) } }
    }
    /** The same as a finger does, for whoever moves things with buttons. */
    fun nudge(dx: Float, dy: Float, zoom: Float = 1f) { val p = editor ?: return; edit { loosen(p, held).movedBy(held, dx, dy, zoom) } }
    /** Puts what is held in the middle of the scene, from side to side. Each thing by itself, so names of any length stand under each other. */
    fun centreHeld() {
        val p = editor ?: return
        edit { loosen(p, held).let { free -> free.copy(textX = if ("verse" in held) 0f else free.textX, verseStyles = if ("verse" in held) free.verseStyles.mapValues { it.value.copy(textX = 0f) } else free.verseStyles,
            metadataDisplay = held.filter { it in besideIds }.fold(free.metadataDisplay) { now, part -> now.places[part]?.let { now.placed(part, it.copy(x = .5f)) } ?: if (part == SceneParts.RECITER) now.copy(reciterX = .5f) else now },
            mediaLayers = free.mediaLayers.map { if (it.id in held && !it.locked) it.changedAt(timelineMs) { now -> now.copy(x = 0f) } else it }) } }
    }
    /** Keeps things out of the entrance and the exit, or gives them back. They stay where they are seen now. */
    fun pinSceneParts(parts:Collection<String>,on:Boolean) = edit { p -> p.copy(metadataDisplay=p.metadataDisplay.pin(parts,on,p.frames.getOrNull(previewIndex)?.words?.firstOrNull()?.let {"${it.ayahNumber}:${it.wordIndex}"})) }
    /** When what is pinned is seen. A time of one's own begins as long as the verses last. */
    fun showPinned(parts:Collection<String>,period:PinPeriod,live:Boolean=false) = edit(live) { p -> p.copy(metadataDisplay=p.metadataDisplay.seen(parts,period)) }
    /** A thing that gets a place of its own gets the place it has now, and the verses keep theirs without it, so nothing jumps before it is moved. */
    fun placeSceneLine(line: String, position: String) {
        val p = editor ?: return
        val old = p.metadataDisplay
        val single = line in SceneParts.placed
        val home = if (line == SceneParts.RECITER) "with-metadata" else if (single) "with-details" else "with-verse"
        if ((if (line == SceneParts.RECITER) old.reciterPosition else if (single) old.places[line]?.position ?: home else old.detailsPosition) == position) return
        fun named(m: MetadataDisplay) = if (line == SceneParts.RECITER) m.copy(reciterPosition = position) else if (single) m.placed(line, if (position == home) null else (m.places[line] ?: PartPlace(size = m.metadataFontSize)).copy(position = position)) else m.copy(detailsPosition = position)
        viewModelScope.launch {
            val moved = try { withContext(Dispatchers.Default) {
                val before = mapOf(p) ?: return@withContext null
                val parts = if (line == SceneParts.RECITER || single) setOf(line) else p.partsOfTheLine()
                val box = parts.mapNotNull(before::of).reduceOrNull { all, next -> android.graphics.RectF(all).apply { union(next) } }
                val under = parts.any { it in before.under }
                val display = if (position == "custom" && box != null) named(old).standing(line, box.centerX(), box.centerY(), if (under) p.textScale else 1f) else named(old)
                display to before.versesTop - checkNotNull(mapOf(p.copy(metadataDisplay = display))).versesTop
            } } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
            if (editor?.id != p.id) return@launch
            edit { now ->
                fun lift(style: VerseStyle) = style.copy(textY = (style.textY + (moved?.second ?: 0f) * style.textScale).coerceIn(-4f, 4f))
                now.copy(metadataDisplay = moved?.first ?: named(now.metadataDisplay), textY = lift(now.defaultVerseStyle()).textY, verseStyles = now.verseStyles.mapValues { lift(it.value) })
            }
            selectSceneLayer(if (position == "custom" && (single || line == SceneParts.RECITER)) line else "verse")
        }
    }
    fun moveSceneLayer(id:String,direction:Int) {
        val p=editor ?: return; val order=p.resolvedLayerOrder().toMutableList(); val index=order.indexOf(id)
        if(index<0)return
        val target=(index+direction).coerceIn(order.indices); if(target==index)return
        order.removeAt(index);order.add(target,id);updateProject(p.copy(layerOrder=order))
    }
    fun toggleSceneLayer(id:String) {
        val p=editor ?: return
        updateProject(if(id=="verse")p.copy(textLayerVisible=!p.textLayerVisible)
            else p.copy(mediaLayers=p.mediaLayers.map { if(it.id==id)it.copy(visible=!it.visible) else it }))
    }
    fun toggleSceneLayerLock(id:String) {
        val p=editor ?: return
        updateProject(if(id=="verse")p.copy(textLayerLocked=!p.textLayerLocked)
            else p.copy(mediaLayers=p.mediaLayers.map {if(it.id==id)it.copy(locked=!it.locked) else it}))
    }
    fun setBackgroundMedia(uri: Uri, video: Boolean, expectedProjectId: String) {
        val current = editor ?: return
        if (current.id != expectedProjectId) return
        updateProject(current.copy(
            backgroundImageUri = if (video) null else uri.toString(),
            backgroundVideoUri = if (video) uri.toString() else null,
            backgroundSettings = if (current.backgroundNeedsRelink) current.backgroundSettings else BackgroundSettings(dim = current.backgroundSettings.dim, moving = !video, air = current.backgroundSettings.air),
            backgroundNeedsRelink = false,
        ))
    }
    fun importProjectFromUri(uri:Uri) {
        viewModelScope.launch {
            try {
                val decoded=withContext(Dispatchers.IO) {
                    val reader=getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader() ?: tell(say(R.string.file_cannot_opened))
                    reader.use {
                        val text=StringBuilder();val buffer=CharArray(8192)
                        while(true){val count=it.read(buffer);if(count<0)break;if(text.length+count>StudioProjectCodec.MAX_PROJECT_BYTES)tell(say(R.string.project_file_larger_than_4_mb));text.append(buffer,0,count)}
                        StudioProjectCodec.decode(text.toString()) ?: tell(say(R.string.not_project_file))
                    }
                }
                val imported=decoded.awayFromItsMedia().copy(id=java.util.UUID.randomUUID().toString())
                openProject(imported)
                if(imported.backgroundNeedsRelink || imported.mediaLayers.any {it.needsRelink} || imported.mix.tracks.any {it.needsRelink})message=say(R.string.project_here_with_settings_layers_link)
            } catch(cancel:CancellationException){throw cancel}
            catch(error:Exception){message=error.told() ?: say(R.string.project_could_not_imported_choose_file)}
        }
    }
    fun addMediaLayers(uris:List<Uri>,replaceId:String?=null) {
        val before=editor ?: return
        val session=toolsCancelled
        viewModelScope.launch {
            try {
                val files=withContext(Dispatchers.IO) {
                    uris.map { uri ->
                        val resolver=getApplication<Application>().contentResolver
                        runCatching {resolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)}
                        val kind=if(resolver.getType(uri)?.startsWith("video/")==true)"video" else "image"
                        val name=resolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                            if(it.moveToFirst())it.getString(0) else null
                        }?.takeUnless { it.substringBeforeLast('.').all(Char::isDigit) } ?: say(if(kind=="video")R.string.video else R.string.picture)
                        val length=if(kind=="video")android.media.MediaMetadataRetriever().let {r->try {r.setDataSource(getApplication(),uri);r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: tell(say(R.string.background_video_unreadable))}finally{r.release()} } else before.durationMs()
                        StudioMedia(uri=uri.toString(),kind=kind,name=name,endMs=length.coerceAtLeast(1),endAtProjectEnd=kind=="image")
                    }
                }
                val p=editor ?: return@launch;if(p.id!=before.id || session!=toolsCancelled)return@launch
                val old=p.mediaLayers.firstOrNull {it.id==replaceId}
                val updated=if(old!=null && files.isNotEmpty())p.copy(mediaLayers=p.mediaLayers.map {
                    if(it.id==old.id)it.copy(uri=files.first().uri,kind=files.first().kind,name=files.first().name,needsRelink=false) else it
                }) else p.copy(mediaLayers=p.mediaLayers+files)
                updateProject(updated);selectSceneLayer(old?.id ?: files.lastOrNull()?.id ?: "verse")
            } catch(cancel:CancellationException){throw cancel}
            catch(error:Exception){message=error.told() ?: say(R.string.file_could_not_opened)}
        }
    }
    /** Words over the video for as long as it lasts, until they are moved: under the verses, and in a short upright video above them, clear of the buttons that lie over its lower part. */
    fun addWords(text: String) {
        val p = editor ?: return
        val said = text.trim().take(QuranStructure.MAX_LAYER_TEXT).ifEmpty { return }
        val layer = StudioMedia(uri = "", kind = "text", name = said.layerName(), endMs = p.durationMs().coerceAtLeast(1), endAtProjectEnd = true, y = if (p.shape == com.ruttilat.studio.data.FrameShape.PORTRAIT || p.textY > .1f) -.3f else .4f, words = com.ruttilat.studio.data.LayerWords(said, p.metadataDisplay.metadataColor))
        updateProject(p.copy(mediaLayers = p.mediaLayers + layer))
        selectSceneLayer(layer.id)
    }
    fun changeWords(id: String, change: (com.ruttilat.studio.data.LayerWords) -> com.ruttilat.studio.data.LayerWords) = edit { p -> p.copy(mediaLayers = p.mediaLayers.map { layer ->
        val words = layer.words?.takeIf { layer.id == id }?.let(change)?.takeIf { it.text.isNotBlank() }
        if (words == null) layer else layer.copy(words = words, name = words.text.layerName())
    }) }
    private fun String.layerName() = replace('\n', ' ').trim().take(60)
    /** A project as it stood when a tool was opened. */
    private class ToolStart(val project: StudioProject, val history: List<StudioProject>, val redo: List<StudioProject>,
        val layer: String?, val ayah: Int?, val allVerses: Boolean)
    private var toolStart: ToolStart? = null
    private var toolTouched = false
    private var toolsCancelled = 0

    fun openTool() {
        commitLiveEdit()
        val project = editor ?: return
        if (toolStart != null) return
        toolTouched = false
        toolStart = ToolStart(project, history.toList(), redoHistory.toList(), selectedLayerId, selectedAyahOverride, editsAllVerses)
    }

    /** Loading a recitation is not a change, and neither is a value that was moved and put back. */
    fun toolChanged(): Boolean {
        val start = toolStart?.project ?: return false
        val now = editor ?: return false
        if (changingReader?.isActive == true) return true
        if (!toolTouched) return false
        val measured = start.id == now.id && start.sourceAudioComplete && now.sourceAudioComplete
        return !measured || editableHistoryState(start) != editableHistoryState(now) || start.frames.map { it.words.size to it.span } != now.frames.map { it.words.size to it.span }
    }

    fun saveTool() {
        commitLiveEdit(); wordsOfFrame = null
        if (toolStart == null) return
        // The bar above says that the project is saved. A notice would lie over the very picture that was just changed.
        toolStart = null
        saveCurrent()
        releaseReplacedAudio()
    }

    /** Puts back everything the tool changed, the reader and the layers included. */
    fun cancelTool() {
        wordsOfFrame = null
        val start = toolStart ?: return
        val changed = toolChanged()
        toolStart = null
        toolsCancelled++
        changingReader?.cancel()
        liveEditStart = null; previewGestureBefore = null
        val current = editor ?: return
        if (changed) {
            val samePage = start.project.id == current.id
            history.clear(); redoHistory.clear()
            if (samePage) { history.addAll(start.history); redoHistory.addAll(start.redo) }
            selectedLayerId = start.layer; selectedAyahOverride = start.ayah.takeIf { samePage }; editsAllVerses = start.allVerses
            // The television may have turned its page meanwhile. Its look returns, on the page it reached.
            restoreHistory(if (samePage) start.project else start.project.copy(id = current.id, title = current.title, surahId = current.surahId,
                startAyah = current.startAyah, endAyah = current.endAyah, includeBasmalah = current.includeBasmalah, frames = emptyList(), sourceLayoutFrames = emptyList()), current)
        }
        releaseReplacedAudio()
    }

    /** Once the sound a project plays is complete and saved, what it replaced leaves the device. */
    private fun releaseReplacedAudio() {
        val project = editor ?: return
        if (televisionActive || toolStart != null || !project.sourceAudioComplete || project.sourceAudioPages.isEmpty()) return
        val playing = project.sourceAudioPages.mapTo(linkedSetOf()) { it.key }
        val replaced = project.heldAudio - playing
        if (replaced.isEmpty()) return
        updateProject(project.copy(heldAudio = playing), recordHistory = false)
        releaseAudio(replaced, project.id)
    }
    /** A recording another project plays stays. */
    private fun releaseAudio(keys: Set<String>, owner: String) {
        viewModelScope.launch {
            val free = keys - projects.filter { it.id != owner }.flatMapTo(hashSetOf()) { it.audioKeys() }
            try { QuranPageAudioRepository(getApplication()).release(free, AudioPageOwnership.Project) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { message = say(R.string.recitation_no_longer_use_could_not) }
        }
    }
    private fun StudioProject.audioKeys(): Set<String> = heldAudio + sourceAudioPages.map { it.key }

    /** Verse edits follow this choice: the whole video, or only the verse under the playhead. */
    var editsAllVerses by mutableStateOf(true)
    /** The frame whose words are being chosen in the tool of the verses. */
    var wordsOfFrame by mutableStateOf<String?>(null)
    private var liveEditStart: StudioProject? = null

    /** A live edit shows every step of a drag and leaves one undo step when [commitLiveEdit] closes it. */
    fun edit(live: Boolean = false, change: (StudioProject) -> StudioProject) {
        if (!live) commitLiveEdit()
        val project = editor ?: return
        if (live && liveEditStart == null) liveEditStart = project
        updateProject(change(project), recordHistory = !live, persist = !live)
    }
    fun commitLiveEdit() {
        val before = liveEditStart ?: return
        liveEditStart = null
        if (editor?.id != before.id || editor == before) return
        commitSliderEdit(before)
        saveCurrent()
        if (televisionActive) editor?.let { television?.updateSettings(it) }
    }
    fun editStyle(property: String, live: Boolean = false, change: (VerseStyle) -> VerseStyle) {
        val style = change(selectedVerseStyle)
        if (!style.valid()) return
        if (editsAllVerses) {
            // The verses are moved alone, and what lies under them stays where it is seen.
            edit(live) { (if (property == "position") loosen(it, setOf("verse")) else it).withStyleForAll(style, property) }
            if (!live && property in annotationProperties) reloadProjectAnnotations()
        } else if (live) edit(true) { it.copy(verseStyles = it.verseStyles + (selectedEffectAyah to style)) }
        else { commitLiveEdit(); updateSelectedStyle(style) }
    }
    /** Changes what stands around the letters of [parts], and behind them. */
    fun editEdges(parts: List<String>, live: Boolean = false, change: (String, LetterEdges) -> LetterEdges) = edit(live) { it.edged(parts, selectedEffectAyah.takeUnless { editsAllVerses }, change) }.also { clearedAs = null }
    /** Which text is being changed, by its name in [SceneParts], or all that is written. */
    var chosenText by mutableStateOf("all")
    var clearing by mutableStateOf(false); private set
    /** What was chosen for this background, in words. It stays true until something is changed by hand. */
    var clearedAs by mutableStateOf<String?>(null); private set
    /** Measures the background behind the text and gives the text the colour and the shade that are read over it. */
    fun clearText(parts: List<String>) {
        val project = editor ?: return
        val surah = repository?.of(project.riwayah)?.surahs?.firstOrNull { it.id == project.surahId }?.name ?: return
        if (clearing) return
        val moment = timelineMs
        val ayah = selectedEffectAyah.takeUnless { editsAllVerses }
        val tool = toolStart
        clearing = true; clearedAs = null
        viewModelScope.launch {
            val light = try { withContext(Dispatchers.Default) { Legibility.measure(getApplication(), project, surah, moment) } } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null } finally { clearing = false }
            // The tool may have been left meanwhile, and then nothing is changed behind its back.
            if (toolStart !== tool || editor?.id != project.id) return@launch
            if (light == null) { clearedAs = say(R.string.background_not_measured); return@launch }
            val advice = Legibility.advise(light)
            edit { Legibility.cleared(it, parts, advice, ayah) }
            val cover = editor?.let { if (com.ruttilat.studio.data.SceneParts.VERSE in parts) (it.verseEffects[selectedEffectAyah] ?: it.textEffects).ground else it.metadataDisplay.edgesOf(parts.first()).ground }?.takeIf { it.seen }?.strength
            clearedAs = say(if (advice.lightLetters) R.string.light_letters_fit else R.string.dark_letters_fit) + if (cover == null) "" else " " + say(R.string.with_a_shade_of, numeral((cover * 100).roundToInt()))
        }
    }
    fun colourParts(parts: List<String>, color: Long) = edit { it.coloured(parts, color, selectedEffectAyah.takeUnless { editsAllVerses }) }
    fun editEffects(property: String, live: Boolean = false, change: (TextEffects) -> TextEffects) {
        val ayah = selectedEffectAyah
        edit(live) { project ->
            val effects = change(project.verseEffects[ayah] ?: project.textEffects)
            if (editsAllVerses) project.withEffectForAll(effects, property) else project.copy(verseEffects = project.verseEffects + (ayah to effects))
        }
    }
    /** Moves the picture without asking the player for every pixel; [seekTimeline] settles the sound afterwards. */
    fun scrubTimeline(time: Long) {
        if (previewPlaying) stopPlayback()
        scrubbing = true
        syncPlaybackPosition(time)
    }
    var scrubbing by mutableStateOf(false); private set
    private fun StudioProject.withEffectForAll(selected:TextEffects,property:String):StudioProject {
        fun apply(e:TextEffects):TextEffects=when(property) {
            "motion"->selected.with(e.edges)
            "fadeInMs"->e.copy(fadeInMs=selected.fadeInMs);"fadeOutMs"->e.copy(fadeOutMs=selected.fadeOutMs)
            "entrance"->e.copy(entrance=selected.entrance,entranceDurationMs=selected.entranceDurationMs);"entranceDurationMs"->e.copy(entranceDurationMs=selected.entranceDurationMs)
            "wordStyle"->e.copy(wordStyle=selected.wordStyle);"wordColor"->e.copy(wordColor=selected.wordColor)
            else->e
        }
        return copy(textEffects=apply(textEffects),verseEffects=verseEffects.mapValues {apply(it.value)})
    }
    var television by mutableStateOf<TelevisionSessionController?>(null); private set
    var televisionState by mutableStateOf(TelevisionSessionState()); private set
    var televisionSetup by mutableStateOf(false)
    var televisionFullscreen by mutableStateOf(false); private set
    var televisionPortrait by mutableStateOf(false); private set
    var televisionKeepScreenOn by mutableStateOf(preferences.televisionKeepScreenOn()); private set
    var televisionBackground by mutableStateOf(preferences.televisionBackground()); private set
    /** Kept for every later session, and shown at once when the television is on. */
    fun chooseTelevisionBackground(value: TelevisionBackground) {
        preferences.setTelevisionBackground(value)
        televisionBackground = value
        television?.setBackground(value)
        televisionAppearance = televisionAppearance?.let(value::behind)
        if (televisionActive) edit { value.behind(it) }
    }
    var televisionLabels by mutableStateOf(preferences.televisionLabels()); private set
    /** The reciter and the details beside the verses, kept for every later session and shown at once. */
    fun chooseTelevisionLabels(value: TelevisionLabels) {
        preferences.setTelevisionLabels(value)
        televisionLabels = value
        television?.setLabels(value)
        televisionAppearance = televisionAppearance?.let(value::on)
        if (televisionActive) edit { value.on(it) }
    }
    var playbackError by mutableStateOf<String?>(null); private set
    var playbackBuffering by mutableStateOf(false); private set
    private var televisionPlaylist = emptyList<ListeningTrack>()
    private var televisionPlaylistJob: Job? = null
    internal var televisionPlaylistName by mutableStateOf<String?>(null); private set
    internal var televisionPlaylistIndex by mutableIntStateOf(0); private set
    private var televisionPlaylistRepeat = false
    private var televisionSecond = -1L
    /** Under which name the place reached is kept, for a cycle or a list that can be continued. */
    private var televisionPlaceId: String? = null
    var televisionPlaces by mutableStateOf(preferences.televisionPlaces()); private set
    /** Places from a backup, for its cycles that have none here. */
    fun restoreTelevisionPlaces(saved: Map<String, TelevisionPlace>, cycles: Set<String>) {
        televisionPlaces = saved.filterKeys { it in cycles } + televisionPlaces
        preferences.setTelevisionPlaces(televisionPlaces)
    }
    /** Kept at every verse, so nothing is lost however the television ends. The beginning of a cycle is no place to go back to. */
    private fun keepTelevisionPlace(place: TelevisionPlace?) {
        val id = televisionPlaceId ?: return
        if (televisionPlaces[id] == place) return
        val cycles = televisionLibraryState.cycles.map { it.id }.toSet() + id
        televisionPlaces = televisionPlaces.filterKeys { it in cycles && it != id } + listOfNotNull(place?.let { id to it })
        preferences.setTelevisionPlaces(televisionPlaces)
    }
    /** Where the television is, in words, for the question before it stops. */
    internal fun televisionPlaceName(): String? = television?.place()?.takeIf { televisionState.active }
        ?.let { say(R.string.verse_reference, MushafStructure.surahName(it.ref.surah), numeral(it.ref.ayah)) } ?: televisionStepName(televisionStep).first.takeIf { it.isNotBlank() }
    private var televisionRecording by mutableStateOf(false)
    private var televisionSelecting by mutableStateOf(false)
    private var televisionSelectionError by mutableStateOf<String?>(null)
    private var televisionAppearance: StudioProject? = null
    val televisionActive: Boolean get() = televisionState.active || televisionRecording || televisionSelecting
    internal val televisionIsRecording: Boolean get() = televisionRecording
    /** The television shows what the player recites. The sound, the list and the place stay with the player. */
    internal var televisionFollows by mutableStateOf(false); private set
    internal fun followOnTelevision() {
        if (televisionActive || !listening.hasPlayback || listening.televisionQueueName != null) return
        televisionPortrait = false; televisionSetup = false
        dropUnreadableTelevisionBackground()
        televisionFollows = true
    }
    internal fun leaveFollowingTelevision() { televisionFollows = false }
    /** The player is being made ready beside the television. */
    internal var openingPlayer by mutableStateOf(false); private set
    private var handover: Job? = null
    internal val canContinueInPlayer: Boolean get() = televisionRecording || televisionState.active && televisionState.currentProject != null && !televisionState.finished
    /** The recitations of the session as the player lists them. */
    private fun televisionTracks(): List<ListeningTrack> {
        if (televisionPlaylist.isNotEmpty()) return televisionPlaylist
        val names = repository?.surahs?.associate { it.id to it.publishedName } ?: return emptyList()
        return (0 until televisionSteps).map { step ->
            val item = television?.entry(step) ?: return emptyList()
            val publisher = item.studioReciter?.sourceId ?: "quran.com"
            ListeningTrack(ListeningTrackId(publisher, item.studioReciter?.editionId ?: item.reciterId.toString(), item.surahId.toString()), names.getValue(item.surahId),
                item.studioReciter?.name ?: readerLabel(item.reciterId), null, listeningProviders.firstOrNull { it.id == publisher }?.name ?: publisher)
        }
    }
    /** The television goes on until the player stands at its verse. Then the player takes the recitation over at the same word. */
    internal fun continueInPlayer(onOpened: () -> Unit) {
        if (openingPlayer || !canContinueInPlayer) return
        val tracks = televisionTracks()
        if (televisionRecording) {
            listening.adoptTelevisionQueue(tracks, televisionPlaylistIndex)
            stopTelevision()
            onOpened()
            return
        }
        openingPlayer = true
        handover = viewModelScope.launch {
            try {
                val opened = withTimeoutOrNull(40_000) {
                    while (true) {
                        val place = television?.place() ?: return@withTimeoutOrNull false
                        listening.prepareForTelevision(televisionPlaylistName.orEmpty(), tracks, place.item, place.ref.ayah)
                        if (!listening.preparedForTelevision()) return@withTimeoutOrNull false
                        // A short surah can end while the player is made ready.
                        if (television?.place()?.item == place.item && !televisionState.preparing) return@withTimeoutOrNull true
                    }
                    @Suppress("UNREACHABLE_CODE") false
                } == true
                val word = television?.heardWord()
                if (!opened || word == null) {
                    listening.stopTelevisionQueue()
                    Notices.tell(say(R.string.recitation_not_moved_to_player))
                    return@launch
                }
                val playing = previewPlaying
                listening.adoptTelevisionQueue(tracks, televisionState.item)
                handover = null
                stopTelevision()
                listening.seekWord(word.ref.ayah, word.wordIndex, word.sinceWordMs, word.sinceVerseMs)
                if (playing) listening.resumePlayback()
                onOpened()
            } finally { openingPlayer = false }
        }
    }
    internal val televisionQueueSize: Int get() = televisionPlaylist.size
    internal val televisionDisplayState: TelevisionSessionState get() {
        if (!televisionRecording && !televisionSelecting) return televisionState
        val audio = listening.playback
        return TelevisionSessionState(active = true, currentProject = editor,
            chapterId = audio.track?.id?.chapterId?.toIntOrNull(),
            preparing = televisionSelectionError == null && (televisionSelecting || audio.phase == ListeningPhase.LOADING),
            error = televisionSelectionError ?: audio.failure, finished = audio.phase == ListeningPhase.ENDED,
            pausedByUser = !audio.showsPause, status = say(R.string.preparing_recitation))
    }
    internal fun startTelevisionPlaylist(name: String, tracks: List<ListeningTrack>, index: Int = 0, repeat: Boolean = false, id: String? = null) {
        if (index !in tracks.indices) return
        saveCurrent()
        stopTelevision()
        televisionPortrait = false
        televisionPlaylist = tracks.toList()
        televisionPlaylistName = name
        televisionPlaylistRepeat = repeat
        televisionPlaceId = id
        selectTelevisionTrack(index)
    }
    /** One session goes through the whole list. A recording without verse timing is heard from the player in its turn, and the session begins again after it. */
    private fun selectTelevisionTrack(index: Int) {
        if (index !in televisionPlaylist.indices) return
        televisionPlaylistJob?.cancel()
        if (televisionState.active) { television?.go(null, index); return }
        televisionAppearance = editor ?: televisionAppearance
        if (listening.televisionQueueName != null) listening.stopTelevisionQueue()
        listening.pausePlayback()
        listening.pageTelevisionOwnsAudio = true
        televisionRecording = false; televisionSelecting = true; televisionSelectionError = null
        televisionPlaylistIndex = index
        televisionSetup = false; televisionFullscreen = true
        televisionPlaylistJob = viewModelScope.launch {
            while (television == null && startupError == null) delay(50)
            if (television == null) { televisionSelectionError = startupError; return@launch }
            televisionSelecting = false
            val tracks = televisionPlaylist
            val programme = TelevisionProgramme(tracks.map(::televisionItem), televisionPlaylistRepeat) { tracks.getOrNull(it)?.let { track -> hasVerseTiming(track) } == true }
            beginTelevision { it.startProgramme(programme, televisionPortrait, defaultSettings, index, televisionAppearance, ::playTelevisionRecording) }
        }
    }
    /** A recording that is not of a surah has no verses to show. It keeps its place in the list, and [hasVerseTiming] leaves it to the player. */
    private fun televisionItem(track: ListeningTrack): TelevisionItem {
        val chapter = track.id.chapterId.toIntOrNull()?.takeIf { it in 1..114 }
        val native = track.id.readerId.toIntOrNull().takeIf { track.id.sourceId == "quran.com" }
        val last = QuranStructure.ayahCount(chapter ?: 1)
        val range = track.id.ayahs?.let { it.first..it.last }?.takeIf { it.first in 1..it.last && it.last <= last } ?: 1..last
        return TelevisionItem(chapter ?: 1, range, native ?: 0, if (native == null) StudioReciter(track.id.sourceId, track.id.readerId, track.readerName) else null)
    }
    private suspend fun hasVerseTiming(track: ListeningTrack): Boolean {
        val chapter = track.id.chapterId.toIntOrNull()?.takeIf { it in 1..114 } ?: return false
        if (studioRecitationSources.pageStore.listeningRecording(track.id) != null) return true
        val item = televisionItem(track)
        return withTimeoutOrNull(20_000) {
            try {
                when (val source = studioRecitationSources.resolve(item.studioReciter ?: StudioReciter("quran.com", item.reciterId.toString(), track.readerName), chapter, item.ayahs)) {
                    is StudioSourceAudio.VerseFiles -> true
                    is StudioSourceAudio.ChapterFile -> source.timings.map { it.number } == item.ayahs.toList()
                }
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { false }
        } == true
    }
    private fun playTelevisionRecording(index: Int) {
        val track = televisionPlaylist.getOrNull(index) ?: return
        televisionAppearance = editor ?: televisionAppearance
        toolStart = null; history.clear(); redoHistory.clear(); canUndo = false; canRedo = false; editor = null
        televisionPlaylistIndex = index
        keepTelevisionPlace(TelevisionPlace(index, AyahRef(televisionItem(track).surahId, 1)).takeIf { index > 0 })
        televisionRecording = true
        televisionFullscreen = true
        TelevisionPlaybackService.detach(playback)
        listening.pageTelevisionOwnsAudio = false
        listening.playTelevisionQueue(televisionPlaylistName.orEmpty(), listOf(track), 0, false)
    }
    /** The recitation after this one, where the list or the cycle has one. */
    internal val nextTelevisionStep: Int? get() = if (televisionState.active) television?.nextItem()
        else (televisionPlaylistIndex + 1).takeIf { it in televisionPlaylist.indices } ?: 0.takeIf { televisionPlaylistRepeat && televisionPlaylist.isNotEmpty() }
    internal val previousTelevisionStep: Int? get() = if (televisionState.active) television?.previousItem() else (televisionPlaylistIndex - 1).takeIf { it in televisionPlaylist.indices }
    internal val televisionSteps: Int get() = if (televisionPlaylist.isNotEmpty()) televisionPlaylist.size else televisionState.items
    internal val televisionStep: Int get() = if (televisionState.active) televisionState.target?.item ?: televisionState.item else televisionPlaylistIndex
    /** The surah of a step, and who recites it. */
    internal fun televisionStepName(step: Int): Pair<String, String?> {
        televisionPlaylist.getOrNull(step)?.let { return it.displayTitle() to spokenName(it.readerName) }
        val item = television?.entry(step) ?: return "" to null
        return say(R.string.surah_named, MushafStructure.surahName(item.surahId)) to (item.studioReciter?.name ?: readerLabel(item.reciterId)).takeIf { it.isNotBlank() }?.let(::spokenName)
    }
    internal fun goToTelevisionVerse(ayah: Int, within: Float = 0f) { television?.go(ayah, televisionStep, within) }
    /** The place reached is kept under the name of a cycle or a list. */
    internal val keepsTelevisionPlace: Boolean get() = televisionPlaceId != null
    internal fun goToTelevisionStep(step: Int) { if (televisionState.active) television?.go(null, step) else selectTelevisionTrack(step) }
    internal fun nextTelevisionTrack() { nextTelevisionStep?.let(::goToTelevisionStep) }
    internal fun previousTelevisionTrack() { previousTelevisionStep?.let(::goToTelevisionStep) }
    internal fun toggleTelevisionPlayback() {
        if (televisionRecording) listening.playPause() else television?.togglePlayback()
    }
    internal fun retryTelevision() {
        if (televisionSelecting) selectTelevisionTrack(televisionPlaylistIndex)
        else if (!televisionRecording) television?.retry()
        else if (televisionDisplayState.finished) selectTelevisionTrack(0)
        else listening.resumePlayback()
    }
    fun showTelevisionSetup() { stopPlayback(); televisionLibrary?.refresh(); televisionSetup = true }
    fun startTelevision(queue: TelevisionQueue) {
        if (televisionActive) stopTelevision()
        televisionPortrait = false
        if (queue.recordedChapters == null) beginTelevision { it.start(queue.copy(portrait = false), defaultSettings) }
        else {
            val reader = queue.studioReciter?.name ?: readerLabel(queue.reciterId)
            startTelevisionPlaylist(reader, recordingCycleTracks(queue, reader), repeat = queue.repeat)
        }
    }
    fun televisionDefaultsError(): String? {
        val defaults = defaultSettings.effective()
        return QuranFonts.unavailableReason(defaults.fontId)
            ?: say(R.string.choose_translation_default_settings_before_starting).takeIf {
                defaults.translationEnabled && defaults.translationMode == "ayah" && defaults.translationResourceId == null
            }
    }
    private fun beginTelevision(start: (TelevisionSessionController) -> Unit) {
        val session = television ?: return
        if (listening.televisionQueueName != null) listening.stopTelevisionQueue()
        listening.suspendForTelevision()
        listening.pageTelevisionOwnsAudio = true
        cancelAnnotationLoad(); timingJob?.cancel(); timingLoading = false
        saveTool(); saveCurrent(); history.clear(); redoHistory.clear(); canUndo = false; canRedo = false; editor = null
        televisionSetup = false; televisionFullscreen = true
        dropUnreadableTelevisionBackground()
        session.setBackground(televisionBackground)
        session.setLabels(televisionLabels)
        start(session)
        syncTelevisionService()
    }
    /** A picture the system no longer lets the app read gives way to the scene chosen before it. */
    private fun dropUnreadableTelevisionBackground() {
        val own = televisionBackground.run { picture ?: video }
        if (own != null && getApplication<Application>().checkUriPermission(Uri.parse(own), Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED)
            chooseTelevisionBackground(TelevisionBackground(televisionBackground.scene))
    }
    fun showTelevision() { if (televisionActive) televisionFullscreen = true }
    fun showTelevisionTools() {
        // Without a scene there are no tools to return to, whether it is being prepared, only heard, or failed.
        if (editor != null) televisionFullscreen = false else stopTelevision()
    }
    fun toggleTelevisionOrientation() {
        if (!televisionActive && !televisionFollows && listening.televisionQueueName == null) return
        televisionPortrait = !televisionPortrait
        if (televisionActive) television?.setPortrait(televisionPortrait)
    }
    fun toggleTelevisionKeepScreenOn() {
        televisionKeepScreenOn = !televisionKeepScreenOn
        preferences.setTelevisionKeepScreenOn(televisionKeepScreenOn)
    }
    fun stopTelevision() {
        handover?.cancel(); handover = null
        televisionPlaylistJob?.cancel(); televisionPlaylistJob = null
        televisionPlaylist = emptyList(); televisionPlaylistName = null
        televisionRecording = false; televisionSelecting = false; televisionSelectionError = null
        televisionAppearance = null; televisionPlaceId = null
        if (listening.televisionQueueName != null) listening.stopTelevisionQueue()
        toolStart = null
        television?.stop(); televisionFullscreen = false; televisionSetup = false
        TelevisionPlaybackService.detach(playback)
        listening.pageTelevisionOwnsAudio = false
        history.clear(); canUndo = false; editor = null
    }
    private var savedDefaults by mutableStateOf(preferences.defaultSettings())
    val defaultSettings:StudioDefaults get()=savedDefaults
    fun setDefaultSettings(value: StudioDefaults) { if(value.valid()) { preferences.setDefaultSettings(value); savedDefaults=value } }
    val selectedVerseStyle: VerseStyle get()=editor?.styleForAyah(selectedEffectAyah) ?: VerseStyle()
    var fontLoading by mutableStateOf(false); private set
    var fontError by mutableStateOf<String?>(null); private set
    fun updateSelectedStyle(style: VerseStyle) {
        if(!style.valid())return
        val p=editor ?: return
        val ayah=selectedEffectAyah
        val before=p.styleForAyah(ayah)
        var next=p.copy(verseStyles=p.verseStyles+(ayah to style))
        if(before.maxWordsPerFrame!=style.maxWordsPerFrame || before.wordLimitEnabled!=style.wordLimitEnabled || before.mergeVerses!=style.mergeVerses || before.repeats!=style.repeats)
            next=next.copy(frames=regroupAyah(next,ayah))
        updateProject(next)
        if(before.fontId!=style.fontId || before.translationEnabled!=style.translationEnabled || before.translationResourceId!=style.translationResourceId || before.translationMode!=style.translationMode)
            reloadProjectAnnotations()
    }
    private val annotationProperties=setOf("translation","translationMode","translationEnabled","translationResourceId","fontId")
    private val segmentProperties=setOf("segmentation","wordLimitEnabled","maxWordsPerFrame","mergeVerses","repeats")
    private fun StudioProject.withStyleForAll(selected:VerseStyle,property:String):StudioProject {
        fun apply(s:VerseStyle):VerseStyle=when(property) {
            "fontId"->s.copy(fontId=selected.fontId)
            "fontSize"->s.copy(fontSize=selected.fontSize)
            "textColor"->s.copy(textColor=selected.textColor)
            "position"->s.copy(textX=selected.textX,textY=selected.textY,textScale=selected.textScale)
            "textX"->s.copy(textX=selected.textX);"textY"->s.copy(textY=selected.textY);"textScale"->s.copy(textScale=selected.textScale)
            "maxLines"->s.copy(maxLines=selected.maxLines)
            "verseNumberStyle"->s.copy(verseNumberStyle=selected.verseNumberStyle)
            "translation"->s.copy(translationEnabled=selected.translationEnabled,translationResourceId=selected.translationResourceId,translationMode=selected.translationMode)
            "translationSize"->s.copy(translationFontSize=selected.translationFontSize)
            "translationColor"->s.copy(translationColor=selected.translationColor)
            "translationMode"->s.copy(translationMode=selected.translationMode)
            "translationEnabled"->s.copy(translationEnabled=selected.translationEnabled)
            "translationResourceId"->s.copy(translationResourceId=selected.translationResourceId)
            "wordLimitEnabled"->s.copy(wordLimitEnabled=selected.wordLimitEnabled)
            "maxWordsPerFrame"->s.copy(maxWordsPerFrame=selected.maxWordsPerFrame)
            "mergeVerses"->s.copy(mergeVerses=selected.mergeVerses)
            "repeatLook"->s.copy(repeatLook=selected.repeatLook)
            "repeats"->s.copy(repeats=selected.repeats)
            "segmentation"->s.copy(wordLimitEnabled=selected.wordLimitEnabled,maxWordsPerFrame=selected.maxWordsPerFrame,mergeVerses=selected.mergeVerses)
            else->s
        }
        val next=withVerseStyle(apply(defaultVerseStyle())).copy(verseStyles=verseStyles.mapValues { apply(it.value) })
        return if(property in segmentProperties)next.copy(frames=framesForProject(next,frames.flatMap { it.words }),sourceLayoutFrames=emptyList()) else next
    }
    private fun regroupAyah(p:StudioProject,ayah:Int):List<StudioFrame> {
        val first=p.frames.indexOfFirst { f->f.words.any { it.ayahNumber==ayah } };if(first<0)return p.frames
        val last=p.frames.indexOfLast { f->f.words.any { it.ayahNumber==ayah } }
        val region=p.frames.subList(first,last+1).flatMap { it.words }
        val a=region.indexOfFirst { it.ayahNumber==ayah };val b=region.indexOfLast { it.ayahNumber==ayah }
        fun frame(words:List<TimedWord>)=words.takeIf { it.isNotEmpty() }?.let { StudioFrame(words=it,startMs=it.first().startMs,endMs=it.maxOf { w->w.endMs }) }
        return p.frames.take(first)+listOfNotNull(frame(region.take(a)))+framesForProject(p,region.subList(a,b+1))+listOfNotNull(frame(region.drop(b+1)))+p.frames.drop(last+1)
    }
    var repository: QuranRepository? by mutableStateOf(null); private set
    var startupError: String? by mutableStateOf(null); private set
    var startupLoaded by mutableIntStateOf(0); private set
    var startupTotal by mutableIntStateOf(115); private set
    var projectOpening by mutableStateOf(false); private set
    var projectOpenError by mutableStateOf<String?>(null)
    /** Recordings without times that are on the device: those a person brought, and those behind videos of the sound alone. */
    internal val ownSounds = com.ruttilat.studio.data.OwnSounds.from(application)
    init { viewModelScope.launch { try { ownSounds.all() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { } } }
    /** How much of a recording has come, in hundredths. Below zero nobody knows how long it is. */
    var bringingSound by mutableStateOf<Int?>(null); private set
    private suspend fun bringSound(track: ListeningTrack): com.ruttilat.studio.data.OwnSound {
        val meter = com.ruttilat.studio.data.DownloadTransfer()
        bringingSound = -1
        val watching = viewModelScope.launch { meter.progress.collect { bringingSound = it.activePercent ?: -1 } }
        return try { withContext(meter) { ownSounds.ofRecording(track, studioRecitationSources, com.ruttilat.studio.ui.listening.ListeningDownloadStore(getApplication())) } } finally { watching.cancel(); bringingSound = null }
    }
    /** Brings a recording from an address or from the files of the device. */
    internal suspend fun bringSound(address: com.ruttilat.studio.data.SoundAddress.File): com.ruttilat.studio.data.OwnSound { bringingSound = -1; return try { ownSounds.fromAddress(address) { bringingSound = it } } finally { bringingSound = null } }
    internal suspend fun bringSound(file: Uri): com.ruttilat.studio.data.OwnSound { bringingSound = -1; return try { ownSounds.fromFile(file) } finally { bringingSound = null } }
    /** A new video of the sound alone. Its verses can be timed later, and then they are written over it. */
    internal fun createSoundProject(track: ListeningTrack, project: StudioProject) {
        if (projectOpening) return
        projectOpening = true; projectOpenError = null
        projectOpenJob = viewModelScope.launch {
            val sound = try { bringSound(track) } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { projectOpenError = error.told() ?: say(R.string.recording_not_brought); null } finally { projectOpening = false }
            if (sound != null) openProject(project.over(sound))
        }
    }
    /** The open video goes on with the sound of this recording alone. */
    internal fun useSoundAlone(track: ListeningTrack, onDone: () -> Unit = {}) {
        val p = editor ?: return
        if (televisionActive) return
        changingReader?.cancel()
        changingReader = viewModelScope.launch {
            try {
                val sound = bringSound(track)
                val now = editor?.takeIf { it.id == p.id } ?: return@launch
                stopPlayback(); timingJob?.cancel(); timingJob = null
                updateProject(now.over(sound)); loadExactTiming(); onDone()
            } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { message = error.told() ?: say(R.string.recording_not_brought) }
        }
    }
    fun stopChangingReader() { changingReader?.cancel() }
    private fun StudioProject.over(sound: com.ruttilat.studio.data.OwnSound): StudioProject = withoutSource().copy(sound = com.ruttilat.studio.data.ProjectSound(sound.id, sound.title, sound.lengthMs),
        studioReciter = StudioReciter(com.ruttilat.studio.data.OwnSounds.SOURCE, sound.id, sound.reader.ifBlank { sound.title }), reciterDisplayName = sound.reader, includeRecitation = true, includeBasmalah = false, requireWordTiming = false,
        handTiming = emptyMap(), meaningTiming = emptyMap())
    private fun StudioProject.withoutSource(): StudioProject = copy(sourceWords = emptyList(), sourceAudioPages = emptyList(), sourceAudioManifestKey = null, sourceAudioComplete = false, frames = emptyList(), sourceLayoutFrames = emptyList(),
        audioUri = null, timingAudioUri = null, timingOffsetMs = 0, timingSource = "manual", usesQuaTiming = false)
    private fun StudioProject.heard(): StudioProject = sound?.let { own ->
        val file = ownSounds.file(own.id) ?: throw com.ruttilat.studio.data.ToldIOException(say(R.string.saved_recording_no_longer_device))
        val page = com.ruttilat.studio.data.SourceAudioPage(own.id.padEnd(64, '0'), Uri.fromFile(file).toString(), 0, own.untilMs - own.fromMs, fromMs = own.fromMs)
        copy(sourceAudioPages = listOf(page), sourceAudioManifestKey = page.key, sourceAudioComplete = true, timingAudioUri = page.uri, timingOffsetMs = 0, timingSource = "quran-api", frames = emptyList(), sourceWords = emptyList())
    } ?: this
    /** The part of the recording that is heard. */
    fun trimSound(fromMs: Long, untilMs: Long) = edit { p ->
        val own = p.sound?.copy(fromMs = fromMs.coerceAtLeast(0), untilMs = untilMs.coerceAtMost(p.sound.lengthMs))?.takeIf { it.valid } ?: return@edit p
        try { p.copy(sound = own).heard() } catch (_: com.ruttilat.studio.data.ToldIOException) { p }
    }
    private var changingVerses: Job? = null
    var changesVerses by mutableStateOf(false); private set
    var changeVersesError by mutableStateOf<String?>(null)
    /** Other verses for the open video, or another surah. The reciter stays where their recording holds them with times. */
    internal fun changeVerses(surah: Int, range: IntRange, basmalah: Boolean, onDone: () -> Unit) {
        val p = editor ?: return
        if (televisionActive || changesVerses) return
        changesVerses = true; changeVersesError = null
        changingVerses = viewModelScope.launch {
            try {
                val repo = checkNotNull(repository).of(p.riwayah)
                val same = surah == p.surahId
                fun kept(ayah: Int) = same && (ayah == 0 || ayah in range)
                val next = p.withoutSource().copy(surahId = surah, startAyah = range.first, endAyah = range.last, includeBasmalah = basmalah,
                    title = if (p.title == say(R.string.scene, surahOf(p))) say(R.string.scene, com.ruttilat.studio.data.mushaf.MushafStructure.surahName(surah)) else p.title,
                    verseStyles = p.verseStyles.filterKeys(::kept), verseEffects = p.verseEffects.filterKeys(::kept), handTiming = p.handTiming.filterKeys(::kept), meaningTiming = p.meaningTiming.filterKeys(::kept), verseAnnotations = emptyMap())
                if (p.sound == null) {
                    val level = studioTiming(p.reciterId.takeIf { p.studioReciter == null }, p.studioReciter, next.requiredStudioRanges(), p.riwayah)
                    if (level == null) { changeVersesError = say(R.string.reciter_without_these_verses); return@launch }
                    repo.ensureChapter(surah); if (next.opensWithBasmalah) repo.ensureBasmalah()
                }
                if (editor?.id != p.id) return@launch
                stopPlayback(); timingJob?.cancel(); timingJob = null; cancelAnnotationLoad(); selectedAyahOverride = null
                updateProject(next); previewIndex = 0; timelineMs = 0
                loadExactTiming(); onDone()
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { changeVersesError = error.told() ?: say(R.string.reciters_timing_could_not_checked_range) }
            finally { changesVerses = false }
        }
    }
    fun stopChangingVerses() { changingVerses?.cancel(); changeVersesError = null }
    private var projectOpenJob: Job? = null
    var offlinePackages by mutableStateOf<List<OfflinePackage>>(emptyList()); private set
    var offlineBusy by mutableStateOf(false); private set
    var offlineDeleting by mutableStateOf(false); private set
    internal var offlineTransfer by mutableStateOf<DownloadTransfer?>(null); private set
    var offlineSingleBody by mutableStateOf(false); private set
    var offlineProgress by mutableStateOf<Float?>(null); private set
    var offlineStatus by mutableStateOf<String?>(null); private set
    var offlineError by mutableStateOf<String?>(null); private set
    private var offlineJob: Job? = null
    private suspend fun readOfflinePackages() = QuranOfflineStore(getApplication()).packages().filter { it.kind in setOf("text", "timing", "audio", "translation") }

    private var offlineRefresh: Job? = null
    fun refreshOfflinePackages() {
        if (offlineBusy || offlineDeleting) return
        offlineRefresh?.cancel()
        offlineRefresh = viewModelScope.launch { offlinePackages = readOfflinePackages() }
    }
    fun clearOfflineResult() {
        if (offlineBusy || offlineDeleting) return
        offlineProgress = null
        offlineTransfer = null
        offlineStatus = null
        offlineError = null
    }
    fun downloadOffline(surahId: Int, reciterId: Int, includeText: Boolean, includeTiming: Boolean, includeAudio: Boolean, translationId: Int?, includeBasmalah: Boolean = false) {
        if (offlineBusy || offlineDeleting) return
        val repo = repository ?: return
        offlineRefresh?.cancel()
        offlineBusy=true; offlineProgress=null; offlineError=null; offlineStatus=say(R.string.preparing_download)
        val withPrefix = includeBasmalah && surahId !in setOf(1, 9)
        offlineSingleBody = !withPrefix && !includeTiming && !includeAudio && (includeText xor (translationId != null))
        val transfer = DownloadTransfer()
        offlineTransfer = transfer
        ActiveTransfers.set("studio", Transfer(say(R.string.surah_data_studio), 0, 1) { cancelOfflineDownload() })
        offlineJob=viewModelScope.launch(transfer) {
            try {
                val downloader=QuranOfflineDownloader(getApplication())
                val name = studioReciters.firstOrNull { it.id == reciterId }?.presentation()?.name
                downloader.download(repo,surahId,reciterId,includeText,includeTiming,includeAudio,translationId, finalBatch = !withPrefix, reciterName = name) { fraction,status ->
                    withContext(Dispatchers.Main.immediate) { offlineProgress=fraction?.let { if(withPrefix) it/2 else it }; offlineStatus=status }
                }
                if(withPrefix) downloader.download(repo,1,reciterId,includeText,includeTiming,includeAudio,translationId, reciterName = name) { fraction,status ->
                    withContext(Dispatchers.Main.immediate) { offlineProgress=fraction?.let { .5f+it/2 }; offlineStatus=say(R.string.basmalah_status, status) }
                }
                transfer.complete()
                offlineStatus=say(R.string.chosen_parts_downloaded); offlineProgress=1f
                Notices.tell(say(R.string.surah_downloaded_for_studio, repo.surahs.first { it.id == surahId }.name))
            } catch (cancel: CancellationException) { offlineStatus=say(R.string.download_cancelled_finished_parts_kept); throw cancel }
            catch (error: Exception) { offlineError=error.told() ?: say(R.string.download_did_not_finish_try_again); offlineStatus=null }
            finally { withContext(NonCancellable) { offlinePackages=readOfflinePackages(); offlineBusy=false; ActiveTransfers.set("studio", null) } }
        }
    }
    fun cancelOfflineDownload() { offlineJob?.cancel() }

    var removingDeviceFiles by mutableStateOf(false); private set
    /** Deletes what a group holds on the device, whoever put it there. Its playlist, project or cycle stays. */
    internal fun deleteHeardVerses() {
        viewModelScope.launch {
            try {
                keptText.setAside(getApplication())?.let { text -> Notices.offer(say(R.string.heard_verses_deleted), undo = { keptText.putBack(text) }, forget = { withContext(Dispatchers.IO) { text.forget() } }) }
            } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { message = error.told() ?: say(R.string.download_could_not_deleted) }
        }
    }

    /** A recording a person brought. One that a video is made of stays with that video. */
    internal fun deleteBrought(id: String) {
        viewModelScope.launch {
            try {
                if (listening.playback.track?.id?.readerId == id) listening.stopPlayback()
                ownSounds.remove(id, projects.mapNotNullTo(hashSetOf()) { it.sound?.id })?.let { sound -> Notices.offer(say(R.string.files_deleted), undo = { sound.takeBack() }, forget = { sound.forget() }) }
            } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { message = error.told() ?: say(R.string.some_files_could_not_deleted_try) }
        }
    }

    internal fun removeDeviceRecordings(group: DeviceRecordingList, library: DeviceRecordingLibrary, tracks: Set<ListeningTrackId>? = null) {
        if (removingDeviceFiles) return
        val chosen = group.items.map { it.track.id }.filter { tracks == null || it in tracks }.ifEmpty { return }
        val id = group.key.substringAfter(':')
        if (listening.playback.track?.id in chosen) listening.stopPlayback()
        when {
            group.origin == DeviceRecordingOrigin.PLAYER -> listening.removeDownloads(id, tracks)
            group.origin == DeviceRecordingOrigin.CHAPTER_PACK -> deleteOfflinePackages(offlinePackages.filter { item -> item.kind == "audio" &&
                chosen.any { it.readerId == item.reciterId?.toString() && it.chapterId == item.surahId?.toString() } }.map { it.id })
            group.key.startsWith("cycle:") -> {
                if (televisionActive && televisionState.downloadedCycleId == id) stopTelevision()
                if (tracks == null) televisionLibrary?.removeDownload(id)
                else televisionLibrary?.removeDownloads(id, chosen.mapNotNullTo(hashSetOf()) { it.chapterId.toIntOrNull() })
            }
            else -> {
                val studio = group.origin == DeviceRecordingOrigin.STUDIO
                // Two projects over the same verses share one file.
                val shared = library.lists.filter { it.key != group.key && it.origin == group.origin }.flatMapTo(hashSetOf()) { list -> list.pages.map { it.key } }
                val keys = group.pages.filter { page -> chosen.any { it.chapterId == page.chapter.toString() && (it.ayahs == null || page.range.first <= it.ayahs.last && page.range.last >= it.ayahs.first) } }
                    .mapTo(hashSetOf()) { it.key } - shared
                removingDeviceFiles = true
                viewModelScope.launch {
                    try {
                        val audio = QuranPageAudioRepository(getApplication())
                        audio.releaseAside(keys, if (studio) AudioPageOwnership.Project else AudioPageOwnership.Pinned)?.let { sound ->
                            Notices.offer(say(R.string.files_deleted), undo = { audio.takeBack(sound) }, forget = { sound.forget() })
                        }
                    }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { message = say(R.string.some_files_could_not_deleted_try) }
                    finally { removingDeviceFiles = false }
                }
            }
        }
    }
    fun deleteOfflinePackages(ids: List<String>) {
        if (offlineBusy || offlineDeleting || ids.isEmpty()) return
        offlineRefresh?.cancel()
        offlineProgress = null
        offlineDeleting = true
        offlineError = null
        offlineStatus = null
        offlineTransfer = null
        viewModelScope.launch {
            try {
                val store = QuranOfflineStore(getApplication())
                val aside = store.setAside(ids)
                if (aside != null) Notices.offer(if (ids.size == 1) say(R.string.download_deleted_from_device) else say(R.string.downloads_surah_deleted_from_device),
                    undo = { store.putBack(aside); offlinePackages = readOfflinePackages() }, forget = { withContext(Dispatchers.IO) { aside.forget() } })
            }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { offlineError=e.told() ?: say(R.string.download_could_not_deleted) }
            finally { withContext(NonCancellable) { offlinePackages=readOfflinePackages(); offlineDeleting=false } }
        }
    }
    var projects by mutableStateOf(preferences.projects()); private set
    /** How many projects this version keeps without being able to open them. */
    val unreadProjects: Int = preferences.unreadProjects().size
    fun refreshProjects() {viewModelScope.launch {projects=withContext(Dispatchers.IO){preferences.projects().filterNot {preferences.isProjectDeleted(it.id)}}}}
    var editor by mutableStateOf<StudioProject?>(null); private set
    var previewIndex by mutableIntStateOf(0)
    var previewPlaying by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    private val shownExport = mutableStateOf<Int?>(null)
    /** A film being written goes on when the app leaves the screen, so its progress is also shown outside it. */
    var exportProgress: Int?
        get() = shownExport.value
        private set(value) { shownExport.value = value; ActiveTransfers.set("film", value?.let { Transfer(say(if (soundExport == null) R.string.video_export else R.string.sound_and_timing), it, 100, null) }) }
    /** What is being made, or was made last, when it is the sound with its times and not a film. */
    internal var soundExport by mutableStateOf<SoundExport?>(null); private set
    var soundExported by mutableStateOf(false)
    internal var handedOver by mutableStateOf<HandedOver?>(null); private set
    var exportedUri by mutableStateOf<Uri?>(null)
    /** A picture of one moment is made the way a film is, and told in its own words. */
    var exportsPicture by mutableStateOf(false); private set
    private var exportPlace: Uri? = null
    var exportError by mutableStateOf<String?>(null)
    var exportJob: Job? = null; private set
    private val history = ArrayDeque<StudioProject>()
    var canUndo by mutableStateOf(false); private set
    var timelineMs by mutableLongStateOf(0L)
    var timingLoading by mutableStateOf(false); private set
    var timingError by mutableStateOf<String?>(null)
    private var timingJob: Job? = null
    private var audioCleanupJob: Job? = null
    private val connectivity = application.getSystemService(ConnectivityManager::class.java)
    var online by mutableStateOf(hasInternet()); private set
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = refreshConnection()
        override fun onLost(network: Network) = refreshConnection()
    }
    private var startupJob: Job? = null
    var studioReciters by mutableStateOf<List<QuranChapterReciter>>(emptyList()); private set
    internal val studioRecitationSources by lazy { StudioSourceAudioResolver(getApplication()) }
    private val publisherAssets by lazy { PublicAssetCache.from(getApplication()) }
    internal var studioCatalogWindow by mutableLongStateOf(-1L); private set
    internal val studioWordTimings by lazy { StudioWordTimingVerifier(studioRecitationSources) }
    private var changingReader: Job? = null
    /** How closely the verses can follow this recording over the ranges, or null when it cannot serve this narration. */
    internal suspend fun studioTiming(id: Int?, edition: StudioReciter?, ranges: Map<Int, IntRange>, riwayah: Riwayah = Riwayah.HAFS): ReaderTiming? =
        studioCheck(id, edition, ranges, riwayah)?.timing
    /** The same with how long the verses last. */
    internal suspend fun studioCheck(id: Int?, edition: StudioReciter?, ranges: Map<Int, IntRange>, riwayah: Riwayah = Riwayah.HAFS): StudioCheck? {
        val quran = repository?.of(riwayah) ?: return null
        val native = if (edition == null && id != null) studioReciters.firstOrNull { it.id == id }
            ?: catalogAudio.publishedChapterReciters().firstOrNull { it.id == id } else null
        return studioWordTimings.check(native, edition, ranges, quran)
    }
    private val catalogAudio by lazy { QuranAudioRepository(getApplication()) }
    var recitersLoading by mutableStateOf(false); private set
    var recitersError by mutableStateOf<String?>(null); private set
    var translationResources by mutableStateOf<List<QuranTranslationResource>>(emptyList()); private set
    private var translationCatalogLoading by mutableStateOf(false)
    private var translationTextLoading by mutableStateOf(false)
    private var translationCatalogError by mutableStateOf<String?>(null)
    private var translationTextError by mutableStateOf<String?>(null)
    val translationsLoading: Boolean get() = translationCatalogLoading || translationTextLoading
    val translationError: String? get() = translationTextError ?: translationCatalogError
    private var translationGeneration = 0
    private var translationJob: Job? = null
    private val ayahAtPlayhead by derivedStateOf {
        editor?.frames?.getOrNull(previewIndex)?.words?.let { words -> words.lastOrNull { it.startMs <= timelineMs } ?: words.firstOrNull() }?.ayahNumber ?: 0
    }
    val selectedEffectAyah: Int get() = selectedAyahOverride ?: ayahAtPlayhead
    private var spokenLanguage = InterfaceText.language
    /** Lists named by their publishers in the language of before are asked for again. */
    fun interfaceSpoken() {
        if (spokenLanguage == InterfaceText.language) return
        spokenLanguage = InterfaceText.language
        translationResources = emptyList()
    }
    fun loadTranslationResources() {
        if (translationCatalogLoading) return
        translationCatalogLoading = true; translationCatalogError = null
        viewModelScope.launch {
            try { translationResources = QuranTranslationRepository(getApplication()).resources() }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { translationCatalogError = e.told() ?: say(R.string.list_translations_could_not_loaded_try) }
            finally { translationCatalogLoading = false }
        }
    }
    private fun cancelAnnotationLoad() {
        translationGeneration++
        translationJob?.cancel(); translationJob=null
        translationTextLoading=false; fontLoading=false
        translationTextError=null; fontError=null
    }
    fun reloadProjectAnnotations() {
        cancelAnnotationLoad(); val generation=translationGeneration
        translationTextLoading=true; translationTextError=null; fontLoading=true; fontError=null
        translationJob=viewModelScope.launch {
            try { prepareTranslation(generation) }
            catch(cancel:CancellationException) { throw cancel }
            catch(error:Exception) { if(generation==translationGeneration) { translationTextError=error.told() ?: say(R.string.translation_could_not_prepared_try_again);fontError=translationTextError } }
            finally { if(generation==translationGeneration) { translationTextLoading=false;fontLoading=false } }
        }
    }
    private suspend fun prepareTranslation(generation:Int=translationGeneration) {
        val p=editor ?: return; val repo=repository?.of(p.riwayah) ?: return
        val readyAyahs=p.frames.flatMap { it.words }.map { it.ayahNumber }.filter { it>0 }.distinct()
        if(readyAyahs.isEmpty())return
        val preparedScope=if(!p.sourceAudioComplete)p.copy(startAyah=readyAyahs.min(),endAyah=readyAyahs.max()) else p
        val info=annotationLoader(getApplication(),preparedScope,repo)
        if(generation!=translationGeneration || editor?.id!=p.id)return
        val latest=editor ?: return
        if(!annotationSourcesMatch(p,latest))return
        updateProject(latest.copy(verseAnnotations=latest.verseAnnotations+info),recordHistory=false)
    }
    private fun annotationSourcesMatch(first:StudioProject,second:StudioProject):Boolean {
        if(first.surahId!=second.surahId || first.startAyah!=second.startAyah || first.endAyah!=second.endAyah || first.includeBasmalah!=second.includeBasmalah)return false
        val ayahs=(first.startAyah..first.endAyah).toList()+if(first.opensWithBasmalah)listOf(0) else emptyList()
        return ayahs.all { ayah ->
            val a=first.styleForAyah(ayah); val b=second.styleForAyah(ayah)
            a.fontId==b.fontId && a.translationEnabled==b.translationEnabled &&
                a.translationResourceId==b.translationResourceId && a.translationMode==b.translationMode
        }
    }

    init {
        viewModelScope.launch {
            snapshotFlow { televisionRecording to listening.playback }.collect { (recording, audio) ->
                if (recording) {
                    previewPlaying = audio.phase == ListeningPhase.PLAYING
                    playbackBuffering = audio.phase == ListeningPhase.LOADING
                    if (audio.canReadVerseTiming) listening.loadVersePositions()
                    if (audio.phase == ListeningPhase.ENDED) nextTelevisionTrack()
                }
            }
        }
        viewModelScope.launch {
            playback.state.collect { state ->
                // Preparation can finish after ON_STOP; only a recitation held by the media service may start then.
                if (state.playing && !appInForeground && (!televisionActive || !TelevisionPlaybackService.isAttached(playback))) {
                    playback.pause()
                    return@collect
                }
                if (televisionRecording) return@collect
                previewPlaying = state.playing
                playbackError = state.error
                playbackBuffering = state.buffering
                syncPlaybackPosition(state.positionMs)
                if (televisionPlaceId != null && state.playing && televisionState.let { it.active && !it.preparing } && state.positionMs / 1_000 != televisionSecond) {
                    televisionSecond = state.positionMs / 1_000
                    television?.place()?.let { place -> keepTelevisionPlace(place.takeUnless { it.item == 0 && it.ref.ayah == 1 }) }
                }
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 24) connectivity.registerDefaultNetworkCallback(networkCallback)
        else connectivity.registerNetworkCallback(android.net.NetworkRequest.Builder()
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), networkCallback)
        if (cleanedOldAudio.compareAndSet(false, true)) audioCleanupJob = viewModelScope.launch { QuranTimingRepository.clearTemporaryAudio(getApplication()) }
        loadQuran(); refreshOfflinePackages()
    }
    private fun hasInternet(): Boolean = connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.let {
        it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    } == true
    fun refreshConnection() {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            val returned = !online && hasInternet()
            online = hasInternet()
            // What failed while there was no network is asked again as soon as there is one.
            if (returned) {
                getApplication<com.ruttilat.studio.RuttilatApplication>().listening.connectionReturned()
                if (startupError != null) loadQuran()
            }
            // Downloaded source packages and prepared local media continue working without a network.
        }
    }
    fun loadReciters() {
        if (recitersLoading) return
        publisherAssets.refreshPublishers()
        requestReciterCatalog()
    }

    private fun requestReciterCatalog() {
        if (recitersLoading) return
        studioCatalogWindow = publisherAssets.publisherWindow()
        recitersLoading = true; recitersError = null
        viewModelScope.launch {
            try {
                try {
                    val readers = catalogAudio.chapterReciters()
                    if (readers != studioReciters) DeviceRecordingChanges.changed()
                    studioReciters = readers
                }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) {
                    if (publisherAssets.isOnline()) studioReciters = emptyList()
                    recitersError = say(R.string.studio_reciters_could_not_loaded_try)
                }
            } finally { recitersLoading = false }
        }
    }
    fun ensureStudioReciters() {
        if (studioCatalogWindow != publisherAssets.publisherWindow() || studioReciters.isEmpty() && recitersError == null) requestReciterCatalog()
    }
    fun selectStudioReciter(id: Int?, reciter: StudioReciter? = null) {
        val p = editor ?: return
        changingReader?.cancel()
        if (reciter == null && (id == null || televisionActive && studioReciters.none { it.id == id })) return
        if (p.studioReciter == reciter && (reciter != null || p.reciterId == id)) return
        if (!televisionActive) {
            changingReader = viewModelScope.launch {
                try {
                    val level = studioTiming(id, reciter, p.requiredStudioRanges(), p.riwayah)
                    if (level == null) { message = missingStudioTiming; return@launch }
                    val current = editor ?: return@launch
                    if (current.id == p.id && !televisionActive && current.requiredStudioRanges() == p.requiredStudioRanges())
                        applyStudioReciter(current, id, reciter, level == ReaderTiming.WORD)
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { message = say(R.string.timing_edition_could_not_checked_try) }
            }
        } else {
            val active = televisionState.configuration ?: return
            changingReader = viewModelScope.launch {
                try {
                    val recorded = televisionRecordingChapters(id, reciter, active.startChapter, active.endChapter)
                    val current = editor ?: return@launch
                    if (!televisionActive || televisionState.configuration != active) return@launch
                    if (recorded == null) applyStudioReciter(current, id, reciter, false)
                    else {
                        val queue = active.copy(reciterId = id ?: 0, studioReciter = reciter, recordedChapters = recorded)
                        val name = reciter?.name ?: readerLabel(queue.reciterId)
                        val tracks = recordingCycleTracks(queue, name)
                        val index = tracks.indexOfFirst { track ->
                            val chapter = track.id.chapterId.toInt()
                            if (queue.reverse) chapter <= current.surahId else chapter >= current.surahId
                        }
                        startTelevisionPlaylist(name, tracks, index.coerceAtLeast(0), queue.repeat, televisionPlaceId)
                    }
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { message = error.told() ?: say(R.string.timing_edition_could_not_checked_try) }
            }
        }
    }
    private fun applyStudioReciter(p: StudioProject, id: Int?, reciter: StudioReciter?, wordByWord: Boolean) {
        stopPlayback(); timingJob?.cancel(); timingJob = null; timingLoading = false; timingError = null
        updateProject(p.copy(reciterId = id ?: 7, studioReciter = reciter, audioUri = null, includeRecitation = true, sound = null, handTiming = emptyMap(), meaningTiming = p.meaningForAnotherRecording(), sourceWords = emptyList(),
            requireWordTiming = wordByWord,
            reciterDisplayName = reciter?.name ?: readerLabel(id ?: 7), sourceAudioPages = emptyList(),
            sourceAudioManifestKey = null, sourceAudioComplete = false, frames = emptyList(),
            sourceLayoutFrames = p.sourceLayoutFrames.ifEmpty { p.frames }, timingAudioUri = null, timingOffsetMs = 0,
            timingSource = "manual", usesQuaTiming = false))
        if (televisionActive) { television?.retry(); return }
        loadExactTiming()
    }
    fun setIncludeBasmalah(include: Boolean) {
        val p = editor ?: return
        if (televisionActive || p.includeBasmalah == include) return
        stopPlayback(); timingJob?.cancel(); timingJob = null; timingLoading = false
        updateProject(p.copy(includeBasmalah = include, sourceWords = emptyList(),
            sourceAudioPages = emptyList(), sourceAudioManifestKey = null, sourceAudioComplete = false,
            timingAudioUri = null, timingOffsetMs = 0, timingSource = "manual", usesQuaTiming = false,
            frames = if (include) p.frames else p.frames.mapNotNull { f ->
                val words = f.words.filter { it.ayahNumber > 0 }
                words.takeIf { it.isNotEmpty() }?.let { f.copy(words = it, startMs = it.first().startMs, endMs = it.maxOf { word -> word.endMs }) }
            }))
        loadExactTiming()
        reloadProjectAnnotations()
    }
    fun loadQuran() {
        if (startupJob?.isActive == true) return
        startupError = null; startupLoaded = 0
        startupJob = viewModelScope.launch {
            try {
                val repo = QuranRepository(getApplication())
                startupTotal = 1
                repo.initializeChapters()
                startupLoaded = 1
                repository = repo
                if(televisionLibrary==null) {
                    val library=TelevisionLibraryController(getApplication(),viewModelScope,repo)
                    televisionLibrary=library
                    viewModelScope.launch { library.state.collect { televisionLibraryState=it } }
                }
                if (television == null) {
                    val session = TelevisionSessionController(getApplication(), viewModelScope, repo, playback)
                    television = session
                    viewModelScope.launch {
                        session.state.collect { state ->
                            televisionState = state
                            if (state.active && televisionPlaylist.isNotEmpty()) televisionPlaylistIndex = state.target?.item ?: state.item
                            if (state.finished && nextTelevisionStep == null) keepTelevisionPlace(null)
                            if (state.finished && televisionPlaylist.isNotEmpty()) { nextTelevisionTrack(); return@collect }
                            syncTelevisionService()
                            val project = state.currentProject
                            if (state.active && project != null && editor != project) {
                                val newPage=editor?.id!=project.id
                                cancelAnnotationLoad(); timingJob?.cancel(); timingLoading = false; timingError = null
                                if(newPage) { history.clear();redoHistory.clear();canUndo=false;canRedo=false;selectedAyahOverride=null }
                                editor=project.copy(reciterDisplayName=readerLabel(project))
                                syncPlaybackPosition(playback.state.value.positionMs)
                            }
                        }
                    }
                }
            }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { startupError = error.told() ?: say(R.string.list_surahs_could_not_loaded_connect) }
        }
    }
    private fun readerLabel(id:Int):String=studioReciters.firstOrNull { it.id==id }?.presentation()?.name.orEmpty()
    /** The name kept with the project serves while the catalogue is out of reach. */
    private fun readerLabel(project: StudioProject): String = project.studioReciter?.name ?: readerLabel(project.reciterId).ifBlank { project.reciterDisplayName }
    fun createProject(project: StudioProject) {
        if (projectOpening) return
        projectOpening = true
        projectOpenError = null
        projectOpenJob = viewModelScope.launch {
            val level = try {
                studioTiming(project.reciterId.takeIf { project.studioReciter == null }, project.studioReciter, project.requiredStudioRanges(), project.riwayah)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { projectOpenError = say(R.string.timing_project_could_not_checked_try); return@launch }
            finally { projectOpening = false }
            if (level == null) { projectOpenError = missingStudioTiming; return@launch }
            openProject(project.copy(requireWordTiming = level == ReaderTiming.WORD))
        }
    }
    /** Everything the person kept for themself, whichever section shows it. */
    internal val ownContent = com.ruttilat.studio.data.OwnContent.from(application)
    init { viewModelScope.launch { try { ownContent.all() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { } } }
    var keepingOwn by mutableStateOf(false); private set
    var keepOwnError by mutableStateOf<String?>(null); private set
    /** Keeps the sound of the open project with its times as they are now. */
    internal fun keepOwn(title: String, places: Set<OwnPlace>, replaces: OwnRecitation?, onKept: () -> Unit) {
        val project = editor ?: return
        if (keepingOwn || televisionActive) return
        keepingOwn = true; keepOwnError = null
        viewModelScope.launch {
            try {
                // The list of reciters may not have come yet. A recitation is not kept under a name that is not its reciter's.
                val reader = readerLabel(project).ifBlank { try { catalogAudio.publishedChapterReciters().firstOrNull { it.id == project.reciterId }?.presentation()?.name.orEmpty() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { "" } }
                val item = ownContent.keep(project, title, places, reader.ifBlank { say(R.string.reciter_numbered, com.ruttilat.studio.data.numeral(project.reciterId)) }, recitationSource(project), replaces)
                Notices.tell(say(R.string.own_content_kept, item.title))
                onKept()
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { keepOwnError = error.told() ?: say(R.string.device_save_failed) }
            finally { keepingOwn = false }
        }
    }
    internal fun renameOwn(id: String, title: String) = changeOwn { ownContent.change(id, title = title) }
    internal fun placeOwn(id: String, places: Set<OwnPlace>) = changeOwn { ownContent.change(id, places = places) }
    private fun changeOwn(change: suspend () -> Unit) {
        viewModelScope.launch { try { change() } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { message = error.told() ?: say(R.string.device_save_failed) } }
    }
    /** It leaves every section with its sound. Projects made from it have their own. */
    internal fun deleteOwn(id: String) = changeOwn {
        if (listening.playback.track?.id?.let { it.sourceId == com.ruttilat.studio.data.OwnContent.SOURCE && it.readerId.substringBefore('-') == id } == true) listening.stopPlayback()
        ownContent.remove(id)?.let { gone -> Notices.offer(say(R.string.own_content_deleted_named, gone.item.title), undo = { gone.takeBack() }, forget = { gone.forget() }) }
    }
    /** Its times were checked when it was kept, so the project opens without asking anyone. */
    internal fun createProject(item: OwnRecitation, asked: StudioProject? = null) { projectOpenError = null; openProject(item.draft(defaultSettings, asked)) }
    /** Recordings whose verses are timed by hand, from any source and by any reciter. */
    internal val timer = com.ruttilat.studio.ui.studio.VerseTimer(application, viewModelScope, ownContent) { studioRecitationSources }
    internal val timingWorks = com.ruttilat.studio.data.TimingWorks.from(application)
    init { viewModelScope.launch { try { timingWorks.all() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { } } }
    /** Begins to time these verses on a recording that has no times. [project] is the video that waits for them. */
    internal fun timeVerses(track: ListeningTrack, surah: Int, range: IntRange, riwayah: Riwayah, project: StudioProject?) {
        stopPlayback(); if (televisionActive) stopTelevision()
        listening.pausePlayback()
        timer.open(com.ruttilat.studio.data.TimingWork.begin(track, surah, range, riwayah, project, System.currentTimeMillis()))
    }
    /** What was timed goes where it was timed for: into the video that is open, into a new one, or among the person's own recitations. */
    internal fun timedByHand(item: OwnRecitation, work: com.ruttilat.studio.data.TimingWork) {
        val open = editor
        val asked = work.project
        when {
            asked != null && open != null && open.id == asked.id -> selectStudioReciter(null, StudioReciter(com.ruttilat.studio.data.OwnContent.SOURCE, item.editionId, item.reader))
            asked != null -> createProject(item, asked)
            else -> Notices.tell(say(R.string.own_content_kept, item.title))
        }
    }
    /** The verses of a recitation of the person's own are opened again, to move the places that are not right. */
    internal fun timeAnew(item: OwnRecitation) { stopPlayback(); listening.pausePlayback(); timer.timeAnew(item) }
    internal fun continueTiming(work: com.ruttilat.studio.data.TimingWork) { stopPlayback(); listening.pausePlayback(); timer.open(work) }
    internal fun deleteTiming(id: String) = changeOwn {
        timingWorks.remove(id)?.let { gone -> Notices.offer(say(R.string.timing_work_deleted), undo = { gone.takeBack() }, forget = { gone.forget() }) }
    }
    fun openProject(project: StudioProject) {
        if(project.sourceMode==ProjectSourceMode.MANUAL) {projectOpenError=say(R.string.version_cannot_open_projects_with_manual);return}
        if (projectOpening) return
        if (televisionActive) stopTelevision()
        if (project.sound != null) { hydrateProject(project); return }
        val repo=repository?.of(project.riwayah) ?: return
        ensureStudioReciters()
        val ready=runCatching { repo.verses(project.surahId); if(project.opensWithBasmalah) repo.basmalah() }.isSuccess
        // Old manual-audio projects migrate to the selected Quran.com recitation.
        val sourceProject=project.copy(audioUri=null, timingAudioUri=project.timingAudioUri.takeIf { project.audioUri==null })
        if(ready) { hydrateProject(sourceProject); return }
        projectOpening=true; projectOpenError=null
        projectOpenJob=viewModelScope.launch {
            try {
                repo.ensureChapter(project.surahId)
                if(project.opensWithBasmalah) repo.ensureBasmalah()
                hydrateProject(sourceProject)
            } catch(cancel: CancellationException) { throw cancel }
            catch(error: Exception) { projectOpenError=error.told() ?: say(R.string.connect_internet_open_project_first_time) }
            finally { projectOpening=false }
        }
    }
    private fun hydrateProject(project: StudioProject) {
        toolStart=null
        if(project.includeRecitation && project.sourceMode==ProjectSourceMode.QURAN_COM) {
            cancelAnnotationLoad();stopPlayback();timingJob?.cancel()
            history.clear();redoHistory.clear();canUndo=false;canRedo=false;selectedAyahOverride=null
            editor=project.copy(frames=emptyList(),sourceLayoutFrames=project.sourceLayoutFrames.ifEmpty { project.frames },
                sourceWords=emptyList(),sourceAudioPages=emptyList(),sourceAudioComplete=false,timingAudioUri=null,timingOffsetMs=0,
                timingSource="manual",usesQuaTiming=false,
                heldAudio=project.audioKeys(),reciterDisplayName=readerLabel(project))
            previewIndex=0;timelineMs=0;playback.setProject(editor)
            // A new project is kept at once. A saved one stays as it was until its recording has been found or prepared.
            if(projects.none { it.id==project.id })saveCurrent()
            loadExactTiming();return
        }
        cancelAnnotationLoad()
        stopAudio(); history.clear(); redoHistory.clear(); canUndo = false; canRedo = false
        timingJob?.cancel(); timingLoading = false; timingError = null
        val repo = repository?.of(project.riwayah)
        val verses = repo?.verses(project.surahId)?.filter { it.number in project.startAyah..project.endAyah }.orEmpty()
        // Reconcile saved text with the current Quran.com source rather than retaining an old publisher's text.
        val canonical = verses.flatMap { verse -> verse.publisherTokens().mapIndexed { i, text -> Triple(verse.number, i + 1, text) } }
        val actual = project.frames.flatMap { it.words }.filter { it.ayahNumber != 0 }
        val canonicalByKey = canonical.associate { (a, w, text) -> (a to w) to text }
        val actualKeys=actual.map { it.ayahNumber to it.wordIndex }
        val sameWords = actualKeys.toSet()==canonicalByKey.keys && actual.all { it.surahId==project.surahId } &&
            actual.zipWithNext().all { (a,b) -> a.startMs<=b.startMs }
        val verseWordCounts = canonical.groupingBy { it.first }.eachCount()
        val basmalah = if(project.opensWithBasmalah) repo?.basmalah()?.publisherTokens().orEmpty() else emptyList()
        val sourceFrames = if (sameWords) project.frames.map { f -> f.copy(words = f.words.map { word -> word.copy(
            text = if (word.ayahNumber == 0) basmalah.getOrNull(word.wordIndex - 1) ?: "" else canonicalByKey.getValue(word.ayahNumber to word.wordIndex),
            isVerseEnd = word.ayahNumber > 0 && word.wordIndex == verseWordCounts[word.ayahNumber],
        ) }) } else emptyList()
        val timingFileExists = project.timingAudioUri?.let { uri -> !uri.startsWith("file:") || java.io.File(Uri.parse(uri).path.orEmpty()).isFile } == true
        editor = if (sourceFrames.isEmpty() && verses.isNotEmpty()) project.copy(
            frames = shiftFrames(framesForProject(project, manualTimedWords(verses, project.secondsPerVerse)),project.leadInMs),
            timingAudioUri = null, timingOffsetMs = 0, timingSource = "manual",
        ) else project.copy(frames = sourceFrames,
            timingAudioUri = project.timingAudioUri.takeIf { timingFileExists },
            timingSource = if (timingFileExists) project.timingSource else "manual")
        repo?.let { editor = editor?.copy(verseAnnotations = annotations(it, project.surahId)) }
        timelineMs = 0; previewIndex = 0; previewPlaying = false; exportError = null; exportedUri = null
        playback.setProject(editor, positionMs = 0)
        saveCurrent()
        reloadProjectAnnotations()
    }
    fun updateProject(project: StudioProject, recordHistory: Boolean = true, persist:Boolean = true) {
        val previous = editor ?: return
        if (previous == project) return
        if (recordHistory || !persist) toolTouched = true
        if (recordHistory) { history.addLast(previous); while (history.size > 30) history.removeFirst();redoHistory.clear();canRedo=false }
        canUndo = history.isNotEmpty()
        var next=if (televisionActive) project.copy(includeRecitation = true) else project
        if(recordHistory && previous.frames!==next.frames && previous.leadInMs==next.leadInMs &&
            previous.reciterId==next.reciterId && previous.studioReciter==next.studioReciter &&
            previous.sourceLayoutFrames===next.sourceLayoutFrames) {
            val tail=remainingReferenceGroups(previous.sourceLayoutFrames,previous.frames.sumOf {it.words.size})
            next=next.copy(sourceLayoutFrames=next.frames+tail)
        }
        if(previous.leadInMs!=next.leadInMs) {
            val delta = next.leadInMs-previous.leadInMs
            next=next.copy(frames=shiftFrames(next.frames,delta))
        }
        next=next.copy(layerOrder=next.resolvedLayerOrder())
        editor = next.copy(updatedAt = System.currentTimeMillis())
        if(previous.timingAudioUri!=next.timingAudioUri || previous.sourceAudioPages!=next.sourceAudioPages ||
            previous.includeRecitation!=next.includeRecitation || previous.leadInMs!=next.leadInMs || previous.tailOutMs!=next.tailOutMs ||
            previous.sourceAudioComplete!=next.sourceAudioComplete || (previous.frames!==next.frames && previous.sourceEndMs()!=next.sourceEndMs()))playback.setProject(editor)
        if(previous.mix.voice!=next.mix.voice || previous.leadInMs!=next.leadInMs || !next.mix.voice.untouched && previous.frames!==next.frames)shapeSound()
        if (persist && televisionActive) editor?.let { television?.updateSettings(it) }
        if(persist)saveCurrent()
    }
    fun undo() {
        commitLiveEdit()
        if (history.isEmpty()) return
        val previous=editor ?: return
        val snapshot=history.removeLast()
        redoHistory.addLast(previous);while(redoHistory.size>30)redoHistory.removeFirst()
        restoreHistory(snapshot,previous)
    }
    fun commitSliderEdit(previous: StudioProject) {
        val current=editor ?: return
        if (editableHistoryState(current)==editableHistoryState(previous)) return
        history.addLast(previous)
        while (history.size > 30) history.removeFirst()
        canUndo = true
        toolTouched = true
        redoHistory.clear();canRedo=false
    }
    fun redo() {
        commitLiveEdit()
        val current=editor ?: return; if(redoHistory.isEmpty())return
        val snapshot=redoHistory.removeLast();history.addLast(current);while(history.size>30)history.removeFirst()
        restoreHistory(snapshot,current)
    }
    /** Source preparation is not an edit: restoring preferences keeps newer verified media and clocks. */
    private fun restoreHistory(snapshot:StudioProject,current:StudioProject) {
        val sameSource=sameHistorySource(snapshot,current)
        toolTouched=true
        val restored=(if(sameSource)historyWithPreparedSource(snapshot,current) else snapshot.copy(updatedAt=System.currentTimeMillis())).copy(heldAudio=current.heldAudio)
        // The recordings of the earlier reader may still be here; otherwise they are prepared again.
        val ready=!televisionActive && restored.sourceAudioComplete && restored.sourceAudioPages.isNotEmpty() &&
            restored.sourceAudioPages.all { page -> Uri.parse(page.uri).path?.let { java.io.File(it).isFile }==true }
        val refresh=translationTextLoading || fontLoading || translationTextError!=null || fontError!=null || !annotationSourcesMatch(current,restored)
        if(!sameSource) { timingJob?.cancel();timingJob=null;timingLoading=false;timingError=null;audioPreparing=false;cancelAnnotationLoad() }
        // What is heard is the same, so the film goes on while its look changes.
        val goesOn=sameSource && previewPlaying && !televisionActive && restored.frames.isNotEmpty()
        if(!goesOn)stopPlayback()
        editor=restored;canUndo=history.isNotEmpty();canRedo=redoHistory.isNotEmpty()
        heldTogether=heldTogether.filterTo(linkedSetOf()) { it=="verse" || it in besideIds || restored.mediaLayers.any { layer -> layer.id==it } }
        if(selectedLayerId !in besideIds+setOf(null,"verse","background") && restored.mediaLayers.none {it.id==selectedLayerId})selectedLayerId="verse"
        if(goesOn) { playback.setProject(restored,keepPlaying=true);syncPlaybackPosition(playback.state.value.positionMs) } else seekTimeline(timelineMs)
        if(televisionActive)television?.updateSettings(restored)
        saveCurrent()
        if(!sameSource && !ready && restored.sourceMode==ProjectSourceMode.QURAN_COM && restored.includeRecitation || restored.sound!=null && restored.sourceAudioPages.isEmpty())loadExactTiming()
        else if(refresh)reloadProjectAnnotations()
    }
    private fun sameHistorySource(first:StudioProject,second:StudioProject):Boolean =
        first.id==second.id && first.surahId==second.surahId && (televisionActive || (first.startAyah==second.startAyah && first.endAyah==second.endAyah)) &&
            first.reciterId==second.reciterId && first.studioReciter==second.studioReciter &&
            first.includeBasmalah==second.includeBasmalah && first.sourceMode==second.sourceMode
    private fun historyWithPreparedSource(snapshot:StudioProject,current:StudioProject):StudioProject {
        if(current.sourceMode!=ProjectSourceMode.QURAN_COM || current.timingSource !in setOf("quran-api","quran-mixed-api") || current.frames.isEmpty())
            return snapshot.copy(updatedAt=System.currentTimeMillis())
        // The times a person gave are part of what is restored. The publisher's are not.
        val timedAnew=current.sourceWords.isNotEmpty() && current.handTiming!=snapshot.handTiming
        val words=if(timedAnew)withHandTiming(current.sourceWords,snapshot.handTiming) else shiftFrames(current.frames,-current.leadInMs).flatMap {it.words}
        val source=snapshot.copy(sourceWords=current.sourceWords,startAyah=if(televisionActive)current.startAyah else snapshot.startAyah,endAyah=if(televisionActive)current.endAyah else snapshot.endAyah,
            sourceAudioPages=current.sourceAudioPages,sourceAudioManifestKey=current.sourceAudioManifestKey,
            sourceAudioComplete=current.sourceAudioComplete,timingAudioUri=current.timingAudioUri,timingOffsetMs=current.timingOffsetMs,
            timingSource=current.timingSource,usesQuaTiming=current.usesQuaTiming,reciterDisplayName=current.reciterDisplayName,updatedAt=System.currentTimeMillis())
        var seed=if(televisionActive)snapshot.frames else snapshot.sourceLayoutFrames.ifEmpty {snapshot.frames}
        if(televisionActive && words.isNotEmpty()) {
            val first=words.first()
            val skip=seed.flatMap {it.words}.indexOfFirst { word -> word.surahId==first.surahId && word.ayahNumber==first.ayahNumber &&
                word.wordIndex==first.wordIndex && word.startMs-snapshot.leadInMs==first.startMs && word.endMs-snapshot.leadInMs==first.endMs }
            if(skip>0)seed=remainingReferenceGroups(seed,skip)
        }
        val references=readyReferenceGroups(seed,words,source)
        val frames=shiftFrames(if(references.isEmpty())framesForProject(source,words) else retimeFramesForProject(source,references,words),snapshot.leadInMs)
        val info=current.verseAnnotations.mapValues { (ayah,annotation) ->
            val old=current.styleForAyah(ayah);val restored=snapshot.styleForAyah(ayah);val historic=snapshot.verseAnnotations[ayah]
            val sameTranslation=old.translationEnabled==restored.translationEnabled && old.translationResourceId==restored.translationResourceId && old.translationMode==restored.translationMode
            annotation.copy(translation=if(sameTranslation)annotation.translation else historic?.translation.orEmpty(),
                wordTranslations=if(sameTranslation)annotation.wordTranslations else historic?.wordTranslations.orEmpty(),
                wordGlyphs=if(old.fontId==restored.fontId)annotation.wordGlyphs else historic?.wordGlyphs ?: annotation.wordGlyphs)
        }
        return source.copy(frames=frames,sourceLayoutFrames=frames+remainingReferenceGroups(seed,words.size),verseAnnotations=info)
    }
    private fun editableHistoryState(project:StudioProject):StudioProject = project.copy(updatedAt=0,layerOrder=project.resolvedLayerOrder(),frames=emptyList(),sourceLayoutFrames=emptyList(),
        sourceAudioPages=emptyList(),sourceAudioManifestKey=null,sourceAudioComplete=false,heldAudio=emptySet(),timingAudioUri=null,timingOffsetMs=0,timingSource="manual",
        reciterDisplayName="",usesQuaTiming=false,verseAnnotations=emptyMap(),sourceWords=emptyList())
    fun saveCurrent() {
        if (televisionActive) return
        val snapshot=editor ?: return
        pendingProjectSnapshots[snapshot.id]=snapshot
        publishSavedProjects(projects)
        pendingProjectSaves++;savingProject=true
        viewModelScope.launch {
            try {
                projectSaveMutex.withLock {
                    val saved=withContext(Dispatchers.IO) { preferences.saveProject(snapshot);preferences.projects() }
                    if(pendingProjectSnapshots[snapshot.id]===snapshot)pendingProjectSnapshots.remove(snapshot.id)
                    publishSavedProjects(saved)
                }
            } catch(cancel:CancellationException){throw cancel}
            catch (_:Exception){message=say(R.string.project_could_not_saved_export_file)}
            finally {pendingProjectSaves--;savingProject=pendingProjectSaves>0}
        }
    }
    private fun publishSavedProjects(saved:List<StudioProject>) {
        projects=(pendingProjectSnapshots.values+saved).distinctBy {it.id}
            .filterNot {preferences.isProjectDeleted(it.id)}.sortedByDescending {it.updatedAt}
    }
    fun closeEditor() {
        saveTool()
        if (televisionActive) { stopTelevision(); return }
        cancelAnnotationLoad()
        stopAudio(); timingJob?.cancel(); timingLoading = false; previewPlaying = false; saveCurrent(); editor = null
        playback.setProject(null)
        audioCleanupJob = viewModelScope.launch { QuranTimingRepository.clearTemporaryAudio(getApplication()) }
    }
    fun seekTimeline(time: Long) {
        scrubbing = false
        syncPlaybackPosition(time)
        val target = timelineMs
        val resume = previewPlaying
        playback.setProject(editor)
        playback.seek(target, resume = resume)
        syncPlaybackPosition(target)
    }
    private fun syncPlaybackPosition(time: Long) {
        val frames = editor?.frames.orEmpty()
        val p=editor
        val minimum=if(televisionActive)frames.minOfOrNull {it.startMs} ?: 0L else 0L
        timelineMs = time.coerceIn(minimum,p?.durationMs() ?: minimum)
        previewIndex = frames.indexOfLast { timelineMs >= it.startMs }.coerceAtLeast(0)
    }
    fun selectFrame(index: Int) {
        stopPlayback()
        editor?.frames?.getOrNull(index)?.let { seekTimeline(it.startMs) }
    }
    fun regroup(wordsPerFrame: Int, merge: Boolean) {
        val p = editor ?: return
        val words = p.frames.flatMap { it.words }.sortedBy { it.startMs }
        val next = p.copy(maxWordsPerFrame = wordsPerFrame.coerceIn(1,100), mergeVerses = merge)
        updateProject(next.copy(frames = framesForProject(next, words)))
        selectFrame(0)
    }
    fun setSelectedWordCount(count: Int) {
        val p = editor ?: return
        if (count < 1) return
        val selected = p.frames.getOrNull(previewIndex) ?: return
        if (isAyahTimedFrame(selected)) { message=say(R.string.verse_followed_whole); return }
        var frames = p.frames
        while (frames.first { it.id == selected.id }.wordCount < count && frames.indexOfFirst { it.id == selected.id } < frames.lastIndex) frames = mergeWithNext(frames, selected.id)
        val merged = frames.first { it.id == selected.id }
        if (count < merged.wordCount) frames = try { splitFrameAtWord(frames, selected.id, merged.heardUntil(count)) }
        catch (error: IllegalArgumentException) { message=error.told() ?: say(R.string.timing_cannot_split); return }
        updateProject(p.copy(frames = frames)); selectFrame(frames.indexOfFirst { it.id == selected.id })
    }
    fun mergeSelectedFrame() {
        val p = editor ?: return
        val frame = p.frames.getOrNull(previewIndex) ?: return
        updateProject(p.copy(frames = mergeWithNext(p.frames, frame.id)))
    }
    /** The word the playhead is nearest to begins the second half; null when the frame cannot be divided there. */
    fun splitPoint(): Int? {
        val frame = editor?.frames?.getOrNull(previewIndex) ?: return null
        if (frame.words.size < 2 || isAyahTimedFrame(frame)) return null
        return frame.words.indices.drop(1).filter { frame.words[it].startMs > frame.words[it - 1].startMs }.minByOrNull { kotlin.math.abs(frame.words[it].startMs - timelineMs) }
    }
    fun splitAtPlayhead() {
        val p = editor ?: return
        val frame = p.frames.getOrNull(previewIndex) ?: return
        val at = splitPoint() ?: return
        val time = frame.words[at].startMs
        val frames = try { splitFrameAtWord(p.frames, frame.id, at) } catch (error: IllegalArgumentException) { message = error.told() ?: say(R.string.timing_cannot_split); return }
        updateProject(p.copy(frames = frames))
        seekTimeline(time)
    }
    /** Changes one layer at the moment that is seen: a layer that moves between places keeps the others. */
    fun changeLayer(id: String, live: Boolean = false, change: (StudioMedia) -> StudioMedia) = edit(live) { p -> p.copy(mediaLayers = p.mediaLayers.map { if (it.id == id) it.changedAt(timelineMs, change) else it }) }
    /** Keeps the place a layer has now, takes it away again, or changes how it goes on from there. */
    fun keepPlace(id: String) = edit { p -> p.copy(mediaLayers = p.mediaLayers.map { if (it.id == id) it.keyedAt(timelineMs) else it }) }
    fun dropPlace(id: String, atMs: Long) = edit { p -> p.copy(mediaLayers = p.mediaLayers.map { if (it.id == id) it.withoutKey(atMs) else it }) }
    fun pacePlace(id: String, atMs: Long, pace: String) = edit { p -> p.copy(mediaLayers = p.mediaLayers.map { layer -> if (layer.id == id) layer.copy(keys = layer.keys.map { if (it.atMs == atMs) it.copy(pace = pace) else it }) else layer }) }

    fun shapeVoice(live: Boolean = false, change: (VoiceTone) -> VoiceTone) = edit(live) { it.copy(mix = it.mix.copy(voice = change(it.mix.voice))) }
    fun changeTrack(id: String, live: Boolean = false, change: (SoundTrack) -> SoundTrack) = edit(live) { p -> p.copy(mix = p.mix.copy(tracks = p.mix.tracks.map { if (it.id == id) change(it).takeIf(SoundTrack::valid) ?: it else it })) }
    fun removeTrack(id: String) { edit { p -> p.copy(mix = p.mix.copy(tracks = p.mix.tracks.filterNot { it.id == id })) }; if (heldTrack == id) heldTrack = null }
    var heldTrack by mutableStateOf<String?>(null)
    /** The recording as its publisher made it, for as long as it is compared with what was made of it. Nothing of the project changes by that. */
    var hearsOriginal by mutableStateOf(false); private set
    fun hearOriginal(on: Boolean) { hearsOriginal = on; shapeSound() }
    val soundMeter get() = playback.meter
    /** The moment of the video that is heard now, asked of the player itself. */
    fun heardNow(): Long = playback.positionNow()
    private fun shapeSound() { val p = editor ?: return; playback.shape(if (hearsOriginal) VoicePlan.UNTOUCHED else p.voicePlan(), p.leadInMs) }

    /** Adds a sound of the person's own beside the voice, or gives a sound whose file is gone its file again. The file stays where it is. */
    fun addTrack(uri: Uri, replaceId: String? = null) {
        val before = editor ?: return
        viewModelScope.launch {
            try {
                val made = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    runCatching { app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    val name = app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: say(R.string.sound)
                    val reader = android.media.MediaMetadataRetriever()
                    val length = try { reader.setDataSource(app, uri); if (reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null) 0L else reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { reader.release() }
                    requireTold(length > SoundTrack.LEAST_MS) { say(R.string.file_has_no_sound) }
                    SoundTrack(uri = uri.toString(), name = name.take(200), lengthMs = length)
                }
                val p = editor?.takeIf { it.id == before.id } ?: return@launch
                val old = p.mix.tracks.firstOrNull { it.id == replaceId }
                if (old != null) edit { now -> now.copy(mix = now.mix.copy(tracks = now.mix.tracks.map { track -> if (track.id != old.id) track else track.copy(uri = made.uri, name = made.name, lengthMs = made.lengthMs, needsRelink = false, fromMs = track.fromMs.takeIf { it < made.lengthMs } ?: 0,
                    untilMs = if (track.fromMs < made.lengthMs && track.untilMs <= made.lengthMs) track.untilMs else made.lengthMs) })) }
                else {
                    if (p.mix.tracks.size >= SoundTrack.MOST) { message = say(R.string.most_sounds_reached); return@launch }
                    // One that ends early goes on again, for this is what most sounds behind a voice are wanted for.
                    val track = made.copy(startMs = timelineMs.takeIf { it < p.durationMs() - 1_000 } ?: 0, loops = made.lengthMs < p.durationMs())
                    edit { now -> now.copy(mix = now.mix.copy(tracks = now.mix.tracks + track)) }
                    heldTrack = track.id
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { message = error.told() ?: say(R.string.file_could_not_opened) }
        }
    }

    fun trimLayerToPlayhead(id: String, start: Boolean) = edit { p -> p.copy(mediaLayers = p.mediaLayers.map { layer ->
        val end = layer.effectiveEnd(p)
        when {
            layer.id != id || layer.locked -> layer
            start && timelineMs < end - 100 -> layer.copy(startMs = timelineMs)
            !start && timelineMs > layer.startMs + 100 -> layer.copy(endMs = timelineMs, endAtProjectEnd = false)
            else -> layer
        }
    }) }
    /** The copy follows the original in time when there is room, and stands beside it otherwise. */
    fun duplicateLayer(id: String) {
        val p = editor ?: return
        val layer = p.mediaLayers.firstOrNull { it.id == id } ?: return
        val end = layer.effectiveEnd(p)
        val length = end - layer.startMs
        val room = p.durationMs() - end >= 500
        val copy = layer.copy(id = java.util.UUID.randomUUID().toString(), locked = false, startMs = if (room) end else layer.startMs,
            endMs = if (room) minOf(end + length, p.durationMs()) else end, endAtProjectEnd = !room && layer.endAtProjectEnd, x = if (room) layer.x else (layer.x + .06f).coerceIn(-4f, 4f), y = if (room) layer.y else (layer.y + .04f).coerceIn(-4f, 4f))
        val order = p.resolvedLayerOrder().toMutableList().also { it.add(it.indexOf(id) + 1, copy.id) }
        updateProject(p.copy(mediaLayers = p.mediaLayers + copy, layerOrder = order))
        selectSceneLayer(copy.id)
    }
    fun removeLayer(id: String) {
        edit { p -> p.copy(mediaLayers = p.mediaLayers.filterNot { it.id == id }, layerOrder = p.layerOrder - id) }
        if (selectedLayerId == id) selectSceneLayer("verse")
    }
    /** [refresh] asks the publisher again. Otherwise a recording that is already with the project is used as it is. */
    fun loadExactTiming(refresh: Boolean = false) {
        if (televisionActive) { television?.retry(); return }
        if (timingJob?.isActive==true) return
        val meter = com.ruttilat.studio.data.DownloadTransfer()
        timingJob = viewModelScope.launch(meter) {
            val watching = launch { meter.progress.collect { timingDownload = it.activePercent } }
            try { prepareExactTiming(refresh); releaseReplacedAudio() }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { timingError = error.told() ?: say(R.string.word_timing_failed) }
            finally { watching.cancel(); timingDownload = null; timingLoading = false }
        }
    }
    /** The share of the recitation that has arrived while the studio prepares it. */
    var timingDownload by mutableStateOf<Int?>(null); private set
    private suspend fun prepareExactTiming(refresh: Boolean = false) {
        val original=editor ?: return
        if(original.sound!=null) {
            stopPlayback();audioTotalPages=1;audioPreparedPages=0;timingError=null
            ownSounds.all()
            val now=editor?.takeIf { it.id==original.id && it.sound!=null } ?: return
            updateProject(now.heard(),recordHistory=false);audioPreparedPages=1
            return
        }
        val repo=repository?.of(original.riwayah) ?: return
        if(original.sourceMode!=ProjectSourceMode.QURAN_COM)tell(say(R.string.version_cannot_open_projects_with_manual))
        stopPlayback();timingLoading=true;audioPreparing=true;timingError=null
        val provider=QuranPageAudioRepository(getApplication())
        val specs=provider.pages(original,repo);audioTotalPages=specs.size;audioPreparedPages=0
        val words=mutableListOf<TimedWord>();val pages=mutableListOf<SourceAudioPage>()
        var cursor=0L;var mixed=false;var usesQua=false
        var missingInfo:Exception?=null
        val initialSeed=original.sourceLayoutFrames.ifEmpty { original.frames }
        try {
            for(spec in specs) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val before=editor ?: return
                if(!sameHistorySource(before,original))return
                val ready=provider.loadPage(before,repo,spec,AudioPageOwnership.Project,refresh)
                val timing=ready.timing
                words+=timing.words.map { it.copy(startMs=it.startMs+cursor,endMs=it.endMs+cursor) }
                pages+=timing.sourcePages.single().copy(startMs = cursor)
                mixed=mixed || timing.source=="quran-mixed-api" || (spec.startAyah..spec.endAyah).any { it !in ready.wordTimedAyahs }
                usesQua = usesQua || timing.usesQuaTiming
                cursor+=timing.durationMs
                val latest=editor ?: return
                if(!sameHistorySource(latest,original))return
                val heard=withHandTiming(words,latest.handTiming)
                val sourceProject=latest.copy(sourceWords=words.toList(),sourceAudioPages=pages.toList(),sourceAudioComplete=pages.size==specs.size,
                    sourceAudioManifestKey=pages.first().key,timingAudioUri=pages.first().uri,timingOffsetMs=0,
                    timingSource=if(mixed)"quran-mixed-api" else "quran-api",usesQuaTiming=usesQua,reciterDisplayName=readerLabel(latest))
                val seedChanged=latest.verseStyles!=original.verseStyles || latest.defaultVerseStyle()!=original.defaultVerseStyle()
                val referenced=readyReferenceGroups(latest.sourceLayoutFrames.ifEmpty {if(seedChanged)latest.frames else initialSeed},heard,sourceProject)
                val rebound=if(referenced.isEmpty())framesForProject(sourceProject,heard)
                    else retimeFramesForProject(sourceProject,referenced,heard)
                val actual=sourceProject.copy(frames=shiftFrames(rebound,latest.leadInMs))
                val ayahs=words.map {it.ayahNumber}.filter {it>0}.distinct()
                val displayScope=actual.copy(startAyah=ayahs.min(),endAyah=ayahs.max())
                // The sound and the verse do not wait for a translation that cannot be reached now.
                val annotations=if(missingInfo!=null)emptyMap() else try { annotationLoader(getApplication(),displayScope,repo) }
                    catch(cancel:CancellationException) { throw cancel }
                    catch(error:Exception) { missingInfo=error;emptyMap() }
                val current=editor ?: return
                if(!sameHistorySource(current,original))return
                // Real source preparation is not an undoable styling edit.
                val heardNow=withHandTiming(words,current.handTiming)
                val dataSource=current.copy(sourceWords=actual.sourceWords,sourceAudioPages=actual.sourceAudioPages,sourceAudioComplete=actual.sourceAudioComplete,
                    sourceAudioManifestKey=actual.sourceAudioManifestKey,heldAudio=current.heldAudio+actual.sourceAudioPages.map { it.key },timingAudioUri=actual.timingAudioUri,timingOffsetMs=0,timingSource=actual.timingSource,
                    reciterDisplayName=readerLabel(current),usesQuaTiming=actual.usesQuaTiming,
                    verseAnnotations=if(annotationSourcesMatch(actual,current))current.verseAnnotations+annotations else current.verseAnnotations)
                // Loading fonts/translations may suspend while the user changes grouping.
                val currentSeedChanged=current.verseStyles!=original.verseStyles || current.defaultVerseStyle()!=original.defaultVerseStyle()
                val currentReferences=readyReferenceGroups(current.sourceLayoutFrames.ifEmpty {if(currentSeedChanged)current.frames else initialSeed},heardNow,dataSource)
                val currentFrames=if(currentReferences.isEmpty())framesForProject(dataSource,heardNow)
                    else retimeFramesForProject(dataSource,currentReferences,heardNow)
                val data=dataSource.copy(frames=shiftFrames(currentFrames,current.leadInMs))
                updateProject(data,recordHistory=false)
                if(!annotationSourcesMatch(actual,current))reloadProjectAnnotations()
                audioPreparedPages=pages.size;timingLoading=false
            }
            missingInfo?.let { error -> translationTextError=error.told() ?: say(R.string.translation_could_not_prepared_try_again);fontError=translationTextError }
        } finally { audioPreparing=false;timingLoading=false }
    }
    private fun readyReferenceGroups(seed:List<StudioFrame>,words:List<TimedWord>,project:StudioProject):List<StudioFrame> {
        val original=seed.flatMap {it.words}
        fun key(w:TimedWord)=Triple(w.surahId,w.ayahNumber,w.wordIndex)
        val count=minOf(original.size,words.size)
        if(count==0)return emptyList()
        if(original.take(count).map(::key)!=words.take(count).map(::key)) {
            // Frames nobody divided are divided again, with what is now known of the recitation. Those of a person are kept.
            val divided=framesForProject(project.copy(frames=emptyList()),original).map { it.words.size }!=seed.map { it.words.size }
            return if(divided)carryFrames(seed,words).orEmpty() else emptyList()
        }
        var remaining=count
        val groups=seed.mapNotNull { frame ->
            if(remaining<=0)null else frame.words.take(remaining).also {remaining-=it.size}.let {frame.copy(words=it)}
        }
        if(count==words.size)return groups
        val metadata=project.copy(frames=listOf(StudioFrame(words=words,startMs=words.first().startMs,endMs=words.maxOf {it.endMs})))
        return groups+framesForProject(metadata,words.drop(count))
    }
    private fun remainingReferenceGroups(seed:List<StudioFrame>,count:Int):List<StudioFrame> {
        var skip=count
        return seed.mapNotNull { f ->
            if(skip>=f.words.size) {skip-=f.words.size;null}
            else f.words.drop(skip).also {skip=0}.let {f.copy(id=java.util.UUID.randomUUID().toString(),words=it)}
        }
    }
    fun renameProject(id: String, title: String) = storeProject(projects.firstOrNull { it.id == id }?.copy(title = title.trim().take(120)), R.string.project_renamed)
    fun duplicateProject(id: String) = storeProject(projects.firstOrNull { it.id == id }?.let { it.copy(id = java.util.UUID.randomUUID().toString(), title = say(R.string.copy_of, it.title).take(120)) }, R.string.project_copied)
    private fun storeProject(project: StudioProject?, done: Int) {
        if (project == null || project.title.isBlank()) return
        viewModelScope.launch {
            try {
                projectSaveMutex.withLock { publishSavedProjects(withContext(Dispatchers.IO) { preferences.saveProject(project); preferences.projects() }) }
                Notices.tell(say(done, project.title))
            } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { message = say(R.string.project_could_not_saved) }
        }
    }
    /** The project and the sound only it uses leave the device together, and come back together. */
    fun deleteProject(id: String) {
        val project = projects.firstOrNull { it.id == id } ?: return
        pendingProjectSnapshots.remove(id)
        preferences.deleteProject(id)
        publishSavedProjects(preferences.projects())
        viewModelScope.launch {
            val audio = QuranPageAudioRepository(getApplication())
            val sound = try { audio.releaseAside(project.audioKeys() - projects.flatMapTo(hashSetOf()) { it.audioKeys() }, AudioPageOwnership.Project) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { message = say(R.string.recitation_no_longer_use_could_not); null }
            Notices.offer(say(R.string.project_deleted, project.title), undo = {
                sound?.let { audio.takeBack(it) }
                publishSavedProjects(withContext(Dispatchers.IO) { preferences.restoreProjects(listOf(project)); preferences.projects() })
            }, forget = { sound?.forget(); ownSounds.releaseUnused(projects.mapNotNullTo(hashSetOf()) { it.sound?.id }).forEach { it.forget() } })
        }
    }
    fun stopAudio() { playback.pause(); previewPlaying = false }
    fun stopPlayback() {
        if (televisionActive) television?.setPlaying(false) else playback.pause()
        previewPlaying = false
    }
    fun playPlayback() {
        if (televisionActive) { television?.setPlaying(true); return }
        if (editor?.includeRecitation == true && editor?.timingAudioUri == null) { loadExactTiming(); return }
        playback.setProject(editor)
        playback.play()
    }
    private var rangeJob: Job? = null
    /** Plays from one moment and goes on. */
    fun playFrom(time: Long) { rangeJob?.cancel(); stopPlayback(); seekTimeline(time); playPlayback() }
    /** Plays the sound between two moments and stops where the second one is. */
    fun playRange(from: Long, until: Long) {
        playFrom(from)
        rangeJob = viewModelScope.launch {
            while (playback.positionNow() < until) { delay(6); if (!playback.state.value.playing) return@launch }
            stopPlayback()
        }
    }
    /** The moment that is heard, closer than the timeline tells it. */
    fun heardAt(): Long = playback.positionNow()
    private var savedTapLead by mutableIntStateOf(preferences.tapLead())
    /** How much later than the ear a finger usually is. */
    var tapLeadMs: Int get() = savedTapLead
        set(value) { savedTapLead = value.coerceIn(0, 300); preferences.setTapLead(savedTapLead) }
    private var savedShowsUntimed by mutableStateOf(preferences.showsUntimed())
    var showsUntimed: Boolean get() = savedShowsUntimed
        set(value) { savedShowsUntimed = value; preferences.setShowsUntimed(value) }
    private var savedTapsGoOn by mutableStateOf(preferences.tapsGoOn())
    var tapsGoOn: Boolean get() = savedTapsGoOn
        set(value) { savedTapsGoOn = value; preferences.setTapsGoOn(value) }
    private var savedTimingFollows by mutableStateOf(preferences.timingFollows())
    /** Whether the verse under the playhead is the one in hand while verses are timed. */
    var timingFollows: Boolean get() = savedTimingFollows
        set(value) { savedTimingFollows = value; preferences.setTimingFollows(value) }
    private var savedTimingAdvances by mutableStateOf(preferences.timingAdvances())
    /** Whether the next verse is taken in hand once one has its end. */
    var timingAdvances: Boolean get() = savedTimingAdvances
        set(value) { savedTimingAdvances = value; preferences.setTimingAdvances(value) }
    /** The project follows the times that were given, and can be taken back to what it was in one step. */
    /** Tells how many parts have no time of their own yet, and so stay with the part before them. */
    internal fun saveWordTimes(hand: Map<Int, List<WordClock>>, meaning: Map<Int, MeaningTiming>, wanted: Division): Int {
        val before = editor?.division() ?: return 0
        val divided = (wanted.cuts.keys + before.cuts.keys).filter { wanted.of(it) != before.of(it) }
        val joined = (wanted.joined - before.joined) + (before.joined - wanted.joined)
        val chosen = divided.isNotEmpty() || joined.isNotEmpty()
        val project = editor ?: return 0
        val timed = project.withWordTimes(hand).let { if (it.meaningTiming == meaning) it else it.copy(meaningTiming = meaning) }.let { now ->
            if (!chosen) now else now.withDivision(now.division().let { shown -> divided.fold(shown) { all, ayah -> all.with(ayah, wanted.of(ayah)) }.let { all -> joined.fold(all) { rest, ayah -> rest.joining(ayah, ayah in wanted.joined) } } })
        }
        if (timed !== project) {
            updateProject(timed)
            seekTimeline(timelineMs)
        }
        saveTool()
        return timed.division().let { shown -> divided.sumOf { ayah -> (wanted.of(ayah) - shown.of(ayah)).size } }
    }
    /** Every verse is shown with this translation from now on. */
    fun showTranslation(id: Int) {
        edit { project -> project.withStyleForAll(selectedVerseStyle.copy(translationEnabled = true, translationResourceId = id, translationMode = "ayah"), "translation") }
        reloadProjectAnnotations()
    }
    /** [destination] is where the film goes, where the phone does not offer a place of its own. */
    fun export(destination: Uri? = null) = make(false, destination)
    /** What the paused scene shows now, as a picture. It needs no sound. */
    fun saveMoment(destination: Uri? = null) = make(true, destination)
    private fun make(picture: Boolean, destination: Uri?) {
        val project = editor ?: return
        val repo = repository?.of(project.riwayah) ?: return
        if(televisionActive) {message=say(R.string.export_video_create_studio_project_range);return}
        if(!picture && project.includeRecitation && !project.sourceAudioComplete) {message=say(R.string.project_not_ready);return}
        if(project.backgroundNeedsRelink || project.mediaLayers.any { it.needsRelink } || project.mix.tracks.any { it.needsRelink && !it.muted }) {message=say(R.string.link_files_device_again_before_exporting);return}
        if (exportJob?.isActive == true) return
        val moment = timelineMs
        stopPlayback(); exportError = null; exportedUri = null; soundExport = null; exportsPicture = picture; exportPlace = destination; exportProgress = 0
        saveCurrent()
        exportJob = viewModelScope.launch {
            try {
                if (!picture && project.includeRecitation && project.audioUri == null && project.timingAudioUri == null) prepareExactTiming()
                translationJob?.join(); prepareTranslation()
                val current = editor ?: return@launch
                val surah = repo.surahs.first { it.id == current.surahId }.name
                val verses = repo.verses(current.surahId).filter { it.number in current.startAyah..current.endAyah }
                exportedUri = if (picture) ScenePicture(getApplication()).save(current, surah, moment, destination) else VideoExporter(getApplication()).export(current, surah, verses, destination) { exportProgress = it }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { exportError = error.told() ?: say(if (picture) R.string.picture_could_not_saved else R.string.video_could_not_exported_try_again) }
            finally { exportProgress = null; timingLoading = false }
        }
    }
    fun exportAgain() = make(exportsPicture, exportPlace)
    /** The looks this person kept. A look is a small project of its own, so whatever a project shows it can hold. */
    internal var ownLooks by mutableStateOf(preferences.ownLooks()); private set
    internal fun keepLook(name: String) {
        val p = editor ?: return
        val look = p.asLook(java.util.UUID.randomUUID().toString(), name.trim().ifEmpty { return })
        if (ownLooks.size >= AppPreferences.MAX_LOOKS) { message = say(R.string.looks_full); return }
        storeLooks(listOf(look) + ownLooks)
        // The project wears what was just kept from it, so its own marks belong to the look from now on.
        Notices.tell(say(R.string.look_kept, look.title))
    }
    internal fun wearLook(look: StudioProject) = edit { it.wearing(look, ownLooks) }
    internal fun forgetLook(look: StudioProject) {
        val before = ownLooks
        storeLooks(before - look)
        Notices.offer(say(R.string.look_deleted, look.title), undo = { storeLooks(before) }, forget = { })
    }
    /** Adds the looks of a backup to those that are here, and tells how many were new. */
    internal fun restoreLooks(looks: List<StudioProject>): Int {
        val before = ownLooks.size
        val all = (ownLooks + looks).distinctBy { it.id }.take(AppPreferences.MAX_LOOKS)
        if (all.size > before) storeLooks(all)
        return all.size - before
    }
    private fun storeLooks(value: List<StudioProject>) { preferences.setOwnLooks(value); ownLooks = value }
    var safeArea by mutableStateOf(preferences.safeArea()); private set
    fun showSafeArea(on: Boolean) { safeArea = on; preferences.setSafeArea(on) }
    fun cancelExport() { exportJob?.cancel() }
    /** The recitation of the project with its text and times, for other programs. */
    internal fun exportSound(wanted: SoundExport) {
        val project = editor ?: return
        val repo = repository?.of(project.riwayah) ?: return
        if (televisionActive || exportJob?.isActive == true) return
        if (!project.sourceAudioComplete || project.frames.isEmpty()) { message = say(R.string.project_not_ready); return }
        stopPlayback(); exportError = null; exportedUri = null; soundExported = false; soundExport = wanted; exportProgress = 0
        saveCurrent()
        exportJob = viewModelScope.launch {
            try {
                val current = editor ?: return@launch
                val verses = repo.verses(current.surahId).filter { it.number in current.startAyah..current.endAyah }
                handedOver = SoundPackage(getApplication()).export(current, repo.surahs.first { it.id == current.surahId }.name, verses, recitationSource(current), translatorOf(current), wanted) { exportProgress = it }
                soundExported = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { exportError = error.told() ?: say(R.string.sound_files_failed) }
            finally { exportProgress = null }
        }
    }
    /** Whose words are shown with the verses. A name that cannot be read now is left out, and the text is not. */
    private suspend fun translatorOf(project: StudioProject): String {
        val styles = (listOf(0) + (project.startAyah..project.endAyah)).map(project::styleForAyah).filter { it.translationEnabled }
        val ids = styles.filter { it.translationMode == "ayah" }.mapNotNull { it.translationResourceId }.distinct()
        if (ids.isEmpty()) return if (styles.isEmpty()) "" else "Quran.com"
        val known = translationResources.ifEmpty { try { withTimeoutOrNull(12_000) { QuranTranslationRepository(getApplication()).resources() } } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }.orEmpty() }
        return ids.mapNotNull { id -> known.firstOrNull { it.id == id }?.let { "${it.name} (${it.language})" } }.joinToString(say(R.string.list_separator)).ifEmpty { "Quran.com" }
    }
    /** Who publishes the recording, as its page in the player names it. */
    private fun recitationSource(project: StudioProject): String =
        project.studioReciter?.let { reciter -> ownContent.items.value?.firstOrNull { reciter.sourceId == com.ruttilat.studio.data.OwnContent.SOURCE && it.id == reciter.editionId.substringBefore('-') }?.source
            ?: studioRecitationSources.source(reciter.sourceId)?.name ?: reciter.sourceId } ?: "Quran.com"
    override fun onCleared() {
        TelevisionPlaybackService.detach(playback)
        television?.stop()
        listening.pageTelevisionOwnsAudio = false
        playback.release()
        timer.close()
        connectivity.unregisterNetworkCallback(networkCallback)
    }
    companion object { private val cleanedOldAudio = java.util.concurrent.atomic.AtomicBoolean(false) }
}
