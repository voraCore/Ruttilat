package com.ruttilat.studio.ui.listening

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.foundIn
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.spokenKind
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.FilterStrip
import com.ruttilat.studio.design.FilterWord
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionMenu
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.surahsLabel

/**
 * Everything a reciter recorded, by its kind and its year. A word that is typed is looked for in what every edition says of itself, and also among the
 * recordings of the lists. [onSelect] opens an edition, with the word where it was found inside it.
 */
@Composable
internal fun EditionsSheet(editions: List<ListeningReader>, titles: Map<String, String>, current: ListeningReader, model: ListeningViewModel, typing: Boolean, onDismiss: () -> Unit,
    onSelect: (ListeningReader, String?) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf<EditionGroup?>(null) }
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    var sourceId by rememberSaveable { mutableStateOf<String?>(null) }
    var narration by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (typing) requester.requestFocus() }
    val all = remember(editions, titles) { editions.map { EditionFacts(it, titles[it.key].orEmpty()) } }
    val filter = EditionFilter(group, year, sourceId, narration)
    val sections = remember(all, filter, search, model.sourceOrder) { editionSections(all, filter, search, model.sourceOrder) }
    val query = search.trim()
    // The lists of single recitations come with the names of the editions, so they are looked through as well.
    val lists = remember(all) { all.filter { it.edition.isArchive } }
    LaunchedEffect(query.length > 1, lists) { if (query.length > 1) lists.filter { it.edition.namesItsRecordings() }.forEach { model.loadReader(it.edition) } }
    val recordings by remember(lists, query, filter) { derivedStateOf {
        if (query.length < 2) emptyList() else lists.filter(filter::takes).flatMap { list -> model.archiveState(list.edition).page?.tracks.orEmpty().filter { foundIn(it.title, query) }.map { list to it } }
    } }
    val counts = remember(all) { all.groupingBy { it.edition.group }.eachCount().toSortedMap() }
    val years = remember(all) { all.mapNotNull { it.year }.distinct().sortedByDescending(::sinceBirth) }
    val sources = remember(all, model.sourceOrder) { model.sourceOrder.arrange(all.map { it.edition.sourceId to it.edition.sourceName }.distinct()) { it.first } }
    val narrations = remember(all) { all.mapNotNull { it.narration }.distinct() }
    val list = rememberLazyListState()
    LaunchedEffect(filter, query) { list.scrollToItem(0) }

    @Composable fun <T : Any> Choice(tag: String, title: String, every: String, offered: List<Pair<T, String>>, chosen: T?, onChoose: (T?) -> Unit) {
        if (offered.size < 2) return
        var open by remember { mutableStateOf(false) }
        Box {
            FilterWord(offered.firstOrNull { it.first == chosen }?.second ?: title, chosen != null, { focus.clearFocus(); open = true }, Modifier.testTag("editions-by-$tag"), trailing = Icons.Outlined.ArrowDropDown)
            OptionMenu(open, listOf<Pair<T?, String>>(null to every) + offered, chosen, "editions-$tag", { open = false }, name = { it?.toString() ?: "all" }) { onChoose(it); open = false }
        }
    }

    RuttilatSheet(onDismiss, title = say(R.string.editions), stays = true) {
        SearchField(search, { search = it }, say(R.string.editions_hint), Modifier.padding(horizontal = 16.dp).focusRequester(requester).testTag("editions-search"), onDone = focus::clearFocus)
        FilterStrip(Modifier.testTag("editions-filters")) {
            if (counts.size > 1) counts.forEach { (kind, count) ->
                FilterWord("${kind.label} ${numeral(count)}", group == kind, { group = if (group == kind) null else kind }, Modifier.testTag("editions-kind-${kind.name.lowercase()}"))
            }
            Choice("year", say(R.string.edition_year), say(R.string.every_year), years.map { it to numeral(it) }, year) { year = it }
            Choice("source", say(R.string.source), say(R.string.all_sources), sources, sourceId) { sourceId = it }
            Choice("narration", say(R.string.edition_narration), say(R.string.every_narration), narrations.map { it to spokenKind(it) }, narration) { narration = it }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("editions-list"), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            if (sections.isEmpty() && recordings.isEmpty()) item("none") { Text(say(R.string.no_edition_matches), Modifier.padding(16.dp), color = Muted) }
            sections.forEach { section ->
                item("kind-${section.group}-${section.year}") {
                    Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.Bottom) {
                        GroupLabel(listOfNotNull(section.group.label, section.year?.let(::numeral)).joinToString(" "), Modifier.weight(1f))
                        Text(numeral(section.editions.size), Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.labelMedium, color = Muted)
                    }
                }
                items(section.editions, key = { it.edition.key }) { facts ->
                    val edition = facts.edition
                    val on = edition.key == current.key
                    Row(Modifier.animateItem().fillMaxWidth().heightIn(min = 60.dp).selectable(on, role = Role.RadioButton) { focus.clearFocus(); onSelect(edition, null) }.testTag("edition-row-${edition.key}").padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(facts.title, style = MaterialTheme.typography.bodyLarge)
                            Text(listOfNotNull(edition.sourceName, edition.chapterIds?.size?.takeIf { it in 1..113 }?.let { surahsLabel(it) }, edition.timing?.label ?: say(R.string.listening_only)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        if (on) Icon(Icons.Outlined.Check, say(R.string.selected_mark), tint = Accent)
                    }
                }
            }
            if (recordings.isNotEmpty()) {
                item("recordings") { GroupLabel(say(R.string.found_recordings), Modifier.testTag("editions-recordings").semantics { heading() }) }
                items(recordings.take(MOST_FOUND), key = { (_, track) -> "found-${track.id}" }) { (list, track) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClickLabel = say(R.string.choose_edition)) { focus.clearFocus(); onSelect(list.edition, query) }.testTag("found-recording").padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Headphones, null, Modifier.padding(end = 14.dp).size(20.dp), tint = Muted)
                        Column(Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${list.title} · ${list.edition.sourceName}", style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        ForwardMark()
                    }
                }
            }
        }
    }
}

/** Lists that the archive made from the names of its recordings. Nothing more has to be asked to know what is in them. */
private fun ListeningReader.namesItsRecordings() = sourceId == ArchiveListeningSource.provider.id && id.substringAfterLast('|').let { it == "single" || it.matches(Regex("p\\d+")) }
private const val MOST_FOUND = 40
