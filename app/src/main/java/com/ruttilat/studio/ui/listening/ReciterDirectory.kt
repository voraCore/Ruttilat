package com.ruttilat.studio.ui.listening

import androidx.compose.material.icons.outlined.ArrowDropDown
import com.ruttilat.studio.design.FilterStrip
import com.ruttilat.studio.design.FilterWord
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.rememberListOrder
import com.ruttilat.studio.design.ListOrderChoice
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.ListOrder
import com.ruttilat.studio.design.whole
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Update
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Mosque
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.ReciterNameSearch
import com.ruttilat.studio.data.ReciterQuery
import com.ruttilat.studio.data.SourceOrder
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.HeroSurface
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatMotion
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.pressScale
import com.ruttilat.studio.design.readersLabel
import com.ruttilat.studio.design.sharedPiece
import com.ruttilat.studio.design.sourcesLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The index is rebuilt off the main thread, and the previous one stays on screen until the new one is ready. */
@Composable
internal fun rememberReciterIndex(readers: List<ListeningReader>): ReciterIndex {
    val wanted by rememberUpdatedState(readers)
    val index by produceState(LastIndex.of(readers)) {
        // A list that arrives while another is being arranged waits for it, so something is always shown.
        snapshotFlow { wanted }.conflate().collect { list ->
            if (!LastIndex.holds(list)) LastIndex.keep(list, withContext(Dispatchers.Default) { ReciterIndex(list.filterNot { it.isArchive }.listeningPeople()) })
            value = LastIndex.index
        }
    }
    return index
}

/** What was found, and for which question, so that «nothing found» is never said about a search that is still running. */
internal class ReciterMatches(val question: List<Any?>, val found: List<ReciterEntry>) {
    fun answers(index: ReciterIndex, query: String) = question.isNotEmpty() && question[0] === index && question[1] == query
}

/** What the list showed last. Returning to the page starts from it, so the place the listener left is still there to return to. */
private object LastMatches { @Volatile var value = ReciterMatches(emptyList(), emptyList()) }

/** The arrangement survives leaving the page and returning to it. Its names and letters are those of one language, so another language arranges it again. */
private object LastIndex {
    private var readers: List<ListeningReader>? = null
    private var language: AppLanguage? = null
    var index = EmptyIndex; private set
    fun of(list: List<ListeningReader>) = if (holds(list)) index else EmptyIndex
    fun holds(list: List<ListeningReader>?) = list != null && list === readers && language == InterfaceText.language
    fun keep(list: List<ListeningReader>, made: ReciterIndex) { readers = list; language = InterfaceText.language; index = made }
}
private val EmptyIndex = ReciterIndex(emptyList())

/** The sections that were arranged last, so that the place in them is still there when the listener returns. */
private object LastSections { @Volatile var value: Pair<List<Any?>, List<SourceSection>>? = null }

/** A few people of every publisher, in the order the listener gave them. Null while they are being arranged for the first time. */
@Composable
internal fun rememberSections(index: ReciterIndex, sources: List<String>, narration: Riwayah? = null): List<SourceSection>? {
    val question = listOf(index, sources, narration)
    return produceState(LastSections.value?.takeIf { it.first == question }?.second, index, sources, narration) {
        value = withContext(Dispatchers.Default) { index.sections(sources, narration) }.also { LastSections.value = question to it }
    }.value
}

/** Which part of the directory is shown. The query, the kind of recitation and the publisher combine. */
@Composable
internal fun rememberMatches(index: ReciterIndex, query: String, facet: ReciterFacet?, sourceId: String?, favorites: Set<String>?, order: ListOrder = ListOrder.NAME,
    sources: SourceOrder = SourceOrder()): ReciterMatches {
    val question = listOf(index, query, facet, sourceId, favorites, order, sources)
    val matches by produceState(LastMatches.value.takeIf { it.question == question } ?: ReciterMatches(emptyList(), emptyList()), index, query, facet, sourceId, favorites, order, sources) {
        value = withContext(Dispatchers.Default) {
            ReciterMatches(question, index.search(query, index.filter(facet, sourceId).let { all -> if (favorites == null) all else all.filter { it.key in favorites } }
                .let { all -> if (order == ListOrder.SOURCES && query.isBlank()) all.sortedByDescending { it.sources } else all }, sources))
        }.also { LastMatches.value = it }
    }
    return matches
}

/**
 * Every voice in one place. Publishers are a way to narrow the list, never the way to find a person: search and filters stay in reach
 * while the list moves beneath them.
 */
