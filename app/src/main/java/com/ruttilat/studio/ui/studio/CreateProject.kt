package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ValueRow
import com.ruttilat.studio.design.overMargin
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.FrameShape
import com.ruttilat.studio.data.wearing
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.Surah
import com.ruttilat.studio.data.TextEffects
import com.ruttilat.studio.data.StudioCheck
import com.ruttilat.studio.data.missingStudioTiming
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.requiredStudioRanges
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.told
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningTrackId
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.ui.listening.timecode
import com.ruttilat.studio.design.ayahsLabel
import com.ruttilat.studio.ui.RuttilatViewModel
import kotlinx.coroutines.CancellationException

@Composable
internal fun CreateProjectSheet(vm: RuttilatViewModel, repo: QuranRepository, onDismiss: () -> Unit, onCreate: (StudioProject) -> Unit, initialRiwayah: Riwayah, initialSurahId: Int, initialAyah: Int, finalAyah: Int, recording: ListeningTrack? = null, onTime: (UntimedRecording, StudioProject) -> Unit = { _, _ -> }) {
    var surahId by rememberSaveable { mutableIntStateOf(initialSurahId) }
    var title by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf(initialAyah.toString()) }
    var end by rememberSaveable { mutableStateOf(finalAyah.toString()) }
    var shape by rememberSaveable { mutableStateOf(FrameShape.PORTRAIT) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var lookId by rememberSaveable { mutableStateOf("") }
    val look = vm.ownLooks.firstOrNull { it.id == lookId }
    var riwayah by rememberSaveable { mutableStateOf(initialRiwayah) }
    val defaults = vm.defaultSettings.effective().forRiwayah(riwayah)
    val narrated = remember(repo, riwayah) { repo.of(riwayah) }
    var includeBasmalah by rememberSaveable { mutableStateOf(defaults.includeBasmalah) }
    var reciterId by rememberSaveable { mutableStateOf(defaults.reciterId) }
    var edition by rememberSaveable { mutableStateOf(defaults.studioReciter) }
    val surah = narrated.surahs.first { it.id == surahId }
    var untimed by rememberSaveable(stateSaver = UntimedRecording.Saver) { mutableStateOf(null) }
    /** What is made of the recording. A new one begins with its own times, and one without times with timing it. */
    var use by rememberSaveable(untimed?.track?.id?.toString(), reciterId, edition?.let { "${it.sourceId}:${it.editionId}" }) { mutableStateOf(if (untimed == null) RecordingUse.PUBLISHED else if (untimed?.foreign == true) RecordingUse.SOUND else RecordingUse.TIME) }
    val heard = untimed?.track?.id ?: edition?.let { ListeningTrackId(it.sourceId, it.editionId, surahId.toString()) } ?: reciterId?.let { ListeningTrackId("quran.com", it.toString(), surahId.toString()) }
    val files = rememberTimesOf(vm, heard, riwayah)
    val file = RecordingUse.fileOf(use)?.let { id -> files.firstOrNull { it.id == id } }
    val soundOnly = use == RecordingUse.SOUND
    fun goTo(surah: Int) { surahId = surah; start = "1"; end = QuranStructure.ayahCount(surah, riwayah).toString() }
    var narrationKnown by rememberSaveable(untimed?.track?.id?.toString(), riwayah) { mutableStateOf(untimed?.narration == riwayah) }
    val ranges = start.toIntOrNull()?.coerceIn(1, surah.ayahCount).let { it ?: 1 }.let { first ->
        StudioProject(title = "", surahId = surahId, startAyah = first, endAyah = end.toIntOrNull()?.coerceIn(first, surah.ayahCount) ?: surah.ayahCount,
            includeBasmalah = includeBasmalah, riwayah = riwayah).requiredStudioRanges()
    }
    var verifyAgain by remember { mutableIntStateOf(0) }
    // A recording that was opened from the player is asked for its times once. Until the answer comes it is held as one without them.
    var opened by rememberSaveable { mutableStateOf(recording == null) }
    var openIssue by remember { mutableStateOf<String?>(null) }
    if (!opened && recording != null) LaunchedEffect(verifyAgain) {
        openIssue = null
        try {
            narrationOf(recording).first?.let { riwayah = it }
            val chapter = recording.surahOf() ?: surahId
            goTo(chapter)
            when (val offer = vm.offerOf(recording, mapOf(chapter to 1..QuranStructure.ayahCount(chapter, riwayah)), riwayah)) {
                is RecordingOffer.Timed -> { reciterId = offer.id; edition = offer.edition; untimed = null }
                is RecordingOffer.Untimed -> { reciterId = null; edition = null; untimed = offer.recording }
            }
            opened = true
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { openIssue = error.told() ?: say(R.string.timing_edition_could_not_checked_try) }
    }
    var checking by remember(edition, reciterId, ranges, verifyAgain) { mutableStateOf(edition != null || reciterId != null) }
    var editionError by remember(edition, reciterId, ranges, verifyAgain) { mutableStateOf<String?>(null) }
    var length by remember(edition, reciterId, ranges, verifyAgain) { mutableStateOf<StudioCheck?>(null) }
    LaunchedEffect(edition, reciterId, ranges, verifyAgain, vm.studioCatalogWindow, untimed) {
        editionError = null
        checking = false
        if (untimed != null) length = null
        if (untimed != null || edition == null && reciterId == null) return@LaunchedEffect
        checking = true
        try {
            length = vm.studioCheck(reciterId, edition, ranges, riwayah)
            if (length == null) editionError = missingStudioTiming
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: Exception) {
            editionError = failure.told() ?: say(R.string.reciters_timing_could_not_checked_range)
        } finally { checking = false }
    }
    var asked by remember { mutableIntStateOf(0) }
    val first = start.toIntOrNull()
    val last = end.toIntOrNull()
    // Said as soon as it is wrong, beside the button it stops, so it is seen however short the window is.
    val rangeError = when {
        first == null || last == null -> say(R.string.write_first_last_verse)
        first !in 1..surah.ayahCount || last !in 1..surah.ayahCount -> say(R.string.surah_has_verses, surah.name, ayahsLabel(surah.ayahCount))
        last < first -> say(R.string.last_verse_comes_before_first)
        else -> null
    }
    val ready = untimed != null || reciterId != null || edition != null
    val writes = !soundOnly
    fun digits(value: String) = value.mapNotNull { it.digitToIntOrNull()?.digitToChar() }.joinToString("").take(3)
    RuttilatSheet(onDismiss, title = say(R.string.new_video), stays = true) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).imePadding().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            RowGroup(Modifier.overMargin()) {
                ValueRow(say(R.string.repeat_surah), surah.name, "create-surah", note = ayahsLabel(surah.ayahCount), icon = Icons.AutoMirrored.Outlined.MenuBook) { choosing = true }
                ValueRow(say(R.string.narration), Riwayah.entries.map { it to it.label }, riwayah, "create-riwayah", icon = Icons.Outlined.AutoStories, name = { it.storageValue }) { chosen ->
                    if (chosen != riwayah) {
                        val whole = start == "1" && end == surah.ayahCount.toString()
                        riwayah = chosen
                        if (whole) end = QuranStructure.ayahCount(surahId, chosen).toString()
                        // The sound of one narration is not under the text of another, so the reciter is the usual one of this narration, or is chosen again.
                        if (untimed == null) vm.defaultSettings.effective().forRiwayah(chosen).let { reciterId = it.reciterId; edition = it.studioReciter }
                        else if (untimed?.narration != null && untimed?.narration != chosen) untimed = null
                    }
                }
                StudioProjectReciterButton(vm, reciterId, edition, ranges, riwayah = riwayah, asked = asked, untimed = untimed, surah = surahId, onUntimed = { reciterId = null; edition = null; untimed = it }, onSurah = { goTo(it) }) { id, source ->
                    untimed = null
                    reciterId = id
                    edition = source
                }
            }
            if (ready && opened) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(say(R.string.what_from_recording), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                RecordingUses(files, untimed == null, untimed?.foreign == true, use) { use = it }
            }
            if (writes && file == null && untimed != null && untimed?.narration == null) NarrationToggle(riwayah, narrationKnown) { narrationKnown = it }
            if (writes && file == null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((label, value, set) in listOf(Triple(say(R.string.from_verse), start) { it: String -> start = it }, Triple(say(R.string.to_verse), end) { it: String -> end = it })) OutlinedTextField(value.numerals(), { set(digits(it)) },
                    Modifier.weight(1f), label = { Text(label) }, singleLine = true, isError = rangeError != null, shape = MaterialTheme.shapes.small, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            if (vm.ownLooks.isNotEmpty()) {
                Text(say(R.string.own_look), style = MaterialTheme.typography.titleSmall)
                OptionBar(listOf("" to say(R.string.usual_look)) + vm.ownLooks.map { it.id to it.title }, lookId, "create-look") { id -> lookId = id; vm.ownLooks.firstOrNull { it.id == id }?.let { shape = it.shape } }
            }
            Text(say(R.string.video_shape), style = MaterialTheme.typography.titleSmall)
            ShapeTrack(shape, "shape") { shape = it }
            AnimatedVisibility(writes && file == null && start.toIntOrNull() == 1 && riwayah.basmalahApart(surahId)) {
                EditorToggle(say(R.string.add_basmalah_at_start_surah), includeBasmalah, { includeBasmalah = it }, tag = "create-basmalah")
            }
            OutlinedTextField(title, { title = it.take(80) }, Modifier.fillMaxWidth(), label = { Text(say(R.string.project_name_optional)) }, singleLine = true, shape = MaterialTheme.shapes.small)
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (checking || !opened && openIssue == null) WorkingLine(say(R.string.checking_reciters_timing_chosen_verses))
            length?.takeIf { !checking && rangeError == null && use == RecordingUse.PUBLISHED }?.let { known ->
                // The film is the recitation and the pauses the reader set around it.
                val text = known.lengthMs?.let { say(R.string.expected_length, timecode(it + defaults.leadInMs + defaults.tailOutMs).numerals()) } ?: say(R.string.length_not_published)
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("create-length"), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Timer, null, Modifier.size(20.dp), tint = Muted)
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = if (known.lengthMs == null) Muted else MaterialTheme.colorScheme.onSurface)
                }
            }
            (openIssue ?: rangeError.takeIf { writes && file == null } ?: editionError.takeIf { use == RecordingUse.PUBLISHED })?.let { reason ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(reason, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (rangeError == null || openIssue != null) TextButton({ verifyAgain++ }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.check_again_studio)) }
                }
            }
            Button({
                if (!ready) asked++
                else if (first != null && last != null || !writes || file != null) {
                    val project = defaults.applyTo(StudioProject(title = title.trim().ifBlank { say(R.string.scene, surah.name) }, surahId = surah.id, startAyah = first?.coerceIn(1, surah.ayahCount) ?: 1, endAyah = (last ?: surah.ayahCount).coerceIn(first?.coerceIn(1, surah.ayahCount) ?: 1, surah.ayahCount), shape = shape, riwayah = riwayah, textEffects = TextEffects.fading))
                    .copy(reciterId = reciterId ?: 7, studioReciter = edition, includeBasmalah = includeBasmalah).let { made -> if (look == null) made else made.wearing(look).copy(shape = shape) }
                    val track = untimed?.track ?: heard?.let { ListeningTrack(it, MushafStructure.arabicSurahName(surahId), edition?.name ?: vm.studioReciters.firstOrNull { one -> one.id == reciterId }?.name.orEmpty().ifBlank { say(R.string.reciter) }, null, "") }
                    when {
                        file != null -> vm.createProject(file, project.copy(title = title.trim().ifBlank { file.title }.take(80)))
                        soundOnly && track != null -> vm.createSoundProject(track, project)
                        use == RecordingUse.TIME && track != null -> onTime(UntimedRecording(track, riwayah), project)
                        else -> onCreate(project)
                    }
                }
            }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("open-studio"), enabled = opened && !vm.projectOpening && (!ready && (rangeError == null || !writes) || file != null || soundOnly || rangeError == null && (use == RecordingUse.TIME && (untimed == null || narrationKnown) || use == RecordingUse.PUBLISHED && editionError == null && !checking))) { Text(if (ready && use == RecordingUse.TIME) say(R.string.start_verse_timing) else if (ready) say(R.string.open_studio) else say(R.string.choose_reciter)) }
        }
    }
    if (choosing) SurahChooser(narrated.surahs, onDismiss = { choosing = false }) {
        // A recording of one surah does not hold another. One from an archive may hold any.
        if (untimed?.track?.id?.chapterId?.chapterOrdinal()?.let { own -> own != it.id } == true) untimed = null
        goTo(it.id)
        choosing = false
    }
}

