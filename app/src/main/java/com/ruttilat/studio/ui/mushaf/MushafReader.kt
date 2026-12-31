package com.ruttilat.studio.ui.mushaf

import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.FilledTonalButton
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.design.ValueRow
import com.ruttilat.studio.design.whole
import com.ruttilat.studio.ui.shell.copyAndTell
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.QuranTranslationResource
import com.ruttilat.studio.ui.studio.LanguageTranslationPicker
import com.ruttilat.studio.ui.studio.translatorName
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.ui.semantics.onClick
import com.ruttilat.studio.design.FromTheRight
import com.ruttilat.studio.design.InInterfaceDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.material3.LocalTextStyle
import com.ruttilat.studio.ui.listening.voice
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.mushaf.AzraqTables
import com.ruttilat.studio.data.mushaf.HafsSpelling
import com.ruttilat.studio.data.khatma.Wird
import com.ruttilat.studio.data.mushaf.AyahRef
import com.ruttilat.studio.data.mushaf.MushafEdition
import com.ruttilat.studio.data.mushaf.MushafSheet
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.mushaf.Riwayah
import com.ruttilat.studio.data.mushaf.VerseMap
import com.ruttilat.studio.data.mushaf.WarshMushaf
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.told
import com.ruttilat.studio.design.Accent
import com.ruttilat.studio.design.Gold
import com.ruttilat.studio.design.Ink
import com.ruttilat.studio.design.KhatimBadge
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.Plate
import com.ruttilat.studio.design.RuttilatMotion
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatSheet
import com.ruttilat.studio.design.PageTabs
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.ToggleRow
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.design.palette
import com.ruttilat.studio.design.riseIn
import com.ruttilat.studio.design.sinkOut
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningPhase
import com.ruttilat.studio.ui.listening.RecitationHabits
import com.ruttilat.studio.ui.listening.action
import com.ruttilat.studio.ui.listening.chapterOrdinal
import com.ruttilat.studio.ui.listening.shortStatus
import com.ruttilat.studio.ui.listening.text
import kotlin.math.absoluteValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun MushafReader(
    model: MushafViewModel,
    startPage: Int,
    wird: Wird?,
    spotlight: AyahRef?,
    onListen: (AyahRef, AyahRef?) -> Unit,
    onChooseReader: (AyahRef) -> Unit,
    onOpenPlayer: () -> Unit,
    onCreateProject: (AyahRef, AyahRef) -> Unit,
    onFinishWird: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val saved by model.store.state.collectAsState()
    val listening = model.listening
    val mushaf = saved.structure
    val dark = palette.dark
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    var chrome by rememberSaveable { mutableStateOf(true) }
    var selected by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver<AyahRef?, String>(
        save = { it?.key ?: "" }, restore = { AyahRef.restore(it) })) { mutableStateOf(null) }
    var jumping by rememberSaveable { mutableStateOf(false) }
    var options by rememberSaveable { mutableStateOf(false) }
    var pointed by rememberSaveable(spotlight?.key, stateSaver = androidx.compose.runtime.saveable.Saver<AyahRef?, String>(
        save = { it?.key ?: "" }, restore = { AyahRef.restore(it) })) { mutableStateOf(spotlight) }
    LaunchedEffect(pointed) { if (pointed != null) { kotlinx.coroutines.delay(3_500); pointed = null } }
    val view = LocalView.current
    DisposableEffect(view, saved.keepScreenOn) {
        view.keepScreenOn = saved.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(listening) {
        listening.watch()
        onDispose { listening.unwatch() }
    }
    val playback = listening.steadyPlayback
    LaunchedEffect(playback.track?.id, playback.canReadVerseTiming, listening.synchronizedText) {
        if (playback.canReadVerseTiming && listening.synchronizedText == ListeningLoad.Idle) listening.loadVersePositions()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(palette.paper).testTag("mushaf-reader")) {
        val spread = maxWidth >= 840.dp && maxWidth > maxHeight && maxHeight >= 520.dp
        val scrolls = !spread && maxHeight < 520.dp
        val perLeaf = if (spread) 2 else 1
        val pager = rememberPagerState((startPage - 1) / perLeaf) { mushaf.pages / perLeaf }
        val page = pager.currentPage * perLeaf + 1
        val drag by pager.interactionSource.collectIsDraggedAsState()
        var following by remember { mutableStateOf(true) }
        LaunchedEffect(drag) { if (drag) following = false }
        LaunchedEffect(startPage) { if ((startPage - 1) / perLeaf != pager.currentPage) pager.scrollToPage((startPage - 1) / perLeaf) }
        LaunchedEffect(pager.settledPage) {
            val settled = pager.settledPage * perLeaf + 1
            model.store.rememberPage(settled)
            if (wird != null) model.khatma.rememberPage(settled)
            // Decode the page after next while the reader is still on this one.
            for (next in listOf(settled + perLeaf + 1, settled - perLeaf)) if (next in 1..mushaf.pages)
                try { model.pages.sheet(saved.edition, next, dark) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { }
        }
        // Another print or narration opens on the page that holds the same words.
        var shownIn by rememberSaveable { mutableStateOf(saved.edition) }
        LaunchedEffect(saved.edition) {
            if (shownIn == saved.edition) return@LaunchedEffect
            val same = shownIn.structure === saved.structure
            val target = saved.lastPage ?: VerseMap.page(page, shownIn, saved.edition)
            shownIn = saved.edition
            if (same) return@LaunchedEffect
            selected = null
            pointed = null
            pager.scrollToPage((target - 1) / perLeaf)
        }
        val recited = model.recited
        suspend fun turnTo(target: Int, animate: Boolean = true) {
            val index = (target.coerceIn(1, mushaf.pages) - 1) / perLeaf
            if (animate && !reduced && (index - pager.currentPage).absoluteValue <= 2) pager.animateScrollToPage(index, animationSpec = tween(520, easing = RuttilatMotion.Emphasized))
            else pager.scrollToPage(index)
        }
        val recitedPage = recited?.ref?.let { ref ->
            val expected = mushaf.pageOf(ref)
            // A tajweed page may print the verse beside its usual page; prefer the leaf that really holds it.
            ((expected..mushaf.lastPageOf(ref)) + listOf(expected - 1, expected + 1)).firstOrNull { it in 1..mushaf.pages &&
                model.pages.prepared(saved.edition, it, dark)?.page?.contains(ref, recited.word ?: 1) == true } ?: expected
        }
        // The bars leave once the voice starts, so the verse being followed is never underneath them.
        LaunchedEffect(playback.phase == ListeningPhase.PLAYING && recited != null) {
            if (playback.phase == ListeningPhase.PLAYING && recited != null && !touchExplored(view.context)) { kotlinx.coroutines.delay(2_800); chrome = false }
        }
        // They also step aside after opening, which uncovers the first and last printed lines.
        LaunchedEffect(Unit) {
            if (!touchExplored(view.context)) { kotlinx.coroutines.delay(4_500); chrome = false }
        }
        LaunchedEffect(recitedPage, following, playback.showsPause) {
            if (recitedPage != null && following && saved.followRecitation && playback.showsPause && (recitedPage - 1) / perLeaf != pager.currentPage) turnTo(recitedPage)
        }

        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            PageHeading(mushaf, page, if (spread) page + 1 else page)
            FromTheRight {
                HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().testTag("mushaf-pages"), beyondViewportPageCount = 1, key = { it }) { index ->
                    val offset = { (pager.currentPage - index) + pager.currentPageOffsetFraction }
                    Row(Modifier.fillMaxSize().then(if (reduced) Modifier else Modifier.pageTurn(offset))) {
                        repeat(perLeaf) { slot ->
                            val number = index * perLeaf + 1 + slot
                            Leaf(model, saved.edition, number, dark, scrolls, selected ?: pointed, recited.takeIf { recitedPage == number },
                                saved.marks, wird, { chrome = !chrome }, { selected = it }, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
            PageFooting(mushaf, page, spread, wird)
            if (wird != null && onFinishWird != null) WirdBar(wird, page, onFinishWird)
        }

        AnimatedVisibility(chrome, Modifier.align(Alignment.TopCenter),
            enter = if (reduced) fadeIn(tween(0)) else slideInVertically(tween(RuttilatMotion.STANDARD, easing = RuttilatMotion.Emphasized)) { -it } + fadeIn(),
            exit = if (reduced) fadeOut(tween(0)) else slideOutVertically(tween(200)) { -it } + fadeOut()) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).heightIn(min = 60.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose, Modifier.testTag("close-mushaf")) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, say(R.string.close_mushaf)) }
                    val start = mushaf.pageStart(page)
                    TextButton(onClick = { jumping = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("mushaf-jump"),
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f, fill = false)) {
                                Text(say(R.string.surah_named, MushafStructure.surahName(start.surah)), style = MaterialTheme.typography.titleLarge, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(say(R.string.page_juz_short_riwayah, numeral(page), numeral(mushaf.juzOf(start)), saved.riwayah.shortLabel), style = MaterialTheme.typography.bodySmall, color = Muted)
                            }
                            Icon(Icons.Outlined.ExpandMore, say(R.string.go_another_place), Modifier.padding(start = 4.dp), tint = Muted)
                        }
                    }
                    IconButton({ options = true }, Modifier.testTag("mushaf-options")) { Icon(Icons.Outlined.Tune, say(R.string.mushaf_options)) }
                }
            }
        }

        val chapterPlaying = playback.track?.id?.chapterId?.chapterOrdinal() != null && !playback.awaitingResume && !model.hearsAnother
        AnimatedVisibility(chrome || model.preparingAudio, Modifier.align(Alignment.BottomCenter),
            enter = riseIn(reduced), exit = sinkOut(reduced)) {
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(12.dp).padding(bottom = if (onFinishWird != null) 60.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedVisibility(chapterPlaying && !following && recitedPage != null && recitedPage != page) {
                    FilledTonalButton(onClick = { following = true; scope.launch { recitedPage?.let { turnTo(it) } } }, modifier = Modifier.padding(bottom = 8.dp).heightIn(min = 48.dp)) {
                        Icon(Icons.Outlined.MyLocation, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(say(R.string.where_recitation))
                    }
                }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 10.dp,
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().border(1.dp, palette.hairline, MaterialTheme.shapes.large)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        RecitationBar(model, chapterPlaying, page, onPlayPage = {
                            following = true
                            val from = wird?.takeIf { mushaf.pageStart(page) !in it }?.stretches?.firstOrNull { it.start in mushaf.pageStart(page)..mushaf.pageEnd(page) }?.start
                                ?: mushaf.pageStart(page)
                            val until = wird?.stretches?.firstOrNull { from in it }?.endInclusive
                            if (until != null || !model.seekTo(from)) onListen(from, until)
                        }, onChooseReader = { onChooseReader(recited?.ref ?: mushaf.pageStart(page)) }, onOpenPlayer = onOpenPlayer)
                        PageSlider(mushaf, page) { scope.launch { following = false; turnTo(it, animate = false) } }
                    }
                }
            }
        }
        if (jumping) JumpSheet(mushaf, page, onDismiss = { jumping = false }, onPage = { jumping = false; following = false; scope.launch { turnTo(it, animate = false) } })
        if (options) MushafOptionsSheet(model, page, onVerse = { options = false; selected = it }, onDismiss = { options = false })
        selected?.let { ref ->
            VerseSheet(model, ref, mushaf, model.pages.prepared(saved.edition, page, dark)?.page?.text(ref).orEmpty(),
                bookmarked = ref in saved.marks,
                onListen = {
                    selected = null; following = true
                    if (!model.seekTo(ref)) onListen(ref, null)
                },
                onCreateProject = { from, to -> selected = null; onCreateProject(from, to) }, onDismiss = { selected = null })
        }
    }
    BackHandler(onBack = onClose)
}

