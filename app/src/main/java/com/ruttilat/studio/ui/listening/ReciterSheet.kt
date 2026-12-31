package com.ruttilat.studio.ui.listening

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.readersLabel
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.TextButton
import kotlinx.coroutines.launch

/** The directory as a question: who recites? A person with one edition is chosen at once; several open in place, under the name. */
@Composable
internal fun ReciterSheet(
    chapter: ListeningChapter?, readers: List<ListeningReader>, model: ListeningViewModel, onDismiss: () -> Unit, onSelect: (ListeningReader) -> Unit,
    title: String = if (chapter == null) say(R.string.choose_reciter_player) else say(R.string.who_recites_surah, chapter.shownTitle), footer: (@Composable () -> Unit)? = null,
    /** Set where a text is followed: only recordings of this narration with published clocks are offered. */
    narration: Riwayah? = null,
    /** Some of the readers have not answered yet whether they can be followed. */
    asking: Boolean = false,
) {
    val offered = remember(readers, chapter, narration) { readers.filter { (chapter == null || it.supportsChapter(chapter.id)) && (narration == null || it.follows(narration)) } }
    val index = rememberReciterIndex(offered)
    val focus = LocalFocusManager.current
    var search by rememberSaveable { mutableStateOf("") }
    var facet by rememberSaveable { mutableStateOf<ReciterFacet?>(null) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    /** The publisher whose whole list is open. */
    var sourceId by rememberSaveable { mutableStateOf<String?>(null) }
    var arranging by rememberSaveable { mutableStateOf(false) }
    val matches = rememberMatches(index, search, facet, sourceId, model.favoriteReciters.takeIf { favoritesOnly }, sources = model.sourceOrder).found
    val own = remember(index, model.favoriteReciters, model.recentReciters) { (model.recentReciters + model.favoriteReciters).distinct().mapNotNull(index::get).take(6) }
    val browsing = search.isBlank() && facet == null && !favoritesOnly && sourceId == null
    val publishers = remember(model.sourceOrder) { model.sourceOrder.arrange(model.listeningProviders) { it.id } }
    val sections = if (browsing) rememberSections(index, publishers.map { it.id }, narration) else null
    val cells = if (browsing) emptyList() else remember(matches, search, narration) { if (narration != null) levelCells(matches, narration) else directoryCells(matches, grouped = search.isBlank()) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // One answer left: open it so its editions are the next touch.
    LaunchedEffect(matches, search) { if (search.isNotBlank() && matches.size == 1) opened = "row:" + matches.single().key }
    // The list of a publisher begins at its beginning, and the sections are where they were left.
    val whole = remember(sourceId, search, facet, favoritesOnly) { LazyListState() }
    fun openSource(id: String?) { focus.clearFocus(); opened = null; sourceId = id; search = "" }

    @Composable fun Person(entry: ReciterEntry, place: String, modifier: Modifier) {
        val here = "$place:${entry.key}"
        val open = opened == here
        val underSource = sourceId != null || place.startsWith("source-")
        val direct = entry.person.readers.singleOrNull()?.takeIf { !it.needsEditions }
        val level = narration?.let(entry::level)
        val fill by animateColorAsState(if (open && direct == null) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent, label = "open")
        Column(modifier.padding(horizontal = 8.dp).clip(MaterialTheme.shapes.medium).background(fill)) {
            if (direct != null) {
                ReciterRow(entry, search, entry.key in model.favoriteReciters, null, tag = if (place == "row") optionTag(direct) else "$place-${direct.key}", level = level, underSource = underSource) { focus.clearFocus(); onSelect(direct) }
            } else {
                val turn by animateFloatAsState(if (open) 180f else 0f, label = "expand")
                ReciterRow(entry, search, false, null, level = level, underSource = underSource, tag = if (place == "row") "listening-person-${entry.key}" else "$place-${entry.key}", modifier = Modifier.semantics { stateDescription = if (open) say(R.string.editions_shown) else say(R.string.touch_name_see_editions) },
                    trailing = { Icon(Icons.Outlined.ExpandMore, null, Modifier.padding(horizontal = 10.dp).graphicsLayer { rotationZ = turn }, tint = Muted) }) { focus.clearFocus(); opened = if (open && (browsing || matches.size > 1)) null else here }
                androidx.compose.animation.AnimatedVisibility(open) { EditionList(entry.person, chapter, model, narration, onSelect) }
            }
        }
    }

    if (arranging) SourceOrderSheet(model) { arranging = false }
    RuttilatSheet(onDismiss, title = title, stays = true) {
        BackHandler(sourceId != null) { openSource(null) }
        Column(Modifier.imePadding()) {
            SearchField(search, { search = it; opened = null }, sourceId?.let { id -> say(R.string.search_in_source, publishers.first { it.id == id }.name) } ?: say(R.string.search_by_reciters_name), Modifier.padding(horizontal = 16.dp).testTag("listening-reader-search"), onDone = focus::clearFocus)
            FacetRow(index, facet, { facet = it }, favoritesOnly, { favoritesOnly = it }, model.favoriteReciters.any { index[it] != null }, null, narrated = narration != null, onSource = null)
            sourceId?.let { id -> publishers.first { it.id == id } }?.let { publisher ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ openSource(null) }, Modifier.testTag("leave-source")) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back)) }
                    Text(publisher.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    SourcePin(publisher.name, publisher.id in model.sourceOrder.pinned, "whole-pin-${publisher.id}") { model.pinSource(publisher.id) }
                }
            }
            CatalogProgress(model)
            Box(Modifier.weight(1f, fill = false)) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(min = 280.dp).testTag("listening-reader-results"), if (browsing) list else whole, contentPadding = PaddingValues(bottom = 16.dp)) {
                    beginning()
                    if (browsing) {
                        if (own.isNotEmpty()) {
                            item("own-title") { GroupLabel(say(R.string.reciters_player)) }
                            items(own, key = { "own:${it.key}" }) { Person(it, "own", Modifier.animateItem()) }
                        }
                        if (!sections.isNullOrEmpty()) item("sources") { GroupLabel(say(R.string.sources), action = say(R.string.arrange_sources)) { arranging = true } }
                        sections.orEmpty().forEach { section ->
                            val publisher = publishers.first { it.id == section.sourceId }
                            item("source:${publisher.id}") {
                                SourceHeading(publisher.id, publisher.name, readersLabel(section.total), publisher.id in model.sourceOrder.pinned, { model.pinSource(publisher.id) }, Modifier.animateItem()) { openSource(publisher.id) }
                            }
                            items(section.people, key = { "source:${publisher.id}:${it.key}" }) { Person(it, "source-${publisher.id}", Modifier.animateItem()) }
                        }
                    }
                    items(cells, key = { it.key }) { cell ->
                        when (cell) {
                            is DirectoryCell.Letter -> Text(cell.letter, Modifier.animateItem().padding(start = 24.dp, top = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
                            is DirectoryCell.Level -> SheetHeading(cell.timing.label)
                            is DirectoryCell.Voice -> Person(cell.entry, "row", Modifier.animateItem().padding(end = if (search.isBlank() && narration == null) 20.dp else 0.dp))
                        }
                    }
                    if (!browsing && matches.isEmpty() && index.entries.isNotEmpty()) item("empty") {
                        Text(if (model.catalogPendingSourceIds.isEmpty() && !asking) say(R.string.no_matching_reciter_player) else say(R.string.still_searching_other_sources), Modifier.padding(horizontal = 24.dp, vertical = 20.dp), color = Muted)
                    }
                }
                if (search.isBlank() && narration == null && cells.size > 40) {
                    val letters = remember(cells) { cells.withIndex().filter { it.value is DirectoryCell.Letter }.map { (it.value as DirectoryCell.Letter).letter to it.index + 1 } }
                    val current by remember(letters, whole) { derivedStateOf { letters.lastOrNull { it.second <= whole.firstVisibleItemIndex }?.first } }
                    LetterRail(letters.map { it.first }, current, Modifier.align(Alignment.CenterEnd)) { letter -> scope.launch { whole.scrollToItem(letters.first { it.first == letter }.second) } }
                }
            }
            footer?.let { Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 12.dp)) { it() } }
        }
    }
}

