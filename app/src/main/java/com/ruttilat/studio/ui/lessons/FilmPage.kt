package com.ruttilat.studio.ui.lessons

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.ruttilat.studio.R
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.InInterfaceDirection
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.RuttilatTopBar
import com.ruttilat.studio.design.StateNotice
import com.ruttilat.studio.ui.listening.ListeningPlayback
import com.ruttilat.studio.ui.listening.ListeningScrubber
import com.ruttilat.studio.ui.studio.previewVideoInForeground
import com.ruttilat.studio.ui.television.TelevisionWindowEffect
import kotlinx.coroutines.delay

/** One lesson that is watched, over the page it was opened from. It covers the whole window on request, and stops when the app is left. */
@OptIn(UnstableApi::class)
@Composable
internal fun FilmPage(model: LessonsViewModel, film: Film) {
    var whole by rememberSaveable { mutableStateOf(false) }
    var touched by remember { mutableIntStateOf(0) }
    var controls by remember { mutableStateOf(true) }
    val around = model.around(film)
    BackHandler { if (whole) whole = false else model.leaveFilm() }
    TelevisionWindowEffect(whole, portrait = false, keepScreenOn = film.playing)
    KeepScreenOn(film.playing && !whole)
    model.player?.let { previewVideoInForeground(it, LocalLifecycleOwner.current.lifecycle) }
    LaunchedEffect(whole, touched, film.playing) { controls = true; if (whole && film.playing) { delay(3_500); controls = false } }

    val picture: @Composable (Modifier) -> Unit = { shape ->
        Box(shape.background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView({ PlayerView(it).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT } }, Modifier.fillMaxSize(), update = { it.player = model.player }, onRelease = { it.player = null })
            if (film.loading) CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
        }
    }
    val transport: @Composable () -> Unit = {
        ListeningScrubber(ListeningPlayback(positionMs = film.positionMs, durationMs = film.durationMs, canSeek = film.durationMs > 0 && film.error == null), { touched++; model.seek(it) })
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                Spacer(Modifier.size(48.dp))
                IconButton({ touched++; around.first?.let { model.watch(film.lecturer, film.series, it) } }, Modifier.size(48.dp).testTag("film-previous"), enabled = around.first != null) { Icon(Icons.Outlined.SkipPrevious, say(R.string.previous_lesson), Modifier.size(28.dp)) }
                FilledIconButton({ touched++; model.playPause() }, Modifier.size(68.dp).testTag("film-play-pause"), enabled = model.player != null, shape = CircleShape) {
                    Icon(if (film.playing) Icons.Filled.Pause else if (film.ended) Icons.Outlined.Replay else Icons.Filled.PlayArrow, say(if (film.playing) R.string.pause else if (film.ended) R.string.play_again else R.string.play), Modifier.size(36.dp))
                }
                IconButton({ touched++; around.second?.let { model.watch(film.lecturer, film.series, it) } }, Modifier.size(48.dp).testTag("film-next"), enabled = around.second != null) { Icon(Icons.Outlined.SkipNext, say(R.string.next_lesson), Modifier.size(28.dp)) }
                IconButton({ whole = !whole }, Modifier.size(48.dp).testTag("film-whole")) { Icon(if (whole) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, say(if (whole) R.string.leave_full_screen else R.string.full_screen), Modifier.size(28.dp)) }
            }
        }
    }
    val failure: @Composable () -> Unit = { film.error?.let { StateNotice(it, detail = say(R.string.check_connection_then_try_again), action = say(R.string.try_again), onAction = model::again) } }

    if (whole) MaterialTheme(darkColorScheme(primary = MaterialTheme.colorScheme.primaryContainer, onPrimary = MaterialTheme.colorScheme.onPrimaryContainer, secondaryContainer = Color(0x66FFFFFF)), MaterialTheme.shapes, MaterialTheme.typography) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("film-page")) {
            picture(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = say(R.string.show_controls)) { if (controls && film.playing) controls = false else touched++ })
            AnimatedVisibility(controls || film.error != null, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .6f)).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(horizontal = 16.dp, vertical = 4.dp)) {
                        InInterfaceDirection { Text(film.lesson.title, Modifier.fillMaxWidth().padding(top = 4.dp), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1) }
                        failure(); transport()
                    }
                }
            }
        }
    } else Surface(Modifier.fillMaxSize().testTag("film-page"), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            RuttilatTopBar(film.series.title, model::leaveFilm, subtitle = film.lecturer.shownName)
            BoxWithConstraints(Modifier.weight(1f)) {
                val wide = maxWidth > maxHeight
                val words: @Composable () -> Unit = {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
                        Text(film.lesson.title, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        failure(); transport()
                        Text(say(R.string.lessons_from, model.publishers), Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodySmall, color = Muted, textAlign = TextAlign.Center)
                    }
                }
                if (wide) Row { picture(Modifier.weight(1.2f).fillMaxHeight()); Box(Modifier.weight(1f)) { words() } }
                else Column { picture(Modifier.fillMaxWidth().aspectRatio(4 / 3f)); words() }
            }
        }
    }
}

@Composable
private fun KeepScreenOn(on: Boolean) {
    val window = (LocalView.current.context as? Activity)?.window ?: return
    DisposableEffect(on) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { if (on) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}
