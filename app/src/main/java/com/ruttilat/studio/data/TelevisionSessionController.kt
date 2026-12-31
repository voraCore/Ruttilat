package com.ruttilat.studio.data

import android.content.Context
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.studio.StudioPlaybackController
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TelevisionSessionState(
    val active: Boolean = false,
    val configuration: TelevisionQueue? = null,
    val chapterId: Int? = null,
    val currentProject: StudioProject? = null,
    val currentPage: QuranAudioPageSpec? = null,
    val downloadedCycleId: String? = null,
    val retainedPages: Int = 0,
    val preparing: Boolean = false,
    val prefetching: Boolean = false,
    val waitingForNext: Boolean = false,
    val status: String? = null,
    val error: String? = null,
    val finished: Boolean = false,
    val pausedByUser: Boolean = false,
    /** The step of the programme that is on, and how many it has. */
    val item: Int = 0,
    val items: Int = 0,
    /** The verse that was asked for while its sound is being prepared. The scene before it stays on the screen. */
    val target: TelevisionPlace? = null,
)

/** A word of the recitation and how long ago it began, and its verse. [wordIndex] is null where only the verse is timed. */
internal data class HeardWord(val ref: AyahRef, val wordIndex: Int?, val sinceWordMs: Long, val sinceVerseMs: Long)

/** A whole screen seen from across the room: larger letters on one line, unless the user set their own font, size or lines. */
internal fun televisionLook(defaults: StudioDefaults, background: TelevisionBackground, surahId: Int, portrait: Boolean, riwayah: Riwayah = Riwayah.HAFS, labels: TelevisionLabels = TelevisionLabels()): StudioProject =
    labels.on(defaults.applyTo(background.behind(StudioLook.all.first { it.id == "khatim" }.copy(fontSize = if (portrait) 40f else 46f).dress(
        StudioProject(title = say(R.string.quran_television), surahId = surahId, startAyah = 1, endAyah = QuranStructure.ayahCount(surahId, riwayah), shape = FrameShape.of(portrait), maxLines = 1, riwayah = riwayah)).let { it.copy(textEffects = it.textEffects.copy(wordStyle = "bloom")) })))

/**
 * One player for a whole programme. The sound comes in pages of the Mushaf: some are always ready behind the one that is heard, across the
 * end of a surah too, so nothing stops between them. Any verse can be asked for: a page that is ready is only moved to, another is prepared
 * beginning with that verse while the scene stays.
 */