/** A shallow turn around the spine: enough to read as paper, never enough to distort the text being read. */
private fun Modifier.pageTurn(offset: () -> Float): Modifier = graphicsLayer {
    val value = offset().coerceIn(-1f, 1f)
    transformOrigin = TransformOrigin(if (value < 0) 0f else 1f, .5f)
    cameraDistance = 18f * density
    rotationY = value * -11f
    alpha = 1f - value.absoluteValue * .25f
}.drawWithContent {
    drawContent()
    val value = offset().coerceIn(-1f, 1f)
    if (value != 0f) drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .22f * value.absoluteValue), Color.Transparent),
        startX = if (value < 0) 0f else size.width, endX = if (value < 0) size.width * .4f else size.width * .6f))
}

@Composable
private fun Leaf(model: MushafViewModel, edition: MushafEdition, number: Int, dark: Boolean, scrolls: Boolean, selected: AyahRef?, recited: RecitedMark?,
    bookmarks: Set<AyahRef>, wird: Wird?, onTap: () -> Unit, onVerse: (AyahRef) -> Unit, modifier: Modifier) {
    var attempt by remember(edition, number) { mutableIntStateOf(0) }
    var failure by remember(edition, number, attempt) { mutableStateOf<String?>(null) }
    val sheet by produceState<MushafSheet?>(model.pages.prepared(edition, number, dark), edition, number, dark, attempt) {
        value = model.pages.prepared(edition, number, dark)
        if (value != null) return@produceState
        try { value = model.pages.sheet(edition, number, dark) } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) {
            failure = error.told() ?: say(R.string.page_could_not_loaded_check_connection)
        }
    }
    BoxWithConstraints(modifier.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        val current = sheet
        val leaf = if (scrolls) Modifier.fillMaxWidth().height(maxWidth * 1.72f) else Modifier.fillMaxSize()
        Box(if (scrolls) Modifier.fillMaxSize().verticalScroll(rememberScrollState()) else Modifier.fillMaxSize()) {
            when {
                current != null -> Column(if (scrolls) Modifier.fillMaxWidth() else Modifier.fillMaxSize()) {
                    if (edition == MushafEdition.WARSH_AZRAQ && number == AzraqTables.LOST_PAGE) InInterfaceDirection {
                        Text(say(R.string.page_missing_from_print), Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).testTag("page-written"), style = MaterialTheme.typography.bodySmall,
                            color = Muted, textAlign = TextAlign.Center)
                    }
                    MushafLeaf(current, selected, recited, bookmarks, wird?.let { today -> { ref: AyahRef -> ref in today } }, onTap, onVerse, if (scrolls) leaf else Modifier.fillMaxWidth().weight(1f))
                }
                failure != null -> InInterfaceDirection {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        StateNotice(say(R.string.page_not_available_now, numeral(number)), Modifier, failure,
                            Icons.Outlined.CloudOff, action = say(R.string.try_again), onAction = { attempt++ })
                        // The other print of the same narration came with the app and needs no connection.
                        MushafEdition.of(edition.riwayah).firstOrNull { it.bundled }?.let { other ->
                            TextButton({ model.open(other) }, Modifier.heightIn(min = 48.dp).testTag("open-bundled")) { Text(say(R.string.read_in_other, other.label)) }
                        }
                    }
                }
                else -> LeafSkeleton(leaf.semantics { contentDescription = say(R.string.loading_page, numeral(number)) })
            }
        }
    }
}

