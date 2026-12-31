package com.ruttilat.studio.ui.studio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.OwnContent
import com.ruttilat.studio.data.PUBLISHER_METADATA_AGE_MS
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.ReciterPresentation
import com.ruttilat.studio.data.ReciterQuery
import com.ruttilat.studio.data.StudioReciter
import com.ruttilat.studio.data.chapterRiwayah
import com.ruttilat.studio.data.missingStudioTiming
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.presentation
import com.ruttilat.studio.data.requiredStudioRanges
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.spokenKind
import com.ruttilat.studio.data.spokenName
import com.ruttilat.studio.data.tell
import com.ruttilat.studio.data.told
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.design.readersLabel
import com.ruttilat.studio.ui.listening.ListeningPerson
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.beginning
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ValueRow
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.ListeningCatalogCheck
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningReader
import com.ruttilat.studio.ui.listening.PER_SOURCE
import com.ruttilat.studio.ui.listening.ReaderTiming
import com.ruttilat.studio.ui.listening.SourceHeading
import com.ruttilat.studio.ui.listening.SourceOrderSheet
import com.ruttilat.studio.ui.listening.catalog
import com.ruttilat.studio.ui.listening.chapterIds
import com.ruttilat.studio.ui.listening.listeningProviders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@Composable
fun StudioReciterButton(vm: RuttilatViewModel) {
    val project = vm.editor ?: return
    var asked by rememberSaveable(stateSaver = UntimedRecording.Saver) { mutableStateOf<UntimedRecording?>(null) }
    val sound = project.sound
    StudioProjectReciterButton(
        vm, project.reciterId.takeIf { project.studioReciter == null }, project.studioReciter,
        project.requiredStudioRanges(), title = say(R.string.video_reciter), requireTiming = !vm.televisionActive, riwayah = project.riwayah, onSelect = vm::selectStudioReciter,
        tag = "studio-reciter-select", surah = project.surahId, onUntimed = if (vm.televisionActive) null else { chosen -> asked = chosen }, note = if (sound != null) say(R.string.sound_and_picture_only) else null,
    )
    asked?.let { chosen -> RecordingUseSheet(vm, project, chosen) { asked = null } }
}

/** How many recordings of one source are asked before it is opened. The rest wait for whoever opens it. */
private const val MOST_ASKED = 14
/** Those without times are opened like a source, though they come from all of them. */
private const val UNTIMED = "untimed"

/** The reciter as a row of a group: who it is now, and the sheet of all of them behind it. */
@Composable
internal fun StudioProjectReciterButton(
    vm: RuttilatViewModel,
    selectedId: Int?,
    selectedEdition: StudioReciter?,
    requiredRanges: Map<Int, IntRange> = emptyMap(),
    title: String = say(R.string.project_reciter),
    tag: String = "create-reciter-select",
    /** The studio offers readers of its narration that the verses can follow. The television also plays the rest. */
    requireTiming: Boolean = true,
    riwayah: Riwayah = Riwayah.HAFS,
    /** Raised by a button elsewhere that cannot go on without a reciter. */
    asked: Int = 0,
    note: String? = null,
    extra: @Composable RowScope.() -> Unit = {},
    /** The recording without times that was chosen, and what choosing one does. Where it does nothing they are not offered. */
    untimed: UntimedRecording? = null,
    surah: Int = requiredRanges.keys.firstOrNull { it != 1 || requiredRanges.size == 1 } ?: 1,
    onUntimed: ((UntimedRecording) -> Unit)? = null,
    /** Goes to the surah of a chosen recording. Without it the recording has to hold the surah that is asked for. */
    onSurah: ((Int) -> Unit)? = null,
    onSelect: (Int?, StudioReciter?) -> Unit,
) {
    // Only the name of a reciter who is chosen already is read before anything is asked for.
    if (selectedId != null) LaunchedEffect(vm) {
        while (true) {
            vm.ensureStudioReciters()
            delay(PUBLISHER_METADATA_AGE_MS - System.currentTimeMillis() % PUBLISHER_METADATA_AGE_MS + 1L)
        }
    }
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(asked) { if (asked > 0) open = true }
    val options = remember(vm.studioReciters, requireTiming, riwayah) {
        vm.studioReciters.filter { !requireTiming || chapterRiwayah(it.riwayah) == riwayah }.map { it.presentation() }
    }
    val selected = options.firstOrNull { it.id == selectedId }
    val source = listeningProviders.firstOrNull { it.id == selectedEdition?.sourceId }
    val name = (untimed?.track?.readerName ?: selectedEdition?.name ?: selected?.name)?.let(::spokenName) ?: if (selectedId != null && vm.recitersLoading) say(R.string.loading_reciters_list) else say(R.string.choose_reciter)
    val from = untimed?.track?.let { track -> listOfNotNull(track.sourceName, track.title.takeIf { track.id.chapterId.chapterOrdinal() == null }).joinToString(" · ") } ?: source?.name ?: selected?.detail?.let(::spokenKind) ?: say(R.string.own_content).takeIf { selectedEdition?.sourceId == com.ruttilat.studio.data.OwnContent.SOURCE }
    ValueRow(title, name, tag, note = listOfNotNull(from, note).joinToString("\n").ifEmpty { null }, icon = Icons.Outlined.RecordVoiceOver, extra = extra) { open = true }
    if (open) StudioReciterSourcesDialog(vm, selectedId, selectedEdition, requiredRanges, options, requireTiming, riwayah, surah,
        onUntimed = onUntimed?.let { choose -> { chosen -> open = false; choose(chosen) } },
        onSurah = onSurah,
        onSelect = { id, edition -> open = false; onSelect(id, edition) },
        onDismiss = { open = false },
    )
}

