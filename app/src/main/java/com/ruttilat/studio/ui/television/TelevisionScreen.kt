package com.ruttilat.studio.ui.television

import androidx.compose.foundation.shape.CornerSize
import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.BrightnessHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ruttilat.studio.R
import com.ruttilat.studio.data.TelevisionSessionState
import com.ruttilat.studio.data.mushaf.MushafStructure
import com.ruttilat.studio.data.numeral
import com.ruttilat.studio.data.say
import com.ruttilat.studio.design.Button
import com.ruttilat.studio.design.Muted
import com.ruttilat.studio.design.TextButton
import com.ruttilat.studio.ui.shell.NoticeHost
import kotlinx.coroutines.delay

@Composable
internal fun TelevisionWindowEffect(enabled: Boolean, portrait: Boolean, keepScreenOn: Boolean) {
    if (!enabled) return
    val view = LocalView.current
    val activity = view.context as? Activity ?: return
    val window = activity.window
    val screenFlag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
    DisposableEffect(view, activity) {
        val previousOrientation = activity.requestedOrientation
        val wasScreenKeptOn = (window.attributes.flags and screenFlag) != 0
        val insets = WindowCompat.getInsetsController(window, view)
        val previousBehavior = insets.systemBarsBehavior
        insets.apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (activity.requestedOrientation != previousOrientation) activity.requestedOrientation = previousOrientation
            insets.systemBarsBehavior = previousBehavior
            insets.show(WindowInsetsCompat.Type.systemBars())
            if (wasScreenKeptOn) window.addFlags(screenFlag) else window.clearFlags(screenFlag)
        }
    }
    SideEffect {
        val orientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (activity.requestedOrientation != orientation) activity.requestedOrientation = orientation
        val screenKeptOn = (window.attributes.flags and screenFlag) != 0
        if (screenKeptOn != keepScreenOn) {
            if (keepScreenOn) window.addFlags(screenFlag) else window.clearFlags(screenFlag)
        }
    }
}

