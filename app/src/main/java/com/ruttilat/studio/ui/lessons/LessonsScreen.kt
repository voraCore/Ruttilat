package com.ruttilat.studio.ui.lessons

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ruttilat.studio.R
import com.ruttilat.studio.data.AppLanguage
import com.ruttilat.studio.data.InterfaceText
import com.ruttilat.studio.data.ReciterNameSearch
import com.ruttilat.studio.data.ReciterQuery
import com.ruttilat.studio.data.numerals
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.data.sayCount
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Equalizer
import com.ruttilat.studio.design.LocalReducedMotion
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.OptionBar
import com.ruttilat.studio.design.OutlinedButton
import com.ruttilat.studio.design.RuttilatRow
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.SearchField
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.design.WorkingLine
import com.ruttilat.studio.design.arrive
import com.ruttilat.studio.design.depthTransition
import com.ruttilat.studio.ui.listening.ListeningLoad
import com.ruttilat.studio.ui.listening.ListeningPhase
import com.ruttilat.studio.ui.listening.ListeningReciterAvatar
import com.ruttilat.studio.ui.listening.ListeningTrack
import com.ruttilat.studio.ui.listening.ListeningViewModel
import com.ruttilat.studio.ui.listening.MenuEntry
import com.ruttilat.studio.ui.listening.PlaylistActionDialogs
import com.ruttilat.studio.ui.listening.PlaylistActions
import com.ruttilat.studio.ui.listening.rememberPublishedImage
import com.ruttilat.studio.ui.listening.timecode

internal val Lecturer.shownName: String get() = if (InterfaceText.language == AppLanguage.ARABIC) name else latin

/** Lecturers, then their series, then the lessons. What is heard plays in the app's player and what is watched has a page of its own. */
@Composable
internal fun LessonsScreen(model: LessonsViewModel, listening: ListeningViewModel, onBack: () -> Unit) {
    var lecturerId by rememberSaveable { mutableStateOf<String?>(null) }
    var seriesId by rememberSaveable { mutableStateOf<String?>(null) }
    val reduced = LocalReducedMotion.current
    val places = rememberSaveableStateHolder()
    val actions = remember { PlaylistActions() }
    LaunchedEffect(model) { model.loadLecturers() }
    val lecturer = (model.lecturers as? ListeningLoad.Ready)?.value?.firstOrNull { it.id == lecturerId }
    LaunchedEffect(lecturer) { lecturer?.let(model::loadSeries) }
    val series = lecturer?.let { (model.seriesOf(it.id) as? ListeningLoad.Ready)?.value }?.firstOrNull { it.id == seriesId }
    LaunchedEffect(series) { if (lecturer != null && series != null) model.loadLessons(lecturer, series.id) }
    val level = when { series != null -> 2; lecturer != null -> 1; else -> 0 }
    val back: () -> Unit = { if (seriesId != null) seriesId = null else if (lecturerId != null) lecturerId = null else onBack() }
    BackHandler(onBack = back)
    // What was open stays drawn while its page leaves.
    AnimatedContent(Triple(level, lecturer, series), Modifier.fillMaxSize().testTag("lessons"), contentKey = { it.first }, transitionSpec = { depthTransition(targetState.first > initialState.first, reduced) }, label = "lessons") { (shown, person, chosen) ->
        places.SaveableStateProvider("$shown-${if (shown > 0) person?.id else ""}-${if (shown > 1) chosen?.id else ""}") {
            when {
                shown == 2 && person != null && chosen != null -> LessonsPage(model, listening, person, chosen, back) { actions.add(it, chosen.title.take(80)) }
                shown == 1 && person != null -> SeriesPage(model, person, back) { seriesId = it.id }
                else -> LecturersPage(model, back) { lecturerId = it.id }
            }
        }
    }
    PlaylistActionDialogs(actions, listening, onSaved = {}, onDeleted = {})
}

