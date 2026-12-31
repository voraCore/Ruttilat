package com.ruttilat.studio.ui.mushaf

import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.ui.listening.MenuEntry
import androidx.compose.ui.text.style.TextDirection
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font
import androidx.compose.material3.LocalTextStyle
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.matchesSurah
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.VerseMatch
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayList
import com.ruttilat.studio.design.EmptyPage
import com.ruttilat.studio.design.EmptyScene
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.HeroSurface
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.ProgressRing
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.ScreenTitle
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.ayahsLabel
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.pressScale
import com.ruttilat.studio.ui.listening.action
import com.ruttilat.studio.ui.listening.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** «الجزء الخامس» in Arabic, and by its number in the other languages. */
internal fun juzName(juz: Int): String = say(R.string.juz_named, if (InterfaceText.language == AppLanguage.ARABIC) sayList(R.array.juz_ordinals)[juz - 1] else numeral(juz))

/** The number a print gives a verse. Where it parts one verse into two, both are named. */
/** The number a stretch of reading begins with. At the head of a surah that is its first, though a print may give it to the basmala. */
internal fun MushafStructure.startNumeral(ref: AyahRef): String = if (ref.ayah == 1) numeral(1) else verseNumeral(ref)
internal fun MushafStructure.verseNumeral(ref: AyahRef): String = printed(ref).let { if (it.first == it.last) numeral(it.first) else "${numeral(it.first)}–${numeral(it.last)}" }

internal data class SurahSpan(val surah: Int, val first: Int, val last: Int)

/** The surahs a juz touches, trimmed to the verses that really belong to it. */
internal fun juzSpans(juz: Int, mushaf: MushafStructure = Riwayah.HAFS.mushaf): List<SurahSpan> {
    val start = mushaf.juzStart(juz)
    val end = mushaf.juzEnd(juz)
    return (start.surah..end.surah).map { surah ->
        SurahSpan(surah, if (surah == start.surah) start.ayah else 1, if (surah == end.surah) end.ayah else mushaf.ayahCount(surah))
    }
}

