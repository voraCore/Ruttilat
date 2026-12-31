package com.ruttilat.studio.ui.studio

import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.runtime.collectAsState
import com.ruttilat.studio.data.OwnContent
import com.ruttilat.studio.data.OwnSounds
import com.ruttilat.studio.data.PartPlace
import com.ruttilat.studio.data.StudioReciter
import com.ruttilat.studio.data.SurahLines
import com.ruttilat.studio.data.spokenName
import androidx.annotation.StringRes
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.ruttilat.studio.R
import com.ruttilat.studio.data.*
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.SceneParts
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OptionField
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.overMargin
import com.ruttilat.studio.design.partedInGroup
import com.ruttilat.studio.studio.EffectsMath
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.listening.ListeningTrackId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One place per intention. [perVerse] tools obey the scope switch in the inspector header. */
internal enum class EditorTool(@StringRes private val labelId: Int, val icon: ImageVector, private val propertyIds: List<Int>, val perVerse: Boolean = false) {
    LOOKS(R.string.looks, Icons.Outlined.Style, listOf(R.string.full_look)),
    TEXT(R.string.text, Icons.Outlined.TextFields, listOf(R.string.font, R.string.letters, R.string.size, R.string.colour, R.string.position, R.string.spacing, R.string.verse_sign), true),
    CLARITY(R.string.clarity, Icons.Outlined.Contrast, listOf(R.string.ready_ways, R.string.colour, R.string.outline, R.string.shadow, R.string.behind_text, R.string.background), true),
    WORDS(R.string.verses_tool, Icons.AutoMirrored.Outlined.MenuBook, listOf(R.string.surah_and_verses, R.string.division, R.string.lines_of_text, R.string.repetition), true),
    BACKGROUND(R.string.background, Icons.Outlined.Wallpaper, listOf(R.string.scenes, R.string.colour, R.string.picture_or_video, R.string.background_colours, R.string.dimming_motion, R.string.fit, R.string.clip_sound, R.string.shape)),
    MOTION(R.string.effects, Icons.Outlined.AutoAwesome, listOf(R.string.following_word, R.string.appearing, R.string.air, R.string.pinning), true),
    TRANSLATION(R.string.translation, Icons.Outlined.Translate, listOf(R.string.translator, R.string.look, R.string.position), true),
    LABELS(R.string.details, Icons.Outlined.Badge, listOf(R.string.what_shows, R.string.how_written, R.string.reciters_name, R.string.position, R.string.look, R.string.timing)),
    LAYERS(R.string.layers, Icons.Outlined.Layers, listOf(R.string.all_layers, R.string.position, R.string.layer_movement, R.string.timing)),
    SOUND(R.string.sound, Icons.Outlined.GraphicEq, listOf(R.string.reciter_and_timing, R.string.voice_treatment, R.string.other_sounds, R.string.start_end), true);

    val label: String get() = say(labelId)
    val properties: List<String> get() = propertyIds.map { say(it) }
    /** Some things are one choice for the whole scene, also inside a tool that can change a single verse. */
    fun changesVerses(property: Int): Boolean = perVerse && !(this == TRANSLATION && property == 2) && propertyIds[property] !in setOf(R.string.pinning, R.string.air, R.string.background, R.string.letters, R.string.spacing, R.string.surah_and_verses, R.string.reciter_and_timing, R.string.other_sounds, R.string.start_end)
}

@Composable
internal fun ToolContent(tool: EditorTool, property: Int, vm: RuttilatViewModel, p: StudioProject, surah: String, onPickBackground: () -> Unit, onPickMedia: () -> Unit, onRelink: () -> Unit, onTiming: (() -> Unit)?) {
    when (tool) {
        EditorTool.LOOKS -> LooksTool(vm, p, surah)
        EditorTool.TEXT -> TextTool(vm, p, property)
        EditorTool.CLARITY -> ClarityTool(vm, p, property)
        EditorTool.WORDS -> when (property) { 0 -> VerseRangeTool(vm, p); 1 -> DivisionTool(vm, p, onTiming); 2 -> LinesTool(vm); else -> RepeatsTool(vm, p) }
        EditorTool.BACKGROUND -> BackgroundTool(vm, p, property, onPickBackground)
        EditorTool.MOTION -> MotionTool(vm, p, property)
        EditorTool.TRANSLATION -> TranslationTool(vm, p, property)
        EditorTool.LABELS -> LabelsTool(vm, p, property, surah)
        EditorTool.LAYERS -> LayersTool(vm, p, property, onPickMedia, onRelink)
        EditorTool.SOUND -> SoundTool(vm, p, property)
    }
}

@Composable
private fun Hint(text: String, tag: String = "") = Text(text, if (tag.isEmpty()) Modifier else Modifier.testTag(tag), style = MaterialTheme.typography.bodySmall, color = Muted)

