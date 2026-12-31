package com.ruttilat.studio.ui.files

import com.ruttilat.studio.data.spokenKind
import com.ruttilat.studio.data.spokenName
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.QuranChapterReciter
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.foundIn
import com.ruttilat.studio.data.presentation
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.ForwardMark
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.IconSeat
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.ayahsLabel
import com.ruttilat.studio.design.shortWindow
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.more.DownloadProgressDetails
import com.ruttilat.studio.ui.studio.LanguageTranslationPicker
import com.ruttilat.studio.ui.studio.SurahChooser
import com.ruttilat.studio.ui.studio.translationLanguageName

/** One surah for the studio, in the parts the person asks for. Nothing is downloaded by opening the page. */
@Composable
internal fun NewDownloadPage(vm: RuttilatViewModel, repo: QuranRepository, onBack: () -> Unit) {
    var surahId by rememberSaveable { mutableIntStateOf(1) }
    var reciterId by rememberSaveable { mutableStateOf<Int?>(null) }
    var translationId by rememberSaveable { mutableStateOf<Int?>(null) }
    var includeText by rememberSaveable { mutableStateOf(true) }
    var includeTiming by rememberSaveable { mutableStateOf(true) }
    var includeAudio by rememberSaveable { mutableStateOf(true) }
    var includeTranslation by rememberSaveable { mutableStateOf(false) }
    var includeBasmalah by rememberSaveable { mutableStateOf(true) }
    var choosing by rememberSaveable { mutableStateOf("") }
    val surah = repo.surahs.first { it.id == surahId }
    val editable = !vm.offlineBusy && !vm.offlineDeleting
    val needsReciter = includeTiming || includeAudio
    val offersBasmalah = surahId !in setOf(1, 9)
    fun reciters() { if (vm.studioReciters.isEmpty()) vm.loadReciters(); choosing = "reciter" }
    fun translations() { if (vm.translationResources.isEmpty()) vm.loadTranslationResources(); choosing = "translation" }
    // The reason stands where the button would fail, instead of appearing after a touch.
    val missing = when {
        !includeText && !includeTiming && !includeAudio && !includeTranslation -> say(R.string.choose_at_least_one_part)
        !vm.online -> say(R.string.internet_connection_needed)
        else -> null
    }
    // A choice still open is the button's own next step.
    val next: Pair<String, () -> Unit>? = when {
        missing != null -> null
        needsReciter && reciterId == null -> say(R.string.choose_reciter) to ::reciters
        includeTranslation && translationId == null -> say(R.string.choose_translation) to ::translations
        else -> null
    }
    Column(Modifier.widthIn(max = 900.dp).fillMaxSize()) {
        RuttilatTopBar(say(R.string.download_surah_studio), onBack)
        val form: @Composable (Modifier) -> Unit = { shape ->
            LazyColumn(shape.imePadding().testTag("offline-download-form"), contentPadding = PaddingValues(bottom = 24.dp)) {
                item("surah") {
                    RowGroup {
                        RuttilatRow(say(R.string.surah_named, surah.name), Modifier.testTag("offline-surah"), ayahsLabel(surah.ayahCount), leading = { KhatimBadge(numeral(surah.id)) }, trailing = { ForwardMark() }, enabled = editable, onClickLabel = say(R.string.choose_surah)) { choosing = "surah" }
                    }
                }
                item("parts") {
                    GroupLabel(say(R.string.what_save))
                    RowGroup {
                        ToggleRow(say(R.string.text_surah), includeText, { includeText = it }, Modifier.testTag("offline-text"), icon = Icons.AutoMirrored.Outlined.MenuBook, enabled = editable)
                        ToggleRow(say(R.string.sound_recitation), includeAudio, { includeAudio = it }, Modifier.testTag("offline-audio"), icon = Icons.Outlined.GraphicEq, enabled = editable)
                        ToggleRow(say(R.string.timing_recitation), includeTiming, { includeTiming = it }, Modifier.testTag("offline-timing"), say(R.string.needed_follow_words_without_connection), Icons.Outlined.Subtitles, editable)
                        ToggleRow(say(R.string.translation_verses), includeTranslation, { includeTranslation = it; if (it && vm.translationResources.isEmpty()) vm.loadTranslationResources() }, Modifier.testTag("offline-translation"), icon = Icons.Outlined.Translate, enabled = editable)
                        if (offersBasmalah) ToggleRow(say(R.string.with_al_fatihah_basmalah), includeBasmalah, { includeBasmalah = it }, Modifier.testTag("offline-basmalah"), say(R.string.al_fatihah_saved_as_own_package), Icons.Outlined.Tune, editable)
                    }
                }
                if (needsReciter || includeTranslation) item("choices") {
                    GroupLabel(say(R.string.source))
                    RowGroup {
                        if (needsReciter) {
                            val reciter = vm.studioReciters.firstOrNull { it.id == reciterId }?.presentation()
                            RuttilatRow(reciter?.name?.let(::spokenName) ?: say(R.string.choose_reciter), Modifier.testTag("offline-reciter"), reciter?.detail?.let(::spokenKind), leading = { IconSeat(Icons.Outlined.RecordVoiceOver) }, trailing = { ForwardMark() }, enabled = editable, onClick = ::reciters)
                        }
                        if (includeTranslation) {
                            val resource = vm.translationResources.firstOrNull { it.id == translationId }
                            RuttilatRow(resource?.name ?: say(R.string.choose_translation), Modifier.testTag("offline-translation-resource"), resource?.language?.let(::translationLanguageName), leading = { IconSeat(Icons.Outlined.Translate) }, trailing = { ForwardMark() }, enabled = editable, onClick = ::translations)
                        }
                    }
                }
            }
        }
        val start: @Composable () -> Unit = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 4.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.offlineBusy) {
                        Text(vm.offlineStatus ?: say(R.string.downloading), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
                        vm.offlineTransfer?.let { meter -> val transfer by meter.progress.collectAsState(); DownloadProgressDetails(transfer, vm.offlineProgress, vm.offlineSingleBody) }
                        OutlinedButton(vm::cancelOfflineDownload, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cancel-offline-download")) { Text(say(R.string.cancel_download)) }
                    } else {
                        (vm.offlineError ?: vm.offlineStatus ?: missing)?.let {
                            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = if (vm.offlineError != null) MaterialTheme.colorScheme.error else Muted)
                        }
                        if (next != null) Button(next.second, Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("offline-next-choice"), !vm.offlineDeleting) { Text(next.first) }
                        else Button({ vm.downloadOffline(surahId, reciterId ?: 0, includeText, includeTiming, includeAudio, translationId.takeIf { includeTranslation }, includeBasmalah && offersBasmalah) },
                            Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("start-offline-download"), enabled = missing == null && !vm.offlineDeleting) { Icon(Icons.Outlined.FileDownload, null, Modifier.size(20.dp)); Text(say(R.string.download), Modifier.padding(start = 8.dp)) }
                        if (vm.offlineProgress == 1f && vm.offlineError == null) OutlinedButton(onBack, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("show-offline-downloads")) { Text(say(R.string.show_downloaded_files)) }
                    }
                }
            }
        }
        if (shortWindow()) Row(Modifier.weight(1f)) {
            form(Modifier.weight(1.4f).fillMaxHeight())
            Box(Modifier.weight(1f).padding(top = 6.dp, end = 16.dp).clip(MaterialTheme.shapes.medium)) { start() }
        } else {
            form(Modifier.weight(1f))
            start()
        }
    }
    when (choosing) {
        "surah" -> SurahChooser(repo.surahs, onDismiss = { choosing = "" }, onSelect = { surahId = it.id; choosing = "" })
        "reciter" -> PublishedReciterSheet(vm, reciterId, onDismiss = { choosing = "" }) { reciterId = it.id; choosing = "" }
        "translation" -> LanguageTranslationPicker(vm.translationResources, translationId, vm.translationsLoading, vm.translationError.takeIf { vm.translationResources.isEmpty() }, vm::loadTranslationResources,
            onSelect = { translationId = it; choosing = "" }, onDismiss = { choosing = "" })
    }
}