/** Shares the studio renderer and player; entering/leaving this surface never owns their lifecycle. */
@Composable
internal fun TelevisionScreen(state: TelevisionSessionState, onEye: () -> Unit, onRetry: () -> Unit,
    onStop: () -> Unit, portrait: Boolean, keepScreenOn: Boolean, onRotate: () -> Unit,
    onToggleKeepScreenOn: () -> Unit, playing: Boolean, onTogglePlayback: () -> Unit, preview: @Composable (Modifier) -> Unit,
    transport: TelevisionTransport? = null, audioReady: Boolean = false, look: (@Composable (onClose: () -> Unit) -> Unit)? = null,
    /** The sound belongs to the player under this screen, so leaving ends nothing and asks nothing. */
    overPlayer: Boolean = false) {
    var choosingBackground by rememberSaveable { mutableStateOf(false) }
    var controlsVisible by rememberSaveable { mutableStateOf(false) }
    var controlInteraction by rememberSaveable { mutableIntStateOf(0) }
    var remote by remember { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val screenFocus = remember { FocusRequester() }
    val transportFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { screenFocus.requestFocus() }
    LaunchedEffect(controlsVisible, remote) { if (controlsVisible && remote) transportFocus.requestFocus() }
    fun revealControls() {
        controlsVisible = true
        controlInteraction++
    }
    // Where nothing is heard any more there is nothing to ask about.
    fun leave() { if (overPlayer || state.finished || state.error != null) onStop() else leaving = true }
    BackHandler { if (choosingBackground) { choosingBackground = false; revealControls() } else if (state.currentProject != null) onEye() else leave() }
    val scene = state.currentProject != null || overPlayer
    LaunchedEffect(playing, scene) {
        if (!playing && scene && !state.finished) controlsVisible = true
    }
    LaunchedEffect(controlInteraction, playing, choosingBackground, leaving) {
        if (controlsVisible && playing && !remote && !choosingBackground && !leaving) {
            delay(6000)
            controlsVisible = false
        }
    }
    val canToggle = state.active && !state.finished && state.error == null &&
        (audioReady || state.currentProject != null || state.preparing || state.pausedByUser)
    val canPause = !state.pausedByUser && (playing || state.preparing)
    val toggle = { onTogglePlayback(); revealControls() }
    val touch by rememberUpdatedState { offset: Float, twice: Boolean ->
        when {
            !twice -> { choosingBackground = false; if (controlsVisible) controlsVisible = false else revealControls() }
            transport?.timeline != null && offset < .3f -> { transport.step(-1); revealControls() }
            transport?.timeline != null && offset > .7f -> { transport.step(1); revealControls() }
            canToggle -> toggle()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) false
        else when (event.key) {
            Key.MediaPlayPause, Key.Spacebar -> { if (canToggle) toggle(); true }
            Key.MediaNext -> { transport?.onNext?.invoke(); revealControls(); true }
            Key.MediaPrevious -> { transport?.onPrevious?.invoke(); revealControls(); true }
            Key.MediaFastForward -> { transport?.step(1); revealControls(); true }
            Key.MediaRewind -> { transport?.step(-1); revealControls(); true }
            Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter -> {
                remote = true
                if (!controlsVisible) { revealControls(); true } else { controlInteraction++; false }
            }
            else -> false
        }
    }.focusRequester(screenFocus).focusable()) {
        preview(Modifier.fillMaxSize())
        // Receive screen gestures above native video surfaces. The visible control buttons remain above this layer.
        Box(Modifier.matchParentSize().testTag("television-fullscreen")
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { touch(it.x / size.width, true) }) { touch(it.x / size.width, false) } }
            .semantics { onClick(if (controlsVisible) say(R.string.hide_television_controls) else say(R.string.show_television_controls)) { touch(.5f, false); true } })
        // A card stands only where there is no scene, or none that goes on. A verse that was asked for is prepared behind the one before it.
        val waiting = state.preparing && !scene
        if (waiting || state.pausedByUser && state.currentProject == null && !audioReady || state.error != null || state.finished) {
            Surface(Modifier.align(Alignment.Center).safeDrawingPadding().padding(24.dp).widthIn(max = 520.dp),
                color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when {
                        state.pausedByUser && !state.preparing && state.error == null && state.currentProject == null -> {
                            Text(say(R.string.preparing_recitation_paused), style = MaterialTheme.typography.titleMedium)
                            Button(onClick = toggle, modifier = Modifier.heightIn(min = 48.dp)) { Text(say(R.string.continue_recitation)) }
                        }
                        waiting -> {
                            CircularProgressIndicator()
                            Text(state.status ?: say(R.string.preparing_surah_recitation), style = MaterialTheme.typography.titleMedium)
                            Text(transport?.let { listOf(it.title, it.detail).filter(String::isNotBlank).joinToString(" · ") }
                                ?: say(R.string.surah_by_source, MushafStructure.surahName(state.chapterId ?: state.configuration?.firstChapter ?: 1), state.configuration?.studioReciter?.sourceId ?: "Quran.com"),
                                style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        state.error != null -> {
                            Text(say(R.string.television_could_not_go), style = MaterialTheme.typography.titleMedium)
                            Text(state.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("television-error"))
                            Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(say(R.string.try_again)) }
                        }
                        else -> {
                            Text(say(R.string.range_finished), style = MaterialTheme.typography.titleMedium)
                            Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(say(R.string.play_range_again)) }
                        }
                    }
                    TextButton(onClick = { leave() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(say(if (overPlayer) R.string.return_to_player else R.string.stop_television)) }
                }
            }
        } else if (state.preparing || state.waitingForNext) {
            // Above the middle, where the verse that was heard still stands.
            Surface(Modifier.align(BiasAlignment(0f, -.55f)).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("television-preparing"),
                color = Color.Black.copy(alpha = .82f), contentColor = Color.White, shape = MaterialTheme.shapes.medium) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    val place = state.target?.ref?.let { say(R.string.verse_reference, MushafStructure.surahName(it.surah), numeral(it.ayah)) }
                    Text(state.status ?: place?.let { say(R.string.preparing_place, it) } ?: say(R.string.preparing_next_recitation), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (controlsVisible && !choosingBackground) TelevisionBar(transport, canToggle, canPause, toggle, ::revealControls, transportFocus, Modifier.align(Alignment.BottomCenter))
        if (choosingBackground && look != null) Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), color = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface,
            shape = MaterialTheme.shapes.large.copy(bottomStart = CornerSize(0), bottomEnd = CornerSize(0))) {
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(bottom = 8.dp)) {
                look { choosingBackground = false; revealControls() }
            }
        }
        if (controlsVisible) Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .8f), 1f to Color.Transparent))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 20.dp).focusGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(transport?.title.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                transport?.detail?.takeIf(String::isNotBlank)?.let { Text(it, color = Color.White.copy(alpha = .84f), style = MaterialTheme.typography.bodySmall, maxLines = if (portrait) 2 else 1, overflow = TextOverflow.Ellipsis) }
            }
            if (!overPlayer) TelevisionButton(Icons.Outlined.Visibility, say(R.string.return_app_while_recitation_goes), "television-eye", onEye, enabled = state.currentProject != null)
            if (look != null) TelevisionButton(Icons.Outlined.Wallpaper, say(R.string.television_look), "television-change-background", { choosingBackground = !choosingBackground; revealControls() })
            TelevisionButton(Icons.Outlined.ScreenRotation, if (portrait) say(R.string.turn_landscape) else say(R.string.turn_portrait), "television-rotate", { onRotate(); revealControls() })
            TelevisionButton(if (keepScreenOn) Icons.Outlined.BrightnessHigh else Icons.Outlined.Bedtime, if (keepScreenOn) say(R.string.let_screen_turn_off) else say(R.string.keep_screen), "television-keep-screen-on",
                { onToggleKeepScreenOn(); revealControls() }, Modifier.semantics { stateDescription = if (keepScreenOn) say(R.string.screen_stays) else say(R.string.screen_may_turn_off) })
            TelevisionButton(Icons.Outlined.Close, say(if (overPlayer) R.string.return_to_player else R.string.stop_television), "television-stop", { leave() })
        }
        NoticeHost(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 60.dp))
    }
    if (leaving) StopTelevisionDialog(transport?.place(), transport?.keepsPlace == true, onStop) { leaving = false; revealControls() }
}
