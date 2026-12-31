package com.ruttilat.studio.ui.listening

import androidx.compose.ui.text.style.TextDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.QuranRepository
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.ListeningWordHighlight
import com.ruttilat.studio.data.QuranFonts
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.publisherTokens
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.GroupLabel
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.mushaf.WarshText
import com.ruttilat.studio.ui.studio.EffectGrid
import com.ruttilat.studio.ui.studio.LocalQuranText
import com.ruttilat.studio.ui.studio.sampleProject
import com.ruttilat.studio.ui.studio.sampleWords
import com.ruttilat.studio.data.TextEffects
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CancellationException

/** Where to go in the recitation, and how it is followed: two pages of one sheet, so neither is buried under the other. */
@Composable
internal fun ListeningPlaybackSettings(
    track: ListeningTrack, state: ListeningPlayback, model: ListeningViewModel, settings: RuttilatViewModel,
    currentAyah: Int?, onDismiss: () -> Unit,
) {
    val surah = track.id.chapterId.chapterOrdinal()
    var page by rememberSaveable { mutableIntStateOf(0) }
    RuttilatSheet(onDismiss, title = if (surah != null) track.surahTitle else say(R.string.playing_options)) {
        if (surah != null) PageTabs(listOf(say(R.string.verses), say(R.string.options)), page, { page = it }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), listOf("playback-verses", "playback-options"))
        if (surah != null && page == 0) Column(Modifier.imePadding().padding(top = 4.dp)) { VersePage(track, surah, state, model, settings, currentAyah, onDismiss) }
        else Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            RecitationHabits(model, Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            if (surah != null) {
                GroupLabel(say(R.string.how_verses_show))
                ListeningAyahFontSetting(settings.listeningAyahFont, settings::setListeningAyahFont)
                Text(say(R.string.word_being_recited), Modifier.padding(horizontal = 16.dp).padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
                val scheme = androidx.compose.material3.MaterialTheme.colorScheme
                val sample = remember(scheme) { sampleProject(scheme.surfaceContainerHigh.toArgb().toLong() and 0xFFFFFFFF, scheme.onSurface.toArgb().toLong() and 0xFFFFFFFF) }
                fun shown(way: String) = when (way) { "background" -> TextEffects(wordStyle = "plate", wordColor = scheme.primary.toArgb().toLong() and 0xFFFFFFFF); else -> TextEffects(wordStyle = way, wordColor = scheme.secondary.toArgb().toLong() and 0xFFFFFFFF) }
                EffectGrid(sample, sampleWords, ListeningWordHighlight.entries.map { it.storedValue to it.label }, settings.listeningWordHighlight.storedValue, "listening-highlight", false, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    effects = { shown(it) }) { way -> settings.changeListeningWordHighlight(ListeningWordHighlight.entries.first { it.storedValue == way }) }
                if (settings.listeningWordHighlight != ListeningWordHighlight.BLOOM) ToggleRow(say(R.string.line_under_word), settings.underlineListeningWord, settings::changeUnderlineListeningWord, Modifier.testTag("listening-underline"))
                ToggleRow(say(R.string.return_recited_verse), settings.forceListeningVerseFollow, settings::changeForceListeningVerseFollow, Modifier.testTag("listening-follow"),
                    subtitle = say(R.string.page_returns_reciters_place_when_browse))
            }
        }
    }
}

@Composable
private fun ColumnScope.VersePage(track: ListeningTrack, surah: Int, state: ListeningPlayback, model: ListeningViewModel, settings: RuttilatViewModel, currentAyah: Int?, onDismiss: () -> Unit) {
    if (model.canPickSourceTime) {
        var seconds by rememberSaveable(track.id.toString()) { mutableStateOf("") }
        val value = seconds.toLongOrNull()
        val valid = value != null && value in 1 until 86_400 && (state.durationMs == 0L || value * 1_000 < state.durationMs)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(seconds, { raw -> seconds = raw.mapNotNull { it.digitToIntOrNull()?.digitToChar() }.joinToString("").take(5) }, Modifier.weight(1f),
                label = { Text(say(R.string.start_at_second)) }, singleLine = true, shape = MaterialTheme.shapes.small, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            Button({ value?.let { model.playFromSourceTime(track.id, it); onDismiss() } }, Modifier.heightIn(min = 52.dp), enabled = valid) { Text(say(R.string.play)) }
        }
    }
    if (state.phase == ListeningPhase.ERROR && !state.openingBlocked) StateNotice(say(R.string.recitation_stopped), detail = say(R.string.play_again_go_verse))
    else if (!state.canChooseVerse) StateNotice(say(R.string.start_recitation_first), detail = say(R.string.can_go_from_verse_verse_once))
    else when (val result = model.versePositions) {
        ListeningLoad.Idle, ListeningLoad.Loading -> WorkingLine(say(R.string.loading_places_verses), Modifier.padding(bottom = 24.dp))
        is ListeningLoad.Error -> ListeningStatus(result.message, model::loadVersePositions)
        is ListeningLoad.Ready -> if (result.value.isEmpty()) StateNotice(say(R.string.no_verse_places_recording), detail = say(R.string.source_published_no_timing_so_move))
        else {
            val repo = LocalQuranText.current
            // The first words tell a reader which verse it is better than its number does.
            val spoken = model.spokenRiwayah
            val texts by produceState(emptyMap<Int, String>(), repo, surah, spoken) {
                // A recording of a narration the app does not hold is listed by number alone.
                val narrated = spoken?.let { repo?.of(it) }
                value = narrated?.let { verseTexts(it, surah) }.orEmpty()
            }
            ListeningVerseSelection(
                if (state.openingBlocked) result.value.filter { it.number > 1 } else result.value,
                if (state.inOpening || state.openingBlocked) null else currentAyah ?: result.value.currentAt(state)?.number,
                showTime = state.partCount == null, forceFollow = settings.forceListeningVerseFollow, texts = texts, warsh = spoken == Riwayah.WARSH,
                onSelect = { model.seekVerse(track.id, it); onDismiss() },
            )
        }
    }
}

