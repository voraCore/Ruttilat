package com.ruttilat.studio.ui.television

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.TelevisionCycleNameLimit
import com.ruttilat.studio.data.TelevisionQueue
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.told
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FilterWord
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.ValueRow
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.shortWindow
import com.ruttilat.studio.design.surahsLabel
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.studio.StudioProjectReciterButton
import com.ruttilat.studio.ui.studio.SurahChooser
import kotlinx.coroutines.CancellationException

private val quickRanges get() = listOf(say(R.string.whole_mushaf_range) to (1 to 114), say(R.string.al_mufassal) to (50 to 114), say(R.string.juz_amma) to (78 to 114))

/** One reader and one run of surahs: heard on the screen now, and kept for the next time. */
@Composable
internal fun TelevisionSetupScreen(vm: RuttilatViewModel, repo: QuranRepository, onStart: (TelevisionQueue, String) -> Unit, onBack: () -> Unit, onDownload: (TelevisionQueue, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val defaults = vm.defaultSettings.effective()
    var reciterId by rememberSaveable { mutableStateOf(defaults.reciterId) }
    var edition by rememberSaveable { mutableStateOf(defaults.studioReciter) }
    var first by rememberSaveable { mutableIntStateOf(1) }
    var last by rememberSaveable { mutableIntStateOf(114) }
    var reverse by rememberSaveable { mutableStateOf(false) }
    var repeat by rememberSaveable { mutableStateOf(true) }
    var choosing by rememberSaveable { mutableIntStateOf(0) }
    var asked by remember { mutableIntStateOf(0) }
    val ranges = remember(first, last) {
        buildMap {
            for (chapter in first..last) put(chapter, 1..QuranStructure.ayahCount(chapter))
            if (1 !in this && (first..last).any { it != 9 }) put(1, 1..1)
        }
    }
    val chosen = reciterId != null || edition != null
    var verifyAgain by remember { mutableIntStateOf(0) }
    var checking by remember(reciterId, edition, ranges, verifyAgain) { mutableStateOf(chosen) }
    var editionError by remember(reciterId, edition, ranges, verifyAgain) { mutableStateOf<String?>(null) }
    var recordedChapters by remember(reciterId, edition, ranges, verifyAgain) { mutableStateOf<List<Int>?>(null) }
    LaunchedEffect(reciterId, edition, first, last, vm.studioReciters, verifyAgain) {
        if (!chosen) return@LaunchedEffect
        checking = true
        editionError = null
        try {
            recordedChapters = vm.televisionRecordingChapters(reciterId, edition, first, last)
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { editionError = error.told() ?: say(R.string.recitation_range_could_not_checked) }
        finally { checking = false }
    }
    val error = editionError ?: vm.televisionDefaultsError().takeIf { recordedChapters == null }
    val library = vm.televisionLibraryState
    val ready = (edition != null || reciterId != null && !vm.recitersLoading) && !checking && !library.busy && error == null
    fun queue() = TelevisionQueue(reciterId ?: 0, first, last, reverse, repeat, studioReciter = edition, recordedChapters = recordedChapters)
    fun surah(id: Int) = repo.surahs.first { it.id == id }.name
    BackHandler(onBack = onBack)
    val short = shortWindow()
    Column(Modifier.widthIn(max = if (short) 1100.dp else 720.dp).fillMaxSize().testTag("television-setup")) {
        RuttilatTopBar(say(R.string.new_recitation_cycle), onBack = onBack)
        val choices: @Composable () -> Unit = {
            RowGroup(Modifier.padding(vertical = 8.dp)) {
                StudioProjectReciterButton(vm, reciterId, edition, ranges, title = say(R.string.television_reciter), requireTiming = false, asked = asked) { id, source -> reciterId = id; edition = source }
            }
            GroupLabel(say(R.string.surahs))
            FlowRow(Modifier.padding(horizontal = 4.dp).selectableGroup()) {
                quickRanges.forEach { (label, range) -> FilterWord(label, first == range.first && last == range.second, { first = range.first; last = range.second }) }
            }
            RowGroup(Modifier.padding(vertical = 8.dp)) {
                ValueRow(say(R.string.from_surah), "${numeral(first)} · ${surah(first)}", "television-start-chapter") { choosing = 1 }
                ValueRow(say(R.string.to_surah), "${numeral(last)} · ${surah(last)}", "television-end-chapter") { choosing = 2 }
            }
            GroupLabel(say(R.string.order))
            OptionBar(listOf("forward" to say(R.string.first_last), "reverse" to say(R.string.last_first)), if (reverse) "reverse" else "forward", "television", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { reverse = it == "reverse" }
            ToggleRow(say(R.string.repeat_cycle), repeat, { repeat = it }, Modifier.testTag("television-repeat"), subtitle = say(R.string.after_last_surah_starts_again))
            OutlinedTextField(name, { if (it.length <= TelevisionCycleNameLimit) name = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("television-cycle-name"),
                label = { Text(say(R.string.name_cycle_optional)) }, singleLine = true, shape = MaterialTheme.shapes.small)
        }
        val start: @Composable () -> Unit = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val count = last - first + 1
                    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text(if (count == 1) say(R.string.surah_named, surah(first)) else say(R.string.range_and_count, surah(if (reverse) last else first), surah(if (reverse) first else last), surahsLabel(count)),
                            Modifier.testTag("television-range-summary"), style = MaterialTheme.typography.titleSmall)
                        recordedChapters?.takeIf { it.size < count }?.let {
                            Text(say(R.string.reciter_recorded_only_these_played, numeral(it.size), numeral(count)), Modifier.testTag("television-published-coverage"), style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        (error ?: library.error)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                    AnimatedVisibility(checking || library.busy) { WorkingLine(if (checking) say(R.string.checking_which_surahs_reciter_has) else library.status ?: say(R.string.saving_cycle)) }
                    if (!chosen) Button({ asked++ }, Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text(say(R.string.choose_reciter)) }
                    else if (editionError != null) OutlinedButton({ verifyAgain++ }, Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text(say(R.string.check_again_studio)) }
                    else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button({ onStart(queue(), name) }, Modifier.weight(1f).heightIn(min = 54.dp).testTag("start-television"), ready, contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Icon(Icons.Outlined.PlayArrow, null); Text(say(R.string.play), Modifier.padding(start = 6.dp), maxLines = 1)
                        }
                        OutlinedButton({ onDownload(queue(), name) }, Modifier.weight(1f).heightIn(min = 54.dp).testTag("download-television-cycle"), ready, contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Icon(Icons.Outlined.DownloadForOffline, null, Modifier.size(20.dp)); Text(say(R.string.download), Modifier.padding(start = 6.dp), maxLines = 1)
                        }
                    }
                }
            }
        }
        if (short) Row(Modifier.weight(1f)) {
            Column(Modifier.weight(1.3f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) { choices() }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 8.dp, end = 16.dp, bottom = 16.dp)) { Box(Modifier.clip(MaterialTheme.shapes.medium)) { start() } }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) { choices() }
            start()
        }
    }
    if (choosing != 0) SurahChooser(repo.surahs, onDismiss = { choosing = 0 }, onSelect = {
        if (choosing == 1) { first = it.id; if (last < first) last = first } else { last = it.id; if (first > last) first = last }
        choosing = 0
    })
}