@Composable
internal fun ReciterDirectory(
    model: ListeningViewModel, search: String, onSearch: (String) -> Unit,
    onPerson: (ListeningPerson, String) -> Unit, onArchive: (ListeningReader) -> Unit,
    onChapter: (ListeningChapter) -> Unit, onPlay: (ListeningReader, ListeningChapter) -> Unit,
    onRandomStarted: () -> Unit, listState: LazyListState = rememberLazyListState(),
) {
    LaunchedEffect(model) { model.loadCatalog(); model.loadFullCatalog() }
    val focus = LocalFocusManager.current
    val catalog = (model.catalog as? ListeningLoad.Ready)?.value
    val index = rememberReciterIndex(catalog?.readers.orEmpty())
    var facet by rememberSaveable { mutableStateOf<ReciterFacet?>(null) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var sourceId by rememberSaveable { mutableStateOf<String?>(null) }
    var sources by rememberSaveable { mutableStateOf(false) }
    var arranging by rememberSaveable { mutableStateOf(false) }
    val favorites = model.favoriteReciters
    var order by rememberListOrder("reciters", ListOrder.reciters)
    val answer = rememberMatches(index, search, facet, sourceId, favorites.takeIf { favoritesOnly }, order, model.sourceOrder)
    val matches = answer.found
    // «No such reciter» is said only about a list that has been arranged and searched, never while that is still happening.
    val searched = LastIndex.holds(catalog?.readers) && answer.answers(index, search)
    val browsing = search.isBlank() && facet == null && sourceId == null && !favoritesOnly
    // Every publisher with a few of its reciters. The whole list is behind its name, or by name in one alphabet.
    val publishers = remember(model.sourceOrder) { model.sourceOrder.arrange(model.listeningProviders) { it.id } }
    val divided = browsing && order == ListOrder.PUBLISHER
    val sections = if (divided) rememberSections(index, publishers.map { it.id }) else null
    val command = remember(search, catalog?.chapters) { if (search.isBlank()) null else listeningCommand(search, catalog?.chapters.orEmpty()) }
    val own = remember(index, favorites, model.recentReciters) { (model.recentReciters + favorites).distinct().mapNotNull(index::get).take(14) }
    // In an order of their own, whichever publisher answers first. One publisher alone shows what it has.
    val archives = remember(catalog, sourceId) { catalog?.readers.orEmpty().filter { it.isArchive && (sourceId == null || it.sourceId == sourceId) }.sortedBy { shelfOrder.indexOf(it.id).let { at -> if (at < 0) shelfOrder.size else at } } }
    val scope = rememberCoroutineScope()

    // Shelves arrive one by one. Until the listener moves the page, it stays at its beginning.
    var moved by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) moved = true }
    val shelves = "${own.isEmpty()} ${index.prominent.isEmpty()} ${archives.size}"
    var arrived by rememberSaveable { mutableStateOf(shelves) }
    LaunchedEffect(shelves) { if (arrived != shelves) { arrived = shelves; if (!moved) listState.requestScrollToItem(0) } }
    // A new question is answered from the top; coming back to the same one keeps the place.
    val question = "$search|$facet|$sourceId|$favoritesOnly|$order"
    var asked by rememberSaveable { mutableStateOf(question) }
    LaunchedEffect(question) { if (asked != question) { asked = question; listState.requestScrollToItem(0) } }

    // Somebody touched under the name of a publisher opens with what that publisher has, and otherwise with the first in the order of the listener.
    fun open(entry: ReciterEntry, origin: String, publisher: String? = sourceId) {
        focus.clearFocus(); moved = true
        val readers = if (publisher != null) entry.person.readers.sortedByDescending { it.sourceId == publisher } else model.sourceOrder.arrange(entry.person.readers) { it.sourceId }
        onPerson(entry.person.copy(readers = readers), origin)
    }

    Column(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
        SearchField(search, { if (model.discoveryStart == ListeningLoad.Loading) model.cancelDiscoverySetup(); onSearch(it) }, say(R.string.reciter_or_surah_by_reciter),
            Modifier.padding(horizontal = 16.dp).testTag("listening-search"), onDone = focus::clearFocus)
        FacetRow(index, facet, { facet = it }, favoritesOnly, { favoritesOnly = it }, favorites.isNotEmpty(), model.listeningProviders.firstOrNull { it.id == sourceId }?.name,
            order = { ListOrderChoice("reciters", ListOrder.reciters, order, { order = it }) }) { sources = true }
        CatalogProgress(model)
        Box(Modifier.weight(1f)) {
            // A letter heading before each group, flattened so the rail knows every position.
            val lettered = search.isBlank() && order != ListOrder.SOURCES && !divided
            val cells = remember(matches, lettered, divided) { if (divided) emptyList() else directoryCells(matches, grouped = lettered) }
            var above by remember { mutableIntStateOf(0) }
            LazyColumn(Modifier.fillMaxSize().testTag("listening-discovery"), listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                var head = 0
                fun one(key: String, content: @Composable LazyItemScope.() -> Unit) { head++; item(key) { content() } }
                if (browsing) {
                    if (own.isNotEmpty()) one("own") { Voices(say(R.string.reciters_player), own) { open(it, "own") } }
                    if (index.prominent.isNotEmpty()) one("prominent") { Prominent(index.prominent.take(12)) { open(it, "prominent") } }
                    one("random") { RandomRecitation(model, onRandomStarted) }
                    if (archives.isNotEmpty()) one("archives") { ArchiveShelf(archives) { focus.clearFocus(); onArchive(it) } }
                } else if (archives.isNotEmpty() && sourceId != null && search.isBlank() && facet == null && !favoritesOnly) {
                    one("archives") { ArchiveShelf(archives) { focus.clearFocus(); onArchive(it) } }
                } else if (search.isNotBlank()) {
                    val chosen = command
                    val voice = chosen?.takeIf { it.readerWords.isNotBlank() && (it.explicit || matches.isEmpty()) }?.let { index.search(it.readerWords).firstOrNull() }
                    if (chosen != null && voice != null) one("command") { CommandCard(chosen.chapter, voice, model, onPlay) }
                    else if (chosen != null) one("chapter") { ChapterCard(chosen.chapter) { focus.clearFocus(); onChapter(chosen.chapter) } }
                }
                if (divided) {
                    if (!sections.isNullOrEmpty()) one("publishers") { GroupLabel(say(R.string.sources), action = say(R.string.arrange_sources)) { arranging = true } }
                    sections.orEmpty().forEach { section ->
                        val publisher = publishers.first { it.id == section.sourceId }
                        item("publisher-${section.sourceId}") {
                            SourceHeading(publisher.id, publisher.name, readersLabel(section.total), publisher.id in model.sourceOrder.pinned, { model.pinSource(publisher.id) }, Modifier.animateItem()) { focus.clearFocus(); sourceId = publisher.id }
                        }
                        items(section.people, key = { "publisher-${section.sourceId}-${it.key}" }) { entry ->
                            ReciterRow(entry, "", entry.key in favorites, { model.toggleFavorite(entry.key) }, Modifier.animateItem(), origin = "publisher-${section.sourceId}", tag = "source-person-${section.sourceId}-${entry.key}",
                                underSource = true) { open(entry, "publisher-${section.sourceId}", section.sourceId) }
                        }
                    }
                } else if (matches.isNotEmpty()) one("count") {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 32.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (browsing) say(R.string.all_reciters) else say(R.string.results), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        AnimatedContent(matches.size, label = "count") { Text(numeral(it), style = MaterialTheme.typography.labelMedium, color = Muted) }
                    }
                }
                above = head
                items(cells, key = { it.key }, contentType = { it is DirectoryCell.Letter }) { cell ->
                    when (cell) {
                        is DirectoryCell.Level -> Unit
                        is DirectoryCell.Letter -> Text(cell.letter, Modifier.animateItem().padding(start = 20.dp, top = 14.dp, bottom = 2.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.secondary)
                        is DirectoryCell.Voice -> ReciterRow(cell.entry, search, cell.entry.key in favorites, { model.toggleFavorite(cell.entry.key) },
                            Modifier.animateItem().padding(end = if (search.isBlank()) 20.dp else 4.dp), origin = "row") { open(cell.entry, "row") }
                    }
                }
                if (search.trim().length > 2 && command == null) item("ask-archive") {
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable { focus.clearFocus(); onArchive(archiveReaderNamed(search.trim())) }.testTag("search-archive").padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Icon(Icons.Outlined.TravelExplore, null, tint = Accent)
                        Text(say(R.string.search_name_in_archive, search.trim()), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        com.ruttilat.studio.design.ForwardMark()
                    }
                }
                if (matches.isEmpty()) item("empty") { NoVoices(model, searched, search, facet, favoritesOnly, command != null) { onSearch(""); facet = null; sourceId = null; favoritesOnly = false } }
            }
            if (lettered && cells.size > 40) {
                val letters = remember(cells) { cells.withIndex().filter { it.value is DirectoryCell.Letter }.map { (it.value as DirectoryCell.Letter).letter to it.index } }
                val current by remember(letters) { derivedStateOf { letters.lastOrNull { it.second + above <= listState.firstVisibleItemIndex }?.first } }
                // The rail belongs to the alphabet, so it waits until the shelves have passed.
                val reached by remember(above) { derivedStateOf { listState.firstVisibleItemIndex >= above - 1 } }
                androidx.compose.animation.AnimatedVisibility(reached, Modifier.align(Alignment.CenterEnd), enter = fadeIn(), exit = fadeOut()) {
                    LetterRail(letters.map { it.first }, current) { letter -> moved = true; scope.launch { listState.scrollToItem(letters.first { it.first == letter }.second + above) } }
                }
            }
        }
    }
    if (sources) SourceSheet(model, catalog?.readers.orEmpty(), sourceId, onRandomStarted, { sources = false }, { sources = false; arranging = true }) { sourceId = it; sources = false }
    if (arranging) SourceOrderSheet(model) { arranging = false }
}