class TelevisionSessionController(context: Context, private val scope: CoroutineScope,
    private val repository: QuranRepository, private val playback: StudioPlaybackController) {
    private val context = context.applicationContext
    private val pageAudio = QuranPageAudioRepository(this.context)
    private val mutableState = MutableStateFlow(TelevisionSessionState())
    val state: StateFlow<TelevisionSessionState> = mutableState.asStateFlow()
    private var generation = 0
    private var revision = 0
    private var programme = TelevisionProgramme(emptyList(), false)
    private var onRefused: (Int) -> Unit = {}
    private val refused = HashSet<Int>()
    private val accepted = HashSet<Int>()
    /** Counts the recitations heard, so the same surah heard twice is two of them. */
    private var passes = 0
    private var template: StudioProject? = null
    private var sessionDefaults = StudioDefaults()
    private var background = TelevisionBackground()
    private var labels = TelevisionLabels()
    private var downloadedCycle: DownloadedTelevisionCycle? = null
    private var activePage: PreparedPage? = null
    private var firstJob: Job? = null
    private var restartPreparation = false
    private var nextJob: Job? = null
    private var renderJob: Job? = null
    private var handoffJob: Job? = null
    /** The pages the player holds, in the order they are heard: one that was heard, the one that is on and those that follow. */
    private val retained = ArrayList<PreparedPage>()
    /** Pages kept on the device for going back to, the latest last. */
    private val recent = LinkedHashMap<String, PreparedPage>()
    private var rollingLease = 0L
    private var chapterStyles = emptyMap<Int, VerseStyle>()
    private var chapterEffects = emptyMap<Int, TextEffects>()
    private var chapterAnnotations = emptyMap<Int, VerseAnnotation>()
    private var editedFrames = emptyList<StudioFrame>()
    private var editedLeadMs = 0L
    private var heardSecond = -1L

    init {
        scope.launch {
            playback.state.collect { player ->
                val current = mutableState.value
                if (!current.active || current.preparing) return@collect
                val active = activePage ?: return@collect
                val project = current.currentProject ?: return@collect
                val waiting = player.playing && player.buffering && pageAfter(active) == null &&
                    player.positionMs >= active.endMs + project.leadInMs
                if (player.error != null || waiting != current.waitingForNext) {
                    mutableState.value = current.copy(error = player.error ?: current.error, waitingForNext = waiting)
                }
                val observed = retained.firstOrNull { player.sourcePageKey == it.key && player.sourcePageStartMs == it.sourceStartMs }
                if (observed != null && !active.sameOccurrence(observed)) handoff(observed)
                else if (player.ended && !hasSuccessor(active)) mutableState.value = mutableState.value.copy(finished = true)
                else if (player.playing && player.positionMs / 1_000 != heardSecond) { heardSecond = player.positionMs / 1_000; prepareAhead() }
            }
        }
    }

    /** Seen at once behind a scene that is open. One still being prepared opens over it. */
    fun setBackground(value: TelevisionBackground) {
        background = value
        if (mutableState.value.currentProject != null) return
        template = template?.let(value::behind) ?: return
        revision++
    }

    /** The same for what is written beside the verses. */
    fun setLabels(value: TelevisionLabels) {
        labels = value
        if (mutableState.value.currentProject != null) return
        template = template?.let(value::on) ?: return
        revision++
    }

    fun start(configuration: TelevisionQueue, defaults: StudioDefaults, from: TelevisionPlace? = null) =
        begin(TelevisionProgramme.of(configuration), configuration, defaults, null, from = from)
    fun startDownloaded(cycle: DownloadedTelevisionCycle, from: TelevisionPlace? = null) {
        requireTold(cycle.ready) { say(R.string.finish_downloading_cycle_first) }
        begin(TelevisionProgramme.of(cycle.configuration), cycle.configuration, cycle.defaults, cycle, from = from)
    }
    /** A playlist. [onRefused] is told the step that has no verse timing once its turn comes, and the session has ended by then. */
    internal fun startProgramme(programme: TelevisionProgramme, portrait: Boolean, defaults: StudioDefaults, item: Int, appearance: StudioProject?, onRefused: (Int) -> Unit) =
        begin(programme, programme.items[item].queue(portrait), defaults, null, TelevisionPlace(item, AyahRef(programme.items[item].surahId, programme.items[item].ayahs.first)), appearance, onRefused)

    private fun TelevisionItem.queue(portrait: Boolean) = TelevisionQueue(reciterId, surahId, surahId, repeat = false, portrait = portrait, studioReciter = studioReciter)

    private fun begin(programme: TelevisionProgramme, configuration: TelevisionQueue, defaults: StudioDefaults, cycle: DownloadedTelevisionCycle?,
        from: TelevisionPlace? = null, appearance: StudioProject? = null, onRefused: (Int) -> Unit = {}) {
        stop()
        this.programme = programme
        this.onRefused = onRefused
        rollingLease = latestRollingLease.incrementAndGet()
        downloadedCycle = cycle
        sessionDefaults = defaults
        // The place is a verse, so a cycle that was changed meanwhile still finds it, or begins with its first.
        val step = from?.let { if (programme.items.getOrNull(it.item)?.surahId == it.ref.surah) it.item else programme.find(it.ref.surah, 0) } ?: 0
        val entry = programme.items[step]
        val ayah = from?.ref?.takeIf { it.surah == entry.surahId && it.ayah in entry.ayahs && it.ayah > entry.ayahs.first }?.ayah
        template = (appearance ?: televisionLook(defaults, background, entry.surahId, configuration.portrait, labels = labels))
            .copy(reciterId = entry.reciterId, studioReciter = entry.studioReciter,
                includeRecitation = true, includeBasmalah = true, shape = FrameShape.of(configuration.portrait))
        revision++
        mutableState.value = TelevisionSessionState(active = true, configuration = configuration, chapterId = entry.surahId,
            downloadedCycleId = cycle?.id, preparing = true, status = say(R.string.preparing_first_page), item = step, items = programme.items.size,
            target = TelevisionPlace(step, AyahRef(entry.surahId, ayah ?: entry.ayahs.first)))
        open(step, ayah, 0f, null)
    }

    /** Prepares the page that begins with [ayah], or the beginning of the recitation, and moves to it. [back] returns to what was on when that fails. */
    private fun open(item: Int, ayah: Int?, fraction: Float, back: (() -> Unit)?) {
        val token = generation
        val meter = DownloadTransfer()
        firstJob = scope.launch(meter) {
            val watching = launch {
                meter.progress.collect { progress ->
                    val shown = mutableState.value
                    if (token == generation && shown.preparing) mutableState.value = shown.copy(
                        status = progress.activePercent?.let { say(R.string.downloading_recitation, numeral(it)) } ?: if (shown.currentProject == null) say(R.string.preparing_first_page) else null)
                }
            }
            try {
                if (!accepted(item)) {
                    if (token != generation) return@launch
                    val report = onRefused
                    stop()
                    report(item)
                    return@launch
                }
                val page = preparePage(pageFrom(item, ayah ?: programme.items[item].ayahs.first, quick = true), item, passes + 1, 0, token)
                if (token != generation) return@launch
                passes++
                retained.clear(); editedFrames = emptyList()
                replace(page)
                activate(page, initial = true, ayah, fraction)
                prepareAhead()
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                if (token != generation) return@launch
                if (back == null) fail(error, token) else { back(); Notices.tell(error.told() ?: say(R.string.recitation_not_prepared)) }
            }
            finally { watching.cancel() }
        }
    }

    /** The verse that is heard now. */
    /** The word that is heard, so that another player can go on from it. */
    internal fun heardWord(): HeardWord? {
        val project = mutableState.value.currentProject ?: return null
        val position = playback.state.value.positionMs
        val words = project.frames.flatMap { it.words }.filter { it.surahId == project.surahId && it.ayahNumber >= project.startAyah }
        val word = words.lastOrNull { it.startMs <= position } ?: words.firstOrNull() ?: return null
        val verse = words.filter { it.ayahNumber == word.ayahNumber }
        // Words that share one time were not timed one by one.
        val timed = verse.count { it.startMs == word.startMs } == 1
        return HeardWord(AyahRef(word.surahId, word.ayahNumber), word.wordIndex.takeIf { timed }, (position - word.startMs).coerceAtLeast(0), (position - verse.first().startMs).coerceAtLeast(0))
    }

    fun place(): TelevisionPlace? {
        val current = mutableState.value
        current.target?.takeIf { current.preparing }?.let { return it }
        val project = current.currentProject ?: return null
        val position = playback.state.value.positionMs
        val words = project.frames.asSequence().flatMap { it.words.asSequence() }
        val word = words.lastOrNull { it.startMs <= position } ?: words.firstOrNull() ?: return null
        return TelevisionPlace(current.item, AyahRef(word.surahId, word.ayahNumber.coerceAtLeast(project.startAyah.coerceAtLeast(1))))
    }

    /** What the programme recites at a step, for choosing where to go. */
    internal fun entry(item: Int): TelevisionItem? = programme.items.getOrNull(item)
    internal fun find(surahId: Int): Int? = programme.find(surahId, mutableState.value.item)
    fun nextItem(): Int? = programme.next(mutableState.value.let { it.target?.item ?: it.item })
    fun previousItem(): Int? = programme.previous(mutableState.value.let { it.target?.item ?: it.item })

    fun goNext() { nextItem()?.let { go(null, it) } }
    fun goPrevious() { previousItem()?.let { go(null, it) } }
    /** [by] verses on or back, across the end of a recitation too. */
    fun goVerse(by: Int) {
        val here = place() ?: return
        val verses = programme.items.getOrNull(here.item)?.ayahs ?: return
        val verse = here.ref.ayah + by
        if (verse in verses) go(verse, here.item) else if (by > 0) goNext() else go(null, here.item)
    }

    /** Goes to a verse, [fraction] of the way into it, or to the beginning of a recitation. */
    fun go(ayah: Int?, item: Int = mutableState.value.item, fraction: Float = 0f) {
        val current = mutableState.value
        val entry = programme.items.getOrNull(item) ?: return
        if (!current.active) return
        val verse = ayah?.coerceIn(entry.ayahs)?.takeIf { it > entry.ayahs.first || fraction > 0f }
        val wanted = verse ?: entry.ayahs.first
        val active = activePage
        val ready = if (active == null || playback.state.value.error != null) null
            else retained.filter { it.item == item && wanted in it.spec.startAyah..it.spec.endAyah }.minByOrNull { abs(it.sourceStartMs - active.sourceStartMs) }
        val asked = current.preparing
        if (asked) { generation++; firstJob?.cancel(); firstJob = null }
        if (ready != null) {
            mutableState.value = current.copy(preparing = false, target = null, waitingForNext = false, finished = false, error = null, status = null)
            playback.seek(timeOf(ready, verse, fraction), resume = !current.pausedByUser)
            prepareAhead()
            return
        }
        generation++
        nextJob?.cancel(); renderJob?.cancel(); handoffJob?.cancel()
        nextJob = null
        if (active != null) playback.pause()
        mutableState.value = current.copy(preparing = true, waitingForNext = false, finished = false, prefetching = false, error = null, status = null,
            target = TelevisionPlace(item, AyahRef(entry.surahId, wanted)))
        open(item, verse, fraction, back = if (active == null) null else { {
            mutableState.value = mutableState.value.copy(preparing = false, target = null, status = null)
            if (!mutableState.value.pausedByUser) playback.play()
            prepareAhead()
        } })
    }

    /** When a verse begins on the clock of the session. Inside a verse, the beginning of the words shown together there: never the middle of a word. */
    private fun timeOf(page: PreparedPage, verse: Int?, fraction: Float): Long {
        val lead = (template ?: page.project).leadInMs
        val begins = page.sourceStartMs + lead
        if (verse == null) return if (page.sourceStartMs == 0L) 0L else begins
        val shift = lead - page.project.leadInMs
        val words = page.project.frames.flatMap { it.words }.filter { it.ayahNumber == verse }
        val first = words.minOfOrNull { it.startMs } ?: return begins
        val last = words.maxOf { it.endMs }
        val wanted = first + ((last - first) * fraction.coerceIn(0f, 1f)).toLong()
        val shown = if (fraction < .1f) first else page.project.frames.filter { frame -> frame.startMs <= wanted && frame.words.any { it.ayahNumber == verse } }
            .maxOfOrNull { frame -> frame.words.filter { it.ayahNumber == verse }.minOf { it.startMs } } ?: first
        return (shown + shift).coerceAtLeast(begins)
    }

    fun setPortrait(portrait: Boolean) {
        val current = mutableState.value
        val configuration = current.configuration ?: return
        template = template?.copy(shape = FrameShape.of(portrait))
        mutableState.value = current.copy(configuration = configuration.copy(portrait = portrait),
            currentProject = current.currentProject?.copy(shape = FrameShape.of(portrait)))
    }

    /** A render edit does not re-seek the decoder or copy ayah overrides into a different chapter. */
    fun updateSettings(project: StudioProject) {
        val current = mutableState.value
        if (!current.active || current.currentProject?.id != project.id) return
        chapterStyles = project.verseStyles
        chapterEffects = project.verseEffects
        chapterAnnotations = project.verseAnnotations
        editedFrames = project.frames
        editedLeadMs = project.leadInMs
        val nextTemplate = project.copy(id = "television-template", title = say(R.string.quran_television), surahId = 1, startAyah = 1, endAyah = 7,
            includeRecitation = true,
            frames = emptyList(), sourceLayoutFrames = emptyList(), sourceAudioPages = emptyList(), sourceAudioManifestKey = null,
            sourceAudioComplete = true, audioUri = null, timingAudioUri = null, timingOffsetMs = 0, timingSource = "manual",
            verseAnnotations = emptyMap(),
            verseStyles = emptyMap(), verseEffects = emptyMap(), updatedAt = 0)
        if (template != nextTemplate) { template = nextTemplate; revision++ }
        val entry = programme.items[current.item]
        if (entry.reciterId != project.reciterId || entry.studioReciter != project.studioReciter)
            programme = programme.readBy(project.reciterId, project.studioReciter, current.item.takeIf { programme.playlist })
        mutableState.value = current.copy(currentProject = project, configuration = current.configuration?.copy(
            reciterId = project.reciterId, studioReciter = project.studioReciter, portrait = project.portrait))
        refreshNextRendering()
    }

    fun retry() {
        val current = mutableState.value
        if (!current.active || current.preparing) return
        if (current.finished) { go(null, 0); return }
        val active = activePage ?: run {
            val place = current.target ?: TelevisionPlace(current.item, AyahRef(programme.items[current.item].surahId, programme.items[current.item].ayahs.first))
            mutableState.value = current.copy(preparing = true, error = null, status = say(R.string.preparing_first_page), target = place)
            generation++
            open(place.item, place.ref.ayah.takeIf { it > programme.items[place.item].ayahs.first }, 0f, null)
            return
        }
        val sourceChanged = active.project.reciterId != current.configuration?.reciterId || active.project.studioReciter != current.configuration?.studioReciter ||
            active.project.includeBasmalah != template?.includeBasmalah
        if (!sourceChanged && current.error != null && pageAfter(active) == null && playback.state.value.error == null && hasSuccessor(active)) {
            mutableState.value = current.copy(error = null)
            prepareAhead()
            return
        }
        // The recitation goes on from the verse that was on, whoever recites it now.
        val place = place() ?: TelevisionPlace(current.item, AyahRef(active.spec.surahId, active.spec.startAyah))
        generation++
        rollingLease = latestRollingLease.incrementAndGet()
        firstJob?.cancel(); nextJob?.cancel(); renderJob?.cancel(); handoffJob?.cancel()
        nextJob = null
        retained.clear(); chapterAnnotations = emptyMap(); editedFrames = emptyList()
        playback.setProject(null)
        mutableState.value = current.copy(preparing = true, waitingForNext = false, error = null, status = say(R.string.preparing_recitation_page), target = place)
        open(place.item, place.ref.ayah.takeIf { it > programme.items[place.item].ayahs.first }, 0f, null)
    }

    fun togglePlayback() {
        val current = mutableState.value
        if (!current.active || current.finished || current.error != null) return
        if (current.pausedByUser || !current.preparing && !playback.state.value.playing) {
            setPlaying(true)
        } else {
            // A user pause keeps the scene, decoder and in-flight page preparation in this session.
            mutableState.value = current.copy(pausedByUser = true)
            playback.pause()
        }
    }

    fun setPlaying(play: Boolean) {
        val current = mutableState.value
        if (!current.active || current.finished) return
        if (play) {
            mutableState.value = current.copy(pausedByUser = false)
            if (restartPreparation) {
                restartPreparation = false
                val place = current.target
                if (place == null) retry()
                else {
                    generation++
                    mutableState.value = mutableState.value.copy(preparing = true, error = null, status = null)
                    open(place.item, place.ref.ayah.takeIf { it > programme.items[place.item].ayahs.first }, 0f, null)
                }
            } else if (current.currentProject != null && !current.preparing) {
                playback.play()
                prepareAhead()
            }
            return
        }
        playback.pause()
        if (current.preparing && firstJob?.isActive == true) {
            restartPreparation = true
            generation++
            firstJob?.cancel()
            firstJob = null
        }
        nextJob?.cancel()
        nextJob = null
        mutableState.value = current.copy(pausedByUser = true, prefetching = false, waitingForNext = false,
            preparing = current.preparing && !restartPreparation)
    }

    fun stop() {
        val token = ++generation
        val lease = rollingLease
        val jobs = listOfNotNull(firstJob, nextJob, renderJob, handoffJob)
        jobs.forEach { it.cancel() }
        firstJob = null; nextJob = null; renderJob = null; handoffJob = null
        activePage = null; downloadedCycle = null
        restartPreparation = false
        programme = TelevisionProgramme(emptyList(), false); onRefused = {}; refused.clear(); accepted.clear(); passes = 0; heardSecond = -1
        retained.clear(); recent.clear(); chapterStyles = emptyMap(); chapterEffects = emptyMap(); chapterAnnotations = emptyMap(); editedFrames = emptyList()
        playback.stop(); playback.setProject(null)
        mutableState.value = TelevisionSessionState()
        scope.launch(NonCancellable) {
            jobs.forEach { it.join() }
            pageAudio.releaseRollingBefore(emptySet()) { token == generation && !mutableState.value.active && latestRollingLease.get() == lease }
        }
    }

    /** The decoder has already gone on to [page]. Its words follow at once, unless its look was changed while it waited. */
    private fun handoff(page: PreparedPage) {
        if (page.revision == revision) { activate(page, initial = false); prepareAhead(); return }
        if (handoffJob?.isActive == true) return
        val token = generation
        handoffJob = scope.launch {
            try {
                val ready = refresh(page, token)
                if (token != generation) return@launch
                replace(ready)
                activate(ready, initial = false)
                prepareAhead()
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { fail(error, token) }
        }
    }

    private fun activate(page: PreparedPage, initial: Boolean, verse: Int? = null, fraction: Float = 0f) {
        if (activePage?.project?.let { it.reciterId != page.project.reciterId || it.studioReciter != page.project.studioReciter } == true) editedFrames = emptyList()
        if (activePage?.spec?.surahId != page.spec.surahId) {
            chapterStyles = emptyMap(); chapterEffects = emptyMap(); chapterAnnotations = emptyMap(); editedFrames = emptyList()
        }
        activePage = page
        // One page behind stays in the player, so going a little back is as quick as going on.
        val behind = retained.indexOfFirst { it.sameOccurrence(page) } - 1
        if (behind > 0) repeat(behind) { retained.removeAt(0) }
        val project = windowProject(page)
        val current = mutableState.value
        val continuePlaying = !current.pausedByUser && (initial || playback.state.value.playing)
        val entry = programme.items[page.item]
        mutableState.value = current.copy(currentProject = project, currentPage = page.spec, chapterId = page.spec.surahId, item = page.item, target = null,
            configuration = if (programme.playlist) entry.queue(current.configuration?.portrait == true) else current.configuration,
            retainedPages = retained.map { it.key }.distinct().size, preparing = false, waitingForNext = false,
            error = null, status = null, finished = false)
        // Already queued page activation preserves the native playlist position and the global source clock.
        if (initial) playback.setProject(project, positionMs = timeOf(page, verse, fraction), keepPlaying = continuePlaying)
        else playback.setProject(project, keepPlaying = continuePlaying)
    }

    private fun pageAfter(page: PreparedPage): PreparedPage? = retained.firstOrNull { it.sourceStartMs == page.endMs }
    private fun lastReady(): PreparedPage? { var page = activePage ?: return null; while (true) page = pageAfter(page) ?: return page }

    /** A page is always ready after the one that is heard. Short ones are followed by more, so the next surah never waits for its sound. */
    private fun wantsMore(): Boolean {
        val active = activePage ?: return false
        val last = lastReady() ?: return false
        if (!hasSuccessor(last)) return false
        val following = retained.count { it.sourceStartMs > active.sourceStartMs }
        val heard = playback.state.value.positionMs - (template ?: active.project).leadInMs
        return following == 0 || following < PAGES_AHEAD && last.endMs - heard < READY_AHEAD_MS
    }

    private fun prepareAhead() {
        val token = generation
        if (nextJob?.isActive == true || mutableState.value.let { it.pausedByUser || it.preparing } || !wantsMore()) return
        mutableState.value = mutableState.value.copy(prefetching = true)
        nextJob = scope.launch {
            var failures = 0
            try {
                while (token == generation && wantsMore()) {
                    val last = lastReady() ?: break
                    try {
                        val next = following(last)
                        if (token != generation) return@launch
                        if (next == null) { publishWindow(); break }
                        val page = preparePage(next.second, next.first, if (next.second.startAyah == last.spec.endAyah + 1 && next.first == last.item) last.pass else last.pass + 1, last.endMs, token)
                        if (token != generation) return@launch
                        passes = maxOf(passes, page.pass)
                        replace(page)
                        playback.queueNextPage(page.sourcePage())
                        failures = 0
                        publishWindow()
                        evictRolling(token)
                        repository.retainChapters(retained.map { it.spec.surahId }.toSet() + 1)
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (error: Exception) {
                        if (token != generation) return@launch
                        // What is ready goes on being heard while this is tried again. It is said only once nothing is left to hear.
                        if (mutableState.value.waitingForNext) {
                            mutableState.value = mutableState.value.copy(error = error.told() ?: say(R.string.next_page_could_not_prepared_try))
                            break
                        }
                        failures++
                        for (half in 1..(4 * failures).coerceAtMost(40)) { delay(500); if (mutableState.value.waitingForNext) break }
                    }
                }
            } finally {
                if (nextJob == currentCoroutineContext()[Job]) nextJob = null
                if (token == generation) mutableState.value = mutableState.value.copy(prefetching = false)
            }
        }
    }

    /** Shows the pages that have joined the player. */
    private fun publishWindow() {
        val active = activePage ?: return
        val project = windowProject(active)
        mutableState.value = mutableState.value.copy(currentProject = project, waitingForNext = false, retainedPages = retained.map { it.key }.distinct().size)
        playback.setProject(project)
    }

    private fun refreshNextRendering() {
        val token = generation
        if (retained.none { it.revision != revision && !it.sameOccurrence(activePage ?: return) }) return
        renderJob?.cancel()
        renderJob = scope.launch {
            try {
                for (page in retained.toList()) {
                    if (activePage?.sameOccurrence(page) == true) continue
                    val updated = refresh(page, token)
                    if (token != generation) return@launch
                    if (retained.any { it.sameOccurrence(page) }) replace(updated)
                }
                activePage?.let { mutableState.value = mutableState.value.copy(currentProject = windowProject(it)) }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { if (token == generation) mutableState.value = mutableState.value.copy(error = error.told()) }
        }
    }

    private suspend fun preparePage(spec: QuranAudioPageSpec, item: Int, pass: Int, sourceStart: Long, token: Int): PreparedPage {
        val entry = programme.items.getOrNull(item) ?: tell(say(R.string.television_session_has_ended))
        val settings = template ?: tell(say(R.string.television_session_has_ended))
        val project = pageProject(spec, entry, settings)
        val downloaded = pinnedPages(entry).firstOrNull { it.referenceKey == spec.referenceKey() }?.audioKey
        val pinned = downloaded?.let { pageAudio.restoreTrusted(it) }?.takeIf(::televisionOpeningReady)
        // Compressing the sound of a page takes longer than fetching it, so it is left out whenever the screen would have to wait for it.
        val awaited = mutableState.value.let { it.preparing || it.waitingForNext || it.target != null } ||
            (lastReady()?.endMs ?: 0L) - (playback.state.value.positionMs - settings.leadInMs) < SOON_MS
        val prepared = pinned ?: pageAudio.loadPage(project, repository, spec, AudioPageOwnership.Rolling, awaited = awaited && downloaded == null)
        if (token != generation) throw CancellationException()
        val page = refresh(PreparedPage(spec, prepared.key, prepared.timing, project, sourceStart, -1, item, pass), token)
        recent.remove(page.key); recent[page.key] = page
        while (recent.size > KEPT_PAGES) recent.remove(recent.keys.first())
        return page
    }
    /** The downloaded pages of a cycle, while its own reciter is heard. */
    private fun pinnedPages(entry: TelevisionItem): List<TelevisionCyclePage> = downloadedCycle?.takeIf {
        it.configuration.reciterId == entry.reciterId && it.configuration.studioReciter == entry.studioReciter }?.pages?.filter { it.surahId == entry.surahId }.orEmpty()

    private suspend fun refresh(page: PreparedPage, token: Int): PreparedPage {
        var result = page
        while (result.revision != revision) {
            currentCoroutineContext().ensureActive()
            val snapshot = revision
            val settings = template ?: tell(say(R.string.television_session_has_ended))
            val entry = programme.items.getOrNull(result.item) ?: tell(say(R.string.television_session_has_ended))
            val project = pageProject(result.spec, entry, settings)
            if (result.project.reciterId != entry.reciterId || result.project.studioReciter != entry.studioReciter ||
                result.project.includeBasmalah != project.includeBasmalah) {
                val prepared = pageAudio.loadPage(project, repository, result.spec, AudioPageOwnership.Rolling)
                result = result.copy(key = prepared.key, timing = prepared.timing)
            }
            val timing = result.timing
            val delta = result.sourceStartMs + project.leadInMs
            val frames = shiftFrames(framesForProject(project, timing.words), delta)
            val timed = project.copy(frames = frames, sourceLayoutFrames = frames, timingAudioUri = timing.audioUri,
                timingOffsetMs = 0, timingSource = timing.source, sourceAudioManifestKey = result.key,
                sourceAudioPages = listOf(timing.sourcePages.single().copy(startMs = result.sourceStartMs)),
                sourceAudioComplete = !hasSuccessor(result))
            val info = prepareProjectAnnotations(context, timed, repository)
            if (token != generation) throw CancellationException()
            result = result.copy(timing = timing, project = timed.copy(verseAnnotations = info), revision = snapshot)
        }
        return result
    }

    private fun windowProject(current: PreparedPage): StudioProject {
        val settings = template ?: current.project
        val sameChapter = retained.filter { it.pass == current.pass }
        val pageFrames = sameChapter.associateWith { shiftFrames(it.project.frames, settings.leadInMs - it.project.leadInMs) }
        val words = sameChapter.flatMap { pageFrames.getValue(it).flatMap { frame -> frame.words } }
        val ayahs = words.map { it.ayahNumber }.toSet()
        chapterStyles = chapterStyles.filterKeys { it in ayahs }
        chapterEffects = chapterEffects.filterKeys { it in ayahs }
        chapterAnnotations = chapterAnnotations.filterKeys { it in ayahs }
        val frames = preserveEditedGroups(pageFrames.values.flatten(), settings.leadInMs)
        return settings.copy(id = current.project.id, title = current.project.title, surahId = current.spec.surahId,
            includeRecitation = true,
            startAyah = sameChapter.minOf { it.spec.startAyah }, endAyah = sameChapter.maxOf { it.spec.endAyah },
            timingAudioUri = current.timing.audioUri, timingOffsetMs = 0, timingSource = current.timing.source,
            frames = frames, sourceLayoutFrames = pageFrames.values.flatten(),
            sourceAudioPages = retained.map { it.sourcePage() },
            sourceAudioManifestKey = current.key, sourceAudioComplete = !hasSuccessor(retained.lastOrNull() ?: current),
            verseStyles = chapterStyles, verseEffects = chapterEffects,
            verseAnnotations = sameChapter.flatMap { it.project.verseAnnotations.entries }.associate { it.toPair() } + chapterAnnotations,
            leadInMs = settings.leadInMs, tailOutMs = settings.tailOutMs)
    }

    private fun preserveEditedGroups(sourceFrames: List<StudioFrame>, leadMs: Long): List<StudioFrame> {
        data class Identity(val surah: Int, val ayah: Int, val word: Int, val start: Long, val end: Long)
        fun identity(word: TimedWord) = Identity(word.surahId, word.ayahNumber, word.wordIndex, word.startMs, word.endMs)
        val remaining = sourceFrames.flatMap { it.words }.groupBy(::identity).mapValues { ArrayDeque(it.value) }.toMutableMap()
        fun take(word: TimedWord): TimedWord? = remaining[identity(word)]?.removeFirstOrNull()
        fun rebound(frame: StudioFrame): StudioFrame? = frame.words.mapNotNull(::take).takeIf { it.isNotEmpty() }?.let {
            frame.copy(words = it, startMs = it.first().startMs, endMs = it.maxOf { word -> word.endMs })
        }
        val edited = shiftFrames(editedFrames, leadMs - editedLeadMs).mapNotNull(::rebound)
        return (edited + sourceFrames.mapNotNull(::rebound)).sortedBy { it.startMs }
    }

    private fun replace(page: PreparedPage) {
        val at = retained.indexOfFirst { it.sameOccurrence(page) }
        if (at >= 0) retained[at] = page else { retained.add(page); retained.sortBy { it.sourceStartMs } }
        if (activePage?.sameOccurrence(page) == true) activePage = page
    }
    private suspend fun evictRolling(token: Int) {
        val lease = rollingLease
        pageAudio.releaseRollingBefore(retained.map { it.key }.toSet() + recent.keys) { token == generation && latestRollingLease.get() == lease }
    }
    private suspend fun accepted(item: Int): Boolean {
        if (item in accepted) return true
        if (item in refused) return false
        val accepts = programme.accepts?.invoke(item) ?: true
        if (accepts) accepted += item else refused += item
        return accepts
    }
    private suspend fun following(page: PreparedPage): Pair<Int, QuranAudioPageSpec>? {
        if (page.spec.endAyah < programme.items[page.item].ayahs.last) return page.item to pageFrom(page.item, page.spec.endAyah + 1, quick = false)
        val next = programme.next(page.item) ?: return null
        if (!accepted(next)) return null
        return next to pageFrom(next, programme.items[next].ayahs.first, quick = false)
    }
    /**
     * The page of the Mushaf from verse [from] on. [quick] stops after its first verses, so a place that was asked for is heard sooner and the
     * rest of the page follows. A page that is still on the device is taken whole.
     */
    private suspend fun pageFrom(item: Int, from: Int, quick: Boolean): QuranAudioPageSpec {
        val entry = programme.items.getOrNull(item) ?: tell(say(R.string.television_session_has_ended))
        fun QuranAudioPageSpec.fits() = surahId == entry.surahId && from in startAyah..endAyah && startAyah >= entry.ayahs.first && endAyah <= entry.ayahs.last
        pinnedPages(entry).firstOrNull { it.spec().fits() && (quick || it.startAyah == from) }?.let { return it.spec() }
        if (quick) recent.values.lastOrNull { it.spec.fits() && it.project.reciterId == entry.reciterId && it.project.studioReciter == entry.studioReciter }?.let { return it.spec }
        val chapter = (template ?: tell(say(R.string.television_session_has_ended))).copy(surahId = entry.surahId, startAyah = entry.ayahs.first, endAyah = entry.ayahs.last,
            reciterId = entry.reciterId, studioReciter = entry.studioReciter)
        val page = pageAudio.pages(chapter, repository).firstOrNull { from in it.startAyah..it.endAyah } ?: tell(say(R.string.source_incomplete))
        val end = if (quick) televisionOpeningEnd(repository.verses(entry.surahId).filter { it.number in from..page.endAyah }) else null
        return page.copy(startAyah = from, endAyah = end ?: page.endAyah)
    }
    private fun pageProject(spec: QuranAudioPageSpec, entry: TelevisionItem, settings: StudioProject): StudioProject = settings.copy(
        id = UUID.randomUUID().toString(), title = say(R.string.television_page, repository.surahs.first { it.id == spec.surahId }.name, spec.page),
        surahId = spec.surahId, startAyah = spec.startAyah, endAyah = spec.endAyah, reciterId = entry.reciterId, studioReciter = entry.studioReciter, includeBasmalah = true,
        frames = emptyList(), sourceLayoutFrames = emptyList(), sourceAudioPages = emptyList(), sourceAudioManifestKey = null,
        verseAnnotations = emptyMap(), verseStyles = emptyMap(), verseEffects = emptyMap(), audioUri = null, timingAudioUri = null,
        timingOffsetMs = 0, timingSource = "manual", includeRecitation = true)
    private fun hasSuccessor(page: PreparedPage): Boolean = page.spec.endAyah < (programme.items.getOrNull(page.item)?.ayahs?.last ?: 0) ||
        programme.next(page.item).let { it != null && it !in refused }
    private fun fail(error: Exception, token: Int) { if (token == generation) mutableState.value = mutableState.value.copy(
        preparing = false, prefetching = false, status = null, error = error.told() ?: say(R.string.recitation_not_prepared)) }
    private fun TelevisionCyclePage.spec() = QuranAudioPageSpec(page, surahId, startAyah, endAyah)
    private fun QuranAudioPageSpec.referenceKey() = "$surahId-$page-$startAyah-$endAyah"
    private data class PreparedPage(val spec: QuranAudioPageSpec, val key: String, val timing: TimedChapter,
        val project: StudioProject, val sourceStartMs: Long, val revision: Int, val item: Int, val pass: Int) {
        val endMs: Long get() = sourceStartMs + timing.durationMs
        fun sourcePage() = timing.sourcePages.single().copy(startMs = sourceStartMs)
        fun sameOccurrence(other: PreparedPage) = spec == other.spec && sourceStartMs == other.sourceStartMs
    }
    companion object {
        private val latestRollingLease = AtomicLong()
        private const val PAGES_AHEAD = 3
        private const val READY_AHEAD_MS = 90_000L
        private const val KEPT_PAGES = 12
        private const val SOON_MS = 20_000L
    }
}

/** The verse where a page can be divided, or null when it is short enough to be prepared at once. */
internal fun televisionOpeningEnd(verses: List<Verse>): Int? {
    val sizes = verses.map { it.publisherTokens().size }
    var heard = 0
    for (index in verses.indices) {
        heard += sizes[index]
        if (heard >= 20) return verses[index].number.takeIf { sizes.sum() - heard >= 12 }
    }
    return null
}