@Composable
private fun LecturersPage(model: LessonsViewModel, onBack: () -> Unit, onOpen: (Lecturer) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val state = model.lecturers
    val names = remember(state) { (state as? ListeningLoad.Ready)?.value.orEmpty().map { it to ReciterNameSearch("${it.name} ${it.latin}") } }
    val asked = remember(query) { ReciterQuery(query) }
    val shown = remember(names, asked) { names.filter { query.isBlank() || it.second.matches(asked) }.map { it.first } }
    Column(Modifier.fillMaxSize()) {
        RuttilatTopBar(say(R.string.lessons), onBack, subtitle = say(R.string.lessons_from, model.publishers))
        if (names.isNotEmpty()) SearchField(query, { query = it }, say(R.string.lecturer_name), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("lecturer-search"), onDone = focus::clearFocus)
        LazyColumn(Modifier.fillMaxSize().imePadding(), rememberLazyListState(), contentPadding = PaddingValues(bottom = 24.dp)) {
            loaded(state, model::loadLecturers)
            if (names.isNotEmpty() && shown.isEmpty()) item("none") { StateNotice(say(R.string.nothing_found), action = say(R.string.clear_search), onAction = { query = "" }) }
            itemsIndexed(shown, key = { _, it -> it.id }) { index, lecturer ->
                RuttilatRow(lecturer.shownName, Modifier.arrive(index, "lecturer").testTag("lecturer-${lecturer.id}"), subtitle = lecturer.series?.let { sayCount(R.plurals.series_count, it) },
                    leading = { ListeningReciterAvatar(lecturer.portrait, Modifier.size(52.dp), variant = lecturer.id.hashCode()) }) { focus.clearFocus(); onOpen(lecturer) }
            }
        }
    }
}

@Composable
private fun SeriesPage(model: LessonsViewModel, lecturer: Lecturer, onBack: () -> Unit, onOpen: (LessonSeries) -> Unit) {
    val state = model.seriesOf(lecturer.id)
    val all = (state as? ListeningLoad.Ready)?.value.orEmpty()
    var kind by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val both = all.any { it.watched } && all.any { !it.watched }
    Column(Modifier.fillMaxSize()) {
        RuttilatTopBar(lecturer.shownName, onBack, subtitle = lecturer.series?.let { sayCount(R.plurals.series_count, it) }) {
            ListeningReciterAvatar(lecturer.portrait, Modifier.padding(end = 12.dp).size(44.dp), variant = lecturer.id.hashCode())
        }
        LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(bottom = 24.dp)) {
            loaded(state) { model.loadSeries(lecturer) }
            if (both) item("kinds") {
                val kinds = listOf(null to R.string.all, false to R.string.lessons_heard, true to R.string.lessons_watched)
                OptionBar(kinds.map { (value, label) -> "$value" to say(label) }, "$kind", "lessons-kind", Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { chosen -> kind = chosen.toBooleanStrictOrNull() }
            }
            itemsIndexed(all.filter { !both || kind == null || it.watched == kind }, key = { _, it -> it.id }) { index, series ->
                RuttilatRow(series.title, Modifier.arrive(index, "series").testTag("series-${series.id}"),
                    subtitle = listOfNotNull(say(if (series.watched) R.string.lessons_watched else R.string.lessons_heard), series.lessons?.let { sayCount(R.plurals.lessons_count, it) }).joinToString(" · "),
                    leading = { LessonPicture(series.picture, if (series.watched) Icons.Outlined.OndemandVideo else Icons.Outlined.Headphones, 52.dp, 52.dp) }) { onOpen(series) }
            }
        }
    }
}

@Composable
private fun LessonsPage(model: LessonsViewModel, listening: ListeningViewModel, lecturer: Lecturer, series: LessonSeries, onBack: () -> Unit, onAdd: (List<ListeningTrack>) -> Unit) {
    val state = model.lessonsOf(series.id)
    val lessons = (state as? ListeningLoad.Ready)?.value.orEmpty()
    val heard = remember(lessons) { lessons.filter { it.sound != null }.map { model.track(lecturer, series, it) } }
    Column(Modifier.fillMaxSize()) {
        RuttilatTopBar(series.title, onBack, subtitle = lecturer.shownName)
        LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(bottom = 24.dp)) {
            loaded(state) { model.loadLessons(lecturer, series.id) }
            if (lessons.isNotEmpty()) item("head") {
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    if (heard.isNotEmpty()) {
                        Button({ listening.play(heard) }, Modifier.heightIn(min = 48.dp).testTag("lessons-play-all")) { Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(8.dp)); Text(say(R.string.play_all)) }
                        OutlinedButton({ onAdd(heard) }, Modifier.heightIn(min = 48.dp).testTag("lessons-add-all")) { Text(say(R.string.add_list)) }
                    }
                    Text(sayCount(R.plurals.lessons_count, lessons.size), style = MaterialTheme.typography.labelLarge, color = Muted)
                }
            }
            itemsIndexed(lessons, key = { _, it -> it.id }) { index, lesson ->
                if (lesson.sound == null) FilmRow(lesson, model.placeIn(lesson)) { model.watch(lecturer, series, lesson) }
                else heard.indexOfFirst { it.id.chapterId.endsWith(lesson.id) }.let { at ->
                    HeardRow(index + 1, lesson, heard[at], listening, { listening.play(heard, at) }) { onAdd(listOf(heard[at])) }
                }
            }
        }
    }
}