/** The verses of a surah as they are drawn, for choosing one by its words. Empty while the text is out of reach. */
internal suspend fun verseTexts(text: QuranRepository, surah: Int): Map<Int, String> = try {
    text.ensureChapter(surah)
    text.verses(surah).associate { verse ->
        val words = verse.publisherTokens()
        verse.number to (if (text.riwayah == Riwayah.WARSH) words else HafsSpelling.words(words, HafsSpelling.after(AyahRef(surah, verse.number)), own = true)).joinToString(" ")
    }
} catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { emptyMap() }

@Composable
internal fun ListeningVerseSelection(
    positions: List<ListeningVersePosition>, current: Int?, showTime: Boolean, forceFollow: Boolean, texts: Map<Int, String> = emptyMap(), warsh: Boolean = false,
    onSelect: (ListeningVersePosition) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var browsing by rememberSaveable { mutableStateOf(false) }
    val matches = remember(positions, query) {
        if (query.isBlank()) positions else positions.filter { it.number == query.toIntOrNull() }
    }
    val currentIndex = remember(matches, current) { matches.indexOfFirst { it.number == current } }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex.coerceAtLeast(0))
    val dragged by list.interactionSource.collectIsDraggedAsState()
    val manualScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) browsing = true
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(currentIndex, query, browsing, forceFollow, dragged) {
        if (dragged || query.isNotBlank() || currentIndex < 0 || browsing && !forceFollow) return@LaunchedEffect
        val layout = list.layoutInfo
        val visible = layout.visibleItemsInfo.any {
            it.index == currentIndex && it.offset >= layout.viewportStartOffset && it.offset + it.size <= layout.viewportEndOffset
        }
        if (!visible) list.animateScrollToItem(currentIndex)
    }

    if (positions.size > 8) SearchField(query, { value -> query = value.mapNotNull { it.digitToIntOrNull()?.digitToChar() }.joinToString("").take(3) }, say(R.string.verse_number),
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("listening-verse-search"), numeric = true)
    if (current != null && (query.isNotEmpty() || browsing && !forceFollow)) {
        TextButton(onClick = { query = ""; browsing = false }, modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) {
            Text(say(R.string.return_current_verse, numeral(current)))
        }
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).nestedScroll(manualScroll).testTag("listening-verse-list"),
        state = list, contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)) {
        items(matches, key = { it.number }) { verse ->
            val active = verse.number == current
            val scheme = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().background(if (active) scheme.primaryContainer else Color.Transparent).semantics { selected = active }
                .clickable(onClickLabel = say(R.string.go_verse)) { onSelect(verse) }.heightIn(min = 60.dp).testTag("listening-verse-${verse.number}").padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                KhatimBadge(numeral(verse.number), size = 40.dp, selected = active)
                Column(Modifier.weight(1f)) {
                    val words = texts[verse.number]
                    if (words == null) Text(say(R.string.verse_numbered, numeral(verse.number)), style = MaterialTheme.typography.titleMedium)
                    else if (warsh) WarshText(words, 20.sp, 38.sp, Modifier.fillMaxWidth(), maxLines = 1)
                    else Text(words, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Rtl, fontFamily = verseSampleFont, fontWeight = FontWeight.Normal, fontSize = 20.sp, lineHeight = 38.sp),
                        // Whole words only: an ellipsis would cut a word of the Quran in half.
                        maxLines = 1, overflow = TextOverflow.Visible)
                    if (active) Text(say(R.string.being_recited_now), style = MaterialTheme.typography.bodySmall, color = scheme.primary)
                }
                if (showTime) Text(timecode(verse.positionMs), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        if (matches.isEmpty()) item { StateNotice(say(R.string.no_verse_with_number_recording)) }
    }
}

private val verseSampleFont = FontFamily(Font(QuranFonts.bundledOptions.first { it.id == "uthmanic" }.resource))