@Composable
internal fun MushafHome(
    model: MushafViewModel,
    onOpen: (page: Int, highlight: AyahRef?) -> Unit,
    onListen: (surah: Int) -> Unit,
    onCreateProject: (surah: Int, first: Int, last: Int) -> Unit,
    onLessons: () -> Unit,
) {
    val state by model.store.state.collectAsState()
    val download by model.download.state.collectAsState()
    val mushaf = state.structure
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableIntStateOf(0) }
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var matches by remember { mutableStateOf<List<VerseMatch>?>(emptyList()) }
    var searchFailed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    val results = rememberLazyListState()
    LaunchedEffect(state.edition, download.running) { model.download.refresh(state.edition) }
    LaunchedEffect(query, retry, state.riwayah) {
        searchFailed = false
        if (query.trim().length < 2) { matches = emptyList(); return@LaunchedEffect }
        matches = null
        delay(280)
        try { matches = model.search.find(query, state.riwayah) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { matches = emptyList(); searchFailed = true }
    }
    fun close() { searching = false; query = ""; focus.clearFocus() }
    BackHandler(searching) { close() }
    Column(Modifier.fillMaxSize().testTag("quran-index")) {
        ScreenTitle(say(R.string.mushaf)) {
            IconButton({ if (searching) close() else searching = true }, Modifier.testTag("open-mushaf-search")) {
                Icon(if (searching) Icons.Outlined.Close else Icons.Outlined.Search, if (searching) say(R.string.close_search) else say(R.string.search_surahs_verses))
            }
            Box {
                var menu by remember { mutableStateOf(false) }
                IconButton({ menu = true }, Modifier.testTag("mushaf-menu")) { Icon(Icons.Outlined.MoreVert, say(R.string.mushaf_menu)) }
                DropdownMenu(menu, { menu = false }) {
                    MenuEntry(Icons.Outlined.School, say(R.string.lessons), Modifier.testTag("mushaf-lessons")) { menu = false; onLessons() }
                    MenuEntry(if (state.edition.bundled || download.edition == state.edition && download.complete) Icons.Outlined.OfflinePin else Icons.Outlined.DownloadForOffline,
                        say(R.string.save_mushaf_device), Modifier.testTag("mushaf-storage")) { menu = false; managing = true }
                }
            }
        }
        AnimatedVisibility(searching) {
            SearchField(query, { query = it }, say(R.string.surah_number_or_words_verse), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("surah-search"), opened = true, onDone = focus::clearFocus)
        }
        if (searching && query.isNotBlank()) LazyColumn(Modifier.fillMaxSize(), results, contentPadding = PaddingValues(bottom = 24.dp)) {
            val surahs = (1..114).filter { matchesSurah(it, query) }
            if (surahs.isNotEmpty()) item("surahs") { GroupLabel(say(R.string.surahs)) }
            items(surahs, key = { "s$it" }) { surah -> SurahRow(surah, mushaf, onOpen = { focus.clearFocus(); onOpen(mushaf.surahPage(surah), null) }, onMenu = { chosen = surah }) }
            val found = matches
            when {
                found == null -> item("busy") { WorkingLine(say(R.string.searching_mushaf), Modifier.padding(top = 16.dp)) }
                searchFailed -> item("failed") { StateNotice(say(R.string.verses_could_not_searched), detail = say(R.string.first_search_needs_connection_load_text), icon = Icons.Outlined.CloudOff, action = say(R.string.try_again), onAction = { retry++ }) }
                found.isNotEmpty() -> {
                    item("verses") { GroupLabel(if (found.size == 60) say(R.string.first_matching_verses, numeral(60)) else say(R.string.matching_verses, numeral(found.size))) }
                    items(found, key = { it.ref.key }) { match ->
                        val place = say(R.string.verse_at_page, MushafStructure.surahName(match.ref.surah), mushaf.verseNumeral(match.ref), numeral(mushaf.pageOf(match.ref)))
                        val open = { focus.clearFocus(); onOpen(mushaf.pageOf(match.ref), match.ref) }
                        if (state.riwayah == Riwayah.WARSH) Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).padding(horizontal = 16.dp, vertical = 8.dp)) {
                            WarshText(match.text, 20.sp, 38.sp, Modifier.fillMaxWidth(), maxLines = 2)
                            Text(place, style = MaterialTheme.typography.bodySmall, color = Muted)
                        } else Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open).padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(remember(match) { HafsSpelling.verse(match.text, match.ref, own = true) }, Modifier.fillMaxWidth(), fontFamily = hafsFace, fontSize = 20.sp, lineHeight = 36.sp,
                                style = LocalTextStyle.current.copy(textDirection = TextDirection.Rtl), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(place, style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                    }
                }
                surahs.isEmpty() -> item("none") { StateNotice(say(R.string.nothing_found), detail = say(R.string.try_shorter_word_or_write_without), action = say(R.string.clear_search), onAction = { query = "" }) }
            }
        } else LazyColumn(Modifier.fillMaxSize().testTag("index-list"), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("resume") { ResumeCard(mushaf, state.lastPage) { onOpen(state.lastPage ?: 1, null) } }
            // Once every page is here the header's mark says so, and the card gives its place back to the index.
            if (!state.edition.bundled && (download.running || download.edition == state.edition && !download.complete)) item("offline") { OfflineMushaf(model, Modifier.animateItem().padding(horizontal = 16.dp, vertical = 4.dp)) }
            item("tabs") { PageTabs(listOf(say(R.string.surahs), say(R.string.juz), say(R.string.bookmarks)), tab, { tab = it }, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), listOf("index-tab-0", "index-tab-1", "index-tab-2")) }
            when (tab) {
                0 -> itemsIndexed((1..114).toList(), key = { _, surah -> "s$surah" }) { index, surah ->
                    SurahRow(surah, mushaf, Modifier.arrive(index, "surah"), onOpen = { onOpen(mushaf.surahPage(surah), null) }, onMenu = { chosen = surah })
                }
                1 -> juzRows(mushaf, expanded, { expanded = if (expanded == it) 0 else it }, { onOpen(it, null) }, onCreateProject)
                else -> if (state.marks.isEmpty()) item("no-bookmarks") {
EmptyPage(EmptyScene.RIBBON, say(R.string.no_bookmarks_yet), say(R.string.bookmark_hint))
                } else items(state.marks.toList(), key = { it.key }) { ref ->
                    RuttilatRow(say(R.string.verse_reference, MushafStructure.surahName(ref.surah), mushaf.verseNumeral(ref)), subtitle = say(R.string.page_mushaf, numeral(mushaf.pageOf(ref)), juzName(mushaf.juzOf(ref))),
                        leading = { IconSeat(Icons.Outlined.Bookmark, tint = Gold, container = palette.goldContainer) },
                        trailing = { IconButton({ model.toggleBookmark(ref) }, Modifier.testTag("remove-bookmark-${ref.key}")) { Icon(Icons.Outlined.BookmarkRemove, say(R.string.remove_bookmark), tint = Muted) } }) {
                        onOpen(mushaf.pageOf(ref), ref)
                    }
                }
            }
        }
    }
    if (chosen != 0) RuttilatSheet({ chosen = 0 }, title = say(R.string.surah_named, MushafStructure.surahName(chosen)), scrolls = true) {
        val surah = chosen
        RuttilatRow(say(R.string.open_in_mushaf), leading = { IconSeat(Icons.AutoMirrored.Outlined.MenuBook) }, modifier = Modifier.testTag("index-open-mushaf")) { chosen = 0; onOpen(mushaf.surahPage(surah), null) }
        RuttilatRow(say(R.string.listen_player), leading = { IconSeat(Icons.Outlined.Headphones) }, modifier = Modifier.testTag("index-listen-in-player")) { chosen = 0; onListen(surah) }
        RuttilatRow(say(R.string.create_studio_project), leading = { IconSeat(Icons.Outlined.MovieCreation) }, modifier = Modifier.testTag("index-open-studio")) { chosen = 0; onCreateProject(surah, 1, mushaf.ayahCount(surah)) }
        Spacer(Modifier.height(16.dp))
    }
    if (managing) RuttilatSheet({ managing = false }, title = say(R.string.mushaf_without_connection), scrolls = true) {
        Text(say(R.string.every_page_open_saved_download_whole), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Muted)
        MushafShelf(model, Modifier.padding(16.dp).padding(bottom = 12.dp), onOpened = { managing = false })
    }
}