/** The four frames of a film, each drawn as it is, on one track. */
@Composable
internal fun ShapeTrack(selected: FrameShape, tag: String, onSelect: (FrameShape) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val usual = MaterialTheme.typography.labelMedium
    val names = FrameShape.entries.map { it.label }
    BoxWithConstraints(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
        // The longest word of the four decides the size of them all.
        val longest = remember(names, usual, LocalDensity.current) { names.flatMap { it.split(' ') }.maxOf { measurer.measure(it, usual).size.width } }
        val room = with(LocalDensity.current) { (maxWidth - 6.dp).toPx() / names.size - 8.dp.toPx() }
        val style = if (longest <= room) usual else usual.copy(fontSize = usual.fontSize * (room / longest * .98f))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max).clip(MaterialTheme.shapes.small).background(scheme.surfaceContainerHigh).padding(3.dp).selectableGroup()) {
            FrameShape.entries.forEach { one ->
                val active = one == selected
                val fill by animateColorAsState(if (active) scheme.surfaceBright else Color.Transparent, label = "shape")
                val ink = if (active) Accent else Muted
                val fit = minOf(44f / one.wide, 34f / one.tall)
                Column(Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.extraSmall).background(fill).selectable(active, role = Role.RadioButton) { onSelect(one) }.testTag("$tag-${one.stored}")
                    .padding(horizontal = 4.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.height(36.dp), contentAlignment = Alignment.Center) { Box(Modifier.size((one.wide * fit).dp, (one.tall * fit).dp).border(2.dp, ink, RoundedCornerShape(3.dp))) }
                    Text(one.label, style = style, color = ink, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun SurahChooser(surahs: List<Surah>, onDismiss: () -> Unit, onSelect: (Surah) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(surahs, query) { surahs.filter { it.matchesSearch(query) } }
    RuttilatSheet(onDismiss, title = say(R.string.choose_surah), stays = true) {
        SearchField(query, { query = it }, say(R.string.surah_name_or_number), Modifier.padding(horizontal = 16.dp).testTag("choose-surah-search"))
        LazyColumn(Modifier.heightIn(max = 480.dp).imePadding()) {
            if (matches.isEmpty()) item { StateNotice(say(R.string.no_matching_surah), detail = say(R.string.try_another_name_or_number)) }
            items(matches, key = { it.id }) { surah ->
                RuttilatRow(surah.name, Modifier.testTag("choose-surah-${surah.id}"), ayahsLabel(surah.ayahCount), leading = { KhatimBadge(numeral(surah.id), size = 40.dp) }) { onSelect(surah) }
            }
        }
    }
}