internal sealed interface DirectoryCell {
    val key: String
    data class Letter(val letter: String) : DirectoryCell { override val key get() = "letter:$letter" }
    data class Level(val timing: ReaderTiming) : DirectoryCell { override val key get() = "level:${timing.name}" }
    class Voice(val entry: ReciterEntry) : DirectoryCell { override val key get() = "voice:${entry.key}" }
}

internal fun directoryCells(entries: List<ReciterEntry>, grouped: Boolean): List<DirectoryCell> = buildList {
    var letter: String? = null
    entries.forEach { entry ->
        if (grouped && entry.letter != letter) { letter = entry.letter; add(DirectoryCell.Letter(entry.letter)) }
        add(DirectoryCell.Voice(entry))
    }
}

/** Readers whose words are followed one by one come first, then those followed verse by verse. */
internal fun levelCells(entries: List<ReciterEntry>, narration: Riwayah): List<DirectoryCell> = buildList {
    val levels = entries.groupBy { it.level(narration) }
    ReaderTiming.entries.reversed().forEach { timing ->
        val held = levels[timing].orEmpty()
        if (held.isNotEmpty()) { add(DirectoryCell.Level(timing)); held.forEach { add(DirectoryCell.Voice(it)) } }
    }
}

@Composable
internal fun FacetRow(index: ReciterIndex, facet: ReciterFacet?, onFacet: (ReciterFacet?) -> Unit, favoritesOnly: Boolean, onFavorites: (Boolean) -> Unit,
    hasFavorites: Boolean, sourceName: String?, narrated: Boolean = false, order: (@Composable () -> Unit)? = null, onSource: (() -> Unit)?) {
    FilterStrip(Modifier.testTag("reciter-facets")) {
        order?.invoke()
        if (hasFavorites) FilterWord(say(R.string.favourites), favoritesOnly, { onFavorites(!favoritesOnly) }, Modifier.testTag("facet-favorites"), Icons.Outlined.Favorite)
        // Where one narration is offered in its two levels already, only the manner of reciting is left to choose.
        (if (narrated) listOf(ReciterFacet.MUJAWWAD, ReciterFacet.MUALLIM) else ReciterFacet.entries).forEach { item ->
            val count = index.counts[item]
            AnimatedVisibility(count != null, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                FilterWord("${item.label} ${numeral(count ?: 0)}", facet == item, { onFacet(if (facet == item) null else item) }, Modifier.testTag("facet-${item.name.lowercase()}"),
                    if (item == ReciterFacet.WORDS) Icons.Outlined.GraphicEq else null)
            }
        }
        if (onSource != null) FilterWord(sourceName ?: say(R.string.source), sourceName != null, onSource, Modifier.testTag("facet-source"), Icons.Outlined.Hub, trailing = Icons.Outlined.ArrowDropDown)
    }
}