@Composable
private fun PageHeading(mushaf: MushafStructure, first: Int, last: Int) {
    val start = mushaf.pageStart(first)
    val names = (start.surah..mushaf.pageEnd(last).surah).let { range -> if (range.count() > 3) listOf(range.first, range.last) else range.toList() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(names.joinToString(" · ") { MushafStructure.surahName(it) }, style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(say(R.string.juz_named, numeral(mushaf.juzOf(start))), style = MaterialTheme.typography.labelMedium, color = Muted)
    }
}

@Composable
private fun PageFooting(mushaf: MushafStructure, page: Int, spread: Boolean, wird: Wird?) {
    val divisions = if (mushaf.riwayah == Riwayah.WARSH) mushaf.eighthsOpeningOn(page).map(::eighthName) else listOfNotNull(mushaf.quarterOpeningOn(page)?.let(::quarterName))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 26.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(if (spread) "${numeral(page)} — ${numeral(page + 1)}" else numeral(page), style = MaterialTheme.typography.labelMedium, color = Gold)
        if (wird == null) divisions.forEach { Text("  ·  $it", style = MaterialTheme.typography.labelSmall, color = Muted) }
    }
}

internal fun quarterName(quarter: Int): String {
    val hizb = quarter / 4 + 1
    return when (quarter % 8) {
        0 -> say(R.string.start_juz, numeral(quarter / 8 + 1))
        4 -> say(R.string.start_hizb, numeral(hizb))
        else -> say(when (quarter % 4) { 1 -> R.string.quarter_of_hizb; 2 -> R.string.half_of_hizb; else -> R.string.three_quarters_of_hizb }, numeral(hizb))
    }
}

