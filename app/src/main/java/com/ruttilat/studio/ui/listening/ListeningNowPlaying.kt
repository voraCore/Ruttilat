package com.ruttilat.studio.ui.listening

import com.ruttilat.studio.design.InInterfaceDirection
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.WarshMushaf
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Equalizer
import com.ruttilat.studio.design.Lattice
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.RuttilatMotion
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.khatimPath
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.tightRow
import com.ruttilat.studio.design.trackCount
import com.ruttilat.studio.ui.RuttilatViewModel
import com.ruttilat.studio.ui.mushaf.WarshText
import com.ruttilat.studio.ui.studio.UseInStudio
import java.util.Locale

internal val listeningPlayerBackground: Color
    @Composable get() {
        return MaterialTheme.colorScheme.background
    }

@Composable
internal fun ListeningNowPlaying(
    model: ListeningViewModel,
    settings: RuttilatViewModel,
    onBack: () -> Unit,
    onAdd: (ListeningTrack) -> Unit,
    onAddReader: (ListeningTrack) -> Unit,
    onOpenMushaf: (() -> Unit)? = null,
) {
    val state = model.playback
    val track = state.track ?: return
    val fontResource = settings.listeningAyahFont.resource
    val verseFont = remember(fontResource) { FontFamily(Font(fontResource)) }
    var chooseVerse by rememberSaveable(track.id.toString()) { mutableStateOf(false) }
    var showQueue by rememberSaveable(track.id.toString()) { mutableStateOf(false) }
    DisposableEffect(model) {
        model.watch()
        onDispose { model.unwatch() }
    }
    val synchronizationIdle = model.synchronizedText == ListeningLoad.Idle
    LaunchedEffect(track.id, state.canReadVerseTiming, synchronizationIdle) {
        if (state.canReadVerseTiming && synchronizationIdle) model.loadVersePositions()
    }
    LaunchedEffect(track.id, state.awaitingResume) { if (state.awaitingResume) model.askNarration() }

    val synchronization = model.synchronizedText
    val verses = (synchronization as? ListeningLoad.Ready)?.value.orEmpty()
    val hasSynchronization = verses.isNotEmpty()
    val openingCaption = model.openingText
    val currentVerse = if (state.inOpening || openingCaption != null) null else verses.activeAt(state)
    val notice = if (track.id.chapterId.chapterOrdinal() == null) null else when (synchronization) {
        ListeningLoad.Idle, ListeningLoad.Loading ->
            if (state.awaitingResume) say(R.string.continue_from_saved_place)
            else say(R.string.checking_timing_player).takeUnless { state.phase == ListeningPhase.ERROR }
        is ListeningLoad.Error -> say(R.string.timing_could_not_loaded)
        is ListeningLoad.Ready -> when {
            !hasSynchronization -> say(R.string.no_word_timing_recording)
            currentVerse != null -> remember(currentVerse) {
                when {
                    !currentVerse.hasWordTiming -> say(R.string.recording_followed_verse_by_verse)
                    currentVerse.timing.words.distinctBy { it.wordIndex }.size < currentVerse.words.size ->
                        say(R.string.some_words_have_no_timing)
                    else -> null
                }
            }
            verses.none(ListeningSyncedVerse::hasWordTiming) -> say(R.string.recording_followed_verse_by_verse)
            else -> null
        }
    }
    val error = synchronization is ListeningLoad.Error

    val verseScale = if (LocalWindowInfo.current.containerDpSize.height >= 640.dp && LocalDensity.current.fontScale <= 1.3f) 1.36f else 1f
    val program: @Composable () -> Unit = {
        if (openingCaption != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (openingCaption == com.ruttilat.studio.data.istiadhaText) say(R.string.istiadhah) else say(R.string.basmalah),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (openingCaption != com.ruttilat.studio.data.istiadhaText && model.spokenRiwayah == Riwayah.WARSH) {
                    val context = LocalContext.current
                    val basmalah by produceState("", context) { value = WarshMushaf.ready(context).basmalah }
                    if (basmalah.isNotEmpty()) WarshText(basmalah, 28.sp * verseScale, 48.sp * verseScale, Modifier.fillMaxWidth().testTag("listening-opening"), centered = true)
                } else Text(HafsSpelling.drawn(openingCaption, null, own = settings.listeningAyahFont.id == "uthmanic"), style = MaterialTheme.typography.headlineMedium.copy(fontFamily = verseFont, fontSize = 28.sp * verseScale, lineHeight = 44.sp * verseScale),
                    textAlign = TextAlign.Center, modifier = Modifier.testTag("listening-opening"))
            }
        } else if (hasSynchronization && !state.inOpening) {
            ListeningSynchronizedText(
                currentVerse, state.positionMs, verseFont, settings.listeningWordHighlight,
                verses = verses, underline = settings.underlineListeningWord,
                nativeVerseDigits = settings.listeningAyahFont.id == "uthmanic", scale = verseScale, stage = verseScale > 1f,
            )
        }
        val status = state.failure ?: state.shortStatus()
        if (status != null) {
            Text(
                status,
                Modifier.padding(horizontal = 16.dp).semantics { if (state.finding == null) liveRegion = LiveRegionMode.Polite }
                    .testTag("listening-playback-status"),
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                color = if (state.failure != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(model.repairNotice != null) {
            val said = remember { model.repairNotice.orEmpty() }
            Surface(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("listening-repair-notice").semantics { liveRegion = LiveRegionMode.Polite },
                shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(said, Modifier.weight(1f, fill = false).padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                    IconButton(model::dismissRepairNotice) { Icon(Icons.Outlined.Close, say(R.string.hide_note), Modifier.size(18.dp)) }
                }
            }
        }
        if (state.openingBlocked && (model.canPickSourceTime ||
                (model.versePositions as? ListeningLoad.Ready)?.value?.any { it.number > 1 } == true)) {
            TextButton(onClick = { chooseVerse = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(say(R.string.choose_place_recording))
            }
        }
        if (notice != null) ListeningSynchronizationNotice(
            notice, if (error) model::loadVersePositions else null,
            showUnavailableIcon = synchronization is ListeningLoad.Ready && !hasSynchronization,
        )
    }
    val transport: @Composable () -> Unit = {
        ActiveHabits(model, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        ListeningScrubber(state, model::seek)
        ListeningControls(state, model, onQueue = { showQueue = true }, onSettings = { chooseVerse = true })
    }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("listening-now-playing"), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth >= 840.dp || maxWidth >= 600.dp && maxWidth > maxHeight
        val short = maxHeight < 520.dp || LocalDensity.current.fontScale > 1.3f
        val headerIdentity = !wide && short && (hasSynchronization || openingCaption != null)
        val compactInfo = !wide && (hasSynchronization || short)
        val portraitSize = if (compactInfo) (if (short) 64.dp else 84.dp) else minOf(maxHeight * .33f, maxWidth * .38f, 196.dp).coerceAtLeast(64.dp)
        val info: @Composable () -> Unit = {
            ListeningRecordingInfo(track, model.portraitFor(track), portraitSize, compactInfo)
        }
        val actions: @Composable () -> Unit = {
            // The Mushaf is the one of the narration that is recited. It waits for the publisher to say which, and a narration without a Mushaf here has no button.
            val narration = model.spokenRiwayah
            if (onOpenMushaf != null && (narration != null || synchronization == ListeningLoad.Idle || synchronization == ListeningLoad.Loading))
                IconButton(onClick = onOpenMushaf, enabled = narration != null, modifier = Modifier.size(48.dp).testTag("listening-open-mushaf")) {
                    Icon(Icons.AutoMirrored.Outlined.MenuBook, if (narration == null) say(R.string.follow_recitation_mushaf) else say(R.string.open_mushaf_of_narration, narration.label))
                }
            if (!settings.televisionActive && model.televisionQueueName == null) IconButton(onClick = settings::followOnTelevision, modifier = Modifier.size(48.dp).testTag("listening-open-television")) {
                Icon(Icons.Outlined.Tv, say(R.string.show_on_television))
            }
            if (track.id.chapterId.chapterOrdinal() != null) {
                IconButton(onClick = { onAddReader(track) }, modifier = Modifier.size(48.dp).testTag("listening-add-reader-from-player")) {
                    Icon(Icons.Outlined.LibraryAdd, say(R.string.add_everything_by_reciter))
                }
            }
            IconButton(onClick = { onAdd(track) }, modifier = Modifier.size(48.dp).testTag("listening-add-to-playlist")) {
                Icon(Icons.Outlined.Add, say(R.string.add_list))
            }
        }
        Column(Modifier.widthIn(max = if (wide) 1200.dp else 600.dp).fillMaxSize()) {
            if (headerIdentity) {
                val who: @Composable RowScope.() -> Unit = {
                    ListeningReciterAvatar(model.portraitFor(track), Modifier.size(40.dp).testTag("listening-player-portrait"), track.id.hashCode())
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(track.surahTitle, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.voice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val tight = tightRow()
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onBack, Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.back)) }
                    if (tight) Spacer(Modifier.weight(1f)) else who()
                    actions()
                }
                if (tight) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, content = who)
            } else ListeningPageTitle(say(R.string.player), onBack, trailing = actions)
            if (wide) {
                Row(
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(
                        Modifier.weight(.4f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                    ) { info() }
                    VerticalDivider()
                    Column(Modifier.weight(.6f).fillMaxHeight()) {
                        Column(
                            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { program() }
                        transport()
                    }
                }
            } else {
                // With words to follow, the reciter stays at the top and the verse has the page to itself.
                val stage = !headerIdentity && compactInfo && !short
                if (stage) Box(Modifier.padding(top = 4.dp)) { info() }
                Column(
                    Modifier.fillMaxWidth().weight(1f).drawVerseGround(stage).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (stage) program()
                    else if (headerIdentity) {
                        program()
                        Text(listOfNotNull(track.ayahLabel, track.shownDetail, "\u2068${track.sourceName}\u2069").joinToString(" · "),
                            modifier = Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    } else if (short && state.failure != null) {
                        program()
                        info()
                    } else {
                        info()
                        program()
                    }
                }
                transport()
            }
        }
    }
    if (chooseVerse) {
        ListeningPlaybackSettings(
            track, state, model, settings, currentVerse?.timing?.number,
            onDismiss = { chooseVerse = false },
        )
    }
    if (showQueue) ListeningQueueDialog(model, onDismiss = { showQueue = false })
}

/** A single star, turning a little as it settles, holds the verse in the middle of the page. */
@Composable
private fun Modifier.drawVerseGround(shown: Boolean): Modifier {
    if (!shown) return this
    val reduced = LocalReducedMotion.current
    val settled = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) { if (reduced) settled.snapTo(1f) else settled.animateTo(1f, tween(1_400, easing = RuttilatMotion.Emphasized)) }
    val line = palette.gold
    return drawBehind {
        val radius = minOf(size.width * .56f, size.height * .46f)
        val turn = (1f - settled.value) * .5f
        listOf(1f to .2f, .86f to .12f).forEach { (part, strength) ->
            drawPath(khatimPath(center, radius * part, turn = if (part == 1f) turn else -turn), line.copy(alpha = strength * settled.value), style = Stroke(1.2.dp.toPx()))
        }
    }
}

@Composable
private fun ListeningRecordingInfo(track: ListeningTrack, portrait: String?, size: Dp, compact: Boolean) {
    val identity: @Composable () -> Unit = {
        ListeningTrackTitle(track, if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
            centered = !compact)
        Text(track.voice, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
            textAlign = if (compact) TextAlign.Start else TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(track.shownDetail, "\u2068${track.sourceName}\u2069").joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (compact) TextAlign.Start else TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val artwork: @Composable () -> Unit = {
        if (compact) ListeningReciterAvatar(portrait, Modifier.size(size).border(1.5.dp, palette.gold.copy(alpha = .5f), CircleShape).padding(4.dp).testTag("listening-player-portrait"), variant = track.id.hashCode())
        else Box(Modifier.size(size * 1.36f), contentAlignment = Alignment.Center) {
            Lattice(Modifier.fillMaxSize().clip(CircleShape), color = palette.gold.copy(alpha = .28f), cell = 40.dp)
            ListeningReciterAvatar(portrait, Modifier.size(size).border(4.dp, MaterialTheme.colorScheme.background, CircleShape).testTag("listening-player-portrait"), variant = track.id.hashCode())
        }
    }
    if (compact) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            artwork()
            Column(Modifier.weight(1f)) { identity() }
        }
    } else {
        Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            artwork()
            identity()
        }
    }
}

@Composable
private fun ListeningSynchronizationNotice(
    message: String, onRetry: (() -> Unit)?, showUnavailableIcon: Boolean,
) {
    if (onRetry != null) {
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(say(R.string.message_try_again, message), textAlign = TextAlign.Center)
        }
        return
    }
    val color = if (showUnavailableIcon) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = Modifier.padding(vertical = 2.dp).testTag("listening-sync-notice"),
        color = Color.Transparent, contentColor = color, shape = MaterialTheme.shapes.extraSmall,
        border = if (showUnavailableIcon) BorderStroke(1.dp, color) else null,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 1.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showUnavailableIcon) Icon(Icons.Outlined.LinkOff, null, modifier = Modifier.size(14.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListeningScrubber(state: ListeningPlayback, onSeek: (Long) -> Unit) {
    var scrubbing by remember(state.track?.id, state.partNumber) { mutableStateOf(false) }
    var draggedPosition by remember(state.track?.id, state.partNumber) { mutableFloatStateOf(0f) }
    val position = if (scrubbing) draggedPosition.toLong() else state.positionMs
    val scheme = MaterialTheme.colorScheme
    val colors = SliderDefaults.colors(
        inactiveTrackColor = scheme.secondaryContainer,
    )
    val interactionSource = remember { MutableInteractionSource() }
    InInterfaceDirection {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.canSeek) IconButton(
                onClick = { onSeek(state.positionMs - 15_000) }, enabled = state.positionMs > 0,
                modifier = Modifier.size(48.dp).listeningFocusOutline(CircleShape),
            ) { Icon(Icons.Outlined.FastRewind, say(R.string.back_15_seconds)) }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Slider(
                    value = position.toFloat().coerceIn(0f, state.durationMs.coerceAtLeast(1).toFloat()),
                    onValueChange = { draggedPosition = it; scrubbing = true },
                    onValueChangeFinished = {
                        if (scrubbing) onSeek(draggedPosition.toLong())
                        scrubbing = false
                    },
                    valueRange = 0f..state.durationMs.coerceAtLeast(1).toFloat(), enabled = state.canSeek,
                    colors = colors,
                    interactionSource = interactionSource,
                    thumb = { SliderDefaults.Thumb(interactionSource, colors = colors, enabled = state.canSeek, thumbSize = DpSize(4.dp, 24.dp)) },
                    track = { SliderDefaults.Track(it, Modifier.height(11.dp), enabled = state.canSeek, colors = colors, drawStopIndicator = {
                        drawCircle(if (state.canSeek) colors.thumbColor else colors.disabledThumbColor, radius = 1.6.dp.toPx(), center = it)
                    }) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("listening-seek").semantics {
                        contentDescription = say(R.string.playing_position)
                    },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val timeStyle = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr)
                    Text(timecode(position), style = timeStyle, color = scheme.onSurface)
                    Text(if (state.durationMs == 0L) "–:–" else timecode(state.durationMs), style = timeStyle, color = scheme.onSurface)
                }
            }
            if (state.canSeek) IconButton(
                onClick = { onSeek(state.positionMs + 15_000) }, enabled = state.positionMs < state.durationMs,
                modifier = Modifier.size(48.dp).listeningFocusOutline(CircleShape),
            ) { Icon(Icons.Outlined.FastForward, say(R.string.forward_15_seconds)) }
        }
    }
}