/** A hairline that shows how many publishers have answered. It never moves what is already listed. */
@Composable
internal fun CatalogProgress(model: ListeningViewModel, modifier: Modifier = Modifier) {
    val pending = model.catalogPendingSourceIds.size
    val total = model.catalogChecks.size
    val failed = (model.catalogUnavailableSourceIds - model.catalogRefusedIds).size
    Column(modifier.fillMaxWidth()) {
        AnimatedVisibility(pending > 0 && total > 0) {
            val share by animateFloatAsState((total - pending).toFloat() / total.coerceAtLeast(1), label = "catalogs")
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp)) {
                LinearProgressIndicator(progress = { share }, modifier = Modifier.fillMaxWidth())
                Text(if (pending == total) say(R.string.asking, sourcesLabel(total)) else say(R.string.sources_answered, numeral(total - pending), numeral(total)), style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
        AnimatedVisibility(pending == 0 && failed > 0) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(say(R.string.not_reached_other_results_shown, sourcesLabel(failed)), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Muted)
                TextButton(model::retryUnavailableSources, Modifier.heightIn(min = 48.dp).testTag("retry-sources")) { Text(say(R.string.try_again)) }
            }
        }
    }
}

@Composable
private fun Voices(title: String, entries: List<ReciterEntry>, onOpen: (ReciterEntry) -> Unit) {
    Column {
        GroupLabel(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
            items(entries, key = { it.key }) { entry ->
                val source = remember { MutableInteractionSource() }
                Column(Modifier.animateItem().pressScale(source, .93f).width(84.dp).clip(MaterialTheme.shapes.small).clickable(source, null, onClickLabel = say(R.string.open_reciters_page)) { onOpen(entry) }
                    .padding(4.dp).testTag("own-reciter-${entry.key}"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ListeningReciterAvatar(entry.person.portraitUrl, Modifier.size(68.dp).sharedPiece("own:${entry.key}"), entry.key.hashCode())
                    Text(entry.name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 3, minLines = 2, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.labelMedium.whole(.55f))
                }
            }
        }
    }
}

/** Large portraits that drift slower than the row, so the shelf has depth as it is swiped. */
@Composable
private fun Prominent(entries: List<ReciterEntry>, onOpen: (ReciterEntry) -> Unit) {
    val row = rememberLazyListState()
    val reduced = LocalReducedMotion.current
    Column {
        GroupLabel(say(R.string.most_sources))
        LazyRow(Modifier.testTag("prominent-reciters"), row, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(entries, key = { it.key }) { entry ->
                val source = remember { MutableInteractionSource() }
                Surface({ onOpen(entry) }, Modifier.pressScale(source, .96f).width(148.dp).testTag("listening-reader-${entry.person.readers.first().id}"), shape = MaterialTheme.shapes.medium,
                    color = palette.heroBottom, contentColor = palette.onHero, interactionSource = source) {
                    Box(Modifier.aspectRatio(.78f)) {
                        PortraitTile(entry.person.portraitUrl, entry.key.hashCode(), Modifier.fillMaxSize().sharedPiece("prominent:${entry.key}").graphicsLayer {
                            if (reduced) return@graphicsLayer
                            val at = row.layoutInfo.visibleItemsInfo.firstOrNull { it.key == entry.key } ?: return@graphicsLayer
                            val centre = (at.offset + at.size / 2f) / row.layoutInfo.viewportSize.width.coerceAtLeast(1) - .5f
                            scaleX = 1.14f; scaleY = 1.14f
                            translationX = centre * size.width * .12f
                        })
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.42f to Color.Transparent, 1f to palette.heroBottom)))
                        Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                            Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.titleSmall.whole())
                            Text(sourcesLabel(entry.sources), style = MaterialTheme.typography.labelSmall, color = palette.onHeroMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RandomRecitation(model: ListeningViewModel, onStarted: () -> Unit) {
    val busy = model.discoveryStart == ListeningLoad.Loading && model.discoverySourceId == null
    val ready = (model.catalog as? ListeningLoad.Ready)?.value?.let { it.chapters.isNotEmpty() && it.readers.any { reader -> !reader.isArchive } } == true
    HeroSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 20.dp, bottom = 4.dp).clip(MaterialTheme.shapes.large)
        .clickable(enabled = ready && !busy, onClickLabel = say(R.string.play_random_recitation)) { model.playRandomReader(onStarted = onStarted) }.testTag("listening-discovery-start")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            val turn by animateFloatAsState(if (busy) 360f else 0f, androidx.compose.animation.core.tween(if (busy) 900 else 0), label = "shuffle")
            Box(Modifier.size(48.dp).background(palette.heroGold, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Shuffle, null, Modifier.graphicsLayer { rotationZ = turn }, tint = Color(0xFF2A1D04)) }
            Column(Modifier.weight(1f)) {
                Text(say(R.string.random_recitation), style = MaterialTheme.typography.titleLarge)
                val problem = (model.discoveryStart as? ListeningLoad.Error)?.message?.takeIf { model.discoverySourceId == null }
                Text(problem ?: if (busy) say(R.string.choosing_reciter_surah) else if (ready) say(R.string.reciter_surah_from_sources_available_now) else say(R.string.after_lists_loaded), style = MaterialTheme.typography.bodySmall, color = palette.onHeroMuted)
            }
        }
    }
}

private val shelfOrder = listOf("heard", "newest", "makkah", "madinah", "prayers", "together")

/** What belongs to no single reciter: the prayers of the two mosques, and what the archives received last. */
@Composable
private fun ArchiveShelf(archives: List<ListeningReader>, onOpen: (ListeningReader) -> Unit) {
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(say(R.string.prayers_and_newest), Modifier.padding(horizontal = 16.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        LazyRow(Modifier.testTag("listening-archives"), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(archives, key = { it.key }) { archive ->
                Surface(Modifier.size(196.dp * scale, 108.dp * scale).clip(MaterialTheme.shapes.medium).clickable { onOpen(archive) }.testTag("listening-archive-${archive.sourceId}${if (archive.id == "prayers") "" else ".${archive.id}"}"),
                    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Icon(when (archive.id) { "heard" -> Icons.AutoMirrored.Outlined.TrendingUp; "newest" -> Icons.Outlined.Update; "together" -> Icons.Outlined.Groups; else -> Icons.Outlined.Mosque }, null, Modifier.size(22.dp), tint = Accent)
                        Column {
                            Text(archive.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(10.sp, MaterialTheme.typography.titleSmall.fontSize, .5.sp))
                            Text(archive.sourceName, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(9.sp, MaterialTheme.typography.bodySmall.fontSize, .5.sp))
                        }
                    }
                }
            }
        }
    }
}

/** The whole request in one touch: the surah and the voice that were typed together. */
@Composable
private fun CommandCard(chapter: ListeningChapter, voice: ReciterEntry, model: ListeningViewModel, onPlay: (ListeningReader, ListeningChapter) -> Unit) {
    val editions = voice.person.readers.filter { it.supportsChapter(chapter.id) }
    LaunchedEffect(voice.key) { voice.person.readers.filter { it.needsEditions }.forEach(model::loadEditions) }
    val edition = remember(editions, model.readerEditions) { bestEdition(editions, model, chapter.id) }
    HeroSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).arrive(0, chapter.id + voice.key).clip(MaterialTheme.shapes.large)
        .clickable(enabled = edition != null, onClickLabel = say(R.string.play)) { edition?.let { onPlay(it, chapter) } }.testTag("listening-command")) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ListeningReciterAvatar(voice.person.portraitUrl, Modifier.size(60.dp), voice.key.hashCode())
            Column(Modifier.weight(1f)) {
                Text(say(R.string.surah_named, chapter.shownTitle), style = MaterialTheme.typography.headlineSmall)
                Text(if (edition == null) say(R.string.preparing_editions, voice.name) else "${voice.name} · ${edition.sourceName}", style = MaterialTheme.typography.bodySmall, color = palette.onHeroMuted, maxLines = 2, autoSize = MaterialTheme.typography.bodySmall.whole())
            }
            Box(Modifier.size(52.dp).background(palette.heroGold, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.PlayArrow, null, Modifier.size(28.dp), tint = Color(0xFF2A1D04)) }
        }
    }
}

