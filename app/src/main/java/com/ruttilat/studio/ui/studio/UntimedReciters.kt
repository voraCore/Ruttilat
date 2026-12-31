package com.ruttilat.studio.ui.studio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MovieCreation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.spokenKind
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.design.sourcesLabel
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningPerson
import com.ruttilat.studio.ui.listening.ListeningReader
import com.ruttilat.studio.ui.listening.ListeningReciterAvatar
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.ListeningViewModel
import com.ruttilat.studio.ui.listening.ReciterEntry
import com.ruttilat.studio.ui.listening.ReciterIndex
import com.ruttilat.studio.ui.listening.RecordingWords
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.ui.listening.editionOptions
import com.ruttilat.studio.ui.listening.editionTitles
import com.ruttilat.studio.ui.listening.matchesListeningSearch
import com.ruttilat.studio.ui.listening.surahIn
import com.ruttilat.studio.ui.listening.surahTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A recording whose verses nobody timed, taken for a video. [narration] is null where its publisher does not say which one it is in, and [foreign] is one
 * whose text the app does not have.
 */
internal data class UntimedRecording(val track: ListeningTrack, val narration: Riwayah?, val foreign: Boolean = false) {
    /** The surah it is known to hold. One of an archive may hold any. */
    val surah: Int? get() = track.id.chapterId.chapterOrdinal() ?: surahIn(track.title)

    companion object {
        val Saver: Saver<UntimedRecording?, Any> = listSaver(
            save = { chosen -> chosen?.track?.let { listOf(it.id.sourceId, it.id.readerId, it.id.chapterId, it.title, it.readerName, it.readerDetail.orEmpty(), it.sourceName, it.portraitUrl.orEmpty(), it.personKey.orEmpty(), chosen.narration?.storageValue.orEmpty(), if (chosen.foreign) "foreign" else "") } ?: emptyList() },
            restore = { kept -> if (kept.size < 10) null else UntimedRecording(ListeningTrack(ListeningTrackId(kept[0], kept[1], kept[2]), kept[3], kept[4], kept[5].ifEmpty { null }, kept[6], kept[7].ifEmpty { null }, kept[8].ifEmpty { null }), Riwayah.from(kept[9].ifEmpty { null }), kept.getOrNull(10) == "foreign") })
    }
}

/** Opens a new video over a recording, from wherever it is listed. */
internal val LocalStudioDoor = staticCompositionLocalOf<((ListeningTrack) -> Unit)?> { null }

/** The same entry in the menu of every recording. */
@Composable
internal fun UseInStudio(track: ListeningTrack, onChosen: () -> Unit) {
    val door = LocalStudioDoor.current ?: return
    com.ruttilat.studio.ui.listening.MenuEntry(Icons.Outlined.MovieCreation, say(R.string.use_in_studio), Modifier.testTag("use-in-studio")) { onChosen(); door(track) }
}

/** The narration an edition is said to be in, and whether it is known to be another than [wanted]. */
internal fun ListeningReader.saidNarration(): Riwayah? = riwayah ?: detail?.let { RecordingWords(it).riwayah }
internal fun ListeningReader.isAnotherThan(wanted: Riwayah): Boolean = (riwayah ?: detail?.let(::RecordingWords)?.let { if (it.narration == null) wanted else it.riwayah }) != wanted
internal fun ListeningTrack.isAnotherThan(wanted: Riwayah): Boolean = RecordingWords(title).let { it.narration != null && it.riwayah != wanted }
/** Whether its publisher says where the verses of this surah begin. Such a recording is in the list of those with times. */
private fun ListeningReader.times(surah: Int, wanted: Riwayah) = !isArchive && timing != null && riwayah == wanted && timedChapterIds?.contains(surah.toString()) != false

/** Who has recordings without times, by name: everyone while nothing is searched for. */
@Composable
internal fun rememberUntimedPeople(index: ReciterIndex, query: String, shown: Boolean): List<ReciterEntry>? = produceState<List<ReciterEntry>?>(null, index, query, shown) {
    value = if (!shown) emptyList() else withContext(Dispatchers.Default) { index.search(query, index.entries.filter { entry -> entry.person.readers.any { it.timing == null || it.needsEditions } }) }
}.value