@Composable
private fun FilmRow(lesson: Lesson, left: Long?, onOpen: () -> Unit) = RuttilatRow(lesson.title, Modifier.testTag("lesson-${lesson.id}"),
    subtitle = listOfNotNull(lesson.lengthMs?.let { timecode(it).numerals() }, left?.let { say(R.string.stopped_at, timecode(it).numerals()) }).joinToString(" · ").ifEmpty { null },
    leading = { LessonPicture(lesson.picture, Icons.Filled.PlayArrow, 76.dp, 57.dp, marked = true) }, onClickLabel = say(R.string.play), onClick = onOpen)

@Composable
private fun HeardRow(number: Int, lesson: Lesson, track: ListeningTrack, listening: ListeningViewModel, onPlay: () -> Unit, onAdd: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val phase by remember(listening, track.id) { derivedStateOf { listening.steadyPlayback.takeIf { it.track?.id == track.id }?.phase } }
    val playing = phase == ListeningPhase.PLAYING
    Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 64.dp).clickable(role = Role.Button, onClickLabel = if (playing) say(R.string.pause) else say(R.string.play)) { if (playing || phase == ListeningPhase.PAUSED) listening.playPause() else onPlay() }
            .testTag("lesson-${lesson.id}").padding(start = 16.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).then(if (phase != null) Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                if (phase != null) Equalizer(playing, Modifier.size(20.dp)) else Text(numeral(number), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            Column(Modifier.weight(1f)) {
                Text(lesson.title, style = MaterialTheme.typography.titleMedium, color = if (phase != null) MaterialTheme.colorScheme.primary else Color.Unspecified, maxLines = 4, overflow = TextOverflow.Ellipsis)
                lesson.lengthMs?.let { Text(timecode(it).numerals(), style = MaterialTheme.typography.bodySmall, color = Muted) }
            }
        }
        Box {
            IconButton({ menu = true }, Modifier.size(48.dp)) { Icon(Icons.Outlined.MoreVert, say(R.string.options_for, lesson.title)) }
            DropdownMenu(menu, { menu = false }) {
                MenuEntry(Icons.AutoMirrored.Outlined.PlaylistPlay, say(R.string.play_next)) { menu = false; listening.playNext(listOf(track)) }
                MenuEntry(Icons.AutoMirrored.Outlined.PlaylistAdd, say(R.string.add_list)) { menu = false; onAdd() }
            }
        }
    }
}

/** The publisher's picture on a fixed seat, so nothing moves when it arrives. */
@Composable
internal fun LessonPicture(url: String?, icon: ImageVector, width: Dp, height: Dp, marked: Boolean = false) {
    val picture = rememberPublishedImage(url)
    Box(Modifier.size(width, height).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .7f)), contentAlignment = Alignment.Center) {
        if (picture != null) androidx.compose.foundation.Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (picture == null) Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        else if (marked) Icon(icon, null, Modifier.size(28.dp).background(Color.Black.copy(alpha = .5f), CircleShape).padding(4.dp), tint = Color.White)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.loaded(state: ListeningLoad<*>, onRetry: () -> Unit) {
    when (state) {
        ListeningLoad.Idle, ListeningLoad.Loading -> item("busy") { WorkingLine(say(R.string.loading_lessons), Modifier.padding(top = 16.dp)) }
        is ListeningLoad.Error -> item("failed") { StateNotice(state.message, detail = say(R.string.check_connection_then_try_again), icon = Icons.Outlined.CloudOff, action = say(R.string.try_again), onAction = onRetry) }
        is ListeningLoad.Ready -> Unit
    }
}