/** The eighths of a hizb, as the Mushaf of Warsh names them in its margin. */
internal fun eighthName(eighth: Int): String = if (eighth % 2 == 0) quarterName(eighth / 2) else
    say(listOf(R.string.eighth_of_hizb, R.string.three_eighths_of_hizb, R.string.five_eighths_of_hizb, R.string.seven_eighths_of_hizb)[eighth % 8 / 2], numeral(eighth / 8 + 1))

@Composable
private fun WirdBar(wird: Wird, page: Int, onFinish: () -> Unit) {
    val pages = wird.pages
    val at = pages.indexOf(page)
    val last = at == pages.lastIndex
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).heightIn(min = 48.dp).testTag("wird-bar"), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AnimatedContent(last, Modifier.weight(1f), label = "wird") { finished ->
            if (finished) Button(onFinish, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("finish-wird")) {
                Icon(Icons.Outlined.TaskAlt, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.todays_reading_done))
            } else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (at >= 0) say(R.string.todays_reading_page, numeral(at + 1), numeral(pages.size)) else say(R.string.outside_todays_reading), style = MaterialTheme.typography.labelMedium, color = Muted)
                LinearProgressIndicator(progress = { (at + 1f) / pages.size }, modifier = Modifier.fillMaxWidth(), color = Gold, trackColor = palette.paperEdge, drawStopIndicator = {})
            }
        }
    }
}