@Composable
private fun ResumeCard(mushaf: MushafStructure, page: Int?, onOpen: () -> Unit) {
    val target = page ?: 1
    val start = mushaf.pageStart(target)
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    HeroSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).pressScale(source).testTag("resume-mushaf")) {
        Row(Modifier.fillMaxWidth().combinedClickable(source, ripple(), role = Role.Button, onClickLabel = say(R.string.open_mushaf), onClick = onOpen).padding(20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f)) {
                Text(if (page == null) say(R.string.start_reading) else say(R.string.resume_reading), style = MaterialTheme.typography.labelLarge, color = palette.onHeroMuted)
                Text(say(R.string.surah_named, MushafStructure.surahName(start.surah)), style = MaterialTheme.typography.headlineMedium)
                Text(say(R.string.page_juz_riwayah, numeral(target), juzName(mushaf.juzOf(start)), mushaf.riwayah.label), style = MaterialTheme.typography.bodySmall, color = palette.onHeroMuted)
            }
            ProgressRing(target / mushaf.pages.toFloat(), Modifier.size(64.dp), 5.dp) { Icon(Icons.AutoMirrored.Outlined.MenuBook, null, tint = palette.onHero) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SurahRow(surah: Int, mushaf: MushafStructure, modifier: Modifier = Modifier, onOpen: () -> Unit, onMenu: () -> Unit) {
    val name = MushafStructure.surahName(surah)
    Row(modifier.fillMaxWidth().testTag("surah-row-$surah").combinedClickable(role = Role.Button, onClickLabel = say(R.string.open_surah_mushaf), onClick = onOpen, onLongClick = onMenu, onLongClickLabel = say(R.string.options_surah, name))
        .heightIn(min = 68.dp).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        KhatimBadge(numeral(surah))
        Column(Modifier.weight(1f)) {
            Text(say(R.string.surah_named, name), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(say(R.string.revealed_verses_page, if (MushafStructure.isMadani(surah)) say(R.string.medinan) else say(R.string.meccan), ayahsLabel(mushaf.printedCount(surah)), numeral(mushaf.surahPage(surah))), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        IconButton(onMenu, Modifier.testTag("surah-menu-$surah")) { Icon(Icons.Outlined.MoreVert, say(R.string.options_surah, name), tint = Muted) }
    }
}

@Composable
internal fun SurahGrid(mushaf: MushafStructure, modifier: Modifier = Modifier, onSurah: (Int) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    Column(modifier) {
        SearchField(query, { query = it }, say(R.string.surah_name_or_number), Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items((1..114).filter { matchesSurah(it, query) }, key = { it }) { surah ->
                RuttilatRow(MushafStructure.surahName(surah), subtitle = say(R.string.page_numbered, numeral(mushaf.surahPage(surah))), leading = { KhatimBadge(numeral(surah), size = 40.dp) }) { onSurah(surah) }
            }
        }
    }
}

private fun LazyListScope.juzRows(mushaf: MushafStructure, expanded: Int, onToggle: (Int) -> Unit, onOpen: (Int) -> Unit, onCreateProject: (Int, Int, Int) -> Unit) {
    items((1..30).toList(), key = { "j$it" }) { juz ->
        val start = mushaf.juzStart(juz)
        val open = expanded == juz
        val turn by animateFloatAsState(if (open) 180f else 0f, label = "juz")
        Column {
            RuttilatRow(juzName(juz), Modifier.testTag("juz-row-$juz").semantics { stateDescription = if (open) say(R.string.expanded) else say(R.string.collapsed_row) },
                subtitle = say(R.string.surah_verse_page, MushafStructure.surahName(start.surah), mushaf.startNumeral(start), numeral(mushaf.pageOf(start))), leading = { KhatimBadge(numeral(juz), selected = open) },
                trailing = { Icon(Icons.Outlined.ExpandMore, null, Modifier.graphicsLayer { rotationZ = turn }, tint = Muted) }) { onToggle(juz) }
            AnimatedVisibility(open) {
                Plate(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), padding = PaddingValues(12.dp)) {
                    FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = 4, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(8) { part ->
                            val quarter = (juz - 1) * 8 + part
                            val page = mushaf.pageOf(mushaf.quarterStart(quarter))
                            FilledTonalButton({ onOpen(page) }, Modifier.weight(1f).heightIn(min = 52.dp).testTag("quarter-$quarter"), shape = MaterialTheme.shapes.small, contentPadding = PaddingValues(4.dp)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(when (part % 4) { 0 -> "${say(R.string.detail_hizb)} ${numeral(quarter / 4 + 1)}"; 1 -> say(R.string.quarter); 2 -> say(R.string.half); else -> say(R.string.three_quarters_short) }, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    Text(say(R.string.page_short, numeral(page)), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    juzSpans(juz, mushaf).forEach { span ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("juz-$juz-surah-${span.surah}"), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(say(R.string.surah_named, MushafStructure.surahName(span.surah)), style = MaterialTheme.typography.titleSmall)
                                Text(say(R.string.from_to, mushaf.startNumeral(AyahRef(span.surah, span.first)), numeral(mushaf.printed(AyahRef(span.surah, span.last)).last)), style = MaterialTheme.typography.bodySmall, color = Muted)
                            }
                            TextButton({ onCreateProject(span.surah, span.first, span.last) }, Modifier.heightIn(min = 48.dp).testTag("juz-create-$juz-${span.surah}")) {
                                Icon(Icons.Outlined.MovieCreation, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(say(R.string.create_project))
                            }
                        }
                    }
                }
            }
        }
    }
}

private val hafsFace = FontFamily(Font(R.font.uthmanic_hafs))
