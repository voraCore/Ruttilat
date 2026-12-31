package com.ruttilat.studio.data

import android.content.Context
import com.ruttilat.studio.R
import com.ruttilat.studio.studio.ActiveTransfers
import com.ruttilat.studio.studio.Transfer
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TelevisionLibraryState(
    val cycles: List<DownloadedTelevisionCycle> = emptyList(),
    val busy: Boolean = false,
    val downloadingId: String? = null,
    val progress: Float? = null,
    val status: String? = null,
    val error: String? = null,
)

/** Explicit full-cycle downloads are independent of the rolling TV page cache. */
class TelevisionLibraryController(context: Context, private val scope: CoroutineScope, private val repository: QuranRepository) {
    private val context = context.applicationContext
    private val root = File(this.context.filesDir, "television-cycles-v1")
    private val pageAudio = QuranPageAudioRepository(this.context)
    private val sourceStore = QuranOfflineStore(this.context)
    private val api = QuranAudioRepository(this.context)
    private val mutableState = MutableStateFlow(TelevisionLibraryState())
    val state: StateFlow<TelevisionLibraryState> = mutableState.asStateFlow()

    init {
        scope.launch {
            try {
                state.collect { now -> ActiveTransfers.set("television", now.cycles.firstOrNull { it.id == now.downloadingId }?.let {
                    Transfer(say(R.string.cycle_named, it.name), it.completedPages, it.pages.size.coerceAtLeast(1), ::cancel)
                }) }
            } finally { ActiveTransfers.set("television", null) }
        }
    }
    private var job: Job? = null
    private var refreshJob: Job? = null
    internal var transfer: DownloadTransfer? = null
        private set

    init { refresh() }

    fun refresh() {
        if (mutableState.value.busy) return
        refreshJob?.cancel()
        refreshJob = scope.launch {
            try {
                val cycles = verifiedCycles()
                mutableState.value = mutableState.value.copy(cycles = cycles)
            }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { mutableState.value = mutableState.value.copy(error = error.told() ?: say(R.string.saved_television_cycles_could_not_read)) }
        }
    }