@Composable
private fun RecitationBar(model: MushafViewModel, playing: Boolean, page: Int, onPlayPage: () -> Unit, onChooseReader: () -> Unit, onOpenPlayer: () -> Unit) {
    val listening = model.listening
    val state = listening.steadyPlayback
    val track = state.track
    if (model.preparingAudio) {
        WorkingLine(say(R.string.preparing_recitation), Modifier.padding(vertical = 4.dp))
        return
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (playing && track != null) {
            val (icon, label) = state.action()
            FilledIconButton(listening::playPause, Modifier.size(48.dp).testTag("mushaf-play-pause")) { Icon(icon, label) }
            TextButton(onOpenPlayer, Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                Column(Modifier.fillMaxWidth()) {
                    Text(track.voice, style = MaterialTheme.typography.titleSmall, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val mark = model.recited
                    Text(state.failure ?: state.finding?.let { state.shortStatus() } ?: mark?.let { say(R.string.verse_reference, MushafStructure.surahName(it.ref.surah), model.store.state.value.structure.verseNumeral(it.ref)) } ?: state.shortStatus() ?: say(R.string.surah_named, track.title),
                        style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onPlayPage, Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, say(R.string.recite_from_page)) }
        } else {
            FilledIconButton(onPlayPage, Modifier.size(48.dp).testTag("mushaf-listen")) { Icon(Icons.Outlined.PlayArrow, say(R.string.listen_from_page)) }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                Text(say(R.string.listen_from_page_mushaf), style = MaterialTheme.typography.titleSmall)
                Text(say(R.string.follow_words_with_reciter), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }
        IconButton(onChooseReader, Modifier.size(48.dp).testTag("mushaf-choose-reader")) { Icon(Icons.Outlined.RecordVoiceOver, say(R.string.choose_reciter)) }
    }
}

@Composable
private fun PageSlider(mushaf: MushafStructure, page: Int, onPage: (Int) -> Unit) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val shown = dragged?.toInt() ?: page
    Column {
        AnimatedVisibility(dragged != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(say(R.string.page_surah_juz, numeral(shown), MushafStructure.surahName(mushaf.pageStart(shown).surah), numeral(mushaf.juzOf(mushaf.pageStart(shown)))),
                Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, color = Accent)
        }
        FromTheRight {
            Slider(shown.toFloat(), { dragged = it }, onValueChangeFinished = { dragged?.let { onPage(it.toInt()) }; dragged = null },
                valueRange = 1f..mushaf.pages.toFloat(), modifier = Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = say(R.string.page_number) })
        }
    }
}

@Composable
private fun JumpSheet(mushaf: MushafStructure, page: Int, onDismiss: () -> Unit, onPage: (Int) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var number by rememberSaveable { mutableStateOf("") }
    RuttilatSheet(onDismiss, title = say(R.string.go_to)) {
        PageTabs(listOf(say(R.string.surah_tab), say(R.string.juz_tab), say(R.string.page)), tab, { tab = it }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        when (tab) {
            0 -> SurahGrid(mushaf, Modifier.heightIn(max = 420.dp)) { onPage(mushaf.surahPage(it)) }
            1 -> androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Adaptive(64.dp), Modifier.heightIn(max = 420.dp),
                contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(30) { index ->
                    TextButton({ onPage(mushaf.pageOf(mushaf.juzStart(index + 1))) }, Modifier.heightIn(min = 64.dp).semantics { contentDescription = say(R.string.juz_named, numeral(index + 1)) }, contentPadding = PaddingValues(0.dp)) {
                        KhatimBadge(numeral(index + 1), size = 52.dp, selected = mushaf.juzOf(mushaf.pageStart(page)) == index + 1)
                    }
                }
            }
            else -> Column(Modifier.fillMaxWidth().padding(16.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val target = westernDigits(number).toIntOrNull()?.takeIf { it in 1..mushaf.pages }
                OutlinedTextField(number, { number = it.take(3) }, Modifier.fillMaxWidth().testTag("jump-page"), singleLine = true, label = { Text(say(R.string.pages_from_first_to, numeral(mushaf.pages))) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                Button({ target?.let(onPage) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = target != null) { Text(say(R.string.open_page)) }
            }
        }
    }
}

internal fun westernDigits(value: String): String = value.map { if (it in '٠'..'٩') '0' + (it - '٠') else it }.joinToString("")

/** TalkBack needs the controls to stay where they were found. */
private fun touchExplored(context: android.content.Context): Boolean =
    context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

@Composable
private fun MushafOptionsSheet(model: MushafViewModel, page: Int, onVerse: (AyahRef) -> Unit, onDismiss: () -> Unit) {
    val state by model.store.state.collectAsState()
    var verses by remember { mutableStateOf(false) }
    RuttilatSheet(onDismiss, title = say(R.string.mushaf_options)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            ValueRow(say(R.string.riwayah), Riwayah.entries.map { it to it.label }, state.riwayah, "mushaf-riwayah", name = { it.storageValue }) { model.choose(it) }
            val editions = MushafEdition.of(state.riwayah)
            // What only one narration has is not offered in the other.
            if (editions.size > 1) ValueRow(say(R.string.page_style), editions.map { it to it.label }, state.edition, "edition", offers = { it.unavailableReason == null }, name = { it.storageValue }) { model.open(it) }
            Text(editions.firstNotNullOfOrNull { it.unavailableReason } ?: state.edition.detail, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = Muted)
            ToggleRow(say(R.string.follow_recitation), state.followRecitation, model.store::setFollowRecitation, subtitle = say(R.string.page_turns_with_reciter))
            ToggleRow(say(R.string.keep_screen), state.keepScreenOn, model.store::setKeepScreenOn, subtitle = say(R.string.only_while_reading_mushaf))
            RecitationHabits(model.listening)
            RuttilatRow(say(R.string.verses_page), subtitle = say(R.string.list_leads_options_each_verse), trailing = { Icon(if (verses) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) }) { verses = !verses }
            if (verses) model.pages.prepared(state.edition, page, palette.dark)?.page?.let { leaf ->
                leaf.verses.forEach { ref -> RuttilatRow(say(R.string.verse_reference, MushafStructure.surahName(ref.surah), state.structure.verseNumeral(ref))) { onVerse(ref) } }
            }
        }
    }
}

/** The translation of the verse in the language of the interface, with its translator. Another translator can be chosen from the same line. */
@Composable
private fun Meaning(model: MushafViewModel, ref: AyahRef, riwayah: Riwayah) {
    val language = InterfaceText.language
    var translators by remember { mutableStateOf<List<QuranTranslationResource>>(emptyList()) }
    var chosen by remember { mutableStateOf(model.store.translator(language)) }
    var meaning by remember(ref) { mutableStateOf<Result<String>?>(null) }
    var attempt by remember(ref) { mutableIntStateOf(0) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val translator = translators.firstOrNull { it.id == chosen } ?: remember(translators) { model.meaning.usual(translators, language) }
    LaunchedEffect(ref, riwayah, chosen, attempt) {
        meaning = null
        meaning = try {
            if (translators.isEmpty()) translators = model.meaning.translators()
            val id = checkNotNull((translators.firstOrNull { it.id == chosen } ?: model.meaning.usual(translators, language))?.id)
            Result.success(model.meaning.of(ref, riwayah, id))
        } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { Result.failure(error) }
    }
    val result = meaning
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("verse-meaning")) {
        when {
            result == null -> WorkingLine(say(R.string.loading_meaning))
            result.isSuccess -> Text(result.getOrThrow(), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
            else -> StateNotice(say(R.string.meaning_failed), detail = say(R.string.check_connection_then_try_again), action = say(R.string.try_again), onAction = { attempt++ })
        }
        if (translator != null) TextButton({ choosing = true }, Modifier.heightIn(min = 48.dp).testTag("verse-translator").semantics { onClick(say(R.string.choose_translation), null) }, contentPadding = PaddingValues(0.dp)) {
            Icon(Icons.Outlined.Translate, null, Modifier.size(16.dp)); Spacer(Modifier.width(8.dp))
            Text(translatorName(translator), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
    }
    if (choosing) LanguageTranslationPicker(translators, translator?.id, false, null, {}, onSelect = { model.store.setTranslator(language, it); chosen = it; choosing = false }, onDismiss = { choosing = false })
}

@Composable
private fun VerseSheet(model: MushafViewModel, ref: AyahRef, mushaf: MushafStructure, onPage: String, bookmarked: Boolean, onListen: () -> Unit,
    onCreateProject: (AyahRef, AyahRef) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val riwayah = mushaf.riwayah
    val face = remember { FontFamily(Font(R.font.uthmanic_hafs)) }
    val number = mushaf.verseNumeral(ref)
    val reference = say(R.string.verse_reference, MushafStructure.surahName(ref.surah), number)
    // A verse that runs over two pages is shown, copied and shared whole.
    val text = remember(ref, riwayah, onPage) { if (riwayah == Riwayah.WARSH) WarshMushaf.from(context).verse(ref).joinToString(" ") else onPage }
    val shared = "﴿$text﴾ [${MushafStructure.surahName(ref.surah)}: $number${if (riwayah == Riwayah.HAFS) "" else say(R.string.in_riwayah, riwayah.shortLabel)}]"
    var commentary by remember(ref) { mutableStateOf<Result<String>?>(null) }
    var reading by rememberSaveable(ref.key) { mutableStateOf(false) }
    var attempt by remember(ref) { mutableIntStateOf(0) }
    LaunchedEffect(ref, riwayah, reading, attempt) {
        if (!reading || commentary?.isSuccess == true) return@LaunchedEffect
        commentary = null
        commentary = try { Result.success(model.commentary.muyassar(ref, riwayah)) } catch (cancel: CancellationException) { throw cancel } catch (error: Exception) { Result.failure(error) }
    }
    RuttilatSheet(onDismiss, Modifier.testTag("verse-sheet"), title = reference) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (riwayah == Riwayah.WARSH) WarshText(text, 25.sp, 46.sp, Modifier.fillMaxWidth().padding(horizontal = 16.dp), centered = true)
            else if (text.isNotBlank()) Text(remember(text) { HafsSpelling.verse(text, ref, own = true) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                fontFamily = face, fontSize = 23.sp, lineHeight = 42.sp, textAlign = TextAlign.Center, style = LocalTextStyle.current.copy(textDirection = TextDirection.Rtl))
            if (InterfaceText.language != AppLanguage.ARABIC) Meaning(model, ref, riwayah)
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), maxItemsInEachRow = 3, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VerseAction(Icons.Outlined.PlayArrow, say(R.string.listen_from_here), "verse-listen", Modifier.weight(1f), onListen)
                VerseAction(if (bookmarked) Icons.Outlined.BookmarkRemove else Icons.Outlined.BookmarkAdd, if (bookmarked) say(R.string.remove_bookmark) else say(R.string.bookmark), "verse-bookmark", Modifier.weight(1f)) { model.toggleBookmark(ref); onDismiss() }
                VerseAction(Icons.AutoMirrored.Outlined.MenuBook, say(R.string.al_muyassar), "verse-commentary", Modifier.weight(1f)) { reading = !reading }
                VerseAction(Icons.Outlined.ContentCopy, say(R.string.copy), "verse-copy", Modifier.weight(1f)) {
                    copyAndTell(context, reference, shared, say(R.string.verse_copied, reference)); onDismiss()
                }
                VerseAction(Icons.Outlined.Share, say(R.string.share), "verse-share", Modifier.weight(1f)) {
                    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shared), say(R.string.share_verse))) }
                }
                VerseAction(Icons.Outlined.MovieCreation, say(R.string.video_verse), "verse-project", Modifier.weight(1f)) { onCreateProject(ref, ref) }
            }
            AnimatedVisibility(reading) {
                Plate(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    val result = commentary
                    when {
                        result == null -> WorkingLine(say(R.string.loading_tafsir))
                        result.isSuccess -> {
                            Text(result.getOrThrow(), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Rtl))
                            Text(say(R.string.al_muyassar_source), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelSmall, color = Muted)
                        }
                        else -> StateNotice(say(R.string.tafsir_failed), detail = say(R.string.check_connection_then_try_again), action = say(R.string.try_again), onAction = { attempt++ })
                    }
                }
            }
        }
    }
}

@Composable
private fun VerseAction(icon: ImageVector, label: String, tag: String, modifier: Modifier, onClick: () -> Unit) {
    Plate(modifier.heightIn(min = 76.dp).testTag(tag), onClick, padding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, tint = Accent)
            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, autoSize = MaterialTheme.typography.labelMedium.whole())
        }
    }
}
