package com.ruttilat.studio.ui.studio

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.OwnContent
import com.ruttilat.studio.data.OwnRecitation
import com.ruttilat.studio.data.SoundAddress
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.StudioReciter
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.spokenName
import com.ruttilat.studio.data.told
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.design.partedInGroup
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.ListeningViewModel
import com.ruttilat.studio.ui.listening.ReciterEntry
import com.ruttilat.studio.ui.listening.RecordingWords
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.ui.listening.matchesListeningSearch
import com.ruttilat.studio.ui.listening.surahIn
import com.ruttilat.studio.ui.listening.surahTitle
import com.ruttilat.studio.ui.listening.timecode
import com.ruttilat.studio.ui.listening.voice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The ways to a reciter. Nothing is asked of any source before one of them is opened. */
internal enum class ReciterDoor { HOME, SOURCES, LISTS, FAVOURITES, LINK }

/** What a recording from a list is for a video. */
internal sealed interface RecordingOffer {
    /** Its publisher says where the verses are. */
    data class Timed(val id: Int?, val edition: StudioReciter?) : RecordingOffer
    data class Untimed(val recording: UntimedRecording) : RecordingOffer
}

/** The narration of a recording as it is written about it, and whether it is one that the app has no text of. */
internal fun narrationOf(track: ListeningTrack): Pair<Riwayah?, Boolean> {
    val words = listOf(track.title, track.readerDetail.orEmpty()).map(::RecordingWords).firstOrNull { it.narration != null } ?: return null to false
    return words.riwayah to (words.riwayah == null)
}

/** Asks the publisher of a recording for the times of these verses. Where it cannot be asked the reason is thrown, and a source that has no times is not asked. */
internal suspend fun RuttilatViewModel.offerOf(track: ListeningTrack, ranges: Map<Int, IntRange>, riwayah: Riwayah): RecordingOffer {
    val (narration, foreign) = narrationOf(track)
    val untimed = RecordingOffer.Untimed(UntimedRecording(track, narration, foreign))
    val source = studioRecitationSources.sources[track.id.sourceId]
    if (track.id.sourceId != OwnContent.SOURCE && (source == null || riwayah !in source.timedRiwayat)) return untimed
    if (foreign || narration != null && narration != riwayah || track.id.chapterId.chapterOrdinal() == null) return untimed
    val native = track.id.readerId.toIntOrNull().takeIf { track.id.sourceId == "quran.com" }
    val edition = if (native != null) null else StudioReciter(track.id.sourceId, track.id.readerId, track.readerName)
    return if (studioTiming(native, edition, ranges, riwayah) != null) RecordingOffer.Timed(native, edition) else untimed
}

