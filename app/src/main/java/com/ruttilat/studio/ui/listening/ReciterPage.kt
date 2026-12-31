package com.ruttilat.studio.ui.listening

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.semantics.contentDescription
import com.ruttilat.studio.data.spokenKind
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.ui.platform.LocalContext
import com.ruttilat.studio.data.Notices
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.ui.more.SupportActions
import com.ruttilat.studio.R
import com.ruttilat.studio.data.ListOrder
import com.ruttilat.studio.data.recitationKind
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Lattice
import com.ruttilat.studio.design.ListOrderChoice
import com.ruttilat.studio.design.rememberListOrder
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.sharedPiece
import com.ruttilat.studio.design.sourcesLabel
import com.ruttilat.studio.design.tightRow

/**
 * One person and everything they recorded. The portrait arrives from the directory, editions are compared side by side, and the
 * surahs follow the edition that is chosen.
 */
@Composable
internal fun ReciterPage(
    reader: ListeningReader, chapters: List<ListeningChapter>, model: ListeningViewModel, origin: String?,
    onBack: () -> Unit, onAdd: (ListeningTrack) -> Unit, onSaveReader: (List<ListeningTrack>, String) -> Unit,
) {
    val samePerson = ((model.catalog as? ListeningLoad.Ready)?.value?.readers).orEmpty()
        .filter { if (reader.isArchive) it.key == reader.key else !it.isArchive && it.personKey == reader.personKey }
        .ifEmpty { listOf(reader) }
    val variants = model.sourceOrder.arrange(editionOptions(samePerson, model, includeUnresolved = true)) { it.sourceId }
    var selected by rememberSaveable(reader.key) { mutableStateOf(reader.key) }
    val requested = samePerson.firstOrNull { it.key == selected } ?: reader
    val current = variants.firstOrNull { it.key == selected } ?: variants.firstOrNull { requested.ownsEditionKey(it.key) } ?: variants.firstOrNull() ?: reader
    LaunchedEffect(samePerson, model.catalogWindow) { samePerson.filter { it.needsEditions }.forEach(model::loadEditions) }
    LaunchedEffect(current.key, model.catalogWindow) { model.loadReader(current) }
    val result = model.recordingsForReader(current, chapters)
    var order by rememberListOrder("recordings", ListOrder.recordings)
    val published = (result as? ListeningLoad.Ready)?.value.orEmpty()
    // What is played one after the other follows the order that is seen.
    val sortable = current.isArchive && published.size > 12
    val tracks = remember(published, order, sortable) { if (sortable) published.arranged(order) else published }
    val archiveState = if (current.isArchive) model.archiveState(current) else null
    val focus = LocalFocusManager.current
    var searching by rememberSaveable(reader.key) { mutableStateOf(false) }
    var search by rememberSaveable(reader.key) { mutableStateOf("") }
    // A word that was found among the editions brings its recordings into sight, and nothing more is to be typed.
    var brought by rememberSaveable(reader.key) { mutableStateOf(false) }
    var typing by remember(reader.key) { mutableStateOf(false) }
    val closeSearch = { focus.clearFocus(); search = ""; searching = false }
    BackHandler(searching, closeSearch)
    val visible = remember(chapters, tracks, search) {
        if (search.isBlank()) tracks.withIndex().toList() else {
            val names = chapters.associate { it.id to it.searchName }
            tracks.withIndex().filter { (_, track) -> matchesListeningSearch("${track.surahTitle} ${names[track.id.chapterId].orEmpty()}", search, track.id.chapterId) }
        }
    }
    val list = rememberLazyListState()
    val underBar = with(LocalDensity.current) { 64.dp.roundToPx() }
    LaunchedEffect(brought, tracks.isEmpty()) { if (brought && tracks.isNotEmpty()) { list.scrollToItem(2, -underBar); brought = false } }
    val passed by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 420 } }

    var keeping by rememberSaveable(reader.key) { mutableStateOf(false) }
    if (keeping) WholeRecitationSheet(model, current) { keeping = false }
    val head: @Composable () -> Unit = {
        ReciterHeader(reader, samePerson, current, tracks, model, origin, archiveState?.page?.nextCursor != null, { if (list.firstVisibleItemIndex > 0) 420 else list.firstVisibleItemScrollOffset },
            onPlay = { focus.clearFocus(); model.play(tracks) }, onShuffle = { focus.clearFocus(); model.play(tracks.shuffled()) }, onSave = { focus.clearFocus(); onSaveReader(tracks, current.playlistName()) }, onKeep = { focus.clearFocus(); keeping = true }.takeIf { !current.isArchive && tracks.isNotEmpty() })
    }
    val context = LocalContext.current
    val editions: @Composable () -> Unit = {
        if (variants.size > 1 || variants.isNotEmpty() && samePerson.any { it.needsEditions }) Editions(variants, samePerson, current, model) { edition, word -> selected = edition.key; if (word != null) { search = word; brought = true; typing = false; searching = true } }
        current.pageUrl?.let { page ->
            TextButton({ SupportActions.open(context, page).onFailure { Notices.tell(say(R.string.could_not_opened_make_sure_there, current.sourceName)) } }, Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp).testTag("publisher-page")) {
                Text(say(if (current.indexed && !current.needsEditions) R.string.recording_page_at else R.string.reciters_page_at, current.sourceName)); Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.padding(start = 8.dp).size(18.dp))
            }
        }
    }
    val rows: LazyListScope.() -> Unit = {
        if (tracks.isEmpty()) when (result) {
            ListeningLoad.Idle, ListeningLoad.Loading -> item { ListeningLoading(if (current.isArchive) say(R.string.loading_archive) else say(R.string.loading_available_surahs)) }
            is ListeningLoad.Error -> item { ListeningStatus(result.message) { model.loadReader(current) } }
            is ListeningLoad.Ready -> item { ListeningStatus(if (current.isArchive) say(R.string.no_recordings_group) else if (current.needsEditions) say(R.string.publisher_has_nothing_of_reciter, current.sourceName) else say(R.string.edition_has_no_surah_recordings)) }
        } else {
            item("track-heading") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (current.isArchive) say(R.string.recordings) else say(R.string.surahs), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Text(numeral(tracks.size), Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.labelMedium, color = Muted)
                    if (sortable) ListOrderChoice("recordings", ListOrder.recordings, order, { order = it })
                    if (tracks.size > 1 || searching) IconButton({ if (searching) closeSearch() else { typing = true; searching = true } }, Modifier.size(48.dp).testTag("listening-reader-search-toggle")) {
                        Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) say(R.string.close_search) else if (current.isArchive) say(R.string.search_recordings) else say(R.string.search_reciters_surahs))
                    }
                }
            }
            item("surah-search") {
                AnimatedVisibility(searching) {
                    val requester = remember { FocusRequester() }
                    SearchField(search, { search = it }, if (current.isArchive) say(R.string.search_recordings) else say(R.string.surah_name_or_number), Modifier.padding(horizontal = 16.dp).focusRequester(requester).testTag("listening-reader-surah-search"), onDone = focus::clearFocus)
                    LaunchedEffect(Unit) { if (typing) requester.requestFocus() }
                }
            }
            if (visible.isEmpty()) item { ListeningStatus(if (current.isArchive) say(R.string.no_recording_matches) else say(R.string.no_matching_surah_edition)) }
            items(visible, key = { it.value.id.toString() }) { (index, track) ->
                Box(Modifier.animateItem()) {
                    ListeningTrackRow(track, model, if (current.isArchive) null else track.id.chapterId.chapterOrdinal(), onPlay = { focus.clearFocus(); model.play(tracks, index) }) { focus.clearFocus(); onAdd(track) }
                }
            }
        }
        if (archiveState?.page?.nextCursor != null) item {
            when {
                archiveState.loading -> ListeningLoading(say(R.string.loading_more_recordings))
                archiveState.error != null -> ListeningStatus(archiveState.error) { model.loadArchivePage(current) }
                // A list that is long because its source is large goes on by itself as it is read, unless only a part of it is being searched.
                current.indexed && search.isBlank() -> { LaunchedEffect(tracks.size) { model.loadArchivePage(current) }; ListeningLoading(say(R.string.loading_more_recordings)) }
                else -> TextButton({ model.loadArchivePage(current) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("listening-archive-more")) { Text(say(R.string.show_more_recordings)) }
            }
        }
    }
    BoxWithConstraints(Modifier.widthIn(max = 1200.dp).fillMaxSize()) {
        val wide = maxWidth >= 840.dp || maxWidth >= 600.dp && maxWidth > maxHeight
        if (wide) Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(.44f).fillMaxHeight().verticalScroll(rememberScrollState())) { head(); editions() }
            VerticalDivider()
            LazyColumn(Modifier.weight(.56f).fillMaxHeight().testTag("listening-reader-detail"), contentPadding = PaddingValues(bottom = 24.dp), content = rows)
        } else LazyColumn(Modifier.fillMaxSize().testTag("listening-reader-detail"), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("head") { head() }
            item("editions") { editions() }
            rows()
        }
        // The bar takes the name only after the large one has left the screen.
        val bar by animateColorAsState(if (passed && !wide) MaterialTheme.colorScheme.surface else Color.Transparent, label = "bar")
        Row(Modifier.fillMaxWidth().background(bar).heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.size(48.dp).testTag("listening-reader-back")) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back), tint = if (passed && !wide) MaterialTheme.colorScheme.onSurface else palette.onHero) }
            AnimatedVisibility(passed && !wide, Modifier.weight(1f)) { Text(reader.voice, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (!(passed && !wide)) Spacer(Modifier.weight(1f))
            if (!reader.isArchive) Box(Modifier.clip(CircleShape).background(if (passed && !wide) Color.Transparent else palette.heroBottom.copy(alpha = .45f))) {
                FavoriteButton(reader.personKey in model.favoriteReciters, reader.voice, onHero = !(passed && !wide)) { model.toggleFavorite(reader.personKey) }
            }
        }
    }
}