/** Reciters whose surahs Quran.com publishes with their clocks: the only ones a studio pack can be made of. */
@Composable
private fun PublishedReciterSheet(vm: RuttilatViewModel, selected: Int?, onDismiss: () -> Unit, onSelect: (QuranChapterReciter) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(vm.studioReciters, query) { vm.studioReciters.filter { source -> source.presentation().let { foundIn("${it.searchText} ${it.detail.orEmpty()}", query) } } }
    RuttilatSheet(onDismiss, title = say(R.string.reciter)) {
        Column(Modifier.imePadding()) {
            SearchField(query, { query = it }, say(R.string.search_by_reciters_name), Modifier.padding(horizontal = 16.dp).testTag("offline-picker-search"))
            when {
                vm.recitersLoading -> WorkingLine(say(R.string.loading_reciters_list), Modifier.padding(bottom = 16.dp))
                vm.studioReciters.isEmpty() -> StateNotice(vm.recitersError ?: say(R.string.list_reciters_not_available), action = say(R.string.try_again), onAction = vm::loadReciters)
                matches.isEmpty() -> StateNotice(say(R.string.no_matching_reciter))
            }
            LazyColumn(Modifier.heightIn(max = 520.dp).testTag("offline-picker-list"), contentPadding = PaddingValues(bottom = 16.dp)) {
                items(matches, key = { it.id }) { source ->
                    val shown = source.presentation()
                    Row(Modifier.fillMaxWidth().selectable(selected == source.id, enabled = !source.repeatsWords, role = Role.RadioButton) { onSelect(source) }.heightIn(min = 64.dp).testTag("offline-option-${source.id}").padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RadioButton(selected == source.id, null, enabled = !source.repeatsWords)
                        Column(Modifier.weight(1f)) {
                            Text(spokenName(shown.name), style = MaterialTheme.typography.titleMedium, color = if (source.repeatsWords) Muted else MaterialTheme.colorScheme.onSurface)
                            Text(if (source.repeatsWords) say(R.string.repeats_passages_so_words_cannot_followed) else shown.detail?.let(::spokenKind).orEmpty(), style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                    }
                }
            }
        }
    }
}