@Composable
internal fun ColumnScope.ReciterDoors(vm: RuttilatViewModel, recordings: Boolean, used: List<StudioProject>, onDoor: (ReciterDoor) -> Unit, onUsed: (StudioProject) -> Unit) {
    val lists = (vm.listening.playlists as? ListeningLoad.Ready)?.value
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RowGroup(Modifier.overMargin()) {
            RuttilatRow(say(R.string.door_sources), Modifier.testTag("door-sources"), say(R.string.door_sources_about), { IconSeat(Icons.Outlined.TravelExplore) }, { ForwardMark() }) { onDoor(ReciterDoor.SOURCES) }
            if (recordings) RuttilatRow(say(R.string.door_lists), Modifier.testTag("door-lists"), lists?.size?.takeIf { it > 0 }?.let { say(R.string.door_lists_count, numeral(it)) } ?: say(R.string.door_lists_about), { IconSeat(Icons.AutoMirrored.Outlined.QueueMusic) }, { ForwardMark() }) { onDoor(ReciterDoor.LISTS) }
            RuttilatRow(say(R.string.favourites), Modifier.testTag("door-favourites"), say(R.string.door_favourites_about), { IconSeat(Icons.Outlined.FavoriteBorder) }, { ForwardMark() }) { onDoor(ReciterDoor.FAVOURITES) }
            if (recordings) RuttilatRow(say(R.string.door_link), Modifier.testTag("door-link"), say(R.string.door_link_about), { IconSeat(Icons.Outlined.Link) }, { ForwardMark() }) { onDoor(ReciterDoor.LINK) }
        }
        if (used.isNotEmpty()) {
            Text(say(R.string.reciters_used_before), Modifier.padding(top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            RowGroup(Modifier.overMargin()) {
                used.forEach { one -> RuttilatRow(spokenName(one.reciterDisplayName), Modifier.testTag("used-reciter-${one.studioReciter?.let { "${it.sourceId}:${it.editionId}" } ?: one.reciterId}"), null, { IconSeat(Icons.Outlined.RecordVoiceOver) }) { onUsed(one) } }
            }
        }
    }
}

/** Every recording in the lists of the player, list by list. Those of the surah of the video come first in each. */
@Composable
internal fun ColumnScope.ListedRecordings(model: ListeningViewModel, query: String, surah: Int, busy: Boolean, onChosen: (ListeningTrack) -> Unit) {
    LaunchedEffect(Unit) { model.loadPlaylists() }
    val state = model.playlists
    val shown = remember(state, query, surah) {
        (state as? ListeningLoad.Ready)?.value.orEmpty().map { list -> list to list.tracks.filter { track -> query.isBlank() || matchesListeningSearch("${track.surahTitle} ${track.voice} ${list.name}", query, track.id.chapterId) }
            .sortedBy { if (it.surahOf() == surah) 0 else 1 } }.filter { it.second.isNotEmpty() }
    }
    LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 240.dp).testTag("listed-recordings"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        if (shown.isEmpty()) item("state") { when {
            state is ListeningLoad.Error -> StateNotice(state.message, Modifier.overMargin())
            state !is ListeningLoad.Ready -> WorkingLine(say(R.string.opening_lists))
            query.isNotBlank() -> StateNotice(say(R.string.no_recording_matches), Modifier.overMargin())
            else -> StateNotice(say(R.string.lists_are_empty), Modifier.overMargin(), say(R.string.lists_are_empty_about))
        } }
        shown.forEach { (list, tracks) ->
            item("list-${list.id}") { Text("${list.name} · ${numeral(tracks.size)}", Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = Muted) }
            itemsIndexed(tracks, key = { index, track -> "${list.id}-$index-${track.id}" }) { _, track ->
                RecordingRow(track.surahTitle, listOfNotNull(track.voice, track.sourceName.takeIf { it.isNotBlank() }).joinToString(" · "), "listed-${track.id}", !busy) { onChosen(track) }
            }
        }
    }
}

internal fun ListeningTrack.surahOf(): Int? = id.chapterId.chapterOrdinal() ?: surahIn(title)

@Composable
internal fun RecordingRow(title: String, detail: String?, tag: String, enabled: Boolean = true, onClick: () -> Unit) = RuttilatRow(title, Modifier.overMargin().testTag(tag), detail?.ifBlank { null }, trailing = { ForwardMark() }, enabled = enabled, onClick = onClick)

/** The people the listener gave a heart to. Their names are in the lists of the sources, so those are read when this is opened. */
@Composable
internal fun ColumnScope.FavouriteReciters(model: ListeningViewModel, people: List<ReciterEntry>?, busy: Boolean, onOpen: (ReciterEntry) -> Unit) {
    LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 240.dp).testTag("favourite-reciters"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        if (people.isNullOrEmpty()) item("state") {
            if (model.favoriteReciters.isEmpty()) StateNotice(say(R.string.no_favourites), Modifier.overMargin(), say(R.string.no_favourites_about))
            else if (busy || people == null) WorkingLine(say(R.string.loading_reciters_list))
            else StateNotice(say(R.string.no_reciter_of_this_name), Modifier.overMargin())
        } else untimedPeople(people, null, onOpen)
    }
}