@Composable
private fun TextTool(vm: RuttilatViewModel, p: StudioProject, property: Int) {
    val style = vm.selectedVerseStyle
    val done = vm::commitLiveEdit
    when (property) {
        0 -> {
            if (vm.fontLoading) WorkingLine(say(R.string.preparing_font_pages))
            vm.fontError?.let { error -> Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error); TextButton(vm::reloadProjectAnnotations) { Text(say(R.string.load_font_again)) } }
            if (p.riwayah == Riwayah.WARSH) {
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primaryContainer).heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 6.dp).testTag("font-warsh"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(say(R.string.uthmanic_warsh_king_fahd_complex), style = MaterialTheme.typography.titleSmall)
                        Hint(say(R.string.text_warsh_written_font_mushaf_only))
                    }
                    Icon(Icons.Outlined.Check, say(R.string.selected_mark), Modifier.padding(start = 8.dp), tint = Accent)
                }
            } else QuranFonts.options.forEach { option ->
                val reason = QuranFonts.unavailableReason(option.id)
                val chosen = option.id == style.fontId
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(if (chosen) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(reason == null, role = Role.RadioButton) { vm.editStyle("fontId") { it.copy(fontId = option.id) } }.testTag("font-${option.id}").semantics { stateDescription = if (chosen) say(R.string.selected_mark) else "" }
                    .heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(option.label, style = MaterialTheme.typography.titleSmall, color = if (reason == null) Ink else Muted)
                        reason?.let { Hint(it) }
                    }
                    val sample = QuranFonts.resource(option.id)
                    if (reason == null) Text("ٱلرَّحۡمَٰنِ", fontFamily = remember(sample) { FontFamily(Font(sample)) }, fontSize = 20.sp, maxLines = 1)
                    if (chosen) Icon(Icons.Outlined.Check, null, Modifier.padding(start = 8.dp), tint = Accent)
                }
            }
        }
        1 -> LettersTool(vm, p)
        5 -> SpacingTool(vm, p)
        2 -> LiveSlider(say(R.string.text_size), style.fontSize, 12f..120f, "", "verse-font-size", onDone = done) { size -> vm.editStyle("fontSize", true) { it.copy(fontSize = size) } }
        3 -> {
            ColorChoice(say(R.string.text_colour), style.textColor, "text-color") { color -> vm.editStyle("textColor") { it.copy(textColor = color) } }
            if (style.fontId == "qcf-v4" && p.riwayah == Riwayah.HAFS) Hint(say(R.string.tajwid_font_keeps_colours_text_colour))
        }
        4 -> {
            Hint(say(R.string.drag_text_note))
            LiveSlider(say(R.string.horizontal), style.textX * 100, -50f..50f, say(R.string.percent_sign), "text-x", enabled = !p.textLayerLocked, onDone = done) { value -> vm.editStyle("position", true) { it.copy(textX = value / 100) } }
            LiveSlider(say(R.string.vertical), style.textY * 100, -50f..50f, say(R.string.percent_sign), "text-y", enabled = !p.textLayerLocked, onDone = done) { value -> vm.editStyle("position", true) { it.copy(textY = value / 100) } }
            LiveSlider(say(R.string.zoom), style.textScale * 100, 10f..400f, say(R.string.percent_sign), "text-scale", 5f, !p.textLayerLocked, onDone = done) { value -> vm.editStyle("position", true) { it.copy(textScale = value / 100) } }
            OutlinedButton({ vm.editStyle("position") { it.copy(textX = 0f, textY = 0f, textScale = 1f) } }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("center-text"), enabled = !p.textLayerLocked) { Text(say(R.string.back_centre)) }
            EditorToggle(say(R.string.lock_position), p.textLayerLocked, { vm.toggleSceneLayerLock("verse") }, "text-layer-locked")
        }
        else -> {
            val warsh = p.riwayah == Riwayah.WARSH
            val signs = listOf("auto" to say(R.string.number_as_in_font), "ornament" to say(R.string.ornate_circle), "plain" to say(R.string.number), "parentheses" to say(R.string.brackets), "none" to say(R.string.hide))
            // The font of Warsh closes a verse with its own ornament, so the first two are one there.
            Hint(say(R.string.verse_sign_about))
            OptionBar(if (warsh) signs.drop(1) else signs, if (warsh && style.verseNumberStyle == "auto") "ornament" else style.verseNumberStyle, "verse-number") { value -> vm.editStyle("verseNumberStyle") { it.copy(verseNumberStyle = value) } }
        }
    }
}

@Composable
private fun MotionTool(vm: RuttilatViewModel, p: StudioProject, property: Int) {
    val effects = p.verseEffects[vm.selectedEffectAyah] ?: p.textEffects
    val done = vm::commitLiveEdit
    val picture = rememberBackgroundPicture(p)
    // The effects are shown on the verse in view, so a choice is made by looking at it.
    val words = (p.frames.getOrNull(vm.previewIndex) ?: p.frames.firstOrNull())?.words?.let { all -> all.filter { it.ayahNumber == all.first().ayahNumber } } ?: sampleWords
    val stage = if (p.frames.isEmpty()) p.copy(riwayah = Riwayah.HAFS) else p
    when (property) {
        0 -> {
            EffectGrid(stage, words, wordStyleNames, effects.wordStyle, "word-style", vm.previewPlaying, picture, effects = { TextEffects(wordStyle = it, wordColor = effects.wordColor) }) { value -> vm.editEffects("wordStyle") { it.copy(wordStyle = value) } }
            Hint(wordStyleAbout(effects.wordStyle), "word-style-about")
            if (effects.wordStyle in colouredStyles) ColorChoice(say(R.string.word_colour), effects.wordColor, "word-color", wordColors) { color -> vm.editEffects("wordColor") { it.copy(wordColor = color) } }
        }
        1 -> {
            EffectGrid(stage, words, entranceNames, effects.entrance, "effect-entrance", vm.previewPlaying, picture, effects = { TextEffects(entrance = it, entranceDurationMs = TextEffects.usualLength(it).coerceAtLeast(600), fadeInMs = 300, wordColor = effects.wordColor) }) { value ->
                vm.editEffects("entrance") { it.copy(entrance = value, entranceDurationMs = if (value == it.entrance) it.entranceDurationMs else TextEffects.usualLength(value)) }
            }
            if (effects.entrance != "none") LiveSlider(say(R.string.length_motion), effects.entranceDurationMs / 1000f, .1f..3f, say(R.string.seconds_suffix), "effect-entrance-duration", .1f, onDone = done) { value -> vm.editEffects("entranceDurationMs", true) { it.copy(entranceDurationMs = (value * 1000).toLong()) } }
            LiveSlider(say(R.string.fade), effects.fadeInMs / 1000f, 0f..2f, say(R.string.seconds_suffix), "effect-fade-in", .1f, onDone = done) { value -> vm.editEffects("fadeInMs", true) { it.copy(fadeInMs = (value * 1000).toLong()) } }
            LiveSlider(say(R.string.fade_out), effects.fadeOutMs / 1000f, 0f..2f, say(R.string.seconds_suffix), "effect-fade-out", .1f, onDone = done) { value -> vm.editEffects("fadeOutMs", true) { it.copy(fadeOutMs = (value * 1000).toLong()) } }
            Hint(say(R.string.play_preview_see_motion_as_will))
        }
        2 -> {
            AirGrid(p, picture, vm.previewPlaying) { air -> vm.edit { it.copy(backgroundSettings = it.backgroundSettings.copy(air = air)) } }
            Hint(say(R.string.air_about))
        }
        else -> PinTool(vm, p)
    }
    // What keeps the text plain has a tool of its own and stays.
    if (property < 2 && effects != TextEffects().with(effects.edges)) TextButton({ vm.editEffects("motion") { TextEffects().with(it.edges) } }, Modifier.heightIn(min = 48.dp).testTag("clear-effects")) { Text(say(R.string.remove_all_effects)) }
}