@Composable
private fun ListeningControls(
    state: ListeningPlayback, model: ListeningViewModel, onQueue: () -> Unit, onSettings: () -> Unit,
) {
    val playFocus = remember { FocusRequester() }
    val television = LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    LaunchedEffect(Unit) { if (television || keyboard) playFocus.requestFocus() }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier.fillMaxWidth().focusGroup().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onQueue, modifier = Modifier.size(48.dp).listeningFocusOutline(CircleShape).testTag("listening-show-queue")) {
                Icon(Icons.AutoMirrored.Outlined.FormatListBulleted, say(R.string.queue), modifier = Modifier.size(26.dp))
            }
            IconButton(
                onClick = model::previous,
                enabled = state.hasPrevious || (state.partNumber ?: 1) > 1 || state.canSeek && state.positionMs > 0,
                modifier = Modifier.size(48.dp).listeningFocusOutline(CircleShape).testTag("listening-previous"),
            ) { Icon(Icons.Outlined.SkipPrevious, say(R.string.previous_recording_or_start_one), modifier = Modifier.size(28.dp)) }
            val (icon, label) = state.action()
            FilledIconButton(
                onClick = model::playPause, shape = CircleShape,
                modifier = Modifier.size(68.dp).focusRequester(playFocus).listeningFocusOutline(CircleShape).testTag("listening-play-pause"),
            ) { Icon(icon, label, modifier = Modifier.size(36.dp)) }
            IconButton(onClick = model::next, enabled = state.hasNext, modifier = Modifier.size(48.dp).listeningFocusOutline(CircleShape).testTag("listening-next")) {
                Icon(Icons.Outlined.SkipNext, say(R.string.next_recording), modifier = Modifier.size(28.dp))
            }
            IconButton(onClick = onSettings, modifier = Modifier.size(48.dp).listeningFocusOutline(CircleShape).testTag("listening-choose-verse")) {
                Icon(Icons.Outlined.Settings, if (state.track?.id?.chapterId?.chapterOrdinal() != null) say(R.string.playing_options_choosing_verse) else say(R.string.playing_options), modifier = Modifier.size(26.dp))
            }
        }
    }
}