/** A recording from an address, or from the files of the device. Those that were brought before are under it. */
@Composable
internal fun ColumnScope.BroughtRecordings(vm: RuttilatViewModel, surah: Int, onChosen: (ListeningTrack) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var written by rememberSaveable { mutableStateOf("") }
    var issue by rememberSaveable { mutableStateOf<String?>(null) }
    var bringing by remember { mutableStateOf<Job?>(null) }
    val progress = vm.bringingSound.takeIf { bringing?.isActive == true }
    fun bring(work: suspend () -> com.ruttilat.studio.data.OwnSound) {
        issue = null
        bringing = scope.launch {
            try { onChosen(work().track(surah)) } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { issue = error.told() ?: say(R.string.address_not_brought) } finally { bringing = null }
        }
    }
    fun ask() { when (val address = SoundAddress.of(written)) {
        is SoundAddress.File -> bring { vm.bringSound(address) }
        SoundAddress.Films -> issue = say(R.string.youtube_gives_no_sound)
        SoundAddress.Unreadable -> issue = say(R.string.address_not_understood)
    } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> if (uri != null) bring { vm.bringSound(uri) } }
    val sounds = vm.ownSounds.items.collectAsState().value.orEmpty().filter { it.listed }
    LazyColumn(Modifier.weight(1f, fill = false).heightIn(min = 240.dp).imePadding().testTag("brought-recordings"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item("bring") { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(written, { written = it.take(2000); issue = null }, Modifier.fillMaxWidth().testTag("sound-address"), singleLine = true, shape = MaterialTheme.shapes.small, enabled = progress == null,
                placeholder = { Text(say(R.string.paste_sound_link), color = Muted) }, textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                trailingIcon = { IconButton({ (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.let { written = it.trim(); issue = null } }, Modifier.testTag("paste-address"), progress == null) { Icon(Icons.Outlined.ContentPaste, say(R.string.paste)) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { if (written.isNotBlank()) ask() }),
                colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent))
            Text(say(R.string.sound_link_about), style = MaterialTheme.typography.bodySmall, color = Muted)
            issue?.let { Text(it, Modifier.testTag("sound-address-issue").semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            if (progress != null) Row(verticalAlignment = Alignment.CenterVertically) {
                WorkingLine(if (progress > 0) say(R.string.bringing_sound_percent, numeral(progress)) else say(R.string.bringing_sound), Modifier.weight(1f).overMargin(), progress.takeIf { it > 0 }?.div(100f))
                com.ruttilat.studio.design.TextButton({ bringing?.cancel() }) { Text(say(R.string.cancel)) }
            } else {
                Button({ ask() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("bring-sound"), enabled = written.isNotBlank()) { Text(say(R.string.bring_sound)) }
                FilledTonalButton({ picker.launch(arrayOf("audio/*", "video/*", "application/ogg")) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("sound-from-device")) { Icon(Icons.Outlined.FolderOpen, null, Modifier.padding(end = 8.dp)); Text(say(R.string.choose_sound_file)) }
            }
        } }
        if (sounds.isNotEmpty()) item("brought-title") { Text(say(R.string.brought_before), Modifier.padding(top = 20.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
        items(sounds, key = { it.id }) { sound -> RecordingRow(sound.title, listOf(sound.source, timecode(sound.lengthMs).numerals()).filter { it.isNotBlank() }.joinToString(" · "), "brought-${sound.id}", progress == null) { onChosen(sound.track(surah)) } }
    }
}

/** What is made of a recording. Files of times are chosen from here by whoever wants one, and none is ever put on a recording by itself. */
internal object RecordingUse {
    const val PUBLISHED = "published"; const val TIME = "time"; const val SOUND = "sound"
    fun file(id: String) = "file:$id"
    fun fileOf(use: String): String? = use.removePrefix("file:").takeIf { use.startsWith("file:") }
}

@Composable
internal fun rememberTimesOf(vm: RuttilatViewModel, track: ListeningTrackId?, riwayah: Riwayah): List<OwnRecitation> {
    val kept = vm.ownContent.items.collectAsState().value
    return produceState(emptyList(), track, riwayah, kept) { value = if (track == null) emptyList() else vm.ownContent.timesOf(track).filter { it.riwayah == riwayah } }.value
}

/** [published] is whether the publisher timed these verses. [foreign] is a narration the app has no text of: it can be heard, and no verse is written over it. */
@Composable
internal fun RecordingUses(files: List<OwnRecitation>, published: Boolean, foreign: Boolean, use: String, onUse: (String) -> Unit) = RowGroup(Modifier.overMargin()) {
    if (published) UseRow(say(R.string.times_of_publisher), say(R.string.times_of_publisher_about), use == RecordingUse.PUBLISHED, "use-published") { onUse(RecordingUse.PUBLISHED) }
    files.forEach { item -> UseRow(item.title, say(R.string.times_file_about, item.verseSpan()), use == RecordingUse.file(item.id), "use-file-${item.id}", !foreign) { onUse(RecordingUse.file(item.id)) } }
    UseRow(say(if (published || files.isNotEmpty()) R.string.time_verses_anew else R.string.time_verses_first), say(if (foreign) R.string.narration_without_text else R.string.time_verses_first_about), use == RecordingUse.TIME, "use-time", !foreign) { onUse(RecordingUse.TIME) }
    UseRow(say(R.string.sound_and_picture_only), say(R.string.sound_and_picture_only_about), use == RecordingUse.SOUND, "use-sound") { onUse(RecordingUse.SOUND) }
}

internal fun OwnRecitation.verseSpan(): String = "${MushafStructure.surahName(surahId)} ${numeral(firstAyah)}–${numeral(lastAyah)}"

@Composable
private fun UseRow(title: String, note: String, selected: Boolean, tag: String, enabled: Boolean = true, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().partedInGroup().selectable(selected, enabled, Role.RadioButton, onClick = onClick).testTag(tag).heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RadioButton(selected, null, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) Ink else Muted)
            Text(note, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }

/** Whoever chose a recording without times in the open video says here what they want of it. */
@Composable
internal fun RecordingUseSheet(vm: RuttilatViewModel, project: StudioProject, chosen: UntimedRecording, onDismiss: () -> Unit) {
    val files = rememberTimesOf(vm, chosen.track.id, project.riwayah)
    var use by rememberSaveable { mutableStateOf(if (chosen.foreign) RecordingUse.SOUND else RecordingUse.TIME) }
    var known by rememberSaveable { mutableStateOf(chosen.narration == project.riwayah) }
    val writes = use != RecordingUse.SOUND
    val busy = vm.bringingSound
    RuttilatSheet({ vm.stopChangingReader(); onDismiss() }, title = say(R.string.what_from_recording), scrolls = true) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(listOf(chosen.track.surahTitle, chosen.track.voice).distinct().joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = Muted)
            RecordingUses(files, false, chosen.foreign, use) { use = it }
            if (writes && chosen.narration == null && RecordingUse.fileOf(use) == null) NarrationToggle(project.riwayah, known) { known = it }
            if (busy != null) WorkingLine(if (busy > 0) say(R.string.bringing_sound_percent, numeral(busy)) else say(R.string.bringing_sound), Modifier.overMargin(), busy.takeIf { it > 0 }?.div(100f))
            Button({
                val file = RecordingUse.fileOf(use)?.let { id -> files.firstOrNull { it.id == id } }
                when {
                    file != null -> { onDismiss(); vm.selectStudioReciter(null, StudioReciter(OwnContent.SOURCE, file.editionId, file.reader)) }
                    writes -> { onDismiss(); vm.timeVerses(chosen.track, project.surahId, project.startAyah..project.endAyah, project.riwayah, project) }
                    else -> vm.useSoundAlone(chosen.track, onDismiss)
                }
            }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("use-recording"), enabled = busy == null && (!writes || known || RecordingUse.fileOf(use) != null)) { Text(say(if (use == RecordingUse.TIME) R.string.start_verse_timing else R.string.use_recording)) }
        }
    }
}

/** The text of one narration is never put on the sound of another, so where the publisher does not say which it is, the person does. */
@Composable
internal fun NarrationToggle(riwayah: Riwayah, known: Boolean, onKnown: (Boolean) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    EditorToggle(say(R.string.recording_is_in, riwayah.label), known, onKnown, tag = "narration-is-this")
    Text(say(R.string.narration_not_said), style = MaterialTheme.typography.bodySmall, color = Muted)
}