@Composable
private fun TranslationTool(vm: RuttilatViewModel, p: StudioProject, property: Int) {
    val style = vm.selectedVerseStyle
    var choosing by rememberSaveable { mutableStateOf(false) }
    val done = vm::commitLiveEdit
    // A saved choice is shown by its name, so the list is asked for as soon as there is one.
    LaunchedEffect(style.translationEnabled) { if (style.translationEnabled && vm.translationResources.isEmpty()) vm.loadTranslationResources() }
    if (property == 0) {
        EditorToggle(say(R.string.show_translation), style.translationEnabled, { on ->
            vm.editStyle("translationEnabled") { it.copy(translationEnabled = on) }
            if (on && vm.translationResources.isEmpty()) vm.loadTranslationResources()
        }, "translation-enabled")
        val words = vm.editor?.riwayah != Riwayah.WARSH
        if (words) OptionBar(listOf("ayah" to say(R.string.verse_translation), "words" to say(R.string.meanings_words_shown)), style.translationMode, "translation-mode") { value -> vm.editStyle("translation") { it.copy(translationMode = value, translationEnabled = true) } }
        if (words && style.translationMode == "words") Hint(say(R.string.word_meanings_from_quran_com_english))
        else OutlinedButton({ choosing = true; if (vm.translationResources.isEmpty()) vm.loadTranslationResources() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("choose-translation")) {
            Text(vm.translationResources.firstOrNull { it.id == style.translationResourceId }?.name ?: say(R.string.choose_language_translator))
        }
        if (vm.translationsLoading) WorkingLine(say(R.string.loading_translation))
        vm.translationError?.let { error -> Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall); TextButton(vm::loadTranslationResources) { Text(say(R.string.load_translations_again)) } }
    } else if (property == 2) {
        val place = p.metadataDisplay.places[SceneParts.TRANSLATION]
        PlacePicker(p, listOf(WITH_DETAILS to say(R.string.under_verse), PartPlace.ABOVE to say(R.string.above_verse)) + corners() + ("custom" to say(R.string.custom)), place?.position ?: WITH_DETAILS, "translation-position") { value -> vm.placeSceneLine(SceneParts.TRANSLATION, value) }
        if (place == null) Hint(say(R.string.translation_under_about)) else ByHand(vm, SceneParts.TRANSLATION, place)
        EditorToggle(say(R.string.verse_reference_studio), p.metadataDisplay.showTranslationReference, { on -> vm.edit { it.copy(metadataDisplay = it.metadataDisplay.copy(showTranslationReference = on)) } }, "translation-reference")
    } else {
        LiveSlider(say(R.string.translation_size), style.translationFontSize, 10f..36f, "", "translation-font-size", onDone = done) { value -> vm.editStyle("translationSize", true) { it.copy(translationFontSize = value) } }
        ColorChoice(say(R.string.translation_colour), style.translationColor, "translation-color") { color -> vm.editStyle("translationColor") { it.copy(translationColor = color) } }
    }
    if (choosing) LanguageTranslationPicker(vm.translationResources, style.translationResourceId, vm.translationsLoading, vm.translationError, vm::loadTranslationResources,
        onSelect = { id -> choosing = false; vm.editStyle("translation") { it.copy(translationResourceId = id, translationMode = "ayah", translationEnabled = true) } }, onDismiss = { choosing = false })
}

private fun corners() = listOf("top-right" to say(R.string.top_right), "top-left" to say(R.string.top_left), "bottom-right" to say(R.string.bottom_right), "bottom-left" to say(R.string.bottom_left))

/** A thing at a place of its own: where its middle is, and whether long verses leave room for it. */
@Composable
private fun ByHand(vm: RuttilatViewModel, part: String, place: PartPlace) {
    val done = vm::commitLiveEdit
    fun set(live: Boolean = false, change: (MetadataDisplay) -> MetadataDisplay) = vm.edit(live) { it.copy(metadataDisplay = change(it.metadataDisplay)) }
    if (place.position == PartPlace.CUSTOM) {
        Hint(say(R.string.drag_line_note))
        LiveSlider(say(R.string.from_left), place.x * 100, 0f..100f, say(R.string.percent_sign), "metadata-position-x", onDone = done) { value -> set(true) { it.placed(part, it.places.getValue(part).copy(x = value / 100)) } }
        LiveSlider(say(R.string.from_top), place.y * 100, 0f..100f, say(R.string.percent_sign), "metadata-position-y", onDone = done) { value -> set(true) { it.placed(part, it.places.getValue(part).copy(y = value / 100)) } }
    }
    if (place.position != PartPlace.ABOVE) EditorToggle(say(R.string.verses_keep_clear), part in (vm.editor?.metadataDisplay?.kept ?: emptySet()), { on -> set { it.keeping(part, on) } }, "keep-clear")
}

private const val DETAILS_LINE = "line"
private const val WITH_DETAILS = "with-details"

