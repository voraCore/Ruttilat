package com.ruttilat.studio.ui.more

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.DefaultSetting
import com.ruttilat.studio.data.QuranFonts
import com.ruttilat.studio.data.StudioDefaults
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RowGroup
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ValueRow
import com.ruttilat.studio.design.partedInGroup
import com.ruttilat.studio.studio.ExportQuality
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.studio.LanguageTranslationPicker
import com.ruttilat.studio.ui.studio.SettledSlider
import com.ruttilat.studio.ui.studio.StudioProjectReciterButton
import com.ruttilat.studio.ui.studio.frameLineOptions

/** What a new project starts with. Every override can be canceled on its own; existing projects are never rewritten. */
@Composable
fun DefaultSettingsScreen(vm: RuttilatViewModel, riwayah: Riwayah, onBack: () -> Unit) {
    val settings = vm.defaultSettings
    val values = settings.effective()
    var choosingTranslation by rememberSaveable { mutableStateOf(false) }
    var choosingFont by rememberSaveable { mutableStateOf(false) }
    var reset by rememberSaveable { mutableStateOf(false) }
    fun change(setting: DefaultSetting, update: (StudioDefaults) -> StudioDefaults) { vm.setDefaultSettings(settings.withOverride(setting, update)) }

    @Composable fun Undo(setting: DefaultSetting) {
        AnimatedVisibility(settings.isActive(setting)) {
            IconButton({ vm.setDefaultSettings(settings.cancelOverride(setting)) }, Modifier.size(48.dp).testTag("cancel-default-${setting.storageKey}")) {
                Icon(Icons.Outlined.RestartAlt, say(R.string.back_original, setting.label), Modifier.size(22.dp), tint = Accent)
            }
        }
    }
    @Composable fun Setting(setting: DefaultSetting, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
        Column(Modifier.fillMaxWidth().partedInGroup().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(setting.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Undo(setting)
            }
            content()
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
    @Composable fun Toggle(setting: DefaultSetting, value: Boolean, tag: String, note: String? = null, title: String = setting.label, update: (StudioDefaults, Boolean) -> StudioDefaults) {
        Row(Modifier.fillMaxWidth().partedInGroup().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).toggleable(value, role = Role.Switch) { on -> change(setting) { update(it, on) } }.testTag(tag)
                .heightIn(min = 60.dp).padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Muted)
                }
                Switch(value, null)
            }
            Undo(setting)
        }
    }
    @Composable fun Number(setting: DefaultSetting, value: Int, range: IntRange, unit: String, tag: String, note: String? = null, update: (StudioDefaults, Int) -> StudioDefaults) {
        Row(Modifier.fillMaxWidth().partedInGroup().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                SettledSlider(setting.label, value.toFloat(), range.first.toFloat()..range.last.toFloat(), unit, tag, 1f) { chosen -> change(setting) { update(it, chosen.toInt()) } }
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            Undo(setting)
        }
    }
    @Composable fun <T> Choice(setting: DefaultSetting, options: List<Pair<T, String>>, selected: T, tag: String, note: String? = null, update: (StudioDefaults, T) -> StudioDefaults) =
        ValueRow(setting.label, options, selected, tag, note = note, extra = { Undo(setting) }) { value -> change(setting) { update(it, value) } }
    @Composable fun Door(setting: DefaultSetting, value: String, tag: String, onOpen: () -> Unit) = ValueRow(setting.label, value, tag, extra = { Undo(setting) }, onClick = onOpen)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testTag("default-settings-screen")) {
        RuttilatTopBar(say(R.string.settings_new_projects), onBack = onBack)
        LazyColumn(Modifier.weight(1f).imePadding().testTag("default-settings-list"), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Text(say(R.string.every_new_project_starts_with_these), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = Muted) }
            item { Section(say(R.string.recitation)) {
                val own = values.riwayah == riwayah
                StudioProjectReciterButton(vm, values.reciterId.takeIf { own }, values.studioReciter.takeIf { own }, title = DefaultSetting.RECITER.label, riwayah = riwayah, note = when {
                    values.reciterId == null && values.studioReciter == null -> say(R.string.choose_reciter_when_create_each_project)
                    !own -> say(R.string.saved_reciter_riwayah_projects_now_start, values.riwayah.label, riwayah.label)
                    else -> say(R.string.timing_checked_chosen_verses_when_project)
                }, extra = { Undo(DefaultSetting.RECITER) }) { id, edition -> change(DefaultSetting.RECITER) { it.copy(reciterId = id, studioReciter = edition, riwayah = riwayah) } }
                Toggle(DefaultSetting.BASMALAH, values.includeBasmalah, "default-basmalah", say(R.string.frame_own_when_start_from_first)) { s, on -> s.copy(includeBasmalah = on) }
                Number(DefaultSetting.LEAD_IN, (values.leadInMs / 1000).toInt(), 0..10, say(R.string.seconds_short), "default-lead-in") { s, n -> s.copy(leadInMs = n * 1000L) }
                Number(DefaultSetting.TAIL_OUT, (values.tailOutMs / 1000).toInt(), 0..10, say(R.string.seconds_short), "default-tail-out") { s, n -> s.copy(tailOutMs = n * 1000L) }
            } }
            item { Section(say(R.string.text)) {
                Door(DefaultSetting.FONT, QuranFonts.options.firstOrNull { it.id == values.fontId }?.label ?: say(R.string.choose_font), "default-font") { choosingFont = true }
                Number(DefaultSetting.FONT_SIZE, values.fontSize.toInt(), 12..120, "", "default-font-size") { s, n -> s.copy(fontSize = n.toFloat()) }
                Choice(DefaultSetting.VERSE_NUMBER, listOf("auto" to say(R.string.automatic), "ornament" to say(R.string.ornate), "plain" to say(R.string.plain), "parentheses" to say(R.string.brackets), "none" to say(R.string.no_number)),
                    values.verseNumberStyle, "default-verse-number") { s, style -> s.copy(verseNumberStyle = style) }
                Toggle(DefaultSetting.WORD_LIMIT, values.wordLimitEnabled, "default-word-limit", say(R.string.long_verse_note)) { s, on -> s.copy(wordLimitEnabled = on) }
                AnimatedVisibility(values.wordLimitEnabled) {
                    Number(DefaultSetting.MAX_WORDS, values.maxWordsPerFrame, 1..30.coerceAtLeast(values.maxWordsPerFrame), "", "default-max-words") { s, n -> s.copy(maxWordsPerFrame = n) }
                }
                Choice(DefaultSetting.MAX_LINES, frameLineOptions, values.maxLines, "default-max-lines", say(R.string.default_lines_note)) { s, lines -> s.copy(maxLines = lines) }
            } }
            item { Section(say(R.string.translation)) {
                Toggle(DefaultSetting.TRANSLATION_ENABLED, values.translationEnabled, "default-translation-enabled") { s, on -> s.copy(translationEnabled = on) }
                Choice(DefaultSetting.TRANSLATION_MODE, listOf("ayah" to say(R.string.verse_translation), "words" to say(R.string.meanings_words_shown)), values.translationMode, "default-translation-mode",
                    say(R.string.word_meanings_come_from_source_english).takeIf { values.translationMode == "words" }) { s, mode -> s.copy(translationMode = mode) }
                AnimatedVisibility(values.translationMode == "ayah") {
                    Door(DefaultSetting.TRANSLATION_RESOURCE, vm.translationResources.firstOrNull { it.id == values.translationResourceId }?.name ?: say(R.string.choose_language_translation), "default-translation") {
                        choosingTranslation = true
                        if (vm.translationResources.isEmpty()) vm.loadTranslationResources()
                    }
                }
            } }
            item { Section(say(R.string.preview_export)) {
                fun resolutions(offered: List<Int>, chosen: Int) = (if (chosen in offered) offered else offered + chosen).map { it to ExportQuality.resolutionLabel(it) }
                Choice(DefaultSetting.PREVIEW_RESOLUTION, resolutions(listOf(360, 720, 1080), values.previewResolution), values.previewResolution, "default-preview-resolution") { s, size -> s.copy(previewResolution = size) }
                Choice(DefaultSetting.EXPORT_RESOLUTION, resolutions(ExportQuality.offered, values.exportResolution), values.exportResolution, "default-export-resolution") { s, size -> s.copy(exportResolution = size) }
                Choice(DefaultSetting.EXPORT_FRAME_RATE, ExportQuality.frameRates.map { it to say(R.string.frames_per_second_more, numeral(it)) }, values.exportFrameRate, "default-export-frame-rate",
                    say(R.string.higher_quality_needs_device_supports_expected)) { s, rate -> s.copy(exportFrameRate = rate) }
            } }
            item {
                TextButton({ reset = true }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 48.dp).testTag("reset-default-settings")) {
                    Icon(Icons.Outlined.RestartAlt, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text(say(R.string.return_every_value_original))
                }
            }
        }
    }
    if (choosingTranslation) LanguageTranslationPicker(vm.translationResources, values.translationResourceId, vm.translationsLoading, vm.translationError, vm::loadTranslationResources,
        onSelect = { resource ->
            vm.setDefaultSettings(settings.withOverride(DefaultSetting.TRANSLATION_RESOURCE) { it.copy(translationResourceId = resource) }
                .withOverride(DefaultSetting.TRANSLATION_ENABLED) { it.copy(translationEnabled = true) })
            choosingTranslation = false
        }, onDismiss = { choosingTranslation = false })
    if (choosingFont) RuttilatSheet({ choosingFont = false }, title = say(R.string.font_verses)) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(QuranFonts.options, key = { it.id }) { option ->
                val unavailable = QuranFonts.unavailableReason(option.id)
                RuttilatRow(option.label, Modifier.testTag("default-font-${option.id}"), unavailable, enabled = unavailable == null,
                    trailing = if (option.id == values.fontId) { { Icon(Icons.Outlined.Check, say(R.string.selected), tint = Accent) } } else null) {
                    change(DefaultSetting.FONT) { it.copy(fontId = option.id) }
                    choosingFont = false
                }
            }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text(say(R.string.reset_settings)) },
        text = { Text(say(R.string.all_choices_new_projects_cleared_saved)) },
        confirmButton = { TextButton(onClick = { vm.setDefaultSettings(StudioDefaults()); reset = false }) { Text(say(R.string.reset)) } },
        dismissButton = { TextButton(onClick = { reset = false }) { Text(say(R.string.cancel)) } })
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) = Column {
    GroupLabel(title)
    RowGroup(content = content)
}