@Composable
private fun ReciterHeader(reader: ListeningReader, samePerson: List<ListeningReader>, current: ListeningReader, tracks: List<ListeningTrack>, model: ListeningViewModel, origin: String?,
    partial: Boolean, scrolled: () -> Int, onPlay: () -> Unit, onShuffle: () -> Unit, onSave: () -> Unit, onKeep: (() -> Unit)?) {
    val portrait = samePerson.firstNotNullOfOrNull { it.portraitUrl }
    val reduced = LocalReducedMotion.current
    Box(Modifier.fillMaxWidth().clipToBounds().background(palette.hero)) {
        Lattice(Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 40.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!reader.isArchive) Box(Modifier.graphicsLayer {
                // The portrait recedes as the surahs come up.
                if (!reduced) { val away = (scrolled() / 420f).coerceIn(0f, 1f); scaleX = 1f - away * .3f; scaleY = 1f - away * .3f; alpha = 1f - away * .6f; translationY = scrolled() * .35f }
            }.background(palette.heroGold, CircleShape).padding(2.5.dp)) {
                ListeningReciterAvatar(portrait, Modifier.size(124.dp).sharedPiece(origin?.let { "$it:${reader.personKey}" }).testTag("listening-reader-portrait"), reader.personKey.hashCode())
            }
            Text(reader.voice, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge, color = palette.onHero, textAlign = TextAlign.Center)
            val sources = samePerson.distinctBy { it.sourceId }.size
            Text(if (reader.isArchive || sources == 1) current.editionLabel() else "${sourcesLabel(sources)} · ${current.editionLabel()}", style = MaterialTheme.typography.bodyMedium, color = palette.onHeroMuted, textAlign = TextAlign.Center)
            Row(Modifier.padding(top = 8.dp).arrive(1, reader.key), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val quiet = IconButtonDefaults.filledTonalIconButtonColors(palette.onHero.copy(alpha = .14f), palette.onHero, palette.onHero.copy(alpha = .06f), palette.onHeroMuted)
                FilledTonalIconButton(onShuffle, Modifier.requiredSize(52.dp).testTag("listening-reader-shuffle"), tracks.size > 1, colors = quiet) { Icon(Icons.Outlined.Shuffle, say(R.string.play_random_order)) }
                Button(onPlay, Modifier.weight(1f, fill = false).heightIn(min = 56.dp).testTag("listening-reader-play"), tracks.isNotEmpty(), colors = ButtonDefaults.buttonColors(palette.heroGold, Color(0xFF2A1D04), palette.onHero.copy(alpha = .1f), palette.onHeroMuted), contentPadding = PaddingValues(horizontal = if (tightRow()) 12.dp else 24.dp, vertical = 8.dp)) {
                    Icon(Icons.Outlined.PlayArrow, null)
                    Text(if (partial) say(R.string.play_what_shown) else say(R.string.play_all), Modifier.padding(start = 8.dp), maxLines = 2, autoSize = MaterialTheme.typography.labelLarge.whole())
                }
                FilledTonalIconButton(onSave, Modifier.requiredSize(52.dp).testTag("listening-save-reader"), tracks.isNotEmpty(), colors = quiet) { Icon(Icons.Outlined.LibraryAdd, if (current.isArchive) say(R.string.add_recordings_shown_list) else say(R.string.add_all_surahs_list)) }
            }
            if (onKeep != null) TextButton(onKeep, Modifier.heightIn(min = 48.dp).testTag("listening-keep-reader"), colors = ButtonDefaults.textButtonColors(contentColor = palette.onHero)) {
                Icon(Icons.Outlined.DownloadForOffline, null, Modifier.size(20.dp)); Text(say(R.string.save_device), Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** Editions as cards of one size, whatever is known of them yet: who published it, what is recited and how, and how closely the text can follow. */
@Composable
private fun Editions(variants: List<ListeningReader>, samePerson: List<ListeningReader>, current: ListeningReader, model: ListeningViewModel,
    /** The edition that is wanted, and the word that was found inside it. */
    onSelect: (ListeningReader, String?) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val titles = remember(variants) { editionTitles(variants) }
    // Few editions stand side by side. Many are told apart by what they are, and all of them can be read in one list.
    val groups = remember(variants) { variants.groupBy { it.group }.toSortedMap() }
    val divided = variants.size > 6 && groups.size > 1
    var group by rememberSaveable(current.personKey) { mutableStateOf(current.group) }
    LaunchedEffect(current.key) { group = current.group }
    val shown = if (divided) groups[group] ?: variants else variants
    var whole by rememberSaveable(current.personKey) { mutableStateOf(false) }
    var typing by rememberSaveable(current.personKey) { mutableStateOf(false) }
    if (whole) EditionsSheet(variants, titles, current, model, typing, { whole = false }) { edition, word -> whole = false; onSelect(edition, word) }
    val row = rememberLazyListState()
    LaunchedEffect(group, divided) { row.scrollToItem(shown.indexOfFirst { it.key == current.key }.coerceAtLeast(0)) }
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.heightIn(min = if (variants.size > 6) 48.dp else 0.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(say(R.string.editions), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            // Beside the heading, so the surahs below stay where they are when the last source answers.
            BoxWithConstraints(Modifier.weight(1f)) {
                val told = say(R.string.loading_other_editions)
                if (samePerson.any { model.readerEditions[it.key] == ListeningLoad.Loading }) {
                    if (maxWidth < 96.dp * LocalDensity.current.fontScale) CircularProgressIndicator(Modifier.size(18.dp).semantics { liveRegion = LiveRegionMode.Polite; contentDescription = told }, strokeWidth = 2.dp)
                    else Text(told, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = Muted, autoSize = MaterialTheme.typography.bodySmall.whole())
                }
            }
            if (variants.size > 6) IconButton({ typing = true; whole = true }, Modifier.size(48.dp).testTag("search-editions")) { Icon(Icons.Outlined.Search, say(R.string.search_editions)) }
            if (variants.size > 6) TextButton({ typing = false; whole = true }, Modifier.heightIn(min = 48.dp).testTag("all-editions")) { Text(say(R.string.all_editions_count, numeral(variants.size)), maxLines = 2, autoSize = MaterialTheme.typography.labelLarge.whole()) }
        }
        if (divided) PageTabs(groups.map { (kind, own) -> "${kind.label} ${numeral(own.size)}" }, groups.keys.indexOf(group).coerceAtLeast(0), { group = groups.keys.elementAt(it) }, tags = groups.keys.map { "editions-${it.name.lowercase()}" })
        LazyRow(Modifier.testTag("listening-reader-edition"), row, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(shown, key = { it.key }) { edition ->
                val on = edition.key == current.key
                val fill by animateColorAsState(if (on) scheme.primaryContainer else scheme.surfaceContainerHigh, label = "edition")
                Surface(Modifier.animateItem().editionCard().clip(MaterialTheme.shapes.medium).selectable(on, role = Role.RadioButton) { onSelect(edition, null) }.testTag("edition-card-${edition.key}"),
                    shape = MaterialTheme.shapes.medium, color = fill, border = if (on) BorderStroke(1.5.dp, scheme.primary) else null) {
                    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EditionLine(edition.sourceName, MaterialTheme.typography.bodySmall, Muted, Modifier.weight(1f))
                            // The mark keeps its place, so choosing a card moves nothing.
                            Icon(Icons.Outlined.Check, if (on) say(R.string.selected_mark) else null, Modifier.size(18.dp), tint = if (on) Accent else Color.Transparent)
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            EditionLine(if (edition.needsEditions) say(R.string.loading_editions) else titles.getValue(edition.key), MaterialTheme.typography.titleSmall.copy(lineHeight = 1.5.em), scheme.onSurface, lines = 2)
                        }
                        EditionSync(edition, model)
                    }
                }
            }
        }
        samePerson.filter { model.readerEditions[it.key] is ListeningLoad.Error }.forEach { failed ->
            TextButton({ model.loadEditions(failed) }, Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) { Text(say(R.string.load_editions_again, failed.sourceName)) }
        }
    }
}

/** Tall enough for its three lines at the size of letters the listener chose, and never taller or shorter. */
@Composable
private fun Modifier.editionCard(): Modifier {
    val lines = with(MaterialTheme.typography) { listOf(bodySmall, titleSmall, labelMedium) }
    val measurer = rememberTextMeasurer()
    // Measured from written letters: a line of Arabic can stand taller than the height its style asks for.
    val height = with(LocalDensity.current) { remember(measurer, lines, density, fontScale) { lines.sumOf { maxOf(measurer.measure("مُرتّل Agĥ", it, maxLines = 1).size.height, 18.dp.roundToPx()) } }.toDp() }
    // Larger letters widen the card with them, as far as the next one still shows beside it.
    val width = minOf(232.dp * LocalDensity.current.fontScale.coerceAtLeast(1f), with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } - 64.dp)
    return size(maxOf(width, 232.dp), height + 28.dp + 8.dp)
}

/** One whole line. A long description is written smaller, on two lines where they are allowed, and is not cut. */
@Composable
private fun EditionLine(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, lines: Int = 1) =
    BasicText(text, modifier.fillMaxWidth(), style = style.copy(color = color), maxLines = lines, overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * .68f, maxFontSize = style.fontSize, stepSize = .5.sp))