@Composable
private fun LabelsTool(vm: RuttilatViewModel, p: StudioProject, property: Int, surah: String) {
    val data = p.metadataDisplay
    val done = vm::commitLiveEdit
    fun set(live: Boolean = false, change: (MetadataDisplay) -> MetadataDisplay) = vm.edit(live) { it.copy(metadataDisplay = change(it.metadataDisplay)) }
    when (property) {
        0 -> {
            // Each line says what it writes in the frame in view, so nobody has to know what a rub or a ruku is to choose it.
            val ayahs = (p.frames.getOrNull(vm.previewIndex) ?: p.frames.firstOrNull())?.words?.map { it.ayahNumber }?.distinct().orEmpty()
            val said = remember(ayahs, p.verseAnnotations, surah, data.formats) { EffectsMath.details(data.copy(showSurah = true, showLatin = true, showAyah = true, showPage = true, showJuz = true, showHizb = true, showRub = true, showRuku = true, showManzil = true), p.surahId, surah, ayahs, p.verseAnnotations).associate { it.part to SurahLines.readable(it.text) } }
            PanelCard {
                WrittenRow(scenePartName(SceneParts.DIVIDER), say(R.string.dividing_line_about), data.showDivider, "label-divider", { on -> set { it.copy(showDivider = on) } }, SceneParts.DIVIDER in data.pinned, "label-pin-divider") { on -> vm.pinSceneParts(listOf(SceneParts.DIVIDER), on) }
                SceneParts.details.forEach { part ->
                    WrittenRow(scenePartName(part), said[part], data.shows(part), "label-$part", { on -> set { it.show(part, on) } }, part in data.pinned, "label-pin-$part") { on -> vm.pinSceneParts(listOf(part), on) }
                }
                WrittenRow(say(R.string.verse_reference_studio), say(R.string.reference_with_translation), data.showTranslationReference, "label-reference", { on -> set { it.copy(showTranslationReference = on) } }, false, "", null)
            }
            Hint(say(R.string.pin_note))
        }
        1 -> FormatShelves(vm, p)
        2 -> {
            PanelCard {
                WrittenRow(say(R.string.show_reciters_name), p.reciterDisplayName.ifBlank { null }?.let(::spokenName) ?: say(R.string.reciters_name_not_available_yet), data.showReciter, "metadata-show-reciter", { on -> set { it.copy(showReciter = on) } },
                    SceneParts.RECITER in data.pinned, "label-pin-reciter") { on -> vm.pinSceneParts(listOf(SceneParts.RECITER), on) }
            }
            if (data.showReciter) {
                if (p.reciterDisplayName.isBlank()) TextButton(vm::loadReciters) { Text(say(R.string.load_reciters_names_again)) }
                PlacePicker(p, listOf("with-metadata" to say(R.string.with_details), "top-right" to say(R.string.top_right), "top-left" to say(R.string.top_left), "bottom-right" to say(R.string.bottom_right), "bottom-left" to say(R.string.bottom_left), "custom" to say(R.string.custom)),
                    data.reciterPosition, "reciter-position") { value -> vm.placeSceneLine("reciter", value) }
                if (data.reciterPosition == "custom") {
                    Hint(say(R.string.drag_line_note))
                    LiveSlider(say(R.string.from_left), data.reciterX * 100, 0f..100f, say(R.string.percent_sign), "reciter-position-x", onDone = done) { value -> set(true) { it.copy(reciterX = value / 100) } }
                    LiveSlider(say(R.string.from_top), data.reciterY * 100, 0f..100f, say(R.string.percent_sign), "reciter-position-y", onDone = done) { value -> set(true) { it.copy(reciterY = value / 100) } }
                }
                EditorToggle(say(R.string.word_reciter_before_name), data.reciterTitled, { on -> set { it.copy(reciterTitled = on) } }, "reciter-titled")
                LiveSlider(say(R.string.name_size), data.reciterFontSize, PartPlace.SIZES, "", "reciter-font-size", onDone = done) { value -> set(true) { it.copy(reciterFontSize = value) } }
            }
        }
        3 -> {
            val shown = SceneParts.details.filter(data::shows)
            var one by rememberSaveable { mutableStateOf(DETAILS_LINE) }
            val part = one.takeIf { it in shown }
            // One line for all of them, and each of them can leave it for a place of its own.
            if (shown.isNotEmpty()) OptionField(listOf(DETAILS_LINE to say(R.string.line_of_details)) + shown.map { it to scenePartName(it) }, part ?: DETAILS_LINE, "details-which") { one = it }
            val place = part?.let(data.places::get)
            if (part == null) PlacePicker(p, listOf("with-verse" to say(R.string.under_verse)) + corners() + ("custom" to say(R.string.custom)), data.detailsPosition, "details-position") { value -> vm.placeSceneLine("details", value) }
            else PlacePicker(p, listOf(WITH_DETAILS to say(R.string.with_details), PartPlace.ABOVE to say(R.string.above_verse)) + corners() + ("custom" to say(R.string.custom)), place?.position ?: WITH_DETAILS, "detail-position") { value -> vm.placeSceneLine(part, value) }
            if (part == null || place == null) Hint(say(if (part == null && data.detailsPosition == "custom") R.string.drag_line_note else if (part == null) R.string.details_under_note else R.string.detail_alone_note))
            if (part != null && place != null) ByHand(vm, part, place)
            else if (part == null && data.detailsPosition == "custom") {
                fun move(x: Float, y: Float) = set(true) { it.copy(metadataX = x, metadataY = y) }
                LiveSlider(say(R.string.from_left), data.metadataX * 100, 0f..100f, say(R.string.percent_sign), "metadata-position-x", onDone = done) { value -> move(value / 100, data.metadataY) }
                LiveSlider(say(R.string.from_top), data.metadataY * 100, 0f..100f, say(R.string.percent_sign), "metadata-position-y", onDone = done) { value -> move(data.metadataX, value / 100) }
            }
            if (part != null && place != null) LiveSlider(say(R.string.size), place.size, PartPlace.SIZES, "", "detail-size", onDone = done) { value -> set(true) { it.placed(part, it.places.getValue(part).copy(size = value)) } }
        }
        5 -> PinnedTimes(vm, p)
        else -> {
            LabelFontShelf(p, SceneParts.coloured.filter(data::shows).ifEmpty { SceneParts.coloured }) { font -> vm.edit { it.lettered(SceneParts.coloured) { shape -> shape.copy(font = font) } } }
            Hint(say(R.string.fonts_of_each_note))
            LiveSlider(say(R.string.details_size), data.metadataFontSize, PartPlace.SIZES, "", "metadata-font-size", onDone = done) { value -> set(true) { it.copy(metadataFontSize = value) } }
            ColorChoice(say(R.string.details_colour), data.metadataColor, "metadata-color") { color -> set { it.copy(metadataColor = color, colors = emptyMap()) } }
        }
    }
}