internal fun LazyListScope.untimedPeople(people: List<ReciterEntry>, note: String?, onOpen: (ReciterEntry) -> Unit) = items(people, key = { "untimed-${it.key}" }) { entry ->
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button) { onOpen(entry) }.testTag("untimed-${entry.key}").padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ListeningReciterAvatar(entry.person.portraitUrl, Modifier.size(44.dp).clip(CircleShape), entry.key.hashCode())
        Column(Modifier.weight(1f)) {
            Text(entry.name, style = MaterialTheme.typography.titleSmall)
            Text(listOfNotNull(note, sourcesLabel(entry.sources)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        ForwardMark()
    }
}

/**
 * Everything one person recorded that has no times, from all publishers together, and then the recordings of the one that is chosen. Where the edition
 * holds whole surahs the surah of the video is taken from it at once. With [onTimed] the recordings with times are among them.
 */
@Composable
internal fun ColumnScope.UntimedRecordings(model: ListeningViewModel, person: ListeningPerson, surah: Int, riwayah: Riwayah, onBack: () -> Unit, onTimed: ((ListeningReader) -> Unit)? = null, onChosen: (UntimedRecording) -> Unit) {
    val catalog = (model.catalog as? ListeningLoad.Ready)?.value
    val readers = remember(catalog, person.key) { catalog?.readers.orEmpty().filter { !it.isArchive && it.personKey == person.key }.ifEmpty { person.readers } }
    LaunchedEffect(readers, model.catalogWindow) { readers.filter { it.needsEditions }.forEach(model::loadEditions) }
    val every = editionOptions(readers, model)
    val untimed = remember(every, surah, riwayah, onTimed != null) { every.filter { (it.isArchive || it.supportsChapter(surah.toString())) && (onTimed != null || !it.times(surah, riwayah)) } }
    val fitting = remember(untimed, riwayah) { untimed.filterNot { it.isAnotherThan(riwayah) }.sortedWith(compareBy({ !it.times(surah, riwayah) }, { it.group }, { it.sourceId })) }
    val titles = remember(fitting) { editionTitles(fitting) }
    var opened by rememberSaveable(person.key) { mutableStateOf<String?>(null) }
    val edition = fitting.firstOrNull { it.key == opened }
    var query by rememberSaveable(person.key, opened) { mutableStateOf("") }
    val back = { if (opened != null) opened = null else onBack() }
    BackHandler { back() }
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(back, Modifier.testTag("untimed-back")) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back)) }
        SearchField(query, { query = it }, say(if (edition == null) R.string.search_editions else R.string.search_recordings), Modifier.weight(1f).testTag("untimed-query"))
    }
    Text(person.voice + if (edition == null) "" else " · " + titles[edition.key].orEmpty(), Modifier.padding(horizontal = 16.dp).padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    if (edition == null) {
        val busy = readers.any { model.readerEditions[it.key] == ListeningLoad.Loading }
        val shown = remember(fitting, titles, query) { fitting.filter { query.isBlank() || matchesListeningSearch("${titles[it.key]} ${it.sourceName}", query, "") } }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 240.dp).testTag("untimed-editions"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            if (shown.isEmpty() && !busy) item { StateNotice(say(if (query.isBlank()) R.string.reciter_has_no_recorded_surahs else R.string.no_edition_matches)) }
            shown.groupBy { it.group }.forEach { (group, own) ->
                item("group-$group") { Text("${group.label} · ${numeral(own.size)}", Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Muted) }
                items(own, key = { it.key }) { one ->
                    Recorded(titles[one.key].orEmpty(), listOfNotNull(one.sourceName, one.timing?.label.takeIf { one.times(surah, riwayah) }, one.chapterIds?.size?.takeIf { it in 1..113 }?.let { com.ruttilat.studio.design.surahsLabel(it) }).joinToString(" · "), "untimed-edition-${one.key}") {
                        if (one.isArchive) opened = one.key
                        else if (onTimed != null && one.times(surah, riwayah)) onTimed(one)
                        else onChosen(UntimedRecording(ListeningTrack(ListeningTrackId(one.sourceId, one.id, surah.toString()), MushafStructure.arabicSurahName(surah), one.name, one.detail, one.sourceName, one.portraitUrl, one.personKey), one.saidNarration()))
                    }
                }
            }
            readers.filter { model.readerEditions[it.key] is ListeningLoad.Error }.forEach { failed -> item("failed-${failed.key}") {
                TextButton({ model.loadEditions(failed) }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.load_editions_again, failed.sourceName)) } } }
            val others = untimed.size - fitting.size
            if (others > 0) item("others") { Text(say(R.string.hidden_other_narrations, numeral(others)), Modifier.padding(top = 16.dp).testTag("other-narrations"), style = MaterialTheme.typography.bodySmall, color = Muted) }
        }
    } else {
        LaunchedEffect(edition.key, model.catalogWindow) { model.loadReader(edition) }
        val answer = model.recordingsForReader(edition)
        val state = model.archiveState(edition)
        // What names the surah of the video comes first. The rest may hold it as well, since the title of a night often does not say.
        val tracks = remember(answer, query, surah) { (answer as? ListeningLoad.Ready)?.value.orEmpty().filterNot { it.isAnotherThan(riwayah) }
            .filter { query.isBlank() || matchesListeningSearch(it.surahTitle, query, it.id.chapterId) }.sortedBy { if ((it.id.chapterId.chapterOrdinal() ?: surahIn(it.title)) == surah) 0 else 1 } }
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 240.dp).testTag("untimed-recordings"), rememberLazyListState(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item("choose") { Text(say(R.string.choose_recording), Modifier.padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = Muted) }
            if (tracks.isEmpty()) item("state") { when (answer) {
                is ListeningLoad.Error -> StateNotice(answer.message, action = say(R.string.try_again), onAction = { model.loadReader(edition) })
                is ListeningLoad.Ready -> StateNotice(say(R.string.no_recording_matches))
                else -> WorkingLine(say(R.string.loading_archive))
            } }
            items(tracks, key = { it.id.toString() }) { track ->
                Recorded(track.surahTitle, track.readerDetail?.takeIf { it != edition.detail }?.let(::spokenKind), "untimed-recording-${track.id.chapterId}") { onChosen(UntimedRecording(track, RecordingWords(track.title).riwayah ?: edition.saidNarration())) }
            }
            if (state.page?.nextCursor != null) item("more") {
                if (state.error != null) TextButton({ model.loadArchivePage(edition) }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.show_more_recordings)) }
                else { LaunchedEffect(state.page.tracks.size) { model.loadArchivePage(edition) }; WorkingLine(say(R.string.loading_more_recordings)) }
            }
        }
    }
}

@Composable
private fun Recorded(title: String, detail: String?, tag: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).testTag(tag).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted)
    }
    ForwardMark()
}