@Composable
private fun SheetHeading(text: String) = Text(text, Modifier.padding(start = 24.dp, top = 14.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)

private fun optionTag(reader: ListeningReader) = if (reader.sourceId == "quran.com") "listening-reader-option-${reader.id}" else "listening-reader-option-${reader.key}"

@Composable
private fun EditionList(person: ListeningPerson, chapter: ListeningChapter?, model: ListeningViewModel, narration: Riwayah?, onSelect: (ListeningReader) -> Unit) {
    LaunchedEffect(person.readers) { person.readers.filter { it.needsEditions }.forEach(model::loadEditions) }
    val editions = editionOptions(person.readers, model).filter { (chapter == null || it.supportsChapter(chapter.id)) && (narration == null || it.follows(narration)) }
        .let { found -> if (narration == null) found else found.sortedByDescending { it.timing } }
    val waiting = person.readers.any { it.needsEditions && model.readerEditions[it.key].let { state -> state == null || state == ListeningLoad.Loading } }
    val failed = person.readers.filter { model.readerEditions[it.key] is ListeningLoad.Error }
    Column(Modifier.padding(bottom = 8.dp)) {
        val titles = editionTitles(editions)
        editions.forEach { edition ->
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = say(R.string.choose_edition)) { onSelect(edition) }.testTag(optionTag(edition)).padding(start = 82.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(titles.getValue(edition.key), style = MaterialTheme.typography.titleSmall)
                    Text(edition.sourceName, style = MaterialTheme.typography.bodySmall, color = Muted)
                    if (narration != null) ListeningTimingLabel(listOf(edition), model, chapter?.id)
                }
                if (narration == null) ListeningTimingLabel(listOf(edition), model, chapter?.id)
            }
        }
        if (waiting) ListeningLoading(say(R.string.loading_editions))
        failed.forEach { reader -> TextButton({ model.loadEditions(reader) }, Modifier.padding(start = 70.dp).heightIn(min = 48.dp)) { Text(say(R.string.load_editions_again, reader.sourceName)) } }
        if (editions.isEmpty() && !waiting && failed.isEmpty()) Text(say(R.string.reciter_has_no_suitable_recordings), Modifier.padding(start = 82.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), color = Muted)
    }
}