private val wordColors get() = listOf(0xFFE6C27DL to say(R.string.gold), 0xFF93DDBBL to say(R.string.mint), 0xFF9BE8E0L to say(R.string.turquoise), 0xFFFFB38AL to say(R.string.apricot), 0xFFFFFFFFL to say(R.string.white), 0xFF9A3B12L to say(R.string.brick))
internal val sceneColors get() = listOf(0xFF000000L to say(R.string.black), 0xFF00B140L to say(R.string.green), 0xFF163D36L to say(R.string.deep_green), 0xFF172A3FL to say(R.string.night_blue), 0xFF2B1B2EL to say(R.string.dark_violet), 0xFF3A2A1AL to say(R.string.dark_brown))

@Composable
private fun BackgroundTool(vm: RuttilatViewModel, p: StudioProject, property: Int, onPick: () -> Unit) {
    val settings = p.backgroundSettings
    val done = vm::commitLiveEdit
    fun set(live: Boolean = false, change: (BackgroundSettings) -> BackgroundSettings) = vm.edit(live) { it.copy(backgroundSettings = change(it.backgroundSettings)) }
    val hasMedia = p.backgroundImageUri != null || p.backgroundVideoUri != null
    when (property) {
        0 -> {
            ScenesShelf(p, if (hasMedia) null else settings.scene) { scene ->
                vm.edit { it.copy(backgroundImageUri = null, backgroundVideoUri = null, backgroundNeedsRelink = false, backgroundSettings = BackgroundSettings(scene = scene, moving = scene != "none" && scene != "paper", dim = it.backgroundSettings.dim, air = it.backgroundSettings.air)) }
            }
            Hint(if (hasMedia) say(R.string.choosing_scene_removes_file_from_background) else say(R.string.scenes_ruttilat_draws_device_with_nothing))
        }
        3 -> BackgroundColours(vm, p, rememberBackgroundPicture(p))
        4 -> {
            BackgroundCalm(vm, p)
            EditorToggle(say(R.string.slow_camera_moving_light), settings.moving, { on -> set { it.copy(moving = on) } }, "background-moving", p.backgroundVideoUri == null && (p.backgroundImageUri != null || settings.scene != "none"))
            if (settings.moving && p.backgroundVideoUri == null && (p.backgroundImageUri != null || settings.scene != "none")) CameraChoice(vm, settings)
            Hint(if (p.backgroundVideoUri != null) say(R.string.video_has_own_motion_so_only) else say(R.string.camera_moves_slowly_through_whole_video))
        }
        1 -> {
            ColorChoice(say(R.string.background_colour), p.background, "background-color", sceneColors) { color -> vm.edit { it.copy(background = color, backgroundImageUri = null, backgroundVideoUri = null, backgroundNeedsRelink = false, backgroundSettings = it.backgroundSettings.copy(scene = "none", moving = false)) } }
            if (hasMedia) Hint(say(R.string.choosing_colour_removes_picture_or_video))
        }
        2 -> {
            Hint(if (p.backgroundVideoUri != null) say(R.string.background_video_from_device) else if (p.backgroundImageUri != null) say(R.string.background_picture_from_device) else say(R.string.choose_from_device_file_stays_where))
            Button(onPick, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("pick-background")) { Icon(Icons.Outlined.PermMedia, null); Spacer(Modifier.width(8.dp)); Text(if (hasMedia) say(R.string.change_file) else say(R.string.choose_picture_or_video)) }
            if (hasMedia) TextButton({ vm.edit { it.copy(backgroundImageUri = null, backgroundVideoUri = null, backgroundNeedsRelink = false) } }, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.remove_file_from_background)) }
        }
        5 -> if (!hasMedia) Hint(say(R.string.these_controls_appear_after_choose_picture)) else {
            OptionBar(listOf("cover" to say(R.string.fill_frame), "contain" to say(R.string.show_all)), settings.fit, "background-fit") { value -> set { it.copy(fit = value) } }
            LiveSlider(say(R.string.zoom), settings.scale * 100, 10f..400f, say(R.string.percent_sign), "background-scale", 5f, onDone = done) { value -> set(true) { it.copy(scale = value / 100) } }
            LiveSlider(say(R.string.horizontal), settings.offsetX * 100, -100f..100f, say(R.string.percent_sign), "background-x", onDone = done) { value -> set(true) { it.copy(offsetX = value / 100) } }
            LiveSlider(say(R.string.vertical), settings.offsetY * 100, -100f..100f, say(R.string.percent_sign), "background-y", onDone = done) { value -> set(true) { it.copy(offsetY = value / 100) } }
            // Opposite edges keep a tenth of the picture between them, so a crop always leaves something to show.
            fun trim(label: String, tag: String, value: Float, opposite: Float, change: (BackgroundSettings, Float) -> BackgroundSettings): @Composable () -> Unit = {
                LiveSlider(label, value * 100, 0f..(90f - opposite * 100).coerceAtLeast(1f), say(R.string.percent_sign), tag, onDone = done) { next -> set(true) { change(it, next / 100) } }
            }
            trim(say(R.string.crop_from_left), "background-crop-left", settings.cropLeft, 1 - settings.cropRight) { it, next -> it.copy(cropLeft = next) }()
            trim(say(R.string.crop_from_right), "background-crop-right", 1 - settings.cropRight, settings.cropLeft) { it, next -> it.copy(cropRight = 1 - next) }()
            trim(say(R.string.crop_from_top), "background-crop-top", settings.cropTop, 1 - settings.cropBottom) { it, next -> it.copy(cropTop = next) }()
            trim(say(R.string.crop_from_bottom), "background-crop-bottom", 1 - settings.cropBottom, settings.cropTop) { it, next -> it.copy(cropBottom = 1 - next) }()
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ set { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) } }) { Icon(Icons.AutoMirrored.Outlined.RotateRight, say(R.string.turn_background_90_degrees)) }
                Text("${numeral(settings.rotationDegrees)}°", Modifier.weight(1f), color = Muted)
                TextButton({ set { BackgroundSettings(dim = it.dim, moving = it.moving, air = it.air) } }) { Text(say(R.string.reset)) }
            }
            EditorToggle(say(R.string.mirror), settings.mirrorX, { on -> set { it.copy(mirrorX = on) } }, "background-mirror")
        }
        6 -> BackgroundClip(p, settings, done, ::set)
        else -> ShapeTrack(p.shape, "scene-shape") { shape -> vm.edit { it.copy(shape = shape) } }
    }
}