/** Word clocks first, then verse clocks, then whatever the publisher offers for this surah. */
internal fun bestEdition(readers: List<ListeningReader>, model: ListeningViewModel, chapter: String): ListeningReader? =
    readers.flatMap { reader -> if (!reader.needsEditions) listOf(reader) else (model.readerEditions[reader.key] as? ListeningLoad.Ready)?.value.orEmpty() }
        .filter { it.supportsChapter(chapter) }.maxWithOrNull(compareBy({ if (it.timedChapterIds?.contains(chapter) != false) it.timing?.ordinal ?: -1 else -1 }, { -model.sourceOrder.rank(it.sourceId) }, { it.sourceId == "quran.com" }))

@Composable
private fun ChapterCard(chapter: ListeningChapter, onOpen: () -> Unit) {
    Surface(onOpen, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("listening-surah-${chapter.id}"), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            com.ruttilat.studio.design.KhatimBadge(chapter.id.toIntOrNull()?.let(::numeral) ?: chapter.id, size = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(say(R.string.surah_named, chapter.shownTitle), style = MaterialTheme.typography.titleMedium)
                Text(say(R.string.choose_who_recites), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            com.ruttilat.studio.design.ForwardMark()
        }
    }
}

@Composable
internal fun ReciterRow(entry: ReciterEntry, query: String, favorite: Boolean, onFavorite: (() -> Unit)?, modifier: Modifier = Modifier, origin: String? = null,
    tag: String = "listening-person-${entry.key}", trailing: (@Composable () -> Unit)? = null, level: ReaderTiming? = null,
    /** It stands below the name of its publisher, which need not be said again. */
    underSource: Boolean = false, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 68.dp).clip(MaterialTheme.shapes.small).clickable(onClick = onClick).testTag(tag).padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        ListeningReciterAvatar(entry.person.portraitUrl, Modifier.size(52.dp).sharedPiece(origin?.let { "$it:${entry.key}" }), entry.key.hashCode())
        Column(Modifier.weight(1f)) {
            Text(highlighted(entry.name, query), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, autoSize = MaterialTheme.typography.titleMedium.whole())
            val kinds = entry.facets.filter { it != ReciterFacet.WORDS }.joinToString(say(R.string.list_separator)) { it.label }
            val described = listOf(if (underSource) "" else if (entry.sources == 1) entry.person.readers.first().sourceName else sourcesLabel(entry.sources), kinds).filter(String::isNotEmpty).joinToString(" · ")
            if (described.isNotEmpty()) Text(described,
                style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
            // How closely the text is followed stands under the name, so a long name keeps its whole width.
            val followed = level?.label ?: if (ReciterFacet.WORDS in entry.facets) say(R.string.word_by_word) else null
            if (followed != null) Row(Modifier.testTag("reader-level"), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.GraphicEq, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(followed, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
        trailing?.invoke()
        if (onFavorite != null) FavoriteButton(favorite, entry.name, onToggle = onFavorite)
    }
}

@Composable
internal fun FavoriteButton(favorite: Boolean, name: String, onHero: Boolean = false, onToggle: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val beat by animateFloatAsState(if (favorite) 1f else .86f, com.ruttilat.studio.design.RuttilatMotion.snappy(), label = "favorite")
    val tint by animateColorAsState(when { onHero -> if (favorite) palette.heroGold else palette.onHero; favorite -> MaterialTheme.colorScheme.secondary; else -> Muted }, label = "favorite color")
    IconButton({ haptic.performHapticFeedback(HapticFeedbackType.ToggleOn); onToggle() }, Modifier.size(48.dp).testTag("favorite-reciter")) {
        Icon(if (favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, if (favorite) say(R.string.remove_from_favourites, name) else say(R.string.add_favourites, name), Modifier.graphicsLayer { scaleX = beat; scaleY = beat }, tint = tint)
    }
}

/** Marks the words of a name that answered the query. */
@Composable
internal fun highlighted(name: String, query: String): androidx.compose.ui.text.AnnotatedString {
    val accent = Accent
    return remember(name, query, accent) {
        val terms = ReciterQuery(query).terms
        buildAnnotatedString {
            name.split(' ').forEachIndexed { index, word ->
                if (index > 0) append(' ')
                val answers = terms.any { ReciterNameSearch(word).score(ReciterQuery(it)) > 0 }
                if (answers) withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold)) { append(word) } else append(word)
            }
        }
    }
}

/** Slide along the letters to cross hundreds of names. The headings in the list serve TalkBack. */
@Composable
internal fun LetterRail(letters: List<String>, current: String?, modifier: Modifier = Modifier, onLetter: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    var height by remember { mutableFloatStateOf(1f) }
    var held by remember { mutableStateOf<String?>(null) }
    fun at(y: Float) = letters[((y / height) * letters.size).toInt().coerceIn(letters.indices)]
    fun reach(y: Float) { val next = at(y); if (next != held) { held = next; haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); onLetter(next) } }
    BoxWithConstraints(modifier.fillMaxHeight().padding(vertical = 10.dp).clearAndSetSemantics { }) {
        // Letters nobody can read are no help; a short window scrolls instead.
        if (maxHeight / letters.size < 9.dp) return@BoxWithConstraints
        val cell = (maxHeight / letters.size).coerceAtMost(22.dp)
        val type = with(LocalDensity.current) { (cell * .62f).coerceAtMost(13.dp).toSp() }
        Column(Modifier.align(Alignment.Center).width(28.dp).height(cell * letters.size).onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }
            .pointerInput(letters) { detectTapGestures(onPress = { reach(it.y); tryAwaitRelease(); held = null }) }
            .pointerInput(letters) { detectVerticalDragGestures(onDragStart = { reach(it.y) }, onDragEnd = { held = null }, onDragCancel = { held = null }) { change, _ -> change.consume(); reach(change.position.y) } },
            horizontalAlignment = Alignment.CenterHorizontally) {
            letters.forEach { letter ->
                val on = letter == (held ?: current)
                val size by animateFloatAsState(if (letter == held) 1.7f else if (on) 1.15f else 1f, com.ruttilat.studio.design.RuttilatMotion.snappy(), label = "letter")
                Box(Modifier.weight(1f).fillMaxWidth().graphicsLayer { scaleX = size; scaleY = size }, contentAlignment = Alignment.Center) {
                    Text(letter, Modifier.wrapContentHeight(unbounded = true), style = MaterialTheme.typography.labelSmall.copy(fontSize = type, lineHeight = type * 1.5f),
                        color = if (on) Accent else Muted, fontWeight = if (on) FontWeight.Bold else null)
                }
            }
        }
        val bubble = held
        if (bubble != null) Surface(Modifier.align(Alignment.TopEnd).offset { IntOffset(-44.dp.roundToPx(), ((letters.indexOf(bubble) + .5f) / letters.size * height + (constraints.maxHeight - height) / 2 - 26.dp.toPx()).toInt()) }.size(52.dp),
            shape = CircleShape, color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shadowElevation = 6.dp) {
            Box(contentAlignment = Alignment.Center) { Text(bubble, style = MaterialTheme.typography.headlineSmall) }
        }
    }
}