    fun saveConfiguration(
        configuration: TelevisionQueue,
        defaults: StudioDefaults,
        reciterName: String,
        name: String,
        onSaved: (DownloadedTelevisionCycle) -> Unit,
    ) {
        if (mutableState.value.busy) return
        refreshJob?.cancel()
        val cycle = DownloadedTelevisionCycle(configuration = configuration, defaults = defaults,
            reciterName = reciterName, name = name.trim(), status = TelevisionCycleStatus.Saved)
        mutableState.value = mutableState.value.copy(busy = true, status = say(R.string.saving_television_cycle), error = null)
        scope.launch {
            try {
                save(cycle)
                publish(cycle)
                mutableState.value = mutableState.value.copy(busy = false, status = null)
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, status = null, error = say(R.string.television_cycle_could_not_saved_try))
                return@launch
            }
            onSaved(cycle)
            refresh()
        }
    }

    /** The cycles as a backup carries them, read from storage so that none is missed while the list is still loading. */
    suspend fun saved(): List<DownloadedTelevisionCycle> = readCycles().map { it.settingsOnly }

    /** Adds the cycles that are not here yet and says how many. A cycle on this device keeps its files and its settings. */
    suspend fun restore(cycles: List<DownloadedTelevisionCycle>): Int {
        val here = readCycles().map { it.id }.toSet()
        val missing = cycles.filter { it.id !in here && it.valid() }.map { it.settingsOnly }
        missing.forEach { save(it); publish(it) }
        return missing.size
    }

    fun download(configuration: TelevisionQueue, defaults: StudioDefaults, reciterName: String = "", name: String = ""): String? {
        if (mutableState.value.busy) return null
        val cycle = DownloadedTelevisionCycle(configuration = configuration, defaults = defaults, reciterName = reciterName,
            name = name.trim())
        startDownload(cycle)
        return cycle.id
    }

    fun resume(id: String) {
        if (mutableState.value.busy) return
        val cycle = mutableState.value.cycles.firstOrNull { it.id == id } ?: return
        startDownload(cycle.copy(status = TelevisionCycleStatus.Planning, error = null))
    }

    fun cancel() { job?.cancel() }

    fun remove(id: String) = removeFiles(id, chapters = null, removeCycle = true)

    fun removeDownload(id: String, chapter: Int? = null) = removeFiles(id, chapter?.let(::setOf), removeCycle = false)

    fun removeDownloads(id: String, chapters: Set<Int>) = removeFiles(id, chapters, removeCycle = false)

    private fun removeFiles(id: String, chapters: Set<Int>?, removeCycle: Boolean) {
        if (mutableState.value.busy) return
        val cycle = mutableState.value.cycles.firstOrNull { it.id == id } ?: return
        if (chapters != null && cycle.pages.none { it.surahId in chapters && it.downloaded }) return
        refreshJob?.cancel()
        transfer = null
        mutableState.value = mutableState.value.copy(busy = true, downloadingId = null, progress = null,
            status = say(R.string.deleting_download), error = null)
        scope.launch {
            try {
                val removed = cycle.pages.filter { chapters == null || it.surahId in chapters }
                val kept = cycle.pages - removed.toSet()
                val others = readCycles().filterNot { it.id == id }
                val retained = (kept + others.flatMap { it.pages }).mapNotNull { it.audioKey }.toSet()
                val requiredPrefix = kept.any { it.downloaded && it.startAyah == 1 && it.surahId !in setOf(1, 9) }
                val sourceIds = sourceStore.packages().filter { it.id.startsWith(sourcePrefix(id)) &&
                    (chapters == null || it.surahId in chapters && (it.surahId != 1 || !requiredPrefix)) }.map { it.id }
                withContext(NonCancellable) {
                    val sound = pageAudio.releaseAside(removed.mapNotNullTo(hashSetOf()) { it.audioKey } - retained, AudioPageOwnership.Pinned)
                    val sources = sourceStore.setAside(sourceIds)
                    Notices.offer(if (removeCycle) say(R.string.cycle_deleted, cycle.name.ifBlank { cycle.reciterName }) else say(R.string.files_deleted), key = id.takeIf { chapters == null }, undo = {
                        sound?.let { pageAudio.takeBack(it) }
                        sources?.let { sourceStore.putBack(it) }
                        save(cycle)
                        mutableState.value = mutableState.value.copy(cycles = verifiedCycles())
                    }, forget = { sound?.forget(); withContext(Dispatchers.IO) { sources?.forget() } })
                    if (removeCycle) withContext(Dispatchers.IO) { SafeFile.delete(manifestFile(id)) }
                    else if (chapters == null) save(cycle.copy(pages = emptyList(), sourceBytes = 0,
                        status = TelevisionCycleStatus.Saved, error = null))
                    else save(cycle.copy(pages = cycle.pages.map { page ->
                        if (page.surahId in chapters) page.copy(audioKey = null, bytes = 0) else page
                    }, sourceBytes = ownedSourceBytes(id), status = TelevisionCycleStatus.Paused, error = null))
                }
                mutableState.value = mutableState.value.copy(cycles = verifiedCycles(), busy = false, status = null)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                mutableState.value = mutableState.value.copy(busy = false, status = null, error = error.told() ?: say(R.string.cycle_could_not_deleted))
                refresh()
            }
        }
    }

    private fun startDownload(initial: DownloadedTelevisionCycle) {
        refreshJob?.cancel()
        val meter = DownloadTransfer()
        transfer = meter
        mutableState.value = mutableState.value.copy(busy = true, downloadingId = initial.id,
            progress = null, status = say(R.string.preparing_surahs_pages), error = null)
        job = scope.launch(meter) {
            var cycle = initial
            try {
                save(cycle)
                publish(cycle)
                val queue = cycle.configuration
                val chapters = if (queue.reverse) (queue.endChapter downTo queue.startChapter).toList()
                    else (queue.startChapter..queue.endChapter).toList()
                val previous = cycle.pages.associateBy { it.referenceKey }
                val plan = mutableListOf<TelevisionCyclePage>()
                val visited = mutableSetOf<Int>()
                chapters.forEachIndexed { index, chapter ->
                    currentCoroutineContext().ensureActive()
                    val surah = repository.surahs.first { it.id == chapter }
                    mutableState.value = mutableState.value.copy(status = say(R.string.preparing_surah, surah.name, index + 1, chapters.size))
                    pinChapterSources(cycle, chapter)
                    val project = cycleProject(cycle, chapter)
                    pageAudio.pages(project, repository).forEach { spec ->
                        val page = TelevisionCyclePage(spec.page, spec.surahId, spec.startAyah, spec.endAyah)
                        val old = previous[page.referenceKey]
                        val cached = old?.audioKey?.let { pageAudio.restoreTrusted(it) }
                        plan += if (cached != null && old != null) old.copy(bytes = pageAudio.pageBytes(cached.key),
                            needsOpening = !televisionOpeningReady(cached)) else page
                    }
                    visited += chapter
                    cycle = cycle.copy(pages = plan + previous.values.filterNot { it.surahId in visited },
                        sourceBytes = ownedSourceBytes(cycle.id), status = TelevisionCycleStatus.Planning)
                    save(cycle)
                    publish(cycle)
                    repository.retainChapters(setOf(chapter, 1))
                }
                requireTold(plan.isNotEmpty()) { say(R.string.chosen_cycle_has_no_pages_show) }
                cycle = cycle.copy(pages = plan.toList(), status = TelevisionCycleStatus.Downloading)
                save(cycle)
                for (index in cycle.pages.indices) {
                    currentCoroutineContext().ensureActive()
                    val page = cycle.pages[index]
                    val surah = repository.surahs.first { it.id == page.surahId }
                    mutableState.value = mutableState.value.copy(progress = cycle.completedPages.toFloat() / cycle.pages.size,
                        status = say(R.string.downloading_page, page.page, surah.name, index + 1, cycle.pages.size))
                    val spec = QuranAudioPageSpec(page.page, page.surahId, page.startAyah, page.endAyah)
                    val project = cycleProject(cycle, page.surahId).copy(startAyah = page.startAyah, endAyah = page.endAyah)
                    val prepared = page.audioKey?.let { pageAudio.restoreTrusted(it) }?.takeIf(::televisionOpeningReady)
                        ?: pageAudio.loadPage(project, repository, spec, AudioPageOwnership.Pinned)
                    pageAudio.pin(prepared.key)
                    val bytes = pageAudio.pageBytes(prepared.key)
                    requireTold(bytes > 0) { say(R.string.file_incomplete) }
                    val timed = project.copy(timingAudioUri = prepared.timing.audioUri, timingOffsetMs = prepared.timing.offsetMs,
                        timingSource = prepared.timing.source, frames = shiftFrames(framesForProject(project, prepared.timing.words), project.leadInMs))
                    // The chosen translation/font is prepared now so opening this completed cycle works offline.
                    prepareProjectAnnotations(context, timed, repository)
                    cycle = cycle.copy(pages = cycle.pages.mapIndexed { i, existing ->
                        if (i == index) existing.copy(audioKey = prepared.key, bytes = bytes, needsOpening = false) else existing
                    })
                    save(cycle)
                    val previousKey = page.audioKey
                    if (previousKey != null && previousKey != prepared.key &&
                        readCycles().none { stored -> stored.pages.any { it.audioKey == previousKey } }) {
                        pageAudio.releasePinned(previousKey)
                    }
                    publish(cycle)
                    repository.retainChapters(setOf(page.surahId, 1))
                }
                cycle = cycle.copy(status = TelevisionCycleStatus.Ready, error = null)
                save(cycle)
                publish(cycle)
                meter.complete()
                mutableState.value = mutableState.value.copy(progress = 1f, status = say(R.string.cycle_downloaded_works_without_connection))
                Notices.tell(say(R.string.cycle_downloaded_works_without_connection))
            } catch (cancel: CancellationException) {
                withContext(NonCancellable) {
                    cycle = cycle.copy(status = TelevisionCycleStatus.Paused, error = null)
                    save(cycle)
                    publish(cycle)
                    mutableState.value = mutableState.value.copy(status = say(R.string.download_paused_can_resume_from_saved))
                }
                throw cancel
            } catch (error: Exception) {
                val message = error.told() ?: say(R.string.cycle_could_not_downloaded_full_try)
                cycle = cycle.copy(status = TelevisionCycleStatus.Failed, error = message.take(2000))
                if (runCatching { save(cycle) }.isSuccess) publish(cycle)
                mutableState.value = mutableState.value.copy(error = message, status = null)
            } finally {
                mutableState.value = mutableState.value.copy(busy = false, downloadingId = null)
                refresh()
            }
        }
    }

    private fun cycleProject(cycle: DownloadedTelevisionCycle, chapter: Int): StudioProject = cycle.defaults.applyTo(StudioProject(
        title = "دورة التلفاز", surahId = chapter, startAyah = 1, endAyah = QuranStructure.ayahCount(chapter),
        shape = FrameShape.of(cycle.configuration.portrait))).copy(reciterId = cycle.configuration.reciterId,
            studioReciter = cycle.configuration.studioReciter, includeBasmalah = true)

    private suspend fun pinChapterSources(cycle: DownloadedTelevisionCycle, chapter: Int) {
        val surah = repository.surahs.first { it.id == chapter }
        val textPath = QuranRepository.textPath(chapter)
        val text = api.requestJson(textPath)
        withContext(Dispatchers.Default) { QuranDataset.chapterVerses(surah, text) }
        sourceStore.save("${sourcePrefix(cycle.id)}text-$chapter", say(R.string.television_cycle, surah.name), "television-text",
            chapter, null, null, mapOf(textPath to text))
        repository.ensureChapter(chapter)
        val settings = cycle.defaults.effective()
        if (settings.translationEnabled) {
            if (settings.translationMode == "words") {
                val path = "/verses/by_chapter/$chapter?words=true&word_fields=text_uthmani&per_page=300"
                val meanings = api.requestJson(path)
                withContext(Dispatchers.Default) { parseWordTranslations(meanings, chapter) }
                sourceStore.save("${sourcePrefix(cycle.id)}words-$chapter", say(R.string.word_meanings_television_cycle, surah.name), "television-translation",
                    chapter, null, null, mapOf(path to meanings))
            } else {
                val resource = settings.translationResourceId ?: tell(say(R.string.choose_verse_translation_before_downloading_cycle))
                val path = "/quran/translations/$resource?chapter_number=$chapter&fields=verse_key"
                val translation = api.requestJson(path)
                withContext(Dispatchers.Default) { parseChapterTranslations(translation, resource, chapter) }
                sourceStore.save("${sourcePrefix(cycle.id)}translation-$resource-$chapter", say(R.string.translation_television_cycle, surah.name), "television-translation",
                    chapter, null, resource, mapOf(path to translation))
            }
        }
        if (chapter != 1 && chapter != 9 && cycle.configuration.startChapter != 1 &&
            !sourceStore.packages().map { it.id }.toSet().containsAll(sourceIds(cycle, 1))) pinChapterSources(cycle, 1)
    }

    private fun publish(cycle: DownloadedTelevisionCycle) {
        mutableState.value = mutableState.value.copy(cycles = (listOf(cycle) + mutableState.value.cycles.filterNot { it.id == cycle.id }).sortedByDescending { it.createdAt })
    }

    private suspend fun ownedSourceBytes(id: String): Long = sourceStore.packages().filter { it.id.startsWith(sourcePrefix(id)) }.sumOf { it.bytes }

    private fun sourceIds(cycle: DownloadedTelevisionCycle, chapter: Int): Set<String> = buildSet {
        add("${sourcePrefix(cycle.id)}text-$chapter")
        val settings = cycle.defaults.effective()
        if (settings.translationEnabled) add(sourcePrefix(cycle.id) + if (settings.translationMode == "words")
            "words-$chapter" else "translation-${settings.translationResourceId}-$chapter")
    }

    private suspend fun verifiedCycles(): List<DownloadedTelevisionCycle> = readCycles().map { cycle ->
        if (mutableState.value.busy && mutableState.value.downloadingId == cycle.id) return@map cycle
        var changed = false
        val pages = cycle.pages.map { page ->
            val restored = page.audioKey?.let { pageAudio.restore(it) }
            if (page.audioKey != null && restored == null) { changed = true; page.copy(audioKey = null, bytes = 0, needsOpening = false) }
            else if (restored != null) {
                val upgrade = !televisionOpeningReady(restored)
                if (upgrade) changed = true
                page.copy(bytes = pageAudio.pageBytes(restored.key), needsOpening = upgrade)
            } else page
        }
        val missingSources = cycle.status == TelevisionCycleStatus.Ready && !sourcesPresent(cycle)
        val status = if (changed || missingSources || cycle.status in setOf(TelevisionCycleStatus.Planning, TelevisionCycleStatus.Downloading)) TelevisionCycleStatus.Paused else cycle.status
        cycle.copy(pages = pages, status = status, error = if (missingSources) say(R.string.some_parts_cycle_missing_finish_download) else cycle.error)
    }.sortedByDescending { it.createdAt }

    private suspend fun sourcesPresent(cycle: DownloadedTelevisionCycle): Boolean {
        val settings = cycle.defaults.effective()
        val chapters = (cycle.configuration.startChapter..cycle.configuration.endChapter).toSet().let {
            if (it.any { chapter -> chapter !in setOf(1, 9) }) it + 1 else it
        }
        val packages = sourceStore.packages().map { it.id }.toSet()
        if (chapters.any { !packages.containsAll(sourceIds(cycle, it)) }) return false
        if (!QuranFonts.needsSourceGlyphs(settings.fontId)) return true
        if (QuranFonts.unavailableReason(settings.fontId) != null) return false
        val glyphs = mutableMapOf<Int, Map<Int, Map<Int, QuranGlyphWord>>>()
        return runCatching {
            for (chapter in chapters) {
                val source = sourceStore.readJson(QuranFontRepository.glyphPath(chapter)) ?: return false
                glyphs[chapter] = parseGlyphChapter(source, chapter)
            }
            val pages = linkedSetOf<Int?>()
            cycle.pages.forEach { page ->
                for (ayah in page.startAyah..page.endAyah) glyphs.getValue(page.surahId).getValue(ayah).values.forEach {
                    QuranFonts.wordText(settings.fontId, it, "")
                    pages += QuranFonts.wordPage(settings.fontId, it)
                }
                if (page.startAyah == 1 && page.surahId !in setOf(1, 9)) glyphs.getValue(1).getValue(1).values.forEach {
                    QuranFonts.wordText(settings.fontId, it, "")
                    pages += QuranFonts.wordPage(settings.fontId, it)
                }
            }
            pages.all { page ->
                val file = QuranFonts.fontFile(context, settings.fontId, page)
                file.isFile && file.length() > 100 && (settings.fontId != "qcf-v4" ||
                    QuranFonts.fontFile(context, settings.fontId, page, 1).let { it.isFile && it.length() > 100 })
            }
        }.getOrDefault(false)
    }

    private suspend fun readCycles(): List<DownloadedTelevisionCycle> = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty().mapNotNull { file ->
            val name = file.name.removeSuffix(".bak")
            if (!name.endsWith(".json")) null else name.removeSuffix(".json").takeIf { validId(it) }
        }.distinct().mapNotNull { id ->
            runCatching { TelevisionCycleCodec.decode(SafeFile.read(manifestFile(id)).toString(Charsets.UTF_8)) }.getOrNull()
        }
    }

    private suspend fun save(cycle: DownloadedTelevisionCycle) = withContext(NonCancellable + Dispatchers.IO) {
        check(root.isDirectory || root.mkdirs())
        SafeFile.write(manifestFile(cycle.id), TelevisionCycleCodec.encode(cycle).toByteArray(Charsets.UTF_8))
    }

    private fun manifestFile(id: String): File { require(validId(id)); return File(root, "$id.json") }
    private fun validId(id: String): Boolean = runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
    private fun sourcePrefix(id: String): String = "tv-$id-"
}