@Composable
private fun EditionSync(edition: ListeningReader, model: ListeningViewModel) {
    val known = edition.timing
    val (timing, settled) = produceState(known to (known != null), edition.key, known) {
        if (known == null && !edition.needsEditions) value = model.readerTiming(edition) to true
    }.value
    Row(Modifier.testTag("edition-sync"), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (timing != null) Icons.Outlined.GraphicEq else Icons.Outlined.Headphones, null, Modifier.size(16.dp), tint = if (timing != null) Accent else Muted)
        EditionLine(timing?.label ?: if (settled) say(R.string.listening_only) else say(R.string.checking_timing), MaterialTheme.typography.labelMedium, if (timing != null) Accent else Muted)
    }
}

internal fun editionOptions(readers: List<ListeningReader>, model: ListeningViewModel?, includeUnresolved: Boolean = false): List<ListeningReader> =
    readers.flatMap { reader ->
        if (model == null || !reader.needsEditions) listOf(reader)
        else (model.readerEditions[reader.key] as? ListeningLoad.Ready)?.value ?: if (includeUnresolved) listOf(reader) else emptyList()
    }

/** A publisher may offer two recordings under one description. They are numbered, so the listener can tell which one was chosen. */
internal fun editionTitles(editions: List<ListeningReader>): Map<String, String> =
    editions.groupBy { it.sourceId to it.detail?.let(::recitationKind)?.ifBlank { null } }.flatMap { (described, same) ->
        same.mapIndexed { index, edition -> edition.key to (described.second?.let(::shownKind) ?: say(R.string.a_recitation)) + if (same.size > 1) say(R.string.recording, numeral(index + 1)) else "" }
    }.toMap()