@Composable
private fun NoVoices(model: ListeningViewModel, searched: Boolean, search: String, facet: ReciterFacet?, favoritesOnly: Boolean, hasChapter: Boolean, onReset: () -> Unit) {
    val catalog = model.catalog
    when {
        catalog is ListeningLoad.Error -> ListeningStatus(catalog.message, model::retryUnavailableSources)
        catalog !is ListeningLoad.Ready || !searched -> ReciterPlaceholders()
        model.catalogPendingSourceIds.isNotEmpty() -> Text(say(R.string.still_searching_other_sources), Modifier.padding(16.dp), color = Muted)
        hasChapter -> Unit
        else -> com.ruttilat.studio.design.StateNotice(if (search.isNotBlank()) say(R.string.no_reciter_with_name) else say(R.string.no_reciters_with_choice),
            detail = if (facet != null || favoritesOnly) say(R.string.remove_filter_or_change_search) else say(R.string.try_part_name_or_family_name), action = say(R.string.show_all_reciters), onAction = onReset)
    }
}

/** Rows of the final height hold the page still while the first catalog arrives. */
@Composable
private fun ReciterPlaceholders() {
    val reduced = LocalReducedMotion.current
    val shine = if (reduced) null else androidx.compose.animation.core.rememberInfiniteTransition(label = "wait").let { wait ->
        wait.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1300)), label = "shine")
    }
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val light = MaterialTheme.colorScheme.surfaceContainerHighest
    Column(Modifier.fillMaxWidth().semantics { }.testTag("reciter-placeholders")) {
        Text(say(R.string.loading_lists_reciters), Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = Muted)
        repeat(7) { index ->
            Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val glow = Modifier.drawWithContent {
                    drawRect(base)
                    shine?.let { val x = size.width * (1.6f - 2.2f * it.value); drawRect(Brush.horizontalGradient(listOf(base, light, base), x - size.width * .3f, x + size.width * .3f)) }
                }
                Box(Modifier.size(52.dp).clip(CircleShape).then(glow))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size((150 + index % 3 * 30).dp, 14.dp).clip(CircleShape).then(glow))
                    Box(Modifier.size(90.dp, 10.dp).clip(CircleShape).then(glow))
                }
            }
        }
    }
}