@Composable
private fun BackgroundClip(p: StudioProject, settings: BackgroundSettings, done: () -> Unit, set: (Boolean, (BackgroundSettings) -> BackgroundSettings) -> Unit) {
    val uri = p.backgroundVideoUri
    if (uri == null) { Hint(say(R.string.these_controls_appear_after_choose_background)); return }
    val context = LocalContext.current
    val length by produceState<Result<Long>?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val reader = MediaMetadataRetriever()
                try { reader.setDataSource(context, uri.toUri()); reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()?.takeIf { it > 0 } ?: error("duration") } finally { reader.release() }
            }
        }
    }
    val total = length?.getOrNull()
    if (length == null) WorkingLine(say(R.string.reading_length_video))
    else if (total == null) Text(say(R.string.length_video_could_not_read_choose), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    else {
        val seconds = total / 1000f
        val end = (settings.videoEndMs ?: total) / 1000f
        SettledSlider(say(R.string.start_clip), settings.videoStartMs / 1000f, 0f..(end - .5f).coerceAtLeast(.1f), say(R.string.seconds_suffix), "background-video-in", .1f) { value -> set(false) { it.copy(videoStartMs = (value * 1000).toLong()) } }
        SettledSlider(say(R.string.end_clip), end, (settings.videoStartMs / 1000f + .5f).coerceAtMost(seconds)..seconds, say(R.string.seconds_suffix), "background-video-out", .1f) { value -> set(false) { it.copy(videoEndMs = (value * 1000).toLong().coerceAtMost(total)) } }
    }
    EditorToggle(say(R.string.repeat_video), settings.videoLoop, { on -> set(false) { it.copy(videoLoop = on) } }, "background-video-loop")
    EditorToggle(say(R.string.mute_video), settings.videoMuted, { on -> set(false) { it.copy(videoMuted = on) } }, "background-video-muted")
    if (!settings.videoMuted) LiveSlider(say(R.string.background_sound), settings.videoVolume * 100, 0f..100f, say(R.string.percent_sign), "background-video-volume", onDone = done) { value -> set(true) { it.copy(videoVolume = value / 100) } }
}

private const val NEW_WORDS = "new"