/** What comes next. Any recording can be reached, moved or taken out while the current one goes on. */
@Composable
private fun ListeningQueueDialog(model: ListeningViewModel, onDismiss: () -> Unit) {
    val queue = model.playbackQueue
    val current = model.playbackQueueIndex
    val list = rememberLazyListState(current.coerceAtLeast(1) - 1)
    RuttilatSheet(onDismiss, title = say(R.string.queue)) {
        Text(if (current < queue.lastIndex) say(R.string.after_one, trackCount(queue.size - current - 1)) else say(R.string.last_one), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f, fill = false).padding(bottom = 16.dp).testTag("listening-queue"), list) {
            items(queue.size) { index ->
                val track = queue[index]
                val active = index == current
                Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).semantics { selected = active }.clickable(onClickLabel = if (active) say(R.string.close_queue) else say(R.string.play_recitation)) { if (!active) model.playFromQueue(index); onDismiss() }
                        .heightIn(min = 60.dp).testTag("queue-$index").padding(start = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            if (active) Equalizer(model.steadyPlayback.phase == ListeningPhase.PLAYING, Modifier.size(20.dp)) else Text(numeral(index + 1), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(Modifier.weight(1f)) {
                            ListeningTrackTitle(track, MaterialTheme.typography.titleSmall, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            Text(track.voice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (model.televisionQueueName == null) {
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton({ menu = true }, Modifier.size(48.dp).testTag("queue-menu-$index")) { Icon(Icons.Outlined.MoreVert, say(R.string.options_for, track.displayTitle())) }
                            DropdownMenu(menu, { menu = false }) {
                                if (!active && index != current + 1) MenuEntry(Icons.AutoMirrored.Outlined.PlaylistPlay, say(R.string.after_current)) { menu = false; model.moveInQueue(index, if (index < current) current else current + 1) }
                                if (!active && index > 0) MenuEntry(Icons.Outlined.ArrowUpward, say(R.string.move_up)) { menu = false; model.moveInQueue(index, index - 1) }
                                if (!active && index < queue.lastIndex) MenuEntry(Icons.Outlined.ArrowDownward, say(R.string.move_down)) { menu = false; model.moveInQueue(index, index + 1) }
                                UseInStudio(track) { menu = false; onDismiss() }
                                if (!active) MenuEntry(Icons.Outlined.RemoveCircleOutline, say(R.string.remove_from_queue), danger = true) { menu = false; model.removeFromQueue(index) }
                            }
                        }
                    }
                }
            }
        }
    }
}


internal fun timecode(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1_000
    return if (seconds < 3_600) String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    else String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3_600, seconds / 60 % 60, seconds % 60)
}