/** Publishers as a filter, with their state and a random recitation from each. Those with results lead. */
@Composable
private fun SourceSheet(model: ListeningViewModel, readers: List<ListeningReader>, selected: String?, onRandomStarted: () -> Unit, onDismiss: () -> Unit, onArrange: () -> Unit, onSelect: (String?) -> Unit) {
    val bySource = remember(readers) { readers.groupBy { it.sourceId } }
    // Publishers answer one by one. The rows move once, when all have answered, and never under a finger in between.
    val settled = model.catalogPendingSourceIds.isEmpty()
    val order = remember(settled, bySource.keys.takeIf { settled }, model.listeningProviders, model.sourceOrder) { discoverySourceOrder(model.listeningProviders, model.catalogSourceIds, bySource, model.catalogChecks, model.sourceOrder) }
    RuttilatSheet(onDismiss, title = say(R.string.source)) {
        LazyColumn(Modifier.testTag("listening-home-sources"), contentPadding = PaddingValues(bottom = 24.dp)) {
            item("arrange") { TextButton(onArrange, Modifier.padding(horizontal = 4.dp).heightIn(min = 48.dp).testTag("arrange-sources")) { Text(say(R.string.arrange_sources)) } }
            item { SourceChoice(say(R.string.all_sources), "${readersLabel(readers.filterNot { it.isArchive }.distinctBy { it.personKey }.size)}", selected == null, Modifier.testTag("source-all")) { onSelect(null) } }
            items(order, key = { it.id }) { provider ->
                val own = bySource[provider.id].orEmpty().filterNot { it.isArchive }
                val check = model.catalogChecks[provider.id]
                Row(Modifier.animateItem().fillMaxWidth().testTag("listening-home-source-${provider.id}"), verticalAlignment = Alignment.CenterVertically) {
                    SourceChoice(provider.name, when {
                        check == ListeningCatalogCheck.FAILED && provider.id in model.catalogRefusedIds && own.isEmpty() -> say(R.string.publisher_refuses_requests_from_apps_now)
                        own.isNotEmpty() && provider.id in model.catalogHeldIds -> say(R.string.last_saved_list_publisher_does_not, readersLabel(own.distinctBy { it.personKey }.size))
                        own.isNotEmpty() && check == ListeningCatalogCheck.FAILED -> say(R.string.could_not_refresh_these_earlier_results, readersLabel(own.distinctBy { it.personKey }.size))
                        own.isNotEmpty() -> "${readersLabel(own.distinctBy { it.personKey }.size)}"
                        bySource[provider.id].orEmpty().isNotEmpty() -> say(R.string.archive_prayers)
                        check == ListeningCatalogCheck.FAILED -> say(R.string.cannot_reached_now)
                        check == ListeningCatalogCheck.READY -> say(R.string.no_recitations_list)
                        else -> say(R.string.checking_now)
                    }, selected == provider.id, Modifier.weight(1f), enabled = own.isNotEmpty()) { onSelect(provider.id) }
                    SourcePin(provider.name, provider.id in model.sourceOrder.pinned, "sheet-pin-${provider.id}") { model.pinSource(provider.id) }
                    if (own.isNotEmpty()) IconButton({ onDismiss(); model.playRandomReader(provider.id, onRandomStarted) }, Modifier.testTag("listening-random-source-${provider.id}")) { Icon(Icons.Outlined.Shuffle, say(R.string.random_recitation_from, provider.name), tint = Muted) }
                    if (check == ListeningCatalogCheck.FAILED) IconButton({ model.retryCatalogSource(provider.id) }, Modifier.testTag("retry-source-${provider.id}")) { Icon(Icons.Outlined.Refresh, say(R.string.check_again, provider.name), tint = Accent) }
                }
            }
        }
    }
}

@Composable
private fun SourceChoice(name: String, detail: String, selected: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = if (enabled) Ink else Muted)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        if (selected) Icon(Icons.Outlined.Check, say(R.string.selected_mark), tint = Accent)
    }
}