/** What is written over the video, a line or a few. */
@Composable
internal fun WordsDialog(words: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var said by rememberSaveable { mutableStateOf(words) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(onDismiss, title = { Text(say(if (words.isEmpty()) R.string.add_words else R.string.edit_words)) },
        text = { OutlinedTextField(said, { said = it.take(QuranStructure.MAX_LAYER_TEXT) }, Modifier.fillMaxWidth().focusRequester(focus).testTag("words-text"), label = { Text(say(R.string.words_example)) }, minLines = 2, maxLines = 5) },
        confirmButton = { TextButton({ onDone(said) }, Modifier.heightIn(min = 48.dp).testTag("words-done"), enabled = said.isNotBlank()) { Text(say(R.string.save)) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(say(R.string.cancel)) } })
}

@Composable
private fun LayersTool(vm: RuttilatViewModel, p: StudioProject, property: Int, onAdd: () -> Unit, onRelink: () -> Unit) {
    val media = p.mediaLayers.firstOrNull { it.id == vm.selectedLayerId }
    val done = vm::commitLiveEdit
    var writing by rememberSaveable { mutableStateOf<String?>(null) }
    writing?.let { id -> WordsDialog(p.mediaLayers.firstOrNull { it.id == id }?.words?.text.orEmpty(), { writing = null }) { said -> writing = null; if (id == NEW_WORDS) vm.addWords(said) else vm.changeWords(id) { it.copy(text = said) } } }
    fun set(live: Boolean = false, change: (StudioMedia) -> StudioMedia) { val id = media?.id ?: return; vm.edit(live) { it.copy(mediaLayers = it.mediaLayers.map { layer -> if (layer.id == id) change(layer) else layer }) } }
    if (property == 0) {
        if (vm.holdsSeveral) Hint(say(R.string.holding_several_about)) else OutlinedButton({ vm.holdSeveral(true) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("hold-several")) { Icon(Icons.Outlined.SelectAll, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.hold_several)) }
        val order = p.resolvedLayerOrder()
        order.reversed().forEach { id ->
            val layer = p.mediaLayers.firstOrNull { it.id == id }
            val text = id == "verse"
            val visible = if (text) p.textLayerVisible else layer?.visible == true
            val locked = if (text) p.textLayerLocked else layer?.locked == true
            val chosen = id in vm.held
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClickLabel = say(R.string.select_layer)) { if (vm.holdsSeveral && id in vm.held) vm.letGoOf(id) else vm.selectSceneLayer(id) }.testTag("scene-layer-$id")) {
                Row(Modifier.heightIn(min = 52.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (text) Icons.Outlined.TextFields else if (layer?.words != null) Icons.Outlined.Title else if (layer?.kind == "video") Icons.Outlined.Movie else Icons.Outlined.Image, null, tint = Accent)
                    Text(if (text) say(R.string.text_verses) else layer?.name.orEmpty(), Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (chosen && order.size > 1) {
                        IconButton({ vm.moveSceneLayer(id, 1) }, enabled = order.last() != id) { Icon(Icons.Outlined.KeyboardArrowUp, say(R.string.bring_forward)) }
                        IconButton({ vm.moveSceneLayer(id, -1) }, enabled = order.first() != id) { Icon(Icons.Outlined.KeyboardArrowDown, say(R.string.send_back)) }
                    }
                    IconButton({ vm.toggleSceneLayerLock(id) }, Modifier.testTag("layer-lock-$id")) { Icon(if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen, if (locked) say(R.string.unlock_layer) else say(R.string.lock_layer), tint = Muted) }
                    IconButton({ vm.toggleSceneLayer(id) }, Modifier.testTag("layer-visibility-$id")) { Icon(if (visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff, if (visible) say(R.string.hide_layer) else say(R.string.show_layer), tint = Muted) }
                }
                if (layer?.needsRelink == true) TextButton({ vm.selectSceneLayer(id); onRelink() }, Modifier.padding(horizontal = 4.dp).heightIn(min = 48.dp)) { Text(say(R.string.link_file_from_device_again)) }
            }
        }
        Text(say(R.string.written_with_verses), style = MaterialTheme.typography.titleSmall)
        WrittenLayers(vm, p)
        Button(onAdd, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("timeline-add-layer")) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.add_picture_or_video)) }
        OutlinedButton({ writing = NEW_WORDS }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("add-words")) { Icon(Icons.Outlined.Title, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.add_words)) }
        Hint(say(R.string.add_words_about))
        return
    }
    if (property == 1 && (media == null || vm.holdsSeveral)) { Hint(if (vm.holdsSeveral) say(R.string.things_held, numeral(vm.held.size)) else say(R.string.held_is, p.textName(vm.held.firstOrNull() ?: SceneParts.VERSE))); NudgePad(vm); return }
    if (media == null) { Hint(say(R.string.choose_picture_or_video_layer_from)); return }
    if (property == 1) {
        media.words?.let { words ->
            OutlinedButton({ writing = media.id }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("edit-words")) { Icon(Icons.Outlined.Edit, null); Spacer(Modifier.width(8.dp)); Text(words.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            ColorChoice(say(R.string.text_colour), words.color, "words-color") { color -> vm.changeWords(media.id) { it.copy(color = color) } }
            EditorToggle(say(R.string.panel_behind_words), words.backed, { on -> vm.changeWords(media.id) { it.copy(backed = on) } }, "words-backed")
        }
        // A layer that moves is changed where it is seen now, and that becomes a point of its movement.
        val now = media.placedAt(vm.timelineMs)
        fun place(change: (StudioMedia) -> StudioMedia) = vm.changeLayer(media.id, true, change)
        LiveSlider(say(R.string.horizontal), now.x * 100, -100f..100f, say(R.string.percent_sign), "layer-x", enabled = !media.locked, onDone = done) { value -> place { it.copy(x = value / 100) } }
        LiveSlider(say(R.string.vertical), now.y * 100, -100f..100f, say(R.string.percent_sign), "layer-y", enabled = !media.locked, onDone = done) { value -> place { it.copy(y = value / 100) } }
        LiveSlider(say(R.string.size), now.scale * 100, 10f..400f, say(R.string.percent_sign), "layer-scale", 5f, !media.locked, onDone = done) { value -> place { it.copy(scale = value / 100) } }
        LiveSlider(say(R.string.layer_turning), now.turn, -180f..180f, say(R.string.degrees), "layer-turn", 5f, !media.locked, onDone = done) { value -> place { it.copy(turn = value) } }
        LiveSlider(say(R.string.opacity), now.opacity * 100, 0f..100f, say(R.string.percent_sign), "layer-opacity", onDone = done) { value -> place { it.copy(opacity = value / 100) } }
        if (media.words == null) LiveSlider(say(R.string.round_corners), media.corners * 100, 0f..100f, say(R.string.percent_sign), "layer-corners", 5f, onDone = done) { value -> set(true) { it.copy(corners = value / 100) } }
    } else if (property == 2) LayerMovement(vm, p, media, ::set) else {
        val total = p.durationMs() / 1000f
        SettledSlider(say(R.string.enters_at), media.startMs / 1000f, 0f..(media.endMs / 1000f - .1f).coerceIn(.1f, total), say(R.string.seconds_suffix), "layer-start", .1f) { value -> set { it.copy(startMs = (value * 1000).toLong()) } }
        if (media.kind != "video") EditorToggle(say(R.string.until_end_video), media.endAtProjectEnd, { on -> set { it.copy(endAtProjectEnd = on) } }, "layer-end-with-project")
        if (!media.endAtProjectEnd) SettledSlider(say(R.string.leaves_at), media.endMs / 1000f, (media.startMs / 1000f + .1f).coerceAtMost(total)..maxOf(total, media.endMs / 1000f), say(R.string.seconds_suffix), "layer-end", .1f) { value -> set { it.copy(endMs = (value * 1000).toLong()) } }
        TextButton({ vm.removeLayer(media.id) }, Modifier.heightIn(min = 48.dp).testTag("delete-layer")) { Text(say(R.string.delete_layer), color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun SoundTool(vm: RuttilatViewModel, p: StudioProject, property: Int) {
    when (property) {
        0 -> {
            PanelCard { StudioReciterButton(vm) }
            vm.bringingSound?.let { WorkingLine(if (it > 0) say(R.string.bringing_sound_percent, numeral(it)) else say(R.string.bringing_sound), progress = it.takeIf { percent -> percent > 0 }?.div(100f)) }
            if (!vm.televisionActive) TimesInUse(vm, p)
            if (p.sound == null) Hint(if (p.timingSource == "quran-mixed-api") say(R.string.whole_verse_timing_note) else say(R.string.sound_source_note))
            if (p.sound == null) TextButton({ vm.loadExactTiming(refresh = true) }, Modifier.heightIn(min = 48.dp).testTag("reload-timing"), enabled = !vm.timingLoading) { Text(say(R.string.load_sound_timing_again)) }
        }
        1 -> VoiceTool(vm, p)
        2 -> TracksTool(vm, p)
        else -> {
            p.sound?.let { sound ->
                val whole = sound.lengthMs / 1000f
                Text(say(R.string.part_of_recording), style = MaterialTheme.typography.titleSmall)
                SettledSlider(say(R.string.start_clip), sound.fromMs / 1000f, 0f..(sound.untilMs / 1000f - 1f).coerceAtLeast(.1f), say(R.string.seconds_suffix), "sound-from", .1f) { value -> vm.trimSound((value * 1000).toLong(), sound.untilMs) }
                SettledSlider(say(R.string.end_clip), sound.untilMs / 1000f, (sound.fromMs / 1000f + 1f).coerceAtMost(whole)..whole, say(R.string.seconds_suffix), "sound-until", .1f) { value -> vm.trimSound(sound.fromMs, if (value >= whole - .05f) sound.lengthMs else (value * 1000).toLong()) }
                val here = vm.timelineMs - p.leadInMs + sound.fromMs
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ vm.trimSound(here, sound.untilMs) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("sound-starts-here"), here > sound.fromMs && here < sound.untilMs - 1000) { Text(say(R.string.starts_here)) }
                    OutlinedButton({ vm.trimSound(sound.fromMs, here) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("sound-ends-here"), here < sound.untilMs && here > sound.fromMs + 1000) { Text(say(R.string.ends_here)) }
                }
            }
            SettledSlider(say(R.string.silence_before_start), p.leadInMs / 1000f, 0f..10f, say(R.string.seconds_suffix), "video-lead-in", .5f) { value -> vm.edit { it.copy(leadInMs = (value * 1000).toLong()) } }
            SettledSlider(say(R.string.silence_after_end), p.tailOutMs / 1000f, 0f..10f, say(R.string.seconds_suffix), "video-tail-out", .5f) { value -> vm.edit { it.copy(tailOutMs = (value * 1000).toLong()) } }
        }
    }
}

/** Whose times the verses follow now, and which others were kept for the same recording. None is put on by itself. */
@Composable
private fun TimesInUse(vm: RuttilatViewModel, p: StudioProject) {
    val own = p.studioReciter?.takeIf { it.sourceId == OwnContent.SOURCE }
    val kept = vm.ownContent.items.collectAsState().value.orEmpty()
    val worn = own?.let { one -> kept.firstOrNull { it.id == one.editionId.substringBefore('-') } }
    val brought = vm.ownSounds.items.collectAsState().value.orEmpty().firstOrNull { it.id == p.sound?.id }
    val recording = brought?.track(p.surahId)?.id ?: if (own != null) worn?.origin else p.studioReciter?.let { ListeningTrackId(it.sourceId, it.editionId, p.surahId.toString()) } ?: ListeningTrackId("quran.com", p.reciterId.toString(), p.surahId.toString())
    val files = rememberTimesOf(vm, recording, p.riwayah)
    if (p.sound != null) {
        StateNotice(say(R.string.no_verses_written), Modifier.overMargin(), say(R.string.no_verses_written_about))
        if (brought != null) Button({ vm.timeVerses(brought.track(p.surahId), p.surahId, p.startAyah..p.endAyah, p.riwayah, p) }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("time-this-sound")) { Icon(Icons.Outlined.Timer, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.start_verse_timing)) }
    }
    if (files.isEmpty() && worn == null) return
    Text(say(R.string.times_in_use), style = MaterialTheme.typography.titleSmall)
    PanelCard {
        if (own != null && recording != null && recording.sourceId != OwnSounds.SOURCE) TimesRow(say(R.string.times_of_publisher), null, false, "times-published") {
            val native = recording.readerId.toIntOrNull().takeIf { recording.sourceId == "quran.com" }
            vm.selectStudioReciter(native, if (native != null) null else StudioReciter(recording.sourceId, recording.readerId, p.reciterDisplayName))
        } else if (own == null && p.sound == null) TimesRow(say(R.string.times_of_publisher), null, true, "times-published") { }
        (files + listOfNotNull(worn)).distinctBy { it.id }.forEach { item -> TimesRow(item.title, item.verseSpan(), item.id == worn?.id, "times-${item.id}") { if (item.id != worn?.id) vm.selectStudioReciter(null, StudioReciter(OwnContent.SOURCE, item.editionId, item.reader)) } }
    }
    if (worn != null) TextButton({ vm.timeAnew(worn) }, Modifier.heightIn(min = 48.dp).testTag("edit-times")) { Text(say(R.string.edit_verse_timing)) }
}

@Composable
private fun TimesRow(title: String, note: String?, chosen: Boolean, tag: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().partedInGroup().selectable(chosen, role = Role.RadioButton, onClick = onClick).testTag(tag).heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    RadioButton(chosen, null)
    Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall); if (note != null) Hint(note) }
}