@Composable
private fun StudioReciterSourcesDialog(
    vm: RuttilatViewModel,
    selectedId: Int?,
    selectedEdition: StudioReciter?,
    requestedRanges: Map<Int, IntRange>,
    quranComOptions: List<ReciterPresentation>,
    requireTiming: Boolean,
    riwayah: Riwayah,
    surah: Int,
    onUntimed: ((UntimedRecording) -> Unit)?,
    onSurah: ((Int) -> Unit)?,
    onSelect: (Int?, StudioReciter?) -> Unit,
    onDismiss: () -> Unit,
) {
    var door by rememberSaveable { mutableStateOf(ReciterDoor.HOME) }
    val searches = door == ReciterDoor.SOURCES
    var doorQuery by rememberSaveable(door) { mutableStateOf("") }
    var sourceId by rememberSaveable { mutableStateOf<String?>(null) }
    var directQuery by rememberSaveable { mutableStateOf("") }
    var sourceQuery by rememberSaveable { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var checked by remember { mutableStateOf<String?>(null) }
    var validation by remember { mutableStateOf<Job?>(null) }
    var issue by remember { mutableStateOf<String?>(null) }
    var referenceChapter by rememberSaveable { mutableIntStateOf(1) }
    var choosingChapter by rememberSaveable { mutableStateOf(false) }
    val requiredRanges = if (requireTiming && requestedRanges.isEmpty())
        mapOf(referenceChapter to 1..QuranStructure.ayahCount(referenceChapter, riwayah)) else requestedRanges
    val window = vm.studioCatalogWindow
    var editions by remember(window) { mutableStateOf<List<ListeningReader>?>(null) }
    val model = vm.listening
    val shared = (model.catalog as? ListeningLoad.Ready)?.value
    val bySource = remember(shared) { shared?.readers.orEmpty().filterNot { it.isArchive || it.translation }.groupBy { it.sourceId } }
    val scope = rememberCoroutineScope()
    val resolver = vm.studioRecitationSources
    val query = if (sourceId == null) directQuery else sourceQuery
    val nameQuery = remember(query) { ReciterQuery(query) }
    val searchingAll = sourceId == null && directQuery.isNotBlank()
    val activeSource = listeningProviders.firstOrNull { it.id == sourceId }
    val showQuranCom = searches && (sourceId == null || sourceId == "quran.com") && (!requireTiming || riwayah in resolver.sources.getValue("quran.com").timedRiwayat)
    val targets = if (sourceId == null) resolver.sources.filter { (id, source) -> id != "quran.com" && (!requireTiming || riwayah in source.timedRiwayat) }.keys.toList() else
        listOfNotNull(sourceId?.takeUnless { it == "quran.com" || it !in resolver.sources })
    /** Every source stands with a few of its reciters below it, and is asked for no more than those until it is opened. */
    val browsing = sourceId == null && !searchingAll
    /** The sources that came into view. */
    val seen = remember(requiredRanges, retry, window) { mutableStateMapOf<String, Boolean>() }
    var arranging by rememberSaveable { mutableStateOf(false) }
    val sourceCatalogs = targets.map { id ->
        val rows = bySource[id].orEmpty()
        val state: ListeningLoad<List<ListeningReader>> = when {
            rows.isNotEmpty() || model.catalogChecks[id] == ListeningCatalogCheck.READY -> ListeningLoad.Ready(rows)
            model.catalogChecks[id] == ListeningCatalogCheck.FAILED -> ListeningLoad.Error(say(R.string.source_reciters_failed))
            else -> ListeningLoad.Loading
        }
        id to state
    }
    /** The list kept on the device is shown while the source is asked for the present one. Until it comes, what is not found is not yet missing. */
    fun arriving(id: String) = model.catalogChecks[id] == ListeningCatalogCheck.LOADING
    val verified = remember(requiredRanges, retry, window) { mutableStateMapOf<String, ListeningReader>() }
    /** The readers that were asked and did not fit, and whether that is known or the question failed. */
    val refused = remember(requiredRanges, retry, window) { mutableStateMapOf<String, Boolean>() }
    var checkingNative by remember { mutableStateOf(false) }
    val nativeWords = remember(requiredRanges, retry, window) { mutableStateMapOf<Int, ReaderTiming?>() }
    LaunchedEffect(showQuranCom, requiredRanges, quranComOptions, query, retry, window, browsing, browsing && seen["quran.com"] == true) {
        if (!showQuranCom || !requireTiming || browsing && seen["quran.com"] != true) return@LaunchedEffect
        val options = quranComOptions.filter { it.available && it.id !in nativeWords && it.nameIndex.matches(nameQuery) }
        checkingNative = options.isNotEmpty()
        try {
            if (query.isNotBlank()) delay(160)
            if (browsing) {
                for (few in options.chunked(3)) {
                    if (nativeWords.count { it.value != null } >= PER_SOURCE) break
                    few.map { option -> launch { try { nativeWords[option.id] = vm.studioTiming(option.id, null, requiredRanges, riwayah) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { } } }.forEach { it.join() }
                }
                return@LaunchedEffect
            }
            val permits = Semaphore(3)
            options.map { option -> launch {
                permits.withPermit {
                    try { nativeWords[option.id] = vm.studioTiming(option.id, null, requiredRanges, riwayah) }
                    catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { }
                }
            } }.forEach { it.join() }
        } finally { checkingNative = false }
    }

    suspend fun timed(reader: ListeningReader): ReaderTiming? = vm.repository?.of(riwayah)?.let { quran -> vm.studioWordTimings.externalReader(reader, requiredRanges, quran) }
    suspend fun eligible(reader: ListeningReader): ReaderTiming? = try { timed(reader) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
    fun fits(reader: ListeningReader) = requiredRanges.keys.all { chapter -> reader.supportsChapter(chapter.toString()) }
    fun open(rows: List<ListeningReader>) = rows.filter { requireTiming && it.key !in verified && it.key !in refused && it.nameIndex.matches(nameQuery) && fits(it) }

    // Nothing is asked of any source before the search is opened.
    LaunchedEffect(sourceId, searchingAll, retry, window, searches) {
        if (!searches) return@LaunchedEffect
        if (showQuranCom) vm.ensureStudioReciters()
        targets.forEach(model::loadCatalogSource)
    }
    // Those without times are a list of their own, from every source together, and are never mixed with the others.
    val listsUntimed = onUntimed != null && requireTiming
    val seeksUntimed = searches && listsUntimed && (sourceId == UNTIMED || sourceId == null && (searchingAll || vm.showsUntimed))
    val favours = door == ReciterDoor.FAVOURITES
    LaunchedEffect(seeksUntimed, favours, window) { if (seeksUntimed || favours && model.favoriteReciters.isNotEmpty()) model.loadFullCatalog() }
    val people = com.ruttilat.studio.ui.listening.rememberReciterIndex(remember(seeksUntimed, favours, shared) { if (seeksUntimed || favours) shared?.readers.orEmpty().filterNot { it.translation } else emptyList() })
    val untimed = rememberUntimedPeople(people, query, seeksUntimed)
    var person by rememberSaveable { mutableStateOf<String?>(null) }
    val opened = remember(person, people, shared) { person?.let { key -> people[key]?.person ?: shared?.readers.orEmpty().filter { !it.isArchive && it.personKey == key }.takeIf { it.isNotEmpty() }?.let { ListeningPerson(key, it.first().name, it.firstNotNullOfOrNull { one -> one.portraitUrl }, it) } } }

    /** The sources that were asked for their first people, and whether that is over. */
    val asked = remember(requiredRanges, retry, window) { mutableStateMapOf<String, Boolean>() }
    /** In how many sources each person is, for the best known of a source to stand first. */
    val known = remember(shared) { shared?.readers.orEmpty().groupBy { it.personKey }.mapValues { (_, own) -> own.distinctBy { it.sourceId }.size } }
    // Each source is asked by itself, so a list that arrives does not begin the questions of the others again.
    val permits = remember { Semaphore(4) }
    for ((id, state) in sourceCatalogs) key(id) {
        val partial = arriving(id)
        LaunchedEffect(state, partial, query, requiredRanges, retry, window, browsing, browsing && seen[id] == true) {
            if (browsing && seen[id] != true) return@LaunchedEffect
            val candidates = open((state as? ListeningLoad.Ready ?: return@LaunchedEffect).value).ifEmpty { if (browsing) asked[id] = !partial; return@LaunchedEffect }.sortedByDescending { it.timing != null }
            suspend fun check(reader: ListeningReader) = permits.withPermit {
                try { timed(reader).let { timing -> if (timing != null) verified[reader.key] = reader.copy(timing = timing) else if (!partial) refused[reader.key] = true } }
                catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { if (!partial) refused[reader.key] = false }
            }
            if (browsing) {
                if (asked[id] == true) return@LaunchedEffect
                asked[id] = false
                // The best known people of the source first, and no more of them than are shown.
                for (reader in candidates.sortedWith(compareByDescending<ListeningReader> { it.timing != null }.thenByDescending { known[it.personKey] ?: 0 }).take(MOST_ASKED)) {
                    if (verified.values.filter { it.sourceId == id }.distinctBy { it.personKey }.size >= PER_SOURCE) break
                    check(reader)
                }
                asked[id] = !partial
                return@LaunchedEffect
            }
            if (query.isNotBlank()) delay(250)
            candidates.map { reader -> launch { check(reader) } }.forEach { it.join() }
        }
    }

    val home = rememberLazyListState()
    var place by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    fun keepPlace() { if (sourceId == null && editions == null) place = home.firstVisibleItemIndex to home.firstVisibleItemScrollOffset }
    fun back() {
        if (checked != null) {
            validation?.cancel()
            return
        }
        issue = null
        if (!searches || sourceId == null && editions == null) { door = ReciterDoor.HOME; return }
        if (editions != null) {
            editions = null
        } else {
            sourceQuery = ""
            sourceId = null
        }
    }
    /** A recording from a list, or one that was brought: a reciter with times where there are any, and otherwise a recording to be used as it is. */
    fun take(track: ListeningTrack) {
        checked = track.id.toString(); issue = null
        validation = scope.launch {
            try {
                val own = track.surahOf()
                val moves = onSurah != null && own != null && own != surah
                val chapter = track.id.chapterId.chapterOrdinal()
                // The same reciter is asked for the surah of the video, where the video cannot go to another.
                val wanted = if (moves || chapter == null || chapter == surah) track else track.copy(id = ListeningTrackId(track.id.sourceId, track.id.readerId, surah.toString()), title = MushafStructure.arabicSurahName(surah)).also { other ->
                    val held = if (track.id.sourceId == OwnContent.SOURCE) emptySet() else resolver.sources[track.id.sourceId]?.availableChapterIds(other.id.readerId).orEmpty()
                    if (surah.toString() !in held) tell(say(R.string.recording_of_another_surah, MushafStructure.surahName(chapter)))
                }
                val ranges = if (moves) mapOf(own to 1..QuranStructure.ayahCount(own, riwayah)) else requiredRanges
                when (val offer = vm.offerOf(wanted, ranges, riwayah)) {
                    is RecordingOffer.Timed -> { if (moves) onSurah(own); onSelect(offer.id, offer.edition) }
                    is RecordingOffer.Untimed -> if (onUntimed == null) issue = missingStudioTiming else { if (moves) onSurah(own); onUntimed(offer.recording) }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { issue = error.told() ?: say(R.string.timing_edition_could_not_checked_try) }
            finally { checked = null }
        }
    }
    fun selectExternal(reader: ListeningReader) {
        keepPlace()
        checked = reader.key
        issue = null
        validation = scope.launch {
            try {
                val provider = resolver.sources.getValue(reader.sourceId)
                if (reader.needsEditions) {
                    editions = provider.editions(reader).mapNotNull { edition ->
                        if (!requireTiming) return@mapNotNull edition.takeIf { !it.isArchive && it.chapterIds?.isEmpty() != true }
                        if (!requiredRanges.keys.all { edition.supportsChapter(it.toString()) }) return@mapNotNull null
                        val timing = eligible(edition)
                        timing?.let { edition.copy(timing = it) }
                    }.let { found -> if (requireTiming) found.sortedByDescending { it.timing } else found }
                    if (editions.isNullOrEmpty()) issue = if (requireTiming) say(R.string.no_edition_with_timing_range) else say(R.string.reciter_has_no_recorded_surahs)
                } else {
                    val choice = StudioReciter(reader.sourceId, reader.id, reader.name)
                    if (!requireTiming) {
                        onSelect(null, choice)
                        return@launch
                    }
                    val ranges = requiredRanges.ifEmpty {
                        val chapter = (reader.chapterIds ?: provider.availableChapterIds(reader.id))
                            .mapNotNull(String::toIntOrNull).minOrNull()
                            ?: tell(say(R.string.timing_edition_could_not_checked_try))
                        mapOf(chapter to (1..1))
                    }
                    check(vm.studioTiming(null, choice, ranges, riwayah) != null) { missingStudioTiming }
                    onSelect(null, choice)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                issue = error.told()
                    ?: say(R.string.timing_edition_could_not_checked_try)
            } finally { checked = null }
        }
    }

    // The list is built from settled values: a check that finishes while rows are measured must wait for the next frame.
    val native = nativeWords.toMap()
    val fitting = verified.toMap()
    val recitersFailed = vm.recitersError != null
    val nativeBusy = checkingNative || vm.recitersLoading
    val unfit = refused.toMap()
    val firstAsked = asked.toMap()
    val catalogBusy = if (browsing) firstAsked.values.any { !it } else sourceCatalogs.any { (_, state) -> state is ListeningLoad.Ready && open(state.value).isNotEmpty() } || targets.any(::arriving)
    val inside = remember(sourceId, editions == null) { LazyListState() }
    var searchedFor by remember { mutableStateOf(directQuery) }
    LaunchedEffect(directQuery) { if (directQuery != searchedFor) { searchedFor = directQuery; home.scrollToItem(0) } }
    // A source has a shorter title than the list of sources, and a list at its end would settle elsewhere: the place is put back after the first frame.
    val atHome = sourceId == null && editions == null
    LaunchedEffect(atHome) {
        if (!atHome) return@LaunchedEffect
        val (row, offset) = place ?: return@LaunchedEffect
        withFrameNanos { }
        home.scrollToItem(row, offset)
        place = null
    }
    // Every source says for itself what the search found in it.
    fun answer(named: Boolean, busy: Boolean, failed: Boolean) = say(when {
        busy -> R.string.checking_timing_reciters_chosen_verses
        !named -> if (query.isBlank()) R.string.no_recitation_with_timing_fits_range else R.string.no_reciter_of_this_name
        failed -> R.string.timing_not_checked
        else -> R.string.name_without_timing_here
    })
    RuttilatSheet(onDismiss, title = when (door) { ReciterDoor.LISTS -> say(R.string.door_lists); ReciterDoor.FAVOURITES -> say(R.string.favourites); ReciterDoor.LINK -> say(R.string.door_link); else -> null } ?: activeSource?.name ?: if (sourceId == UNTIMED) say(R.string.untimed_reciters) else if (requireTiming) say(R.string.video_reciter) else say(R.string.television_reciter), stays = true) {
        BackHandler(checked != null || door != ReciterDoor.HOME) { back() }
        if (opened != null && onUntimed != null) UntimedRecordings(model, opened, surah, riwayah, { person = null }, if (favours) { one -> person = null; onSelect(one.id.toIntOrNull().takeIf { one.sourceId == "quran.com" }, if (one.sourceId == "quran.com") null else StudioReciter(one.sourceId, one.id, one.name)) } else null, onUntimed)
        else if (door == ReciterDoor.HOME) {
            LaunchedEffect(Unit) { if (onUntimed != null) model.loadPlaylists() }
            val used = remember(vm.projects, riwayah, requireTiming) { if (!requireTiming) emptyList() else vm.projects.filter { it.riwayah == riwayah && it.sound == null && it.reciterDisplayName.isNotBlank() && it.studioReciter?.sourceId != OwnContent.SOURCE }
                .sortedByDescending { it.updatedAt }.distinctBy { it.studioReciter?.let { one -> one.sourceId to one.editionId } ?: it.reciterId }.take(4) }
            ReciterDoors(vm, onUntimed != null, used, { door = it; issue = null }) { one -> onSelect(one.reciterId.takeIf { one.studioReciter == null }, one.studioReciter) }
        } else if (!searches) {
            Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton({ back() }, Modifier.testTag("door-back")) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back)) }
                if (door != ReciterDoor.LINK) SearchField(doorQuery, { doorQuery = it }, say(if (favours) R.string.search_reciter else R.string.search_recordings), Modifier.weight(1f).testTag("door-query"))
                else Text(say(R.string.other_ways), Modifier.clickable(role = Role.Button, onClick = { back() }).padding(vertical = 12.dp), style = MaterialTheme.typography.titleSmall, color = Muted)
            }
            if (checked != null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("studio-edition-verifying"))
            issue?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            when (door) {
                ReciterDoor.LISTS -> ListedRecordings(model, doorQuery, surah, checked != null) { take(it) }
                ReciterDoor.FAVOURITES -> {
                    val loved = remember(people, model.favoriteReciters, doorQuery) { people.search(doorQuery, people.entries.filter { it.key in model.favoriteReciters }) }
                    FavouriteReciters(model, loved, model.catalogPendingSourceIds.isNotEmpty() || model.catalog is ListeningLoad.Loading) { entry ->
                        if (onUntimed != null) person = entry.key else { door = ReciterDoor.SOURCES; directQuery = entry.name }
                    }
                }
                else -> BroughtRecordings(vm, surah) { take(it) }
            }
        }
        else Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { back() }) {
                        if (checked != null) Icon(Icons.Outlined.Close, say(R.string.cancel_check)) else Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back))
                    }
                    SearchField(query, { if (sourceId == null) directQuery = it else sourceQuery = it }, if (sourceId == null) say(R.string.search_reciter) else say(R.string.search_reciter),
                        Modifier.weight(1f).testTag("reciter-picker-query"))
                }
                if (sourceId == null && !searchingAll) Text(if (requireTiming) say(R.string.reciters_with_word_by_word_timing, riwayah.label) else say(R.string.verse_timing_enough_television), style = MaterialTheme.typography.bodySmall, color = Muted)
                if (listsUntimed && browsing) ToggleRow(say(R.string.show_untimed_reciters), vm.showsUntimed, { vm.showsUntimed = it }, Modifier.overMargin().testTag("show-untimed"), say(R.string.show_untimed_about))
                if (requireTiming && requestedRanges.isEmpty()) {
                    val name = vm.repository?.surahs?.firstOrNull { it.id == referenceChapter }?.name.orEmpty()
                    TextButton(onClick = { choosingChapter = true }, enabled = checked == null) {
                        Text(say(R.string.checking_timing_surah, name))
                    }
                }
                if (checked != null || !browsing && (catalogBusy || checkingNative || (showQuranCom && vm.recitersLoading) || sourceCatalogs.any { it.second is ListeningLoad.Loading })) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().testTag("studio-edition-verifying"))
                }
                issue?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 240.dp).testTag("reciter-picker-list"), if (atHome) home else inside) {
                    beginning()
                    val variants = editions
                    if (variants != null) {
                        items(variants, key = { it.key }) { reader ->
                            ExternalReciterRow(reader, selectedEdition, checked == null) { selectExternal(reader) }
                        }
                    } else {
                        /** The name of a source with what came of it, which also tells that it came into view. */
                        fun LazyListScope.heading(id: String, answer: String?) = item(key = "group-$id") {
                            val name = resolver.sources.getValue(id).name
                            LaunchedEffect(seen) { seen[id] = true }
                            SourceHeading(id, name, answer, id in model.sourceOrder.pinned, { model.pinSource(id) }, Modifier.overMargin().testTag("source-answer-$id")) {
                                keepPlace(); sourceQuery = directQuery; sourceId = id; issue = null
                            }
                        }
                        fun LazyListScope.quranCom() {
                            val named = quranComOptions.filter { it.available && it.nameIndex.matches(nameQuery) }
                            val found = named.filter { !requireTiming || native[it.id] != null }.let { list -> if (requireTiming) list.sortedByDescending { native[it.id] } else list }
                            if (sourceId == null) heading("quran.com", if (found.isNotEmpty() || recitersFailed) null else if (requireTiming) answer(named.isNotEmpty(), nativeBusy, false)
                                else say(if (nativeBusy) R.string.reading_reciters_of_source else R.string.nothing_found_search))
                            items(if (sourceId == null) found.sortedByDescending { it.id == selectedId }.take(PER_SOURCE) else found, key = { "quran-${it.id}" }) { option ->
                                StudioReciterRow(spokenName(option.name), option.detail?.let(::spokenKind), native[option.id]?.label.takeIf { requireTiming }, option.id == selectedId,
                                    option.available && checked == null, Modifier.testTag("reciter-option-${option.id}")) {
                                    onSelect(option.id, null)
                                }
                            }
                            if (sourceId == "quran.com" && found.isEmpty() && !nativeBusy && !recitersFailed) {
                                item { Text(if (requireTiming) say(R.string.no_edition_with_full_timing_chosen) else say(R.string.nothing_found_search), Modifier.padding(12.dp)) }
                                if (requireTiming) item { TextButton(onClick = { vm.loadReciters(); retry++ }) { Text(say(R.string.check_timing_again)) } }
                            }
                            if (recitersFailed) item {
                                TextButton(onClick = vm::loadReciters) { Text(say(R.string.load_quran_com_reciters_again)) }
                            }
                        }
                        fun LazyListScope.published(id: String, state: ListeningLoad<List<ListeningReader>>) = when (state) {
                            is ListeningLoad.Ready -> {
                                val named = state.value.filter { it.nameIndex.matches(nameQuery) }
                                val people = (if (requireTiming) named.mapNotNull { fitting[it.key] } else named)
                                    .sortedWith(compareByDescending<ListeningReader> { it.timing.takeIf { requireTiming } }.thenByDescending { if (browsing) known[it.personKey] ?: 0 else 0 }.thenBy { it.voice }.thenBy { it.detail.orEmpty() })
                                    .groupBy { it.personKey }.toList().let { all -> if (sourceId != null) all else all.sortedByDescending { (_, own) -> own.any { it.sourceId == selectedEdition?.sourceId && it.id == selectedEdition.editionId } } }
                                if (sourceId == null) heading(id, if (people.isNotEmpty()) null else if (!requireTiming) say(R.string.no_reciter_of_this_name)
                                    else if (browsing && firstAsked[id] == true) say(R.string.open_source_for_more) else if (named.isEmpty() && arriving(id)) say(R.string.reading_reciters_of_source) else answer(named.isNotEmpty(), browsing || arriving(id) || open(state.value).isNotEmpty(), named.any { unfit[it.key] == false }))
                                (if (sourceId == null) people.take(PER_SOURCE) else people).forEach { (person, variants) ->
                                    val grouped = variants.size > 1
                                    if (grouped) item(key = "person-$id-$person") {
                                        Text(variants.first().voice, Modifier.fillMaxWidth().padding(top = 12.dp)
                                            .semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                                    }
                                    items(variants, key = { it.key }) { reader ->
                                        ExternalReciterRow(reader, selectedEdition, checked == null, grouped) { selectExternal(reader) }
                                    }
                                }
                                if (people.isEmpty() && sourceId == id && !catalogBusy) item {
                                    Text(if (requireTiming) say(R.string.no_recitation_with_timing_fits_range) else say(R.string.no_recitation_matches_search), Modifier.padding(12.dp))
                                }
                                Unit
                            }
                            is ListeningLoad.Error -> {
                                if (sourceId == null) heading(id, say(R.string.source_not_reached))
                                item(key = "error-$id") { TextButton(onClick = { model.retryCatalogSource(id); retry++ }) { Text(say(R.string.load_reciters_again, resolver.sources.getValue(id).name)) } }
                            }
                            else -> if (sourceId == null) heading(id, say(R.string.reading_reciters_of_source)) else Unit
                        }
                        val states = sourceCatalogs.toMap()
                        val order = model.sourceOrder.arrange(listeningProviders.map { it.id }.filter { it in states || it == "quran.com" && showQuranCom }) { it }
                        // The order of the listener holds. In a search, what has an answer still comes before what is being asked, and what has nothing is last.
                        val answered = if (!searchingAll) order else order.sortedBy { id ->
                            val state = states[id]
                            when {
                                id == "quran.com" -> quranComOptions.filter { it.available && it.nameIndex.matches(nameQuery) }.let { named -> if (named.any { !requireTiming || native[it.id] != null }) 0 else if (nativeBusy) 1 else if (named.isNotEmpty()) 2 else 3 }
                                state is ListeningLoad.Error -> 2
                                state !is ListeningLoad.Ready -> 1
                                else -> state.value.filter { it.nameIndex.matches(nameQuery) }.let { named -> when { if (requireTiming) named.any { it.key in fitting } else named.isNotEmpty() -> 0; arriving(id) || open(named).isNotEmpty() -> 1; named.isNotEmpty() -> 2; else -> 3 } }
                            }
                        }
                        if (browsing) item(key = "sources") { GroupLabel(say(R.string.sources), Modifier.overMargin(), say(R.string.arrange_sources)) { arranging = true } }
                        for (id in answered) if (id == "quran.com") quranCom() else published(id, states.getValue(id))
                        // A reciter who is known from the player is found here as well, and it is said that no publisher timed the verses.
                        if (seeksUntimed) {
                            if (sourceId == null) item(key = "untimed-title") {
                                SourceHeading(UNTIMED, say(R.string.untimed_reciters), untimed?.size?.takeIf { it > 0 }?.let { readersLabel(it) }, null, {}, Modifier.overMargin().padding(top = 12.dp).testTag("untimed-reciters")) {
                                    keepPlace(); sourceQuery = directQuery; sourceId = UNTIMED; issue = null
                                }
                            }
                            if (untimed.isNullOrEmpty()) item(key = "untimed-none") {
                                val waiting = untimed == null || model.catalogPendingSourceIds.isNotEmpty()
                                Text(say(if (waiting) R.string.reading_reciters_of_source else R.string.no_reciter_of_this_name), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = Muted)
                            } else untimedPeople(if (sourceId != null) untimed else if (searchingAll) untimed.take(PER_SOURCE) else untimed.sortedByDescending { it.sources }.take(PER_SOURCE), say(R.string.no_verse_times)) { entry -> keepPlace(); vm.showsUntimed = true; person = entry.key }
                        }
                    }
                }
            }
    }
    if (arranging) SourceOrderSheet(model) { arranging = false }
    if (choosingChapter) vm.repository?.let { repo ->
        SurahChooser(repo.surahs, { choosingChapter = false }) {
            referenceChapter = it.id
            editions = null
            choosingChapter = false
        }
    }
}

@Composable
private fun ExternalReciterRow(reader: ListeningReader, selected: StudioReciter?, enabled: Boolean, grouped: Boolean = false, onClick: () -> Unit) {
    val isSelected = selected?.let { it.sourceId == reader.sourceId && it.editionId == reader.id } == true
    val name = if (grouped) reader.detail?.let(::spokenKind) ?: reader.voice else reader.voice
    val detail = if (grouped) null else reader.detail?.let(::spokenKind)
    StudioReciterRow(name, detail, reader.timing?.label, isSelected, enabled, Modifier.testTag("studio-edition-${reader.key}"), onClick)
}

@Composable
private fun StudioReciterRow(
    name: String, detail: String?, reason: String?, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp)
        .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            // One line, so that more reciters are seen at once.
            listOfNotNull(detail, reason).joinToString(" · ").takeIf(String::isNotEmpty)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
