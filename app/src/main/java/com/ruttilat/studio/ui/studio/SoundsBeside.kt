package com.ruttilat.studio.ui.studio

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.ruttilat.studio.data.StudioProject
import com.ruttilat.studio.data.durationMs
import com.ruttilat.studio.data.strengthOf
import com.ruttilat.studio.ui.RuttilatViewModel
import kotlin.math.abs
import kotlinx.coroutines.delay

/** How far a sound may be from its place before it is brought back. Less than this is not heard, and each correction would be. */
private const val DRIFT_MS = 140L
private const val STEP_MS = 40L

/** Plays the sounds beside the voice while the project plays, each with the same strength at the same moment as in the film. */
@OptIn(UnstableApi::class)
@Composable
internal fun SoundsBeside(vm: RuttilatViewModel, p: StudioProject) {
    p.mix.tracks.filter { !it.needsRelink }.forEach { track -> key(track.id, track.uri) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val player = remember {
            ExoPlayer.Builder(context).build().apply {
                // The voice owns the sound of the phone; this one only goes with it.
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
                trackSelectionParameters = TrackSelectionParameters.Builder().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
                volume = 0f
                setMediaItem(MediaItem.fromUri(track.uri))
                prepare()
            }
        }
        DisposableEffect(player) { onDispose { player.release() } }
        val foreground = previewVideoInForeground(player, lifecycle)
        val now by rememberUpdatedState(track)
        val film by rememberUpdatedState(p.durationMs())
        val strength by rememberUpdatedState(remember(track, p.frames, p.leadInMs, p.tailOutMs, p.includeRecitation) { p.strengthOf(track) })
        val playing = vm.previewPlaying && foreground && !vm.televisionActive
        LaunchedEffect(player, playing) {
            if (!playing) { player.pause(); return@LaunchedEffect }
            while (true) {
                val time = vm.heardNow()
                val place = now.placeAt(time, film)
                if (place == null || now.muted) { if (player.playWhenReady) player.pause() }
                else {
                    player.volume = strength.at(time).coerceIn(0f, 1f)
                    if (abs(player.currentPosition - place) > DRIFT_MS) player.seekTo(place)
                    if (!player.playWhenReady) player.play()
                }
                delay(STEP_MS)
            }
        }
    } }
}