internal fun ListeningReader.editionLabel(): String = listOfNotNull(sourceName, detail?.let(::recitationKind)?.ifBlank { null }?.let(::shownKind)).joinToString(" · ")

/** The kind of an edition with its years in the digits of the reader's language. */
private fun shownKind(published: String): String = spokenKind(published).replace(yearInKind) { numeral(it.value.toInt()) }
private val yearInKind = Regex("(?<![\\p{L}\\d])(?:1[34]|19|20)\\d\\d(?!\\d)")

@Composable
internal fun ListeningTimingLabel(readers: List<ListeningReader>, model: ListeningViewModel?, chapter: String? = null) {
    val editions = remember(readers, chapter) { readers.filter { chapter == null || it.timedChapterIds?.contains(chapter) != false } }
    val published = editions.filter { chapter == null || it.timedChapterIds?.contains(chapter) == true }.mapNotNull { it.timing }.maxOrNull()
    val timing = key(editions, model, chapter) {
        val verified by produceState(published) {
            if (model != null) for (reader in editions) {
                if (value == ReaderTiming.WORD) break
                val found = model.readerTiming(reader, chapter?.toIntOrNull()) ?: continue
                value = maxOf(value ?: found, found)
            }
        }
        verified
    } ?: return
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        // Verse timing and word timing differ, so only the richer of the two may shrink to its mark.
        val mark = timing == ReaderTiming.WORD && tightRow()
        Icon(Icons.Outlined.GraphicEq, if (mark) timing.label else null, Modifier.size(if (mark) 20.dp else 16.dp), tint = Accent)
        if (!mark) Text(timing.label, style = MaterialTheme.typography.labelMedium, color = Accent)
    }
}

@Composable
internal fun ListeningStatus(message: String, onRetry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, color = Muted)
        onRetry?.let { TextButton(it, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.try_again)) } }
    }
}

@Composable
internal fun ListeningLoading(message: String) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(message, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}
